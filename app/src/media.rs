//! Media engine: FFmpeg processes decode video to RGBA frames and audio to PCM, which rodio plays.

use eframe::egui::ColorImage;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::thread;
use std::time::{Duration, SystemTime};

/// Video extensions (MediaExtensions / ote lists, trimmed to what FFmpeg opens).
pub const VIDEO_EXTS: &[&str] = &[
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "3gp", "3g2", "ts", "m2ts", "mts", "mpg", "mpeg",
    "mpe", "ogv", "ogm", "vob", "rm", "rmvb", "asf", "divx", "f4v", "mxf", "dv", "nut", "wtv", "tp", "trp",
];
pub const AUDIO_EXTS: &[&str] = &["mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "ac3", "dts"];
/// Text subtitle formats read by the built-in parser (SubtitleFactory lists 13; these are the text ones).
pub const SUB_EXTS: &[&str] = &["srt", "vtt", "ass", "ssa", "sub", "smi", "sami", "mpl", "txt"];

#[derive(Clone)]
pub struct Tools {
    pub ffmpeg: PathBuf,
    pub ffprobe: PathBuf,
}

pub fn find_tools() -> Option<Tools> {
    let exe = |n: &str| if cfg!(windows) { format!("{n}.exe") } else { n.to_string() };
    let mut dirs: Vec<PathBuf> = Vec::new();
    if let Some(d) = std::env::current_exe().ok().and_then(|p| p.parent().map(Path::to_path_buf)) {
        dirs.push(d.join("ffmpeg"));
        dirs.push(d);
    }
    if let Some(path) = std::env::var_os("PATH") {
        dirs.extend(std::env::split_paths(&path));
    }
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        let packages = PathBuf::from(local).join("Microsoft").join("WinGet").join("Packages");
        for e in std::fs::read_dir(packages).into_iter().flatten().flatten() {
            if e.file_name().to_string_lossy().to_lowercase().contains("ffmpeg") {
                for inner in std::fs::read_dir(e.path()).into_iter().flatten().flatten() {
                    dirs.push(inner.path().join("bin"));
                }
            }
        }
    }
    dirs.push(PathBuf::from(r"C:\ffmpeg\bin"));
    dirs.push(PathBuf::from(r"C:\Program Files\ffmpeg\bin"));
    dirs.push(PathBuf::from("/opt/homebrew/bin"));
    dirs.push(PathBuf::from("/usr/local/bin"));
    for d in dirs {
        let (f, p) = (d.join(exe("ffmpeg")), d.join(exe("ffprobe")));
        if f.is_file() && p.is_file() {
            return Some(Tools { ffmpeg: f, ffprobe: p });
        }
    }
    None
}

fn command(program: &Path) -> Command {
    let mut c = Command::new(program);
    c.stdin(Stdio::null()).stderr(Stdio::null());
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        c.creation_flags(0x0800_0000); // no console window
    }
    c
}

#[derive(Clone, Debug, Default)]
pub struct Track {
    pub codec: String,
    pub language: String,
    pub title: String,
    pub channels: u32,
}

impl Track {
    pub fn label(&self, i: usize) -> String {
        let mut s = format!("Track {}", i + 1);
        if !self.title.is_empty() {
            s += &format!(" · {}", self.title);
        }
        if !self.language.is_empty() {
            s += &format!(" · {}", self.language);
        }
        s += &format!(" · {}", self.codec);
        if self.channels > 0 {
            s += &format!(" {}ch", self.channels);
        }
        s
    }
}

#[derive(Clone, Debug, Default)]
pub struct Chapter {
    pub start: f64,
    #[allow(dead_code)]
    pub end: f64,
    pub title: String,
}

#[derive(Clone, Debug, Default)]
pub struct MediaInfo {
    pub duration: f64,
    pub width: u32,
    pub height: u32,
    pub fps: f64,
    pub video_codec: String,
    pub container: String,
    pub bit_rate: u64,
    pub audio: Vec<Track>,
    pub subtitles: Vec<Track>,
    pub chapters: Vec<Chapter>,
}

