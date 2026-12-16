//! Legacy FFmpeg + rodio playback engine kept behind `--legacy-engine` and Settings toggle.

use crate::media::{self, AudioOut, AudioParams, Tools, VideoDecoder, VideoFrame, VideoParams};

use super::{
    AudioEffectsConfig, EngineEvent, EngineKind, OpenMediaRequest, PlayerEngine,
    SubtitleRenderConfig, TrackDescriptor, VideoTransformConfig,
};

/// Wraps `VideoDecoder` + `AudioOut` behind the unified `PlayerEngine` contract.
pub struct LegacyEngine {
    pub tools: Option<Tools>,
    pub decoder: Option<VideoDecoder>,
    pub audio: Option<AudioOut>,
    pub duration_s: f64,
    pub position_s: f64,
    pub paused: bool,
    pub dims: (u32, u32),
    pub last_req: Option<OpenMediaRequest>,
    pub cached_info: Option<(String, crate::media::MediaInfo)>,
}

impl LegacyEngine {
    pub fn new(tools: Option<Tools>, audio: Option<AudioOut>) -> Self {
        Self {
            tools,
            decoder: None,
            audio,
            duration_s: 0.0,
            position_s: 0.0,
            paused: true,
            dims: (0, 0),
            last_req: None,
            cached_info: None,
        }
    }

    /// Seeds cached metadata so opening or seeking avoids redundant `ffprobe` launches.
    pub fn set_cached_info(&mut self, source: String, info: crate::media::MediaInfo) {
        self.cached_info = Some((source, info));
    }

    pub fn try_recv_frame(&self) -> Result<VideoFrame, std::sync::mpsc::TryRecvError> {
        match &self.decoder {
            Some(d) => d.rx.try_recv(),
            None => Err(std::sync::mpsc::TryRecvError::Disconnected),
        }
    }
}

impl PlayerEngine for LegacyEngine {
    fn kind(&self) -> EngineKind {
        EngineKind::Legacy
    }

    fn open(&mut self, req: &OpenMediaRequest) -> Result<(), String> {
        let tools = self
            .tools
            .as_ref()
            .ok_or_else(|| "FFmpeg tools are required for legacy engine".to_string())?;
        self.last_req = Some(req.clone());
        let info = self
            .cached_info
            .as_ref()
            .filter(|(src, _)| src == &req.source)
            .map(|(_, info)| info.clone())
            .or_else(|| {
                let probed =
                    media::probe_with_ua(tools, &req.source, req.http_user_agent.as_deref());
                if let Some(ref info) = probed {
                    self.cached_info = Some((req.source.clone(), info.clone()));
                }
                probed
            });
        self.duration_s = info.as_ref().map_or(0.0, |i| i.duration);
        self.dims = info.as_ref().map_or((0, 0), |i| (i.width, i.height));
        self.position_s = req.start_pos.max(0.0);
        self.paused = req.start_paused;

        if !req.video_off {
            self.decoder = VideoDecoder::start(
                tools,
                &VideoParams {
                    source: req.source.clone(),
                    start: req.start_pos.max(0.0),
                    width: info.as_ref().map_or(1280, |i| i.width.max(2) as usize),
                    height: info.as_ref().map_or(720, |i| i.height.max(2) as usize),
                    fps: info.as_ref().map_or(30.0, |i| i.fps) * req.speed.clamp(0.25, 4.0),
                    hw: req.hwdec,
                    filters: String::new(),
                    hq: true,
                    user_agent: req.http_user_agent.clone(),
                },
            );
        } else {
            self.decoder = None;
        }
        if let Some(a) = &mut self.audio {
            a.set_volume(if req.muted {
                0.0
            } else {
                req.volume_percent / 100.0
            });
            a.start(
                tools,
                &AudioParams {
                    source: req.source.clone(),
                    start: req.start_pos.max(0.0),
                    track: req.audio_track_index.unwrap_or(0).max(0) as usize,
                    speed: req.speed,
                    pad: 0.0,
                    eq: None,
                    bass: 0.0,
                    dialogue: false,
                    spatial: false,
                    reverb: 0,
                    night: false,
                    normalize: false,
                    mono: false,
                    reverse_stereo: false,
                    fade_in: false,
                    user_agent: req.http_user_agent.clone(),
                },
            );
        }
        Ok(())
    }

