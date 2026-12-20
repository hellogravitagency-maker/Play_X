//! `libmpv2` OpenGL FBO playback backend for Windows desktop GX Player.

use std::ffi::{c_void, CStr, CString};
use std::sync::{
    atomic::{AtomicBool, Ordering},
    Arc, Mutex,
};

use eframe::{
    egui::{self, Pos2, Rect},
    egui_glow,
    glow::{self, HasContext as _},
};
use libmpv2::{
    events::Event,
    render::{mpv_render_update, OpenGLInitParams, RenderContext, RenderParam, RenderParamApiType},
    Mpv,
};

use super::{
    build_mpv_af_chain, AudioEffectsConfig, EngineEvent, EngineKind, OpenMediaRequest,
    PlayerEngine, SubtitleRenderConfig, TrackDescriptor, VideoTransformConfig,
};
use crate::media::{Chapter, MediaInfo, Track};
use crate::subtitles;

pub type GlProcLoader = Arc<dyn Fn(&CStr) -> *const c_void + Send + Sync>;

/// Latest sampled ambient color grid frame (32x24 RGBA) read back cleanly on the ambient cadence.
#[derive(Clone)]
pub struct AmbientCapture {
    pub width: usize,
    pub height: usize,
    pub rgba: Vec<u8>,
}

const AMBIENT_W: i32 = 32;
const AMBIENT_H: i32 = 24;
const AMBIENT_BYTES: usize = (AMBIENT_W * AMBIENT_H * 4) as usize;

fn flip_ambient_rgba(mut rgba: Vec<u8>) -> Vec<u8> {
    let row_bytes = (AMBIENT_W * 4) as usize;
    for y in 0..(AMBIENT_H as usize / 2) {
        let top = y * row_bytes;
        let bot = (AMBIENT_H as usize - 1 - y) * row_bytes;
        for i in 0..row_bytes {
            rgba.swap(top + i, bot + i);
        }
    }
    rgba
}

struct GlRenderResources {
    gl: Arc<glow::Context>,
    fbo: glow::Framebuffer,
    color_tex: glow::Texture,
    fbo_size: (i32, i32),
    ambient_fbo: glow::Framebuffer,
    ambient_tex: glow::Texture,
    ambient_pbos: [Option<glow::Buffer>; 2],
    ambient_pbo_idx: usize,
    ambient_pbo_primed: [bool; 2],
    program: glow::Program,
    u_tex_loc: Option<glow::UniformLocation>,
    u_tint_loc: Option<glow::UniformLocation>,
    vao: glow::VertexArray,
    vbo: glow::Buffer,
    max_tex_size: i32,
}

impl Drop for GlRenderResources {
    fn drop(&mut self) {
        unsafe {
            self.gl.delete_framebuffer(self.fbo);
            self.gl.delete_texture(self.color_tex);
            self.gl.delete_framebuffer(self.ambient_fbo);
            self.gl.delete_texture(self.ambient_tex);
            for pbo in self.ambient_pbos.into_iter().flatten() {
                self.gl.delete_buffer(pbo);
            }
            self.gl.delete_program(self.program);
            self.gl.delete_vertex_array(self.vao);
            self.gl.delete_buffer(self.vbo);
        }
    }
}

/// Shared OpenGL render bridge passed safely into `egui_glow::CallbackFn`.
pub struct MpvRenderHost {
    // Field drop order guarantees `render_ctx` is freed before `_mpv`.
    render_ctx: RenderContext<'static>,
    _mpv: Arc<Mpv>,
    res: Option<GlRenderResources>,
    needs_frame: Arc<AtomicBool>,
    ambient_want: bool,
    ambient_capture: Option<AmbientCapture>,
}

// `RenderContext` only touches GL functions on the thread owning the GL context (inside `PaintCallback`).
unsafe impl Send for MpvRenderHost {}
unsafe impl Sync for MpvRenderHost {}

impl MpvRenderHost {
    fn new(
        mpv: Arc<Mpv>,
        get_proc_address: GlProcLoader,
        egui_ctx: egui::Context,
    ) -> Result<Self, String> {
        // SAFETY: `_mpv` is kept alive inside `MpvRenderHost` after `render_ctx` in struct drop order,
        // so the underlying `mpv_handle` outlives `RenderContext<'static>`.
        let raw_ctx: RenderContext<'_> = mpv
            .create_render_context([
                RenderParam::ApiType(RenderParamApiType::OpenGl),
                RenderParam::InitParams(OpenGLInitParams {
                    get_proc_address: resolve_gl_proc,
                    ctx: get_proc_address,
                }),
                RenderParam::AdvancedControl(true),
            ])
            .map_err(|e| format!("libmpv render_context_create failed: {e:?}"))?;
        let mut render_ctx: RenderContext<'static> = unsafe { std::mem::transmute(raw_ctx) };
        let needs_frame = Arc::new(AtomicBool::new(true));
        let flag_clone = Arc::clone(&needs_frame);
        render_ctx.set_update_callback(move || {
            flag_clone.store(true, Ordering::Release);
            egui_ctx.request_repaint();
        });
        Ok(Self {
            render_ctx,
            _mpv: mpv,
            res: None,
            needs_frame,
            ambient_want: false,
            ambient_capture: None,
        })
    }

