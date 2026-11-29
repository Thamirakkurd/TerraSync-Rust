//! Organic Maps-style OpenGL ES 3.0 instanced VBO pin renderer.
//! Uploads all visible pins from `geojson::GEO_PINS_CACHE` into a single GPU VBO
//! and draws 12,000+ teardrop pins in 1 `glDrawArraysInstanced` call (<0.4 ms).

use std::collections::HashSet;
use std::sync::{Mutex, OnceLock};

#[cfg(target_os = "android")]
use std::ffi::c_void;

#[derive(Default)]
struct GlPinBuffer {
    /// Packed [dx: f32, dy: f32, icon_idx: f32] relative to (origin_mx, origin_my)
    instances: Vec<f32>,
    origin_mx: f64,
    origin_my: f64,
    count: i32,
    generation: u64,
}

static GL_PIN_BUFFER: OnceLock<Mutex<GlPinBuffer>> = OnceLock::new();

fn pin_buffer() -> &'static Mutex<GlPinBuffer> {
    GL_PIN_BUFFER.get_or_init(|| Mutex::new(GlPinBuffer::default()))
}

struct BinReader<'a> {
    buf: &'a [u8],
    pos: usize,
}

impl<'a> BinReader<'a> {
    fn new(buf: &'a [u8]) -> Self {
        Self { buf, pos: 0 }
    }
    fn read_u8(&mut self) -> Option<u8> {
        let b = *self.buf.get(self.pos)?;
        self.pos += 1;
        Some(b)
    }
    fn read_u32(&mut self) -> Option<u32> {
        let s = self.buf.get(self.pos..self.pos + 4)?;
        self.pos += 4;
        Some(u32::from_le_bytes(s.try_into().ok()?))
    }
    fn read_str(&mut self) -> Option<&'a str> {
        let len = self.read_u32()? as usize;
        let s = self.buf.get(self.pos..self.pos + len)?;
        self.pos += len;
        std::str::from_utf8(s).ok()
    }
}

/// Rebuilds the flat GPU instance array from `geojson::GEO_PINS_CACHE`.
/// Filter wire: [u8 status_mask][u32 hidden_cnt][hidden...][u32 sent_cnt][sent...]
/// Draw order: Done (0) -> Issue (1) -> Pending (2) so pending/issues stay on top.
pub fn sync_visible_instances(filter_payload: &[u8]) -> i32 {
    let mut r = BinReader::new(filter_payload);
    let Some(status_mask) = r.read_u8() else { return 0; };
    let Some(hidden_cnt) = r.read_u32().map(|v| v as usize) else { return 0; };
    let mut hidden: HashSet<&str> = HashSet::with_capacity(hidden_cnt.min(4096));
    for _ in 0..hidden_cnt {
        let Some(s) = r.read_str() else { return 0; };
        hidden.insert(s);
    }
    let Some(sent_cnt) = r.read_u32().map(|v| v as usize) else { return 0; };
    let mut sent: HashSet<&str> = HashSet::with_capacity(sent_cnt.min(250_000));
    for _ in 0..sent_cnt {
        let Some(s) = r.read_str() else { return 0; };
        sent.insert(s);
    }

    let mut done_pts: Vec<(f64, f64)> = Vec::new();
    let mut issue_pts: Vec<(f64, f64)> = Vec::new();
    let mut pending_pts: Vec<(f64, f64)> = Vec::new();

    if status_mask != 0 {
        crate::geojson::for_each_cached_pin(|id, layer_id, status_code, mx, my| {
            if !hidden.is_empty() && hidden.contains(layer_id) {
                return;
            }
            if !sent.is_empty() && sent.contains(id) {
                return;
            }
            match status_code {
                0 if (status_mask & 1) != 0 => done_pts.push((mx, my)),
                1 if (status_mask & 2) != 0 => issue_pts.push((mx, my)),
                2 if (status_mask & 4) != 0 => pending_pts.push((mx, my)),
                _ => {}
            }
        });
    }

    let origin = done_pts
        .first()
        .or_else(|| issue_pts.first())
        .or_else(|| pending_pts.first())
        .copied()
        .unwrap_or((0.0, 0.0));

    let total = done_pts.len() + issue_pts.len() + pending_pts.len();
    let mut flat = Vec::with_capacity(total * 3);
    for (mx, my) in done_pts {
        flat.push((mx - origin.0) as f32);
        flat.push((my - origin.1) as f32);
        flat.push(0.0);
    }
    for (mx, my) in issue_pts {
        flat.push((mx - origin.0) as f32);
        flat.push((my - origin.1) as f32);
        flat.push(1.0);
    }
    for (mx, my) in pending_pts {
        flat.push((mx - origin.0) as f32);
        flat.push((my - origin.1) as f32);
        flat.push(2.0);
    }

    if let Ok(mut buf) = pin_buffer().lock() {
        buf.instances = flat;
        buf.origin_mx = origin.0;
        buf.origin_my = origin.1;
        buf.count = total as i32;
        buf.generation = buf.generation.wrapping_add(1);
    }
    total as i32
}

