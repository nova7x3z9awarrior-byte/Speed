#include "EffectsChain.h"
#include "DspMath.h"
#include <algorithm>
#include <cmath>

namespace musicspeed {

void EffectsChain::CombFilter::init(int size) {
    buf.assign(std::max(1, size), 0.0f);
    pos = 0;
    filterStore = 0.0f;
}

void EffectsChain::CombFilter::clear() {
    std::fill(buf.begin(), buf.end(), 0.0f);
    pos = 0;
    filterStore = 0.0f;
}

float EffectsChain::CombFilter::process(float input, float feedback, float damp1, float damp2) {
    const float output = buf[pos];
    filterStore = (output * damp2) + (filterStore * damp1);
    buf[pos] = input + (filterStore * feedback);
    if (++pos >= static_cast<int>(buf.size())) pos = 0;
    return output;
}

void EffectsChain::AllpassFilter::init(int size) {
    buf.assign(std::max(1, size), 0.0f);
    pos = 0;
}

void EffectsChain::AllpassFilter::clear() {
    std::fill(buf.begin(), buf.end(), 0.0f);
    pos = 0;
}

float EffectsChain::AllpassFilter::process(float input) {
    const float bufOut = buf[pos];
    const float output = -input + bufOut;
    buf[pos] = input + (bufOut * 0.5f);
    if (++pos >= static_cast<int>(buf.size())) pos = 0;
    return output;
}

void EffectsChain::prepare(double sampleRate) {
    sampleRate_ = std::max(8000.0, sampleRate);
    const double scale = sampleRate_ / 44100.0;
    static constexpr int combTunings[kNumCombs] = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
    static constexpr int allpassTunings[kNumAllpasses] = {556, 441, 341, 225};
    constexpr int stereoSpread = 23;

    for (int i = 0; i < kNumCombs; ++i) {
        combsL_[i].init(static_cast<int>(combTunings[i] * scale));
        combsR_[i].init(static_cast<int>((combTunings[i] + stereoSpread) * scale));
    }
    for (int i = 0; i < kNumAllpasses; ++i) {
        allpassL_[i].init(static_cast<int>(allpassTunings[i] * scale));
        allpassR_[i].init(static_cast<int>((allpassTunings[i] + stereoSpread) * scale));
    }

    reset();
}

void EffectsChain::reset() {
    for (auto& c : combsL_) c.clear();
    for (auto& c : combsR_) c.clear();
    for (auto& a : allpassL_) a.clear();
    for (auto& a : allpassR_) a.clear();
}

void EffectsChain::setReverbParams(const ReverbParams& params) {
    params_ = params;
}

void EffectsChain::processStereoInterleaved(float* buffer, int numFrames) {
    if (!buffer || numFrames <= 0) return;

    if (!params_.enabled) {
        for (int i = 0; i < numFrames * 2; ++i) {
            buffer[i] = clampf(buffer[i], -1.0f, 1.0f);
        }
        return;
    }

    const float roomFeedback = clampf(params_.roomSize, 0.0f, 1.0f) * 0.28f + 0.70f;
    const float damp1 = clampf(params_.damping, 0.0f, 1.0f) * 0.4f;
    const float damp2 = 1.0f - damp1;
    const float reverbWet = clampf(params_.mix, 0.0f, 1.0f);
    const float dryGain = 1.0f - reverbWet * 0.25f;

    for (int i = 0; i < numFrames; ++i) {
        const float l = buffer[i * 2];
        const float r = buffer[i * 2 + 1];
        const float monoIn = (l + r) * 0.015f;

        float outL = 0.0f;
        float outR = 0.0f;
        for (int c = 0; c < kNumCombs; ++c) {
            outL += combsL_[c].process(monoIn, roomFeedback, damp1, damp2);
            outR += combsR_[c].process(monoIn, roomFeedback, damp1, damp2);
        }
        for (int a = 0; a < kNumAllpasses; ++a) {
            outL = allpassL_[a].process(outL);
            outR = allpassR_[a].process(outR);
        }

        buffer[i * 2] = softClip(l * dryGain + outL * reverbWet);
        buffer[i * 2 + 1] = softClip(r * dryGain + outR * reverbWet);
    }
}

} // namespace musicspeed
