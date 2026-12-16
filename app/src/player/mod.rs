//! Unified playback engine abstraction (`MpvEngine` primary + `LegacyEngine` fallback).

pub mod legacy;
pub mod mpv;

use crate::mechanics::EQ_BANDS_HZ;

/// Active playback backend implementation.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum EngineKind {
    #[default]
    Mpv,
    Legacy,
}

impl EngineKind {
    pub fn label(self) -> &'static str {
        match self {
            EngineKind::Mpv => "libmpv (Hardware GL)",
            EngineKind::Legacy => "Legacy FFmpeg",
        }
    }
}

/// Parameters required to open a media file, URL, or stream.
#[derive(Clone, Debug)]
pub struct OpenMediaRequest {
    pub source: String,
    pub start_pos: f64,
    pub start_paused: bool,
    pub speed: f64,
    pub volume_percent: f32,
    pub muted: bool,
    pub audio_track_index: Option<i64>,
    pub external_audio: Option<String>,
    pub sub_track_index: Option<i64>,
    pub external_sub: Option<String>,
    pub http_user_agent: Option<String>,
    pub http_header_fields: Vec<String>,
    pub hwdec: bool,
    pub video_off: bool,
}

impl Default for OpenMediaRequest {
    fn default() -> Self {
        Self {
            source: String::new(),
            start_pos: 0.0,
            start_paused: false,
            speed: 1.0,
            volume_percent: 100.0,
            muted: false,
            audio_track_index: None,
            external_audio: None,
            sub_track_index: None,
            external_sub: None,
            http_user_agent: None,
            http_header_fields: Vec::new(),
            hwdec: true,
            video_off: false,
        }
    }
}

/// Complete live audio DSP configuration mapped to both libmpv and legacy FFmpeg.
#[derive(Clone, Debug, PartialEq)]
pub struct AudioEffectsConfig {
    pub eq_enabled: bool,
    pub eq_bands: [f32; 5],
    pub bass_boost: f32,
    pub dialogue_boost: bool,
    pub spatial: bool,
    pub reverb_preset: usize,
    pub night_mode: bool,
    pub normalize: bool,
    pub mono: bool,
    pub reverse_stereo: bool,
    pub audio_delay_secs: f64,
    pub pitch_correction: bool,
    pub fade_in: bool,
}

impl Default for AudioEffectsConfig {
    fn default() -> Self {
        Self {
            eq_enabled: false,
            eq_bands: [0.0; 5],
            bass_boost: 0.0,
            dialogue_boost: false,
            spatial: false,
            reverb_preset: 0,
            night_mode: false,
            normalize: false,
            mono: false,
            reverse_stereo: false,
            audio_delay_secs: 0.0,
            pitch_correction: true,
            fade_in: false,
        }
    }
}

/// Live subtitle rendering configuration passed to `mpv` properties.
#[derive(Clone, Debug, PartialEq)]
pub struct SubtitleRenderConfig {
    pub visible: bool,
    pub track_id: Option<i64>,
    pub delay_secs: f64,
    pub speed: f64,
    pub scale: f32,
    pub color_rgb: [u8; 3],
    pub background: bool,
    pub bottom_offset: f32,
    pub alignment: u8,
}

impl Default for SubtitleRenderConfig {
    fn default() -> Self {
        Self {
            visible: true,
            track_id: None,
            delay_secs: 0.0,
            speed: 1.0,
            scale: 1.0,
            color_rgb: [255, 255, 255],
            background: false,
            bottom_offset: 24.0,
            alignment: 2,
        }
    }
}

/// Live video transform and colour tuning properties.
#[derive(Clone, Debug, PartialEq)]
pub struct VideoTransformConfig {
    pub rotate_deg: u32,
    pub mirror: bool,
    pub flip: bool,
    pub deinterlace: bool,
    pub brightness: f32,
    pub contrast: f32,
    pub saturation: f32,
    pub gamma: f32,
    pub hdr_mode: crate::hdr::HdrMode,
    pub display_hdr_capable: bool,
}

impl Default for VideoTransformConfig {
    fn default() -> Self {
        Self {
            rotate_deg: 0,
            mirror: false,
            flip: false,
            deinterlace: false,
            brightness: 0.0,
            contrast: 1.0,
            saturation: 1.0,
            gamma: 1.0,
            hdr_mode: crate::hdr::HdrMode::Auto,
            display_hdr_capable: false,
        }
    }
}

/// Audio or subtitle track metadata reported by the engine.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct TrackDescriptor {
    pub id: i64,
    pub title: String,
    pub lang: Option<String>,
    pub codec: Option<String>,
    pub selected: bool,
}

/// Discrete events emitted by a playback engine.
#[derive(Clone, Debug)]
pub enum EngineEvent {
    FileLoaded {
        duration: f64,
        width: u32,
        height: u32,
        fps: f64,
        audio_tracks: Vec<TrackDescriptor>,
        sub_tracks: Vec<TrackDescriptor>,
    },
    SeekCompleted,
    EndOfFile {
        error: Option<String>,
    },
    TracksChanged {
        audio_tracks: Vec<TrackDescriptor>,
        sub_tracks: Vec<TrackDescriptor>,
    },
}

