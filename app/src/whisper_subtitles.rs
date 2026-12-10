//! Offline AI subtitle generation via `whisper.cpp`.
//!
//! - Default model on Windows: `Small` (`ggml-small.bin`, 466 MB), downloadable on first use
//!   with its exact size displayed beforehand.
//! - Extracts 16 kHz mono 16-bit PCM WAV via FFmpeg and runs `whisper-cli.exe` in a background
//!   thread with live progress and cancellation (`AtomicBool` + child process kill).
//! - Saves `.srt` next to the video when its parent folder is writable, or falls back to
//!   `crate::transcript_index::ai_subtitles_dir()` if the folder is read-only.
//! - Supports optional translation to English (`-tr`).

use serde::{Deserialize, Serialize};
use std::io::{BufRead, BufReader, Read, Write};
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

#[cfg(windows)]
use std::os::windows::process::CommandExt;

#[cfg(windows)]
const CREATE_NO_WINDOW: u32 = 0x0800_0000;

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum WhisperModelSize {
    Tiny,
    Base,
    #[default]
    Small,
}

impl WhisperModelSize {
    pub const ALL: [WhisperModelSize; 3] = [
        WhisperModelSize::Tiny,
        WhisperModelSize::Base,
        WhisperModelSize::Small,
    ];

    pub fn id(self) -> &'static str {
        match self {
            WhisperModelSize::Tiny => "tiny",
            WhisperModelSize::Base => "base",
            WhisperModelSize::Small => "small",
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            WhisperModelSize::Tiny => "Tiny",
            WhisperModelSize::Base => "Base",
            WhisperModelSize::Small => "Small",
        }
    }

    pub fn size_label(self) -> &'static str {
        match self {
            WhisperModelSize::Tiny => "75 MB",
            WhisperModelSize::Base => "142 MB",
            WhisperModelSize::Small => "466 MB",
        }
    }

    pub fn expected_bytes(self) -> u64 {
        match self {
            WhisperModelSize::Tiny => 77_704_715,
            WhisperModelSize::Base => 147_951_465,
            WhisperModelSize::Small => 487_601_967,
        }
    }

    pub fn filename(self) -> &'static str {
        match self {
            WhisperModelSize::Tiny => "ggml-tiny.bin",
            WhisperModelSize::Base => "ggml-base.bin",
            WhisperModelSize::Small => "ggml-small.bin",
        }
    }

    pub fn download_url(self) -> String {
        format!(
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/{}",
            self.filename()
        )
    }

    pub fn picker_label(self) -> String {
        format!("{} ({})", self.label(), self.size_label())
    }
}

pub fn whisper_base_dir() -> PathBuf {
    let base = std::env::var_os("LOCALAPPDATA")
        .or_else(|| std::env::var_os("APPDATA"))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    base.join("PlayX").join("whisper")
}

pub fn whisper_models_dir() -> PathBuf {
    whisper_base_dir().join("models")
}

pub fn model_file_path(model: WhisperModelSize) -> PathBuf {
    whisper_models_dir().join(model.filename())
}

pub fn is_model_downloaded(model: WhisperModelSize) -> bool {
    let p = model_file_path(model);
    std::fs::metadata(&p)
        .map(|m| m.is_file() && m.len() >= 1_000_000)
        .unwrap_or(false)
}

pub fn find_whisper_cli() -> Option<PathBuf> {
    let mut candidates = Vec::new();
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            candidates.push(dir.join("whisper-cli.exe"));
            candidates.push(dir.join("whisper.exe"));
            candidates.push(dir.join("whisper").join("whisper-cli.exe"));
        }
    }
    candidates.push(whisper_base_dir().join("bin").join("whisper-cli.exe"));
    if let Some(path) = std::env::var_os("PATH") {
        for dir in std::env::split_paths(&path) {
            candidates.push(dir.join("whisper-cli.exe"));
            candidates.push(dir.join("whisper-cpp.exe"));
        }
    }
    candidates.into_iter().find(|p| p.is_file())
}

