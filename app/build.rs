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
    generate_gx_tokens();
    configure_libmpv();

    if env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        embed_windows_resources();
    }
}

fn configure_libmpv() {
    println!("cargo:rerun-if-env-changed=MPV_DEV_DIR");
    println!("cargo:rerun-if-env-changed=LIBMPV_DIR");
    let manifest_dir = PathBuf::from(env::var("CARGO_MANIFEST_DIR").expect("CARGO_MANIFEST_DIR"));
    let target_os = env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();
    let mut candidates = Vec::new();
    for var in ["MPV_DEV_DIR", "LIBMPV_DIR"] {
        if let Ok(p) = env::var(var) {
            let pb = PathBuf::from(p);
            candidates.push(pb.join("lib"));
            candidates.push(pb);
        }
    }
    candidates.push(manifest_dir.join("third_party").join("mpv").join("lib"));
    candidates.push(manifest_dir.join("third_party").join("mpv"));

    let mut mpv_dir: Option<PathBuf> = None;
    for dir in candidates {
        let has_lib = dir.join("libmpv.dll.a").is_file()
            || dir.join("mpv.lib").is_file()
            || dir.join("libmpv-2.dll").is_file();
        if has_lib {
            let dll = dir.join("libmpv-2.dll");
            if dll.is_file() {
                if let Ok(out_dir) = env::var("OUT_DIR").map(PathBuf::from) {
                    // OUT_DIR = target/<profile>/build/<pkg>-<hash>/out
                    if let Some(profile_dir) = out_dir
                        .parent()
                        .and_then(|p| p.parent())
                        .and_then(|p| p.parent())
                    {
                        for dest in [
                            profile_dir.join("libmpv-2.dll"),
                            profile_dir.join("deps").join("libmpv-2.dll"),
                        ] {
                            let needs_copy = !dest.is_file()
                                || fs::metadata(&dest).ok().map(|m| m.len())
                                    != fs::metadata(&dll).ok().map(|m| m.len());
                            if needs_copy {
                                let _ = fs::create_dir_all(dest.parent().unwrap_or(profile_dir));
                                let _ = fs::copy(&dll, &dest);
                            }
                        }
                    }
                }
            }
            mpv_dir = Some(dir);
            break;
        }
    }

    if target_os == "windows" {
        if let Some(shim_dir) = build_windows_mpv_delay_shim() {
            println!("cargo:rustc-link-search=native={}", shim_dir.display());
            return;
        }
        println!(
            "cargo:warning=Falling back to eager libmpv-2.dll import (delay shim compiler missing)"
        );
    }

    if let Some(dir) = mpv_dir {
        println!("cargo:rustc-link-search=native={}", dir.display());
    }
}

