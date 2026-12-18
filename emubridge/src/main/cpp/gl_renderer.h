// GLES 3.0 presenter: owns the FBO the core renders into (hardware path), a texture for
// software frames, and a tiny shader that scales the image to the screen with the right
// aspect ratio. All calls on the emulation thread with the EGL context current.
#pragma once

#include <GLES3/gl3.h>

#include <cstdint>
#include <vector>

#include "libretro/libretro.h"

namespace n64 {

class GlRenderer {
public:
    enum class Source { None, Hardware, Software };

    bool init();
    void destroy();

    // Hardware target sized for the core's max geometry. Re-creates when it must grow.
    bool ensureHwTarget(unsigned width, unsigned height);
    GLuint hwFramebuffer() const { return hwFbo_; }

    // Software frame upload (valid pixel formats: XRGB8888, RGB565).
    void uploadSoftware(const void* data, unsigned w, unsigned h, size_t pitch, retro_pixel_format fmt);
    void markHardwareFrame(unsigned w, unsigned h);

    // Screen filter applied when presenting (never in readback/thumbnails).
    enum class Filter { None = 0, Scanlines = 1, Crt = 2 };

    // Draws the latest frame into the default framebuffer (surfaceW x surfaceH), letterboxed.
    void present(int surfaceW, int surfaceH, float aspectRatio, Filter filter = Filter::None);

    // Latest frame as ARGB_8888 (top row first). False if no frame yet.
    bool readback(std::vector<uint32_t>& argb, unsigned& w, unsigned& h);

    bool hasFrame() const { return source_ != Source::None; }

private:
    bool buildProgram();

    GLuint program_ = 0, vao_ = 0, vbo_ = 0;
    GLint uUvRect_ = -1, uSwizzle_ = -1, uTex_ = -1, uFilter_ = -1, uLines_ = -1;

    GLuint hwFbo_ = 0, hwColor_ = 0, hwDepth_ = 0;
    unsigned hwTexW_ = 0, hwTexH_ = 0;

    GLuint swTex_ = 0;
    unsigned swTexW_ = 0, swTexH_ = 0;
    retro_pixel_format swFormat_ = RETRO_PIXEL_FORMAT_XRGB8888;
    std::vector<uint32_t> swArgb_;  // CPU copy for readback

    Source source_ = Source::None;
    unsigned frameW_ = 0, frameH_ = 0;
};

}  // namespace n64
