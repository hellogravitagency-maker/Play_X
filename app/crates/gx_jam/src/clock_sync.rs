use crate::protocol::ClockPongPayload;

pub const BURST_SAMPLE_COUNT: usize = 8;
pub const PING_INTERVAL_MS: i64 = 100;
pub const INITIAL_RETRY_MS: i64 = 2_500;
pub const RESYNC_INTERVAL_MS: i64 = 8_000;
pub const EWMA_ALPHA: f64 = 0.2;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ClockSample {
    pub rtt_ms: i64,
    pub offset_ms: i64,
}

#[derive(Debug, Clone)]
pub struct ClockSync {
    pub offset_ms: i64,
    pub best_rtt_ms: i64,
    pub is_synced: bool,
    initial_burst_done: bool,
    burst_samples: Vec<ClockSample>,
    last_burst_started_at_ms: i64,
    last_ping_sent_at_ms: i64,
    next_ping_id: i64,
    burst_pings_sent: usize,
}

impl Default for ClockSync {
    fn default() -> Self {
        Self {
            offset_ms: 0,
            best_rtt_ms: 0,
            is_synced: false,
            initial_burst_done: false,
            burst_samples: Vec::with_capacity(BURST_SAMPLE_COUNT),
            last_burst_started_at_ms: i64::MIN,
            last_ping_sent_at_ms: i64::MIN,
            next_ping_id: 1,
            burst_pings_sent: 0,
        }
    }
}

impl ClockSync {
    pub fn new() -> Self {
        Self::default()
    }

    /// Returns `(ping_id, t0_ms)` if the next burst ping should be dispatched at `local_now_ms`.
    pub fn next_ping_if_due(&mut self, local_now_ms: i64) -> Option<(i64, i64)> {
        let retry_interval = if self.initial_burst_done {
            RESYNC_INTERVAL_MS
        } else {
            INITIAL_RETRY_MS
        };
        let need_new_burst = self.last_burst_started_at_ms == i64::MIN
            || local_now_ms.saturating_sub(self.last_burst_started_at_ms) >= RESYNC_INTERVAL_MS
            || (!self.initial_burst_done
                && local_now_ms.saturating_sub(self.last_burst_started_at_ms) >= retry_interval);

        if need_new_burst {
            if self.burst_samples.len() >= 3 && self.burst_samples.len() < BURST_SAMPLE_COUNT {
                if let Some(lowest) = self.burst_samples.iter().min_by_key(|s| s.rtt_ms).copied() {
                    self.best_rtt_ms = lowest.rtt_ms;
                    self.offset_ms = if !self.initial_burst_done {
                        self.initial_burst_done = true;
                        lowest.offset_ms
                    } else {
                        ((1.0 - EWMA_ALPHA) * (self.offset_ms as f64)
                            + EWMA_ALPHA * (lowest.offset_ms as f64))
                            .round() as i64
                    };
                }
            }
            self.last_burst_started_at_ms = local_now_ms;
            self.burst_pings_sent = 0;
            self.burst_samples.clear();
        }

        if self.burst_pings_sent < BURST_SAMPLE_COUNT
            && (self.last_ping_sent_at_ms == i64::MIN
                || local_now_ms.saturating_sub(self.last_ping_sent_at_ms) >= PING_INTERVAL_MS)
        {
            let ping_id = self.next_ping_id;
            self.next_ping_id += 1;
            self.last_ping_sent_at_ms = local_now_ms;
            self.burst_pings_sent += 1;
            return Some((ping_id, local_now_ms));
        }
        None
    }

    /// Processes a received `CLOCK_PONG` and returns the computed RTT/offset sample.
    pub fn on_pong(&mut self, pong: &ClockPongPayload, local_recv_ms: i64) -> ClockSample {
        if local_recv_ms < pong.t0_ms {
            return ClockSample {
                rtt_ms: self.best_rtt_ms,
                offset_ms: self.offset_ms,
            };
        }
        let raw_rtt = (local_recv_ms - pong.t0_ms) - (pong.host_send_ms - pong.host_recv_ms);
        let rtt_ms = raw_rtt.max(0);
        let offset_ms =
            ((pong.host_recv_ms - pong.t0_ms) + (pong.host_send_ms - local_recv_ms)) / 2;
        let sample = ClockSample { rtt_ms, offset_ms };
        self.burst_samples.push(sample);
        self.is_synced = true;

        if let Some(lowest) = self.burst_samples.iter().min_by_key(|s| s.rtt_ms).copied() {
            if !self.initial_burst_done
                || self.burst_samples.len() >= BURST_SAMPLE_COUNT
                || lowest.rtt_ms < self.best_rtt_ms
                || self.best_rtt_ms == 0
            {
                self.best_rtt_ms = lowest.rtt_ms;
            }
            if !self.initial_burst_done {
                self.offset_ms = lowest.offset_ms;
                if self.burst_samples.len() >= BURST_SAMPLE_COUNT {
                    self.initial_burst_done = true;
                }
            } else if self.burst_samples.len() >= BURST_SAMPLE_COUNT {
                self.offset_ms = ((1.0 - EWMA_ALPHA) * (self.offset_ms as f64)
                    + EWMA_ALPHA * (lowest.offset_ms as f64))
                    .round() as i64;
                // Keep synced burst bounded once applied so extra late pongs do not re-trigger EWMA.
                self.burst_samples.clear();
            }
        }
        sample
    }

    pub fn local_to_host_ms(&self, local_now_ms: i64) -> i64 {
        local_now_ms.saturating_add(self.offset_ms)
    }

    pub fn host_to_local_ms(&self, host_time_ms: i64) -> i64 {
        host_time_ms.saturating_sub(self.offset_ms)
    }

    pub fn reset_burst_keep_synced(&mut self) {
        self.burst_samples.clear();
        self.last_burst_started_at_ms = i64::MIN;
        self.last_ping_sent_at_ms = i64::MIN;
        self.burst_pings_sent = 0;
    }

    pub fn reset(&mut self) {
        self.burst_samples.clear();
        self.is_synced = false;
        self.initial_burst_done = false;
        self.last_burst_started_at_ms = i64::MIN;
        self.last_ping_sent_at_ms = i64::MIN;
        self.burst_pings_sent = 0;
        self.offset_ms = 0;
        self.best_rtt_ms = 0;
    }
}