fn build_windows_mpv_delay_shim() -> Option<PathBuf> {
    let out_dir = PathBuf::from(env::var("OUT_DIR").ok()?);
    let shim_dir = out_dir.join("mpv_delay");
    let _ = fs::create_dir_all(&shim_dir);
    let c_path = shim_dir.join("mpv_delay.c");

    // Forwarding stubs keep libmpv-2.dll out of the PE import table so standalone GX-Player.exe
    // always starts cleanly even without libmpv-2.dll beside it, then resolves functions on demand.
    let c_src = r#"
#include <stddef.h>
#include <stdint.h>

extern void *gx_mpv_resolve(const char *name);

typedef struct {
    int type;
    void *data;
} gx_mpv_render_param;

typedef struct {
    int event_id;
    int error;
    uint64_t reply_userdata;
    void *data;
} gx_mpv_event;

static gx_mpv_event gx_empty_event = { 0, 0, 0, NULL };
static const int GX_MPV_ERR_LOADING = -13;

#define RESOLVE_FN(fn_ty, name) ((fn_ty)gx_mpv_resolve(#name))

unsigned long mpv_client_api_version(void) {
    typedef unsigned long (*fn_t)(void);
    fn_t f = RESOLVE_FN(fn_t, mpv_client_api_version);
    return f ? f() : 0UL;
}

const char *mpv_error_string(int error) {
    typedef const char *(*fn_t)(int);
    fn_t f = RESOLVE_FN(fn_t, mpv_error_string);
    return f ? f(error) : "libmpv-2.dll is not loaded";
}

void mpv_free(void *data) {
    typedef void (*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_free);
    if (f) f(data);
}

const char *mpv_client_name(void *ctx) {
    typedef const char *(*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_client_name);
    return f ? f(ctx) : "";
}

void *mpv_create(void) {
    typedef void *(*fn_t)(void);
    fn_t f = RESOLVE_FN(fn_t, mpv_create);
    return f ? f() : NULL;
}

int mpv_initialize(void *ctx) {
    typedef int (*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_initialize);
    return f ? f(ctx) : GX_MPV_ERR_LOADING;
}

void mpv_destroy(void *ctx) {
    typedef void (*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_destroy);
    if (f) f(ctx);
}

void mpv_terminate_destroy(void *ctx) {
    typedef void (*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_terminate_destroy);
    if (f) f(ctx);
}

void *mpv_create_client(void *ctx, const char *name) {
    typedef void *(*fn_t)(void *, const char *);
    fn_t f = RESOLVE_FN(fn_t, mpv_create_client);
    return f ? f(ctx, name) : NULL;
}

int mpv_load_config_file(void *ctx, const char *filename) {
    typedef int (*fn_t)(void *, const char *);
    fn_t f = RESOLVE_FN(fn_t, mpv_load_config_file);
    return f ? f(ctx, filename) : GX_MPV_ERR_LOADING;
}

int64_t mpv_get_time_ns(void *ctx) {
    typedef int64_t (*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_get_time_ns);
    return f ? f(ctx) : 0;
}

int64_t mpv_get_time_us(void *ctx) {
    typedef int64_t (*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_get_time_us);
    return f ? f(ctx) : 0;
}

int mpv_set_option(void *ctx, const char *name, int format, void *data) {
    typedef int (*fn_t)(void *, const char *, int, void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_set_option);
    return f ? f(ctx, name, format, data) : GX_MPV_ERR_LOADING;
}

int mpv_command(void *ctx, const char **args) {
    typedef int (*fn_t)(void *, const char **);
    fn_t f = RESOLVE_FN(fn_t, mpv_command);
    return f ? f(ctx, args) : GX_MPV_ERR_LOADING;
}

int mpv_set_property(void *ctx, const char *name, int format, void *data) {
    typedef int (*fn_t)(void *, const char *, int, void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_set_property);
    return f ? f(ctx, name, format, data) : GX_MPV_ERR_LOADING;
}

int mpv_get_property(void *ctx, const char *name, int format, void *data) {
    typedef int (*fn_t)(void *, const char *, int, void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_get_property);
    return f ? f(ctx, name, format, data) : GX_MPV_ERR_LOADING;
}

int mpv_observe_property(void *ctx, uint64_t reply_userdata, const char *name, int format) {
    typedef int (*fn_t)(void *, uint64_t, const char *, int);
    fn_t f = RESOLVE_FN(fn_t, mpv_observe_property);
    return f ? f(ctx, reply_userdata, name, format) : GX_MPV_ERR_LOADING;
}

int mpv_unobserve_property(void *ctx, uint64_t registered_reply_userdata) {
    typedef int (*fn_t)(void *, uint64_t);
    fn_t f = RESOLVE_FN(fn_t, mpv_unobserve_property);
    return f ? f(ctx, registered_reply_userdata) : GX_MPV_ERR_LOADING;
}

int mpv_request_event(void *ctx, int event, int enable) {
    typedef int (*fn_t)(void *, int, int);
    fn_t f = RESOLVE_FN(fn_t, mpv_request_event);
    return f ? f(ctx, event, enable) : GX_MPV_ERR_LOADING;
}

int mpv_request_log_messages(void *ctx, const char *min_level) {
    typedef int (*fn_t)(void *, const char *);
    fn_t f = RESOLVE_FN(fn_t, mpv_request_log_messages);
    return f ? f(ctx, min_level) : GX_MPV_ERR_LOADING;
}

void *mpv_wait_event(void *ctx, double timeout) {
    typedef void *(*fn_t)(void *, double);
    fn_t f = RESOLVE_FN(fn_t, mpv_wait_event);
    return f ? f(ctx, timeout) : (void *)&gx_empty_event;
}

void mpv_set_wakeup_callback(void *ctx, void (*cb)(void *), void *d) {
    typedef void (*fn_t)(void *, void (*)(void *), void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_set_wakeup_callback);
    if (f) f(ctx, cb, d);
}

int mpv_render_context_create(void **res, void *mpv, gx_mpv_render_param *params) {
    typedef int (*fn_t)(void **, void *, gx_mpv_render_param *);
    fn_t f = RESOLVE_FN(fn_t, mpv_render_context_create);
    return f ? f(res, mpv, params) : GX_MPV_ERR_LOADING;
}

int mpv_render_context_set_parameter(void *ctx, gx_mpv_render_param param) {
    typedef int (*fn_t)(void *, gx_mpv_render_param);
    fn_t f = RESOLVE_FN(fn_t, mpv_render_context_set_parameter);
    return f ? f(ctx, param) : GX_MPV_ERR_LOADING;
}

int mpv_render_context_get_info(void *ctx, gx_mpv_render_param param) {
    typedef int (*fn_t)(void *, gx_mpv_render_param);
    fn_t f = RESOLVE_FN(fn_t, mpv_render_context_get_info);
    return f ? f(ctx, param) : GX_MPV_ERR_LOADING;
}

void mpv_render_context_set_update_callback(void *ctx, void (*cb)(void *), void *cb_ctx) {
    typedef void (*fn_t)(void *, void (*)(void *), void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_render_context_set_update_callback);
    if (f) f(ctx, cb, cb_ctx);
}

uint64_t mpv_render_context_update(void *ctx) {
    typedef uint64_t (*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_render_context_update);
    return f ? f(ctx) : 0;
}

int mpv_render_context_render(void *ctx, gx_mpv_render_param *params) {
    typedef int (*fn_t)(void *, gx_mpv_render_param *);
    fn_t f = RESOLVE_FN(fn_t, mpv_render_context_render);
    return f ? f(ctx, params) : GX_MPV_ERR_LOADING;
}

void mpv_render_context_report_swap(void *ctx) {
    typedef void (*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_render_context_report_swap);
    if (f) f(ctx);
}

void mpv_render_context_free(void *ctx) {
    typedef void (*fn_t)(void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_render_context_free);
    if (f) f(ctx);
}

int mpv_stream_cb_add_ro(void *ctx, const char *protocol, void *user_data, void *open_fn) {
    typedef int (*fn_t)(void *, const char *, void *, void *);
    fn_t f = RESOLVE_FN(fn_t, mpv_stream_cb_add_ro);
    return f ? f(ctx, protocol, user_data, open_fn) : GX_MPV_ERR_LOADING;
}
"#;
    if fs::read_to_string(&c_path).ok().as_deref() != Some(c_src) {
        fs::write(&c_path, c_src).ok()?;
    }

    let target_env = env::var("CARGO_CFG_TARGET_ENV").unwrap_or_default();
    if target_env == "gnu" {
        let obj_path = shim_dir.join("mpv_delay.o");
        let lib_path = shim_dir.join("libmpv.a");
        let mut compiled = false;
        for cc in ["gcc", "x86_64-w64-mingw32-gcc", "clang"] {
            if let Ok(out) = Command::new(cc)
                .args(["-O2", "-c"])
                .arg(&c_path)
                .arg("-o")
                .arg(&obj_path)
                .output()
            {
                if out.status.success() && obj_path.is_file() {
                    compiled = true;
                    break;
                }
            }
        }
        if !compiled {
            return None;
        }
        let _ = fs::remove_file(&lib_path);
        for ar in ["ar", "x86_64-w64-mingw32-ar", "llvm-ar"] {
            if let Ok(out) = Command::new(ar)
                .args(["rcs"])
                .arg(&lib_path)
                .arg(&obj_path)
                .output()
            {
                if out.status.success() && lib_path.is_file() {
                    return Some(shim_dir);
                }
            }
        }
        None
    } else {
        let obj_path = shim_dir.join("mpv_delay.obj");
        let lib_path = shim_dir.join("mpv.lib");
        let mut compiled = false;
        for cc in ["cl", "clang-cl"] {
            let mut cmd = Command::new(cc);
            cmd.args(["/nologo", "/O2", "/c"])
                .arg(format!("/Fo{}", obj_path.display()))
                .arg(&c_path);
            if let Ok(out) = cmd.output() {
                if out.status.success() && obj_path.is_file() {
                    compiled = true;
                    break;
                }
            }
        }
        if !compiled {
            return None;
        }
        let _ = fs::remove_file(&lib_path);
        for ar in ["lib", "llvm-lib"] {
            let mut cmd = Command::new(ar);
            cmd.args(["/nologo"])
                .arg(format!("/OUT:{}", lib_path.display()))
                .arg(&obj_path);
            if let Ok(out) = cmd.output() {
                if out.status.success() && lib_path.is_file() {
                    return Some(shim_dir);
                }
            }
        }
        None
    }
}