impl MediaInfo {
    pub fn resolution_label(&self) -> Option<String> {
        if self.width == 0 {
            return None;
        }
        let short = self.width.min(self.height);
        Some(match short {
            s if s >= 2000 => "4K".into(),
            s if s >= 1400 => "1440p".into(),
            s if s >= 1000 => "1080p".into(),
            s if s >= 700 => "720p".into(),
            s => format!("{s}p"),
        })
    }
}

pub fn probe(tools: &Tools, source: &str) -> Option<MediaInfo> {
    let out = command(&tools.ffprobe)
        .args(["-v", "error", "-print_format", "json", "-show_format", "-show_streams", "-show_chapters"])
        .arg(source)
        .stdout(Stdio::piped())
        .output()
        .ok()?;
    let v: serde_json::Value = serde_json::from_slice(&out.stdout).ok()?;
    let mut info = MediaInfo::default();
    let f = &v["format"];
    let num = |x: &serde_json::Value| x.as_str().and_then(|s| s.parse::<f64>().ok());
    info.duration = num(&f["duration"]).unwrap_or(0.0);
    info.bit_rate = num(&f["bit_rate"]).unwrap_or(0.0) as u64;
    info.container = f["format_long_name"].as_str().unwrap_or("").to_string();
    let empty = Vec::new();
    for s in v["streams"].as_array().unwrap_or(&empty) {
        let tag = |k: &str| s["tags"][k].as_str().unwrap_or("").to_string();
        let codec = s["codec_name"].as_str().unwrap_or("?").to_string();
        match s["codec_type"].as_str() {
            Some("video") if info.width == 0 && s["disposition"]["attached_pic"].as_i64() != Some(1) => {
                let (mut w, mut h) = (s["width"].as_u64().unwrap_or(0) as u32, s["height"].as_u64().unwrap_or(0) as u32);
                if rotation(s).abs() % 180 == 90 {
                    std::mem::swap(&mut w, &mut h);
                }
                info.width = w;
                info.height = h;
                info.fps = parse_rate(&s["avg_frame_rate"])
                    .filter(|r| *r > 1.0 && *r < 241.0)
                    .or_else(|| parse_rate(&s["r_frame_rate"]).filter(|r| *r > 1.0 && *r < 241.0))
                    .unwrap_or(30.0);
                if info.duration <= 0.0 {
                    info.duration = num(&s["duration"]).unwrap_or(0.0);
                }
                info.video_codec = codec;
            }
            Some("audio") => info.audio.push(Track {
                codec,
                language: tag("language"),
                title: tag("title"),
                channels: s["channels"].as_u64().unwrap_or(0) as u32,
            }),
            Some("subtitle") => info.subtitles.push(Track { codec, language: tag("language"), title: tag("title"), channels: 0 }),
            _ => {}
        }
    }
    for (idx, c) in v["chapters"].as_array().unwrap_or(&empty).iter().enumerate() {
        let start = num(&c["start_time"]).unwrap_or(0.0);
        let end = num(&c["end_time"]).unwrap_or(start);
        let title = c["tags"]["title"]
            .as_str()
            .filter(|s| !s.is_empty())
            .map(str::to_string)
            .unwrap_or_else(|| format!("Chapter {}", idx + 1));
        info.chapters.push(Chapter { start, end, title });
    }
    (info.width > 0 || !info.audio.is_empty()).then_some(info)
}

fn rotation(s: &serde_json::Value) -> i64 {
    if let Some(r) = s["tags"]["rotate"].as_str().and_then(|x| x.parse().ok()) {
        return r;
    }
    for d in s["side_data_list"].as_array().into_iter().flatten() {
        if let Some(r) = d["rotation"].as_f64() {
            return r.round() as i64;
        }
    }
    0
}

fn parse_rate(v: &serde_json::Value) -> Option<f64> {
    let (a, b) = v.as_str()?.split_once('/')?;
    let (a, b): (f64, f64) = (a.parse().ok()?, b.parse().ok()?);
    (b != 0.0).then(|| a / b)
}

pub fn thumbnail(tools: &Tools, source: &str, at: f64) -> Option<ColorImage> {
    let out = command(&tools.ffmpeg)
        .args(["-v", "error", "-nostdin", "-ss", &format!("{at:.2}"), "-i"])
        .arg(source)
        .args(["-frames:v", "1", "-vf", "scale=192:-2", "-f", "image2pipe", "-c:v", "png", "-"])
        .stdout(Stdio::piped())
        .output()
        .ok()?;
    let img = image::load_from_memory(&out.stdout).ok()?.to_rgba8();
    Some(ColorImage::from_rgba_unmultiplied([img.width() as usize, img.height() as usize], img.as_raw()))
}

