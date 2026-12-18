#include "gl_renderer.h"

#include <algorithm>
#include <cstring>

#include "log.h"

namespace n64 {

namespace {
const char* kVs = R"(#version 300 es
layout(location = 0) in vec2 aPos;
uniform vec4 uUvRect;   // xy = origin, zw = size (negative h flips)
out vec2 vUv;
void main() {
    vUv = uUvRect.xy + (aPos * 0.5 + 0.5) * uUvRect.zw;
    gl_Position = vec4(aPos, 0.0, 1.0);
})";

// highp: the scanline phase needs ~240 distinct lines across the picture.
const char* kFs = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform int uSwizzle;   // 1 = memory is B,G,R,X (libretro XRGB8888 on little-endian)
uniform int uFilter;    // 0 = none, 1 = scanlines, 2 = CRT (scanlines + aperture grille + vignette)
uniform vec4 uUvRect;   // same rect as the vertex shader: maps vUv back to 0..1 picture space
uniform float uLines;   // the console's visible lines (240), whatever the internal resolution
out vec4 oColor;
void main() {
    vec4 t = texture(uTex, vUv);
    vec3 c = uSwizzle == 1 ? t.bgr : t.rgb;
    if (uFilter > 0) {
        vec2 p = (vUv - uUvRect.xy) / uUvRect.zw;            // 0..1 inside the picture
        float d = abs(fract(p.y * uLines) - 0.5) * 2.0;    // 0 = centre of a line, 1 = gap
        float beam = 1.0 - 0.40 * smoothstep(0.45, 1.0, d);
        c *= beam * 1.12;                                    // dark gaps, slightly brighter lines
        if (uFilter == 2) {
            int col = int(mod(gl_FragCoord.x, 3.0));         // RGB aperture grille
            vec3 mask = col == 0 ? vec3(1.0, 0.82, 0.82) : (col == 1 ? vec3(0.82, 1.0, 0.82) : vec3(0.82, 0.82, 1.0));
            c *= mask * 1.12;
            vec2 dv = p - 0.5;                               // soft corners
            c *= clamp(1.0 - dot(dv, dv) * 0.55, 0.0, 1.0);
        }
    }
    oColor = vec4(clamp(c, 0.0, 1.0), 1.0);
})";

GLuint compile(GLenum type, const char* src) {
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, nullptr);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetShaderInfoLog(s, sizeof(log), nullptr, log);
        LOGE("shader compile failed: %s", log);
        glDeleteShader(s);
        return 0;
    }
    return s;
}

unsigned roundUp(unsigned v, unsigned m) { return (v + m - 1) / m * m; }
}  // namespace

bool GlRenderer::init() { return buildProgram(); }

bool GlRenderer::buildProgram() {
    GLuint vs = compile(GL_VERTEX_SHADER, kVs);
    GLuint fs = compile(GL_FRAGMENT_SHADER, kFs);
    if (!vs || !fs) return false;
    program_ = glCreateProgram();
    glAttachShader(program_, vs);
    glAttachShader(program_, fs);
    glLinkProgram(program_);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint ok = 0;
    glGetProgramiv(program_, GL_LINK_STATUS, &ok);
    if (!ok) {
        LOGE("program link failed");
        return false;
    }
    uUvRect_ = glGetUniformLocation(program_, "uUvRect");
    uSwizzle_ = glGetUniformLocation(program_, "uSwizzle");
    uTex_ = glGetUniformLocation(program_, "uTex");
    uFilter_ = glGetUniformLocation(program_, "uFilter");
    uLines_ = glGetUniformLocation(program_, "uLines");

    const float quad[] = {-1.f, -1.f, 1.f, -1.f, -1.f, 1.f, 1.f, 1.f};
    glGenVertexArrays(1, &vao_);
    glGenBuffers(1, &vbo_);
    glBindVertexArray(vao_);
    glBindBuffer(GL_ARRAY_BUFFER, vbo_);
    glBufferData(GL_ARRAY_BUFFER, sizeof(quad), quad, GL_STATIC_DRAW);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, nullptr);
    glBindVertexArray(0);
    glBindBuffer(GL_ARRAY_BUFFER, 0);
    return true;
}