fn generate_gx_tokens() {
    let manifest_dir = PathBuf::from(env::var("CARGO_MANIFEST_DIR").expect("CARGO_MANIFEST_DIR"));
    let tokens_path = manifest_dir
        .parent()
        .expect("workspace parent")
        .join("design")
        .join("design-tokens.json");
    println!("cargo:rerun-if-changed={}", tokens_path.display());

    let raw = fs::read_to_string(&tokens_path)
        .unwrap_or_else(|e| panic!("Failed to read {}: {e}", tokens_path.display()));
    let root: serde_json::Value =
        serde_json::from_str(&raw).expect("design-tokens.json must be valid JSON");

    let parse_argb = |group: &str, key: &str| -> u32 {
        let hex_str = root["colors"][group][key]
            .as_str()
            .unwrap_or_else(|| panic!("Missing color colors.{group}.{key}"));
        let stripped = hex_str
            .strip_prefix("0x")
            .or_else(|| hex_str.strip_prefix("0X"))
            .unwrap_or_else(|| panic!("Invalid color format {hex_str} for {group}.{key}"));
        u32::from_str_radix(stripped, 16)
            .unwrap_or_else(|e| panic!("Invalid hex {hex_str} for {group}.{key}: {e}"))
    };

    let f32_val = |section: &str, key: &str| -> f32 {
        root[section][key]
            .as_f64()
            .unwrap_or_else(|| panic!("Missing number {section}.{key}")) as f32
    };

    let u32_val = |section: &str, key: &str| -> u32 {
        root[section][key]
            .as_u64()
            .unwrap_or_else(|| panic!("Missing int {section}.{key}")) as u32
    };

    let mut out = String::new();
    out.push_str("// @generated from design/design-tokens.json by app/build.rs. DO NOT EDIT.\n");
    out.push_str("#![allow(dead_code)]\n\n");

    let emit_argb = |buf: &mut String, name: &str, argb: u32| {
        let a = ((argb >> 24) & 0xFF) as u8;
        let r = ((argb >> 16) & 0xFF) as u8;
        let g = ((argb >> 8) & 0xFF) as u8;
        let b = (argb & 0xFF) as u8;
        buf.push_str(&format!(
            "        pub const {name}: [u8; 4] = [{r}, {g}, {b}, {a}];\n"
        ));
        buf.push_str(&format!(
            "        pub const {name}_ARGB: u32 = 0x{argb:08X};\n"
        ));
    };

    out.push_str("pub mod colors {\n");
    for (mod_name, group, keys) in [
        (
            "light",
            "light",
            &[
                ("BACKGROUND", "background"),
                ("SURFACE", "surface"),
                ("ELEVATED_SURFACE", "elevatedSurface"),
                ("LABEL", "label"),
                ("SECONDARY_LABEL", "secondaryLabel"),
                ("ACCESSIBLE_SECONDARY_LABEL", "accessibleSecondaryLabel"),
                ("TERTIARY_LABEL", "tertiaryLabel"),
                ("SEPARATOR", "separator"),
                ("BLUE", "blue"),
                ("GREEN", "green"),
                ("ORANGE", "orange"),
                ("RED", "red"),
                ("FILL_SUBTLE", "fillSubtle"),
                ("FILL_TRACK", "fillTrack"),
                ("DOCK_GLASS", "dockGlass"),
                ("DOCK_SOLID_FALLBACK", "dockSolidFallback"),
                ("SCRIM", "scrim"),
            ][..],
        ),
        (
            "dark",
            "dark",
            &[
                ("BACKGROUND", "background"),
                ("SURFACE", "surface"),
                ("ELEVATED_SURFACE", "elevatedSurface"),
                ("LABEL", "label"),
                ("SECONDARY_LABEL", "secondaryLabel"),
                ("ACCESSIBLE_SECONDARY_LABEL", "accessibleSecondaryLabel"),
                ("TERTIARY_LABEL", "tertiaryLabel"),
                ("SEPARATOR", "separator"),
                ("BLUE", "blue"),
                ("GREEN", "green"),
                ("ORANGE", "orange"),
                ("RED", "red"),
                ("FILL_SUBTLE", "fillSubtle"),
                ("FILL_TRACK", "fillTrack"),
                ("DOCK_GLASS", "dockGlass"),
                ("DOCK_SOLID_FALLBACK", "dockSolidFallback"),
                ("SCRIM", "scrim"),
            ][..],
        ),
        (
            "video_hud",
            "videoHud",
            &[
                ("GLASS", "glass"),
                ("SOLID_FALLBACK", "solidFallback"),
                ("BORDER", "border"),
                ("TEXT", "text"),
                ("SECONDARY_TEXT", "secondaryText"),
                ("SCRIM_TOP", "scrimTop"),
                ("SCRIM_BOTTOM", "scrimBottom"),
                ("TRACK_NEUTRAL", "trackNeutral"),
            ][..],
        ),
    ] {
        out.push_str(&format!("    pub mod {mod_name} {{\n"));
        for (const_name, json_key) in keys {
            emit_argb(&mut out, const_name, parse_argb(group, json_key));
        }
        out.push_str("    }\n");
    }
    out.push_str("}\n\n");

    out.push_str("pub mod typography {\n");
    out.push_str("    #[derive(Clone, Copy, Debug)]\n");
    out.push_str("    pub struct TypeToken {\n");
    out.push_str("        pub size: f32,\n");
    out.push_str("        pub line_height: f32,\n");
    out.push_str("        pub weight: u16,\n");
    out.push_str("        pub letter_spacing: f32,\n");
    out.push_str("    }\n");
    for (const_name, key) in [
        ("LARGE_TITLE", "largeTitle"),
        ("TITLE", "title"),
        ("HEADLINE", "headline"),
        ("BODY", "body"),
        ("SUBHEAD", "subhead"),
        ("FOOTNOTE", "footnote"),
        ("CAPTION", "caption"),
    ] {
        let t = &root["typography"][key];
        let sz = t["size"].as_f64().unwrap() as f32;
        let lh = t["lineHeight"].as_f64().unwrap() as f32;
        let wt = t["weight"].as_u64().unwrap() as u16;
        let ls = t["letterSpacing"].as_f64().unwrap() as f32;
        out.push_str(&format!(
            "    pub const {const_name}: TypeToken = TypeToken {{\n        size: {sz:.1},\n        line_height: {lh:.1},\n        weight: {wt},\n        letter_spacing: {ls:.2},\n    }};\n"
        ));
    }
    out.push_str("}\n\n");

    out.push_str("pub mod spacing {\n");
    for (const_name, key) in [
        ("NONE", "none"),
        ("HAIRLINE", "hairline"),
        ("S1_5", "s1_5"),
        ("S2", "s2"),
        ("S2_5", "s2_5"),
        ("S3", "s3"),
        ("S4", "s4"),
        ("S5", "s5"),
        ("S6", "s6"),
        ("S8", "s8"),
        ("S10", "s10"),
        ("S12", "s12"),
        ("S14", "s14"),
        ("S16", "s16"),
        ("S18", "s18"),
        ("S20", "s20"),
        ("S22", "s22"),
        ("S24", "s24"),
        ("S26", "s26"),
        ("S28", "s28"),
        ("S32", "s32"),
        ("S36", "s36"),
        ("S40", "s40"),
        ("S44", "s44"),
        ("S48", "s48"),
        ("S54", "s54"),
        ("S64", "s64"),
        ("S72", "s72"),
        ("S92", "s92"),
        ("MARGIN_PHONE", "marginPhone"),
        ("MARGIN_TABLET_DESKTOP", "marginTabletDesktop"),
        ("SEPARATOR_INSET", "separatorInset"),
    ] {
        out.push_str(&format!(
            "    pub const {const_name}: f32 = {:.1};\n",
            f32_val("spacing", key)
        ));
    }
    out.push_str("}\n\n");

    out.push_str("pub mod radius {\n");
    for (const_name, key) in [
        ("NONE", "none"),
        ("CHIP", "chip"),
        ("CARD", "card"),
        ("THUMBNAIL", "thumbnail"),
        ("SHEET", "sheet"),
        ("DOCK", "dock"),
        ("PILL", "pill"),
    ] {
        out.push_str(&format!(
            "    pub const {const_name}: f32 = {:.1};\n",
            f32_val("radius", key)
        ));
    }
    out.push_str("}\n\n");

    out.push_str("pub mod size {\n");
    if let Some(obj) = root["size"].as_object() {
        for (k, v) in obj {
            let mut upper = String::new();
            for (idx, ch) in k.chars().enumerate() {
                if ch.is_uppercase() && idx > 0 {
                    upper.push('_');
                }
                upper.extend(ch.to_uppercase());
            }
            let val = v.as_f64().expect("size token must be numeric") as f32;
            out.push_str(&format!("    pub const {upper}: f32 = {val:.1};\n"));
        }
    }
    out.push_str("}\n\n");

    out.push_str("pub mod motion {\n");
    for (const_name, key) in [
        ("MICRO_SPRING", "microSpring"),
        ("UI_SPRING", "uiSpring"),
        ("SHEET_SPRING", "sheetSpring"),
        ("MAJOR_SPRING", "majorSpring"),
    ] {
        let d = root["motion"][key]["dampingRatio"].as_f64().unwrap() as f32;
        let s = root["motion"][key]["stiffness"].as_f64().unwrap() as f32;
        out.push_str(&format!(
            "    pub const {const_name}_DAMPING: f32 = {d:.3};\n    pub const {const_name}_STIFFNESS: f32 = {s:.1};\n"
        ));
    }
    out.push_str(&format!(
        "    pub const FADE_DURATION_MS: u32 = {};\n",
        u32_val("motion", "fadeDurationMs")
    ));
    out.push_str(&format!(
        "    pub const HUD_AUTO_HIDE_MS: u32 = {};\n",
        u32_val("motion", "hudAutoHideMs")
    ));
    out.push_str(&format!(
        "    pub const FIRST_PLAY_OVERLAY_MS: u32 = {};\n",
        u32_val("motion", "firstPlayOverlayMs")
    ));
    out.push_str("}\n\n");

    out.push_str("pub mod elevation {\n");
    let elev = &root["elevation"]["floating"];
    out.push_str(&format!(
        "    pub const FLOATING_OFFSET_Y: f32 = {:.1};\n",
        elev["offsetY"].as_f64().unwrap() as f32
    ));
    out.push_str(&format!(
        "    pub const FLOATING_BLUR: f32 = {:.1};\n",
        elev["blur"].as_f64().unwrap() as f32
    ));
    out.push_str(&format!(
        "    pub const FLOATING_SHADOW_ALPHA: f32 = {:.2};\n",
        elev["shadowAlpha"].as_f64().unwrap() as f32
    ));
    out.push_str("}\n");

    let dest_path = manifest_dir.join("src").join("gx_tokens.rs");
    if fs::read_to_string(&dest_path).ok().as_deref() != Some(&out) {
        fs::write(&dest_path, out).expect("write src/gx_tokens.rs");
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
    let mut parts = ver
        .split(['.', '-', '+'])
        .filter_map(|p| p.parse::<u16>().ok());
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
      VALUE "CompanyName", "Gravit"
      VALUE "FileDescription", "GX Player Desktop Video Player"
      VALUE "FileVersion", "{ver_str}"
      VALUE "InternalName", "GX-Player"
      VALUE "LegalCopyright", "Copyright (c) 2026 Gravit. All rights reserved."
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
