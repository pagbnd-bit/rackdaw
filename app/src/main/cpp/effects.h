#pragma once
#include <algorithm>
#include <cmath>
#include <vector>

// One effect slot with two controls (a, b in 0..1). The buffer is allocated up front.
class Effect {
public:
    enum Type { NONE, DELAY, REVERB, DRIVE, FILTER, COMPRESSOR, CHORUS };
    void reset() {
        std::fill(buf_.begin(), buf_.end(), 0.f);
        pos_ = 0; low_ = band_ = env_ = lfo_ = 0;
        for (auto& i : at_) i = 0;
    }
    void process(float* x, int n, float sr, int type, float a, float b) {
        if (type != type_) { reset(); type_ = type; }
        const int size = static_cast<int>(buf_.size());
        for (int i = 0; i < n; ++i) {
            const float in = x[i];
            switch (type) {
                case DELAY: {  // a = time, b = feedback
                    const int d = std::max(1, static_cast<int>((.02f + .9f * a) * std::min(sr, 48000.f)));
                    const float echo = buf_[(pos_ - d + size) % size];
                    buf_[pos_] = in + echo * b * .85f;
                    pos_ = (pos_ + 1) % size;
                    x[i] = in + .5f * echo;
                    break;
                }
                case REVERB: {  // a = decay, b = mix. Four combs into one all-pass.
                    static constexpr int len[5] = {1557, 1617, 1491, 1422, 556};
                    float wet = 0;
                    for (int c = 0; c < 4; ++c) {
                        float& s = buf_[c * 2000 + at_[c]];
                        const float out = s;
                        s = in + out * (.7f + .27f * a);
                        at_[c] = (at_[c] + 1) % len[c];
                        wet += .25f * out;
                    }
                    float& s = buf_[8000 + at_[4]];
                    const float out = s - wet;
                    s = wet + s * .5f;
                    at_[4] = (at_[4] + 1) % len[4];
                    x[i] = in + b * out;
                    break;
                }
                case DRIVE: {  // a = amount, b = level
                    const float g = 1 + 20 * a;
                    x[i] = std::tanh(in * g) / std::tanh(g) * (.2f + .8f * b);
                    break;
                }
                case FILTER: {  // a = cutoff, b = resonance
                    const float f = 2 * std::sin(3.14159265f * std::min(60 * std::pow(130.f, a), sr / 7) / sr);
                    low_ += f * band_;
                    band_ += f * (in - low_ - (1.4f - 1.2f * b) * band_);
                    x[i] = low_;
                    break;
                }
                case COMPRESSOR: {  // a = squeeze, b = make-up gain
                    const float level = std::fabs(in);
                    env_ += (level > env_ ? .01f : .0002f) * (level - env_);
                    const float limit = .5f - .45f * a;
                    const float gain = env_ > limit ? std::pow(env_ / limit, -.75f) : 1.f;
                    x[i] = in * gain * (1 + 2 * b);
                    break;
                }
                case CHORUS: {  // a = speed, b = depth
                    lfo_ += (.1f + 3 * a) / sr; lfo_ -= std::floor(lfo_);
                    const float d = sr * (.012f + .008f * b * std::sin(6.2831853f * lfo_));
                    buf_[pos_] = in;
                    float r = pos_ - d; if (r < 0) r += size;
                    const int k = static_cast<int>(r) % size;
                    const float wet = buf_[k] + (r - std::floor(r)) * (buf_[(k + 1) % size] - buf_[k]);
                    pos_ = (pos_ + 1) % size;
                    x[i] = .7f * (in + wet);
                    break;
                }
                default: break;
            }
        }
    }
private:
    std::vector<float> buf_ = std::vector<float>(48000);
    int pos_ = 0, type_ = NONE, at_[5] = {};
    float low_ = 0, band_ = 0, env_ = 0, lfo_ = 0;
};