    fn ensure_gl_resources(&mut self, gl: &Arc<glow::Context>) -> Result<(), String> {
        if self.res.is_some() {
            return Ok(());
        }
        unsafe {
            let max_tex_size = gl.get_parameter_i32(glow::MAX_TEXTURE_SIZE).max(2048);
            let fbo = gl.create_framebuffer().map_err(|e| e.to_string())?;
            let color_tex = gl.create_texture().map_err(|e| e.to_string())?;
            gl.bind_texture(glow::TEXTURE_2D, Some(color_tex));
            gl.tex_parameter_i32(
                glow::TEXTURE_2D,
                glow::TEXTURE_MIN_FILTER,
                glow::LINEAR as i32,
            );
            gl.tex_parameter_i32(
                glow::TEXTURE_2D,
                glow::TEXTURE_MAG_FILTER,
                glow::LINEAR as i32,
            );
            gl.tex_parameter_i32(
                glow::TEXTURE_2D,
                glow::TEXTURE_WRAP_S,
                glow::CLAMP_TO_EDGE as i32,
            );
            gl.tex_parameter_i32(
                glow::TEXTURE_2D,
                glow::TEXTURE_WRAP_T,
                glow::CLAMP_TO_EDGE as i32,
            );
            gl.tex_image_2d(
                glow::TEXTURE_2D,
                0,
                glow::RGBA8 as i32,
                2,
                2,
                0,
                glow::RGBA,
                glow::UNSIGNED_BYTE,
                glow::PixelUnpackData::Slice(None),
            );
            gl.bind_framebuffer(glow::FRAMEBUFFER, Some(fbo));
            gl.framebuffer_texture_2d(
                glow::FRAMEBUFFER,
                glow::COLOR_ATTACHMENT0,
                glow::TEXTURE_2D,
                Some(color_tex),
                0,
            );

            let ambient_fbo = gl.create_framebuffer().map_err(|e| e.to_string())?;
            let ambient_tex = gl.create_texture().map_err(|e| e.to_string())?;
            gl.bind_texture(glow::TEXTURE_2D, Some(ambient_tex));
            gl.tex_parameter_i32(
                glow::TEXTURE_2D,
                glow::TEXTURE_MIN_FILTER,
                glow::LINEAR as i32,
            );
            gl.tex_parameter_i32(
                glow::TEXTURE_2D,
                glow::TEXTURE_MAG_FILTER,
                glow::LINEAR as i32,
            );
            gl.tex_image_2d(
                glow::TEXTURE_2D,
                0,
                glow::RGBA8 as i32,
                32,
                24,
                0,
                glow::RGBA,
                glow::UNSIGNED_BYTE,
                glow::PixelUnpackData::Slice(None),
            );
            gl.bind_framebuffer(glow::FRAMEBUFFER, Some(ambient_fbo));
            gl.framebuffer_texture_2d(
                glow::FRAMEBUFFER,
                glow::COLOR_ATTACHMENT0,
                glow::TEXTURE_2D,
                Some(ambient_tex),
                0,
            );

            let program = compile_quad_program(gl)?;
            let u_tex_loc = gl.get_uniform_location(program, "u_tex");
            let u_tint_loc = gl.get_uniform_location(program, "u_tint");
            let vao = gl.create_vertex_array().map_err(|e| e.to_string())?;
            let vbo = gl.create_buffer().map_err(|e| e.to_string())?;
            let mut ambient_pbos = [None, None];
            for slot in &mut ambient_pbos {
                if let Ok(pbo) = gl.create_buffer() {
                    gl.bind_buffer(glow::PIXEL_PACK_BUFFER, Some(pbo));
                    gl.buffer_data_size(
                        glow::PIXEL_PACK_BUFFER,
                        AMBIENT_BYTES as i32,
                        glow::STREAM_READ,
                    );
                    *slot = Some(pbo);
                }
            }
            gl.bind_buffer(glow::PIXEL_PACK_BUFFER, None);
            gl.bind_vertex_array(Some(vao));
            gl.bind_buffer(glow::ARRAY_BUFFER, Some(vbo));
            let stride = 4 * std::mem::size_of::<f32>() as i32;
            gl.enable_vertex_attrib_array(0);
            gl.vertex_attrib_pointer_f32(0, 2, glow::FLOAT, false, stride, 0);
            gl.enable_vertex_attrib_array(1);
            gl.vertex_attrib_pointer_f32(
                1,
                2,
                glow::FLOAT,
                false,
                stride,
                2 * std::mem::size_of::<f32>() as i32,
            );
            gl.bind_vertex_array(None);
            gl.bind_buffer(glow::ARRAY_BUFFER, None);
            gl.bind_framebuffer(glow::FRAMEBUFFER, None);
            gl.bind_texture(glow::TEXTURE_2D, None);

            self.res = Some(GlRenderResources {
                gl: Arc::clone(gl),
                fbo,
                color_tex,
                fbo_size: (2, 2),
                ambient_fbo,
                ambient_tex,
                ambient_pbos,
                ambient_pbo_idx: 0,
                ambient_pbo_primed: [false, false],
                program,
                u_tex_loc,
                u_tint_loc,
                vao,
                vbo,
                max_tex_size,
            });
            Ok(())
        }
    }