pub fn is_dir_writable(dir: &Path) -> bool {
    if !dir.is_dir() {
        return false;
    }
    if let Ok(md) = std::fs::metadata(dir) {
        if md.permissions().readonly() {
            return false;
        }
    }
    let probe = dir.join(format!(".gx_write_probe_{}.tmp", std::process::id()));
    match std::fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&probe)
    {
        Ok(_) => {
            let _ = std::fs::remove_file(&probe);
            true
        }
        Err(_) => false,
    }
}

/// Resolves where to write the generated `.srt`: next to the video if writable, otherwise `ai_dir`.
pub fn resolve_output_srt_path(
    video_path: &Path,
    ai_dir: &Path,
    translate_to_english: bool,
) -> PathBuf {
    let stem = video_path
        .file_stem()
        .map(|s| s.to_string_lossy().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "transcript".to_string());
    let filename = if translate_to_english {
        format!("{stem}.en.ai.srt")
    } else {
        format!("{stem}.ai.srt")
    };

    if let Some(parent) = video_path.parent() {
        if is_dir_writable(parent) {
            return parent.join(&filename);
        }
    }
    let _ = std::fs::create_dir_all(ai_dir);
    ai_dir.join(filename)
}

pub fn build_whisper_args(
    model_path: &Path,
    wav_path: &Path,
    out_prefix: &Path,
    translate_to_english: bool,
) -> Vec<String> {
    let mut args = vec![
        "-m".to_string(),
        model_path.to_string_lossy().into_owned(),
        "-f".to_string(),
        wav_path.to_string_lossy().into_owned(),
        "-osrt".to_string(),
        "-of".to_string(),
        out_prefix.to_string_lossy().into_owned(),
        "--print-progress".to_string(),
    ];
    if translate_to_english {
        args.push("-tr".to_string());
    }
    args
}

pub fn parse_whisper_progress_line(line: &str) -> Option<f32> {
    let idx = line.find('%')?;
    let prefix = line[..idx].trim_end();
    let digits: String = prefix
        .chars()
        .rev()
        .take_while(|c| c.is_ascii_digit() || *c == '.')
        .collect::<Vec<_>>()
        .into_iter()
        .rev()
        .collect();
    if digits.is_empty() {
        return None;
    }
    let pct: f32 = digits.parse().ok()?;
    Some((pct / 100.0).clamp(0.0, 1.0))
}

#[derive(Clone, Debug, PartialEq)]
pub enum AiSubtitleStage {
    Idle,
    DownloadingModel,
    ExtractingAudio,
    Transcribing,
    Done {
        srt_path: PathBuf,
        video_source: String,
    },
    Cancelled,
    Error(String),
}

#[derive(Clone, Debug)]
pub struct AiSubtitleSnapshot {
    pub stage: AiSubtitleStage,
    pub progress: f32,
    pub status: String,
    pub model: WhisperModelSize,
    pub translate_to_english: bool,
}

impl Default for AiSubtitleSnapshot {
    fn default() -> Self {
        Self {
            stage: AiSubtitleStage::Idle,
            progress: 0.0,
            status: String::new(),
            model: WhisperModelSize::Small,
            translate_to_english: false,
        }
    }
}

pub struct AiSubtitleWorker {
    state: Arc<Mutex<AiSubtitleSnapshot>>,
    cancel_flag: Arc<AtomicBool>,
    pending_completion: Arc<Mutex<Option<(String, PathBuf)>>>,
}

impl Default for AiSubtitleWorker {
    fn default() -> Self {
        Self::new()
    }
}

impl AiSubtitleWorker {
    pub fn new() -> Self {
        Self {
            state: Arc::new(Mutex::new(AiSubtitleSnapshot::default())),
            cancel_flag: Arc::new(AtomicBool::new(false)),
            pending_completion: Arc::new(Mutex::new(None)),
        }
    }

    pub fn snapshot(&self) -> AiSubtitleSnapshot {
        self.state.lock().map(|g| g.clone()).unwrap_or_default()
    }

    pub fn is_running(&self) -> bool {
        matches!(
            self.snapshot().stage,
            AiSubtitleStage::DownloadingModel
                | AiSubtitleStage::ExtractingAudio
                | AiSubtitleStage::Transcribing
        )
    }