/// Build an FFmpeg `lavfi` filter chain suitable for mpv's live `af` property.
///
/// Positive `adelay` delays audio relative to video; negative A/V delay uses `audio-delay` in mpv,
/// and `set_audio_filters` sets `audio-delay` directly so A/V offset stays sample-accurate in both
/// directions while keeping `lavfi` valid for every preset.
pub fn build_mpv_af_chain(cfg: &AudioEffectsConfig) -> String {
    let mut parts: Vec<String> = Vec::new();
    if cfg.mono {
        // Keep stereo output layout (identical mono sum on L+R) so live toggles never renegotiate WASAPI channels.
        parts.push("pan=stereo|c0=0.5*c0+0.5*c1|c1=0.5*c0+0.5*c1".into());
    } else if cfg.reverse_stereo {
        parts.push("pan=stereo|c0=c1|c1=c0".into());
    }
    if cfg.eq_enabled {
        for (&hz, &gain) in EQ_BANDS_HZ.iter().zip(cfg.eq_bands.iter()) {
            let clamped = gain.clamp(-15.0, 15.0);
            if clamped.abs() > 0.1 {
                parts.push(format!("equalizer=f={hz}:t=o:w=1.2:g={clamped:.2}"));
            }
        }
    }
    if cfg.bass_boost > 0.1 {
        parts.push(format!(
            "bass=g={:.2}:f=110",
            cfg.bass_boost.clamp(0.0, 12.0)
        ));
    }
    if cfg.dialogue_boost {
        parts.push("highpass=f=90".into());
        parts.push("equalizer=f=250:t=o:w=1:g=-3".into());
        parts.push("equalizer=f=2800:t=o:w=1.4:g=6".into());
    }
    if cfg.spatial && !cfg.mono {
        parts.push("extrastereo=m=1.8".into());
    }
    match cfg.reverb_preset {
        1 => parts.push("aecho=0.8:0.88:22:0.22".into()),
        2 => parts.push("aecho=0.8:0.88:42:0.28".into()),
        3 => parts.push("aecho=0.8:0.9:70:0.35".into()),
        4 => parts.push("aecho=0.8:0.9:55|95:0.32|0.22".into()),
        5 => parts.push("aecho=0.8:0.9:75|130:0.38|0.28".into()),
        6 => parts.push("aecho=0.8:0.85:18|37:0.35|0.25".into()),
        _ => {}
    }
    if cfg.night_mode {
        parts.push("acompressor=threshold=0.1:ratio=4:attack=5:release=120:makeup=3".into());
    }
    if cfg.normalize {
        parts.push("dynaudnorm=f=150:g=15:p=0.9".into());
    }
    if cfg.audio_delay_secs > 0.0005 {
        let ms = (cfg.audio_delay_secs * 1000.0).round() as u32;
        parts.push(format!("adelay=delays={ms}:all=1"));
    }
    if cfg.fade_in {
        parts.push("afade=t=in:st=0:d=0.35".into());
    }
    if parts.is_empty() {
        String::new()
    } else {
        format!("lavfi=[{}]", parts.join(","))
    }
}

/// Core playback engine contract implemented by `MpvEngine` and the legacy FFmpeg fallback.
pub trait PlayerEngine {
    fn kind(&self) -> EngineKind;
    fn open(&mut self, req: &OpenMediaRequest) -> Result<(), String>;
    fn stop(&mut self);
    fn play(&mut self) -> Result<(), String>;
    fn pause(&mut self) -> Result<(), String>;
    fn seek_exact(&mut self, seconds: f64) -> Result<(), String>;
    fn step_frame(&mut self, forward: bool) -> Result<(), String>;
    fn set_speed(&mut self, speed: f64) -> Result<(), String>;
    fn set_volume(&mut self, volume_percent: f32, muted: bool) -> Result<(), String>;
    fn select_audio_track(&mut self, track_id: i64) -> Result<(), String>;
    fn select_video_track(&mut self, _track_id: Option<i64>) -> Result<(), String> {
        Ok(())
    }
    fn load_external_audio(&mut self, path: &str) -> Result<(), String>;
    fn select_subtitle_track(&mut self, track_id: Option<i64>) -> Result<(), String>;
    fn load_external_subtitle(&mut self, path: &str) -> Result<(), String>;
    fn set_audio_filters(&mut self, cfg: &AudioEffectsConfig) -> Result<(), String>;
    fn set_audio_delay(&mut self, delay_secs: f64) -> Result<(), String>;
    fn apply_subtitle_style(&mut self, cfg: &SubtitleRenderConfig) -> Result<(), String>;
    fn apply_video_transform(&mut self, cfg: &VideoTransformConfig) -> Result<(), String>;
    fn position(&self) -> f64;
    fn duration(&self) -> f64;
    fn is_paused(&self) -> bool;
    fn is_idle(&self) -> bool;
    /// Whether playback is momentarily paused waiting for demuxer/stream cache.
    fn is_buffering(&self) -> bool {
        false
    }
    /// Forward demuxer/stream cache duration in seconds, if exposed by the backend.
    fn buffered_secs(&self) -> f64 {
        0.0
    }
    fn video_dimensions(&self) -> (u32, u32);
    fn audio_tracks(&self) -> Vec<TrackDescriptor>;
    fn sub_tracks(&self) -> Vec<TrackDescriptor>;
    fn video_tracks(&self) -> Vec<TrackDescriptor> {
        Vec::new()
    }
    fn poll_events(&mut self) -> Vec<EngineEvent>;
}