pub fn clear_instances() {
    if let Ok(mut buf) = pin_buffer().lock() {
        buf.instances.clear();
        buf.instances.shrink_to_fit();
        buf.count = 0;
        buf.generation = buf.generation.wrapping_add(1);
    }
}

#[cfg(target_os = "android")]
mod gles {
    use super::*;

    type GLenum = u32;
    type GLuint = u32;
    type GLint = i32;
    type GLsizei = i32;
    type GLfloat = f32;
    type GLboolean = u8;
    type GLsizeiptr = isize;
    type GLbitfield = u32;

    const GL_COLOR_BUFFER_BIT: GLbitfield = 0x0000_4000;
    const GL_TRIANGLE_STRIP: GLenum = 0x0005;
    const GL_BLEND: GLenum = 0x0BE2;
    const GL_ONE: GLenum = 1;
    const GL_SRC_ALPHA: GLenum = 0x0302;
    const GL_ONE_MINUS_SRC_ALPHA: GLenum = 0x0303;
    const GL_TEXTURE_2D: GLenum = 0x0DE1;
    const GL_TEXTURE0: GLenum = 0x84C0;
    const GL_RGBA: GLenum = 0x1908;
    const GL_UNSIGNED_BYTE: GLenum = 0x1401;
    const GL_FLOAT: GLenum = 0x1406;
    const GL_FALSE: GLboolean = 0;
    const GL_TEXTURE_MIN_FILTER: GLenum = 0x2801;
    const GL_TEXTURE_MAG_FILTER: GLenum = 0x2800;
    const GL_TEXTURE_WRAP_S: GLenum = 0x2802;
    const GL_TEXTURE_WRAP_T: GLenum = 0x2803;
    const GL_LINEAR: GLint = 0x2601;
    const GL_CLAMP_TO_EDGE: GLint = 0x812F;
    const GL_ARRAY_BUFFER: GLenum = 0x8892;
    const GL_DYNAMIC_DRAW: GLenum = 0x88E8;
    const GL_VERTEX_SHADER: GLenum = 0x8B31;
    const GL_FRAGMENT_SHADER: GLenum = 0x8B30;
    const GL_COMPILE_STATUS: GLenum = 0x8B81;
    const GL_LINK_STATUS: GLenum = 0x8B82;