    fn render_and_paint(
        &mut self,
        info: &egui::PaintCallbackInfo,
        painter: &egui_glow::Painter,
        video_rect: Rect,
        target_px: (i32, i32),
        tint_rgba: [f32; 4],
    ) {
        let gl = painter.gl();
        if self.ensure_gl_resources(gl).is_err() {
            return;
        }
        unsafe {
            // Save GL state cleanly before rendering mpv + quad so `egui_glow` never glitches.
            let prev_fbo = gl.get_parameter_i32(glow::FRAMEBUFFER_BINDING);
            let mut prev_viewport = [0i32; 4];
            gl.get_parameter_i32_slice(glow::VIEWPORT, &mut prev_viewport);
            let prev_scissor_enabled = gl.is_enabled(glow::SCISSOR_TEST);
            let mut prev_scissor_box = [0i32; 4];
            gl.get_parameter_i32_slice(glow::SCISSOR_BOX, &mut prev_scissor_box);
            let prev_program = gl.get_parameter_i32(glow::CURRENT_PROGRAM);
            let prev_active_tex = gl.get_parameter_i32(glow::ACTIVE_TEXTURE);
            let prev_tex = gl.get_parameter_i32(glow::TEXTURE_BINDING_2D);
            let prev_vao = gl.get_parameter_i32(glow::VERTEX_ARRAY_BINDING);
            let prev_vbo = gl.get_parameter_i32(glow::ARRAY_BUFFER_BINDING);

            let (
                w,
                h,
                color_tex,
                fbo,
                ambient_fbo,
                ambient_pbos,
                mut ambient_pbo_idx,
                mut ambient_pbo_primed,
                program,
                u_tex_loc,
                u_tint_loc,
                vao,
                vbo,
            ) = {
                let r = self.res.as_mut().expect("ensured");
                let w = target_px.0.clamp(16, r.max_tex_size);
                let h = target_px.1.clamp(16, r.max_tex_size);
                if r.fbo_size != (w, h) {
                    gl.bind_texture(glow::TEXTURE_2D, Some(r.color_tex));
                    gl.tex_image_2d(
                        glow::TEXTURE_2D,
                        0,
                        glow::RGBA8 as i32,
                        w,
                        h,
                        0,
                        glow::RGBA,
                        glow::UNSIGNED_BYTE,
                        glow::PixelUnpackData::Slice(None),
                    );
                    r.fbo_size = (w, h);
                }
                (
                    w,
                    h,
                    r.color_tex,
                    r.fbo,
                    r.ambient_fbo,
                    r.ambient_pbos,
                    r.ambient_pbo_idx,
                    r.ambient_pbo_primed,
                    r.program,
                    r.u_tex_loc,
                    r.u_tint_loc,
                    r.vao,
                    r.vbo,
                )
            };

            let should_update = self.needs_frame.swap(false, Ordering::AcqRel);
            if should_update {
                if let Ok(flags) = self.render_ctx.update() {
                    if (flags & mpv_render_update::Frame) != 0 {
                        let fbo_id =
                            std::mem::transmute::<glow::Framebuffer, std::num::NonZeroU32>(fbo)
                                .get() as i32;
                        gl.disable(glow::SCISSOR_TEST);
                        if self.render_ctx.render::<()>(fbo_id, w, h, true).is_ok() {
                            self.render_ctx.report_swap();
                        }
                    }
                }
            } else {
                // Keep libmpv advanced-control lifecycle happy when invoked explicitly.
                let _ = self.render_ctx.update();
            }

            if self.ambient_want {
                self.ambient_want = false;
                let read_id = Some(fbo);
                gl.bind_framebuffer(glow::READ_FRAMEBUFFER, read_id);
                gl.bind_framebuffer(glow::DRAW_FRAMEBUFFER, Some(ambient_fbo));
                gl.blit_framebuffer(
                    0,
                    0,
                    w,
                    h,
                    0,
                    0,
                    AMBIENT_W,
                    AMBIENT_H,
                    glow::COLOR_BUFFER_BIT,
                    glow::LINEAR,
                );
                gl.bind_framebuffer(glow::READ_FRAMEBUFFER, Some(ambient_fbo));
                let write_idx = ambient_pbo_idx;
                let read_idx = 1 - write_idx;
                if let (Some(write_pbo), Some(read_pbo)) =
                    (ambient_pbos[write_idx], ambient_pbos[read_idx])
                {
                    // Collect the previous PBO transfer without stalling the current frame's GPU work.
                    if ambient_pbo_primed[read_idx] {
                        gl.bind_buffer(glow::PIXEL_PACK_BUFFER, Some(read_pbo));
                        let ptr = gl.map_buffer_range(
                            glow::PIXEL_PACK_BUFFER,
                            0,
                            AMBIENT_BYTES as i32,
                            glow::MAP_READ_BIT,
                        );
                        if !ptr.is_null() {
                            let rgba = std::slice::from_raw_parts(ptr, AMBIENT_BYTES).to_vec();
                            gl.unmap_buffer(glow::PIXEL_PACK_BUFFER);
                            self.ambient_capture = Some(AmbientCapture {
                                width: AMBIENT_W as usize,
                                height: AMBIENT_H as usize,
                                rgba: flip_ambient_rgba(rgba),
                            });
                        }
                    }
                    gl.bind_buffer(glow::PIXEL_PACK_BUFFER, Some(write_pbo));
                    gl.read_pixels(
                        0,
                        0,
                        AMBIENT_W,
                        AMBIENT_H,
                        glow::RGBA,
                        glow::UNSIGNED_BYTE,
                        glow::PixelPackData::BufferOffset(0),
                    );
                    gl.bind_buffer(glow::PIXEL_PACK_BUFFER, None);
                    ambient_pbo_primed[write_idx] = true;
                    ambient_pbo_idx = read_idx;
                    if let Some(r) = self.res.as_mut() {
                        r.ambient_pbo_idx = ambient_pbo_idx;
                        r.ambient_pbo_primed = ambient_pbo_primed;
                    }
                } else {
                    let mut rgba = vec![0u8; AMBIENT_BYTES];
                    gl.read_pixels(
                        0,
                        0,
                        AMBIENT_W,
                        AMBIENT_H,
                        glow::RGBA,
                        glow::UNSIGNED_BYTE,
                        glow::PixelPackData::Slice(Some(&mut rgba)),
                    );
                    self.ambient_capture = Some(AmbientCapture {
                        width: AMBIENT_W as usize,
                        height: AMBIENT_H as usize,
                        rgba: flip_ambient_rgba(rgba),
                    });
                }
            }

            // Rebind caller's FBO (screen backbuffer or egui target) and paint textured video quad.
            let prev_fbo_opt =
                std::num::NonZeroU32::new(prev_fbo.max(0) as u32).map(|nz| std::mem::transmute(nz));
            gl.bind_framebuffer(glow::FRAMEBUFFER, prev_fbo_opt);
            gl.viewport(
                0,
                0,
                info.screen_size_px[0] as i32,
                info.screen_size_px[1] as i32,
            );
            let clip = info.clip_rect_in_pixels();
            gl.enable(glow::SCISSOR_TEST);
            gl.scissor(
                clip.left_px,
                clip.from_bottom_px,
                clip.width_px,
                clip.height_px,
            );

            let ppp = info.pixels_per_point;
            let sw = (info.screen_size_px[0] as f32).max(1.0);
            let sh = (info.screen_size_px[1] as f32).max(1.0);
            let x0 = (video_rect.left() * ppp / sw) * 2.0 - 1.0;
            let x1 = (video_rect.right() * ppp / sw) * 2.0 - 1.0;
            let y_top = 1.0 - (video_rect.top() * ppp / sh) * 2.0;
            let y_bot = 1.0 - (video_rect.bottom() * ppp / sh) * 2.0;
            #[rustfmt::skip]
            let verts: [f32; 24] = [
                x0, y_bot, 0.0, 0.0,
                x1, y_bot, 1.0, 0.0,
                x1, y_top, 1.0, 1.0,
                x0, y_bot, 0.0, 0.0,
                x1, y_top, 1.0, 1.0,
                x0, y_top, 0.0, 1.0,
            ];
            let byte_slice = std::slice::from_raw_parts(
                verts.as_ptr() as *const u8,
                std::mem::size_of_val(&verts),
            );
            gl.use_program(Some(program));
            gl.active_texture(glow::TEXTURE0);
            gl.bind_texture(glow::TEXTURE_2D, Some(color_tex));
            if let Some(ref loc) = u_tex_loc {
                gl.uniform_1_i32(Some(loc), 0);
            }
            if let Some(ref loc) = u_tint_loc {
                gl.uniform_4_f32_slice(Some(loc), &tint_rgba);
            }
            gl.bind_vertex_array(Some(vao));
            gl.bind_buffer(glow::ARRAY_BUFFER, Some(vbo));
            gl.buffer_data_u8_slice(glow::ARRAY_BUFFER, byte_slice, glow::STREAM_DRAW);
            gl.draw_arrays(glow::TRIANGLES, 0, 6);

            // Restore GL state cleanly.
            gl.bind_buffer(
                glow::ARRAY_BUFFER,
                std::num::NonZeroU32::new(prev_vbo.max(0) as u32).map(|nz| std::mem::transmute(nz)),
            );
            gl.bind_vertex_array(
                std::num::NonZeroU32::new(prev_vao.max(0) as u32).map(|nz| std::mem::transmute(nz)),
            );
            gl.use_program(
                std::num::NonZeroU32::new(prev_program.max(0) as u32)
                    .map(|nz| std::mem::transmute(nz)),
            );
            gl.bind_texture(
                glow::TEXTURE_2D,
                std::num::NonZeroU32::new(prev_tex.max(0) as u32).map(|nz| std::mem::transmute(nz)),
            );
            gl.active_texture(prev_active_tex as u32);
            gl.viewport(
                prev_viewport[0],
                prev_viewport[1],
                prev_viewport[2],
                prev_viewport[3],
            );
            gl.scissor(
                prev_scissor_box[0],
                prev_scissor_box[1],
                prev_scissor_box[2],
                prev_scissor_box[3],
            );
            if !prev_scissor_enabled {
                gl.disable(glow::SCISSOR_TEST);
            }
        }
    }
}

fn compile_quad_program(gl: &glow::Context) -> Result<glow::Program, String> {
    let vs_src = r#"#version 140
in vec2 a_pos;
in vec2 a_uv;
out vec2 v_uv;
void main() {
    gl_Position = vec4(a_pos, 0.0, 1.0);
    v_uv = a_uv;
}
"#;
    let fs_src = r#"#version 140
in vec2 v_uv;
uniform sampler2D u_tex;
uniform vec4 u_tint;
out vec4 o_color;
void main() {
    vec4 texel = texture(u_tex, v_uv);
    o_color = vec4(texel.rgb * u_tint.rgb, texel.a * u_tint.a);
}
"#;
    unsafe {
        let program = gl.create_program().map_err(|e| e.to_string())?;
        let vs = gl
            .create_shader(glow::VERTEX_SHADER)
            .map_err(|e| e.to_string())?;
        gl.shader_source(vs, vs_src);
        gl.compile_shader(vs);
        if !gl.get_shader_compile_status(vs) {
            let log = gl.get_shader_info_log(vs);
            gl.delete_shader(vs);
            gl.delete_program(program);
            return Err(log);
        }
        let fs = gl
            .create_shader(glow::FRAGMENT_SHADER)
            .map_err(|e| e.to_string())?;
        gl.shader_source(fs, fs_src);
        gl.compile_shader(fs);
        if !gl.get_shader_compile_status(fs) {
            let log = gl.get_shader_info_log(fs);
            gl.delete_shader(vs);
            gl.delete_shader(fs);
            gl.delete_program(program);
            return Err(log);
        }
        gl.attach_shader(program, vs);
        gl.attach_shader(program, fs);
        gl.link_program(program);
        gl.detach_shader(program, vs);
        gl.detach_shader(program, fs);
        gl.delete_shader(vs);
        gl.delete_shader(fs);
        if !gl.get_program_link_status(program) {
            let log = gl.get_program_info_log(program);
            gl.delete_program(program);
            return Err(log);
        }
        Ok(program)
    }
}