/// Text of an embedded subtitle track converted to SubRip (bitmap tracks give nothing).
pub fn extract_subtitle(tools: &Tools, source: &str, index: usize) -> Option<String> {
    let out = command(&tools.ffmpeg)
        .args(["-v", "error", "-nostdin", "-i"])
        .arg(source)
        .args(["-map", &format!("0:s:{index}"), "-f", "srt", "-"])
        .stdout(Stdio::piped())
        .output()
        .ok()?;
    let text = String::from_utf8_lossy(&out.stdout).to_string();
    (!text.trim().is_empty()).then_some(text)
}

/// A running FFmpeg process, killed when dropped.
struct Proc {
    stop: Arc<AtomicBool>,
    child: Arc<Mutex<Option<Child>>>,
}

impl Proc {
    fn new(child: Child) -> Self {
        Self { stop: Arc::new(AtomicBool::new(false)), child: Arc::new(Mutex::new(Some(child))) }
    }
}

impl Drop for Proc {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::SeqCst);
        if let Ok(mut guard) = self.child.lock() {
            if let Some(mut c) = guard.take() {
                let _ = c.kill();
                let _ = c.wait();
            }
        }
    }
}

pub struct VideoFrame {
    pub pts: f64,
    pub w: usize,
    pub h: usize,
    pub rgba: Vec<u8>,
}

pub struct VideoParams {
    pub source: String,
    pub start: f64,
    pub width: usize,
    pub height: usize,
    pub fps: f64,
    pub hw: bool,
    pub filters: String,
    /// Lanczos scaling instead of bilinear: sharper downscaling of 1080p/4K.
    pub hq: bool,
}

pub struct VideoDecoder {
    pub rx: mpsc::Receiver<VideoFrame>,
    _proc: Proc,
}

impl VideoDecoder {
    pub fn start(tools: &Tools, p: &VideoParams) -> Option<Self> {
        let fps = p.fps.clamp(1.0, 60.0);
        let mut chain = vec![format!("fps={fps:.5}")];
        if !p.filters.is_empty() {
            chain.push(p.filters.clone());
        }
        let flags = if p.hq { "lanczos+accurate_rnd" } else { "bilinear" };
        chain.push(format!("scale={}:{}:flags={flags}", p.width, p.height));
        let mut c = command(&tools.ffmpeg);
        c.args(["-v", "error", "-nostdin"]);
        if p.hw {
            c.args(["-hwaccel", "auto"]);
        }
        c.args(["-ss", &format!("{:.3}", p.start), "-i"])
            .arg(&p.source)
            .args(["-map", "0:v:0", "-an", "-sn", "-vf", &chain.join(","), "-f", "rawvideo", "-pix_fmt", "rgba", "-"])
            .stdout(Stdio::piped());
        let mut child = c.spawn().ok()?;
        let mut out = child.stdout.take()?;
        let proc = Proc::new(child);
        let stop = proc.stop.clone();
        let (tx, rx) = mpsc::sync_channel(4);
        let (w, h, start) = (p.width, p.height, p.start);
        thread::spawn(move || {
            let mut n = 0u64;
            while !stop.load(Ordering::SeqCst) {
                let mut rgba = vec![0u8; w * h * 4];
                if out.read_exact(&mut rgba).is_err() {
                    break;
                }
                let pts = start + n as f64 / fps;
                n += 1;
                if tx.send(VideoFrame { pts, w, h, rgba }).is_err() {
                    break;
                }
            }
        });
        Some(Self { rx, _proc: proc })
    }
}

