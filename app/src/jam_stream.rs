//! High-speed progressive HTTP Range streaming + E2EE Direct TCP/UPnP/STUN-UDP transport for Desktop GX Jam.

use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine as _;
use gx_crypto::channel::{create_stream_cipher, JamRole, JamSessionCrypto};
use gx_crypto::code::generate_nonce_hex;
use std::collections::{HashMap, HashSet, VecDeque};
use std::io::{BufRead, BufReader, BufWriter, Read, Write};
use std::net::{Ipv4Addr, SocketAddr, SocketAddrV4, TcpListener, TcpStream, UdpSocket};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc, Condvar, Mutex};
use std::thread;
use std::time::{Duration, Instant};

use crate::jam::{
    decode_cbor, encode_cbor, hex_decode, DirectOfferPayload, JamFrame, JamFrameType,
    StreamChunkDataPayload, UdpChunkFragmentPayload, UdpOfferPayload,
};

fn random_32_bytes() -> Vec<u8> {
    let hex = format!("{}{}", generate_nonce_hex(), generate_nonce_hex());
    hex_decode(&hex).unwrap_or_else(|_| vec![0x5Au8; 32])
}

const PREFETCH_AHEAD_CHUNKS: usize = gx_jam::chunk_store::PREFETCH_WINDOWS;
const MAX_CACHED_CHUNKS: usize = gx_jam::chunk_store::MAX_CACHED_CHUNKS;
const PINNED_EDGE_CHUNKS: u64 = gx_jam::chunk_store::PINNED_EDGE_CHUNKS;
const CHUNK_RETRY_MS: u128 = gx_jam::chunk_store::RETRY_WINDOWS_MS as u128;
const CHUNK_WAIT_TIMEOUT: Duration = Duration::from_secs(15);
const MAX_TCP_FRAME_BYTES: usize = gx_jam::protocol::MAX_AEAD_FRAME_BYTES;
const UDP_FRAG_BYTES: usize = gx_jam::transport::UDP_FRAG_BYTES;
const UDP_MAGIC_AUTH: u8 = gx_jam::transport::UDP_MAGIC_AUTH;
const UDP_MAGIC_DATA: u8 = gx_jam::transport::UDP_MAGIC_DATA;
const UDP_MAGIC_FRAG: u8 = gx_jam::transport::UDP_MAGIC_FRAG;

// ---------------------------------------------------------------------------
// Bounded Sliding-Window Chunk Store (Zero full-file download!)
// ---------------------------------------------------------------------------

struct StoreInner {
    chunks: HashMap<u64, Vec<u8>>,
    lru: VecDeque<u64>,
    in_flight: HashMap<u64, Instant>,
    total_received_bytes: u64,
    eof_end_offset: u64,
    eof_seen: bool,
    closed: bool,
}

pub struct DesktopStreamStore {
    pub stream_id: String,
    pub file_size_bytes: u64,
    pub chunk_size: usize,
    inner: Mutex<StoreInner>,
    cv: Condvar,
}

impl DesktopStreamStore {
    pub fn new(stream_id: String, file_size_bytes: u64, chunk_size: usize) -> Arc<Self> {
        let safe_chunk = chunk_size.clamp(4096, 256 * 1024);
        Arc::new(Self {
            stream_id,
            file_size_bytes,
            chunk_size: safe_chunk,
            inner: Mutex::new(StoreInner {
                chunks: HashMap::new(),
                lru: VecDeque::new(),
                in_flight: HashMap::new(),
                total_received_bytes: 0,
                eof_end_offset: if file_size_bytes > 0 {
                    file_size_bytes
                } else {
                    u64::MAX
                },
                eof_seen: false,
                closed: false,
            }),
            cv: Condvar::new(),
        })
    }

    pub fn buffered_bytes(&self) -> u64 {
        self.inner
            .lock()
            .map(|g| g.total_received_bytes)
            .unwrap_or(0)
    }

    pub fn get_cached_chunk(&self, offset_bytes: u64) -> Option<Vec<u8>> {
        let g = self.inner.lock().ok()?;
        let idx = offset_bytes / self.chunk_size.max(1) as u64;
        g.chunks.get(&idx).cloned()
    }

    pub fn close(&self) {
        if let Ok(mut g) = self.inner.lock() {
            g.closed = true;
            g.chunks.clear();
            g.lru.clear();
            self.cv.notify_all();
        }
    }

    fn is_pinned(&self, chunk_idx: u64) -> bool {
        if chunk_idx < PINNED_EDGE_CHUNKS {
            return true;
        }
        if self.file_size_bytes > 0 {
            let total_chunks = self.file_size_bytes.div_ceil(self.chunk_size as u64);
            if total_chunks > PINNED_EDGE_CHUNKS && chunk_idx >= total_chunks - PINNED_EDGE_CHUNKS {
                return true;
            }
        }
        false
    }

    pub fn on_chunk_received(&self, stream_id: &str, offset_bytes: u64, data: Vec<u8>, eof: bool) {
        if stream_id != self.stream_id {
            return;
        }
        let chunk_idx = offset_bytes / (self.chunk_size as u64);
        if let Ok(mut g) = self.inner.lock() {
            if g.closed {
                return;
            }
            let data_len = data.len() as u64;
            g.in_flight.remove(&offset_bytes);
            if !g.chunks.contains_key(&chunk_idx) {
                g.total_received_bytes = g.total_received_bytes.saturating_add(data_len);
                g.chunks.insert(chunk_idx, data);
                if !self.is_pinned(chunk_idx) {
                    g.lru.push_back(chunk_idx);
                }
                while g.chunks.len() > MAX_CACHED_CHUNKS {
                    if let Some(evict) = g.lru.pop_front() {
                        if evict != chunk_idx && !self.is_pinned(evict) {
                            if let Some(removed) = g.chunks.remove(&evict) {
                                g.total_received_bytes =
                                    g.total_received_bytes.saturating_sub(removed.len() as u64);
                            }
                        }
                    } else {
                        break;
                    }
                }
            }
            if eof {
                g.eof_seen = true;
                g.eof_end_offset = g.eof_end_offset.min(offset_bytes.saturating_add(data_len));
            }
            self.cv.notify_all();
        }
    }

    pub fn read_at<F>(
        &self,
        offset: u64,
        dst: &mut [u8],
        request_chunk: &F,
    ) -> std::io::Result<usize>
    where
        F: Fn(u64, usize),
    {
        if dst.is_empty() {
            return Ok(0);
        }
        let chunk_sz = self.chunk_size as u64;
        let chunk_idx = offset / chunk_sz;
        let in_chunk = (offset % chunk_sz) as usize;
        let deadline = Instant::now() + CHUNK_WAIT_TIMEOUT;

        let mut g = self
            .inner
            .lock()
            .map_err(|_| std::io::Error::other("lock poisoned"))?;
        loop {
            if g.closed {
                return Ok(0);
            }
            let limit = if self.file_size_bytes > 0 {
                self.file_size_bytes.min(g.eof_end_offset)
            } else {
                g.eof_end_offset
            };
            if offset >= limit || (g.eof_seen && offset >= g.eof_end_offset) {
                return Ok(0);
            }

            // Collect pipelined prefetch requests (current missing chunk + sliding window ahead)
            let mut to_request = Vec::new();
            let now = Instant::now();
            let window_start = if g.chunks.contains_key(&chunk_idx) {
                1
            } else {
                0
            };
            for ahead in window_start..=PREFETCH_AHEAD_CHUNKS {
                let idx = chunk_idx + ahead as u64;
                let req_off = idx * chunk_sz;
                if req_off >= limit {
                    break;
                }
                if g.chunks.contains_key(&idx) {
                    continue;
                }
                let stale = g
                    .in_flight
                    .get(&req_off)
                    .is_none_or(|t| now.duration_since(*t).as_millis() >= CHUNK_RETRY_MS);
                if stale {
                    g.in_flight.insert(req_off, now);
                    to_request.push(req_off);
                }
            }

            if !to_request.is_empty() {
                drop(g);
                for req_off in to_request {
                    request_chunk(req_off, self.chunk_size);
                }
                g = self
                    .inner
                    .lock()
                    .map_err(|_| std::io::Error::other("lock poisoned"))?;
            }

            if let Some(chunk) = g.chunks.get(&chunk_idx) {
                if in_chunk >= chunk.len() {
                    return Ok(0);
                }
                let mut copied = dst.len().min(chunk.len() - in_chunk);
                dst[..copied].copy_from_slice(&chunk[in_chunk..in_chunk + copied]);
                let mut can_continue = chunk.len() == self.chunk_size;
                let mut next_idx = chunk_idx + 1;
                while can_continue && copied < dst.len() {
                    let Some(adj) = g.chunks.get(&next_idx) else {
                        break;
                    };
                    let take = (dst.len() - copied).min(adj.len());
                    if take == 0 {
                        break;
                    }
                    dst[copied..copied + take].copy_from_slice(&adj[..take]);
                    copied += take;
                    can_continue = adj.len() == self.chunk_size;
                    next_idx += 1;
                }
                return Ok(copied);
            }

            let rem = deadline.saturating_duration_since(Instant::now());
            if rem.is_zero() {
                return Err(std::io::Error::new(
                    std::io::ErrorKind::TimedOut,
                    "Stream chunk timed out",
                ));
            }
            let wait_for = rem.min(Duration::from_millis(250));
            let (guard, _) = self
                .cv
                .wait_timeout(g, wait_for)
                .map_err(|_| std::io::Error::other("condvar wait failed"))?;
            g = guard;
        }
    }
}

// ---------------------------------------------------------------------------
// Localhost Loopback HTTP/1.1 Range Server (127.0.0.1 only, token-authenticated)
// ---------------------------------------------------------------------------

pub struct LocalLoopbackStreamServer {
    pub url: String,
    stop: Arc<AtomicBool>,
}