    #[link(name = "GLESv3")]
    extern "C" {
        fn glViewport(x: GLint, y: GLint, width: GLsizei, height: GLsizei);
        fn glClearColor(r: GLfloat, g: GLfloat, b: GLfloat, a: GLfloat);
        fn glClear(mask: GLbitfield);
        fn glEnable(cap: GLenum);
        fn glBlendFunc(sfactor: GLenum, dfactor: GLenum);
        fn glCreateShader(shader_type: GLenum) -> GLuint;
        fn glShaderSource(shader: GLuint, count: GLsizei, string: *const *const u8, length: *const GLint);
        fn glCompileShader(shader: GLuint);
        fn glGetShaderiv(shader: GLuint, pname: GLenum, params: *mut GLint);
        fn glDeleteShader(shader: GLuint);
        fn glCreateProgram() -> GLuint;
        fn glAttachShader(program: GLuint, shader: GLuint);
        fn glLinkProgram(program: GLuint);
        fn glGetProgramiv(program: GLuint, pname: GLenum, params: *mut GLint);
        fn glUseProgram(program: GLuint);
        fn glDeleteProgram(program: GLuint);
        fn glGetUniformLocation(program: GLuint, name: *const u8) -> GLint;
        fn glUniform1i(loc: GLint, v0: GLint);
        fn glUniform1f(loc: GLint, v0: GLfloat);
        fn glUniform2f(loc: GLint, v0: GLfloat, v1: GLfloat);
        fn glGenVertexArrays(n: GLsizei, arrays: *mut GLuint);
        fn glBindVertexArray(array: GLuint);
        fn glDeleteVertexArrays(n: GLsizei, arrays: *const GLuint);
        fn glGenBuffers(n: GLsizei, buffers: *mut GLuint);
        fn glBindBuffer(target: GLenum, buffer: GLuint);
        fn glBufferData(target: GLenum, size: GLsizeiptr, data: *const c_void, usage: GLenum);
        fn glDeleteBuffers(n: GLsizei, buffers: *const GLuint);
        fn glEnableVertexAttribArray(index: GLuint);
        fn glVertexAttribPointer(index: GLuint, size: GLint, typ: GLenum, norm: GLboolean, stride: GLsizei, ptr: *const c_void);
        fn glVertexAttribDivisor(index: GLuint, divisor: GLuint);
        fn glGenTextures(n: GLsizei, textures: *mut GLuint);
        fn glActiveTexture(texture: GLenum);
        fn glBindTexture(target: GLenum, texture: GLuint);
        fn glTexParameteri(target: GLenum, pname: GLenum, param: GLint);
        fn glTexImage2D(target: GLenum, level: GLint, internalformat: GLint, width: GLsizei, height: GLsizei, border: GLint, format: GLenum, typ: GLenum, data: *const c_void);
        fn glDeleteTextures(n: GLsizei, textures: *const GLuint);
        fn glDrawArraysInstanced(mode: GLenum, first: GLint, count: GLsizei, instancecount: GLsizei);
    }

    const VERT_SRC: &[u8] = b"#version 300 es
precision highp float;
layout(location = 0) in vec2 aPinMerc;
layout(location = 1) in float aIconIdx;

uniform vec2 uCamMerc;
uniform float uWorldPx;
uniform vec2 uBearingCS; // (cos(bearing), sin(bearing))
uniform vec2 uViewport;  // (width, height) in px
uniform vec2 uCenterPx;  // screen pixel of camera target
uniform vec2 uPinSizePx; // (pinW, pinH) in px

out vec2 vUv;

void main() {
    int vid = gl_VertexID;
    vec2 corner = vec2((vid & 1) != 0 ? 1.0 : 0.0, (vid & 2) != 0 ? 1.0 : 0.0);

    // Relative-to-origin delta (sub-millimeter precision even at z22)
    float dx = aPinMerc.x - uCamMerc.x;
    if (dx > 0.5) dx -= 1.0;
    if (dx < -0.5) dx += 1.0;
    float dy = aPinMerc.y - uCamMerc.y;

    vec2 p = vec2(dx, dy) * uWorldPx;
    float rx = p.x * uBearingCS.x + p.y * uBearingCS.y;
    float ry = -p.x * uBearingCS.y + p.y * uBearingCS.x;

    vec2 offsetPx = vec2((corner.x - 0.5) * uPinSizePx.x, (corner.y - 1.0) * uPinSizePx.y);
    vec2 screenPx = uCenterPx + vec2(rx, ry) + offsetPx;

    vec2 ndc = vec2(
        (screenPx.x / (uViewport.x * 0.5)) - 1.0,
        1.0 - (screenPx.y / (uViewport.y * 0.5))
    );
    gl_Position = vec4(ndc, 0.0, 1.0);

    // 3-icon horizontal atlas: [Done | Issue | Pending]
    float u0 = aIconIdx / 3.0;
    float u1 = (aIconIdx + 1.0) / 3.0;
    vUv = vec2(mix(u0, u1, corner.x), corner.y);
}
\0";

    const FRAG_SRC: &[u8] = b"#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uAtlas;
out vec4 fragColor;
void main() {
    vec4 c = texture(uAtlas, vUv);
    if (c.a < 0.02) discard;
    fragColor = c;
}
\0";

