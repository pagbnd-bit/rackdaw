#pragma once
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

struct Sample { std::vector<float> data; float rate; bool custom = false; };
using SamplePtr = std::shared_ptr<const Sample>;

// Generated sounds. 0-7 are the channel defaults; the names are in Kit.kt.
constexpr int kSounds = 24;
inline SamplePtr builtIn(int d) {
    static constexpr float length[kSounds] = {.35f, .2f, .05f, .18f, .3f, .25f, .04f, .2f,
        .9f, .25f, .14f, .35f, .09f, .8f, 1.2f, .18f, .28f, .06f, .09f, .25f, 1.4f, .22f, .35f, .18f};
    auto s = std::make_shared<Sample>();
    s->rate = 48000; s->data.resize(static_cast<size_t>(length[d] * 48000));
    uint32_t seed = 22222; float last = 0, phase = 0;
    for (size_t i = 0; i < s->data.size(); ++i) {
        const float t = i / 48000.f, left = 1 - t / length[d], tau = 6.2831853f;
        seed ^= seed << 13; seed ^= seed >> 17; seed ^= seed << 5;
        const float white = seed / 2147483648.f - 1, high = white - last;
        last = white;
        float v = 0;
        switch (d) {
            case 0: phase += (50 + 120 * std::exp(-t * 35)) / 48000; v = .8f * std::sin(tau * phase); break;
            case 1: v = .35f * white + .25f * std::sin(tau * 190 * t); break;
            case 2: case 4: v = .2f * high; break;
            case 3: v = .4f * white * (t < .03f && std::fmod(t, .01f) > .005f ? .2f : 1.f); break;
            case 5: phase += (90 + 60 * std::exp(-t * 20)) / 48000; v = .6f * std::sin(tau * phase); break;
            case 6: v = .4f * std::sin(tau * 1700 * t); break;
            case 8: phase += (48 + 90 * std::exp(-t * 40)) / 48000; v = .9f * std::sin(tau * phase); break;
            case 9: phase += (55 + 250 * std::exp(-t * 60)) / 48000; v = std::tanh(3 * std::sin(tau * phase)) * .7f; break;
            case 10: v = .35f * high + .3f * std::sin(tau * 240 * t) * std::exp(-t * 30); break;
            case 11: v = .45f * white * std::exp(-t * 6) + .25f * std::sin(tau * 160 * t) * std::exp(-t * 20); break;
            case 12: v = .18f * high * std::min(1.f, t * 60); break;                                  // shaker
            case 13: v = .07f * high + .05f * (std::sin(tau * 3140 * t) + std::sin(tau * 5370 * t)); break;  // ride
            case 14: v = .2f * high + .1f * white; break;                                             // crash
            case 15: phase += (330 + 60 * std::exp(-t * 60)) / 48000; v = .5f * std::sin(tau * phase); break;
            case 16: phase += (210 + 50 * std::exp(-t * 50)) / 48000; v = .6f * std::sin(tau * phase); break;
            case 17: v = .45f * std::sin(tau * 2500 * t); break;                                      // clave
            case 18: v = .45f * high * std::exp(-t * 40) + (t > .012f ? .2f * white * std::exp(-t * 50) : 0); break;
            case 19: phase += (80 + 2000 * std::exp(-t * 25)) / 48000; v = .45f * std::sin(tau * phase); break;  // zap
            case 20: v = .8f * std::sin(tau * 42 * t) * std::min(1.f, t * 200); break;                // sub boom
            case 21: v = .15f * high * (.6f + .4f * std::sin(tau * 35 * t)) + .06f * std::sin(tau * 7000 * t); break;
            case 22: phase += (65 + 40 * std::exp(-t * 18)) / 48000; v = .65f * std::sin(tau * phase); break;
            case 23: phase += (160 + 90 * std::exp(-t * 20)) / 48000; v = .55f * std::sin(tau * phase); break;
            default: v = .15f * ((std::sin(tau * 540 * t) > 0 ? 1 : -1) + (std::sin(tau * 800 * t) > 0 ? 1 : -1));
        }
        s->data[i] = v * left * left * left;
    }
    return s;
}

// Eight one-shot sample channels. Change samples only while audio is stopped.
class Drums {
public:
    Drums() { for (int c = 0; c < 8; ++c) { sample[c] = builtIn(c); pos_[c] = -1; } }
    void reset() { for (auto& p : pos_) p = -1; }
    void resume(int c, double seconds) {
        const double at = seconds * sample[c]->rate;
        pos_[c] = at < sample[c]->data.size() ? at : -1;
    }
    void trigger(int mask) { for (int c = 0; c < 8; ++c) if (mask & (1 << c)) pos_[c] = 0; }
    // p: eight volumes, then eight tunings in semitones, then eight decays (1 = whole sample).
    void add(float* out, int frames, float sr, const float* p = nullptr) {
        for (int c = 0; c < 8; ++c) {
            if (pos_[c] < 0) continue;
            const auto& d = sample[c]->data;
            const double step = sample[c]->rate / sr * (p ? std::pow(2.0, p[8 + c] / 12.0) : 1.0);
            const float volume = p ? p[c] : 1.f, decay = p ? p[16 + c] : 1.f;
            const float seconds = .01f + decay * decay;  // time to fall to about a third
            const float fall = decay < 1 ? std::exp(-1.f / (seconds * sr)) : 1.f;
            float gain = volume * (decay < 1 ? std::exp(static_cast<float>(-pos_[c] / sample[c]->rate) / seconds) : 1.f);
            for (int i = 0; i < frames; ++i, pos_[c] += step) {
                const size_t n = static_cast<size_t>(pos_[c]);
                if (n + 1 >= d.size()) { pos_[c] = -1; break; }
                out[i] += gain * (d[n] + static_cast<float>(pos_[c] - n) * (d[n + 1] - d[n]));
                gain *= fall;
            }
        }
    }
    SamplePtr sample[8];
private:
    double pos_[8];
};