pub struct AudioParams {
    pub source: String,
    pub start: f64,
    pub speed: f64,
    pub track: usize,
    pub eq: Option<[f32; 5]>,
    pub bass: f32,
    pub night: bool,
    /// Silence in front, for a positive audio delay near the start.
    pub pad: f64,
    /// MX "audio_fade_in_on_start" (lhh$a.y6 +0x0605, default true): fade the sound in.
    pub fade_in: bool,
    /// Lift speech (2.8 kHz presence) and trim boom.
    pub dialogue: bool,
    /// Widen the stereo image.
    pub spatial: bool,
    /// Fold both channels into one (one earbud, or badly mixed files).
    pub mono: bool,
    /// MX `stereo_mode == 2`: swap L and R channels.
    pub reverse_stereo: bool,
    /// MX `nao` PresetReverb environment (`0` = Off, `1..=6` = Small/Med/Large Room, Med/Large Hall, Plate).
    pub reverb: u8,
    /// Even out loudness between quiet and loud scenes.
    pub normalize: bool,
}

pub fn audio_filters(p: &AudioParams) -> String {
    let mut f: Vec<String> = Vec::new();
    if p.mono {
        f.push("pan=mono|c0=0.5*c0+0.5*c1".into());
    } else if p.reverse_stereo {
        f.push("pan=stereo|c0=c1|c1=c0".into());
    }
    if p.pad > 0.0 {
        f.push(format!("adelay=delays={}:all=1", (p.pad * 1000.0) as u64));
    }
    if (p.speed - 1.0).abs() > 1e-3 {
        let mut s = p.speed;
        while s < 0.5 {
            f.push("atempo=0.5".into());
            s /= 0.5;
        }
        while s > 2.0 {
            f.push("atempo=2.0".into());
            s /= 2.0;
        }
        f.push(format!("atempo={s:.4}"));
    }
    if let Some(gains) = p.eq {
        for (hz, g) in crate::mechanics::EQ_BANDS_HZ.iter().zip(gains) {
            if g.abs() > 0.05 {
                f.push(format!("equalizer=f={hz}:t=o:w=1.2:g={g:.1}"));
            }
        }
    }
    if p.bass > 0.01 {
        f.push(format!("bass=g={:.1}:f=110", p.bass * 12.0));
    }
    if p.dialogue {
        f.push("highpass=f=90,equalizer=f=250:t=o:w=1:g=-3,equalizer=f=2800:t=o:w=1.4:g=6".into());
    }
    if p.spatial && !p.mono {
        f.push("extrastereo=m=1.8".into());
    }
    match p.reverb {
        1 => f.push("aecho=0.8:0.88:22:0.22".into()),
        2 => f.push("aecho=0.8:0.88:42:0.28".into()),
        3 => f.push("aecho=0.8:0.9:70:0.35".into()),
        4 => f.push("aecho=0.8:0.9:55|95:0.32|0.22".into()),
        5 => f.push("aecho=0.8:0.9:75|130:0.38|0.28".into()),
        6 => f.push("aecho=0.8:0.85:18|37:0.35|0.25".into()),
        _ => {}
    }
    if p.night {
        f.push("acompressor=threshold=0.1:ratio=4:attack=5:release=120:makeup=3".into());
    }
    if p.normalize {
        f.push("dynaudnorm=f=150:g=15:p=0.9".into());
    }
    if p.fade_in {
        f.push("afade=t=in:st=0:d=0.35".into());
    }
    f.join(",")
}

struct Session {
    sink: Arc<rodio::Sink>,
    ready: Arc<AtomicBool>,
    ended: Arc<AtomicBool>,
    _proc: Proc,
}

pub struct AudioOut {
    _stream: rodio::OutputStream,
    handle: rodio::OutputStreamHandle,
    session: Option<Session>,
    volume: f32,
}

impl AudioOut {
    pub fn new() -> Option<Self> {
        let (stream, handle) = rodio::OutputStream::try_default().ok()?;
        Some(Self { _stream: stream, handle, session: None, volume: 1.0 })
    }

