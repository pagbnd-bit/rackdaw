#pragma once
#include <algorithm>
#include <cmath>
#include "effects.h"

// Whole-mix chain: three-band EQ, compressor, reverb, volume. The limiter follows in rack.h.
enum Master { LOW, MID, HIGH, COMP, VERB, VOLUME, MASTER_COUNT };
constexpr float kMasterDefaults[MASTER_COUNT] = {0, 0, 0, 0, 0, 1};

class MasterChain {
public:
    void reset() { low_[0] = low_[1] = top_[0] = top_[1] = env_ = 0; verb_.reset(); }
    void process(float* x, int n, float sr, const float* p) {  // x is stereo, n <= 256 frames
        const float a = 1 - std::exp(-6.2831853f * 200 / sr), b = 1 - std::exp(-6.2831853f * 4000 / sr);
        const float lo = std::pow(10.f, p[LOW] / 20), mid = std::pow(10.f, p[MID] / 20), hi = std::pow(10.f, p[HIGH] / 20);
        float mono[256], wet[256];
        for (int i = 0; i < n; ++i) {
            for (int c = 0; c < 2; ++c) {
                float& s = x[2 * i + c];
                low_[c] += a * (s - low_[c]);
                top_[c] += b * (s - top_[c]);
                s = lo * low_[c] + mid * (top_[c] - low_[c]) + hi * (s - top_[c]);
            }
            const float level = std::max(std::fabs(x[2 * i]), std::fabs(x[2 * i + 1]));
            env_ += (level > env_ ? .01f : .0002f) * (level - env_);
            const float limit = .5f - .4f * p[COMP];
            float gain = 1;
            if (p[COMP] > 0 && env_ > limit) gain = std::pow(env_ / limit, -.7f);
            gain *= 1 + p[COMP];  // make-up
            x[2 * i] *= gain; x[2 * i + 1] *= gain;
            mono[i] = wet[i] = .5f * (x[2 * i] + x[2 * i + 1]);
        }
        verb_.process(wet, n, sr, Effect::REVERB, .6f, 1.f);
        for (int i = 0; i < n; ++i)
            for (int c = 0; c < 2; ++c) x[2 * i + c] = (x[2 * i + c] + p[VERB] * (wet[i] - mono[i])) * p[VOLUME];
    }
private:
    float low_[2] = {}, top_[2] = {}, env_ = 0;
    Effect verb_;
};