fn resolve_gl_proc(loader: &GlProcLoader, name: &str) -> *mut c_void {
    let Ok(c_name) = CString::new(name) else {
        return std::ptr::null_mut();
    };
    let ptr = loader(&c_name);
    if !ptr.is_null() {
        return ptr.cast_mut();
    }
    #[cfg(windows)]
    {
        use windows::core::PCSTR;
        use windows::Win32::System::LibraryLoader::{GetModuleHandleA, GetProcAddress};
        unsafe {
            if let Ok(module) = GetModuleHandleA(PCSTR(c"opengl32.dll".as_ptr() as *const u8)) {
                if let Some(proc_fn) = GetProcAddress(module, PCSTR(c_name.as_ptr() as *const u8)) {
                    return proc_fn as *mut c_void;
                }
            }
        }
    }
    std::ptr::null_mut()
}

/// Standalone `libmpv` media prober used when legacy FFmpeg tools are disabled or absent.
pub fn probe_with_mpv(source: &str, user_agent: Option<&str>) -> Option<MediaInfo> {
    let mpv = Mpv::with_initializer(|init| {
        init.set_option("vo", "null")?;
        init.set_option("ao", "null")?;
        init.set_option("pause", true)?;
        init.set_option("idle", "yes")?;
        init.set_option("terminal", "no")?;
        init.set_option("msg-level", "all=error")?;
        init.set_option("sub-auto", "fuzzy")?;
        Ok(())
    })
    .ok()?;
    let _ = mpv.set_property("cache", "no");
    let _ = mpv.set_property("hwdec", "no");
    let _ = mpv.set_property("demuxer-readahead-secs", 0.0_f64);
    let _ = mpv.set_property("vd-lavc-threads", 0_i64);
    if let Some(ua) = user_agent.filter(|s| !s.is_empty()) {
        let _ = mpv.set_property("user-agent", ua);
    }
    mpv.command("loadfile", &[source, "replace"]).ok()?;
    let deadline = std::time::Instant::now() + std::time::Duration::from_millis(2500);
    let mut loaded = false;
    while std::time::Instant::now() < deadline {
        if let Some(Ok(ev)) = mpv.wait_event(0.05) {
            match ev {
                Event::FileLoaded => {
                    loaded = true;
                    break;
                }
                Event::EndFile(_) => break,
                _ => {}
            }
        }
    }
    if !loaded {
        return None;
    }
    Some(read_mpv_media_info(&mpv))
}

fn read_mpv_media_info(mpv: &Mpv) -> MediaInfo {
    let duration = mpv.get_property::<f64>("duration").unwrap_or(0.0).max(0.0);
    let width = mpv.get_property::<i64>("width").unwrap_or(0).max(0) as u32;
    let height = mpv.get_property::<i64>("height").unwrap_or(0).max(0) as u32;
    let fps = mpv
        .get_property::<f64>("container-fps")
        .ok()
        .filter(|f| *f > 1.0 && *f < 300.0)
        .unwrap_or(30.0);
    let video_codec = mpv
        .get_property::<String>("video-codec")
        .unwrap_or_default();
    let container = mpv
        .get_property::<String>("file-format")
        .unwrap_or_default();
    let bit_rate = mpv.get_property::<i64>("video-bitrate").unwrap_or(0).max(0) as u64;

    let mut audio = Vec::new();
    let mut subtitles = Vec::new();
    let track_count = mpv
        .get_property::<i64>("track-list/count")
        .unwrap_or(0)
        .max(0);
    for idx in 0..track_count {
        let ty = mpv
            .get_property::<String>(&format!("track-list/{idx}/type"))
            .unwrap_or_default();
        let lang = mpv
            .get_property::<String>(&format!("track-list/{idx}/lang"))
            .unwrap_or_default();
        let title = mpv
            .get_property::<String>(&format!("track-list/{idx}/title"))
            .unwrap_or_default();
        let codec = mpv
            .get_property::<String>(&format!("track-list/{idx}/codec"))
            .unwrap_or_default();
        let channels = mpv
            .get_property::<i64>(&format!("track-list/{idx}/demux-channel-count"))
            .unwrap_or(0)
            .max(0) as u32;
        let track = Track {
            codec,
            language: lang,
            title,
            channels,
        };
        match ty.as_str() {
            "audio" => audio.push(track),
            "sub" => subtitles.push(track),
            _ => {}
        }
    }

    let mut chapters = Vec::new();
    let chap_count = mpv
        .get_property::<i64>("chapter-list/count")
        .unwrap_or(0)
        .max(0);
    for idx in 0..chap_count {
        let start = mpv
            .get_property::<f64>(&format!("chapter-list/{idx}/time"))
            .unwrap_or(0.0)
            .max(0.0);
        let title = mpv
            .get_property::<String>(&format!("chapter-list/{idx}/title"))
            .unwrap_or_else(|_| format!("Chapter {}", idx + 1));
        chapters.push(Chapter {
            start,
            end: duration,
            title,
        });
    }
    for i in 0..chapters.len().saturating_sub(1) {
        let next_start = chapters[i + 1].start;
        chapters[i].end = next_start;
    }

    MediaInfo {
        duration,
        width,
        height,
        fps,
        video_codec,
        container,
        bit_rate,
        audio,
        subtitles,
        chapters,
    }
}

