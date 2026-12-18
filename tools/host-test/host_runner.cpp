// Desktop smoke test for the libretro host (no Android, no GPU).
// Boots a ROM through the SAME LibretroHost code the app uses, with the
// software (angrylion) renderer, then reports video/audio stats and writes
// the last frame as a PPM screenshot.
//
//   host_runner <core.so> <rom.n64> <frames> <out.ppm>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iterator>
#include <string>
#include <vector>

#include "libretro_host.h"

using namespace n64;

struct CpuVideo : VideoFrontend {
    std::vector<uint32_t> last;
    unsigned w = 0, h = 0;
    bool acceptHwRender(retro_hw_render_callback&) override { return false; }
    void onFrame(const void* data, unsigned fw, unsigned fh, size_t pitch) override {
        if (!data || data == RETRO_HW_FRAME_BUFFER_VALID) return;
        w = fw; h = fh;
        last.resize(size_t(w) * h);
        for (unsigned y = 0; y < h; ++y)
            std::memcpy(&last[size_t(y) * w], static_cast<const uint8_t*>(data) + y * pitch, w * 4);
    }
};

int main(int argc, char** argv) {
    if (argc < 5) { std::fprintf(stderr, "usage: %s core.so rom frames out.ppm\n", argv[0]); return 2; }
    std::ifstream f(argv[2], std::ios::binary);
    std::vector<uint8_t> rom((std::istreambuf_iterator<char>(f)), {});
    int frames = std::atoi(argv[3]);

    auto& host = LibretroHost::instance();
    CpuVideo video;
    host.setDirectories("/tmp/n64sys", "/tmp/n64save");
    host.setVideoFrontend(&video);
    std::string err;
    if (!host.open(argv[1], &err)) { std::fprintf(stderr, "open: %s\n", err.c_str()); return 1; }
    // Software path so it runs without a GPU.
    host.options().set("mupen64plus-rdp-plugin", "angrylion");
    host.options().set("mupen64plus-rsp-plugin", "cxd4");
    host.options().set("mupen64plus-cpucore", "cached_interpreter");
    host.options().set("mupen64plus-angrylion-multithread", "1");
    if (!host.loadGame(rom, "", &err)) { std::fprintf(stderr, "load: %s\n", err.c_str()); return 1; }
    // Optional: DEN64_CHEAT="<code>" exercises the cheat path (parser + per-VI application).
    if (const char* cheat = std::getenv("DEN64_CHEAT")) {
        std::printf("CHEATS set=%d\n", host.setCheats({cheat}) ? 1 : 0);
    }

    for (int i = 0; i < frames; ++i) {
        host.runFrame();
        host.audio().clear();  // no audio device here: just count samples
    }
    auto& s = host.stats();
    size_t lit = 0;
    for (uint32_t px : video.last) if ((px & 0xFFFFFF) != 0) ++lit;
    std::printf("RESULT core=\"%s\" frames=%llu video=%llu sw=%llu hw=%llu dupe=%llu size=%ux%u lit_pixels=%zu audio_frames=%llu audio_nonsilent=%llu fps=%.3f rate=%.0f\n",
        host.coreName().c_str(), (unsigned long long)s.framesRun.load(), (unsigned long long)s.videoFrames.load(),
        (unsigned long long)s.swFrames.load(), (unsigned long long)s.hwFrames.load(), (unsigned long long)s.dupeFrames.load(),
        video.w, video.h, lit, (unsigned long long)s.audioFrames.load(), (unsigned long long)s.audioNonSilent.load(),
        host.avInfo().timing.fps, host.avInfo().timing.sample_rate);

    std::vector<uint8_t> state;
    bool saved = host.serialize(state);
    bool restored = saved && host.unserialize(state);
    std::printf("SAVESTATE size=%zu saved=%d restored=%d\n", state.size(), saved, restored);

    FILE* out = std::fopen(argv[4], "wb");
    std::fprintf(out, "P6\n%u %u\n255\n", video.w, video.h);
    for (uint32_t px : video.last) { uint8_t rgb[3] = {uint8_t(px >> 16), uint8_t(px >> 8), uint8_t(px)}; std::fwrite(rgb, 1, 3, out); }
    std::fclose(out);
    host.close();
    std::printf("CLOSED ok\n");
    return 0;
}
