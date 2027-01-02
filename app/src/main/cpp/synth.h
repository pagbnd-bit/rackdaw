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
    bool table = false;  // WaveSynth: oscillators morph sine, triangle, saw, square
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
            float add[6] = {};  // modulation of wave A, wave B, cutoff, pitch, level, FM
            for (int i = 0; i < frames; ++i) {
                // The filter envelope and modulation routes are worked out every sample block of 16.
                if (table && i % 16 == 0) {
                    const float dt = 16.f / sr_;
                    if (!v.on) v.fenv = std::max(0.f, v.fenv - dt / p[FENV_R]);
                    else if (!v.peaked) { v.fenv += dt / p[FENV_A]; if (v.fenv >= 1) { v.fenv = 1; v.peaked = true; } }
                    else v.fenv = std::max(p[FENV_S], v.fenv - dt * (1 - p[FENV_S]) / p[FENV_D]);
                    const float source[6] = {0, std::sin(6.2831853f * lfo), v.fenv, std::min(1.f, v.amp),
                                             (v.note - 60) / 36.f, v.env};
                    for (float& a : add) a = 0;
                    for (int route = 0; route < 4; ++route) {
                        const float* m = p + MOD + route * 3;
                        add[std::max(0, std::min(5, static_cast<int>(m[1])))] +=
                            source[std::max(0, std::min(5, static_cast<int>(m[0])))] * m[2];
                    }
                    add[2] += p[FENV_AMT] * v.fenv;
                }
                if (i % 16 == 0) {  // filter coefficients, updated often enough for the LFO
                    const float sweep = std::pow(2.f, 2.f * p[LFO_DEPTH] * std::sin(6.2831853f * lfo));
                    const float hz = std::max(20.f, std::min(p[CUTOFF] * sweep * std::pow(2.f, 5.f * add[2]), sr_ * 0.45f));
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
                if (add[5] > 0) { v.mod += inc2; v.mod -= std::floor(v.mod); fm += 3.f * add[5] * std::sin(6.2831853f * v.mod); }
                const float shift = add[3] != 0 ? std::pow(2.f, add[3]) : 1.f;
                const float inc = std::max(0.f, std::min(.45f, inc1 * fm * shift));
                float wt = 0;
                if (table) {
                    const float sweep = p[WT_LFO] * .5f * std::sin(6.2831853f * lfo);
                    wt = morph(v.p1, inc, p[WT_A] + sweep + add[0]) + p[OSC2] * morph(v.p2, inc2 * shift, p[WT_B] + sweep + add[1]);
                    v.sub += .5f * inc; v.sub -= std::floor(v.sub);
                    wt = wt / (1.f + p[OSC2]) + p[SUB] * std::sin(6.2831853f * v.sub);
                }
                const float x = table ? wt : v.zone ? play(v, v.step * bend * fm)
                    : (saw(v.p1, inc) + p[OSC2] * saw(v.p2, inc2)) / (1.f + p[OSC2]);
                const float v3 = x - v.ic2, v1 = a1 * v.ic1 + a2 * v3, v2 = v.ic2 + a2 * v.ic1 + a3 * v3;
                v.ic1 = 2.f * v1 - v.ic1; v.ic2 = 2.f * v2 - v.ic2;
                const float high = x - k * v1 - v2;
                const float y = type == 1 ? high : type == 2 ? v1 : type == 3 ? high + v2 : v2;
                out[i] += 0.3f * v.amp * v.env * y * std::max(0.f, 1.f + add[4]);
            }
        }
        lfo_ += p[LFO_RATE] * frames / sr_; lfo_ -= std::floor(lfo_);
    }
private:
    struct Voice {
        float freq = 0, env = 0, amp = 0, ic1 = 0, ic2 = 0, p1 = 0, p2 = 0, mod = 0, sub = 0, fenv = 0, target = 0;
        int note = -1, gate = -1;
        bool on = false, attacking = false, peaked = false;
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
    float morph(float& t, float inc, float pos) const {
        const float s = saw(t, inc);  // advances t
        pos = std::max(0.f, std::min(1.f, pos));
        if (bank && bank->data.size() >= 2048) {  // imported table: frames of 2048 samples
            const int frames = static_cast<int>(bank->data.size() / 2048);
            const float at = pos * (frames - 1), n = t * 2048;
            const int f = static_cast<int>(at), i = static_cast<int>(n) & 2047, j = (i + 1) & 2047;
            auto read = [&](int frame) {
                const float* w = bank->data.data() + std::min(frame, frames - 1) * 2048;
                return w[i] + (n - static_cast<int>(n)) * (w[j] - w[i]);
            };
            const float a = read(f);
            return a + (at - f) * (read(f + 1) - a);
        }
        pos *= 3.f;
        const float sine = std::sin(6.2831853f * t), tri = 4.f * std::fabs(t - .5f) - 1.f;
        if (pos < 1) return sine + pos * (tri - sine);
        if (pos < 2) return tri + (pos - 1) * (s - tri);
        float other = t + .5f - inc; other -= std::floor(other);
        const float square = .8f * (s - saw(other, inc));
        return s + (pos - 2) * (square - s);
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
