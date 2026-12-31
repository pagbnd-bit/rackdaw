#pragma once
// Per machine. Order must match Controls in Song.kt. Drums use only the last four.
enum Param { CUTOFF, RESONANCE, ATTACK, DECAY, SUSTAIN, RELEASE, OSC2, INTERVAL, LFO_RATE, LFO_DEPTH,
             LEVEL, PAN, MUTE, SOLO, FX1, FX1_A, FX1_B, FX2, FX2_A, FX2_B, FM, UNISON, BEND, FILTER_TYPE, ENVMOD, ACCENT, WAVE, PARAM_COUNT };
constexpr float kDefaults[PARAM_COUNT] = {3000, 0, .005f, .2f, 1, .15f, 0, 0, 4, 0, 1, 0, 0, 0, 0, .5f, .5f, 0, .5f, .5f, 0, 0, 0, 0, .5f, .5f, 0};
