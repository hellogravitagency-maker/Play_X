use std::collections::{HashMap, VecDeque};

use crate::protocol::StreamChunkDataPayload;

pub const DEFAULT_CHUNK_BYTES: usize = 64 * 1024;
pub const MAX_CHUNK_BYTES: usize = 256 * 1024;
pub const MAX_CACHED_CHUNKS: usize = 1024;
pub const PINNED_EDGE_CHUNKS: u64 = 16;
pub const PREFETCH_ANDROID: usize = 24;
pub const PREFETCH_WINDOWS: usize = 48;
pub const RETRY_ANDROID_MS: i64 = 450;
pub const RETRY_WINDOWS_MS: i64 = 500;
pub const CHUNK_WAIT_TIMEOUT_MS: i64 = 15_000;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ChunkRequestPlan {
    pub offset_bytes: u64,
    pub length_bytes: usize,
}

/// Sans-IO sliding-window chunk buffer for Mode B Host-Stream playback.
/// Stores up to 512 LRU chunks while pinning the first 16 and last 16 edge chunks (header/moov/cue tables).
pub struct ChunkStore {
    pub stream_id: String,
    pub file_size_bytes: u64,
    pub chunk_size: usize,
    pub prefetch_ahead: usize,
    pub retry_ms: i64,
    chunks: HashMap<u64, Vec<u8>>,
    lru: VecDeque<u64>,
    in_flight: HashMap<u64, i64>,
    total_received_bytes: u64,
    eof_end_offset: u64,
    eof_seen: bool,
    closed: bool,
}

impl ChunkStore {
    pub fn new(
        stream_id: String,
        file_size_bytes: u64,
        chunk_size: usize,
        prefetch_ahead: usize,
        retry_ms: i64,
    ) -> Self {
        Self {
            stream_id,
            file_size_bytes,
            chunk_size: chunk_size.clamp(4096, MAX_CHUNK_BYTES),
            prefetch_ahead: prefetch_ahead.max(1),
            retry_ms: retry_ms.max(100),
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
        }
    }

    pub fn close(&mut self) {
        self.closed = true;
    }

    pub fn is_closed(&self) -> bool {
        self.closed
    }

    pub fn buffered_bytes(&self) -> u64 {
        self.total_received_bytes
    }

    pub fn chunk_count(&self) -> usize {
        self.chunks.len()
    }

    pub fn is_eof_at(&self, offset: u64) -> bool {
        self.eof_seen && offset >= self.eof_end_offset
    }

    pub fn get_chunk(&self, offset_bytes: u64) -> Option<&[u8]> {
        let idx = offset_bytes / (self.chunk_size as u64);
        self.chunks.get(&idx).map(|v| v.as_slice())
    }

    fn is_pinned(&self, idx: u64) -> bool {
        if idx < PINNED_EDGE_CHUNKS {
            return true;
        }
        if self.file_size_bytes > 0 {
            let cs = self.chunk_size as u64;
            let total_chunks = self.file_size_bytes.div_ceil(cs);
            if total_chunks > PINNED_EDGE_CHUNKS && idx >= total_chunks - PINNED_EDGE_CHUNKS {
                return true;
            }
        }
        false
    }

    pub fn on_chunk_received(&mut self, chunk: &StreamChunkDataPayload) {
        if self.closed || chunk.stream_id != self.stream_id || chunk.offset_bytes < 0 {
            return;
        }
        let off = chunk.offset_bytes as u64;
        let cs = self.chunk_size as u64;
        let idx = off / cs;
        if let std::collections::hash_map::Entry::Vacant(e) = self.chunks.entry(idx) {
            self.total_received_bytes += chunk.data.len() as u64;
            e.insert(chunk.data.clone());
            self.lru.push_back(idx);
        }
        self.in_flight.remove(&idx);
        if chunk.eof {
            self.eof_seen = true;
            self.eof_end_offset = off + chunk.data.len() as u64;
        }
        if self.chunks.len() > MAX_CACHED_CHUNKS {
            let mut tries = self.lru.len();
            while self.chunks.len() > MAX_CACHED_CHUNKS && tries > 0 {
                tries -= 1;
                if let Some(ev) = self.lru.pop_front() {
                    if self.is_pinned(ev) {
                        self.lru.push_back(ev);
                    } else if let Some(removed) = self.chunks.remove(&ev) {
                        self.total_received_bytes = self
                            .total_received_bytes
                            .saturating_sub(removed.len() as u64);
                    }
                }
            }
        }
    }

    /// Reads currently cached contiguous bytes starting at `offset` into `dst`.
    /// Returns `0` if EOF is reached or `None` if the requested byte is missing from cache.
    pub fn try_read(&self, offset: u64, max_len: usize) -> Option<Vec<u8>> {
        if self.closed {
            return Some(Vec::new());
        }
        if self.eof_seen && offset >= self.eof_end_offset {
            return Some(Vec::new());
        }
        if self.file_size_bytes > 0 && offset >= self.file_size_bytes {
            return Some(Vec::new());
        }
        let cs = self.chunk_size as u64;
        let mut idx = offset / cs;
        let data = self.chunks.get(&idx)?;
        let intra = (offset % cs) as usize;
        if intra >= data.len() {
            return Some(Vec::new());
        }
        let first_avail = (data.len() - intra).min(max_len);
        let mut out = Vec::with_capacity(first_avail);
        out.extend_from_slice(&data[intra..intra + first_avail]);
        let mut can_continue = data.len() == self.chunk_size;
        idx += 1;
        while can_continue && out.len() < max_len {
            let Some(next_chunk) = self.chunks.get(&idx) else {
                break;
            };
            let take = (max_len - out.len()).min(next_chunk.len());
            if take == 0 {
                break;
            }
            out.extend_from_slice(&next_chunk[..take]);
            can_continue = next_chunk.len() == self.chunk_size;
            idx += 1;
        }
        Some(out)
    }

