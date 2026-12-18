// Portable libretro frontend ("host"): loads a libretro core with dlopen, answers its
// environment queries, and routes video/audio/input. No Android or GL code in here, so
// the same class is exercised by the desktop test runner (tools/host-test).
//
// THREADING: every retro_* call and every callback below happens on ONE thread (the
// emulation thread). Only setInput(), options().set(), stats and the audio ring are
// touched from other threads, and those are thread-safe.
#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#include "audio_ring.h"
#include "core_options.h"
#include "libretro/libretro.h"

namespace n64 {

// Implemented by the video backend (GLES on Android, a CPU sink in host tests).
class VideoFrontend {
public:
    virtual ~VideoFrontend() = default;
    // Core asked for hardware rendering. Fill cb.get_current_framebuffer / cb.get_proc_address
    // and return true if this context type can be provided.
    virtual bool acceptHwRender(retro_hw_render_callback& cb) = 0;
    // data == RETRO_HW_FRAME_BUFFER_VALID -> core drew into our FBO.
    // data == nullptr                     -> duplicate of the previous frame.
    // otherwise                           -> software frame in the current pixel format.
    virtual void onFrame(const void* data, unsigned width, unsigned height, size_t pitch) = 0;
    virtual void onPixelFormat(retro_pixel_format) {}
    virtual void onAvInfo(const retro_system_av_info&) {}
};

struct InputPort {
    std::atomic<uint32_t> buttons{0};  // bit i = RETRO_DEVICE_ID_JOYPAD_i
    std::atomic<int16_t> lx{0}, ly{0}, rx{0}, ry{0};
};

struct HostStats {
    std::atomic<uint64_t> framesRun{0};       // retro_run() calls
    std::atomic<uint64_t> videoFrames{0};     // non-dupe frames delivered
    std::atomic<uint64_t> hwFrames{0};
    std::atomic<uint64_t> swFrames{0};
    std::atomic<uint64_t> dupeFrames{0};
    std::atomic<uint64_t> audioFrames{0};     // stereo frames produced by the core
    std::atomic<uint64_t> audioNonSilent{0};  // frames where either channel != 0
    std::atomic<uint32_t> lastWidth{0}, lastHeight{0};
};

class LibretroHost {
public:
    static LibretroHost& instance();  // libretro cores are process-global; so is the host.

    void setDirectories(std::string systemDir, std::string saveDir);
    void setVideoFrontend(VideoFrontend* video) { video_ = video; }
    // When true, the core blocks (briefly) if the audio ring is full: audio drives pacing.
    void setAudioSync(bool on) { audioSync_ = on; }
    // Fast-forward: keep counting audio but don't queue it (sped-up audio would overflow the
    // ring and leave a quarter second of lag behind when normal speed resumes).
    void setDiscardAudio(bool on) { discardAudio_.store(on, std::memory_order_relaxed); }

    bool open(const std::string& corePath, std::string* error);
    bool loadGame(const std::vector<uint8_t>& rom, const std::string& virtualPath, std::string* error) {
        return loadGame(rom.data(), rom.size(), virtualPath, error);
    }
    // `data` only has to stay valid for the duration of the call (the core copies it).
    bool loadGame(const uint8_t* data, size_t size, const std::string& virtualPath, std::string* error);
    void contextReset();    // call with the GL context current, after loadGame()
    void contextDestroy();  // call with the GL context current, before it goes away
    void runFrame();
    void reset();
    // Replaces all active cheats (each entry = one cheat, GameShark lines separated by '\n').
    // Returns false if the core has no cheat support.
    bool setCheats(const std::vector<std::string>& codes);
    void unloadGame();
    void close();  // retro_deinit + dlclose

    bool isOpen() const { return handle_ != nullptr; }
    bool isGameLoaded() const { return gameLoaded_; }
    bool usesHwRender() const { return hwRequested_; }
    const retro_hw_render_callback& hwRender() const { return hw_; }
    retro_system_av_info avInfo() const { return av_; }
    retro_pixel_format pixelFormat() const { return pixelFormat_; }
    std::string coreName() const { return coreName_; }

    // Save states / battery saves (emulation thread only).
    size_t serializeSize();
    bool serialize(std::vector<uint8_t>& out);
    bool unserialize(const std::vector<uint8_t>& in);
    bool readSaveRam(std::vector<uint8_t>& out);
    bool writeSaveRam(const std::vector<uint8_t>& in);

    void setInput(unsigned port, uint32_t buttons, int16_t lx, int16_t ly, int16_t rx, int16_t ry);
    uint16_t rumbleStrength(unsigned port) const;

    CoreOptions& options() { return options_; }
    AudioRing& audio() { return audio_; }
    HostStats& stats() { return stats_; }

    // --- libretro callbacks (static trampolines forward here) ---
    bool environment(unsigned cmd, void* data);
    void videoRefresh(const void* data, unsigned w, unsigned h, size_t pitch);
    size_t audioBatch(const int16_t* data, size_t frames);
    void audioSample(int16_t l, int16_t r);
    void inputPoll() {}
    int16_t inputState(unsigned port, unsigned device, unsigned index, unsigned id);
    bool setRumble(unsigned port, retro_rumble_effect effect, uint16_t strength);

private:
    LibretroHost() = default;
    template <typename T> bool sym(T& fn, const char* name);

    struct Api {
        void (*init)(void);
        void (*deinit)(void);
        unsigned (*api_version)(void);
        void (*get_system_info)(retro_system_info*);
        void (*get_system_av_info)(retro_system_av_info*);
        void (*set_environment)(retro_environment_t);
        void (*set_video_refresh)(retro_video_refresh_t);
        void (*set_audio_sample)(retro_audio_sample_t);
        void (*set_audio_sample_batch)(retro_audio_sample_batch_t);
        void (*set_input_poll)(retro_input_poll_t);
        void (*set_input_state)(retro_input_state_t);
        void (*set_controller_port_device)(unsigned, unsigned);
        void (*reset)(void);
        void (*run)(void);
        size_t (*serialize_size)(void);
        bool (*serialize)(void*, size_t);
        bool (*unserialize)(const void*, size_t);
        bool (*load_game)(const retro_game_info*);
        void (*unload_game)(void);
        void* (*get_memory_data)(unsigned);
        size_t (*get_memory_size)(unsigned);
        // Optional (a core may not support cheats).
        void (*cheat_reset)(void);
        void (*cheat_set)(unsigned, bool, const char*);
    } api_{};

    void* handle_ = nullptr;
    bool initialized_ = false;
    bool gameLoaded_ = false;
    bool hwRequested_ = false;
    bool contextAlive_ = false;
    bool audioSync_ = false;
    std::atomic<bool> discardAudio_{false};
    retro_hw_render_callback hw_{};
    retro_system_av_info av_{};
    retro_pixel_format pixelFormat_ = RETRO_PIXEL_FORMAT_0RGB1555;
    std::string systemDir_ = ".", saveDir_ = ".", coreName_;
    std::string romPath_;
    VideoFrontend* video_ = nullptr;
    CoreOptions options_;
    AudioRing audio_{44100 / 4};  // 250 ms
    HostStats stats_;
    std::array<InputPort, 4> ports_;
    std::array<std::atomic<uint16_t>, 4> rumble_{};
};

}  // namespace n64