/// Captures a single downscaled thumbnail image from `source` at `at` seconds via `libmpv` `vo=image`.
pub fn thumbnail_with_mpv(source: &str, at: f64) -> Option<egui::ColorImage> {
    let stamp = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let out_dir = std::env::temp_dir().join(format!("gx_mpv_thumb_{}_{stamp}", std::process::id()));
    std::fs::create_dir_all(&out_dir).ok()?;
    let out_dir_str = out_dir.to_string_lossy().to_string();
    let mpv = Mpv::with_initializer(|init| {
        init.set_option("vo", "image")?;
        init.set_option("ao", "null")?;
        init.set_option("vo-image-format", "png")?;
        init.set_option("vo-image-outdir", out_dir_str.as_str())?;
        init.set_option("vf", "scale=320:-2")?;
        init.set_option("frames", "1")?;
        init.set_option("pause", false)?;
        init.set_option("audio", "no")?;
        init.set_option("sub", "no")?;
        init.set_option("terminal", "no")?;
        init.set_option("msg-level", "all=error")?;
        Ok(())
    })
    .ok();

    let mut image = None;
    if let Some(mpv) = mpv {
        let start_arg = if at > 0.1 {
            format!("start=+{at:.2}")
        } else {
            String::new()
        };
        let load_ok = if start_arg.is_empty() {
            mpv.command("loadfile", &[source, "replace"]).is_ok()
        } else {
            mpv.command("loadfile", &[source, "replace", "-1", &start_arg])
                .is_ok()
        };
        if load_ok {
            let deadline = std::time::Instant::now() + std::time::Duration::from_millis(2500);
            while std::time::Instant::now() < deadline {
                if let Some(Ok(Event::EndFile(_))) = mpv.wait_event(0.05) {
                    break;
                }
            }
            if let Ok(entries) = std::fs::read_dir(&out_dir) {
                for entry in entries.flatten() {
                    let p = entry.path();
                    if p.extension().is_some_and(|e| e.eq_ignore_ascii_case("png")) {
                        if let Ok(bytes) = std::fs::read(&p) {
                            if let Ok(dyn_img) = ::image::load_from_memory(&bytes) {
                                let rgba = dyn_img.to_rgba8();
                                let size = [rgba.width() as usize, rgba.height() as usize];
                                image = Some(egui::ColorImage::from_rgba_unmultiplied(
                                    size,
                                    rgba.as_raw(),
                                ));
                                break;
                            }
                        }
                    }
                }
            }
        }
    }
    let _ = std::fs::remove_dir_all(&out_dir);
    image
}

/// Extracts all parsed cues from a Subtitle track using `subtitles` helper if external path is known.
#[allow(dead_code)]
pub fn _parse_sidecar_cues(path: &std::path::Path) -> Vec<subtitles::Cue> {
    subtitles::load(path).unwrap_or_default()
}

/// Primary hardware-accelerated OpenGL playback engine powered by `libmpv2`.
pub struct MpvEngine {
    mpv: Arc<Mpv>,
    render_host: Option<Arc<Mutex<MpvRenderHost>>>,
    duration_s: f64,
    position_s: f64,
    paused: bool,
    idle: bool,
    buffering: bool,
    buffered_s: f64,
    dims: (u32, u32),
    fps: f64,
    audio_tracks: Vec<TrackDescriptor>,
    sub_tracks: Vec<TrackDescriptor>,
    video_tracks: Vec<TrackDescriptor>,
    loaded_once: bool,
    last_af: Option<String>,
    last_video_transform: Option<VideoTransformConfig>,
}

impl MpvEngine {
    /// Creates an interactive OpenGL-rendered `MpvEngine` backed by `egui_glow`.
    pub fn new_with_glow(
        get_proc_address: GlProcLoader,
        egui_ctx: egui::Context,
    ) -> Result<Self, String> {
        let mpv = create_mpv_instance("libmpv", "wasapi")?;
        let mpv = Arc::new(mpv);
        let render_host = Arc::new(Mutex::new(MpvRenderHost::new(
            Arc::clone(&mpv),
            get_proc_address,
            egui_ctx,
        )?));
        Ok(Self::from_parts(mpv, Some(render_host)))
    }

    /// Creates a headless `MpvEngine` (`vo=null`) for engine tests and metadata operations.
    pub fn new_headless(silent_audio: bool) -> Result<Self, String> {
        let ao = if silent_audio { "null" } else { "wasapi" };
        let mpv = create_mpv_instance("null", ao)?;
        Ok(Self::from_parts(Arc::new(mpv), None))
    }

    fn from_parts(mpv: Arc<Mpv>, render_host: Option<Arc<Mutex<MpvRenderHost>>>) -> Self {
        Self {
            mpv,
            render_host,
            duration_s: 0.0,
            position_s: 0.0,
            paused: true,
            idle: true,
            buffering: false,
            buffered_s: 0.0,
            dims: (0, 0),
            fps: 30.0,
            audio_tracks: Vec::new(),
            sub_tracks: Vec::new(),
            video_tracks: Vec::new(),
            loaded_once: false,
            last_af: None,
            last_video_transform: None,
        }
    }

    /// Returns a cloned Arc to the OpenGL render host if initialized in GL mode.
    pub fn render_host(&self) -> Option<Arc<Mutex<MpvRenderHost>>> {
        self.render_host.as_ref().map(Arc::clone)
    }

    /// Reads full container/codec/chapter metadata from the currently loaded `mpv` instance.
    pub fn loaded_media_info(&self) -> MediaInfo {
        read_mpv_media_info(&self.mpv)
    }

    /// Whether the current media item has completed its initial `FileLoaded` event.
    pub fn is_loaded(&self) -> bool {
        self.loaded_once
    }

    /// Builds an `egui::PaintCallback` that renders the current video texture inside `canvas`.
    pub fn paint_callback(
        &self,
        clip_rect: Rect,
        video_rect: Rect,
        target_px: (i32, i32),
        tint_rgba: [f32; 4],
    ) -> Option<egui::PaintCallback> {
        let host = self.render_host.as_ref().map(Arc::clone)?;
        let callback = egui_glow::CallbackFn::new(move |info, painter| {
            if let Ok(mut guard) = host.lock() {
                guard.render_and_paint(&info, painter, video_rect, target_px, tint_rgba);
            }
        });
        Some(egui::PaintCallback {
            rect: clip_rect,
            callback: Arc::new(callback),
        })
    }

    /// Requests an ambient 32x24 frame capture on the next GL draw callback and consumes any previous one.
    pub fn take_ambient_capture(&self, request_next: bool) -> Option<AmbientCapture> {
        let host = self.render_host.as_ref()?;
        let mut guard = host.lock().ok()?;
        if request_next {
            guard.ambient_want = true;
        }
        guard.ambient_capture.take()
    }

    /// Returns true if an external libmpv OpenGL render context is attached.
    pub fn has_gl(&self) -> bool {
        self.render_host.is_some()
    }

    /// Enables or disables video decoding live without restarting playback.
    pub fn set_video_enabled(&mut self, enabled: bool) -> Result<(), String> {
        self.mpv
            .set_property("vid", if enabled { "auto" } else { "no" })
            .map_err(|e| format!("mpv vid failed: {e:?}"))
    }

    /// Saves a full-resolution PNG frame of the current video to `path`.
    pub fn screenshot_to_file(&self, path: &std::path::Path) -> Result<(), String> {
        let p = path.to_string_lossy().to_string();
        self.mpv
            .command("screenshot-to-file", &[&p, "video"])
            .map_err(|e| format!("mpv screenshot failed: {e:?}"))
    }

