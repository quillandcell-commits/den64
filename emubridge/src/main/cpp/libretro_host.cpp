#include "libretro_host.h"

#include <dlfcn.h>

#include <chrono>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <thread>

#include "log.h"

// RetroArch-specific environment extensions used by Mupen64Plus-Next.
#ifndef RETRO_ENVIRONMENT_RETROARCH_START_BLOCK
#define RETRO_ENVIRONMENT_RETROARCH_START_BLOCK 0x800000
#endif
#define N64_ENV_SET_SAVE_STATE_IN_BACKGROUND (2 | RETRO_ENVIRONMENT_RETROARCH_START_BLOCK)
#define N64_ENV_GET_CLEAR_ALL_THREAD_WAITS_CB (3 | RETRO_ENVIRONMENT_RETROARCH_START_BLOCK)
#define N64_ENV_POLL_TYPE_OVERRIDE (4 | RETRO_ENVIRONMENT_RETROARCH_START_BLOCK)

namespace n64 {

namespace {

LibretroHost* g_host = nullptr;

bool cbEnvironment(unsigned cmd, void* data) { return g_host->environment(cmd, data); }
void cbVideo(const void* d, unsigned w, unsigned h, size_t p) { g_host->videoRefresh(d, w, h, p); }
size_t cbAudioBatch(const int16_t* d, size_t f) { return g_host->audioBatch(d, f); }
void cbAudioSample(int16_t l, int16_t r) { g_host->audioSample(l, r); }
void cbInputPoll() { g_host->inputPoll(); }
int16_t cbInputState(unsigned p, unsigned d, unsigned i, unsigned id) { return g_host->inputState(p, d, i, id); }
bool cbRumble(unsigned p, retro_rumble_effect e, uint16_t s) { return g_host->setRumble(p, e, s); }

void cbCoreLog(retro_log_level level, const char* fmt, ...) {
    LogLevel l = LogLevel::Debug;
    switch (level) {
        case RETRO_LOG_DEBUG: l = LogLevel::Debug; break;
        case RETRO_LOG_INFO: l = LogLevel::Info; break;
        case RETRO_LOG_WARN: l = LogLevel::Warn; break;
        default: l = LogLevel::Error; break;
    }
    va_list ap;
    va_start(ap, fmt);
    logv(l, "M64P", fmt, ap);
    va_end(ap);
}

// Mupen64Plus-Next calls this from retro_unload_game() when its threaded renderer is on.
bool cbClearThreadWaits(unsigned, void*) { return true; }

}  // namespace

LibretroHost& LibretroHost::instance() {
    static LibretroHost host;
    g_host = &host;
    return host;
}

void LibretroHost::setDirectories(std::string systemDir, std::string saveDir) {
    systemDir_ = std::move(systemDir);
    saveDir_ = std::move(saveDir);
}

template <typename T>
bool LibretroHost::sym(T& fn, const char* name) {
    fn = reinterpret_cast<T>(dlsym(handle_, name));
    if (!fn) LOGE("core is missing symbol %s", name);
    return fn != nullptr;
}

bool LibretroHost::open(const std::string& corePath, std::string* error) {
    if (handle_) return true;
    g_host = this;
    handle_ = dlopen(corePath.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!handle_) {
        if (error) *error = std::string("dlopen failed: ") + dlerror();
        return false;
    }
    bool ok = sym(api_.init, "retro_init") && sym(api_.deinit, "retro_deinit") &&
              sym(api_.api_version, "retro_api_version") &&
              sym(api_.get_system_info, "retro_get_system_info") &&
              sym(api_.get_system_av_info, "retro_get_system_av_info") &&
              sym(api_.set_environment, "retro_set_environment") &&
              sym(api_.set_video_refresh, "retro_set_video_refresh") &&
              sym(api_.set_audio_sample, "retro_set_audio_sample") &&
              sym(api_.set_audio_sample_batch, "retro_set_audio_sample_batch") &&
              sym(api_.set_input_poll, "retro_set_input_poll") &&
              sym(api_.set_input_state, "retro_set_input_state") &&
              sym(api_.set_controller_port_device, "retro_set_controller_port_device") &&
              sym(api_.reset, "retro_reset") && sym(api_.run, "retro_run") &&
              sym(api_.serialize_size, "retro_serialize_size") && sym(api_.serialize, "retro_serialize") &&
              sym(api_.unserialize, "retro_unserialize") && sym(api_.load_game, "retro_load_game") &&
              sym(api_.unload_game, "retro_unload_game") &&
              sym(api_.get_memory_data, "retro_get_memory_data") &&
              sym(api_.get_memory_size, "retro_get_memory_size");
    if (!ok) {
        if (error) *error = "core is missing libretro symbols";
        dlclose(handle_);
        handle_ = nullptr;
        return false;
    }
    // Optional symbols: no error if missing.
    api_.cheat_reset = reinterpret_cast<decltype(api_.cheat_reset)>(dlsym(handle_, "retro_cheat_reset"));
    api_.cheat_set = reinterpret_cast<decltype(api_.cheat_set)>(dlsym(handle_, "retro_cheat_set"));
    if (api_.api_version() != RETRO_API_VERSION) {
        if (error) *error = "libretro API version mismatch";
        dlclose(handle_);
        handle_ = nullptr;
        return false;
    }

    retro_system_info info{};
    api_.get_system_info(&info);
    coreName_ = std::string(info.library_name ? info.library_name : "?") + " " +
                (info.library_version ? info.library_version : "");
    LOGI("loaded core: %s (exts=%s, need_fullpath=%d)", coreName_.c_str(),
         info.valid_extensions ? info.valid_extensions : "", info.need_fullpath);

    api_.set_environment(cbEnvironment);
    api_.set_video_refresh(cbVideo);
    api_.set_audio_sample(cbAudioSample);
    api_.set_audio_sample_batch(cbAudioBatch);
    api_.set_input_poll(cbInputPoll);
    api_.set_input_state(cbInputState);
    api_.init();
    initialized_ = true;
    return true;
}

bool LibretroHost::loadGame(const uint8_t* data, size_t size, const std::string& virtualPath, std::string* error) {
    if (!initialized_) {
        if (error) *error = "core not open";
        return false;
    }
    // Mupen64Plus-Next copies the ROM in retro_load_game (malloc+memcpy), so the caller's
    // buffer only has to live for this call: no second 64 MB copy kept for the session.
    romPath_ = virtualPath;
    retro_game_info game{};
    game.path = romPath_.empty() ? nullptr : romPath_.c_str();
    game.data = data;
    game.size = size;
    hwRequested_ = false;
    // N64 has 4 controller ports: plug a standard pad into all of them (before load, so the
    // core's init sees them, and again after, for cores that reset port state on load).
    for (unsigned port = 0; port < 4; ++port) api_.set_controller_port_device(port, RETRO_DEVICE_JOYPAD);
    if (!api_.load_game(&game)) {
        if (error) *error = "retro_load_game failed (bad ROM, or no OpenGL ES 3 support)";
        return false;
    }
    gameLoaded_ = true;
    for (unsigned port = 0; port < 4; ++port) api_.set_controller_port_device(port, RETRO_DEVICE_JOYPAD);
    api_.get_system_av_info(&av_);
    LOGI("game loaded: %ux%u (max %ux%u) %.3f fps, %.0f Hz, hw=%d", av_.geometry.base_width,
         av_.geometry.base_height, av_.geometry.max_width, av_.geometry.max_height, av_.timing.fps,
         av_.timing.sample_rate, hwRequested_);
    if (video_) video_->onAvInfo(av_);
    return true;
}

void LibretroHost::contextReset() {
    if (hwRequested_ && hw_.context_reset && !contextAlive_) {
        contextAlive_ = true;
        hw_.context_reset();
    }
}

void LibretroHost::contextDestroy() {
    if (hwRequested_ && hw_.context_destroy && contextAlive_) hw_.context_destroy();
    contextAlive_ = false;
}

void LibretroHost::runFrame() {
    if (!gameLoaded_) return;
    api_.run();
    stats_.framesRun.fetch_add(1, std::memory_order_relaxed);
}

void LibretroHost::reset() {
    if (gameLoaded_) api_.reset();
}

bool LibretroHost::setCheats(const std::vector<std::string>& codes) {
    if (!api_.cheat_reset || !api_.cheat_set) return false;
    api_.cheat_reset();
    unsigned index = 0;
    for (const auto& code : codes) api_.cheat_set(index++, true, code.c_str());
    return true;
}

void LibretroHost::unloadGame() {
    if (!gameLoaded_) return;
    api_.unload_game();
    gameLoaded_ = false;
}

void LibretroHost::close() {
    unloadGame();
    if (initialized_) api_.deinit();
    initialized_ = false;
    contextAlive_ = false;
    hwRequested_ = false;
    if (handle_) dlclose(handle_);
    handle_ = nullptr;
    api_ = {};
    audio_.clear();
}

size_t LibretroHost::serializeSize() { return gameLoaded_ ? api_.serialize_size() : 0; }

bool LibretroHost::serialize(std::vector<uint8_t>& out) {
    size_t n = serializeSize();
    if (!n) return false;
    out.resize(n);
    return api_.serialize(out.data(), out.size());
}

bool LibretroHost::unserialize(const std::vector<uint8_t>& in) {
    return gameLoaded_ && !in.empty() && api_.unserialize(in.data(), in.size());
}

bool LibretroHost::readSaveRam(std::vector<uint8_t>& out) {
    if (!gameLoaded_) return false;
    void* p = api_.get_memory_data(RETRO_MEMORY_SAVE_RAM);
    size_t n = api_.get_memory_size(RETRO_MEMORY_SAVE_RAM);
    if (!p || !n) return false;
    out.assign(static_cast<uint8_t*>(p), static_cast<uint8_t*>(p) + n);
    return true;
}

bool LibretroHost::writeSaveRam(const std::vector<uint8_t>& in) {
    if (!gameLoaded_) return false;
    void* p = api_.get_memory_data(RETRO_MEMORY_SAVE_RAM);
    size_t n = api_.get_memory_size(RETRO_MEMORY_SAVE_RAM);
    if (!p || n != in.size()) return false;
    std::memcpy(p, in.data(), n);
    return true;
}

void LibretroHost::setInput(unsigned port, uint32_t buttons, int16_t lx, int16_t ly, int16_t rx, int16_t ry) {
    if (port >= ports_.size()) return;
    auto& p = ports_[port];
    p.buttons.store(buttons, std::memory_order_relaxed);
    p.lx.store(lx, std::memory_order_relaxed);
    p.ly.store(ly, std::memory_order_relaxed);
    p.rx.store(rx, std::memory_order_relaxed);
    p.ry.store(ry, std::memory_order_relaxed);
}

uint16_t LibretroHost::rumbleStrength(unsigned port) const {
    return port < rumble_.size() ? rumble_[port].load(std::memory_order_relaxed) : 0;
}

// ---------------------------------------------------------------------------------------
bool LibretroHost::environment(unsigned cmd, void* data) {
    switch (cmd) {
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
            *static_cast<const char**>(data) = systemDir_.c_str();
            return true;
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
        case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
            *static_cast<const char**>(data) = saveDir_.c_str();
            return true;
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
            static_cast<retro_log_callback*>(data)->log = cbCoreLog;
            return true;
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
            auto fmt = *static_cast<const retro_pixel_format*>(data);
            if (fmt != RETRO_PIXEL_FORMAT_XRGB8888 && fmt != RETRO_PIXEL_FORMAT_RGB565) return false;
            pixelFormat_ = fmt;
            if (video_) video_->onPixelFormat(fmt);
            return true;
        }
        case RETRO_ENVIRONMENT_SET_HW_RENDER: {
            auto* cb = static_cast<retro_hw_render_callback*>(data);
            if (!video_) return false;
            if (!video_->acceptHwRender(*cb)) {
                LOGW("hw render context type %d refused", cb->context_type);
                return false;
            }
            hw_ = *cb;
            hwRequested_ = true;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
            return false;  // -> core falls back to SET_VARIABLES, which we parse
        case RETRO_ENVIRONMENT_SET_VARIABLES:
            options_.registerVariables(static_cast<const retro_variable*>(data));
            return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            auto* var = static_cast<retro_variable*>(data);
            var->value = var->key ? options_.get(var->key) : nullptr;
            return var->value != nullptr;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            *static_cast<bool*>(data) = options_.consumeUpdated();
            return true;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY:
            return true;  // we never show raw core options
        case RETRO_ENVIRONMENT_GET_RUMBLE_INTERFACE:
            static_cast<retro_rumble_interface*>(data)->set_rumble_state = cbRumble;
            return true;
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
            return true;
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            *static_cast<bool*>(data) = true;
            return true;
        case RETRO_ENVIRONMENT_GET_LANGUAGE:
            *static_cast<unsigned*>(data) = RETRO_LANGUAGE_ENGLISH;
            return true;
        case RETRO_ENVIRONMENT_GET_JIT_CAPABLE:
            *static_cast<bool*>(data) = true;
            return true;
        case RETRO_ENVIRONMENT_SET_GEOMETRY: {
            av_.geometry = *static_cast<const retro_game_geometry*>(data);
            if (video_) video_->onAvInfo(av_);
            return true;
        }
        case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO: {
            av_ = *static_cast<const retro_system_av_info*>(data);
            if (video_) video_->onAvInfo(av_);
            return true;
        }
        case RETRO_ENVIRONMENT_SET_MESSAGE: {
            auto* msg = static_cast<const retro_message*>(data);
            if (msg && msg->msg) LOGI("core message: %s", msg->msg);
            return true;
        }
        case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
        case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
        case RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO:
        case RETRO_ENVIRONMENT_SET_MEMORY_MAPS:
        case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL:
        case RETRO_ENVIRONMENT_SET_SUPPORT_ACHIEVEMENTS:
        case RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS:
        case N64_ENV_POLL_TYPE_OVERRIDE:
            return true;
        case N64_ENV_GET_CLEAR_ALL_THREAD_WAITS_CB:
            *static_cast<retro_environment_t*>(data) = cbClearThreadWaits;
            return true;
        case N64_ENV_SET_SAVE_STATE_IN_BACKGROUND:
        case RETRO_ENVIRONMENT_GET_PERF_INTERFACE:
        case RETRO_ENVIRONMENT_SET_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE:
        case RETRO_ENVIRONMENT_GET_HW_RENDER_INTERFACE:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_UPDATE_DISPLAY_CALLBACK:
        case RETRO_ENVIRONMENT_SET_FASTFORWARDING_OVERRIDE:
            return false;
        default:
            LOGD("unhandled environment cmd %u (0x%x)", cmd, cmd);
            return false;
    }
}

void LibretroHost::videoRefresh(const void* data, unsigned w, unsigned h, size_t pitch) {
    if (data == nullptr) {
        stats_.dupeFrames.fetch_add(1, std::memory_order_relaxed);
    } else {
        stats_.videoFrames.fetch_add(1, std::memory_order_relaxed);
        if (data == RETRO_HW_FRAME_BUFFER_VALID)
            stats_.hwFrames.fetch_add(1, std::memory_order_relaxed);
        else
            stats_.swFrames.fetch_add(1, std::memory_order_relaxed);
        stats_.lastWidth.store(w, std::memory_order_relaxed);
        stats_.lastHeight.store(h, std::memory_order_relaxed);
    }
    if (video_) video_->onFrame(data, w, h, pitch);
}

size_t LibretroHost::audioBatch(const int16_t* data, size_t frames) {
    stats_.audioFrames.fetch_add(frames, std::memory_order_relaxed);
    size_t loud = 0;
    for (size_t i = 0; i < frames; ++i)
        if (data[i * 2] != 0 || data[i * 2 + 1] != 0) ++loud;
    stats_.audioNonSilent.fetch_add(loud, std::memory_order_relaxed);

    if (discardAudio_.load(std::memory_order_relaxed)) return frames;
    size_t written = audio_.write(data, frames);
    if (audioSync_) {
        // Back-pressure: wait (max ~60 ms) for the audio device to drain, then drop the rest.
        auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(60);
        while (written < frames && std::chrono::steady_clock::now() < deadline) {
            std::this_thread::sleep_for(std::chrono::milliseconds(1));
            written += audio_.write(data + written * 2, frames - written);
        }
    }
    return frames;
}

void LibretroHost::audioSample(int16_t l, int16_t r) {
    int16_t f[2] = {l, r};
    audioBatch(f, 1);
}

int16_t LibretroHost::inputState(unsigned port, unsigned device, unsigned index, unsigned id) {
    if (port >= ports_.size()) return 0;
    const auto& p = ports_[port];
    switch (device & RETRO_DEVICE_MASK) {
        case RETRO_DEVICE_JOYPAD: {
            uint32_t b = p.buttons.load(std::memory_order_relaxed);
            if (id == RETRO_DEVICE_ID_JOYPAD_MASK) return static_cast<int16_t>(b & 0xFFFF);
            return (id < 16 && (b & (1u << id))) ? 1 : 0;
        }
        case RETRO_DEVICE_ANALOG:
            if (index == RETRO_DEVICE_INDEX_ANALOG_LEFT)
                return id == RETRO_DEVICE_ID_ANALOG_X ? p.lx.load() : p.ly.load();
            if (index == RETRO_DEVICE_INDEX_ANALOG_RIGHT)
                return id == RETRO_DEVICE_ID_ANALOG_X ? p.rx.load() : p.ry.load();
            return 0;
        default:
            return 0;
    }
}

bool LibretroHost::setRumble(unsigned port, retro_rumble_effect, uint16_t strength) {
    if (port >= rumble_.size()) return false;
    rumble_[port].store(strength, std::memory_order_relaxed);
    return true;
}

}  // namespace n64