void GlRenderer::destroy() {
    if (hwFbo_) glDeleteFramebuffers(1, &hwFbo_);
    if (hwColor_) glDeleteTextures(1, &hwColor_);
    if (hwDepth_) glDeleteRenderbuffers(1, &hwDepth_);
    if (swTex_) glDeleteTextures(1, &swTex_);
    if (vbo_) glDeleteBuffers(1, &vbo_);
    if (vao_) glDeleteVertexArrays(1, &vao_);
    if (program_) glDeleteProgram(program_);
    *this = GlRenderer();
}

bool GlRenderer::ensureHwTarget(unsigned width, unsigned height) {
    width = std::max(width, 320u);
    height = std::max(height, 240u);
    if (hwFbo_ && width <= hwTexW_ && height <= hwTexH_) return true;
    if (hwFbo_) glDeleteFramebuffers(1, &hwFbo_);
    if (hwColor_) glDeleteTextures(1, &hwColor_);
    if (hwDepth_) glDeleteRenderbuffers(1, &hwDepth_);
    hwTexW_ = roundUp(width, 16);
    hwTexH_ = roundUp(height, 16);

    glGenTextures(1, &hwColor_);
    glBindTexture(GL_TEXTURE_2D, hwColor_);
    glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, hwTexW_, hwTexH_);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

    glGenRenderbuffers(1, &hwDepth_);
    glBindRenderbuffer(GL_RENDERBUFFER, hwDepth_);
    glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, hwTexW_, hwTexH_);

    glGenFramebuffers(1, &hwFbo_);
    glBindFramebuffer(GL_FRAMEBUFFER, hwFbo_);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, hwColor_, 0);
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, hwDepth_);
    GLenum status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    glClearColor(0, 0, 0, 1);
    glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_STENCIL_BUFFER_BIT);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glBindTexture(GL_TEXTURE_2D, 0);
    glBindRenderbuffer(GL_RENDERBUFFER, 0);
    if (status != GL_FRAMEBUFFER_COMPLETE) {
        LOGE("hw FBO incomplete: 0x%x", status);
        return false;
    }
    LOGI("hw render target %ux%u", hwTexW_, hwTexH_);
    return true;
}

void GlRenderer::markHardwareFrame(unsigned w, unsigned h) {
    source_ = Source::Hardware;
    frameW_ = std::min(w, hwTexW_);
    frameH_ = std::min(h, hwTexH_);
}

void GlRenderer::uploadSoftware(const void* data, unsigned w, unsigned h, size_t pitch, retro_pixel_format fmt) {
    if (!swTex_ || w > swTexW_ || h > swTexH_ || fmt != swFormat_) {
        if (swTex_) glDeleteTextures(1, &swTex_);
        swTexW_ = roundUp(std::max(w, swTexW_), 16);
        swTexH_ = roundUp(std::max(h, swTexH_), 16);
        swFormat_ = fmt;
        glGenTextures(1, &swTex_);
        glBindTexture(GL_TEXTURE_2D, swTex_);
        glTexStorage2D(GL_TEXTURE_2D, 1, fmt == RETRO_PIXEL_FORMAT_RGB565 ? GL_RGB565 : GL_RGBA8, swTexW_, swTexH_);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }
    const unsigned bpp = fmt == RETRO_PIXEL_FORMAT_RGB565 ? 2 : 4;
    glBindTexture(GL_TEXTURE_2D, swTex_);
    glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);  // upload from client memory, not a core PBO
    glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
    glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
    glPixelStorei(GL_UNPACK_ALIGNMENT, bpp == 2 ? 2 : 4);
    glPixelStorei(GL_UNPACK_ROW_LENGTH, static_cast<GLint>(pitch / bpp));
    if (bpp == 2)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, GL_RGB, GL_UNSIGNED_SHORT_5_6_5, data);
    else
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, data);
    glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
    glBindTexture(GL_TEXTURE_2D, 0);

    // CPU copy (ARGB) for screenshots / tests / save-state thumbnails.
    swArgb_.resize(size_t(w) * h);
    for (unsigned y = 0; y < h; ++y) {
        const uint8_t* row = static_cast<const uint8_t*>(data) + y * pitch;
        for (unsigned x = 0; x < w; ++x) {
            uint32_t argb;
            if (bpp == 4) {
                uint32_t px;
                std::memcpy(&px, row + x * 4, 4);
                argb = 0xFF000000u | (px & 0x00FFFFFFu);
            } else {
                uint16_t px;
                std::memcpy(&px, row + x * 2, 2);
                uint32_t r = (px >> 11) & 0x1F, g = (px >> 5) & 0x3F, b = px & 0x1F;
                argb = 0xFF000000u | ((r << 3 | r >> 2) << 16) | ((g << 2 | g >> 4) << 8) | (b << 3 | b >> 2);
            }
            swArgb_[size_t(y) * w + x] = argb;
        }
    }
    source_ = Source::Software;
    frameW_ = w;
    frameH_ = h;
}