    /// Starts decoding paused; call `play` once `ready` says the first samples are queued.
    pub fn start(&mut self, tools: &Tools, p: &AudioParams) {
        self.stop();
        let Ok(sink) = rodio::Sink::try_new(&self.handle) else { return };
        sink.pause();
        sink.set_volume(self.volume);
        let sink = Arc::new(sink);
        let af = audio_filters(p);
        let mut c = command(&tools.ffmpeg);
        c.args(["-v", "error", "-nostdin", "-ss", &format!("{:.3}", p.start), "-i"])
            .arg(&p.source)
            .args(["-map", &format!("0:a:{}?", p.track), "-vn", "-sn"]);
        if !af.is_empty() {
            c.args(["-af", &af]);
        }
        c.args(["-f", "s16le", "-ac", "2", "-ar", "48000", "-"]).stdout(Stdio::piped());
        let Ok(mut child) = c.spawn() else { return };
        let Some(mut out) = child.stdout.take() else { return };
        let proc = Proc::new(child);
        let ready = Arc::new(AtomicBool::new(false));
        let ended = Arc::new(AtomicBool::new(false));
        let (stop, s2, r2, e2) = (proc.stop.clone(), sink.clone(), ready.clone(), ended.clone());
        thread::spawn(move || {
            const CHUNK: usize = 4800 * 4; // 0.1 s of 48 kHz stereo s16
            let mut buf = vec![0u8; CHUNK];
            while !stop.load(Ordering::SeqCst) {
                let mut filled = 0;
                while filled < CHUNK {
                    match out.read(&mut buf[filled..]) {
                        Ok(0) | Err(_) => break,
                        Ok(n) => filled += n,
                    }
                }
                let samples: Vec<i16> =
                    buf[..filled & !3].chunks_exact(2).map(|b| i16::from_le_bytes([b[0], b[1]])).collect();
                if !samples.is_empty() {
                    s2.append(rodio::buffer::SamplesBuffer::new(2, 48000, samples));
                    r2.store(true, Ordering::SeqCst);
                }
                if filled < CHUNK {
                    break;
                }
                while s2.len() > 5 && !stop.load(Ordering::SeqCst) {
                    thread::sleep(Duration::from_millis(10));
                }
            }
            r2.store(true, Ordering::SeqCst);
            e2.store(true, Ordering::SeqCst);
        });
        self.session = Some(Session { sink, ready, ended, _proc: proc });
    }

    pub fn stop(&mut self) {
        if let Some(s) = self.session.take() {
            s.sink.stop();
        }
    }

    pub fn play(&self) {
        if let Some(s) = &self.session {
            s.sink.play();
        }
    }

    pub fn pause(&self) {
        if let Some(s) = &self.session {
            s.sink.pause();
        }
    }

    pub fn set_volume(&mut self, v: f32) {
        self.volume = v;
        if let Some(s) = &self.session {
            s.sink.set_volume(v);
        }
    }

    /// True when nothing is starting up (no session, or the first samples are queued).
    pub fn ready(&self) -> bool {
        self.session.as_ref().map_or(true, |s| s.ready.load(Ordering::SeqCst))
    }

    /// True while sound is still queued or being decoded.
    pub fn busy(&self) -> bool {
        self.session.as_ref().is_some_and(|s| !s.ended.load(Ordering::SeqCst) || !s.sink.empty())
    }
}

pub struct ScanEntry {
    pub path: PathBuf,
    pub size: u64,
    pub modified: SystemTime,
    pub has_subs: bool,
}

pub fn has_ext(p: &Path, list: &[&str]) -> bool {
    p.extension().and_then(|e| e.to_str()).is_some_and(|e| list.iter().any(|x| x.eq_ignore_ascii_case(e)))
}

pub fn is_video(p: &Path) -> bool {
    has_ext(p, VIDEO_EXTS)
}

#[allow(dead_code)]
pub fn is_media(p: &Path) -> bool {
    has_ext(p, VIDEO_EXTS) || has_ext(p, AUDIO_EXTS)
}

/// Natural MX-style alphanumeric comparison ("ep2" < "ep10").
pub fn natural_cmp(a: &str, b: &str) -> std::cmp::Ordering {
    let (mut ia, mut ib) = (a.chars().peekable(), b.chars().peekable());
    while let (Some(&ca), Some(&cb)) = (ia.peek(), ib.peek()) {
        if ca.is_ascii_digit() && cb.is_ascii_digit() {
            let take_num = |it: &mut std::iter::Peekable<std::str::Chars<'_>>| {
                let mut n = String::new();
                while let Some(&c) = it.peek() {
                    if c.is_ascii_digit() {
                        n.push(c);
                        it.next();
                    } else {
                        break;
                    }
                }
                n
            };
            let na = take_num(&mut ia);
            let nb = take_num(&mut ib);
            let va = na.trim_start_matches('0');
            let vb = nb.trim_start_matches('0');
            let ord = va.len().cmp(&vb.len()).then_with(|| va.cmp(vb)).then_with(|| na.len().cmp(&nb.len()));
            if ord != std::cmp::Ordering::Equal {
                return ord;
            }
        } else {
            let ord = ca.to_lowercase().cmp(cb.to_lowercase());
            if ord != std::cmp::Ordering::Equal {
                return ord;
            }
            ia.next();
            ib.next();
        }
    }
    a.len().cmp(&b.len())
}

