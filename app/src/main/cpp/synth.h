#pragma once
#include <algorithm>
#include <cmath>
#include <memory>
#include <vector>
#include "params.h"
#include "strings.h"

struct Zone { int lo, hi, velLo, velHi, root; float cents, gain; int start, end, loopStart, loopEnd; float rate; bool loop; };
struct Bank { std::vector<float> data; std::vector<Zone> zones; };

// With a bank (PCMSynth) the oscillators are replaced by samples. Voices, each: two saws -> resonant low-pass -> ADSR. One LFO moves every cutoff.
class Synth {
public:
    void setSampleRate(float sr) { sr_ = sr; reset(); }
    void reset() { for (auto& v : voices_) v = Voice(); lfo_ = 0; strings_.reset(); }
    // Set only while audio is stopped: voices point into the bank.
    std::shared_ptr<const Bank> bank;
    float unison = 0;  // detune amount for new notes; 0 is off
    bool sampled = false;
    bool pluck = false;  // StringSynth
    bool bass = false;  // BassLine: one voice with slide and accent  // true for PCMSynth, which is silent until a sound is loaded
    // gate is the length in samples, or -1 to hold until noteOff (the on-screen keyboard).
    void noteOn(int n, int velocity = 100, int gate = -1) {
        if (pluck) { strings_.noteOn(n, velocity, gate); return; }
        if (bass) {  // a note that starts while another still sounds slides into it
            Voice& v = voices_[0];
            if (!v.on) { v = Voice(); v.freq = 440.f * std::pow(2.f, (n - 69) / 12.f); v.fenv = 1; }
            v.on = true; v.note = n; v.gate = gate; v.amp = velocity / 100.f;
            v.target = 440.f * std::pow(2.f, (n - 69) / 12.f);
            return;
        }
        if (!sampled) { start(n, velocity, gate, nullptr); return; }
        if (!bank) return;
        int layers = 0;  // two, so stereo pairs both sound
        for (const auto& z : bank->zones)
            if (layers < 2 && n >= z.lo && n <= z.hi && velocity >= z.velLo && velocity <= z.velHi) {
                start(n, velocity, gate, &z); ++layers;
            }
    }
    void noteOff(int n) { strings_.noteOff(n); for (auto& v : voices_) if (v.gate < 0 && v.note == n) v.on = false; }
    void releaseSequenced() { strings_.releaseSequenced(); for (auto& v : voices_) if (v.gate >= 0) v.on = false; }
    void render(float* out, int frames, const float* p) {
        std::fill(out, out + frames, 0.f);
        if (pluck) { strings_.render(out, frames, sr_, p); return; }
        if (bass) { renderBass(out, frames, p); return; }
        const float attack = 1.f / (p[ATTACK] * sr_), decay = (1.f - p[SUSTAIN]) / (p[DECAY] * sr_);
        const float release = 1.f / (p[RELEASE] * sr_), k = 2.f - 1.85f * p[RESONANCE];
        const float bend = std::pow(2.f, p[BEND] / 12.f);
        const int type = static_cast<int>(p[FILTER_TYPE]);
        const float detune = std::pow(2.f, (p[INTERVAL] + 0.07f) / 12.f);
        for (auto& v : voices_) {
            if (!v.on && v.env <= 0) continue;
            const float inc1 = v.freq * bend / sr_, inc2 = inc1 * detune;
            float a1 = 0, a2 = 0, a3 = 0, lfo = lfo_;
            for (int i = 0; i < frames; ++i) {
                if (i % 16 == 0) {  // filter coefficients, updated often enough for the LFO
                    const float sweep = std::pow(2.f, 2.f * p[LFO_DEPTH] * std::sin(6.2831853f * lfo));
                    const float hz = std::max(20.f, std::min(p[CUTOFF] * sweep, sr_ * 0.45f));
                    const float g = std::tan(3.14159265f * hz / sr_);
                    a1 = 1.f / (1.f + g * (g + k)); a2 = g * a1; a3 = g * a2;
                }
                lfo += p[LFO_RATE] / sr_; lfo -= std::floor(lfo);
                if (v.gate == 0) v.on = false;
                else if (v.gate > 0) --v.gate;
                if (!v.on) v.env = std::max(0.f, v.env - release);
                else if (v.attacking) { v.env += attack; if (v.env >= 1.f) { v.env = 1.f; v.attacking = false; } }
                else v.env = v.env > p[SUSTAIN] ? std::max(p[SUSTAIN], v.env - decay) : p[SUSTAIN];
                // Frequency modulation by a sine at the second oscillator's pitch.
                float fm = 1.f;
                if (p[FM] > 0) {
                    v.mod += inc2; v.mod -= std::floor(v.mod);
                    fm = std::max(0.f, 1.f + 3.f * p[FM] * std::sin(6.2831853f * v.mod));
                }
                const float inc = std::min(.45f, inc1 * fm);
                const float x = v.zone ? play(v, v.step * bend * fm)
                    : (saw(v.p1, inc) + p[OSC2] * saw(v.p2, inc2)) / (1.f + p[OSC2]);
                const float v3 = x - v.ic2, v1 = a1 * v.ic1 + a2 * v3, v2 = v.ic2 + a2 * v.ic1 + a3 * v3;
                v.ic1 = 2.f * v1 - v.ic1; v.ic2 = 2.f * v2 - v.ic2;
                const float high = x - k * v1 - v2;
                const float y = type == 1 ? high : type == 2 ? v1 : type == 3 ? high + v2 : v2;
                out[i] += 0.3f * v.amp * v.env * y;
            }
        }
        lfo_ += p[LFO_RATE] * frames / sr_; lfo_ -= std::floor(lfo_);
    }
private:
    struct Voice {
        float freq = 0, env = 0, amp = 0, ic1 = 0, ic2 = 0, p1 = 0, p2 = 0, mod = 0, fenv = 0, target = 0;
        int note = -1, gate = -1;
        bool on = false, attacking = false;
        const Zone* zone = nullptr;
        double pos = 0, step = 0;
        float loudness() const { return on ? 1.f + env : env; }
    };
    void start(int n, int velocity, int gate, const Zone* z) {
        if (unison <= 0) { voice(n, velocity, gate, z, 0, 1); return; }
        for (int u = -1; u <= 1; ++u) voice(n, velocity, gate, z, u * 30.f * unison, .6f);
    }
    void voice(int n, int velocity, int gate, const Zone* z, float cents, float level) {
        Voice* pick = &voices_[0];  // a silent voice, otherwise the quietest
        for (auto& v : voices_) if (v.loudness() < pick->loudness()) pick = &v;
        *pick = Voice();
        pick->on = pick->attacking = true;
        pick->note = n; pick->gate = gate; pick->amp = level * velocity / 100.f;
        pick->freq = 440.f * std::pow(2.f, (n - 69 + cents / 100.f) / 12.f);
        if (z) {
            pick->zone = z; pick->pos = z->start; pick->amp *= z->gain;
            pick->step = z->rate * std::pow(2.0, (n - z->root) / 12.0 + (z->cents + cents) / 1200.0) / sr_;
        }
    }
    float play(Voice& v, double step) const {
        const Zone& z = *v.zone;
        if (z.loop && v.pos >= z.loopEnd) v.pos = z.loopStart + std::fmod(v.pos - z.loopStart, z.loopEnd - z.loopStart);
        const int i = static_cast<int>(v.pos);
        if (i + 1 >= z.end) { v.on = false; v.env = 0; return 0; }
        const float a = bank->data[i], b = bank->data[i + 1];
        const float frac = static_cast<float>(v.pos - i);
        v.pos += step;
        return 2.f * (a + frac * (b - a));
    }
    void renderBass(float* out, int frames, const float* p) {
        Voice& v = voices_[0];
        if (!v.on && v.env <= 0) return;
        const bool accent = v.amp >= 1.2f;  // "Hard" velocity
        const float push = accent ? p[ACCENT] : 0.f, k = 2.f - 1.9f * p[RESONANCE];
        const float glide = 1.f - std::exp(-1.f / (.025f * sr_)), fall = std::exp(-1.f / (p[DECAY] * sr_));
        const float bend = std::pow(2.f, p[BEND] / 12.f);
        float a1 = 0, a2 = 0, a3 = 0;
        for (int i = 0; i < frames; ++i) {
            if (v.gate == 0) v.on = false; else if (v.gate > 0) --v.gate;
            v.env = v.on ? std::min(1.f, v.env + 1.f / (.003f * sr_)) : std::max(0.f, v.env - 1.f / (.01f * sr_));
            v.freq += glide * (v.target - v.freq);
            v.fenv *= fall;
            if (i % 16 == 0) {
                const float hz = std::min(p[CUTOFF] * std::pow(2.f, 4.f * (p[ENVMOD] + .5f * push) * v.fenv), sr_ * .45f);
                const float g = std::tan(3.14159265f * hz / sr_);
                a1 = 1.f / (1.f + g * (g + k)); a2 = g * a1; a3 = g * a2;
            }
            const float inc = v.freq * bend / sr_;
            float x = saw(v.p1, inc);
            if (p[WAVE] > .5f) {  // square: the difference of two saws half a cycle apart
                float other = v.p1 + .5f - inc; other -= std::floor(other);
                x = .7f * (x - saw(other, inc));
            }
            const float v3 = x - v.ic2, v1 = a1 * v.ic1 + a2 * v3, v2 = v.ic2 + a2 * v.ic1 + a3 * v3;
            v.ic1 = 2.f * v1 - v.ic1; v.ic2 = 2.f * v2 - v.ic2;
            out[i] = .3f * (1.f + push) * v.env * v2;
        }
    }
    // PolyBLEP saw: smooths the jump to reduce aliasing.
    static float saw(float& t, float inc) {
        t += inc; if (t >= 1.f) t -= 1.f;
        float v = 2.f * t - 1.f;
        if (t < inc) { const float u = t / inc; v -= u + u - u * u - 1.f; }
        else if (t > 1.f - inc) { const float u = (t - 1.f) / inc; v -= u * u + u + u + 1.f; }
        return v;
    }
    Voice voices_[32];
    Strings strings_;
    float sr_ = 48000, lfo_ = 0;
};
