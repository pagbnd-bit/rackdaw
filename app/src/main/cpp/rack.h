#pragma once
#include <algorithm>
#include <atomic>
#include "drums.h"
#include "effects.h"
#include "master.h"
#include "params.h"
#include "synth.h"

// 14 machine slots sharing one clock, mixed to stereo through a peak limiter.
// Atomics are written by the UI thread and read by the audio thread.
class Rack {
public:
    static constexpr int kSlots = 14, kSteps = 16, kPatterns = 64, kMaxLength = 8, kBars = 64;
    static constexpr int kNotes = 6;  // notes that can start on one step
    static constexpr int kCells = kSteps * kMaxLength * kPatterns * kNotes;
    // Synth cell: note | length in steps << 8 | velocity << 16. Drum cell (first only): channel mask.
    enum Type { EMPTY, SYNTH, DRUMS, PCM, BASS, STRINGS };
    // Automation positions per knob: 64 patterns of 128 steps, then 64 song bars of 16.
    static constexpr int kSongAt = 8192, kPoints = kSongAt + kBars * kSteps;
    struct Slot {
        // NaN means no automation point (lanes) or "follow the knob" (held).
        std::atomic<float> lanes[LANES * kPoints], held[PARAM_COUNT];
        std::atomic<int> type{EMPTY}, selected{0}, cells[kCells], lengths[kPatterns], song[kBars];  // song: pattern * 8 + bar, or -1
        std::atomic<float> params[PARAM_COUNT];
        Synth synth; Drums drums; Effect fx[2];
        float left = 0, right = 0; bool live = false;
    };
    Slot slots[kSlots];
    std::atomic<float> tempo{120}, swing{0}, master[MASTER_COUNT];  // swing 0..0.5
    std::atomic<bool> playing{false}, songMode{false};
    std::atomic<int> position{-1};