/// Extracts the drive/volume root of any path (e.g. `C:\` on Windows, `/` on Unix).
pub fn path_drive_root(p: &Path) -> PathBuf {
    use std::path::Component;
    let mut comps = p.components();
    match (comps.next(), comps.next()) {
        (Some(Component::Prefix(prefix)), Some(Component::RootDir)) => {
            let mut root = PathBuf::from(prefix.as_os_str());
            root.push(std::path::MAIN_SEPARATOR_STR);
            root
        }
        (Some(Component::Prefix(prefix)), _) => PathBuf::from(prefix.as_os_str()),
        (Some(Component::RootDir), _) => PathBuf::from(std::path::MAIN_SEPARATOR_STR),
        _ => PathBuf::from(std::path::MAIN_SEPARATOR_STR),
    }
}

/// Human-friendly label for a volume root (e.g. `Local Disk (C:)`, `Drive (E:)`).
pub fn drive_display_name(root: &Path) -> String {
    let s = root.to_string_lossy();
    let trimmed = s.trim_end_matches(['\\', '/']);
    if trimmed.len() == 2 && trimmed.ends_with(':') {
        let letter = trimmed.chars().next().unwrap_or('C').to_ascii_uppercase();
        if letter == 'C' {
            format!("Local Disk ({letter}:)")
        } else {
            format!("Drive ({letter}:)")
        }
    } else if trimmed.is_empty() {
        "System Root (/)".to_string()
    } else {
        trimmed.to_string()
    }
}

/// Breaks an explorer path into clickable breadcrumb `(label, path)` segments.
pub fn explorer_breadcrumbs(dir: &Path) -> Vec<(String, PathBuf)> {
    use std::path::Component;
    let mut crumbs = Vec::new();
    let mut cur = PathBuf::new();
    for comp in dir.components() {
        match comp {
            Component::Prefix(prefix) => cur.push(prefix.as_os_str()),
            Component::RootDir => {
                cur.push(comp.as_os_str());
                crumbs.push((drive_display_name(&cur), cur.clone()));
            }
            Component::Normal(name) => {
                cur.push(name);
                crumbs.push((name.to_string_lossy().to_string(), cur.clone()));
            }
            _ => {}
        }
    }
    crumbs
}

/// Returns every mounted drive root currently accessible (e.g. `C:\`, `E:\`, `H:\`, ... on Windows).
pub fn mounted_drives() -> Vec<PathBuf> {
    let mut out = Vec::new();
    #[cfg(windows)]
    {
        for letter in b'C'..=b'Z' {
            let drive = PathBuf::from(format!("{}:\\", letter as char));
            if drive.is_dir() {
                out.push(drive);
            }
        }
    }
    #[cfg(not(windows))]
    {
        out.push(PathBuf::from("/"));
    }
    out
}

/// Discovers every user/storage root across the device (all drives C..Z + user profile + custom folders)
/// so the home screen finds all local videos like MX Player.
pub fn device_scan_roots(extra: &[PathBuf]) -> Vec<PathBuf> {
    let mut roots: Vec<PathBuf> = extra.iter().filter(|p| p.is_dir()).cloned().collect();
    if let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")).map(PathBuf::from) {
        if home.is_dir() && !roots.contains(&home) {
            roots.push(home);
        }
    }
    #[cfg(windows)]
    {
        for drive in mounted_drives() {
            let is_c = drive.to_string_lossy().to_uppercase().starts_with("C:");
            if is_c {
                if let Ok(rd) = std::fs::read_dir(&drive) {
                    for e in rd.flatten() {
                        let p = e.path();
                        if !p.is_dir() {
                            continue;
                        }
                        let name = e.file_name().to_string_lossy().to_lowercase();
                        if !is_ignored_dir(&name) && !roots.contains(&p) {
                            roots.push(p);
                        }
                    }
                }
            } else if !roots.contains(&drive) {
                roots.push(drive);
            }
        }
    }
    roots
}