    fn stop(&mut self) {
        self.decoder = None;
        if let Some(a) = &mut self.audio {
            a.stop();
        }
        self.paused = true;
    }

    fn play(&mut self) -> Result<(), String> {
        if let Some(a) = &self.audio {
            a.play();
        }
        self.paused = false;
        Ok(())
    }

    fn pause(&mut self) -> Result<(), String> {
        if let Some(a) = &self.audio {
            a.pause();
        }
        self.paused = true;
        Ok(())
    }

    fn seek_exact(&mut self, seconds: f64) -> Result<(), String> {
        let Some(mut req) = self.last_req.clone() else {
            return Ok(());
        };
        req.start_pos = seconds.max(0.0);
        req.start_paused = self.paused;
        self.open(&req)
    }

    fn step_frame(&mut self, _forward: bool) -> Result<(), String> {
        self.pause()
    }

    fn set_speed(&mut self, speed: f64) -> Result<(), String> {
        if let Some(a) = &self.audio {
            a.set_speed(speed as f32);
        }
        Ok(())
    }

    fn set_volume(&mut self, volume_percent: f32, muted: bool) -> Result<(), String> {
        if let Some(a) = &mut self.audio {
            a.set_volume(if muted { 0.0 } else { volume_percent / 100.0 });
        }
        Ok(())
    }

    fn select_audio_track(&mut self, track_id: i64) -> Result<(), String> {
        if let Some(mut req) = self.last_req.clone() {
            req.audio_track_index = Some(track_id);
            req.start_pos = self.position_s;
            return self.open(&req);
        }
        Ok(())
    }

    fn load_external_audio(&mut self, path: &str) -> Result<(), String> {
        if let Some(mut req) = self.last_req.clone() {
            req.external_audio = Some(path.to_string());
            req.start_pos = self.position_s;
            return self.open(&req);
        }
        Ok(())
    }

    fn select_subtitle_track(&mut self, _track_id: Option<i64>) -> Result<(), String> {
        Ok(())
    }

    fn load_external_subtitle(&mut self, _path: &str) -> Result<(), String> {
        Ok(())
    }

    fn set_audio_filters(&mut self, _cfg: &AudioEffectsConfig) -> Result<(), String> {
        Ok(())
    }

    fn set_audio_delay(&mut self, _delay_secs: f64) -> Result<(), String> {
        Ok(())
    }

    fn apply_subtitle_style(&mut self, _cfg: &SubtitleRenderConfig) -> Result<(), String> {
        Ok(())
    }

    fn apply_video_transform(&mut self, _cfg: &VideoTransformConfig) -> Result<(), String> {
        Ok(())
    }

    fn position(&self) -> f64 {
        self.position_s
    }

    fn duration(&self) -> f64 {
        self.duration_s
    }

    fn is_paused(&self) -> bool {
        self.paused
    }

    fn is_idle(&self) -> bool {
        self.decoder.is_none()
    }

    fn video_dimensions(&self) -> (u32, u32) {
        self.dims
    }

    fn audio_tracks(&self) -> Vec<TrackDescriptor> {
        Vec::new()
    }

    fn sub_tracks(&self) -> Vec<TrackDescriptor> {
        Vec::new()
    }

    fn poll_events(&mut self) -> Vec<EngineEvent> {
        Vec::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cached_info_seeds_legacy_engine_without_reprobing() {
        let mut eng = LegacyEngine::new(None, None);
        let info = crate::media::MediaInfo {
            duration: 123.4,
            width: 1920,
            height: 1080,
            fps: 24.0,
            video_codec: "h264".into(),
            container: "mkv".into(),
            bit_rate: 8_000_000,
            ..Default::default()
        };
        eng.set_cached_info("sample.mkv".into(), info);
        assert_eq!(eng.cached_info.as_ref().unwrap().0, "sample.mkv");
        assert_eq!(eng.cached_info.as_ref().unwrap().1.width, 1920);
        // Seeking when no active open request occurred returns cleanly without launching ffprobe.
        assert!(eng.seek_exact(12.5).is_ok());
    }
}
