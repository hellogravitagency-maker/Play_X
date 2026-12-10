//! Local subtitle & AI transcript search index (`subtitle text` + `AiSubtitles` -> exact timestamp).

use crate::subtitles::{self, Cue};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::path::{Path, PathBuf};

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct TranscriptCueRecord {
    pub start_s: f64,
    pub end_s: f64,
    pub text: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct TranscriptVideoRecord {
    pub video_path: String,
    pub video_title: String,
    pub subtitle_path: String,
    pub cues: Vec<TranscriptCueRecord>,
}

#[derive(Clone, Debug, PartialEq)]
pub struct TranscriptHit {
    pub video_path: String,
    pub video_title: String,
    pub subtitle_path: String,
    pub timestamp_s: f64,
    pub snippet: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
pub struct TranscriptIndex {
    pub records: Vec<TranscriptVideoRecord>,
}

pub fn ai_subtitles_dir() -> PathBuf {
    let base = std::env::var_os("LOCALAPPDATA")
        .or_else(|| std::env::var_os("APPDATA"))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    base.join("PlayX").join("AiSubtitles")
}

pub fn default_index_file() -> PathBuf {
    let base = std::env::var_os("LOCALAPPDATA")
        .or_else(|| std::env::var_os("APPDATA"))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    base.join("PlayX").join("transcript_index.json")
}

pub fn find_subtitle_files_for_video(video_path: &Path, ai_dir: &Path) -> Vec<PathBuf> {
    let mut found = Vec::new();
    let mut seen = HashSet::new();
    let stem = video_path
        .file_stem()
        .map(|s| s.to_string_lossy().to_ascii_lowercase())
        .unwrap_or_default();
    if stem.is_empty() {
        return found;
    }

    let is_sub_ext = |p: &Path| {
        p.extension().and_then(|e| e.to_str()).is_some_and(|e| {
            crate::media::SUB_EXTS
                .iter()
                .any(|x| x.eq_ignore_ascii_case(e))
        })
    };

    if let Some(parent) = video_path.parent() {
        if let Ok(rd) = std::fs::read_dir(parent) {
            for ent in rd.flatten() {
                let p = ent.path();
                if p.is_file() && is_sub_ext(&p) {
                    let fstem = p
                        .file_stem()
                        .map(|s| s.to_string_lossy().to_ascii_lowercase())
                        .unwrap_or_default();
                    if fstem == stem || fstem.starts_with(&format!("{stem}.")) {
                        let key = p.to_string_lossy().to_ascii_lowercase();
                        if seen.insert(key) {
                            found.push(p);
                        }
                    }
                }
            }
        }
    }

    if ai_dir.is_dir() {
        if let Ok(rd) = std::fs::read_dir(ai_dir) {
            for ent in rd.flatten() {
                let p = ent.path();
                if p.is_file() && is_sub_ext(&p) {
                    let fstem = p
                        .file_stem()
                        .map(|s| s.to_string_lossy().to_ascii_lowercase())
                        .unwrap_or_default();
                    if fstem == stem
                        || fstem.starts_with(&format!("{stem}."))
                        || fstem.starts_with(&format!("{stem}_"))
                    {
                        let key = p.to_string_lossy().to_ascii_lowercase();
                        if seen.insert(key) {
                            found.push(p);
                        }
                    }
                }
            }
        }
    }
    found
}

impl TranscriptIndex {
    pub fn load(path: &Path) -> Self {
        std::fs::read(path)
            .ok()
            .and_then(|b| serde_json::from_slice(&b).ok())
            .unwrap_or_default()
    }

    pub fn save(&self, path: &Path) {
        if cfg!(test) {
            return;
        }
        if let Some(parent) = path.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        if let Ok(json) = serde_json::to_vec(self) {
            let _ = std::fs::write(path, json);
        }
    }

    pub fn upsert_subtitle_file(&mut self, video_path: &Path, video_title: &str, sub_path: &Path) {
        let Some(cues) = subtitles::load(sub_path) else {
            return;
        };
        let sub_str = sub_path.to_string_lossy().to_string();
        let vid_str = video_path.to_string_lossy().to_string();
        self.records.retain(|r| {
            !(r.video_path.eq_ignore_ascii_case(&vid_str)
                && r.subtitle_path.eq_ignore_ascii_case(&sub_str))
        });
        self.records.push(TranscriptVideoRecord {
            video_path: vid_str,
            video_title: video_title.to_string(),
            subtitle_path: sub_str,
            cues: cues
                .into_iter()
                .map(|c| TranscriptCueRecord {
                    start_s: c.start,
                    end_s: c.end,
                    text: c.text.replace('\n', " "),
                })
                .collect(),
        });
    }

    pub fn rebuild_from_videos(videos: &[(PathBuf, String)], ai_dir: &Path) -> Self {
        let mut idx = Self::default();
        for (vpath, title) in videos {
            for sub in find_subtitle_files_for_video(vpath, ai_dir) {
                idx.upsert_subtitle_file(vpath, title, &sub);
            }
        }
        idx
    }

    pub fn search(&self, query: &str, max_hits: usize) -> Vec<TranscriptHit> {
        let q = query.trim().to_ascii_lowercase();
        if q.is_empty() {
            return Vec::new();
        }
        let mut hits = Vec::new();
        for rec in &self.records {
            for cue in &rec.cues {
                if cue.text.to_ascii_lowercase().contains(&q) {
                    hits.push(TranscriptHit {
                        video_path: rec.video_path.clone(),
                        video_title: rec.video_title.clone(),
                        subtitle_path: rec.subtitle_path.clone(),
                        timestamp_s: cue.start_s,
                        snippet: cue.text.clone(),
                    });
                    if hits.len() >= max_hits {
                        return hits;
                    }
                }
            }
        }
        hits
    }
}

pub fn search_loaded_cues(cues: &[Cue], query: &str, max_hits: usize) -> Vec<(f64, String)> {
    let q = query.trim().to_ascii_lowercase();
    if q.is_empty() {
        return Vec::new();
    }
    let mut hits = Vec::new();
    for c in cues {
        let flat = c.text.replace('\n', " ");
        if flat.to_ascii_lowercase().contains(&q) {
            hits.push((c.start, flat));
            if hits.len() >= max_hits {
                break;
            }
        }
    }
    hits
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn indexes_sidecar_and_ai_subtitles_and_returns_exact_timestamps() {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos();
        let root =
            std::env::temp_dir().join(format!("gx_transcript_test_{nanos}_{}", std::process::id()));
        let vid_dir = root.join("Movies");
        let ai_dir = root.join("AiSubtitles");
        std::fs::create_dir_all(&vid_dir).unwrap();
        std::fs::create_dir_all(&ai_dir).unwrap();

        let vid_a = vid_dir.join("arrival_clip.mkv");
        let vid_b = vid_dir.join("blade_clip.mp4");
        std::fs::write(&vid_a, b"v").unwrap();
        std::fs::write(&vid_b, b"v").unwrap();

        // Sidecar SRT next to video A
        std::fs::write(
            vid_dir.join("arrival_clip.srt"),
            "1\n00:01:23,500 --> 00:01:26,000\nQuantum mechanics changed everything.\n\n",
        )
        .unwrap();
        // AI SRT stored inside AiSubtitles for video B
        std::fs::write(
            ai_dir.join("blade_clip.ai.srt"),
            "1\n00:02:10,000 --> 00:02:13,000\nReplicants are like any other machine.\n\n",
        )
        .unwrap();

        let idx = TranscriptIndex::rebuild_from_videos(
            &[
                (vid_a.clone(), "Arrival Clip".into()),
                (vid_b.clone(), "Blade Clip".into()),
            ],
            &ai_dir,
        );
        let q1 = idx.search("quantum", 10);
        assert_eq!(q1.len(), 1);
        assert_eq!(q1[0].video_title, "Arrival Clip");
        assert!((q1[0].timestamp_s - 83.5).abs() < 0.01);

        let q2 = idx.search("replicants", 10);
        assert_eq!(q2.len(), 1);
        assert_eq!(q2[0].video_title, "Blade Clip");
        assert!((q2[0].timestamp_s - 130.0).abs() < 0.01);

        let _ = std::fs::remove_dir_all(&root);
    }
}
