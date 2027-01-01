#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>
#include "params.h"

// StringSynth: Karplus-Strong. A burst of noise circulates in a delay one period long.
class Strings {
public:
    void reset() { for (auto& v : voices_) { v.alive = v.on = false; } }
    void noteOn(int n, int velocity, int gate) {
        Voice* pick = &voices_[0];  // a silent string, otherwise the oldest
        for (auto& v : voices_) if ((!v.alive && pick->alive) || (v.alive == pick->alive && v.age < pick->age)) pick = &v;
        pick->note = n; pick->gate = gate; pick->amp = velocity / 100.f; pick->age = ++count_;
        pick->on = pick->alive = pick->fresh = true;
    }
    void noteOff(int n) { for (auto& v : voices_) if (v.gate < 0 && v.note == n) v.on = false; }
    void releaseSequenced() { for (auto& v : voices_) if (v.gate >= 0) v.on = false; }
    void render(float* out, int frames, float sr, const float* p) {
        // CUTOFF = brightness, RESONANCE = pick position, DECAY = ring time, RELEASE = damping time.
        const float bright = .5f + .49f * std::log(p[CUTOFF] / 100.f) / std::log(80.f);
        for (auto& v : voices_) {
            if (!v.alive) continue;
            const float freq = 440.f * std::pow(2.f, (v.note - 69 + p[BEND]) / 12.f);
            const float period = std::max(2.f, std::min(sr / freq - (1 - bright), kSize - 2.f));
            if (v.fresh) pluck(v, static_cast<int>(period) + 1, bright, p[RESONANCE]);
            const float ring = std::pow(.001f, 1.f / (freq * (.3f + 3.f * p[DECAY])));
            const float damp = std::pow(.001f, 1.f / (freq * p[RELEASE]));
            float peak = 0;
            for (int i = 0; i < frames; ++i) {
                if (v.gate == 0) v.on = false; else if (v.gate > 0) --v.gate;
                float at = v.w - period;
                if (at < 0) at += kSize;
                const int a = static_cast<int>(at);
                const float y = v.line[a % kSize] + (at - a) * (v.line[(a + 1) % kSize] - v.line[a % kSize]);
                v.line[v.w] = (v.on ? ring : damp) * (bright * y + (1 - bright) * v.last);
                v.last = y;
                v.w = (v.w + 1) % kSize;
                out[i] += .35f * v.amp * y;
                peak = std::max(peak, std::fabs(y));
            }
            if (peak < .0005f && frames > period) v.alive = false;
            else if (peak < .0005f && !v.on) v.alive = false;
        }
    }
private:
    static constexpr int kSize = 4096;
    struct Voice {
        std::vector<float> line = std::vector<float>(kSize);
        int note = 0, gate = -1, w = 0;
        unsigned age = 0;
        float amp = 0, last = 0;
        bool on = false, alive = false, fresh = false;
    };
    void pluck(Voice& v, int length, float bright, float position) {
        std::fill(v.line.begin(), v.line.end(), 0.f);
        float smooth = 0;
        for (int i = 0; i < length; ++i) {
            seed_ ^= seed_ << 13; seed_ ^= seed_ >> 17; seed_ ^= seed_ << 5;
            smooth += bright * (seed_ / 2147483648.f - 1 - smooth);
            v.line[i] = smooth;
        }
        // Plucking part way along the string removes some harmonics.
        const int offset = static_cast<int>(length * .5f * position);
        if (offset > 0) for (int i = length - 1; i >= offset; --i) v.line[i] = .7f * (v.line[i] - v.line[i - offset]);
        v.w = length % kSize; v.last = 0; v.fresh = false;
    }
    Voice voices_[12];
    uint32_t seed_ = 12345;
    unsigned count_ = 0;
};
