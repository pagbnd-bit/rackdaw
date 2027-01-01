#pragma once
// Per machine. Order must match Controls in Song.kt. Drums use only the last four.
enum Param { CUTOFF, RESONANCE, ATTACK, DECAY, SUSTAIN, RELEASE, OSC2, INTERVAL, LFO_RATE, LFO_DEPTH,
             LEVEL, PAN, MUTE, SOLO, FX1, FX1_A, FX1_B, FX2, FX2_A, FX2_B, FM, UNISON, BEND, FILTER_TYPE, ENVMOD, ACCENT, WAVE, LANES, DRUM_VOL = LANES, DRUM_TUNE = DRUM_VOL + 8, DRUM_DECAY = DRUM_TUNE + 8,
             PARAM_COUNT = DRUM_DECAY + 8 };
constexpr float kDefault(int i) {
    constexpr float sound[LANES] = {3000, 0, .005f, .2f, 1, .15f, 0, 0, 4, 0, 1, 0, 0, 0, 0, .5f, .5f, 0, .5f, .5f, 0, 0, 0, 0,
                                    .5f, .5f, 0};
    return i < LANES ? sound[i] : i < DRUM_TUNE || i >= DRUM_DECAY ? 1.f : 0.f;
}
