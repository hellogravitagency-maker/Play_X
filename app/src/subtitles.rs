//! SubRip, WebVTT and SubStation (ASS/SSA) subtitle reading.

use std::path::Path;

#[derive(Clone, Debug, PartialEq)]
pub struct Cue {
    pub start: f64,
    pub end: f64,
    pub text: String,
}

pub fn load(path: &Path) -> Option<Vec<Cue>> {
    let bytes = std::fs::read(path).ok()?;
    let text = decode(&bytes);
    let cues = parse(&text);
    (!cues.is_empty()).then_some(cues)
}

/// UTF-8 (with or without BOM) or UTF-16 with a BOM; anything else is read lossily.
pub fn decode(bytes: &[u8]) -> String {
    if bytes.len() >= 2
        && (bytes[0] == 0xFF && bytes[1] == 0xFE || bytes[0] == 0xFE && bytes[1] == 0xFF)
    {
        let le = bytes[0] == 0xFF;
        let units: Vec<u16> = bytes[2..]
            .as_chunks::<2>()
            .0
            .iter()
            .map(|c| {
                if le {
                    u16::from_le_bytes([c[0], c[1]])
                } else {
                    u16::from_be_bytes([c[0], c[1]])
                }
            })
            .collect();
        return String::from_utf16_lossy(&units);
    }
    String::from_utf8_lossy(bytes)
        .trim_start_matches('\u{feff}')
        .to_string()
}

pub fn parse(content: &str) -> Vec<Cue> {
    let text = content.replace("\r\n", "\n").replace('\r', "\n");
    let lower = text.to_lowercase();
    let mut cues = if text
        .lines()
        .any(|l| l.trim_start().starts_with("Dialogue:"))
    {
        parse_ass(&text)
    } else if lower.contains("<sync") {
        parse_sami(&text)
    } else if text.contains("-->") {
        parse_timed_blocks(&text)
    } else if looks_like_microdvd(&text) {
        parse_microdvd(&text, 23.976)
    } else if looks_like_mpl2(&text) {
        parse_mpl2(&text)
    } else if looks_like_subviewer(&text) {
        parse_subviewer(&text)
    } else if looks_like_tmplayer(&text) {
        parse_tmplayer(&text)
    } else {
        parse_timed_blocks(&text)
    };
    cues.sort_by(|a, b| {
        a.start
            .partial_cmp(&b.start)
            .unwrap_or(std::cmp::Ordering::Equal)
    });
    cues
}

fn looks_like_microdvd(text: &str) -> bool {
    text.lines().take(20).any(|l| {
        let t = l.trim();
        t.starts_with('{') && t.matches('}').count() >= 2
    })
}

fn looks_like_mpl2(text: &str) -> bool {
    text.lines().take(20).any(|l| {
        let t = l.trim();
        if !t.starts_with('[') {
            return false;
        }
        let Some(end1) = t[1..].find(']') else {
            return false;
        };
        let after1 = &t[end1 + 2..];
        after1.starts_with('[')
            && after1[1..].find(']').is_some_and(|end2| {
                t[1..1 + end1].chars().all(|c| c.is_ascii_digit())
                    && after1[1..1 + end2].chars().all(|c| c.is_ascii_digit())
            })
    })
}

fn looks_like_subviewer(text: &str) -> bool {
    text.lines().take(30).any(|l| {
        let t = l.trim();
        t.contains(',')
            && t.split(',').count() == 2
            && t.split(',').all(|p| parse_time(p).is_some())
    })
}

fn looks_like_tmplayer(text: &str) -> bool {
    text.lines()
        .take(20)
        .any(|l| parse_tmplayer_line(l.trim()).is_some())
}

fn parse_microdvd(text: &str, fps: f64) -> Vec<Cue> {
    let mut cues = Vec::new();
    for line in text.lines() {
        let t = line.trim();
        let Some(rest) = t.strip_prefix('{') else {
            continue;
        };
        let Some((f1_s, rest)) = rest.split_once("}{") else {
            continue;
        };
        let Some((f2_s, raw_body)) = rest.split_once('}') else {
            continue;
        };
        let (Ok(f1), Ok(f2)) = (f1_s.trim().parse::<u64>(), f2_s.trim().parse::<u64>()) else {
            continue;
        };
        let start = f1 as f64 / fps;
        let end = f2 as f64 / fps;
        let body = clean(&raw_body.replace('|', "\n"));
        if !body.is_empty() && end > start {
            cues.push(Cue {
                start,
                end,
                text: body,
            });
        }
    }
    cues
}

