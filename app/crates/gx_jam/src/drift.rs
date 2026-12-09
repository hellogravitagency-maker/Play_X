use crate::protocol::RoomStatePayload;

pub const DEADBAND_ENTER_MS: i64 = 90;
pub const DEADBAND_EXIT_MS: i64 = 35;
pub const TIGHT_DEADBAND_ENTER_MS: i64 = 55;
pub const TIGHT_DEADBAND_EXIT_MS: i64 = 25;
pub const PAUSED_SEEK_DEADBAND_MS: i64 = 180;
pub const HARD_SEEK_THRESHOLD_MS: i64 = 1400;
pub const TIGHT_HARD_SEEK_THRESHOLD_MS: i64 = 1000;
pub const SEEK_LEAD_COMPENSATION_MS: i64 = 150;
pub const MAX_RATE_NUDGE: f32 = 0.05;
pub const DRIFT_DIVISOR: f32 = 2500.0;
pub const TIGHT_DRIFT_DIVISOR: f32 = 1700.0;
pub const SEEK_COOLDOWN_MS: i64 = 2400;
pub const SMALL_SEEK_COOLDOWN_MS: i64 = 2600;

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum DriftCorrection {
    None {
        drift_ms: i64,
        nominal_rate: f32,
    },
    RateNudge {
        drift_ms: i64,
        target_rate: f32,
    },
    HardSeek {
        drift_ms: i64,
        target_position_ms: i64,
        nominal_rate: f32,
    },
}

#[derive(Clone, Debug, Default)]
pub struct DriftController {
    pub tight_sync: bool,
    currently_nudging: bool,
}

impl DriftController {
    pub fn new(tight_sync: bool) -> Self {
        Self {
            tight_sync,
            currently_nudging: false,
        }
    }

    pub fn expected_position_ms(state: &RoomStatePayload, host_now_ms: i64) -> i64 {
        if !state.playing {
            return state.position_ms.max(0);
        }
        let elapsed_host_ms = (host_now_ms - state.host_time_ms).max(0);
        let delta = ((elapsed_host_ms as f64) * (state.rate as f64)).round() as i64;
        state.position_ms.saturating_add(delta).max(0)
    }

    pub fn evaluate(
        &mut self,
        state: &RoomStatePayload,
        host_now_ms: i64,
        local_position_ms: i64,
    ) -> DriftCorrection {
        let expected = Self::expected_position_ms(state, host_now_ms);
        let drift_ms = local_position_ms - expected;
        let abs_drift = drift_ms.abs();
        let nominal_rate = state.rate.clamp(0.25, 4.0);

        let (enter_ms, exit_ms, hard_seek_ms, divisor) = if self.tight_sync {
            (
                TIGHT_DEADBAND_ENTER_MS,
                TIGHT_DEADBAND_EXIT_MS,
                TIGHT_HARD_SEEK_THRESHOLD_MS,
                TIGHT_DRIFT_DIVISOR,
            )
        } else {
            (
                DEADBAND_ENTER_MS,
                DEADBAND_EXIT_MS,
                HARD_SEEK_THRESHOLD_MS,
                DRIFT_DIVISOR,
            )
        };

        if !state.playing {
            self.currently_nudging = false;
            return if abs_drift >= PAUSED_SEEK_DEADBAND_MS {
                DriftCorrection::HardSeek {
                    drift_ms,
                    target_position_ms: expected.max(0),
                    nominal_rate,
                }
            } else {
                DriftCorrection::None {
                    drift_ms,
                    nominal_rate,
                }
            };
        }

        if abs_drift > hard_seek_ms {
            self.currently_nudging = false;
            return DriftCorrection::HardSeek {
                drift_ms,
                target_position_ms: (expected + SEEK_LEAD_COMPENSATION_MS).max(0),
                nominal_rate,
            };
        }

        let should_nudge = if self.currently_nudging {
            abs_drift >= exit_ms
        } else {
            abs_drift >= enter_ms
        };

        if !should_nudge {
            self.currently_nudging = false;
            DriftCorrection::None {
                drift_ms,
                nominal_rate,
            }
        } else {
            self.currently_nudging = true;
            let factor_delta = ((drift_ms as f32) / divisor).clamp(-MAX_RATE_NUDGE, MAX_RATE_NUDGE);
            let target_rate = (nominal_rate * (1.0 - factor_delta)).clamp(0.25, 4.0);
            DriftCorrection::RateNudge {
                drift_ms,
                target_rate,
            }
        }
    }

    pub fn reset(&mut self) {
        self.currently_nudging = false;
    }
}
