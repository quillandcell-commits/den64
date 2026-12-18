#include "emu_session.h"

#include <android/native_window.h>

#include <chrono>
#include <cstdio>
#include <fstream>
#include <iterator>

#include "log.h"

namespace n64 {

using Clock = std::chrono::steady_clock;

EmuSession& EmuSession::instance() {
    static EmuSession s;
    return s;
}

uintptr_t EmuSession::currentFramebuffer() { return instance().renderer_.hwFramebuffer(); }

// ------------------------------------------------------------------ thread plumbing
void EmuSession::post(std::function<void()> fn) {
    if (!running_) return;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        commands_.push_back(std::move(fn));
    }
    cv_.notify_all();
}

template <typename R>
R EmuSession::call(std::function<R()> fn) {
    if (!running_) return R();  // never block on a thread that isn't there
    auto task = std::make_shared<std::packaged_task<R()>>(std::move(fn));
    auto fut = task->get_future();
    post([task] { (*task)(); });
    return fut.get();
}

void EmuSession::drainCommands() {
    std::deque<std::function<void()>> cmds;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        cmds.swap(commands_);
    }
    for (auto& c : cmds) c();
}

// ------------------------------------------------------------------ public API
bool EmuSession::start(const std::string& coreLib, const std::string& systemDir, const std::string& saveDir,
                       std::string* error) {
    if (running_) return true;
    quit_ = false;
    paused_ = true;
    std::promise<std::string> started;
    auto fut = started.get_future();
    thread_ = std::thread(&EmuSession::threadMain, this, std::move(started), coreLib, systemDir, saveDir);
    std::string err = fut.get();
    if (!err.empty()) {
        if (thread_.joinable()) thread_.join();
        if (error) *error = err;
        return false;
    }
    running_ = true;
    return true;
}

void EmuSession::stop() {
    if (!running_.exchange(false)) return;  // new posts are ignored from here on
    {
        std::lock_guard<std::mutex> lock(mutex_);
        quit_ = true;
    }
    cv_.notify_all();
    if (thread_.joinable()) thread_.join();  // teardown drains already-queued commands
}

std::string EmuSession::loadGame(std::vector<uint8_t> rom, const std::string& virtualPath,
                                 const std::string& saveRamPath) {
    return loadGame(rom.data(), rom.size(), virtualPath, saveRamPath);  // call() blocks, so rom outlives it
}

std::string EmuSession::loadGame(const uint8_t* data, size_t size, const std::string& virtualPath,
                                 const std::string& saveRamPath) {
    if (!running_) return "emulator not started";
    return call<std::string>([this, data, size, virtualPath, saveRamPath]() -> std::string {
        std::string err;
        if (!host().loadGame(data, size, virtualPath, &err)) return err;
        saveRamPath_ = saveRamPath;
        // Restore battery save (EEPROM / SRAM / FlashRAM / Controller Pak), if any.
        if (!saveRamPath_.empty()) {
            std::ifstream in(saveRamPath_, std::ios::binary);
            if (in) {
                std::vector<uint8_t> sram((std::istreambuf_iterator<char>(in)), {});
                if (!host().writeSaveRam(sram)) LOGW("save RAM size mismatch, ignoring %s", saveRamPath_.c_str());
            }
        }
        lastSavedSram_.clear();
        host().readSaveRam(lastSavedSram_);  // baseline: only real changes trigger a write
        if (host().usesHwRender()) {
            auto av = host().avInfo();
            if (!renderer_.ensureHwTarget(av.geometry.max_width, av.geometry.max_height))
                return "could not create render target";
            host().contextReset();  // GLideN64 initialises here (context is current)
        }
        audio_.start(&host().audio(), static_cast<int>(host().avInfo().timing.sample_rate));
        return "";
    });
}

void EmuSession::setOption(const std::string& key, const std::string& value) { host().options().set(key, value); }