    /// Refreshes track list & media metrics from live mpv properties.
    pub fn refresh_metadata(&mut self) {
        self.duration_s = self
            .mpv
            .get_property::<f64>("duration")
            .unwrap_or(self.duration_s)
            .max(0.0);
        self.position_s = self
            .mpv
            .get_property::<f64>("time-pos")
            .unwrap_or(self.position_s)
            .max(0.0);
        self.paused = self
            .mpv
            .get_property::<bool>("pause")
            .unwrap_or(self.paused);
        self.idle = self
            .mpv
            .get_property::<bool>("idle-active")
            .unwrap_or(self.idle);
        let w = self.mpv.get_property::<i64>("width").unwrap_or(0).max(0) as u32;
        let h = self.mpv.get_property::<i64>("height").unwrap_or(0).max(0) as u32;
        if w > 0 && h > 0 {
            self.dims = (w, h);
        }
        let fps = self.mpv.get_property::<f64>("container-fps").unwrap_or(0.0);
        if fps > 1.0 && fps < 300.0 {
            self.fps = fps;
        }
        let count = self
            .mpv
            .get_property::<i64>("track-list/count")
            .unwrap_or(0)
            .max(0);
        let mut audio = Vec::new();
        let mut subs = Vec::new();
        let mut video = Vec::new();
        for idx in 0..count {
            let ty = self
                .mpv
                .get_property::<String>(&format!("track-list/{idx}/type"))
                .unwrap_or_default();
            let id = self
                .mpv
                .get_property::<i64>(&format!("track-list/{idx}/id"))
                .unwrap_or(idx + 1);
            let title = self
                .mpv
                .get_property::<String>(&format!("track-list/{idx}/title"))
                .ok()
                .filter(|s| !s.trim().is_empty());
            let lang = self
                .mpv
                .get_property::<String>(&format!("track-list/{idx}/lang"))
                .ok()
                .filter(|s| !s.trim().is_empty());
            let codec = self
                .mpv
                .get_property::<String>(&format!("track-list/{idx}/codec"))
                .ok()
                .filter(|s| !s.trim().is_empty());
            let selected = self
                .mpv
                .get_property::<bool>(&format!("track-list/{idx}/selected"))
                .unwrap_or(false);
            let label = if ty == "video" {
                let dw = self
                    .mpv
                    .get_property::<i64>(&format!("track-list/{idx}/demux-w"))
                    .unwrap_or(0);
                let dh = self
                    .mpv
                    .get_property::<i64>(&format!("track-list/{idx}/demux-h"))
                    .unwrap_or(0);
                let res_tag = if dh >= 2160 || dw >= 3840 {
                    Some("4K".to_string())
                } else if dh > 0 {
                    Some(format!("{dh}p"))
                } else {
                    None
                };
                match (res_tag, title) {
                    (Some(r), Some(t)) if !t.contains(&r) => format!("{r} · {t}"),
                    (Some(r), _) if dw > 0 && dh > 0 => format!("{r} ({dw}×{dh})"),
                    (Some(r), _) => r,
                    (None, Some(t)) => t,
                    (None, None) => format!("Video {id}"),
                }
            } else {
                match (title, &lang) {
                    (Some(t), Some(l)) => format!("{t} ({l})"),
                    (Some(t), None) => t,
                    (None, Some(l)) => format!("Track {id} ({l})"),
                    (None, None) => format!("Track {id}"),
                }
            };
            let desc = TrackDescriptor {
                id,
                title: label,
                lang,
                codec,
                selected,
            };
            match ty.as_str() {
                "audio" => audio.push(desc),
                "sub" => subs.push(desc),
                "video" => video.push(desc),
                _ => {}
            }
        }
        self.audio_tracks = audio;
        self.sub_tracks = subs;
        self.video_tracks = video;
    }

    /// Reads current live playback position directly from mpv.
    pub fn live_position(&self) -> f64 {
        self.mpv
            .get_property::<f64>("time-pos")
            .unwrap_or(self.position_s)
            .max(0.0)
    }

    pub fn fps(&self) -> f64 {
        self.fps
    }

    /// Runs `wait_event(0.0)` and waits until `FileLoaded` (up to `timeout`), returning true when loaded.
    pub fn wait_until_loaded(&mut self, timeout: std::time::Duration) -> bool {
        let deadline = std::time::Instant::now() + timeout;
        while std::time::Instant::now() < deadline {
            for ev in self.poll_events() {
                if matches!(ev, EngineEvent::FileLoaded { .. }) {
                    return true;
                }
            }
            std::thread::sleep(std::time::Duration::from_millis(10));
        }
        false
    }

    /// Computes normalized screen UV crop or canvas coords convenience check.
    #[allow(dead_code)]
    pub fn unused_helper_guard(_p: Pos2) {}
}

fn configure_mpv_streaming_defaults(mpv: &Mpv) {
    // Enable deep forward/back demuxer read-ahead without pausing initial playback start.
    let _ = mpv.set_property("cache", "yes");
    let _ = mpv.set_property("cache-pause", "yes");
    let _ = mpv.set_property("cache-pause-initial", "no");
    let _ = mpv.set_property("cache-pause-wait", 0.25_f64);
    let _ = mpv.set_property("cache-secs", 30.0_f64);
    let _ = mpv.set_property("demuxer-readahead-secs", 30.0_f64);
    let _ = mpv.set_property("demuxer-max-bytes", 134_217_728_i64);
    let _ = mpv.set_property("demuxer-max-back-bytes", 67_108_864_i64);
    let _ = mpv.set_property("stream-buffer-size", 2_097_152_i64);
    let _ = mpv.set_property("hr-seek-framedrop", "yes");
    let _ = mpv.set_property("vd-lavc-threads", 0_i64);
    let _ = mpv.set_property("network-timeout", 10.0_f64);
}

fn create_mpv_instance(vo: &str, ao: &str) -> Result<Mpv, String> {
    crate::mpv_loader::ensure_loaded()?;
    let mpv = Mpv::with_initializer(|init| {
        init.set_option("vo", vo)?;
        init.set_option("ao", ao)?;
        init.set_option("hwdec", "auto-safe")?;
        init.set_option("keep-open", "yes")?;
        init.set_option("idle", "yes")?;
        init.set_option("pause", true)?;
        init.set_option("sub-ass", "yes")?;
        init.set_option("sub-auto", "fuzzy")?;
        init.set_option("audio-pitch-correction", "yes")?;
        init.set_option("video-sync", "audio")?;
        init.set_option("hr-seek", "yes")?;
        init.set_option("hr-seek-framedrop", "yes")?;
        init.set_option("terminal", "no")?;
        init.set_option("msg-level", "all=error")?;
        Ok(())
    })
    .map_err(|e| format!("libmpv initialization failed: {e:?}"))?;
    configure_mpv_streaming_defaults(&mpv);
    Ok(mpv)
}

impl PlayerEngine for MpvEngine {
    fn kind(&self) -> EngineKind {
        EngineKind::Mpv
    }

