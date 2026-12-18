// The emulation thread. Owns the EGL context, the renderer, Oboe and the LibretroHost,
// and runs the frame loop. Every other thread talks to it through post()/call(), so all
// core and GL work stays on one thread.
#pragma once

#include <atomic>
#include <condition_variable>
#include <deque>
#include <functional>
#include <future>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "egl_context.h"
#include "gl_renderer.h"
#include "libretro_host.h"
#include "oboe_audio.h"

struct ANativeWindow;

namespace n64 {

class EmuSession : public VideoFrontend {
public:
    static EmuSession& instance();

    bool start(const std::string& coreLib, const std::string& systemDir, const std::string& saveDir,
               std::string* error);
    void stop();  // flushes save RAM, tears everything down, joins the thread

    // Returns "" on success, else an error message.
    std::string loadGame(std::vector<uint8_t> rom, const std::string& virtualPath, const std::string& saveRamPath);
    // Zero-copy variant: `data` (e.g. a Java direct ByteBuffer) must stay valid until this returns.
    std::string loadGame(const uint8_t* data, size_t size, const std::string& virtualPath,
                         const std::string& saveRamPath);
    void setOption(const std::string& key, const std::string& value);
    void setSurface(ANativeWindow* window);  // nullptr = surface destroyed
    void setPaused(bool paused);
    void reset();
    bool saveState(const std::string& path);
    bool loadState(const std::string& path);
    bool flushSaveRam();
    // 1 = normal; 2-4 = run that many frames per display frame (audio muted meanwhile).
    void setFastForward(int speed);
    bool captureFrame(std::vector<uint32_t>& argb, unsigned& w, unsigned& h);
    // 0 = none, 1 = scanlines, 2 = CRT. Applies from the next frame.
    void setScreenFilter(int filter) { filter_.store(filter, std::memory_order_relaxed); }
    void setVolume(float v) { audio_.setVolume(v); }
    // Replaces the active cheats (empty = none). False if the core lacks cheat support.
    bool setCheats(std::vector<std::string> codes);

    LibretroHost& host() { return LibretroHost::instance(); }

    // VideoFrontend
    bool acceptHwRender(retro_hw_render_callback& cb) override;
    void onFrame(const void* data, unsigned w, unsigned h, size_t pitch) override;
    void onAvInfo(const retro_system_av_info& av) override;

private:
    EmuSession() = default;
    void threadMain(std::promise<std::string> started, std::string coreLib, std::string systemDir,
                    std::string saveDir);
    void post(std::function<void()> fn);
    template <typename R> R call(std::function<R()> fn);
    void drainCommands();
    void presentIfPossible();
    void ensureStarted();
    // Writes the battery save only if its bytes changed since the last write (cheap memcmp of
    // ~300 KB), so it can run every 30 s without wearing flash or stalling the frame.
    bool writeSaveRamFile();
    static uintptr_t currentFramebuffer();

    std::thread thread_;
    std::mutex mutex_;
    std::condition_variable cv_;
    std::deque<std::function<void()>> commands_;
    bool quit_ = false;
    std::atomic<bool> running_{false};
    bool paused_ = true;

    EglContext egl_;
    GlRenderer renderer_;
    OboeAudio audio_;
    std::string saveRamPath_;
    std::vector<uint8_t> lastSavedSram_;
    std::atomic<int> fastForward_{1};
    std::atomic<int> filter_{0};
    bool resizePending_ = false;
    unsigned pendingW_ = 0, pendingH_ = 0;
};

}  // namespace n64