fn is_ignored_dir(lower: &str) -> bool {
    matches!(
        lower,
        "windows"
            | "program files"
            | "program files (x86)"
            | "programdata"
            | "$recycle.bin"
            | "system volume information"
            | "recovery"
            | "perflogs"
            | "msocache"
            | "appdata"
            | "node_modules"
            | "target"
            | ".git"
            | ".cargo"
            | ".rustup"
            | ".gradle"
            | ".cache"
            | ".vscode"
            | ".gemini"
            | ".nuget"
            | "__pycache__"
            | "site-packages"
            | "venv"
            | ".venv"
            | "library"
            | "android"
            | "one drive"
            | "windowsapps"
    )
}

/// A subtitle file beside the video: `name.srt` or `name.<lang>.srt`.
pub fn find_sidecar(video: &Path) -> Option<PathBuf> {
    let stem = video.file_stem()?.to_string_lossy().to_lowercase();
    let dir = video.parent()?;
    for ext in SUB_EXTS {
        let p = dir.join(format!("{}.{ext}", video.file_stem()?.to_string_lossy()));
        if p.is_file() {
            return Some(p);
        }
    }
    std::fs::read_dir(dir).ok()?.flatten().map(|e| e.path()).find(|p| {
        has_ext(p, SUB_EXTS)
            && p.file_name().is_some_and(|n| n.to_string_lossy().to_lowercase().starts_with(&format!("{stem}.")))
    })
}

fn scan_root_dir(dir: &Path, depth: u32, show_hidden: bool, limit: usize) -> Vec<ScanEntry> {
    fn walk(
        dir: &Path,
        depth: u32,
        show_hidden: bool,
        limit: usize,
        out: &mut Vec<ScanEntry>,
        seen: &mut std::collections::HashSet<PathBuf>,
    ) {
        if out.len() >= limit {
            return;
        }
        let Ok(rd) = std::fs::read_dir(dir) else { return };
        let mut entries: Vec<_> = rd.flatten().collect();
        entries.sort_by_key(|e| e.file_name());
        let names: Vec<String> = entries.iter().map(|e| e.file_name().to_string_lossy().to_lowercase()).collect();
        if !show_hidden && names.iter().any(|n| n == ".nomedia") {
            return;
        }
        for e in &entries {
            if out.len() >= limit {
                return;
            }
            let name = e.file_name().to_string_lossy().to_string();
            let lower = name.to_lowercase();
            if (!show_hidden && name.starts_with('.')) || name.starts_with('$') {
                continue;
            }
            let Ok(ft) = e.file_type() else { continue };
            if ft.is_symlink() {
                continue;
            }
            let p = e.path();
            if ft.is_dir() {
                if depth > 0 && !is_ignored_dir(&lower) {
                    walk(&p, depth - 1, show_hidden, limit, out, seen);
                }
            } else if is_video(&p) && seen.insert(p.clone()) {
                let meta = e.metadata().ok();
                let stem = p.file_stem().map(|s| s.to_string_lossy().to_lowercase()).unwrap_or_default();
                let has_subs = names.iter().any(|n| {
                    n.starts_with(&format!("{stem}.")) && SUB_EXTS.iter().any(|x| n.ends_with(&format!(".{x}")))
                });
                out.push(ScanEntry {
                    path: p,
                    size: meta.as_ref().map_or(0, |m| m.len()),
                    modified: meta.and_then(|m| m.modified().ok()).unwrap_or(SystemTime::UNIX_EPOCH),
                    has_subs,
                });
            }
        }
    }
    let mut out = Vec::new();
    let mut seen = std::collections::HashSet::new();
    walk(dir, depth, show_hidden, limit, &mut out, &mut seen);
    out.sort_by(|a, b| a.path.cmp(&b.path));
    out
}