impl LocalLoopbackStreamServer {
    pub fn start<F>(
        store: Arc<DesktopStreamStore>,
        ext: &str,
        mime_type: &str,
        request_chunk: F,
    ) -> std::io::Result<Self>
    where
        F: Fn(u64, usize) + Send + Sync + 'static,
    {
        let listener = TcpListener::bind("127.0.0.1:0")?;
        listener.set_nonblocking(true)?;
        let port = listener.local_addr()?.port();
        let token = generate_nonce_hex();
        let clean_ext: String = ext
            .chars()
            .filter(|c| c.is_ascii_alphanumeric())
            .collect::<String>()
            .to_lowercase();
        let final_ext = if clean_ext.is_empty() {
            "mp4".to_string()
        } else {
            clean_ext
        };
        let path_expected = format!("/stream/{token}/video.{final_ext}");
        let url = format!("http://127.0.0.1:{port}{path_expected}");

        let stop = Arc::new(AtomicBool::new(false));
        let stop_loop = stop.clone();
        let mime = if mime_type.trim().is_empty() {
            "video/mp4".to_string()
        } else {
            mime_type.to_string()
        };
        let req_fn = Arc::new(request_chunk);

        thread::spawn(move || {
            while !stop_loop.load(Ordering::Relaxed) {
                match listener.accept() {
                    Ok((stream, _)) => {
                        let _ = stream.set_nodelay(true);
                        let st = store.clone();
                        let exp = path_expected.clone();
                        let m = mime.clone();
                        let rf = req_fn.clone();
                        let stp = stop_loop.clone();
                        thread::spawn(move || {
                            let _ = serve_http_client(stream, &st, &exp, &m, &*rf, &stp);
                        });
                    }
                    Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                        thread::sleep(Duration::from_millis(2));
                    }
                    Err(_) => break,
                }
            }
        });

        Ok(Self { url, stop })
    }

    pub fn shutdown(&self) {
        self.stop.store(true, Ordering::Relaxed);
    }
}

impl Drop for LocalLoopbackStreamServer {
    fn drop(&mut self) {
        self.shutdown();
    }
}