    pub fn cancel(&self) {
        self.cancel_flag.store(true, Ordering::SeqCst);
        if let Ok(mut g) = self.state.lock() {
            if matches!(
                g.stage,
                AiSubtitleStage::DownloadingModel
                    | AiSubtitleStage::ExtractingAudio
                    | AiSubtitleStage::Transcribing
            ) {
                g.stage = AiSubtitleStage::Cancelled;
                g.status = "Cancelling…".to_string();
            }
        }
    }

    pub fn take_completed(&self) -> Option<(String, PathBuf)> {
        self.pending_completion
            .lock()
            .ok()
            .and_then(|mut g| g.take())
    }

    pub fn start(
        &self,
        video_source: String,
        model: WhisperModelSize,
        translate_to_english: bool,
        ctx: eframe::egui::Context,
    ) {
        if self.is_running() {
            return;
        }
        self.cancel_flag.store(false, Ordering::SeqCst);
        if let Ok(mut p) = self.pending_completion.lock() {
            *p = None;
        }
        if let Ok(mut g) = self.state.lock() {
            *g = AiSubtitleSnapshot {
                stage: AiSubtitleStage::DownloadingModel,
                progress: 0.02,
                status: format!("Preparing {} ({})…", model.label(), model.size_label()),
                model,
                translate_to_english,
            };
        }
        ctx.request_repaint();

        let state = Arc::clone(&self.state);
        let cancel = Arc::clone(&self.cancel_flag);
        let completion = Arc::clone(&self.pending_completion);

        std::thread::spawn(move || {
            let update = |stage: AiSubtitleStage, progress: f32, status: String| {
                if let Ok(mut g) = state.lock() {
                    g.stage = stage;
                    g.progress = progress.clamp(0.0, 1.0);
                    g.status = status;
                }
                ctx.request_repaint();
            };

            let res = run_generation_pipeline(
                &video_source,
                model,
                translate_to_english,
                &cancel,
                &update,
            );

            match res {
                Ok(srt_path) => {
                    if let Ok(mut p) = completion.lock() {
                        *p = Some((video_source.clone(), srt_path.clone()));
                    }
                    update(
                        AiSubtitleStage::Done {
                            srt_path: srt_path.clone(),
                            video_source,
                        },
                        1.0,
                        format!(
                            "Saved {}",
                            srt_path
                                .file_name()
                                .and_then(|n| n.to_str())
                                .unwrap_or("subtitles.srt")
                        ),
                    );
                }
                Err(msg) if cancel.load(Ordering::SeqCst) || msg == "Cancelled" => {
                    update(
                        AiSubtitleStage::Cancelled,
                        0.0,
                        "Generation cancelled".to_string(),
                    );
                }
                Err(msg) => {
                    update(AiSubtitleStage::Error(msg.clone()), 0.0, msg);
                }
            }
        });
    }
}

fn hidden_command(program: &Path) -> Command {
    let mut c = Command::new(program);
    #[cfg(windows)]
    c.creation_flags(CREATE_NO_WINDOW);
    c
}

