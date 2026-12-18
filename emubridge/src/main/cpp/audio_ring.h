// Lock-free single-producer / single-consumer ring of interleaved stereo int16 frames.
// Producer: emulation thread (libretro audio_sample_batch). Consumer: Oboe audio callback.
#pragma once

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <vector>

namespace n64 {

class AudioRing {
public:
    explicit AudioRing(size_t capacityFrames = 44100 / 2)
        : buf_(capacityFrames * 2), capFrames_(capacityFrames) {}

    size_t capacityFrames() const { return capFrames_; }

    size_t availableToRead() const {
        const size_t w = write_.load(std::memory_order_acquire);
        size_t r = read_.load(std::memory_order_acquire);
        const size_t c = clearTo_.load(std::memory_order_acquire);
        if (c > r) r = c;
        return w - r;
    }
    size_t availableToWrite() const { return capFrames_ - availableToRead(); }

    // Writes up to `frames`; returns frames actually written (never blocks).
    size_t write(const int16_t* src, size_t frames) {
        const size_t w = write_.load(std::memory_order_relaxed);
        size_t r = read_.load(std::memory_order_acquire);
        const size_t c = clearTo_.load(std::memory_order_relaxed);
        if (c > r) r = c;  // cleared data no longer occupies space
        const size_t space = capFrames_ - (w - r);
        if (frames > space) frames = space;
        for (size_t i = 0; i < frames; ++i) {
            const size_t idx = ((w + i) % capFrames_) * 2;
            buf_[idx] = src[i * 2];
            buf_[idx + 1] = src[i * 2 + 1];
        }
        write_.store(w + frames, std::memory_order_release);
        return frames;
    }

    // Reads up to `frames`; zero-fills the remainder (underrun = silence). Returns frames read.
    size_t readOrSilence(int16_t* dst, size_t frames) {
        size_t r = read_.load(std::memory_order_relaxed);
        // Honour a clear() requested by the producer: skip everything written before it.
        const size_t c = clearTo_.load(std::memory_order_acquire);
        if (c > r) r = c;
        const size_t w = write_.load(std::memory_order_acquire);
        size_t n = w - r;
        if (n > frames) n = frames;
        for (size_t i = 0; i < n; ++i) {
            const size_t idx = ((r + i) % capFrames_) * 2;
            dst[i * 2] = buf_[idx];
            dst[i * 2 + 1] = buf_[idx + 1];
        }
        if (n < frames) std::memset(dst + n * 2, 0, (frames - n) * 2 * sizeof(int16_t));
        read_.store(r + n, std::memory_order_release);
        return n;
    }

    // Producer-side "drop everything queued so far". Only the consumer ever writes read_
    // (strict SPSC); this just publishes a mark the consumer skips to on its next read.
    void clear() { clearTo_.store(write_.load(std::memory_order_relaxed), std::memory_order_release); }

private:
    std::vector<int16_t> buf_;
    const size_t capFrames_;
    std::atomic<size_t> write_{0};
    std::atomic<size_t> read_{0};
    std::atomic<size_t> clearTo_{0};  // written by producer only
};

}  // namespace n64
