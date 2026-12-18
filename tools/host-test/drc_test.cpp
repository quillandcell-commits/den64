// Simulates the emulator producing audio slightly faster/slower than the device consumes it
// and checks that DrcResampler keeps the ring near its target (no overflow, no underruns).
//   drc_test   -> prints results, exit code 0 on pass
#include <cmath>
#include <cstdio>
#include <vector>
#include "drc_resampler.h"
using namespace n64;

struct Result { size_t minFill, maxFill, underrunFrames, droppedFrames; double finalRatio; uint64_t drcUnderruns; };

static Result simulate(double drift, bool useDrc) {
    AudioRing ring(44100 / 4);        // same capacity as the app (250 ms)
    DrcResampler drc(2205);
    std::vector<int16_t> in(2 * 2000), out(2 * 441);
    double carry = 0, phase = 0;
    Result r{SIZE_MAX, 0, 0, 0, 1.0, 0};
    uint64_t warmUnderruns = 0;
    for (int tick = 0; tick < 60000; ++tick) {            // 60000 x 10 ms = 10 minutes
        carry += 441.0 * (1.0 + drift);
        size_t n = static_cast<size_t>(carry); carry -= n;
        for (size_t i = 0; i < n; ++i) {                  // 441 Hz sine
            int16_t s = static_cast<int16_t>(8000 * std::sin(phase)); phase += 2 * M_PI * 441 / 44100;
            in[i * 2] = in[i * 2 + 1] = s;
        }
        size_t w = ring.write(in.data(), n);
        r.droppedFrames += n - w;
        if (useDrc) drc.process(ring, out.data(), 441);
        else { size_t got = ring.readOrSilence(out.data(), 441); r.underrunFrames += 441 - got; }
        size_t f = useDrc ? drc.buffered(ring) : ring.availableToRead();
        if (tick == 500) warmUnderruns = drc.underruns();
        if (tick > 6000) { r.minFill = std::min(r.minFill, f); r.maxFill = std::max(r.maxFill, f); }
    }
    r.finalRatio = drc.ratio();
    r.drcUnderruns = drc.underruns() - warmUnderruns;  // after the first 5 s
    return r;
}

int main() {
    bool ok = true;
    for (double drift : {+0.003, -0.003}) {
        Result plain = simulate(drift, false), drc = simulate(drift, true);
        std::printf("drift %+.1f%%  plain: fill %zu..%zu dropped %zu underrun %zu | DRC: fill %zu..%zu dropped %zu underruns %llu ratio %.4f\n",
            drift * 100, plain.minFill, plain.maxFill, plain.droppedFrames, plain.underrunFrames,
            drc.minFill, drc.maxFill, drc.droppedFrames, (unsigned long long)drc.drcUnderruns, drc.finalRatio);
        ok &= drc.droppedFrames == 0 && drc.drcUnderruns == 0 && drc.minFill > 1000 && drc.maxFill < 6000;
    }
    std::printf("%s\n", ok ? "DRC PASS" : "DRC FAIL");
    return ok ? 0 : 1;
}