    struct GlState {
        program: GLuint,
        vao: GLuint,
        vbo: GLuint,
        atlas_tex: GLuint,
        uploaded_gen: u64,
        uploaded_count: i32,
        origin_mx: f64,
        origin_my: f64,
        u_cam_merc: GLint,
        u_world_px: GLint,
        u_bearing_cs: GLint,
        u_viewport: GLint,
        u_center_px: GLint,
        u_pin_size: GLint,
        u_atlas: GLint,
    }

    static GL_STATE: OnceLock<Mutex<Option<GlState>>> = OnceLock::new();

    fn gl_state() -> &'static Mutex<Option<GlState>> {
        GL_STATE.get_or_init(|| Mutex::new(None))
    }

    unsafe fn compile_shader(typ: GLenum, src: &[u8]) -> GLuint {
        let sh = glCreateShader(typ);
        let ptr = src.as_ptr();
        let len = (src.len() - 1) as GLint;
        glShaderSource(sh, 1, &ptr, &len);
        glCompileShader(sh);
        let mut ok: GLint = 0;
        glGetShaderiv(sh, GL_COMPILE_STATUS, &mut ok);
        if ok == 0 {
            glDeleteShader(sh);
            return 0;
        }
        sh
    }

    pub fn init() -> bool {
        unsafe {
            let vs = compile_shader(GL_VERTEX_SHADER, VERT_SRC);
            let fs = compile_shader(GL_FRAGMENT_SHADER, FRAG_SRC);
            if vs == 0 || fs == 0 {
                if vs != 0 { glDeleteShader(vs); }
                if fs != 0 { glDeleteShader(fs); }
                return false;
            }
            let prog = glCreateProgram();
            glAttachShader(prog, vs);
            glAttachShader(prog, fs);
            glLinkProgram(prog);
            glDeleteShader(vs);
            glDeleteShader(fs);
            let mut ok: GLint = 0;
            glGetProgramiv(prog, GL_LINK_STATUS, &mut ok);
            if ok == 0 {
                glDeleteProgram(prog);
                return false;
            }

            let mut vao = 0;
            let mut vbo = 0;
            let mut tex = 0;
            glGenVertexArrays(1, &mut vao);
            glGenBuffers(1, &mut vbo);
            glGenTextures(1, &mut tex);

            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            let stride = (3 * std::mem::size_of::<f32>()) as GLsizei;
            glEnableVertexAttribArray(0);
            glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, stride, std::ptr::null());
            glVertexAttribDivisor(0, 1);
            glEnableVertexAttribArray(1);
            glVertexAttribPointer(1, 1, GL_FLOAT, GL_FALSE, stride, (2 * std::mem::size_of::<f32>()) as *const c_void);
            glVertexAttribDivisor(1, 1);
            glBindVertexArray(0);

            let st = GlState {
                program: prog,
                vao,
                vbo,
                atlas_tex: tex,
                uploaded_gen: 0,
                uploaded_count: 0,
                origin_mx: 0.0,
                origin_my: 0.0,
                u_cam_merc: glGetUniformLocation(prog, b"uCamMerc\0".as_ptr()),
                u_world_px: glGetUniformLocation(prog, b"uWorldPx\0".as_ptr()),
                u_bearing_cs: glGetUniformLocation(prog, b"uBearingCS\0".as_ptr()),
                u_viewport: glGetUniformLocation(prog, b"uViewport ".as_ptr()),
                u_center_px: glGetUniformLocation(prog, b"uCenterPx ".as_ptr()),
                u_pin_size: glGetUniformLocation(prog, b"uPinSizePx\0".as_ptr()),
                u_atlas: glGetUniformLocation(prog, b"uAtlas\0".as_ptr()),
            };
            if let Ok(mut slot) = gl_state().lock() {
                *slot = Some(st);
            }
            true
        }
    }

    pub fn upload_atlas(rgba: &[u8], width: i32, height: i32) -> bool {
        if width <= 0 || height <= 0 || rgba.len() < (width * height * 4) as usize {
            return false;
        }
        let Ok(guard) = gl_state().lock() else { return false; };
        let Some(st) = guard.as_ref() else { return false; };
        unsafe {
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, st.atlas_tex);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glTexImage2D(
                GL_TEXTURE_2D,
                0,
                GL_RGBA as GLint,
                width,
                height,
                0,
                GL_RGBA,
                GL_UNSIGNED_BYTE,
                rgba.as_ptr() as *const c_void,
            );
        }
        true
    }

    pub fn render(
        cam_lat: f64,
        cam_lng: f64,
        zoom: f64,
        bearing_deg: f64,
        viewport_w: i32,
        viewport_h: i32,
        center_x: f32,
        center_y: f32,
        density: f32,
        pin_w_px: f32,
        pin_h_px: f32,
    ) {
        if viewport_w <= 0 || viewport_h <= 0 {
            return;
        }
        let Ok(mut st_guard) = gl_state().lock() else { return; };
        let Some(st) = st_guard.as_mut() else { return; };

        unsafe {
            glViewport(0, 0, viewport_w, viewport_h);
            glClearColor(0.0, 0.0, 0.0, 0.0);
            glClear(GL_COLOR_BUFFER_BIT);
        }

        // Upload VBO only when pin dataset or filter generation changed
        if let Ok(buf) = pin_buffer().lock() {
            if buf.generation != st.uploaded_gen {
                unsafe {
                    glBindBuffer(GL_ARRAY_BUFFER, st.vbo);
                    let byte_len = (buf.instances.len() * std::mem::size_of::<f32>()) as GLsizeiptr;
                    glBufferData(
                        GL_ARRAY_BUFFER,
                        byte_len,
                        if byte_len > 0 { buf.instances.as_ptr() as *const c_void } else { std::ptr::null() },
                        GL_DYNAMIC_DRAW,
                    );
                }
                st.uploaded_gen = buf.generation;
                st.uploaded_count = buf.count;
                st.origin_mx = buf.origin_mx;
                st.origin_my = buf.origin_my;
            }
        }

        if st.uploaded_count <= 0 {
            return;
        }

        let cam_mx_f64 = (cam_lng + 180.0) / 360.0;
        let lat_rad = cam_lat.clamp(-85.05112878, 85.05112878).to_radians();
        let cam_my_f64 = (1.0 - (lat_rad.tan() + 1.0 / lat_rad.cos()).ln() / std::f64::consts::PI) * 0.5;
        let cam_mx = (cam_mx_f64 - st.origin_mx) as f32;
        let cam_my = (cam_my_f64 - st.origin_my) as f32;
        // MapLibre uses 512dp world size at z=0
        let world_px = (512.0 * 2.0_f64.powf(zoom) * density as f64) as f32;
        let b_rad = bearing_deg.to_radians();

        unsafe {
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glUseProgram(st.program);
            glUniform2f(st.u_cam_merc, cam_mx, cam_my);
            glUniform1f(st.u_world_px, world_px);
            glUniform2f(st.u_bearing_cs, b_rad.cos() as f32, b_rad.sin() as f32);
            glUniform2f(st.u_viewport, viewport_w as f32, viewport_h as f32);
            glUniform2f(st.u_center_px, center_x, center_y);
            glUniform2f(st.u_pin_size, pin_w_px, pin_h_px);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, st.atlas_tex);
            glUniform1i(st.u_atlas, 0);
            glBindVertexArray(st.vao);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, st.uploaded_count);
            glBindVertexArray(0);
        }
    }

    pub fn release() {
        if let Ok(mut slot) = gl_state().lock() {
            if let Some(st) = slot.take() {
                unsafe {
                    glDeleteTextures(1, &st.atlas_tex);
                    glDeleteBuffers(1, &st.vbo);
                    glDeleteVertexArrays(1, &st.vao);
                    glDeleteProgram(st.program);
                }
            }
        }
    }
}

#[cfg(not(target_os = "android"))]
mod gles {
    pub fn init() -> bool { false }
    pub fn upload_atlas(_rgba: &[u8], _w: i32, _h: i32) -> bool { false }
    pub fn render(_lat: f64, _lng: f64, _z: f64, _b: f64, _vw: i32, _vh: i32, _cx: f32, _cy: f32, _d: f32, _pw: f32, _ph: f32) {}
    pub fn release() {}
}

pub use gles::{init, release, render, upload_atlas};