void EmuSession::setSurface(ANativeWindow* window) {
    if (!running_) return;
    if (window) ANativeWindow_acquire(window);
    post([this, window] {
        if (window) {
            egl_.attachWindow(window);
            ANativeWindow_release(window);  // EglContext holds its own reference
            egl_.setSwapInterval(1);
            presentIfPossible();
        } else {
            egl_.detachWindow();
        }
    });
    if (!window) {
        // surfaceDestroyed() must not return before we stop using the window.
        call<bool>([] { return true; });
    }
}

void EmuSession::setPaused(bool paused) {
    post([this, paused] {
        paused_ = paused;
        audio_.setMuted(paused);
        if (paused) {
            host().audio().clear();
            writeSaveRamFile();  // the app may be killed while paused in the background
        }
    });
}

void EmuSession::reset() {
    post([this] { host().reset(); });
}

bool EmuSession::setCheats(std::vector<std::string> codes) {
    if (!running_.load()) return false;
    return call<bool>([this, codes = std::move(codes)]() { return host().setCheats(codes); });
}

// Mupen64Plus-Next refuses save/load states until its CPU thread has started, i.e. until
// retro_run() has run once. Auto-resume loads straight after boot, so run one frame first.
void EmuSession::ensureStarted() {
    if (host().isGameLoaded() && host().stats().framesRun.load() == 0) {
        host().runFrame();
        host().audio().clear();
    }
}

bool EmuSession::saveState(const std::string& path) {
    return call<bool>([this, path] {
        ensureStarted();
        std::vector<uint8_t> data;
        if (!host().serialize(data)) return false;
        std::string tmp = path + ".tmp";
        {
            std::ofstream out(tmp, std::ios::binary | std::ios::trunc);
            if (!out.write(reinterpret_cast<const char*>(data.data()), data.size())) return false;
        }
        return std::rename(tmp.c_str(), path.c_str()) == 0;
    });
}

bool EmuSession::loadState(const std::string& path) {
    return call<bool>([this, path] {
        std::ifstream in(path, std::ios::binary);
        if (!in) return false;
        std::vector<uint8_t> data((std::istreambuf_iterator<char>(in)), {});
        ensureStarted();
        host().audio().clear();
        return host().unserialize(data);
    });
}

bool EmuSession::flushSaveRam() {
    return call<bool>([this] { return writeSaveRamFile(); });
}

bool EmuSession::captureFrame(std::vector<uint32_t>& argb, unsigned& w, unsigned& h) {
    return call<bool>([&] { return renderer_.readback(argb, w, h); });
}

void EmuSession::setFastForward(int speed) {
    speed = speed < 1 ? 1 : (speed > 4 ? 4 : speed);
    int old = fastForward_.exchange(speed);
    if (old == speed) return;
    host().setDiscardAudio(speed > 1);
    post([this] { host().audio().clear(); });  // ring clears are producer-side: emu thread
}

bool EmuSession::writeSaveRamFile() {
    if (saveRamPath_.empty() || !host().isGameLoaded()) return false;
    std::vector<uint8_t> data;
    if (!host().readSaveRam(data)) return false;
    if (data == lastSavedSram_) return true;  // nothing new since the last write
    std::string tmp = saveRamPath_ + ".tmp";
    {
        std::ofstream out(tmp, std::ios::binary | std::ios::trunc);
        if (!out.write(reinterpret_cast<const char*>(data.data()), data.size())) return false;
    }
    if (std::rename(tmp.c_str(), saveRamPath_.c_str()) != 0) return false;
    lastSavedSram_ = std::move(data);
    LOGI("battery save written (%zu bytes)", lastSavedSram_.size());
    return true;
}

// ------------------------------------------------------------------ VideoFrontend
bool EmuSession::acceptHwRender(retro_hw_render_callback& cb) {
    const bool gles3 = cb.context_type == RETRO_HW_CONTEXT_OPENGLES3 ||
                       (cb.context_type == RETRO_HW_CONTEXT_OPENGLES_VERSION && cb.version_major == 3) ||
                       cb.context_type == RETRO_HW_CONTEXT_OPENGLES2;
    if (!gles3) return false;
    cb.get_current_framebuffer = &EmuSession::currentFramebuffer;
    cb.get_proc_address = &EglContext::procAddress;
    return true;
}

