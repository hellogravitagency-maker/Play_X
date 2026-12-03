use std::fs;
use std::path::Path;

fn main() {
    println!("cargo:rerun-if-changed=local.properties");
    let props_path = Path::new("local.properties");
    if let Ok(raw) = fs::read_to_string(props_path) {
        for line in raw.lines() {
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            if let Some((k, v)) = trimmed.split_once('=') {
                let key = k.trim();
                let val = v.trim().replace("\\:", ":").replace("\\\\", "\\");
                match key {
                    "supabase.url" => println!("cargo:rustc-env=GX_SUPABASE_URL={val}"),
                    "supabase.anonKey" => println!("cargo:rustc-env=GX_SUPABASE_ANON_KEY={val}"),
                    _ => {}
                }
            }
        }
    }
}