    fn open(&mut self, req: &OpenMediaRequest) -> Result<(), String> {
        self.loaded_once = false;
        self.idle = false;
        self.buffering = false;
        self.buffered_s = 0.0;
        self.duration_s = 0.0;
        self.position_s = req.start_pos.max(0.0);
        self.paused = req.start_paused;

        let lower_src = req.source.trim().to_ascii_lowercase();
        let is_http = lower_src.starts_with("http://") || lower_src.starts_with("https://");
        let is_loopback = lower_src.starts_with("http://127.0.0.1:")
            || lower_src.starts_with("http://localhost:");
        if is_http && !is_loopback {
            let _ = self.mpv.set_property(
                "stream-lavf-o",
                "reconnect=1,reconnect_streamed=1,reconnect_on_network_error=1,reconnect_delay_max=2",
            );
            let _ = self.mpv.set_property("demuxer-readahead-secs", 45.0_f64);
            let _ = self.mpv.set_property("cache-secs", 45.0_f64);
            let _ = self.mpv.set_property("stream-buffer-size", 2_097_152_i64);
            let _ = self.mpv.set_property("cache-pause-wait", 0.3_f64);
        } else if is_loopback {
            // Jam Mode B / Share local HTTP proxy: start immediately and keep deep read-ahead.
            let _ = self.mpv.set_property("stream-lavf-o", "");
            let _ = self.mpv.set_property("demuxer-readahead-secs", 30.0_f64);
            let _ = self.mpv.set_property("cache-secs", 30.0_f64);
            let _ = self.mpv.set_property("stream-buffer-size", 1_048_576_i64);
            let _ = self.mpv.set_property("cache-pause-wait", 0.2_f64);
        } else {
            let _ = self.mpv.set_property("stream-lavf-o", "");
            let _ = self.mpv.set_property("demuxer-readahead-secs", 30.0_f64);
            let _ = self.mpv.set_property("cache-secs", 30.0_f64);
            let _ = self.mpv.set_property("stream-buffer-size", 1_048_576_i64);
            let _ = self.mpv.set_property("cache-pause-wait", 0.2_f64);
        }

        self.mpv
            .set_property("hwdec", if req.hwdec { "auto-safe" } else { "no" })
            .map_err(|e| format!("hwdec set failed: {e:?}"))?;
        self.mpv
            .set_property("vid", if req.video_off { "no" } else { "auto" })
            .map_err(|e| format!("vid set failed: {e:?}"))?;
        if let Some(ua) = req.http_user_agent.as_deref().filter(|u| !u.is_empty()) {
            let _ = self.mpv.set_property("user-agent", ua);
        }
        if !req.http_header_fields.is_empty() {
            let joined = req.http_header_fields.join(",");
            let _ = self.mpv.set_property("http-header-fields", joined.as_str());
        } else {
            let _ = self.mpv.set_property("http-header-fields", "");
        }
        let start_arg = if req.start_pos > 0.05 {
            format!("start=+{:.3}", req.start_pos)
        } else {
            String::new()
        };
        let _ = self.mpv.set_property("pause", req.start_paused);
        let _ = self.mpv.set_property("speed", req.speed.clamp(0.25, 4.0));
        let _ = self.mpv.set_property(
            "volume",
            if req.muted {
                0.0
            } else {
                req.volume_percent as f64
            },
        );
        let _ = self.mpv.set_property("mute", req.muted);

        if start_arg.is_empty() {
            self.mpv
                .command("loadfile", &[&req.source, "replace"])
                .map_err(|e| format!("loadfile failed: {e:?}"))?;
        } else {
            self.mpv
                .command("loadfile", &[&req.source, "replace", "-1", &start_arg])
                .map_err(|e| format!("loadfile with options failed: {e:?}"))?;
        }

        if let Some(id) = req.audio_track_index {
            let _ = self.mpv.set_property("aid", id);
        }
        if let Some(ext_a) = req.external_audio.as_deref() {
            let _ = self.mpv.command("audio-add", &[ext_a, "select"]);
        }
        if let Some(sid) = req.sub_track_index {
            let _ = self.mpv.set_property("sid", sid);
        }
        if let Some(ext_s) = req.external_sub.as_deref() {
            let _ = self.mpv.command("sub-add", &[ext_s, "select"]);
        }
        Ok(())
    }

    fn stop(&mut self) {
        let _ = self.mpv.command("stop", &[]);
        self.paused = true;
        self.idle = true;
        self.buffering = false;
        self.buffered_s = 0.0;
        self.position_s = 0.0;
        self.duration_s = 0.0;
        self.dims = (0, 0);
        self.audio_tracks.clear();
        self.sub_tracks.clear();
        self.video_tracks.clear();
    }

    fn play(&mut self) -> Result<(), String> {
        self.mpv
            .set_property("pause", false)
            .map_err(|e| format!("mpv play failed: {e:?}"))?;
        self.paused = false;
        Ok(())
    }

    fn pause(&mut self) -> Result<(), String> {
        self.mpv
            .set_property("pause", true)
            .map_err(|e| format!("mpv pause failed: {e:?}"))?;
        self.paused = true;
        Ok(())
    }

    fn seek_exact(&mut self, seconds: f64) -> Result<(), String> {
        let sec = seconds.max(0.0);
        let arg = format!("{sec:.3}");
        self.mpv
            .command("seek", &[&arg, "absolute+exact"])
            .map_err(|e| format!("mpv seek failed: {e:?}"))?;
        self.position_s = sec;
        Ok(())
    }

    fn step_frame(&mut self, forward: bool) -> Result<(), String> {
        self.paused = true;
        let cmd = if forward {
            "frame-step"
        } else {
            "frame-back-step"
        };
        self.mpv
            .command(cmd, &[])
            .map_err(|e| format!("mpv {cmd} failed: {e:?}"))
    }

    fn set_speed(&mut self, speed: f64) -> Result<(), String> {
        self.mpv
            .set_property("speed", speed.clamp(0.25, 4.0))
            .map_err(|e| format!("mpv speed failed: {e:?}"))
    }

    fn set_volume(&mut self, volume_percent: f32, muted: bool) -> Result<(), String> {
        self.mpv
            .set_property("mute", muted)
            .map_err(|e| format!("mpv mute failed: {e:?}"))?;
        self.mpv
            .set_property("volume", (volume_percent as f64).clamp(0.0, 200.0))
            .map_err(|e| format!("mpv volume failed: {e:?}"))
    }

    fn select_audio_track(&mut self, track_id: i64) -> Result<(), String> {
        self.mpv
            .set_property("aid", track_id)
            .map_err(|e| format!("mpv aid failed: {e:?}"))
    }

    fn select_video_track(&mut self, track_id: Option<i64>) -> Result<(), String> {
        let res = match track_id {
            Some(id) => self
                .mpv
                .set_property("vid", id)
                .map_err(|e| format!("mpv vid failed: {e:?}")),
            None => self
                .mpv
                .set_property("vid", "auto")
                .map_err(|e| format!("mpv vid=auto failed: {e:?}")),
        };
        if res.is_ok() {
            self.refresh_metadata();
        }
        res
    }

    fn load_external_audio(&mut self, path: &str) -> Result<(), String> {
        self.mpv
            .command("audio-add", &[path, "select"])
            .map_err(|e| format!("mpv audio-add failed: {e:?}"))
    }

    fn select_subtitle_track(&mut self, track_id: Option<i64>) -> Result<(), String> {
        match track_id {
            Some(id) => self
                .mpv
                .set_property("sid", id)
                .map_err(|e| format!("mpv sid failed: {e:?}")),
            None => self
                .mpv
                .set_property("sid", "no")
                .map_err(|e| format!("mpv sid=no failed: {e:?}")),
        }
    }

    fn load_external_subtitle(&mut self, path: &str) -> Result<(), String> {
        self.mpv
            .command("sub-add", &[path, "select"])
            .map_err(|e| format!("mpv sub-add failed: {e:?}"))
    }