/// Scans all roots in parallel (one worker thread per root) and streams batches back as each drive finishes.
pub fn scan_folders_streaming(
    folders: &[PathBuf],
    entire_device: bool,
    show_hidden: bool,
    tx: std::sync::mpsc::Sender<Vec<ScanEntry>>,
) {
    let roots = if entire_device { device_scan_roots(folders) } else { folders.to_vec() };
    let mut handles = Vec::new();
    for root in roots {
        let root_tx = tx.clone();
        handles.push(std::thread::spawn(move || {
            let found = scan_root_dir(&root, 10, show_hidden, 4000);
            if !found.is_empty() {
                let _ = root_tx.send(found);
            }
        }));
    }
    drop(tx);
    for h in handles {
        let _ = h.join();
    }
}

#[cfg(test)]
pub fn scan_folders(folders: &[PathBuf], entire_device: bool, show_hidden: bool) -> Vec<ScanEntry> {
    let (tx, rx) = std::sync::mpsc::channel();
    scan_folders_streaming(folders, entire_device, show_hidden, tx);
    let mut out = Vec::new();
    let mut seen = std::collections::HashSet::new();
    for batch in rx {
        for entry in batch {
            if seen.insert(entry.path.clone()) {
                out.push(entry);
            }
        }
    }
    out.sort_by(|a, b| a.path.cmp(&b.path));
    out
}

pub fn snapshot_dir() -> PathBuf {
    let home = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")).map(PathBuf::from);
    home.map(|h| h.join("Pictures").join("PlayX")).unwrap_or_else(|| std::env::temp_dir().join("PlayX"))
}

pub fn save_png(path: &Path, w: usize, h: usize, rgba: &[u8]) -> Result<(), String> {
    if let Some(d) = path.parent() {
        std::fs::create_dir_all(d).map_err(|e| e.to_string())?;
    }
    image::save_buffer(path, rgba, w as u32, h as u32, image::ColorType::Rgba8).map_err(|e| e.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn natural_order_sorts_numbers_numerically() {
        let mut names = vec!["ep10.mp4", "ep2.mp4", "Ep1.mp4", "ep20.mp4", "ep03.mp4"];
        names.sort_by(|a, b| natural_cmp(a, b));
        assert_eq!(names, vec!["Ep1.mp4", "ep2.mp4", "ep03.mp4", "ep10.mp4", "ep20.mp4"]);
    }

    #[test]
    fn ignored_dirs_skip_system_and_build_folders() {
        assert!(is_ignored_dir("windows"));
        assert!(is_ignored_dir("node_modules"));
        assert!(is_ignored_dir("target"));
        assert!(!is_ignored_dir("movies"));
        assert!(!is_ignored_dir("downloads"));
    }

    #[test]
    fn scanner_skips_nomedia_and_hidden_unless_enabled() {
        let base = std::env::temp_dir().join(format!("playx-scan-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&base);
        let vis = base.join("Movies");
        let nomedia = base.join("PrivateNoMedia");
        let hidden = base.join(".Secret");
        std::fs::create_dir_all(&vis).unwrap();
        std::fs::create_dir_all(&nomedia).unwrap();
        std::fs::create_dir_all(&hidden).unwrap();
        std::fs::write(vis.join("ep2.mp4"), b"v").unwrap();
        std::fs::write(vis.join("ep10.mkv"), b"v").unwrap();
        std::fs::write(vis.join("song.mp3"), b"a").unwrap();
        std::fs::write(nomedia.join(".nomedia"), b"").unwrap();
        std::fs::write(nomedia.join("blocked.mp4"), b"v").unwrap();
        std::fs::write(hidden.join("secret.mp4"), b"v").unwrap();

        let std_scan = scan_folders(std::slice::from_ref(&base), false, false);
        assert_eq!(std_scan.len(), 2);
        assert!(std_scan.iter().all(|e| e.path.parent() == Some(vis.as_path())));

        let full_scan = scan_folders(std::slice::from_ref(&base), false, true);
        assert_eq!(full_scan.len(), 4);

        let _ = std::fs::remove_dir_all(&base);
    }

    #[test]
    fn explorer_breadcrumbs_and_drive_root_parse_cleanly() {
        let p = Path::new("E:\\Movies\\SciFi\\Clip.mp4").parent().unwrap();
        let root = path_drive_root(p);
        assert!(root.to_string_lossy().to_uppercase().starts_with("E:"));
        let crumbs = explorer_breadcrumbs(p);
        assert!(crumbs.iter().any(|(label, _)| label == "Movies"));
        assert!(crumbs.iter().any(|(label, _)| label == "SciFi"));
    }
}