void GlRenderer::present(int surfaceW, int surfaceH, float aspectRatio, Filter filter) {
    // Reset any state the core may have left behind.
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_STENCIL_TEST);
    glDisable(GL_BLEND);
    glDisable(GL_SCISSOR_TEST);
    glDisable(GL_CULL_FACE);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    glViewport(0, 0, surfaceW, surfaceH);
    glClearColor(0.f, 0.f, 0.f, 1.f);
    glClear(GL_COLOR_BUFFER_BIT);
    if (source_ == Source::None || frameW_ == 0 || frameH_ == 0) return;

    float aspect = aspectRatio > 0.f ? aspectRatio : float(frameW_) / float(frameH_);
    int vw = surfaceW, vh = int(surfaceW / aspect);
    if (vh > surfaceH) {
        vh = surfaceH;
        vw = int(surfaceH * aspect);
    }
    glViewport((surfaceW - vw) / 2, (surfaceH - vh) / 2, vw, vh);

    glUseProgram(program_);
    glBindVertexArray(vao_);
    glActiveTexture(GL_TEXTURE0);
    glBindSampler(0, 0);
    glUniform1i(uTex_, 0);
    // Scanlines only make sense when each console line covers >= 2 screen pixels.
    Filter f = (vh >= 480) ? filter : Filter::None;
    glUniform1i(uFilter_, static_cast<int>(f));
    glUniform1f(uLines_, 240.f);
    if (source_ == Source::Hardware) {
        // Core renders bottom-left origin -> no flip.
        glBindTexture(GL_TEXTURE_2D, hwColor_);
        glUniform4f(uUvRect_, 0.f, 0.f, float(frameW_) / hwTexW_, float(frameH_) / hwTexH_);
        glUniform1i(uSwizzle_, 0);
    } else {
        // Software frames are top-left origin -> flip vertically.
        glBindTexture(GL_TEXTURE_2D, swTex_);
        float th = float(frameH_) / swTexH_;
        glUniform4f(uUvRect_, 0.f, th, float(frameW_) / swTexW_, -th);
        glUniform1i(uSwizzle_, swFormat_ == RETRO_PIXEL_FORMAT_XRGB8888 ? 1 : 0);
    }
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindTexture(GL_TEXTURE_2D, 0);
    glBindVertexArray(0);
    glUseProgram(0);
}

bool GlRenderer::readback(std::vector<uint32_t>& argb, unsigned& w, unsigned& h) {
    if (source_ == Source::None) return false;
    w = frameW_;
    h = frameH_;
    if (source_ == Source::Software) {
        argb = swArgb_;
        return true;
    }
    std::vector<uint8_t> rgba(size_t(w) * h * 4);
    glBindFramebuffer(GL_READ_FRAMEBUFFER, hwFbo_);
    glReadBuffer(GL_COLOR_ATTACHMENT0);
    // GLideN64 (CopyColorToRDRAM) uses pixel-pack buffers and row lengths: reset all of it,
    // otherwise glReadPixels would write into its PBO instead of our memory.
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    glPixelStorei(GL_PACK_ROW_LENGTH, 0);
    glPixelStorei(GL_PACK_SKIP_ROWS, 0);
    glPixelStorei(GL_PACK_SKIP_PIXELS, 0);
    glPixelStorei(GL_PACK_ALIGNMENT, 4);
    glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, rgba.data());
    glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
    argb.resize(size_t(w) * h);
    for (unsigned y = 0; y < h; ++y) {  // GL rows are bottom-up
        const uint8_t* src = &rgba[size_t(h - 1 - y) * w * 4];
        for (unsigned x = 0; x < w; ++x) {
            const uint8_t* p = src + x * 4;
            argb[size_t(y) * w + x] = 0xFF000000u | (uint32_t(p[0]) << 16) | (uint32_t(p[1]) << 8) | p[2];
        }
    }
    return true;
}

}  // namespace n64