void EmuSession::onFrame(const void* data, unsigned w, unsigned h, size_t pitch) {
    if (data == nullptr) return;  // dupe: keep showing the previous frame
    if (data == RETRO_HW_FRAME_BUFFER_VALID)
        renderer_.markHardwareFrame(w, h);
    else
        renderer_.uploadSoftware(data, w, h, pitch, host().pixelFormat());
}

void EmuSession::onAvInfo(const retro_system_av_info& av) {
    // May arrive in the middle of retro_run(): never touch GL here, resize afterwards.
    resizePending_ = true;
    pendingW_ = av.geometry.max_width;
    pendingH_ = av.geometry.max_height;
}

void EmuSession::presentIfPossible() {
    if (!egl_.hasWindow()) return;
    int sw = 0, sh = 0;
    egl_.surfaceSize(sw, sh);
    if (sw <= 0 || sh <= 0) return;
    renderer_.present(sw, sh, host().avInfo().geometry.aspect_ratio,
                      static_cast<GlRenderer::Filter>(filter_.load(std::memory_order_relaxed)));
    egl_.swap();
}

// ------------------------------------------------------------------ the loop
void EmuSession::threadMain(std::promise<std::string> started, std::string coreLib, std::string systemDir,
                            std::string saveDir) {
    auto& h = host();
    if (!egl_.init()) {
        started.set_value("This device does not support OpenGL ES 3.0");
        return;
    }
    if (!renderer_.init()) {
        egl_.destroy();
        started.set_value("could not initialise the renderer");
        return;
    }
    h.setDirectories(systemDir, saveDir);
    h.setVideoFrontend(this);
    h.setAudioSync(false);  // time-based pacing; ring absorbs jitter (see ARCHITECTURE.md)
    std::string err;
    if (!h.open(coreLib, &err)) {
        renderer_.destroy();
        egl_.destroy();
        started.set_value(err.empty() ? "could not load core" : err);
        return;
    }
    started.set_value("");

    auto next = Clock::now();
    auto lastSramCheck = Clock::now();
    for (;;) {
        {
            std::unique_lock<std::mutex> lock(mutex_);
            const bool idle = paused_ || !h.isGameLoaded();
            if (idle && commands_.empty() && !quit_) cv_.wait_for(lock, std::chrono::milliseconds(50));
            if (quit_) break;
        }
        drainCommands();
        if (paused_ || !h.isGameLoaded()) {
            next = Clock::now();
            continue;
        }

        const int frames = fastForward_.load(std::memory_order_relaxed);
        for (int i = 0; i < frames; ++i) {  // fast-forward: several emulated frames per shown frame
            h.runFrame();
            if (resizePending_) {
                resizePending_ = false;
                if (h.usesHwRender()) renderer_.ensureHwTarget(pendingW_, pendingH_);
            }
        }
        presentIfPossible();

        // Crash/battery insurance: flush the battery save every 30 s if the game changed it.
        if (Clock::now() - lastSramCheck > std::chrono::seconds(30)) {
            lastSramCheck = Clock::now();
            writeSaveRamFile();
        }

        // Pace to the core's refresh rate (59.94/60 NTSC, 50 PAL). Swap-interval 1 may
        // already have blocked; sleep only for whatever is left of this frame's budget.
        double fps = h.avInfo().timing.fps > 1.0 ? h.avInfo().timing.fps : 60.0;
        next += std::chrono::duration_cast<Clock::duration>(std::chrono::duration<double>(1.0 / fps));
        auto now = Clock::now();
        if (next > now)
            std::this_thread::sleep_until(next);
        else if (now - next > std::chrono::milliseconds(100))
            next = now;  // fell far behind (slow device / debugger): don't try to catch up
    }

    // ---- teardown (same thread that owns GL + core)
    drainCommands();
    audio_.stop();
    writeSaveRamFile();
    h.contextDestroy();
    h.close();
    renderer_.destroy();
    egl_.destroy();
    saveRamPath_.clear();
}

}  // namespace n64