fn parse_mpl2(text: &str) -> Vec<Cue> {
    let mut cues = Vec::new();
    for line in text.lines() {
        let t = line.trim();
        let Some(rest) = t.strip_prefix('[') else {
            continue;
        };
        let Some((d1_s, rest)) = rest.split_once("][") else {
            continue;
        };
        let Some((d2_s, raw_body)) = rest.split_once(']') else {
            continue;
        };
        let (Ok(d1), Ok(d2)) = (d1_s.trim().parse::<u64>(), d2_s.trim().parse::<u64>()) else {
            continue;
        };
        let start = d1 as f64 / 10.0;
        let end = d2 as f64 / 10.0;
        let body = clean(&raw_body.replace('|', "\n"));
        if !body.is_empty() && end > start {
            cues.push(Cue {
                start,
                end,
                text: body,
            });
        }
    }
    cues
}

fn parse_subviewer(text: &str) -> Vec<Cue> {
    let mut cues = Vec::new();
    for block in text.split("\n\n") {
        let mut lines = block.trim().lines();
        let Some(timing) = lines.next() else { continue };
        let Some((l, r)) = timing.split_once(',') else {
            continue;
        };
        let (Some(start), Some(end)) = (parse_time(l), parse_time(r)) else {
            continue;
        };
        let body = clean(
            &lines
                .collect::<Vec<_>>()
                .join("\n")
                .replace("[br]", "\n")
                .replace("[BR]", "\n"),
        );
        if !body.is_empty() && end > start {
            cues.push(Cue {
                start,
                end,
                text: body,
            });
        }
    }
    cues
}

fn parse_tmplayer_line(line: &str) -> Option<(f64, String)> {
    let parts: Vec<&str> = line.splitn(4, ':').collect();
    if parts.len() != 4 {
        return None;
    }
    let h = parts[0].trim().parse::<f64>().ok()?;
    let m = parts[1].trim().parse::<f64>().ok()?;
    let s = parts[2].trim().parse::<f64>().ok()?;
    Some((h * 3600.0 + m * 60.0 + s, parts[3].to_string()))
}

fn parse_tmplayer(text: &str) -> Vec<Cue> {
    let mut entries = Vec::new();
    for line in text.lines() {
        if let Some((start, raw)) = parse_tmplayer_line(line.trim()) {
            let body = clean(&raw.replace('|', "\n"));
            if !body.is_empty() {
                entries.push((start, body));
            }
        }
    }
    let mut cues = Vec::with_capacity(entries.len());
    for i in 0..entries.len() {
        let (start, ref body) = entries[i];
        let end = entries
            .get(i + 1)
            .map(|(next_s, _)| {
                if *next_s > start {
                    (*next_s - 0.01).min(start + 4.0)
                } else {
                    start + 4.0
                }
            })
            .unwrap_or(start + 4.0);
        cues.push(Cue {
            start,
            end,
            text: body.clone(),
        });
    }
    cues
}

fn parse_sami(text: &str) -> Vec<Cue> {
    let lower = text.to_lowercase();
    let mut entries: Vec<(f64, String)> = Vec::new();
    let mut cursor = 0usize;
    while let Some(rel) = lower[cursor..].find("<sync") {
        let tag_start = cursor + rel;
        let Some(tag_end_rel) = lower[tag_start..].find('>') else {
            break;
        };
        let tag_end = tag_start + tag_end_rel;
        let tag = &lower[tag_start..=tag_end];
        let start_ms = tag
            .split("start=")
            .nth(1)
            .and_then(|s| {
                s.trim_start_matches(['"', '\'', ' '])
                    .split(|c: char| !c.is_ascii_digit())
                    .next()
            })
            .and_then(|d| d.parse::<u64>().ok());
        let body_start = tag_end + 1;
        let next_sync = lower[body_start..]
            .find("<sync")
            .map(|r| body_start + r)
            .unwrap_or(text.len());
        if let Some(ms) = start_ms {
            let raw = text[body_start..next_sync]
                .replace("<br>", "\n")
                .replace("<BR>", "\n")
                .replace("<br/>", "\n");
            let cleaned = clean(&raw);
            if !cleaned.is_empty() {
                entries.push((ms as f64 / 1000.0, cleaned));
            }
        }
        cursor = next_sync;
    }
    let mut cues = Vec::with_capacity(entries.len());
    for i in 0..entries.len() {
        let (start, ref body) = entries[i];
        let end = entries
            .get(i + 1)
            .map(|(next_s, _)| {
                if *next_s > start {
                    *next_s
                } else {
                    start + 4.0
                }
            })
            .unwrap_or(start + 4.0);
        cues.push(Cue {
            start,
            end,
            text: body.clone(),
        });
    }
    cues
}