fn run_generation_pipeline(
    video_source: &str,
    model: WhisperModelSize,
    translate_to_english: bool,
    cancel: &AtomicBool,
    update: &dyn Fn(AiSubtitleStage, f32, String),
) -> Result<PathBuf, String> {
    if cancel.load(Ordering::SeqCst) {
        return Err("Cancelled".to_string());
    }

    let model_dest = model_file_path(model);
    if !is_model_downloaded(model) {
        download_file_with_progress(
            &model.download_url(),
            &model_dest,
            model.expected_bytes(),
            cancel,
            &|frac| {
                update(
                    AiSubtitleStage::DownloadingModel,
                    0.02 + frac * 0.28,
                    format!(
                        "Downloading {} model ({}) · {:.0}%",
                        model.label(),
                        model.size_label(),
                        frac * 100.0
                    ),
                );
            },
        )?;
    }

    let whisper_exe = find_whisper_cli().ok_or_else(|| {
        format!(
            "whisper-cli.exe not found next to GX-Player.exe or in {}",
            whisper_base_dir().join("bin").display()
        )
    })?;

    if cancel.load(Ordering::SeqCst) {
        return Err("Cancelled".to_string());
    }

    let video_path = Path::new(video_source);
    if !video_path.is_file() {
        return Err("Offline AI subtitles require a local video file".to_string());
    }

    update(
        AiSubtitleStage::ExtractingAudio,
        0.34,
        "Extracting 16 kHz audio track…".to_string(),
    );
    let tools = crate::media::find_tools_with_discovery(true)
        .ok_or_else(|| "FFmpeg is required to extract audio for AI subtitles".to_string())?;

    let tmp_dir = std::env::temp_dir().join(format!("gx_whisper_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&tmp_dir);
    let wav_path = tmp_dir.join("audio_16k.wav");
    let out_prefix = tmp_dir.join("out");

    let mut ff = hidden_command(&tools.ffmpeg)
        .args([
            "-y",
            "-i",
            video_source,
            "-vn",
            "-ac",
            "1",
            "-ar",
            "16000",
            "-c:a",
            "pcm_s16le",
        ])
        .arg(&wav_path)
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .spawn()
        .map_err(|e| format!("Failed to start FFmpeg: {e}"))?;

    loop {
        if cancel.load(Ordering::SeqCst) {
            let _ = ff.kill();
            let _ = ff.wait();
            let _ = std::fs::remove_dir_all(&tmp_dir);
            return Err("Cancelled".to_string());
        }
        match ff.try_wait() {
            Ok(Some(status)) => {
                if !status.success() {
                    let _ = std::fs::remove_dir_all(&tmp_dir);
                    return Err("Could not decode audio stream for transcription".to_string());
                }
                break;
            }
            Ok(None) => std::thread::sleep(std::time::Duration::from_millis(80)),
            Err(e) => {
                let _ = std::fs::remove_dir_all(&tmp_dir);
                return Err(format!("Audio extraction failed: {e}"));
            }
        }
    }

    update(
        AiSubtitleStage::Transcribing,
        0.42,
        format!("Transcribing with whisper.cpp ({})…", model.label()),
    );

    let args = build_whisper_args(&model_dest, &wav_path, &out_prefix, translate_to_english);
    let mut child = hidden_command(&whisper_exe)
        .args(&args)
        .stdout(Stdio::null())
        .stderr(Stdio::piped())
        .spawn()
        .map_err(|e| {
            let _ = std::fs::remove_dir_all(&tmp_dir);
            format!("Failed to launch whisper.cpp: {e}")
        })?;

    if let Some(stderr) = child.stderr.take() {
        let reader = BufReader::new(stderr);
        for line in reader.lines().map_while(Result::ok) {
            if cancel.load(Ordering::SeqCst) {
                let _ = child.kill();
                break;
            }
            if let Some(frac) = parse_whisper_progress_line(&line) {
                update(
                    AiSubtitleStage::Transcribing,
                    0.42 + frac * 0.54,
                    format!(
                        "Transcribing ({}) · {:.0}%",
                        if translate_to_english {
                            "-> EN"
                        } else {
                            model.label()
                        },
                        frac * 100.0
                    ),
                );
            }
        }
    }

    let status = child
        .wait()
        .map_err(|e| format!("whisper.cpp wait error: {e}"))?;
    if cancel.load(Ordering::SeqCst) {
        let _ = std::fs::remove_dir_all(&tmp_dir);
        return Err("Cancelled".to_string());
    }
    if !status.success() {
        let _ = std::fs::remove_dir_all(&tmp_dir);
        return Err(format!("whisper.cpp exited with status {status}"));
    }

    let generated_srt = tmp_dir.join("out.srt");
    if !generated_srt.is_file() {
        let _ = std::fs::remove_dir_all(&tmp_dir);
        return Err("whisper.cpp did not produce a .srt file".to_string());
    }

    let ai_dir = crate::transcript_index::ai_subtitles_dir();
    let final_srt = resolve_output_srt_path(video_path, &ai_dir, translate_to_english);
    if let Some(parent) = final_srt.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    std::fs::copy(&generated_srt, &final_srt)
        .map_err(|e| format!("Failed saving {}: {e}", final_srt.display()))?;
    let _ = std::fs::remove_dir_all(&tmp_dir);
    Ok(final_srt)
}

fn download_file_with_progress(
    url: &str,
    dest: &Path,
    fallback_total: u64,
    cancel: &AtomicBool,
    on_progress: &dyn Fn(f32),
) -> Result<(), String> {
    if let Some(parent) = dest.parent() {
        std::fs::create_dir_all(parent).map_err(|e| format!("Create dir failed: {e}"))?;
    }
    let part = dest.with_extension("part");
    let resp = ureq::get(url)
        .call()
        .map_err(|e| format!("Download failed: {e}"))?;
    let total = resp
        .header("Content-Length")
        .and_then(|s| s.parse::<u64>().ok())
        .filter(|&n| n > 0)
        .unwrap_or(fallback_total);

    let mut reader = resp.into_reader();
    let mut out =
        std::fs::File::create(&part).map_err(|e| format!("Create temp model failed: {e}"))?;
    let mut buf = vec![0u8; 64 * 1024];
    let mut downloaded: u64 = 0;

    loop {
        if cancel.load(Ordering::SeqCst) {
            drop(out);
            let _ = std::fs::remove_file(&part);
            return Err("Cancelled".to_string());
        }
        let n = reader
            .read(&mut buf)
            .map_err(|e| format!("Download stream error: {e}"))?;
        if n == 0 {
            break;
        }
        out.write_all(&buf[..n])
            .map_err(|e| format!("Write model failed: {e}"))?;
        downloaded += n as u64;
        on_progress((downloaded as f32 / total as f32).clamp(0.0, 0.99));
    }
    out.flush()
        .map_err(|e| format!("Flush model failed: {e}"))?;
    drop(out);
    if dest.exists() {
        let _ = std::fs::remove_file(dest);
    }
    std::fs::rename(&part, dest).map_err(|e| format!("Finalize model failed: {e}"))?;
    on_progress(1.0);
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn windows_default_model_is_small_with_expected_size_shown() {
        assert_eq!(WhisperModelSize::default(), WhisperModelSize::Small);
        assert_eq!(WhisperModelSize::Small.size_label(), "466 MB");
        assert_eq!(WhisperModelSize::Base.size_label(), "142 MB");
        assert_eq!(WhisperModelSize::Tiny.size_label(), "75 MB");
        assert_eq!(WhisperModelSize::Small.picker_label(), "Small (466 MB)");
    }

    #[test]
    fn writable_video_folder_saves_next_to_video_and_readonly_falls_back_to_ai_dir() {
        let root = std::env::temp_dir().join(format!(
            "gx_whisper_path_test_{}",
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let writable_dir = root.join("writable");
        let ai_dir = root.join("AiSubtitles");
        std::fs::create_dir_all(&writable_dir).unwrap();
        let video_ok = writable_dir.join("clip.mp4");

        let p1 = resolve_output_srt_path(&video_ok, &ai_dir, false);
        assert_eq!(p1, writable_dir.join("clip.ai.srt"));

        let p2 = resolve_output_srt_path(&video_ok, &ai_dir, true);
        assert_eq!(p2, writable_dir.join("clip.en.ai.srt"));

        // Non-existent parent acts as read-only / non-writable folder and must fall back to AiSubtitles
        let readonly_video = root.join("missing_ro_mount").join("clip.mp4");
        let p_fallback = resolve_output_srt_path(&readonly_video, &ai_dir, true);
        assert_eq!(p_fallback, ai_dir.join("clip.en.ai.srt"));

        let _ = std::fs::remove_dir_all(&root);
    }

    #[test]
    fn cli_args_include_translate_flag_only_when_enabled_and_progress_parses() {
        let m = Path::new("ggml-small.bin");
        let w = Path::new("audio.wav");
        let o = Path::new("out");
        let plain = build_whisper_args(m, w, o, false);
        assert!(!plain.contains(&"-tr".to_string()));
        let translated = build_whisper_args(m, w, o, true);
        assert!(translated.contains(&"-tr".to_string()));

        assert_eq!(
            parse_whisper_progress_line("whisper_print_progress_callback: progress =  45%"),
            Some(0.45)
        );
        assert_eq!(parse_whisper_progress_line("no percentage here"), None);
    }
}
