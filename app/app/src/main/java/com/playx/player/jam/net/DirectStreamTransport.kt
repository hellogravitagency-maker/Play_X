package com.playx.player.jam.net

import android.util.Base64
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.JamRole
import com.playx.player.jam.crypto.JamSessionCrypto
import com.playx.player.jam.crypto.toHexString
import com.playx.player.jam.domain.DirectOfferPayload
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamFrame
import com.playx.player.jam.domain.JamFrameType
import com.playx.player.jam.domain.StreamChunkDataPayload
import com.playx.player.jam.domain.UdpChunkFragmentPayload
import com.playx.player.jam.domain.UdpOfferPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * High-speed E2EE Direct TCP (LAN + UPnP) and STUN-punched E2EE UDP transport for GX Jam.
 *
 * All payloads on TCP and UDP sockets are wrapped in an independent XChaCha20-Poly1305
 * [JamSessionCrypto] channel derived from a per-offer 256-bit random secret exchanged inside
 * the authenticated `AEAD_RELAY` channel, and authenticated with a 128-bit `authTokenHex`.
 */
class DirectStreamTransport(
    private val scope: CoroutineScope,
    private val localUid: String,
    private val relayOnly: Boolean,
    private val onSendControlFrame: (peerId: String, frame: JamFrame) -> Unit,
    private val onPeerFrameReceived: (peerId: String, cborBytes: ByteArray) -> Unit,
    private val onDirectConnected: (peerId: String, kind: JamConnectionKind, label: String) -> Unit
) {
    companion object {
        private const val MAX_TCP_FRAME_BYTES = 16 * 1024 * 1024
        private const val TCP_CONNECT_TIMEOUT_MS = 1800
        private const val UDP_FRAG_BYTES = 1100
        private const val UDP_MAGIC_AUTH: Byte = 0x01
        private const val UDP_MAGIC_DATA: Byte = 0x02
        private const val UDP_MAGIC_FRAG: Byte = 0x03

        fun enumerateLocalIpv4s(): List<String> {
            val out = ArrayList<String>()
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
                while (ifaces.hasMoreElements()) {
                    val nif = ifaces.nextElement()
                    if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                    val name = nif.name.lowercase()
                    if (name.startsWith("tun") || name.startsWith("tap")) {
                        continue
                    }
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                            val ip = addr.hostAddress ?: continue
                            if (addr.isSiteLocalAddress) {
                                out.add(0, ip) // Prioritize LAN RFC1918 addresses
                            } else {
                                out.add(ip)
                            }
                        }
                    }
                }
            }
            return out.distinct()
        }

        fun isPrivateHost(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val a = parts[0].toIntOrNull() ?: return false
            val b = parts[1].toIntOrNull() ?: return false
            return a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 100 && b in 64..127)
        }
    }

    private val closed = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var tcpPort: Int = 0
    private var tcpAuthTokenHex: String = ""
    private var tcpSecretBytes: ByteArray = ByteArray(0)

    private var udpSocket: DatagramSocket? = null
    private var udpPort: Int = 0
    @Volatile
    private var udpPublicEndpoint: String? = null
    private var udpAuthTokenHex: String = ""
    private var udpSecretBytes: ByteArray = ByteArray(0)
    private var stunTxnId: ByteArray = ByteArray(0)

    private var acceptJob: Job? = null
    private var udpRecvJob: Job? = null

    private val tcpPeers = ConcurrentHashMap<String, TcpPeerConn>()
    private val udpPeers = ConcurrentHashMap<String, UdpPeerState>()
    private val pendingTcpOffers = ConcurrentHashMap<String, DirectOfferPayload>()
    private val pendingUdpOffers = ConcurrentHashMap<String, UdpOfferPayload>()
    private val udpFragAssembler = ConcurrentHashMap<String, UdpFragBuffer>()

    private data class TcpPeerConn(
        val peerId: String,
        val socket: Socket,
        val out: DataOutputStream,
        val cipher: JamSessionCrypto,
        val isLan: Boolean,
        val sendLock: Any = Any()
    )

    private data class UdpPeerState(
        val peerId: String,
        val sendCipher: JamSessionCrypto,
        val recvCipher: JamSessionCrypto,
        val authTokenHex: String,
        @Volatile var targetAddr: InetSocketAddress? = null,
        @Volatile var authenticated: Boolean = false
    )

    private class UdpFragBuffer(val totalLen: Int, val fragCount: Int, val eof: Boolean, val createdAtMs: Long) {
        val parts = arrayOfNulls<ByteArray>(fragCount)
        var received = 0
    }

    fun startIfNeeded() {
        if (relayOnly || closed.get()) return
        startTcpListener()
        startUdpSocket()
    }

    private fun startTcpListener() {
        if (serverSocket != null) return
        val rng = SecureRandom()
        tcpAuthTokenHex = ByteArray(16).also { rng.nextBytes(it) }.toHexString()
        tcpSecretBytes = ByteArray(32).also { rng.nextBytes(it) }
        runCatching {
            val ss = ServerSocket(0)
            ss.soTimeout = 0
            serverSocket = ss
            tcpPort = ss.localPort
            acceptJob = scope.launch(Dispatchers.IO) {
                while (isActive && !closed.get()) {
                    val sock = runCatching { ss.accept() }.getOrNull() ?: break
                    launch(Dispatchers.IO) { handleIncomingTcp(sock) }
                }
            }
        }
    }

    private fun startUdpSocket() {
        if (udpSocket != null) return
        val rng = SecureRandom()
        udpAuthTokenHex = ByteArray(16).also { rng.nextBytes(it) }.toHexString()
        udpSecretBytes = ByteArray(32).also { rng.nextBytes(it) }
        runCatching {
            val ds = DatagramSocket(0)
            ds.soTimeout = 0
            ds.receiveBufferSize = 1024 * 1024
            ds.sendBufferSize = 1024 * 1024
            udpSocket = ds
            udpPort = ds.localPort
            udpRecvJob = scope.launch(Dispatchers.IO) {
                val buf = ByteArray(2048)
                val pkt = DatagramPacket(buf, buf.size)
                while (isActive && !closed.get()) {
                    runCatching { ds.receive(pkt) }.onFailure { if (closed.get()) return@launch }
                    val data = buf.copyOf(pkt.length)
                    val sender = InetSocketAddress(pkt.address, pkt.port)
                    handleUdpPacket(sender, data)
                }
            }
            // Discover STUN public address asynchronously on the same UDP socket
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val txn = ByteArray(12).also { rng.nextBytes(it) }
                    stunTxnId = txn
                    val req = ByteBuffer.allocate(20).apply {
                        putShort(0x0001)
                        putShort(0x0000)
                        putInt(0x2112A442)
                        put(txn)
                    }.array()
                    val stunAddr = InetSocketAddress(InetAddress.getByName("stun.l.google.com"), 19302)
                    ds.send(DatagramPacket(req, req.size, stunAddr))
                    delay(300L)
                    if (udpPublicEndpoint == null && !closed.get()) {
                        val stunAddr2 = InetSocketAddress(InetAddress.getByName("stun1.l.google.com"), 19302)
                        ds.send(DatagramPacket(req, req.size, stunAddr2))
                    }
                }
            }
        }
    }

    fun sendOffersToPeer(peerId: String) {
        if (relayOnly || closed.get()) return
        startIfNeeded()
        sendTcpOfferToPeer(peerId)
        sendUdpOfferToPeer(peerId)
    }

    private fun sendTcpOfferToPeer(peerId: String) {
        if (tcpPort <= 0 || tcpSecretBytes.isEmpty()) return
        val endpoints = enumerateLocalIpv4s().map { "$it:$tcpPort" }
        if (endpoints.isEmpty()) return
        val payload = DirectOfferPayload(
            endpoints = endpoints,
            authTokenHex = tcpAuthTokenHex,
            streamSecretB64 = Base64.encodeToString(tcpSecretBytes, Base64.NO_WRAP)
        )
        onSendControlFrame(
            peerId,
            JamFrame(
                seq = 0L,
                type = JamFrameType.DIRECT_OFFER,
                sentAt = System.currentTimeMillis(),
                payload = JamCborCodec.encodePayload(payload)
            )
        )
    }

    private fun sendUdpOfferToPeer(peerId: String) {
        if (udpPort <= 0 || udpSecretBytes.isEmpty()) return
        val endpoints = ArrayList<String>()
        udpPublicEndpoint?.let { endpoints.add(it) }
        enumerateLocalIpv4s().forEach { endpoints.add("$it:$udpPort") }
        if (endpoints.isEmpty()) return
        val payload = UdpOfferPayload(
            endpoints = endpoints.distinct(),
            authTokenHex = udpAuthTokenHex,
            streamSecretB64 = Base64.encodeToString(udpSecretBytes, Base64.NO_WRAP)
        )
        onSendControlFrame(
            peerId,
            JamFrame(
                seq = 0L,
                type = JamFrameType.UDP_OFFER,
                sentAt = System.currentTimeMillis(),
                payload = JamCborCodec.encodePayload(payload)
            )
        )
    }

    fun onDirectOfferReceived(peerId: String, offer: DirectOfferPayload, isHostRole: Boolean) {
        if (relayOnly || closed.get() || offer.endpoints.isEmpty()) return
        pendingTcpOffers[peerId] = offer
        if (tcpPeers.containsKey(peerId)) return

        // Guest connects immediately; Host waits 350ms so Guest initiates first, avoiding simultaneous connect races
        // while still punching through if Guest can't connect inbound to Host (e.g. Windows Firewall).
        scope.launch(Dispatchers.IO) {
            if (isHostRole) delay(350L)
            if (closed.get() || tcpPeers.containsKey(peerId)) return@launch
            connectTcpToOffer(peerId, offer)
        }
    }

    fun onUdpOfferReceived(peerId: String, offer: UdpOfferPayload) {
        if (relayOnly || closed.get() || offer.endpoints.isEmpty()) return
        startUdpSocket()
        pendingUdpOffers[peerId] = offer
        val secret = runCatching { Base64.decode(offer.streamSecretB64, Base64.NO_WRAP) }.getOrNull() ?: return
        if (secret.size < 16) return
        val sendCipher = JamCrypto.newStreamCipher(JamRole.GUEST, secret)
        val recvCipher = JamCrypto.newStreamCipher(JamRole.HOST, udpSecretBytes)
        val state = UdpPeerState(
            peerId = peerId,
            sendCipher = sendCipher,
            recvCipher = recvCipher,
            authTokenHex = offer.authTokenHex
        )
        udpPeers[peerId] = state

        // Send punch packets to all advertised endpoints
        scope.launch(Dispatchers.IO) {
            val ds = udpSocket ?: return@launch
            val addrs = offer.endpoints.mapNotNull { parseHostPort(it) }
            val punchPayload = ByteArray(1 + offer.authTokenHex.length).apply {
                this[0] = UDP_MAGIC_AUTH
                offer.authTokenHex.encodeToByteArray().copyInto(this, 1)
            }
            repeat(12) {
                if (closed.get() || tcpPeers.containsKey(peerId) || state.authenticated) return@launch
                val enc = runCatching { sendCipher.encryptFrame(punchPayload) }.getOrNull() ?: return@launch
                for (addr in addrs) {
                    runCatching { ds.send(DatagramPacket(enc, enc.size, addr)) }
                }
                delay(180L)
            }
        }
    }

    private fun connectTcpToOffer(peerId: String, offer: DirectOfferPayload) {
        val secret = runCatching { Base64.decode(offer.streamSecretB64, Base64.NO_WRAP) }.getOrNull() ?: return
        if (secret.size < 16 || offer.authTokenHex.isBlank()) return

        for (ep in offer.endpoints) {
            if (closed.get() || tcpPeers.containsKey(peerId)) return
            val addr = parseHostPort(ep) ?: continue
            val sock = Socket()
            val connected = runCatching {
                sock.connect(addr, TCP_CONNECT_TIMEOUT_MS)
                sock.tcpNoDelay = true
                sock.sendBufferSize = 256 * 1024
                sock.receiveBufferSize = 256 * 1024
                sock.soTimeout = 10_000
                true
            }.getOrDefault(false)
            if (!connected) {
                runCatching { sock.close() }
                continue
            }

            val cipher = JamCrypto.newStreamCipher(JamRole.GUEST, secret)
            val dos = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 65_536))
            val dis = DataInputStream(BufferedInputStream(sock.getInputStream(), 65_536))
            val authed = runCatching {
                val authPayload = "$localUid|${offer.authTokenHex}".encodeToByteArray()
                writeTcpPacket(dos, cipher.encryptFrame(authPayload))
                val respEnc = readTcpPacket(dis) ?: return@runCatching false
                val respDec = cipher.decryptFrame(respEnc).plaintext.decodeToString()
                respDec == "GX_TCP_OK"
            }.getOrDefault(false)

            if (!authed) {
                runCatching { sock.close() }
                continue
            }

            runCatching { sock.soTimeout = 0 }
            val isLan = isPrivateHost(addr.address.hostAddress ?: "")
            val conn = TcpPeerConn(peerId, sock, dos, cipher, isLan)
            if (tcpPeers.putIfAbsent(peerId, conn) != null) {
                runCatching { sock.close() }
                return
            }
            onDirectConnected(
                peerId,
                JamConnectionKind.DIRECT,
                if (isLan) "Direct E2EE · LAN" else "Direct E2EE · P2P"
            )
            readTcpLoop(conn, dis)
            return
        }
    }

    private fun handleIncomingTcp(sock: Socket) {
        var peerIdForCleanup: String? = null
        try {
            sock.tcpNoDelay = true
            sock.sendBufferSize = 256 * 1024
            sock.receiveBufferSize = 256 * 1024
            sock.soTimeout = 5_000
            val dis = DataInputStream(BufferedInputStream(sock.getInputStream(), 65_536))
            val dos = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 65_536))
            val firstEnc = readTcpPacket(dis) ?: run { sock.close(); return }
            val cipher = JamCrypto.newStreamCipher(JamRole.HOST, tcpSecretBytes)
            val authStr = cipher.decryptFrame(firstEnc).plaintext.decodeToString()
            val sep = authStr.indexOf('|')
            if (sep <= 0) {
                sock.close()
                return
            }
            val peerId = authStr.substring(0, sep)
            val token = authStr.substring(sep + 1)
            if (token != tcpAuthTokenHex) {
                sock.close()
                return
            }
            writeTcpPacket(dos, cipher.encryptFrame("GX_TCP_OK".encodeToByteArray()))
            sock.soTimeout = 0
            val remoteIp = (sock.remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress ?: ""
            val isLan = isPrivateHost(remoteIp)
            val conn = TcpPeerConn(peerId, sock, dos, cipher, isLan)
            val existing = tcpPeers.putIfAbsent(peerId, conn)
            if (existing != null) {
                sock.close()
                return
            }
            peerIdForCleanup = peerId
            onDirectConnected(
                peerId,
                JamConnectionKind.DIRECT,
                if (isLan) "Direct E2EE · LAN" else "Direct E2EE · P2P"
            )
            readTcpLoop(conn, dis)
        } catch (_: Throwable) {
            runCatching { sock.close() }
            peerIdForCleanup?.let { pid ->
                tcpPeers.remove(pid)?.let { runCatching { it.socket.close() } }
            }
        }
    }

    private fun readTcpLoop(conn: TcpPeerConn, dis: DataInputStream) {
        try {
            while (!closed.get()) {
                val enc = readTcpPacket(dis) ?: break
                val dec = conn.cipher.decryptFrame(enc)
                onPeerFrameReceived(conn.peerId, dec.plaintext)
            }
        } catch (_: Throwable) {
        } finally {
            tcpPeers.remove(conn.peerId, conn)
            runCatching { conn.socket.close() }
        }
    }

    private fun handleUdpPacket(sender: InetSocketAddress, packet: ByteArray) {
        if (packet.size >= 20 && packet[0] == 0x01.toByte() && packet[1] == 0x01.toByte()) {
            val mapped = parseStunBindingResponse(packet, stunTxnId)
            if (mapped != null && mapped != udpPublicEndpoint) {
                udpPublicEndpoint = mapped
                for (peerId in pendingUdpOffers.keys) {
                    sendUdpOfferToPeer(peerId)
                }
            }
            return
        }
        for ((peerId, st) in udpPeers) {
            val dec = runCatching { st.recvCipher.decryptFrame(packet) }.getOrNull() ?: continue
            val plain = dec.plaintext
            if (plain.isEmpty()) continue
            when (plain[0]) {
                UDP_MAGIC_AUTH -> {
                    val token = plain.copyOfRange(1, plain.size).decodeToString()
                    if (token == udpAuthTokenHex) {
                        st.targetAddr = sender
                        if (!st.authenticated) {
                            st.authenticated = true
                            // Send reverse punch confirmation using our sendCipher
                            val reply = ByteArray(1 + st.authTokenHex.length).apply {
                                this[0] = UDP_MAGIC_AUTH
                                st.authTokenHex.encodeToByteArray().copyInto(this, 1)
                            }
                            runCatching {
                                val enc = st.sendCipher.encryptFrame(reply)
                                udpSocket?.send(DatagramPacket(enc, enc.size, sender))
                            }
                            if (!tcpPeers.containsKey(peerId)) {
                                onDirectConnected(peerId, JamConnectionKind.DIRECT, "Direct E2EE · UDP P2P")
                            }
                        }
                    }
                }
                UDP_MAGIC_DATA -> {
                    st.targetAddr = sender
                    st.authenticated = true
                    onPeerFrameReceived(peerId, plain.copyOfRange(1, plain.size))
                }
                UDP_MAGIC_FRAG -> {
                    st.targetAddr = sender
                    st.authenticated = true
                    val frag = runCatching {
                        JamCborCodec.decodePayload<UdpChunkFragmentPayload>(plain.copyOfRange(1, plain.size))
                    }.getOrNull() ?: continue
                    val key = "$peerId|${frag.streamId}|${frag.offsetBytes}"
                    val now = System.currentTimeMillis()
                    if (udpFragAssembler.size > 512) {
                        udpFragAssembler.entries.removeIf { now - it.value.createdAtMs > 4_000L }
                    }
                    val buf = udpFragAssembler.getOrPut(key) {
                        UdpFragBuffer(frag.totalLen, frag.fragCount.coerceAtLeast(1), frag.eof, now)
                    }
                    if (frag.fragIdx in 0 until buf.fragCount && buf.parts[frag.fragIdx] == null) {
                        buf.parts[frag.fragIdx] = frag.data
                        buf.received++
                    }
                    if (buf.received >= buf.fragCount) {
                        udpFragAssembler.remove(key)
                        val assembled = ByteArray(buf.totalLen)
                        var pos = 0
                        for (p in buf.parts) {
                            val bytes = p ?: return
                            val copyLen = minOf(bytes.size, assembled.size - pos)
                            if (copyLen > 0) {
                                bytes.copyInto(assembled, pos, 0, copyLen)
                                pos += copyLen
                            }
                        }
                        val fullFrame = JamFrame(
                            seq = 0L,
                            type = JamFrameType.STREAM_DATA,
                            sentAt = now,
                            payload = JamCborCodec.encodePayload(
                                StreamChunkDataPayload(
                                    streamId = frag.streamId,
                                    offsetBytes = frag.offsetBytes,
                                    data = assembled,
                                    eof = frag.eof
                                )
                            )
                        )
                        onPeerFrameReceived(peerId, JamCborCodec.encodeFrame(fullFrame))
                    }
                }
            }
            return
        }
    }

    fun isDirectConnected(peerId: String): Boolean {
        if (tcpPeers.containsKey(peerId)) return true
        return udpPeers[peerId]?.authenticated == true
    }

    fun isTcpConnected(peerId: String): Boolean = tcpPeers.containsKey(peerId)

    fun sendFrame(peerId: String, frame: JamFrame): Boolean {
        val cbor = JamCborCodec.encodeFrame(frame)
        val tcp = tcpPeers[peerId]
        if (tcp != null) {
            return runCatching {
                synchronized(tcp.sendLock) {
                    val enc = tcp.cipher.encryptFrame(cbor)
                    writeTcpPacket(tcp.out, enc)
                }
                true
            }.getOrElse {
                tcpPeers.remove(peerId, tcp)
                runCatching { tcp.socket.close() }
                false
            }
        }
        val udp = udpPeers[peerId]
        val ds = udpSocket
        val target = udp?.targetAddr
        if (udp != null && udp.authenticated && ds != null && target != null) {
            if (frame.type == JamFrameType.STREAM_DATA) {
                val chunk = runCatching { JamCborCodec.decodePayload<StreamChunkDataPayload>(frame.payload) }.getOrNull()
                if (chunk != null && chunk.data.size > UDP_FRAG_BYTES) {
                    val fragCount = (chunk.data.size + UDP_FRAG_BYTES - 1) / UDP_FRAG_BYTES
                    for (i in 0 until fragCount) {
                        val start = i * UDP_FRAG_BYTES
                        val end = minOf(start + UDP_FRAG_BYTES, chunk.data.size)
                        val fragPayload = JamCborCodec.encodePayload(
                            UdpChunkFragmentPayload(
                                streamId = chunk.streamId,
                                offsetBytes = chunk.offsetBytes,
                                totalLen = chunk.data.size,
                                fragIdx = i,
                                fragCount = fragCount,
                                data = chunk.data.copyOfRange(start, end),
                                eof = chunk.eof
                            )
                        )
                        val msg = ByteArray(1 + fragPayload.size).apply {
                            this[0] = UDP_MAGIC_FRAG
                            fragPayload.copyInto(this, 1)
                        }
                        val enc = runCatching { udp.sendCipher.encryptFrame(msg) }.getOrNull() ?: return false
                        runCatching { ds.send(DatagramPacket(enc, enc.size, target)) }.onFailure { return false }
                    }
                    return true
                }
            }
            val msg = ByteArray(1 + cbor.size).apply {
                this[0] = UDP_MAGIC_DATA
                cbor.copyInto(this, 1)
            }
            val enc = runCatching { udp.sendCipher.encryptFrame(msg) }.getOrNull() ?: return false
            return runCatching {
                ds.send(DatagramPacket(enc, enc.size, target))
                true
            }.getOrDefault(false)
        }
        return false
    }

    fun removePeer(peerId: String) {
        pendingTcpOffers.remove(peerId)
        pendingUdpOffers.remove(peerId)
        udpPeers.remove(peerId)
        tcpPeers.remove(peerId)?.let { runCatching { it.socket.close() } }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        acceptJob?.cancel()
        udpRecvJob?.cancel()
        runCatching { serverSocket?.close() }
        runCatching { udpSocket?.close() }
        for (c in tcpPeers.values) runCatching { c.socket.close() }
        tcpPeers.clear()
        udpPeers.clear()
        pendingTcpOffers.clear()
        pendingUdpOffers.clear()
        udpFragAssembler.clear()
    }

    private fun writeTcpPacket(dos: DataOutputStream, bytes: ByteArray) {
        dos.writeInt(bytes.size)
        dos.write(bytes)
        dos.flush()
    }

    private fun readTcpPacket(dis: DataInputStream): ByteArray? {
        val len = runCatching { dis.readInt() }.getOrNull() ?: return null
        if (len <= 0 || len > MAX_TCP_FRAME_BYTES) return null
        val buf = ByteArray(len)
        dis.readFully(buf)
        return buf
    }

    private fun parseHostPort(raw: String): InetSocketAddress? {
        val idx = raw.lastIndexOf(':')
        if (idx <= 0) return null
        val host = raw.substring(0, idx).trim()
        val port = raw.substring(idx + 1).trim().toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return runCatching { InetSocketAddress(InetAddress.getByName(host), port) }.getOrNull()
    }

    private fun parseStunBindingResponse(pkt: ByteArray, expectedTxn: ByteArray): String? {
        if (pkt.size < 20 || expectedTxn.size != 12) return null
        val bb = ByteBuffer.wrap(pkt)
        val msgType = bb.short.toInt() and 0xFFFF
        val msgLen = bb.short.toInt() and 0xFFFF
        val cookie = bb.int
        if (msgType != 0x0101 || cookie != 0x2112A442) return null
        val txn = ByteArray(12)
        bb.get(txn)
        if (!txn.contentEquals(expectedTxn)) return null
        val end = minOf(pkt.size, 20 + msgLen)
        var pos = 20
        while (pos + 4 <= end) {
            val attrType = ((pkt[pos].toInt() and 0xFF) shl 8) or (pkt[pos + 1].toInt() and 0xFF)
            val attrLen = ((pkt[pos + 2].toInt() and 0xFF) shl 8) or (pkt[pos + 3].toInt() and 0xFF)
            val valStart = pos + 4
            if (valStart + attrLen > end) break
            if ((attrType == 0x0020 || attrType == 0x0001) && attrLen >= 8 && pkt[valStart + 1] == 0x01.toByte()) {
                val rawPort = ((pkt[valStart + 2].toInt() and 0xFF) shl 8) or (pkt[valStart + 3].toInt() and 0xFF)
                val port = if (attrType == 0x0020) rawPort xor 0x2112 else rawPort
                val ipBytes = pkt.copyOfRange(valStart + 4, valStart + 8)
                if (attrType == 0x0020) {
                    val cookieBytes = byteArrayOf(0x21, 0x12, 0xA4.toByte(), 0x42)
                    for (i in 0..3) ipBytes[i] = (ipBytes[i].toInt() xor cookieBytes[i].toInt()).toByte()
                }
                val ip = ipBytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
                if (port in 1..65535) return "$ip:$port"
            }
            val padded = (attrLen + 3) and 0xFFFC
            pos = valStart + padded
        }
        return null
    }
}