fn parse_timed_blocks(text: &str) -> Vec<Cue> {
    let lines: Vec<&str> = text.lines().collect();
    let mut cues = Vec::new();
    let mut i = 0;
    while i < lines.len() {
        if let Some((start, end)) = parse_timing(lines[i]) {
            i += 1;
            let mut body = Vec::new();
            while i < lines.len() && !lines[i].trim().is_empty() {
                let line = clean(lines[i]);
                if !line.is_empty() {
                    body.push(line);
                }
                i += 1;
            }
            if !body.is_empty() && end > start {
                cues.push(Cue {
                    start,
                    end,
                    text: body.join("\n"),
                });
            }
        } else {
            i += 1;
        }
    }
    cues
}

fn parse_timing(line: &str) -> Option<(f64, f64)> {
    let (l, r) = line.split_once("-->")?;
    let start = parse_time(l.trim())?;
    let end = parse_time(r.split_whitespace().next()?)?;
    Some((start, end))
}

/// `hh:mm:ss,mmm`, `mm:ss.mmm`, `h:mm:ss.cc`.
pub fn parse_time(s: &str) -> Option<f64> {
    let s = s.trim().replace(',', ".");
    let parts: Vec<&str> = s.split(':').collect();
    let num = |p: &str| p.trim().parse::<f64>().ok();
    match parts.as_slice() {
        [h, m, sec] => Some(num(h)? * 3600.0 + num(m)? * 60.0 + num(sec)?),
        [m, sec] => Some(num(m)? * 60.0 + num(sec)?),
        [sec] => num(sec),
        _ => None,
    }
}

fn parse_ass(text: &str) -> Vec<Cue> {
    let mut start_i = 1;
    let mut end_i = 2;
    let mut text_i = 9;
    let mut fields = 10;
    let mut in_events = false;
    let mut cues = Vec::new();
    for line in text.lines() {
        let line = line.trim();
        if line.starts_with('[') {
            in_events = line.eq_ignore_ascii_case("[events]");
            continue;
        }
        if in_events && line.starts_with("Format:") {
            let names: Vec<String> = line["Format:".len()..]
                .split(',')
                .map(|s| s.trim().to_lowercase())
                .collect();
            fields = names.len();
            for (i, n) in names.iter().enumerate() {
                match n.as_str() {
                    "start" => start_i = i,
                    "end" => end_i = i,
                    "text" => text_i = i,
                    _ => {}
                }
            }
        } else if let Some(rest) = line.strip_prefix("Dialogue:") {
            let parts: Vec<&str> = rest.splitn(fields, ',').collect();
            if parts.len() <= text_i.max(start_i).max(end_i) {
                continue;
            }
            let (Some(start), Some(end)) = (parse_time(parts[start_i]), parse_time(parts[end_i]))
            else {
                continue;
            };
            let body = clean(parts[text_i]);
            if !body.is_empty() && end > start {
                cues.push(Cue {
                    start,
                    end,
                    text: body,
                });
            }
        }
    }
    cues
}

/// Removes HTML-like tags and ASS override blocks; turns \N into a line break.
fn clean(line: &str) -> String {
    let line = line
        .replace("\\N", "\n")
        .replace("\\n", "\n")
        .replace("\\h", " ");
    let mut out = String::with_capacity(line.len());
    let mut depth_tag = false;
    let mut depth_brace = false;
    for c in line.chars() {
        match c {
            '<' => depth_tag = true,
            '>' if depth_tag => depth_tag = false,
            '{' => depth_brace = true,
            '}' if depth_brace => depth_brace = false,
            _ if depth_tag || depth_brace => {}
            _ => out.push(c),
        }
    }
    out.replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .trim()
        .to_string()
}

pub fn active(cues: &[Cue], t: f64) -> impl Iterator<Item = &Cue> {
    let upto = cues.partition_point(|c| c.start <= t);
    cues[..upto].iter().filter(move |c| c.end > t)
}