    fn set_audio_filters(&mut self, cfg: &AudioEffectsConfig) -> Result<(), String> {
        let _ = self
            .mpv
            .set_property("audio-pitch-correction", cfg.pitch_correction);
        // Apply bidirectional A-V delay natively when negative or zero; positive also supported natively.
        let _ = self.mpv.set_property("audio-delay", cfg.audio_delay_secs);
        // Keep adelay in lavfi cleared if audio-delay handles exact offset without restarting filtergraph.
        let mut graph_cfg = cfg.clone();
        graph_cfg.audio_delay_secs = 0.0;
        let af = build_mpv_af_chain(&graph_cfg);
        if self.last_af.as_deref() != Some(af.as_str()) {
            self.mpv
                .set_property("af", af.as_str())
                .map_err(|e| format!("mpv af failed ({af}): {e:?}"))?;
            self.last_af = Some(af);
        }
        Ok(())
    }

    fn set_audio_delay(&mut self, delay_secs: f64) -> Result<(), String> {
        self.mpv
            .set_property("audio-delay", delay_secs)
            .map_err(|e| format!("mpv audio-delay failed: {e:?}"))
    }

    fn apply_subtitle_style(&mut self, cfg: &SubtitleRenderConfig) -> Result<(), String> {
        let _ = self.mpv.set_property("sub-visibility", cfg.visible);
        if let Some(id) = cfg.track_id {
            let _ = self.mpv.set_property("sid", id);
        }
        let _ = self.mpv.set_property("sub-delay", cfg.delay_secs);
        let _ = self
            .mpv
            .set_property("sub-speed", cfg.speed.clamp(0.25, 4.0));
        let _ = self
            .mpv
            .set_property("sub-scale", cfg.scale.clamp(0.4, 3.0) as f64);
        let [r, g, b] = cfg.color_rgb;
        let _ = self
            .mpv
            .set_property("sub-color", format!("#FF{r:02X}{g:02X}{b:02X}").as_str());
        let _ = self.mpv.set_property(
            "sub-back-color",
            if cfg.background {
                "#AA000000"
            } else {
                "#00000000"
            },
        );
        let _ = self
            .mpv
            .set_property("sub-border-size", if cfg.background { 1.5 } else { 2.8 });
        let align_x = match cfg.alignment {
            1 => "left",
            5 => "right",
            _ => "center",
        };
        let _ = self.mpv.set_property("sub-align-x", align_x);
        let _ = self.mpv.set_property(
            "sub-margin-y",
            (cfg.bottom_offset.round() as i64).clamp(0, 240),
        );
        Ok(())
    }

    fn apply_video_transform(&mut self, cfg: &VideoTransformConfig) -> Result<(), String> {
        if self.last_video_transform.as_ref() == Some(cfg) {
            return Ok(());
        }
        let _ = self
            .mpv
            .set_property("video-rotate", (cfg.rotate_deg % 360) as i64);
        let _ = self.mpv.set_property("deinterlace", cfg.deinterlace);
        let _ = self
            .mpv
            .set_property("brightness", (cfg.brightness * 100.0).round() as i64);
        let _ = self
            .mpv
            .set_property("contrast", ((cfg.contrast - 1.0) * 100.0).round() as i64);
        let _ = self.mpv.set_property(
            "saturation",
            ((cfg.saturation - 1.0) * 100.0).round() as i64,
        );
        let _ = self
            .mpv
            .set_property("gamma", ((cfg.gamma - 1.0) * 100.0).round() as i64);
        let mut vf_parts: Vec<&str> = Vec::new();
        if cfg.mirror {
            vf_parts.push("hflip");
        }
        if cfg.flip {
            vf_parts.push("vflip");
        }
        let vf = if vf_parts.is_empty() {
            String::new()
        } else {
            format!("lavfi=[{}]", vf_parts.join(","))
        };
        let _ = self.mpv.set_property("vf", vf.as_str());
        let hdr_policy = crate::hdr::resolve_hdr_policy(cfg.hdr_mode, cfg.display_hdr_capable);
        let _ = self
            .mpv
            .set_property("target-colorspace-hint", hdr_policy.target_colorspace_hint);
        let _ = self
            .mpv
            .set_property("tone-mapping", hdr_policy.tone_mapping);
        let _ = self
            .mpv
            .set_property("hdr-compute-peak", hdr_policy.hdr_compute_peak);
        let _ = self
            .mpv
            .set_property("gamut-mapping-mode", hdr_policy.gamut_mapping_mode);
        self.last_video_transform = Some(cfg.clone());
        Ok(())
    }

    fn position(&self) -> f64 {
        self.live_position()
    }

    fn duration(&self) -> f64 {
        self.duration_s
    }

    fn is_paused(&self) -> bool {
        self.paused
    }

    fn is_idle(&self) -> bool {
        self.idle
    }

    fn is_buffering(&self) -> bool {
        self.buffering
    }

    fn buffered_secs(&self) -> f64 {
        self.buffered_s
    }

    fn video_dimensions(&self) -> (u32, u32) {
        self.dims
    }

    fn audio_tracks(&self) -> Vec<TrackDescriptor> {
        self.audio_tracks.clone()
    }

    fn sub_tracks(&self) -> Vec<TrackDescriptor> {
        self.sub_tracks.clone()
    }

    fn video_tracks(&self) -> Vec<TrackDescriptor> {
        self.video_tracks.clone()
    }

    fn poll_events(&mut self) -> Vec<EngineEvent> {
        let mut out = Vec::new();
        while let Some(ev_res) = self.mpv.wait_event(0.0) {
            match ev_res {
                Ok(Event::FileLoaded) => {
                    self.loaded_once = true;
                    self.idle = false;
                    self.refresh_metadata();
                    out.push(EngineEvent::FileLoaded {
                        duration: self.duration_s,
                        width: self.dims.0,
                        height: self.dims.1,
                        fps: self.fps,
                        audio_tracks: self.audio_tracks.clone(),
                        sub_tracks: self.sub_tracks.clone(),
                    });
                }
                Ok(Event::VideoReconfig) | Ok(Event::AudioReconfig) => {
                    self.refresh_metadata();
                    if self.loaded_once {
                        out.push(EngineEvent::TracksChanged {
                            audio_tracks: self.audio_tracks.clone(),
                            sub_tracks: self.sub_tracks.clone(),
                        });
                    }
                }
                Ok(Event::Seek) | Ok(Event::PlaybackRestart) => {
                    self.position_s = self.live_position();
                    out.push(EngineEvent::SeekCompleted);
                }
                Ok(Event::EndFile(reason)) => {
                    self.paused = true;
                    let error = if reason == libmpv2::mpv_end_file_reason::Error {
                        Some("Playback error in libmpv".into())
                    } else {
                        None
                    };
                    out.push(EngineEvent::EndOfFile { error });
                }
                Ok(_) => {}
                Err(_) => break,
            }
        }
        // Keep position/pause/cache state fresh while active.
        if self.loaded_once {
            self.position_s = self.live_position();
            self.paused = self
                .mpv
                .get_property::<bool>("pause")
                .unwrap_or(self.paused);
            self.idle = self
                .mpv
                .get_property::<bool>("idle-active")
                .unwrap_or(self.idle);
            if !self.idle {
                self.buffering = self
                    .mpv
                    .get_property::<bool>("paused-for-cache")
                    .unwrap_or(false);
                self.buffered_s = self
                    .mpv
                    .get_property::<f64>("demuxer-cache-duration")
                    .unwrap_or(0.0)
                    .max(0.0);
            } else {
                self.buffering = false;
                self.buffered_s = 0.0;
            }
        }
        out
    }
}