    /// Plans missing chunk requests starting from `offset` across `prefetch_ahead + 1` chunks,
    /// marking dispatched chunks in flight against `now_ms` and retrying stalled requests after `retry_ms`.
    pub fn plan_missing_from(&mut self, offset: u64, now_ms: i64) -> Vec<ChunkRequestPlan> {
        if self.closed {
            return Vec::new();
        }
        let cs = self.chunk_size as u64;
        let first_idx = offset / cs;
        let mut out = Vec::new();
        for step in 0..=self.prefetch_ahead {
            let idx = first_idx + (step as u64);
            let off = idx * cs;
            if self.file_size_bytes > 0 && off >= self.file_size_bytes {
                break;
            }
            if self.eof_seen && off >= self.eof_end_offset {
                break;
            }
            if self.chunks.contains_key(&idx) {
                continue;
            }
            let recent = self
                .in_flight
                .get(&idx)
                .is_some_and(|sent| now_ms.saturating_sub(*sent) < self.retry_ms);
            if recent {
                continue;
            }
            self.in_flight.insert(idx, now_ms);
            let len = if self.file_size_bytes > 0 {
                (self.file_size_bytes - off).min(cs) as usize
            } else {
                self.chunk_size
            };
            out.push(ChunkRequestPlan {
                offset_bytes: off,
                length_bytes: len,
            });
        }
        out
    }

    /// Plans an initial edge warm-up covering the opening `head_bytes` plus the final `tail_chunks`
    /// (for MP4 `moov`-at-end and MKV `Cues` index tables).
    pub fn plan_edge_warmup(
        &mut self,
        head_bytes: u64,
        tail_chunks: u64,
        now_ms: i64,
    ) -> Vec<ChunkRequestPlan> {
        if self.closed {
            return Vec::new();
        }
        let cs = self.chunk_size as u64;
        let head_count = head_bytes.div_ceil(cs).max(1);
        let total_chunks = if self.file_size_bytes > 0 {
            self.file_size_bytes.div_ceil(cs)
        } else {
            head_count
        };
        let mut out = Vec::new();
        let head_end = head_count.min(total_chunks);
        for idx in 0..head_end {
            let off = idx * cs;
            if self.chunks.contains_key(&idx) {
                continue;
            }
            self.in_flight.insert(idx, now_ms);
            let len = if self.file_size_bytes > 0 {
                (self.file_size_bytes - off).min(cs) as usize
            } else {
                self.chunk_size
            };
            out.push(ChunkRequestPlan {
                offset_bytes: off,
                length_bytes: len,
            });
        }
        if self.file_size_bytes > 0 && tail_chunks > 0 && total_chunks > head_end {
            let tail_start = total_chunks.saturating_sub(tail_chunks).max(head_end);
            for idx in tail_start..total_chunks {
                let off = idx * cs;
                if self.chunks.contains_key(&idx) {
                    continue;
                }
                self.in_flight.insert(idx, now_ms);
                let len = (self.file_size_bytes - off).min(cs) as usize;
                out.push(ChunkRequestPlan {
                    offset_bytes: off,
                    length_bytes: len,
                });
            }
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn try_read_spans_contiguous_cached_chunks_and_plans_edge_warmup() {
        let cs = 4096usize;
        let total = (cs as u64) * 32 + 100;
        let mut store = ChunkStore::new(
            "s-fast".into(),
            total,
            cs,
            PREFETCH_WINDOWS,
            RETRY_WINDOWS_MS,
        );
        let warmup = store.plan_edge_warmup(16 * 1024, 2, 1000);
        // 4 head chunks (16 KiB / 4 KiB) + 2 tail chunks (#31, #32)
        assert_eq!(warmup.len(), 6);
        assert_eq!(warmup[0].offset_bytes, 0);
        assert_eq!(warmup[4].offset_bytes, 31 * (cs as u64));
        assert_eq!(warmup[5].offset_bytes, 32 * (cs as u64));
        assert_eq!(warmup[5].length_bytes, 100);

        store.on_chunk_received(&StreamChunkDataPayload {
            stream_id: "s-fast".into(),
            offset_bytes: 0,
            data: vec![0xAA; cs],
            eof: false,
        });
        store.on_chunk_received(&StreamChunkDataPayload {
            stream_id: "s-fast".into(),
            offset_bytes: cs as i64,
            data: vec![0xBB; cs],
            eof: false,
        });

        let spanned = store.try_read((cs - 8) as u64, 24).unwrap();
        assert_eq!(spanned.len(), 24);
        assert_eq!(&spanned[..8], &[0xAA; 8]);
        assert_eq!(&spanned[8..], &[0xBB; 16]);
    }
}