fn serve_http_client<F>(
    mut stream: TcpStream,
    store: &DesktopStreamStore,
    expected_path: &str,
    mime_type: &str,
    request_chunk: &F,
    stop: &AtomicBool,
) -> std::io::Result<()>
where
    F: Fn(u64, usize),
{
    stream.set_nonblocking(false)?;
    let _ = stream.set_nodelay(true);
    let _ = stream.set_read_timeout(Some(Duration::from_secs(30)));
    let _ = stream.set_write_timeout(Some(Duration::from_secs(30)));

    let mut reader = BufReader::new(stream.try_clone()?);
    loop {
        if stop.load(Ordering::Relaxed) {
            break;
        }
        let mut req_line = String::new();
        if reader.read_line(&mut req_line)? == 0 {
            break;
        }
        let mut parts = req_line.split_whitespace();
        let method = parts.next().unwrap_or("");
        let target = parts.next().unwrap_or("");
        let target_path = target.split('?').next().unwrap_or("");

        let mut range_header: Option<String> = None;
        let mut close_conn = false;
        loop {
            let mut h = String::new();
            if reader.read_line(&mut h)? == 0 {
                break;
            }
            let trimmed = h.trim();
            if trimmed.is_empty() {
                break;
            }
            if let Some((k, v)) = trimmed.split_once(':') {
                let kl = k.trim().to_ascii_lowercase();
                if kl == "range" {
                    range_header = Some(v.trim().to_string());
                } else if kl == "connection" && v.to_ascii_lowercase().contains("close") {
                    close_conn = true;
                }
            }
        }

        if target_path != expected_path {
            let _ = stream.write_all(
                b"HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
            );
            break;
        }
        if method != "GET" && method != "HEAD" {
            let _ = stream.write_all(b"HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
            break;
        }

        let total = store.file_size_bytes;
        if total == 0 {
            let _ = stream.write_all(b"HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
            break;
        }

        let (status, start, end) = if let Some(rh) = range_header.as_deref() {
            match parse_http_range(rh, total) {
                Some((s, e)) => (206, s, e),
                None => {
                    let msg = format!("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */{total}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                    let _ = stream.write_all(msg.as_bytes());
                    break;
                }
            }
        } else {
            (200, 0, total - 1)
        };

        let content_len = end - start + 1;
        let conn_hdr = if close_conn { "close" } else { "keep-alive" };
        let hdr = if status == 206 {
            format!(
                "HTTP/1.1 206 Partial Content\r\nContent-Type: {mime_type}\r\nAccept-Ranges: bytes\r\nContent-Range: bytes {start}-{end}/{total}\r\nContent-Length: {content_len}\r\nConnection: {conn_hdr}\r\n\r\n"
            )
        } else {
            format!(
                "HTTP/1.1 200 OK\r\nContent-Type: {mime_type}\r\nAccept-Ranges: bytes\r\nContent-Length: {content_len}\r\nConnection: {conn_hdr}\r\n\r\n"
            )
        };
        stream.write_all(hdr.as_bytes())?;

        if method == "GET" {
            let mut pos = start;
            let mut remaining = content_len;
            let mut buf = vec![0u8; 256 * 1024];
            while remaining > 0 && !stop.load(Ordering::Relaxed) {
                let to_read = (remaining as usize).min(buf.len());
                let n = store.read_at(pos, &mut buf[..to_read], request_chunk)?;
                if n == 0 {
                    break;
                }
                stream.write_all(&buf[..n])?;
                pos += n as u64;
                remaining -= n as u64;
            }
        }
        stream.flush()?;
        if close_conn {
            break;
        }
    }
    Ok(())
}

pub fn parse_http_range(header: &str, total: u64) -> Option<(u64, u64)> {
    if total == 0 {
        return None;
    }
    let spec = header
        .trim()
        .strip_prefix("bytes=")?
        .split(',')
        .next()?
        .trim();
    let (s_str, e_str) = spec.split_once('-')?;
    if s_str.is_empty() {
        let suffix: u64 = e_str.trim().parse().ok()?;
        if suffix == 0 {
            return None;
        }
        let start = total.saturating_sub(suffix);
        return Some((start, total - 1));
    }
    let start: u64 = s_str.trim().parse().ok()?;
    if start >= total {
        return None;
    }
    let end = if e_str.trim().is_empty() {
        total - 1
    } else {
        e_str.trim().parse::<u64>().ok()?.min(total - 1)
    };
    if start > end {
        return None;
    }
    Some((start, end))
}

// ---------------------------------------------------------------------------
// Direct E2EE TCP (LAN + UPnP IGD) & STUN-Punched E2EE UDP Transport
// ---------------------------------------------------------------------------

pub enum DirectTransportMsg {
    Connected { peer_id: String, label: String },
    Frame { peer_id: String, cbor: Vec<u8> },
    UpdatedTcpOffer,
    UpdatedUdpOffer,
}

struct TcpPeerConn {
    tx: mpsc::Sender<Vec<u8>>,
    closed: Arc<AtomicBool>,
}

struct UdpOutboundMsg {
    plain: Vec<u8>,
    override_targets: Option<Vec<SocketAddr>>,
    pace_pause_ms: u64,
}

struct UdpPeerState {
    udp_tx: mpsc::Sender<UdpOutboundMsg>,
    recv_cipher: Arc<JamSessionCrypto>,
    peer_auth_token: String,
    stream_secret_b64: String,
    known_endpoints: Mutex<HashSet<String>>,
    target: Mutex<Option<SocketAddr>>,
    authenticated: AtomicBool,
    last_auth_reply: Mutex<Option<Instant>>,
    closed: Arc<AtomicBool>,
}

struct UdpFragBuf {
    total_len: usize,
    frag_count: usize,
    eof: bool,
    created: Instant,
    parts: Vec<Option<Vec<u8>>>,
    received: usize,
}

pub struct DesktopDirectTransport {
    local_uid: String,
    relay_only: bool,
    tcp_port: u16,
    tcp_auth_token: String,
    tcp_secret: Vec<u8>,
    upnp_public_endpoint: Arc<Mutex<Option<String>>>,
    udp_socket: Option<UdpSocket>,
    udp_port: u16,
    udp_auth_token: String,
    udp_secret: Vec<u8>,
    udp_public_endpoint: Arc<Mutex<Option<String>>>,
    tcp_peers: Arc<Mutex<HashMap<String, TcpPeerConn>>>,
    udp_peers: Arc<Mutex<HashMap<String, Arc<UdpPeerState>>>>,
    tx_events: mpsc::Sender<DirectTransportMsg>,
    closed: Arc<AtomicBool>,
}

impl DesktopDirectTransport {
    pub fn start(
        local_uid: String,
        relay_only: bool,
        tx_events: mpsc::Sender<DirectTransportMsg>,
    ) -> Self {
        let closed = Arc::new(AtomicBool::new(false));
        let tcp_peers: Arc<Mutex<HashMap<String, TcpPeerConn>>> =
            Arc::new(Mutex::new(HashMap::new()));
        let udp_peers: Arc<Mutex<HashMap<String, Arc<UdpPeerState>>>> =
            Arc::new(Mutex::new(HashMap::new()));
        let upnp_public_endpoint: Arc<Mutex<Option<String>>> = Arc::new(Mutex::new(None));
        let udp_public_endpoint: Arc<Mutex<Option<String>>> = Arc::new(Mutex::new(None));

        let mut tcp_port = 0u16;
        let tcp_auth_token = generate_nonce_hex();
        let tcp_secret = random_32_bytes();

        let mut udp_port = 0u16;
        let udp_auth_token = generate_nonce_hex();
        let udp_secret = random_32_bytes();
        let mut udp_sock_opt: Option<UdpSocket> = None;

        if !relay_only {
            if let Ok(listener) = TcpListener::bind("0.0.0.0:0") {
                if let Ok(addr) = listener.local_addr() {
                    tcp_port = addr.port();
                    let _ = listener.set_nonblocking(true);
                    let cl = closed.clone();
                    let sec = tcp_secret.clone();
                    let tok = tcp_auth_token.clone();
                    let tp = tcp_peers.clone();
                    let ev = tx_events.clone();
                    thread::spawn(move || {
                        while !cl.load(Ordering::Relaxed) {
                            match listener.accept() {
                                Ok((sock, remote)) => {
                                    let sec_c = sec.clone();
                                    let tok_c = tok.clone();
                                    let tp_c = tp.clone();
                                    let ev_c = ev.clone();
                                    let cl_c = cl.clone();
                                    thread::spawn(move || {
                                        handle_incoming_tcp(
                                            sock, remote, &sec_c, &tok_c, tp_c, ev_c, cl_c,
                                        );
                                    });
                                }
                                Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                                    thread::sleep(Duration::from_millis(2));
                                }
                                Err(_) => break,
                            }
                        }
                    });

                    // Async UPnP IGD port mapping (best-effort for cross-network direct TCP)
                    let upnp_ep = upnp_public_endpoint.clone();
                    let ev_upnp = tx_events.clone();
                    let cl_upnp = closed.clone();
                    thread::spawn(move || {
                        if let Some(local_ip) = primary_lan_ipv4() {
                            if let Some(ext_ip) = try_upnp_map_port(&local_ip, tcp_port) {
                                if !cl_upnp.load(Ordering::Relaxed) {
                                    if let Ok(mut g) = upnp_ep.lock() {
                                        *g = Some(format!("{ext_ip}:{tcp_port}"));
                                    }
                                    let _ = ev_upnp.send(DirectTransportMsg::UpdatedTcpOffer);
                                }
                            }
                        }
                    });
                }
            }

            if let Ok(ds) = UdpSocket::bind("0.0.0.0:0") {
                if let Ok(addr) = ds.local_addr() {
                    udp_port = addr.port();
                    let _ = ds.set_read_timeout(Some(Duration::from_millis(250)));
                    if let Ok(ds_recv) = ds.try_clone() {
                        let cl = closed.clone();
                        let up = udp_peers.clone();
                        let ev = tx_events.clone();
                        let own_tok = udp_auth_token.clone();
                        let stun_ep = udp_public_endpoint.clone();
                        let mut stun_txn = [0u8; 12];
                        let r = random_32_bytes();
                        stun_txn.copy_from_slice(&r[..12]);
                        let ds_stun = ds.try_clone().ok();
                        let stun_ep_probe = stun_ep.clone();
                        thread::spawn(move || {
                            if let Some(s) = ds_stun {
                                let mut req = Vec::with_capacity(20);
                                req.extend_from_slice(&[
                                    0x00, 0x01, 0x00, 0x00, 0x21, 0x12, 0xA4, 0x42,
                                ]);
                                req.extend_from_slice(&stun_txn);
                                // Query all STUN servers concurrently so public endpoint resolution
                                // does not wait through sequential 250ms delays.
                                for srv in [
                                    "stun.l.google.com:19302",
                                    "stun.cloudflare.com:3478",
                                    "stun1.l.google.com:19302",
                                ] {
                                    if stun_ep_probe.lock().ok().and_then(|g| g.clone()).is_some() {
                                        break;
                                    }
                                    let _ = s.send_to(&req, srv);
                                }
                            }
                        });
                        thread::spawn(move || {
                            udp_recv_loop(ds_recv, cl, up, ev, own_tok, stun_txn, stun_ep);
                        });
                    }
                    udp_sock_opt = Some(ds);
                }
            }
        }

        Self {
            local_uid,
            relay_only,
            tcp_port,
            tcp_auth_token,
            tcp_secret,
            upnp_public_endpoint,
            udp_socket: udp_sock_opt,
            udp_port,
            udp_auth_token,
            udp_secret,
            udp_public_endpoint,
            tcp_peers,
            udp_peers,
            tx_events,
            closed,
        }
    }

    pub fn build_tcp_offer(&self) -> Option<DirectOfferPayload> {
        if self.relay_only || self.tcp_port == 0 {
            return None;
        }
        let mut endpoints = Vec::new();
        for ip in enumerate_lan_ipv4s() {
            endpoints.push(format!("{ip}:{}", self.tcp_port));
        }
        if let Ok(g) = self.upnp_public_endpoint.lock() {
            if let Some(pub_ep) = &*g {
                if !endpoints.contains(pub_ep) {
                    endpoints.push(pub_ep.clone());
                }
            }
        }
        if endpoints.is_empty() {
            return None;
        }
        Some(DirectOfferPayload {
            endpoints,
            auth_token_hex: self.tcp_auth_token.clone(),
            stream_secret_b64: B64.encode(&self.tcp_secret),
        })
    }

    pub fn build_udp_offer(&self) -> Option<UdpOfferPayload> {
        if self.relay_only || self.udp_port == 0 {
            return None;
        }
        let mut endpoints = Vec::new();
        if let Ok(g) = self.udp_public_endpoint.lock() {
            if let Some(pub_ep) = &*g {
                endpoints.push(pub_ep.clone());
            }
        }
        for ip in enumerate_lan_ipv4s() {
            let ep = format!("{ip}:{}", self.udp_port);
            if !endpoints.contains(&ep) {
                endpoints.push(ep);
            }
        }
        if endpoints.is_empty() {
            return None;
        }
        Some(UdpOfferPayload {
            endpoints,
            auth_token_hex: self.udp_auth_token.clone(),
            stream_secret_b64: B64.encode(&self.udp_secret),
        })
    }

    pub fn on_tcp_offer(&self, peer_id: &str, offer: DirectOfferPayload, is_host: bool) {
        if self.relay_only || self.closed.load(Ordering::Relaxed) || offer.endpoints.is_empty() {
            return;
        }
        if self.is_tcp_connected(peer_id) {
            return;
        }
        let Ok(secret) = B64.decode(&offer.stream_secret_b64) else {
            return;
        };
        if secret.len() < 16 || offer.auth_token_hex.is_empty() {
            return;
        }
        let mut addrs: Vec<SocketAddr> = offer
            .endpoints
            .iter()
            .filter_map(|ep| ep.parse::<SocketAddr>().ok())
            .collect();
        addrs.sort_by_key(|a| {
            if is_private_ip(&a.ip().to_string()) {
                0
            } else {
                1
            }
        });
        addrs.dedup();
        if addrs.is_empty() {
            return;
        }

        let peer_id = peer_id.to_string();
        let auth_token = offer.auth_token_hex;
        let local_uid = self.local_uid.clone();
        let tp = self.tcp_peers.clone();
        let ev = self.tx_events.clone();
        let cl = self.closed.clone();

        thread::spawn(move || {
            if is_host {
                thread::sleep(Duration::from_millis(100));
            }
            if cl.load(Ordering::Relaxed) {
                return;
            }
            if tp.lock().ok().is_some_and(|g| {
                g.get(&peer_id)
                    .is_some_and(|c| !c.closed.load(Ordering::Relaxed))
            }) {
                return;
            }
            for addr in addrs.into_iter().take(8) {
                let peer_id_c = peer_id.clone();
                let auth_token_c = auth_token.clone();
                let local_uid_c = local_uid.clone();
                let secret_c = secret.clone();
                let tp_c = tp.clone();
                let ev_c = ev.clone();
                let cl_c = cl.clone();
                thread::spawn(move || {
                    if cl_c.load(Ordering::Relaxed) {
                        return;
                    }
                    if tp_c.lock().ok().is_some_and(|g| {
                        g.get(&peer_id_c)
                            .is_some_and(|c| !c.closed.load(Ordering::Relaxed))
                    }) {
                        return;
                    }
                    let Ok(stream) = TcpStream::connect_timeout(&addr, Duration::from_millis(1800))
                    else {
                        return;
                    };
                    if cl_c.load(Ordering::Relaxed)
                        || tp_c.lock().ok().is_some_and(|g| {
                            g.get(&peer_id_c)
                                .is_some_and(|c| !c.closed.load(Ordering::Relaxed))
                        })
                    {
                        return;
                    }
                    let _ = stream.set_nodelay(true);
                    let _ = stream.set_read_timeout(Some(Duration::from_secs(10)));
                    let _ = stream.set_write_timeout(Some(Duration::from_secs(10)));
                    let Ok(cipher) = create_stream_cipher(JamRole::Guest, secret_c) else {
                        return;
                    };

                    let Ok(mut reader) = stream.try_clone() else {
                        return;
                    };
                    let mut writer = stream;
                    let auth_msg = format!("{local_uid_c}|{auth_token_c}");
                    let Ok(enc_auth) = cipher.encrypt_frame(auth_msg.into_bytes()) else {
                        return;
                    };
                    if write_tcp_packet(&mut writer, &enc_auth, true).is_err() {
                        return;
                    }
                    let Ok(Some(resp_enc)) = read_tcp_packet(&mut reader) else {
                        return;
                    };
                    let Ok(resp_dec) = cipher.decrypt_frame(resp_enc) else {
                        return;
                    };
                    if resp_dec.plaintext != b"GX_TCP_OK" {
                        return;
                    }
                    let _ = reader.set_read_timeout(None);
                    let is_lan = is_private_ip(&addr.ip().to_string());
                    let label = if is_lan {
                        "Direct E2EE · LAN"
                    } else {
                        "Direct E2EE · P2P"
                    }
                    .to_string();
                    spawn_tcp_peer_io(peer_id_c, writer, reader, cipher, label, tp_c, ev_c, cl_c);
                });
            }
        });
    }

    pub fn on_udp_offer(&self, peer_id: &str, offer: UdpOfferPayload) {
        if self.relay_only || self.closed.load(Ordering::Relaxed) || offer.endpoints.is_empty() {
            return;
        }
        let Some(ds) = self.udp_socket.as_ref().and_then(|s| s.try_clone().ok()) else {
            return;
        };
        let Ok(secret) = B64.decode(&offer.stream_secret_b64) else {
            return;
        };
        if secret.len() < 16 {
            return;
        }

        let existing = self.udp_peers.lock().ok().and_then(|g| {
            g.get(peer_id)
                .filter(|s| {
                    s.stream_secret_b64 == offer.stream_secret_b64
                        && s.peer_auth_token == offer.auth_token_hex
                })
                .cloned()
        });

        let state = if let Some(st) = existing {
            st
        } else {
            let Ok(send_cipher) = create_stream_cipher(JamRole::Guest, secret) else {
                return;
            };
            let Ok(recv_cipher) = create_stream_cipher(JamRole::Host, self.udp_secret.clone())
            else {
                return;
            };
            let (udp_tx, udp_rx) = mpsc::channel::<UdpOutboundMsg>();
            let peer_closed = Arc::new(AtomicBool::new(false));
            let st = Arc::new(UdpPeerState {
                udp_tx,
                recv_cipher,
                peer_auth_token: offer.auth_token_hex.clone(),
                stream_secret_b64: offer.stream_secret_b64.clone(),
                known_endpoints: Mutex::new(HashSet::new()),
                target: Mutex::new(None),
                authenticated: AtomicBool::new(false),
                last_auth_reply: Mutex::new(None),
                closed: peer_closed.clone(),
            });
            if let Ok(ds_w) = ds.try_clone() {
                let st_w = st.clone();
                let cl_w = self.closed.clone();
                thread::spawn(move || {
                    while !cl_w.load(Ordering::Relaxed) && !st_w.closed.load(Ordering::Relaxed) {
                        match udp_rx.recv_timeout(Duration::from_millis(250)) {
                            Ok(msg) => {
                                let targets = match msg.override_targets {
                                    Some(list) => list,
                                    None => st_w
                                        .target
                                        .lock()
                                        .ok()
                                        .and_then(|g| *g)
                                        .map(|a| vec![a])
                                        .unwrap_or_default(),
                                };
                                if targets.is_empty() {
                                    continue;
                                }
                                let Ok(enc) = send_cipher.encrypt_frame(msg.plain) else {
                                    continue;
                                };
                                for addr in targets {
                                    let _ = ds_w.send_to(&enc, addr);
                                }
                                if msg.pace_pause_ms > 0 {
                                    thread::sleep(Duration::from_millis(msg.pace_pause_ms));
                                }
                            }
                            Err(mpsc::RecvTimeoutError::Timeout) => continue,
                            Err(mpsc::RecvTimeoutError::Disconnected) => break,
                        }
                    }
                });
            }
            if let Ok(mut g) = self.udp_peers.lock() {
                if let Some(prev) = g.insert(peer_id.to_string(), st.clone()) {
                    prev.closed.store(true, Ordering::Relaxed);
                }
            }
            st
        };

        let is_authed = state.authenticated.load(Ordering::Relaxed);
        let addrs: Vec<SocketAddr> = {
            let mut known = state.known_endpoints.lock().ok();
            offer
                .endpoints
                .iter()
                .filter_map(|e| {
                    let is_new = known.as_mut().is_none_or(|set| set.insert(e.clone()));
                    if !is_authed || is_new {
                        e.parse().ok()
                    } else {
                        None
                    }
                })
                .collect()
        };
        if addrs.is_empty() {
            return;
        }

        let cl = self.closed.clone();
        let tp = self.tcp_peers.clone();
        let up = self.udp_peers.clone();
        let pid = peer_id.to_string();
        thread::spawn(move || {
            let mut punch = Vec::with_capacity(1 + offer.auth_token_hex.len());
            punch.push(UDP_MAGIC_AUTH);
            punch.extend_from_slice(offer.auth_token_hex.as_bytes());
            for attempt in 0..10 {
                let active_same = up
                    .lock()
                    .ok()
                    .is_some_and(|g| g.get(&pid).is_some_and(|cur| Arc::ptr_eq(cur, &state)));
                if !active_same
                    || cl.load(Ordering::Relaxed)
                    || (state.authenticated.load(Ordering::Relaxed) && attempt >= 2)
                    || tp.lock().ok().is_some_and(|g| g.contains_key(&pid))
                {
                    break;
                }
                if state
                    .udp_tx
                    .send(UdpOutboundMsg {
                        plain: punch.clone(),
                        override_targets: Some(addrs.clone()),
                        pace_pause_ms: 0,
                    })
                    .is_err()
                {
                    break;
                }
                thread::sleep(Duration::from_millis(180));
            }
        });
    }

    pub fn is_tcp_connected(&self, peer_id: &str) -> bool {
        self.tcp_peers.lock().ok().is_some_and(|g| {
            g.get(peer_id)
                .is_some_and(|c| !c.closed.load(Ordering::Relaxed))
        })
    }

    pub fn is_direct_connected(&self, peer_id: &str) -> bool {
        if self.is_tcp_connected(peer_id) {
            return true;
        }
        self.udp_peers.lock().ok().is_some_and(|g| {
            g.get(peer_id)
                .is_some_and(|u| u.authenticated.load(Ordering::Relaxed))
        })
    }

    pub fn send_frame(&self, peer_id: &str, frame: &JamFrame) -> bool {
        let Ok(cbor) = encode_cbor(frame) else {
            return false;
        };
        if let Ok(mut g) = self.tcp_peers.lock() {
            if let Some(conn) = g.get(peer_id) {
                if !conn.closed.load(Ordering::Relaxed) && conn.tx.send(cbor.clone()).is_ok() {
                    return true;
                }
                conn.closed.store(true, Ordering::Relaxed);
                g.remove(peer_id);
            }
        }
        let udp_state = self
            .udp_peers
            .lock()
            .ok()
            .and_then(|g| g.get(peer_id).cloned());
        if self.udp_socket.is_some() {
            if let Some(st) = udp_state {
                if st.authenticated.load(Ordering::Relaxed)
                    && st.target.lock().ok().and_then(|g| *g).is_some()
                {
                    if frame.frame_type == JamFrameType::STREAM_DATA {
                        if let Ok(chunk) = decode_cbor::<StreamChunkDataPayload>(&frame.payload) {
                            if chunk.data.len() > UDP_FRAG_BYTES {
                                let frag_count = chunk.data.len().div_ceil(UDP_FRAG_BYTES);
                                for (idx, slice) in chunk.data.chunks(UDP_FRAG_BYTES).enumerate() {
                                    let Ok(fp) = encode_cbor(&UdpChunkFragmentPayload {
                                        stream_id: chunk.stream_id.clone(),
                                        offset_bytes: chunk.offset_bytes,
                                        total_len: chunk.data.len() as i32,
                                        frag_idx: idx as i32,
                                        frag_count: frag_count as i32,
                                        data: slice.to_vec(),
                                        eof: chunk.eof,
                                    }) else {
                                        return false;
                                    };
                                    let mut msg = Vec::with_capacity(1 + fp.len());
                                    msg.push(UDP_MAGIC_FRAG);
                                    msg.extend_from_slice(&fp);
                                    let pace_pause_ms = if (idx + 1) % 24 == 0 { 1 } else { 0 };
                                    if st
                                        .udp_tx
                                        .send(UdpOutboundMsg {
                                            plain: msg,
                                            override_targets: None,
                                            pace_pause_ms,
                                        })
                                        .is_err()
                                    {
                                        return false;
                                    }
                                }
                                return true;
                            }
                        }
                    }
                    let mut msg = Vec::with_capacity(1 + cbor.len());
                    msg.push(UDP_MAGIC_DATA);
                    msg.extend_from_slice(&cbor);
                    return st
                        .udp_tx
                        .send(UdpOutboundMsg {
                            plain: msg,
                            override_targets: None,
                            pace_pause_ms: 0,
                        })
                        .is_ok();
                }
            }
        }
        false
    }

    pub fn remove_peer(&self, peer_id: &str) {
        if let Ok(mut g) = self.tcp_peers.lock() {
            if let Some(c) = g.remove(peer_id) {
                c.closed.store(true, Ordering::Relaxed);
            }
        }
        if let Ok(mut g) = self.udp_peers.lock() {
            g.remove(peer_id);
        }
    }

    pub fn shutdown(&self) {
        self.closed.store(true, Ordering::Relaxed);
        if let Ok(mut g) = self.tcp_peers.lock() {
            for (_, c) in g.drain() {
                c.closed.store(true, Ordering::Relaxed);
            }
        }
        if let Ok(mut g) = self.udp_peers.lock() {
            for (_, st) in g.drain() {
                st.closed.store(true, Ordering::Relaxed);
            }
        }
    }
}

impl Drop for DesktopDirectTransport {
    fn drop(&mut self) {
        self.shutdown();
    }
}

fn handle_incoming_tcp(
    stream: TcpStream,
    remote: SocketAddr,
    tcp_secret: &[u8],
    expected_token: &str,
    tp: Arc<Mutex<HashMap<String, TcpPeerConn>>>,
    ev: mpsc::Sender<DirectTransportMsg>,
    cl: Arc<AtomicBool>,
) {
    let _ = stream.set_nonblocking(false);
    let _ = stream.set_nodelay(true);
    let _ = stream.set_read_timeout(Some(Duration::from_secs(5)));
    let _ = stream.set_write_timeout(Some(Duration::from_secs(5)));
    let Ok(mut reader) = stream.try_clone() else {
        return;
    };
    let mut writer = stream;

    let Ok(Some(first_enc)) = read_tcp_packet(&mut reader) else {
        return;
    };
    let Ok(cipher) = create_stream_cipher(JamRole::Host, tcp_secret.to_vec()) else {
        return;
    };
    let Ok(first_dec) = cipher.decrypt_frame(first_enc) else {
        return;
    };
    let Ok(auth_str) = String::from_utf8(first_dec.plaintext) else {
        return;
    };
    let Some((peer_id, token)) = auth_str.split_once('|') else {
        return;
    };
    if peer_id.is_empty() || token != expected_token {
        return;
    }
    let Ok(ok_enc) = cipher.encrypt_frame(b"GX_TCP_OK".to_vec()) else {
        return;
    };
    if write_tcp_packet(&mut writer, &ok_enc, true).is_err() {
        return;
    }
    let _ = reader.set_read_timeout(None);
    let is_lan = is_private_ip(&remote.ip().to_string());
    let label = if is_lan {
        "Direct E2EE · LAN"
    } else {
        "Direct E2EE · P2P"
    }
    .to_string();
    spawn_tcp_peer_io(
        peer_id.to_string(),
        writer,
        reader,
        cipher,
        label,
        tp,
        ev,
        cl,
    );
}

#[allow(clippy::too_many_arguments)]
fn spawn_tcp_peer_io(
    peer_id: String,
    writer: TcpStream,
    reader: TcpStream,
    cipher: Arc<JamSessionCrypto>,
    label: String,
    tp: Arc<Mutex<HashMap<String, TcpPeerConn>>>,
    ev: mpsc::Sender<DirectTransportMsg>,
    cl: Arc<AtomicBool>,
) {
    let (tx, rx) = mpsc::channel::<Vec<u8>>();
    let conn_closed = Arc::new(AtomicBool::new(false));
    {
        let Ok(mut g) = tp.lock() else { return };
        if g.get(&peer_id)
            .is_some_and(|c| !c.closed.load(Ordering::Relaxed))
        {
            return;
        }
        g.insert(
            peer_id.clone(),
            TcpPeerConn {
                tx,
                closed: conn_closed.clone(),
            },
        );
    }

    let _ = ev.send(DirectTransportMsg::Connected {
        peer_id: peer_id.clone(),
        label,
    });

    let c_w = cipher.clone();
    let cl_w = cl.clone();
    let cc_w = conn_closed.clone();
    thread::spawn(move || {
        let mut buf_writer = BufWriter::with_capacity(262_144, writer);
        while !cl_w.load(Ordering::Relaxed) && !cc_w.load(Ordering::Relaxed) {
            match rx.recv_timeout(Duration::from_millis(250)) {
                Ok(first_plain) => {
                    let mut cur = Some(first_plain);
                    let mut write_ok = true;
                    while let Some(plain) = cur {
                        let Ok(enc) = c_w.encrypt_frame(plain) else {
                            write_ok = false;
                            break;
                        };
                        if write_tcp_packet(&mut buf_writer, &enc, false).is_err() {
                            write_ok = false;
                            break;
                        }
                        cur = rx.try_recv().ok();
                    }
                    if !write_ok || buf_writer.flush().is_err() {
                        break;
                    }
                }
                Err(mpsc::RecvTimeoutError::Timeout) => continue,
                Err(mpsc::RecvTimeoutError::Disconnected) => break,
            }
        }
        cc_w.store(true, Ordering::Relaxed);
    });

    thread::spawn(move || {
        let mut buf_reader = BufReader::with_capacity(262_144, reader);
        while !cl.load(Ordering::Relaxed) && !conn_closed.load(Ordering::Relaxed) {
            match read_tcp_packet(&mut buf_reader) {
                Ok(Some(enc)) => {
                    if let Ok(dec) = cipher.decrypt_frame(enc) {
                        let _ = ev.send(DirectTransportMsg::Frame {
                            peer_id: peer_id.clone(),
                            cbor: dec.plaintext,
                        });
                    } else {
                        break;
                    }
                }
                _ => break,
            }
        }
        conn_closed.store(true, Ordering::Relaxed);
        if let Ok(mut g) = tp.lock() {
            if g.get(&peer_id)
                .is_some_and(|c| Arc::ptr_eq(&c.closed, &conn_closed))
            {
                g.remove(&peer_id);
            }
        }
    });
}

fn udp_recv_loop(
    ds: UdpSocket,
    cl: Arc<AtomicBool>,
    udp_peers: Arc<Mutex<HashMap<String, Arc<UdpPeerState>>>>,
    ev: mpsc::Sender<DirectTransportMsg>,
    own_auth_token: String,
    stun_txn: [u8; 12],
    stun_ep: Arc<Mutex<Option<String>>>,
) {
    let mut buf = [0u8; 2048];
    let mut frags: HashMap<String, UdpFragBuf> = HashMap::new();
    let mut addr_cache: HashMap<SocketAddr, (String, Arc<UdpPeerState>)> = HashMap::new();
    while !cl.load(Ordering::Relaxed) {
        let Ok((n, sender)) = ds.recv_from(&mut buf) else {
            continue;
        };
        let pkt = &buf[..n];
        if pkt.len() >= 20 && pkt[0] == 0x01 && pkt[1] == 0x01 {
            if let Some(mapped) = parse_stun_response(pkt, &stun_txn) {
                if let Ok(mut g) = stun_ep.lock() {
                    if g.as_deref() != Some(&mapped) {
                        *g = Some(mapped);
                        let _ = ev.send(DirectTransportMsg::UpdatedUdpOffer);
                    }
                }
            }
            continue;
        }

        let mut matched: Option<(String, Arc<UdpPeerState>, Vec<u8>)> = None;
        if let Some((cached_pid, cached_st)) = addr_cache.get(&sender) {
            if !cached_st.closed.load(Ordering::Relaxed) {
                if let Ok(dec) = cached_st.recv_cipher.decrypt_frame(pkt.to_vec()) {
                    if !dec.plaintext.is_empty() {
                        matched = Some((cached_pid.clone(), cached_st.clone(), dec.plaintext));
                    }
                }
            }
            if matched.is_none() {
                addr_cache.remove(&sender);
            }
        }
        if matched.is_none() {
            let peers_snapshot: Vec<(String, Arc<UdpPeerState>)> = udp_peers
                .lock()
                .map(|g| g.iter().map(|(k, v)| (k.clone(), v.clone())).collect())
                .unwrap_or_default();
            for (peer_id, st) in peers_snapshot {
                let Ok(dec) = st.recv_cipher.decrypt_frame(pkt.to_vec()) else {
                    continue;
                };
                if dec.plaintext.is_empty() {
                    continue;
                }
                addr_cache.insert(sender, (peer_id.clone(), st.clone()));
                matched = Some((peer_id, st, dec.plaintext));
                break;
            }
        }
        if let Some((peer_id, st, plain)) = matched {
            match plain[0] {
                UDP_MAGIC_AUTH => {
                    if let Ok(tok) = std::str::from_utf8(&plain[1..]) {
                        if tok == own_auth_token {
                            let prev_target = st.target.lock().ok().and_then(|g| *g);
                            if let Ok(mut tg) = st.target.lock() {
                                *tg = Some(sender);
                            }
                            let first_auth = !st.authenticated.swap(true, Ordering::Relaxed);
                            let should_reply = first_auth
                                || (prev_target != Some(sender)
                                    && st.last_auth_reply.lock().ok().is_some_and(|t| {
                                        t.is_none_or(|last| {
                                            last.elapsed() >= Duration::from_millis(250)
                                        })
                                    }));
                            if should_reply {
                                if let Ok(mut lr) = st.last_auth_reply.lock() {
                                    *lr = Some(Instant::now());
                                }
                                let mut reply = Vec::with_capacity(1 + st.peer_auth_token.len());
                                reply.push(UDP_MAGIC_AUTH);
                                reply.extend_from_slice(st.peer_auth_token.as_bytes());
                                let _ = st.udp_tx.send(UdpOutboundMsg {
                                    plain: reply,
                                    override_targets: Some(vec![sender]),
                                    pace_pause_ms: 0,
                                });
                            }
                            if first_auth {
                                let _ = ev.send(DirectTransportMsg::Connected {
                                    peer_id: peer_id.clone(),
                                    label: "Direct E2EE · UDP P2P".into(),
                                });
                            }
                        }
                    }
                }
                UDP_MAGIC_DATA => {
                    if let Ok(mut tg) = st.target.lock() {
                        *tg = Some(sender);
                    }
                    if !st.authenticated.swap(true, Ordering::Relaxed) {
                        let _ = ev.send(DirectTransportMsg::Connected {
                            peer_id: peer_id.clone(),
                            label: "Direct E2EE · UDP P2P".into(),
                        });
                    }
                    let _ = ev.send(DirectTransportMsg::Frame {
                        peer_id,
                        cbor: plain[1..].to_vec(),
                    });
                }
                UDP_MAGIC_FRAG => {
                    if let Ok(mut tg) = st.target.lock() {
                        *tg = Some(sender);
                    }
                    if !st.authenticated.swap(true, Ordering::Relaxed) {
                        let _ = ev.send(DirectTransportMsg::Connected {
                            peer_id: peer_id.clone(),
                            label: "Direct E2EE · UDP P2P".into(),
                        });
                    }
                    if let Ok(frag) = decode_cbor::<UdpChunkFragmentPayload>(&plain[1..]) {
                        let fc = frag.frag_count as usize;
                        let fi = frag.frag_idx as usize;
                        if frag.frag_count > 0
                            && fc <= 2048
                            && frag.frag_idx >= 0
                            && fi < fc
                            && frag.total_len > 0
                            && (frag.total_len as usize) <= MAX_TCP_FRAME_BYTES
                        {
                            if frags.len() > 512 {
                                frags.retain(|_, v| v.created.elapsed() < Duration::from_secs(4));
                            }
                            let key = format!("{peer_id}|{}|{}", frag.stream_id, frag.offset_bytes);
                            let entry = frags.entry(key.clone()).or_insert_with(|| UdpFragBuf {
                                total_len: frag.total_len as usize,
                                frag_count: fc,
                                eof: frag.eof,
                                created: Instant::now(),
                                parts: vec![None; fc],
                                received: 0,
                            });
                            if entry.parts[fi].is_none() {
                                entry.parts[fi] = Some(frag.data);
                                entry.received += 1;
                            }
                            if entry.received >= entry.frag_count {
                                if let Some(done) = frags.remove(&key) {
                                    let mut assembled = Vec::with_capacity(done.total_len);
                                    for p in done.parts.into_iter().flatten() {
                                        assembled.extend_from_slice(&p);
                                    }
                                    assembled.truncate(done.total_len);
                                    if let Ok(cp) = encode_cbor(&StreamChunkDataPayload {
                                        stream_id: frag.stream_id,
                                        offset_bytes: frag.offset_bytes,
                                        data: assembled,
                                        eof: done.eof,
                                    }) {
                                        let frame = JamFrame {
                                            v: 1,
                                            seq: 0,
                                            frame_type: JamFrameType::STREAM_DATA,
                                            sent_at: 0,
                                            payload: cp,
                                        };
                                        if let Ok(cbor) = encode_cbor(&frame) {
                                            let _ = ev
                                                .send(DirectTransportMsg::Frame { peer_id, cbor });
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                _ => {}
            }
        }
    }
}

fn write_tcp_packet<W: Write>(writer: &mut W, bytes: &[u8], flush: bool) -> std::io::Result<()> {
    let len = (bytes.len() as u32).to_be_bytes();
    writer.write_all(&len)?;
    writer.write_all(bytes)?;
    if flush {
        writer.flush()?;
    }
    Ok(())
}

fn read_tcp_packet<R: Read>(reader: &mut R) -> std::io::Result<Option<Vec<u8>>> {
    let mut len_buf = [0u8; 4];
    match reader.read_exact(&mut len_buf) {
        Ok(()) => {}
        Err(ref e) if e.kind() == std::io::ErrorKind::UnexpectedEof => return Ok(None),
        Err(e) => return Err(e),
    }
    let len = u32::from_be_bytes(len_buf) as usize;
    if len == 0 || len > MAX_TCP_FRAME_BYTES {
        return Err(std::io::Error::new(
            std::io::ErrorKind::InvalidData,
            "invalid frame size",
        ));
    }
    let mut buf = vec![0u8; len];
    reader.read_exact(&mut buf)?;
    Ok(Some(buf))
}

fn parse_stun_response(pkt: &[u8], expected_txn: &[u8; 12]) -> Option<String> {
    if pkt.len() < 20 {
        return None;
    }
    let msg_type = u16::from_be_bytes([pkt[0], pkt[1]]);
    let msg_len = u16::from_be_bytes([pkt[2], pkt[3]]) as usize;
    let cookie = u32::from_be_bytes([pkt[4], pkt[5], pkt[6], pkt[7]]);
    if msg_type != 0x0101 || cookie != 0x2112_A442 || &pkt[8..20] != expected_txn {
        return None;
    }
    let end = pkt.len().min(20 + msg_len);
    let mut pos = 20;
    while pos + 4 <= end {
        let atype = u16::from_be_bytes([pkt[pos], pkt[pos + 1]]);
        let alen = u16::from_be_bytes([pkt[pos + 2], pkt[pos + 3]]) as usize;
        let v = pos + 4;
        if v + alen > end {
            break;
        }
        if (atype == 0x0020 || atype == 0x0001) && alen >= 8 && pkt[v + 1] == 0x01 {
            let raw_port = u16::from_be_bytes([pkt[v + 2], pkt[v + 3]]);
            let port = if atype == 0x0020 {
                raw_port ^ 0x2112
            } else {
                raw_port
            };
            let mut ip = [pkt[v + 4], pkt[v + 5], pkt[v + 6], pkt[v + 7]];
            if atype == 0x0020 {
                let c = [0x21, 0x12, 0xA4, 0x42];
                for i in 0..4 {
                    ip[i] ^= c[i];
                }
            }
            if port > 0 {
                return Some(format!("{}.{}.{}.{}:{port}", ip[0], ip[1], ip[2], ip[3]));
            }
        }
        pos = v + ((alen + 3) & !3);
    }
    None
}

fn primary_lan_ipv4() -> Option<String> {
    for target in ["8.8.8.8:80", "1.1.1.1:80"] {
        if let Ok(s) = UdpSocket::bind("0.0.0.0:0") {
            if s.connect(target).is_ok() {
                if let Ok(SocketAddr::V4(v4)) = s.local_addr() {
                    let ip = v4.ip();
                    if !ip.is_loopback() && !ip.is_link_local() {
                        return Some(ip.to_string());
                    }
                }
            }
        }
    }
    None
}

fn enumerate_lan_ipv4s() -> Vec<String> {
    let mut seen = HashSet::new();
    let mut primary = Vec::new();
    let mut other = Vec::new();
    for target in [
        "8.8.8.8:80",
        "1.1.1.1:80",
        "192.168.1.1:80",
        "192.168.0.1:80",
        "192.168.43.1:80",
        "192.168.137.1:80",
        "172.20.10.1:80",
        "192.168.2.1:80",
        "10.0.0.1:80",
    ] {
        if let Ok(s) = UdpSocket::bind("0.0.0.0:0") {
            if s.connect(target).is_ok() {
                if let Ok(SocketAddr::V4(v4)) = s.local_addr() {
                    let ip = *v4.ip();
                    if !ip.is_loopback() && !ip.is_link_local() && !ip.is_unspecified() {
                        let s_ip = ip.to_string();
                        if seen.insert(s_ip.clone()) {
                            let o = ip.octets();
                            let is_rfc1918 = o[0] == 10
                                || (o[0] == 172 && (16..=31).contains(&o[1]))
                                || (o[0] == 192 && o[1] == 168);
                            if is_rfc1918 {
                                primary.push(s_ip);
                            } else {
                                other.push(s_ip);
                            }
                        }
                    }
                }
            }
        }
    }
    primary.extend(other);
    primary
}

pub fn is_private_ip(ip_str: &str) -> bool {
    let Ok(ip) = ip_str.parse::<Ipv4Addr>() else {
        return false;
    };
    let o = ip.octets();
    o[0] == 10 || (o[0] == 172 && (16..=31).contains(&o[1])) || (o[0] == 192 && o[1] == 168)
}

fn try_upnp_map_port(local_ip: &str, port: u16) -> Option<String> {
    let ds = UdpSocket::bind("0.0.0.0:0").ok()?;
    let _ = ds.set_read_timeout(Some(Duration::from_millis(450)));
    let msearch = concat!(
        "M-SEARCH * HTTP/1.1\r\n",
        "HOST: 239.255.255.250:1900\r\n",
        "MAN: \"ssdp:discover\"\r\n",
        "MX: 1\r\n",
        "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n"
    );
    let ssdp_addr = SocketAddrV4::new(Ipv4Addr::new(239, 255, 255, 250), 1900);
    let _ = ds.send_to(msearch.as_bytes(), ssdp_addr);
    let mut buf = [0u8; 2048];
    let (n, _) = ds.recv_from(&mut buf).ok()?;
    let resp = std::str::from_utf8(&buf[..n]).ok()?;
    let location = resp.lines().find_map(|l| {
        let (k, v) = l.split_once(':')?;
        k.trim()
            .eq_ignore_ascii_case("location")
            .then(|| v.trim().to_string())
    })?;
    let desc_xml = ureq::get(&location)
        .timeout(Duration::from_millis(800))
        .call()
        .ok()?
        .into_string()
        .ok()?;
    let service_type = if desc_xml.contains("WANIPConnection:1") {
        "urn:schemas-upnp-org:service:WANIPConnection:1"
    } else if desc_xml.contains("WANPPPConnection:1") {
        "urn:schemas-upnp-org:service:WANPPPConnection:1"
    } else {
        return None;
    };
    let st_idx = desc_xml.find(service_type)?;
    let ctrl_tag = desc_xml[st_idx..].find("<controlURL>")?;
    let rest = &desc_xml[st_idx + ctrl_tag + "<controlURL>".len()..];
    let end_tag = rest.find("</controlURL>")?;
    let ctrl_path = rest[..end_tag].trim();

    let base = location.split('/').take(3).collect::<Vec<_>>().join("/");
    let ctrl_url = if ctrl_path.starts_with("http://") || ctrl_path.starts_with("https://") {
        ctrl_path.to_string()
    } else if ctrl_path.starts_with('/') {
        format!("{base}{ctrl_path}")
    } else {
        format!("{base}/{ctrl_path}")
    };

    let add_soap = format!(
        "<?xml version=\"1.0\"?>\
        <s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">\
        <s:Body><u:AddPortMapping xmlns:u=\"{service_type}\">\
        <NewRemoteHost></NewRemoteHost>\
        <NewExternalPort>{port}</NewExternalPort>\
        <NewProtocol>TCP</NewProtocol>\
        <NewInternalPort>{port}</NewInternalPort>\
        <NewInternalClient>{local_ip}</NewInternalClient>\
        <NewEnabled>1</NewEnabled>\
        <NewPortMappingDescription>GXJam</NewPortMappingDescription>\
        <NewLeaseDuration>3600</NewLeaseDuration>\
        </u:AddPortMapping></s:Body></s:Envelope>"
    );
    ureq::post(&ctrl_url)
        .timeout(Duration::from_millis(800))
        .set("Content-Type", "text/xml; charset=\"utf-8\"")
        .set("SOAPAction", &format!("\"{service_type}#AddPortMapping\""))
        .send_string(&add_soap)
        .ok()?;

    let ext_soap = format!(
        "<?xml version=\"1.0\"?>\
        <s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">\
        <s:Body><u:GetExternalIPAddress xmlns:u=\"{service_type}\"></u:GetExternalIPAddress></s:Body></s:Envelope>"
    );
    let ext_xml = ureq::post(&ctrl_url)
        .timeout(Duration::from_millis(800))
        .set("Content-Type", "text/xml; charset=\"utf-8\"")
        .set(
            "SOAPAction",
            &format!("\"{service_type}#GetExternalIPAddress\""),
        )
        .send_string(&ext_soap)
        .ok()?
        .into_string()
        .ok()?;
    let tag_start = ext_xml.find("<NewExternalIPAddress>")?;
    let val_rest = &ext_xml[tag_start + "<NewExternalIPAddress>".len()..];
    let tag_end = val_rest.find("</NewExternalIPAddress>")?;
    let ext_ip = val_rest[..tag_end].trim();
    if ext_ip.parse::<Ipv4Addr>().is_ok() && !is_private_ip(ext_ip) {
        Some(ext_ip.to_string())
    } else {
        None
    }
}

// ---------------------------------------------------------------------------
// Sans-IO str0m WebRTC Transport (ICE, TURN, Hide My IP, ctrl DataChannel)
// ---------------------------------------------------------------------------

use gx_jam::transport::JamConnectionKind;
use gx_jam::webrtc_peer::{
    filter_ice_servers, EncryptedSignalMessage, SdpPendingOffer, Str0mPeer, TurnIceServerSpec,
    WebRtcAction,
};

pub enum DesktopWebRtcEvent {
    SendSignal {
        peer_id: String,
        aead_bytes: Vec<u8>,
    },
    Connected {
        peer_id: String,
        kind: JamConnectionKind,
    },
    Disconnected {
        peer_id: String,
    },
    Frame {
        peer_id: String,
        cbor: Vec<u8>,
    },
    AudioFrame {
        peer_id: String,
        opus_data: Vec<u8>,
    },
}

struct WebRtcPeerSlot {
    peer: Str0mPeer,
    pending_offer: Option<SdpPendingOffer>,
    crypto: Arc<JamSessionCrypto>,
    kind: Option<JamConnectionKind>,
    open: bool,
    last_timeout_at: Instant,
}

pub struct DesktopWebRtcTransport {
    udp: UdpSocket,
    local_addr: SocketAddr,
    relay_only: bool,
    ice_servers: Vec<TurnIceServerSpec>,
    peers: HashMap<String, WebRtcPeerSlot>,
    queued_events: Vec<DesktopWebRtcEvent>,
    local_voice_transmitting: bool,
}

impl DesktopWebRtcTransport {
    pub fn new(relay_only: bool) -> Option<Self> {
        let udp = UdpSocket::bind("0.0.0.0:0").ok()?;
        let _ = udp.set_nonblocking(true);
        let bound_port = udp.local_addr().ok()?.port();
        let host_ip = if relay_only {
            Ipv4Addr::LOCALHOST
        } else {
            primary_lan_ipv4()
                .and_then(|s| s.parse::<Ipv4Addr>().ok())
                .unwrap_or(Ipv4Addr::LOCALHOST)
        };
        let local_addr = SocketAddr::new(std::net::IpAddr::V4(host_ip), bound_port);
        Some(Self {
            udp,
            local_addr,
            relay_only,
            ice_servers: Vec::new(),
            peers: HashMap::new(),
            queued_events: Vec::new(),
            local_voice_transmitting: false,
        })
    }

    pub fn relay_only(&self) -> bool {
        self.relay_only
    }

    pub fn set_ice_servers(&mut self, servers: Vec<TurnIceServerSpec>) {
        self.ice_servers = filter_ice_servers(&servers, self.relay_only);
    }

    pub fn add_peer(&mut self, peer_id: &str, is_offerer: bool, crypto: Arc<JamSessionCrypto>) {
        if self.peers.contains_key(peer_id) {
            return;
        }
        let now = Instant::now();
        let mut peer = Str0mPeer::new(peer_id.to_string(), is_offerer, self.relay_only, now);
        peer.set_voice_transmitting(self.local_voice_transmitting);
        if !self.relay_only {
            if let Some(cand_sig) = peer.add_local_host_candidate(self.local_addr) {
                if let Ok(json) = serde_json::to_vec(&cand_sig) {
                    if let Ok(enc) = crypto.encrypt_frame(json) {
                        self.queued_events.push(DesktopWebRtcEvent::SendSignal {
                            peer_id: peer_id.to_string(),
                            aead_bytes: enc,
                        });
                    }
                }
            }
        }
        let mut pending_offer = None;
        if is_offerer {
            if let Ok((offer_msg, pending)) = peer.create_voice_offer_pending() {
                pending_offer = Some(pending);
                if let Ok(json) = serde_json::to_vec(&offer_msg) {
                    if let Ok(enc) = crypto.encrypt_frame(json) {
                        self.queued_events.push(DesktopWebRtcEvent::SendSignal {
                            peer_id: peer_id.to_string(),
                            aead_bytes: enc,
                        });
                    }
                }
            }
        }
        self.peers.insert(
            peer_id.to_string(),
            WebRtcPeerSlot {
                peer,
                pending_offer,
                crypto,
                kind: None,
                open: false,
                last_timeout_at: now,
            },
        );
    }

    pub fn remove_peer(&mut self, peer_id: &str) {
        self.peers.remove(peer_id);
    }

    pub fn set_voice_transmitting(&mut self, active: bool) {
        self.local_voice_transmitting = active;
        for slot in self.peers.values_mut() {
            slot.peer.set_voice_transmitting(active);
        }
    }

    pub fn set_peer_voice_muted(&mut self, peer_id: &str, muted: bool) {
        if let Some(slot) = self.peers.get_mut(peer_id) {
            slot.peer.set_voice_muted(muted);
        }
    }

    pub fn send_voice_audio(&mut self, opus_frame: &[u8], rtp_time_90k: u64) {
        if !self.local_voice_transmitting {
            return;
        }
        let now = Instant::now();
        for slot in self.peers.values_mut() {
            let _ = slot.peer.write_audio_frame(now, rtp_time_90k, opus_frame);
        }
    }

    pub fn is_open(&self, peer_id: &str) -> bool {
        self.peers
            .get(peer_id)
            .is_some_and(|s| s.open && s.peer.is_open())
    }

    pub fn peer_kind(&self, peer_id: &str) -> Option<JamConnectionKind> {
        self.peers.get(peer_id).and_then(|s| s.kind)
    }

    pub fn on_encrypted_signal(&mut self, peer_id: &str, aead_frame: Vec<u8>) {
        let Some(slot) = self.peers.get_mut(peer_id) else {
            return;
        };
        if aead_frame.len() > MAX_TCP_FRAME_BYTES {
            return;
        }
        let Ok(dec) = slot.crypto.decrypt_frame(aead_frame) else {
            return;
        };
        let Ok(sig) = serde_json::from_slice::<EncryptedSignalMessage>(&dec.plaintext) else {
            return;
        };
        match sig.msg_type.as_str() {
            "OFFER" => {
                if !self.relay_only {
                    if let Some(cand_sig) = slot.peer.add_local_host_candidate(self.local_addr) {
                        if let Ok(json) = serde_json::to_vec(&cand_sig) {
                            if let Ok(enc) = slot.crypto.encrypt_frame(json) {
                                self.queued_events.push(DesktopWebRtcEvent::SendSignal {
                                    peer_id: peer_id.to_string(),
                                    aead_bytes: enc,
                                });
                            }
                        }
                    }
                }
                if let Ok(ans) = slot.peer.accept_offer(&sig.sdp) {
                    if let Ok(json) = serde_json::to_vec(&ans) {
                        if let Ok(enc) = slot.crypto.encrypt_frame(json) {
                            self.queued_events.push(DesktopWebRtcEvent::SendSignal {
                                peer_id: peer_id.to_string(),
                                aead_bytes: enc,
                            });
                        }
                    }
                }
            }
            "ANSWER" => {
                if let Some(pending) = slot.pending_offer.take() {
                    let _ = slot.peer.accept_answer(pending, &sig.sdp);
                }
            }
            "ICE" => {
                let _ = slot.peer.add_remote_candidate_sdp(&sig.candidate);
            }
            _ => {}
        }
    }

    pub fn send_frame(&mut self, peer_id: &str, frame: &JamFrame) -> bool {
        let Some(slot) = self.peers.get_mut(peer_id) else {
            return false;
        };
        if !slot.open || !slot.peer.is_open() {
            return false;
        }
        let Ok(cbor) = encode_cbor(frame) else {
            return false;
        };
        let Ok(aead) = slot.crypto.encrypt_frame(cbor) else {
            return false;
        };
        matches!(slot.peer.send_ctrl(&aead), Ok(true))
    }

    pub fn pump(&mut self) -> Vec<DesktopWebRtcEvent> {
        let mut events = std::mem::take(&mut self.queued_events);
        let now = Instant::now();
        let mut buf = [0u8; 4096];
        loop {
            match self.udp.recv_from(&mut buf) {
                Ok((n, src)) if n > 0 => {
                    let pkt = &buf[..n];
                    for slot in self.peers.values_mut() {
                        if slot.peer.accepts_packet(now, src, self.local_addr, pkt) {
                            let _ = slot.peer.handle_receive(now, src, self.local_addr, pkt);
                            break;
                        }
                    }
                }
                _ => break,
            }
        }

        let peer_ids: Vec<String> = self.peers.keys().cloned().collect();
        for pid in peer_ids {
            let Some(slot) = self.peers.get_mut(&pid) else {
                continue;
            };
            if now >= slot.last_timeout_at {
                let _ = slot.peer.handle_timeout(now);
            }
            for act in slot.peer.poll_actions(now) {
                match act {
                    WebRtcAction::TransmitUdp {
                        destination,
                        contents,
                        ..
                    } => {
                        let _ = self.udp.send_to(&contents, destination);
                    }
                    WebRtcAction::SendSignalJson(json_str) => {
                        if let Ok(enc) = slot.crypto.encrypt_frame(json_str.into_bytes()) {
                            events.push(DesktopWebRtcEvent::SendSignal {
                                peer_id: pid.clone(),
                                aead_bytes: enc,
                            });
                        }
                    }
                    WebRtcAction::Connected(kind) => {
                        slot.kind = Some(kind);
                        slot.open = slot.peer.is_open();
                        events.push(DesktopWebRtcEvent::Connected {
                            peer_id: pid.clone(),
                            kind,
                        });
                    }
                    WebRtcAction::Disconnected(_) => {
                        slot.open = false;
                        events.push(DesktopWebRtcEvent::Disconnected {
                            peer_id: pid.clone(),
                        });
                    }
                    WebRtcAction::ChannelData(aead_bytes) => {
                        if aead_bytes.len() <= MAX_TCP_FRAME_BYTES {
                            if let Ok(dec) = slot.crypto.decrypt_frame(aead_bytes) {
                                events.push(DesktopWebRtcEvent::Frame {
                                    peer_id: pid.clone(),
                                    cbor: dec.plaintext,
                                });
                            }
                        }
                    }
                    WebRtcAction::AudioFrame(opus_data) => {
                        events.push(DesktopWebRtcEvent::AudioFrame {
                            peer_id: pid.clone(),
                            opus_data,
                        });
                    }
                    WebRtcAction::TimeoutAt(next_at) => {
                        slot.last_timeout_at = next_at;
                    }
                }
            }
            if !slot.open && slot.peer.is_open() {
                slot.open = true;
                let kind = slot.kind.unwrap_or(if self.relay_only {
                    JamConnectionKind::WebRtcTurn
                } else {
                    JamConnectionKind::WebRtcP2p
                });
                slot.kind = Some(kind);
                events.push(DesktopWebRtcEvent::Connected { peer_id: pid, kind });
            }
        }
        events
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn http_range_parsing_handles_open_closed_and_suffix() {
        assert_eq!(parse_http_range("bytes=0-1023", 5000), Some((0, 1023)));
        assert_eq!(parse_http_range("bytes=1000-", 5000), Some((1000, 4999)));
        assert_eq!(parse_http_range("bytes=-500", 5000), Some((4500, 4999)));
        assert_eq!(parse_http_range("bytes=5000-", 5000), None);
        assert_eq!(parse_http_range("bytes=10-5", 5000), None);
    }

    #[test]
    fn loopback_http_server_streams_ranges_with_token_auth() {
        let payload: Vec<u8> = (0..300_000).map(|i| (i % 251) as u8).collect();
        let store = DesktopStreamStore::new("s1".into(), payload.len() as u64, 65_536);
        let store_req = store.clone();
        let payload_arc = Arc::new(payload.clone());
        let srv = LocalLoopbackStreamServer::start(
            store.clone(),
            "mkv",
            "video/x-matroska",
            move |off, len| {
                let start = off as usize;
                if start >= payload_arc.len() {
                    return;
                }
                let end = (start + len).min(payload_arc.len());
                let eof = end == payload_arc.len();
                store_req.on_chunk_received("s1", off, payload_arc[start..end].to_vec(), eof);
            },
        )
        .unwrap();

        // Wrong token must get 403
        let bad_url = srv.url.replace("/video.mkv", "/wrong.mkv");
        let bad_res = ureq::get(&bad_url).call();
        assert!(bad_res.is_err());

        // Range request returns exact slice
        let resp = ureq::get(&srv.url)
            .set("Range", "bytes=70000-149999")
            .call()
            .unwrap();
        assert_eq!(resp.status(), 206);
        let mut out = Vec::new();
        resp.into_reader().read_to_end(&mut out).unwrap();
        assert_eq!(out, payload[70_000..150_000]);

        srv.shutdown();
        store.close();
    }

    #[test]
    fn direct_tcp_e2ee_roundtrip_over_loopback() {
        let (tx_h, rx_h) = mpsc::channel();
        let (tx_g, rx_g) = mpsc::channel();
        let host = DesktopDirectTransport::start("host-uid".into(), false, tx_h);
        let guest = DesktopDirectTransport::start("guest-uid".into(), false, tx_g);

        let mut offer = host.build_tcp_offer().unwrap();
        offer.endpoints = vec![format!("127.0.0.1:{}", host.tcp_port)];
        guest.on_tcp_offer("host-uid", offer, false);

        let deadline = Instant::now() + Duration::from_secs(5);
        while Instant::now() < deadline
            && (!host.is_tcp_connected("guest-uid") || !guest.is_tcp_connected("host-uid"))
        {
            while rx_h.try_recv().is_ok() {}
            while rx_g.try_recv().is_ok() {}
            thread::sleep(Duration::from_millis(20));
        }
        assert!(host.is_tcp_connected("guest-uid"));
        assert!(guest.is_tcp_connected("host-uid"));

        let f = JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::CHAT,
            sent_at: 42,
            payload: b"hello-direct".to_vec(),
        };
        assert!(guest.send_frame("host-uid", &f));
        let mut got = false;
        let d2 = Instant::now() + Duration::from_secs(3);
        while Instant::now() < d2 {
            if let Ok(DirectTransportMsg::Frame { peer_id, cbor }) =
                rx_h.recv_timeout(Duration::from_millis(50))
            {
                assert_eq!(peer_id, "guest-uid");
                let dec: JamFrame = decode_cbor(&cbor).unwrap();
                assert_eq!(dec.payload, b"hello-direct");
                got = true;
                break;
            }
        }
        assert!(got);
        host.shutdown();
        guest.shutdown();
    }

    #[test]
    fn udp_updated_offer_preserves_cipher_and_delivers_frames() {
        let (tx_h, rx_h) = mpsc::channel();
        let (tx_g, rx_g) = mpsc::channel();
        let host = DesktopDirectTransport::start("host-uid".into(), false, tx_h);
        let guest = DesktopDirectTransport::start("guest-uid".into(), false, tx_g);

        let mut offer_h = host.build_udp_offer().unwrap();
        offer_h.endpoints = vec![format!("127.0.0.1:{}", host.udp_port)];
        let mut offer_g = guest.build_udp_offer().unwrap();
        offer_g.endpoints = vec![format!("127.0.0.1:{}", guest.udp_port)];

        host.on_udp_offer("guest-uid", offer_g);
        guest.on_udp_offer("host-uid", offer_h.clone());

        let deadline = Instant::now() + Duration::from_secs(4);
        while Instant::now() < deadline
            && (!host.is_direct_connected("guest-uid") || !guest.is_direct_connected("host-uid"))
        {
            while rx_h.try_recv().is_ok() {}
            while rx_g.try_recv().is_ok() {}
            thread::sleep(Duration::from_millis(20));
        }
        assert!(host.is_direct_connected("guest-uid"));
        assert!(guest.is_direct_connected("host-uid"));

        // Send a second UDP offer (simulating delayed STUN update with same secret/auth token)
        let mut updated_offer_h = offer_h;
        updated_offer_h.endpoints.push("198.51.100.10:12345".into());
        guest.on_udp_offer("host-uid", updated_offer_h);

        let f = JamFrame {
            v: 1,
            seq: 2,
            frame_type: JamFrameType::CHAT,
            sent_at: 99,
            payload: b"udp-still-works".to_vec(),
        };
        assert!(guest.send_frame("host-uid", &f));
        let mut got = false;
        let d2 = Instant::now() + Duration::from_secs(3);
        while Instant::now() < d2 {
            if let Ok(DirectTransportMsg::Frame { peer_id, cbor }) =
                rx_h.recv_timeout(Duration::from_millis(50))
            {
                assert_eq!(peer_id, "guest-uid");
                let dec: JamFrame = decode_cbor(&cbor).unwrap();
                assert_eq!(dec.payload, b"udp-still-works");
                got = true;
                break;
            }
        }
        assert!(got);
        host.shutdown();
        guest.shutdown();
    }

    #[test]
    fn desktop_stream_store_reads_across_contiguous_chunks_and_tcp_bursts() {
        let store = DesktopStreamStore::new("s-contig".into(), 262_144, 65_536);
        store.on_chunk_received("s-contig", 0, vec![0x11u8; 65_536], false);
        store.on_chunk_received("s-contig", 65_536, vec![0x22u8; 65_536], false);
        let mut dst = vec![0u8; 16_384];
        let n = store.read_at(60_000, &mut dst, &|_, _| {}).unwrap();
        assert_eq!(n, 16_384);
        assert!(dst[..5536].iter().all(|&b| b == 0x11));
        assert!(dst[5536..].iter().all(|&b| b == 0x22));
        store.close();

        // Verify batched TCP writer drains and delivers multi-frame STREAM_DATA bursts cleanly.
        let (tx_h, rx_h) = mpsc::channel();
        let (tx_g, rx_g) = mpsc::channel();
        let host = DesktopDirectTransport::start("host-b".into(), false, tx_h);
        let guest = DesktopDirectTransport::start("guest-b".into(), false, tx_g);

        let mut offer = host.build_tcp_offer().unwrap();
        offer.endpoints = vec![format!("127.0.0.1:{}", host.tcp_port)];
        guest.on_tcp_offer("host-b", offer, false);

        let deadline = Instant::now() + Duration::from_secs(5);
        while Instant::now() < deadline
            && (!host.is_tcp_connected("guest-b") || !guest.is_tcp_connected("host-b"))
        {
            while rx_h.try_recv().is_ok() {}
            while rx_g.try_recv().is_ok() {}
            thread::sleep(Duration::from_millis(10));
        }
        assert!(host.is_tcp_connected("guest-b"));

        let total_frames = 12usize;
        for idx in 0..total_frames {
            let chunk = encode_cbor(&StreamChunkDataPayload {
                stream_id: "s-burst".into(),
                offset_bytes: (idx * 65_536) as i64,
                data: vec![idx as u8; 65_536],
                eof: idx + 1 == total_frames,
            })
            .unwrap();
            let f = JamFrame {
                v: 1,
                seq: idx as i64 + 1,
                frame_type: JamFrameType::STREAM_DATA,
                sent_at: 100 + idx as i64,
                payload: chunk,
            };
            assert!(host.send_frame("guest-b", &f));
        }

        let mut received = 0usize;
        let rx_deadline = Instant::now() + Duration::from_secs(5);
        while Instant::now() < rx_deadline && received < total_frames {
            if let Ok(DirectTransportMsg::Frame { cbor, .. }) =
                rx_g.recv_timeout(Duration::from_millis(50))
            {
                let dec: JamFrame = decode_cbor(&cbor).unwrap();
                if dec.frame_type == JamFrameType::STREAM_DATA {
                    received += 1;
                }
            }
        }
        assert_eq!(received, total_frames);
        host.shutdown();
        guest.shutdown();
    }
}