    Rack() {
        for (int i = 0; i < MASTER_COUNT; ++i) master[i].store(kMasterDefaults[i]);
        for (auto& s : slots) {
            for (auto& c : s.cells) c.store(0);
            for (auto& b : s.song) b.store(-1);
            for (auto& n : s.lengths) n.store(1);
            for (auto& v : s.lanes) v.store(NAN);
            for (auto& v : s.held) v.store(NAN);
            for (int i = 0; i < PARAM_COUNT; ++i) s.params[i].store(kDefault(i));
        }
    }
    void prepare(float sr) {
        sr_ = sr; step_ = bar_ = -1; wait_ = 0; limit_ = 1; position.store(-1);
        chain_.reset();
        for (auto& s : slots) { s.synth.setSampleRate(sr); s.drums.reset(); s.live = false; for (auto& f : s.fx) f.reset(); for (auto& v : s.held) v.store(NAN); }
    }
    int songLength() const {
        for (int b = kBars - 1; b >= 0; --b)
            for (auto& s : slots) if (s.type.load() != EMPTY && s.song[b].load() >= 0) return b + 1;
        return 0;
    }
    void process(float* out, int frames) {
        for (int done = 0; done < frames;) {
            int n = std::min(256, frames - done);
            if (!playing.load()) {
                for (auto& s : slots) { s.synth.releaseSequenced(); for (auto& v : s.held) v.store(NAN); }
                step_ = bar_ = -1; wait_ = 0; position.store(-1);
            } else {
                if (wait_ <= 0) tick();
                n = std::min(n, std::max(1, static_cast<int>(wait_)));
                wait_ -= n;
            }
            mix(out + 2 * done, n);
            done += n;
        }
    }
    // Copy of the song for offline rendering. Call while samples cannot change.
    std::unique_ptr<Rack> copy() const {
        auto r = std::make_unique<Rack>();
        r->tempo.store(tempo.load());
        r->swing.store(swing.load());
        for (int i = 0; i < MASTER_COUNT; ++i) r->master[i].store(master[i].load());
        for (int k = 0; k < kSlots; ++k) {
            const Slot& a = slots[k]; Slot& b = r->slots[k];
            b.type.store(a.type.load());
            b.synth.bank = a.synth.bank;
            for (int i = 0; i < kPatterns; ++i) b.lengths[i].store(a.lengths[i].load());
            for (int i = 0; i < kCells; ++i) b.cells[i].store(a.cells[i].load());
            for (int i = 0; i < kBars; ++i) b.song[i].store(a.song[i].load());
            for (int i = 0; i < PARAM_COUNT; ++i) b.params[i].store(a.params[i].load());
            for (int i = 0; i < LANES * kPoints; ++i) b.lanes[i].store(a.lanes[i].load());
            for (int c = 0; c < 8; ++c) b.drums.sample[c] = a.drums.sample[c];
        }
        return r;
    }
private:
    void tick() {
        const bool song = songMode.load();
        step_ = (step_ + 1) % kSteps;
        if (step_ == 0) bar_ = (bar_ + 1) % (song ? std::max(1, songLength()) : 840);  // 840 fits lengths 1-8
        position.store(bar_ * kSteps + step_);
        const double length = sr_ * 15.0 / tempo.load();
        // Swing lengthens every first 16th and shortens every second, so bars keep their length.
        wait_ += length * (1 + (step_ % 2 == 0 ? 1 : -1) * swing.load());
        for (auto& s : slots) {
            int p = s.selected.load(), bar = bar_ % s.lengths[p].load();
            if (song) { const int v = s.song[bar_].load(); p = v < 0 ? -1 : v / kMaxLength; bar = v % kMaxLength; }
            if (s.type.load() == EMPTY) continue;
            if (p >= 0) follow(s, (p * kMaxLength + bar) * kSteps + step_);
            if (song) follow(s, kSongAt + bar_ * kSteps + step_);
            if (p < 0) continue;
            const int at = ((p * kMaxLength + bar) * kSteps + step_) * kNotes;
            s.synth.sampled = s.type.load() == PCM; s.synth.bass = s.type.load() == BASS; s.synth.pluck = s.type.load() == STRINGS;
            { const float u = s.held[UNISON].load(); s.synth.unison = std::isnan(u) ? s.params[UNISON].load() : u; }
            if (s.type.load() == DRUMS) { s.drums.trigger(s.cells[at].load()); continue; }
            for (int n = 0; n < kNotes; ++n) {
                const int c = s.cells[at + n].load();
                if (c != 0) s.synth.noteOn(c & 127, c >> 16, static_cast<int>((((c >> 8) & 255) - .25) * length));
            }
        }
    }
    // A point holds until the next one. Song points override pattern points.
    static void follow(Slot& s, int at) {
        for (int i = 0; i < LANES; ++i) {
            const float v = s.lanes[i * kPoints + at].load();
            if (!std::isnan(v)) s.held[i].store(v);
        }
    }
    void mix(float* out, int n) {
        std::fill(out, out + 2 * n, 0.f);
        bool solo = false;
        for (auto& s : slots) solo = solo || (s.type.load() != EMPTY && s.params[SOLO].load() > .5f);
        for (auto& s : slots) {
            const int type = s.type.load();
            if (type == EMPTY) {
                if (s.live) { s.synth.reset(); s.drums.reset(); s.live = false; for (auto& f : s.fx) f.reset(); }
                continue;
            }
            float p[PARAM_COUNT], mono[256] = {};
            for (int i = 0; i < PARAM_COUNT; ++i) { const float v = s.held[i].load(); p[i] = std::isnan(v) ? s.params[i].load() : v; }
            s.synth.sampled = type == PCM; s.synth.bass = type == BASS; s.synth.pluck = type == STRINGS;
            if (type != DRUMS) s.synth.render(mono, n, p);
            else s.drums.add(mono, n, sr_, p + DRUM_VOL);
            for (int f = 0; f < 2; ++f) {
                const float* c = p + (f == 0 ? FX1 : FX2);
                s.fx[f].process(mono, n, sr_, static_cast<int>(c[0]), c[1], c[2]);
            }
            const float level = p[MUTE] > .5f || (solo && p[SOLO] < .5f) ? 0.f : p[LEVEL];
            const float l = level * std::min(1.f, 1 - p[PAN]), r = level * std::min(1.f, 1 + p[PAN]);
            if (!s.live) { s.left = l; s.right = r; s.live = true; }
            for (int i = 0; i < n; ++i) {
                s.left += .005f * (l - s.left); s.right += .005f * (r - s.right);
                out[2 * i] += mono[i] * s.left; out[2 * i + 1] += mono[i] * s.right;
            }
        }
        float m[MASTER_COUNT];
        for (int i = 0; i < MASTER_COUNT; ++i) m[i] = master[i].load();
        chain_.process(out, n, sr_, m);
        for (int i = 0; i < n; ++i) {
            const float peak = std::max(std::fabs(out[2 * i]), std::fabs(out[2 * i + 1]));
            limit_ += .0002f * (1 - limit_);
            if (peak * limit_ > .98f) limit_ = .98f / peak;
            out[2 * i] *= limit_; out[2 * i + 1] *= limit_;
        }
    }
    float sr_ = 48000, limit_ = 1;
    MasterChain chain_;
    int step_ = -1, bar_ = -1;
    double wait_ = 0;
};

// The whole song as stereo 16-bit at 48 kHz with a short tail; empty if nothing is arranged.
inline std::vector<int16_t> bounce(Rack& r) {
    const int bars = r.songLength();
    if (bars == 0) return {};
    const int body = static_cast<int>(bars * 16 * (48000 * 15.0 / r.tempo.load())) - 1, total = body + 3 * 48000;  // room for echoes to fade
    std::vector<float> mix(2 * total);
    r.prepare(48000); r.songMode.store(true); r.playing.store(true);
    r.process(mix.data(), body);
    r.playing.store(false);
    r.process(mix.data() + 2 * body, total - body);
    std::vector<int16_t> pcm(mix.size());
    for (size_t i = 0; i < mix.size(); ++i)
        pcm[i] = static_cast<int16_t>(std::max(-1.f, std::min(1.f, mix[i])) * 32767);
    return pcm;
}
