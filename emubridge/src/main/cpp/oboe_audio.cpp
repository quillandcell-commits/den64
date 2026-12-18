#include "oboe_audio.h"

#include <algorithm>
#include <cstring>

#include "log.h"

namespace n64 {

bool OboeAudio::start(AudioRing* ring, int sampleRate) {
    std::lock_guard<std::mutex> lock(mutex_);
    ring_ = ring;
    sampleRate_ = sampleRate > 0 ? sampleRate : 44100;
    wanted_ = true;
    return stream_ ? true : openLocked();
}

bool OboeAudio::openLocked() {
    oboe::AudioStreamBuilder b;
    b.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Shared)
        ->setUsage(oboe::Usage::Game)
        ->setContentType(oboe::ContentType::Music)
        ->setFormat(oboe::AudioFormat::I16)
        ->setChannelCount(oboe::ChannelCount::Stereo)
        ->setSampleRate(sampleRate_)
        ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
        ->setDataCallback(this)
        ->setErrorCallback(this);
    oboe::Result r = b.openStream(stream_);
    if (r != oboe::Result::OK) {
        LOGE("oboe open failed: %s", oboe::convertToText(r));
        stream_.reset();
        return false;
    }
    r = stream_->requestStart();
    if (r != oboe::Result::OK) {
        LOGE("oboe start failed: %s", oboe::convertToText(r));
        stream_->close();
        stream_.reset();
        return false;
    }
    LOGI("audio: %d Hz, burst %d frames, api %d", stream_->getSampleRate(), stream_->getFramesPerBurst(),
         static_cast<int>(stream_->getAudioApi()));
    return true;
}

void OboeAudio::stop() {
    std::lock_guard<std::mutex> lock(mutex_);
    wanted_ = false;
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
}

oboe::DataCallbackResult OboeAudio::onAudioReady(oboe::AudioStream*, void* audioData, int32_t numFrames) {
    auto* out = static_cast<int16_t*>(audioData);
    if (!ring_) {
        std::memset(out, 0, size_t(numFrames) * 2 * sizeof(int16_t));
        return oboe::DataCallbackResult::Continue;
    }
    // Keep at least ~3 callbacks' worth buffered so bursty devices never run dry.
    const size_t wantTarget = std::max<size_t>(2205, static_cast<size_t>(numFrames) * 3);
    drc_.setTarget(std::min<size_t>(wantTarget, ring_->capacityFrames() / 2));
    drc_.process(*ring_, out, static_cast<size_t>(numFrames));  // drift-corrected playback
    if (muted_) {
        std::memset(out, 0, size_t(numFrames) * 2 * sizeof(int16_t));
    } else if (const int g = gainQ15_.load(std::memory_order_relaxed); g < 32768) {
        // Only ever attenuates, so no clipping is possible.
        for (size_t i = 0, n = size_t(numFrames) * 2; i < n; i++) out[i] = static_cast<int16_t>((out[i] * g) >> 15);
    }
    return oboe::DataCallbackResult::Continue;
}

void OboeAudio::onErrorAfterClose(oboe::AudioStream*, oboe::Result error) {
    // Typically a headphone / Bluetooth route change: reopen on the new device.
    LOGW("audio stream closed (%s), reopening", oboe::convertToText(error));
    std::lock_guard<std::mutex> lock(mutex_);
    stream_.reset();
    drc_.reset();
    if (wanted_) openLocked();
}

}  // namespace n64
