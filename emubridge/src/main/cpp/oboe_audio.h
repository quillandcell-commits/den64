// Oboe output stream (AAudio on API 27+, OpenSL ES below) pulling from the AudioRing.
#pragma once

#include <cstring>  // some Oboe headers use memset without including it

#include <oboe/Oboe.h>

#include <atomic>
#include <memory>
#include <mutex>

#include "audio_ring.h"
#include "drc_resampler.h"

namespace n64 {

class OboeAudio : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    bool start(AudioRing* ring, int sampleRate);
    void stop();
    void setMuted(bool muted) { muted_ = muted; }
    // Game volume 0..1 (slider position); applied on a squared curve so the slider feels even.
    void setVolume(float v) {
        v = v < 0.f ? 0.f : (v > 1.f ? 1.f : v);
        gainQ15_.store(static_cast<int>(v * v * 32768.f + 0.5f), std::memory_order_relaxed);
    }
    bool isRunning() const { return stream_ != nullptr; }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream*, void* audioData, int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream*, oboe::Result error) override;

private:
    bool openLocked();

    std::mutex mutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    AudioRing* ring_ = nullptr;
    DrcResampler drc_{2205};  // 50 ms target at 44.1 kHz; grows with the device burst size
    int sampleRate_ = 44100;
    std::atomic<bool> muted_{false};
    std::atomic<int> gainQ15_{32768};  // 32768 = full volume
    std::atomic<bool> wanted_{false};
};

}  // namespace n64
