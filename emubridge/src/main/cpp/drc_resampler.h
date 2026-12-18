// Dynamic rate control (DRC): the audio device and the emulator run on different clocks,
// so over minutes the AudioRing would slowly fill up (latency grows, then overflow drops)
// or drain (crackles). This consumer-side resampler nudges the playback speed by at most
// ±0.5 % (inaudible) to hold the ring near a target fill level.
//
// Runs entirely on the audio callback thread. Linear interpolation is plenty for a
// correction this small.
#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>

#include "audio_ring.h"

namespace n64 {

class DrcResampler {
public:
    // targetFrames: desired ring fill (latency budget). maxDeviation: 0.005 = ±0.5 %.
    explicit DrcResampler(size_t targetFrames = 2205, double maxDeviation = 0.005)
        : target_(static_cast<double>(targetFrames)), maxDev_(maxDeviation) {}

    void setTarget(size_t frames) { target_ = static_cast<double>(frames); }
    double ratio() const { return ratio_; }
    uint64_t underruns() const { return underruns_; }  // times we ran dry while playing
    size_t buffered(const AudioRing& ring) const { return ring.availableToRead() + (stagedCount_ - stagedPos_); }

    // Fills `frames` interleaved stereo frames. Underrun -> silence (and the ratio slows
    // consumption until the ring refills).
    void process(AudioRing& ring, int16_t* out, size_t frames) {
        // Error term from fill level, smoothed so the ratio drifts instead of jumping.
        const double fill = static_cast<double>(buffered(ring));

        // Priming: after start, a clear() or an underrun, play silence until half the target
        // is buffered. One clean gap sounds far better than a burst of crackles.
        if (!primed_) {
            if (fill < target_ * 0.5) {
                std::fill(out, out + frames * 2, int16_t{0});
                return;
            }
            primed_ = true;
        }
        // PI controller: the proportional part reacts, the slow integral part removes the
        // steady-state offset so the ring settles AT the target, whatever the clock drift.
        double err = (fill - target_) / std::max(target_, 1.0);
        err = std::clamp(err, -1.0, 1.0);
        integral_ = std::clamp(integral_ + err * 0.002, -1.0, 1.0);
        const double wanted = 1.0 + std::clamp(err + integral_, -1.0, 1.0) * maxDev_;
        ratio_ += (wanted - ratio_) * 0.05;

        for (size_t i = 0; i < frames; ++i) {
            const float l = prevL_ + (curL_ - prevL_) * static_cast<float>(frac_);
            const float r = prevR_ + (curR_ - prevR_) * static_cast<float>(frac_);
            out[i * 2] = clamp16(l);
            out[i * 2 + 1] = clamp16(r);
            frac_ += ratio_;
            while (frac_ >= 1.0) {
                frac_ -= 1.0;
                prevL_ = curL_;
                prevR_ = curR_;
                if (!nextFrame(ring, curL_, curR_)) {
                    curL_ = curR_ = 0.f;  // underrun: silence, then re-prime
                    ++underruns_;
                    primed_ = false;
                }
            }
        }
    }

    void reset() {
        prevL_ = prevR_ = curL_ = curR_ = 0.f;
        frac_ = 0.0;
        stagedPos_ = stagedCount_ = 0;
        ratio_ = 1.0;
        integral_ = 0.0;
        primed_ = false;
    }

private:
    static int16_t clamp16(float v) {
        return static_cast<int16_t>(std::clamp(v, -32768.f, 32767.f));
    }

    bool nextFrame(AudioRing& ring, float& l, float& r) {
        if (stagedPos_ >= stagedCount_) {
            const size_t avail = ring.availableToRead();
            if (avail == 0) return false;
            stagedCount_ = ring.readOrSilence(staged_, std::min<size_t>(avail, kStage));
            stagedPos_ = 0;
            if (stagedCount_ == 0) return false;
        }
        l = staged_[stagedPos_ * 2];
        r = staged_[stagedPos_ * 2 + 1];
        ++stagedPos_;
        return true;
    }

    static constexpr size_t kStage = 256;
    int16_t staged_[kStage * 2] = {};
    size_t stagedPos_ = 0, stagedCount_ = 0;
    float prevL_ = 0, prevR_ = 0, curL_ = 0, curR_ = 0;
    double frac_ = 0.0;
    double ratio_ = 1.0;
    double integral_ = 0.0;
    bool primed_ = false;
    uint64_t underruns_ = 0;
    double target_;
    double maxDev_;
};

}  // namespace n64