pub fn active_scaled(cues: &[Cue], pos: f64, speed: f64, delay: f64) -> impl Iterator<Item = &Cue> {
    let t = pos * speed.clamp(0.5, 2.0) - delay;
    active(cues, t)
}

pub fn next_start(cues: &[Cue], t: f64) -> Option<f64> {
    cues.iter().map(|c| c.start).find(|s| *s > t + 0.05)
}

pub fn prev_start(cues: &[Cue], t: f64) -> Option<f64> {
    cues.iter().map(|c| c.start).rfind(|s| *s < t - 0.5)
}

pub fn next_start_scaled(cues: &[Cue], pos: f64, speed: f64, delay: f64) -> Option<f64> {
    let sp = speed.clamp(0.5, 2.0);
    next_start(cues, pos * sp - delay).map(|s| ((s + delay) / sp).max(0.0))
}

pub fn prev_start_scaled(cues: &[Cue], pos: f64, speed: f64, delay: f64) -> Option<f64> {
    let sp = speed.clamp(0.5, 2.0);
    prev_start(cues, pos * sp - delay).map(|s| ((s + delay) / sp).max(0.0))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn srt_and_vtt() {
        let srt = "1\r\n00:00:01,000 --> 00:00:02,500\r\n<i>Hello</i>\r\nthere\r\n\r\n2\r\n00:00:03,000 --> 00:00:04,000\r\nBye\r\n";
        let c = parse(srt);
        assert_eq!(c.len(), 2);
        assert_eq!(c[0].text, "Hello\nthere");
        assert!((c[0].end - 2.5).abs() < 1e-9);
        let vtt = "WEBVTT\n\n00:01.000 --> 00:02.000 align:middle\nHi\n";
        assert_eq!(parse(vtt)[0].start, 1.0);
    }

    #[test]
    fn ass_dialogue() {
        let ass = "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:01.00,0:00:03.50,Default,,0,0,0,,{\\b1}Hi, you\\Nthere\n";
        let c = parse(ass);
        assert_eq!(c.len(), 1);
        assert_eq!(c[0].text, "Hi, you\nthere");
    }

    #[test]
    fn active_cues() {
        let c = parse("00:00:01,000 --> 00:00:05,000\nA\n\n00:00:02,000 --> 00:00:03,000\nB\n");
        assert_eq!(active(&c, 2.5).count(), 2);
        assert_eq!(active(&c, 6.0).count(), 0);
        assert_eq!(next_start(&c, 1.0), Some(2.0));
    }

    #[test]
    fn extra_mx_formats() {
        let mpl = "[10][35]MPL|Line";
        let c = parse(mpl);
        assert_eq!(c.len(), 1);
        assert!((c[0].start - 1.0).abs() < 1e-6);
        assert!((c[0].end - 3.5).abs() < 1e-6);
        assert_eq!(c[0].text, "MPL\nLine");

        let sv = "[INFORMATION]\n\n00:00:01.00,00:00:03.50\nSub[br]Viewer";
        let c2 = parse(sv);
        assert_eq!(c2.len(), 1);
        assert_eq!(c2[0].text, "Sub\nViewer");

        let tm = "00:00:02:First|TM\n00:00:06:Second TM";
        let c3 = parse(tm);
        assert_eq!(c3.len(), 2);
        assert_eq!(c3[0].text, "First\nTM");
        assert!((c3[0].end - 5.99).abs() < 1e-6);

        let smi = "<SAMI><BODY><SYNC Start=1500><P>SAMI cue</SYNC></BODY></SAMI>";
        let c4 = parse(smi);
        assert_eq!(c4.len(), 1);
        assert!((c4[0].start - 1.5).abs() < 1e-6);
        assert_eq!(c4[0].text, "SAMI cue");
    }

    #[test]
    fn scaled_subtitle_speed() {
        let c = parse("00:00:10,000 --> 00:00:12,000\nScaled Cue\n");
        assert_eq!(active_scaled(&c, 10.5, 1.0, 0.0).count(), 1);
        // At 1.1x subtitle speed, 10.0s cue triggers at 10.0 / 1.1 ~= 9.09s playback time.
        assert_eq!(active_scaled(&c, 9.2, 1.1, 0.0).count(), 1);
        assert_eq!(active_scaled(&c, 11.5, 1.1, 0.0).count(), 0);
        let jump = next_start_scaled(&c, 0.0, 1.0, 0.5).unwrap();
        assert!((jump - 10.5).abs() < 1e-6);
    }
}
