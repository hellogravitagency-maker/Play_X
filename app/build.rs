use std::env;
use std::fs;
use std::path::{Path, PathBuf};
use std::process::Command;

const ICON_RESOURCES: &[(u16, &str)] = &[
    (1, "assets/icons/gx_player.ico"),
    (102, "assets/icons/gx_video_file.ico"),
    (103, "assets/icons/gx_mp4.ico"),
    (104, "assets/icons/gx_mkv.ico"),
    (105, "assets/icons/gx_avi.ico"),
    (106, "assets/icons/gx_mov.ico"),
    (107, "assets/icons/gx_webm.ico"),
    (108, "assets/icons/gx_wmv.ico"),
    (109, "assets/icons/gx_flv.ico"),
    (110, "assets/icons/gx_ts.ico"),
    (111, "assets/icons/gx_mpg.ico"),
    (112, "assets/icons/gx_3gp.ico"),
];

fn main() {
    load_local_properties();

    if env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        embed_windows_resources();
    }
}

fn load_local_properties() {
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

fn parse_pkg_version() -> (u16, u16, u16, u16) {
    let ver = env::var("CARGO_PKG_VERSION").unwrap_or_else(|_| "1.0.0".into());
    let mut parts = ver.split(['.', '-', '+']).filter_map(|p| p.parse::<u16>().ok());
    (
        parts.next().unwrap_or(1),
        parts.next().unwrap_or(0),
        parts.next().unwrap_or(0),
        parts.next().unwrap_or(0),
    )
}

fn embed_windows_resources() {
    let manifest_dir = PathBuf::from(env::var("CARGO_MANIFEST_DIR").expect("CARGO_MANIFEST_DIR"));
    let out_dir = PathBuf::from(env::var("OUT_DIR").expect("OUT_DIR"));

    let mut rc = String::from("#pragma code_page(65001)\n");
    let mut missing = Vec::new();
    for (id, rel) in ICON_RESOURCES {
        println!("cargo:rerun-if-changed={rel}");
        let abs = manifest_dir.join(rel);
        if !abs.is_file() {
            missing.push(abs.display().to_string());
            continue;
        }
        let escaped = abs.to_string_lossy().replace('\\', "/");
        rc.push_str(&format!("{id} ICON \"{escaped}\"\n"));
    }
    if !missing.is_empty() {
        panic!("Missing Windows icon asset(s): {}", missing.join(", "));
    }

    let (maj, min, pat, rev) = parse_pkg_version();
    let ver_str = env::var("CARGO_PKG_VERSION").unwrap_or_else(|_| "1.0.0".into());
    rc.push_str(&format!(
        r#"
1 VERSIONINFO
FILEVERSION {maj},{min},{pat},{rev}
PRODUCTVERSION {maj},{min},{pat},{rev}
FILEFLAGSMASK 0x3fL
FILEFLAGS 0x0L
FILEOS 0x40004L
FILETYPE 0x1L
FILESUBTYPE 0x0L
BEGIN
  BLOCK "StringFileInfo"
  BEGIN
    BLOCK "040904B0"
    BEGIN
      VALUE "CompanyName", "GX Player"
      VALUE "FileDescription", "GX Player Desktop Video Player"
      VALUE "FileVersion", "{ver_str}"
      VALUE "InternalName", "GX-Player"
      VALUE "OriginalFilename", "GX-Player.exe"
      VALUE "ProductName", "GX Player"
      VALUE "ProductVersion", "{ver_str}"
    END
  END
  BLOCK "VarFileInfo"
  BEGIN
    VALUE "Translation", 0x0409, 1200
  END
END
"#
    ));

    let rc_path = out_dir.join("gx_player.rc");
    fs::write(&rc_path, rc).expect("write gx_player.rc");

    let target_env = env::var("CARGO_CFG_TARGET_ENV").unwrap_or_default();
    if target_env == "gnu" {
        let obj_path = out_dir.join("gx_player_res.o");
        let compiled = compile_gnu_rc(&rc_path, &obj_path);
        if compiled {
            println!("cargo:rustc-link-arg-bin=GX-Player={}", obj_path.display());
        } else {
            println!("cargo:warning=Could not compile Windows icon resources (windres/llvm-rc failed or missing)");
        }
    } else {
        let res_path = out_dir.join("gx_player.res");
        let compiled = compile_msvc_rc(&rc_path, &res_path);
        if compiled {
            println!("cargo:rustc-link-arg-bin=GX-Player={}", res_path.display());
        } else {
            println!("cargo:warning=Could not compile Windows icon resources (rc/llvm-rc failed or missing)");
        }
    }
}

fn compile_gnu_rc(rc_path: &Path, obj_path: &Path) -> bool {
    for tool in ["windres", "x86_64-w64-mingw32-windres"] {
        if let Ok(out) = Command::new(tool)
            .args([
                "-i",
                &rc_path.to_string_lossy(),
                "-O",
                "coff",
                "-o",
                &obj_path.to_string_lossy(),
            ])
            .output()
        {
            if out.status.success() && obj_path.is_file() {
                return true;
            }
            let err = String::from_utf8_lossy(&out.stderr);
            println!("cargo:warning={tool} failed: {err}");
        }
    }
    // Fallback: llvm-rc produces COFF .res, which LLD/GNU ld can link on Windows targets.
    let res_path = obj_path.with_extension("res");
    if compile_msvc_rc(rc_path, &res_path) {
        return fs::copy(&res_path, obj_path).is_ok();
    }
    false
}

fn compile_msvc_rc(rc_path: &Path, res_path: &Path) -> bool {
    for tool in ["rc", "llvm-rc"] {
        let mut cmd = Command::new(tool);
        if tool == "llvm-rc" {
            cmd.arg("/FO").arg(res_path).arg(rc_path);
        } else {
            cmd.arg("/nologo").arg("/fo").arg(res_path).arg(rc_path);
        }
        if let Ok(out) = cmd.output() {
            if out.status.success() && res_path.is_file() {
                return true;
            }
        }
    }
    false
}
