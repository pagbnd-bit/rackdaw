#pragma once
// Per machine. Order must match Controls in Song.kt. Drums use only the last four.
enum Param { CUTOFF, RESONANCE, ATTACK, DECAY, SUSTAIN, RELEASE, OSC2, INTERVAL, LFO_RATE, LFO_DEPTH,
             LEVEL, PAN, MUTE, SOLO, FX1, FX1_A, FX1_B, FX2, FX2_A, FX2_B, FM, UNISON, BEND, FILTER_TYPE, ENVMOD, ACCENT, WAVE, LANES, DRUM_VOL = LANES, DRUM_TUNE = DRUM_VOL + 8, DRUM_DECAY = DRUM_TUNE + 8,
             WT_A = DRUM_DECAY + 8, WT_B, WT_LFO, SUB, FENV_A, FENV_D, FENV_S, FENV_R, FENV_AMT, MOD,  // MOD: 4 x source, target, amount
             SEND = MOD + 12, DUCK, PARAM_COUNT };
constexpr float kDefault(int i) {
    constexpr float sound[LANES] = {3000, 0, .005f, .2f, 1, .15f, 0, 0, 4, 0, 1, 0, 0, 0, 0, .5f, .5f, 0, .5f, .5f, 0, 0, 0, 0,
                                    .5f, .5f, 0};
    if (i >= FENV_A) return i == FENV_A ? .005f : i == FENV_D ? .4f : i == FENV_R ? .3f : 0.f;
    if (i >= WT_A) return i == WT_A ? .66f : i == WT_B ? 1.f : 0.f;
    return i < LANES ? sound[i] : i < DRUM_TUNE || i >= DRUM_DECAY ? 1.f : 0.f;
}
