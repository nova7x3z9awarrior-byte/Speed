#include "TimePitchProcessor.h"
#include "DspMath.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace musicspeed {

void TimePitchProcessor::prepare(double sampleRate, int /*maxOutputFrames*/) {
    sampleRate_ = std::max(8000.0, sampleRate);

    inBuf_.assign(kInputBufferCapacity * 2, 0.0f);
    wsolaOut_.assign(kWsolaOutCapacity * 2, 0.0f);
    overlapAccum_.assign(kWsolaWindowFrames * 2, 0.0f);

    // 75% Hann overlap (N=2048, H=512 -> sum of 4 overlapping Hann windows is 2.0).
    // Scaling by 0.25f instead of 0.5f yields exact unity (1.0) COLA gain with zero +6dB boost.
    wsolaHann_.resize(kWsolaWindowFrames);
    for (int i = 0; i < kWsolaWindowFrames; ++i) {
        wsolaHann_[i] = 0.25f * (1.0f - std::cos(kTwoPi * static_cast<float>(i) / static_cast<float>(kWsolaWindowFrames)));
    }

    reset();
}

void TimePitchProcessor::reset() {
    inAvailable_ = 0;
    wsolaReadPos_ = 0.0;
    wsolaOutAvailable_ = 0;
    resamplePhase_ = 0.0;
    std::fill(inBuf_.begin(), inBuf_.end(), 0.0f);
    std::fill(wsolaOut_.begin(), wsolaOut_.end(), 0.0f);
    std::fill(overlapAccum_.begin(), overlapAccum_.end(), 0.0f);
}

void TimePitchProcessor::setParameters(float tempoRatio, float pitchSemitones) {
    tempoRatio_ = clampf(tempoRatio, 0.15f, 5.0f);
    pitchSemitones_ = clampf(pitchSemitones, -24.0f, 24.0f);
}

static inline float cubicHermite(float ym1, float y0, float y1, float y2, float t) {
    const float c0 = y0;
    const float c1 = 0.5f * (y1 - ym1);
    const float c2 = ym1 - 2.5f * y0 + 2.0f * y1 - 0.5f * y2;
    const float c3 = 0.5f * (y2 - ym1) + 1.5f * (y0 - y1);
    return ((c3 * t + c2) * t + c1) * t + c0;
}

void TimePitchProcessor::runWsolaStep() {
    const float pitchRatio = std::pow(2.0f, pitchSemitones_ / 12.0f);
    const double wsolaRate = static_cast<double>(tempoRatio_) / static_cast<double>(pitchRatio);
    const double analysisHop = static_cast<double>(kWsolaSynthHop) * wsolaRate;

    const int basePos = static_cast<int>(std::floor(wsolaReadPos_));
    if (basePos + kWsolaWindowFrames + kWsolaSearchRadius >= inAvailable_) {
        return;
    }

    if (wsolaOutAvailable_ + kWsolaSynthHop >= kWsolaOutCapacity) {
        return;
    }

    // Coarse-to-fine normalized cross-correlation (NCC) on mid (L+R) signal
    // against the accumulated overlap tail for phase-coherent, non-robotic grain alignment.
    int bestOffset = 0;
    if (wsolaOutAvailable_ >= kWsolaSynthHop && basePos >= kWsolaSearchRadius) {
        const int corrLen = std::min(512, kWsolaSynthHop);

        auto evalNcc = [&](int cand, int step) -> double {
            double dot = 0.0;
            double normA = 1e-9;
            double normB = 1e-9;
            for (int k = 0; k < corrLen; k += step) {
                const float refM = overlapAccum_[k * 2] + overlapAccum_[k * 2 + 1];
                const float sigM = (inBuf_[(cand + k) * 2] + inBuf_[(cand + k) * 2 + 1]) * 0.75f;
                dot += static_cast<double>(refM) * sigM;
                normA += static_cast<double>(refM) * refM;
                normB += static_cast<double>(sigM) * sigM;
            }
            return dot / std::sqrt(normA * normB);
        };

        double bestCoarseCorr = -1e18;
        int bestCoarseOffset = 0;
        for (int delta = -kWsolaSearchRadius; delta <= kWsolaSearchRadius; delta += 4) {
            const int cand = basePos + delta;
            if (cand < 0 || cand + kWsolaWindowFrames >= inAvailable_) continue;
            const double ncc = evalNcc(cand, 2);
            if (ncc > bestCoarseCorr) {
                bestCoarseCorr = ncc;
                bestCoarseOffset = delta;
            }
        }

        double bestFineCorr = -1e18;
        bestOffset = bestCoarseOffset;
        const int fineStart = std::max(-kWsolaSearchRadius, bestCoarseOffset - 3);
        const int fineEnd = std::min(kWsolaSearchRadius, bestCoarseOffset + 3);
        for (int delta = fineStart; delta <= fineEnd; ++delta) {
            const int cand = basePos + delta;
            if (cand < 0 || cand + kWsolaWindowFrames >= inAvailable_) continue;
            const double ncc = evalNcc(cand, 1);
            if (ncc > bestFineCorr) {
                bestFineCorr = ncc;
                bestOffset = delta;
            }
        }
    }

    const int srcStart = std::max(0, std::min(basePos + bestOffset, inAvailable_ - kWsolaWindowFrames));
    const int overlapFrames = kWsolaWindowFrames - kWsolaSynthHop;

    for (int i = 0; i < kWsolaSynthHop; ++i) {
        const float w = wsolaHann_[i];
        const float inL = inBuf_[(srcStart + i) * 2];
        const float inR = inBuf_[(srcStart + i) * 2 + 1];
        wsolaOut_[(wsolaOutAvailable_ + i) * 2] = overlapAccum_[i * 2] + inL * w;
        wsolaOut_[(wsolaOutAvailable_ + i) * 2 + 1] = overlapAccum_[i * 2 + 1] + inR * w;
    }
    wsolaOutAvailable_ += kWsolaSynthHop;

    for (int i = 0; i < overlapFrames; ++i) {
        const float w = wsolaHann_[i + kWsolaSynthHop];
        const float tailL = (i + kWsolaSynthHop < kWsolaWindowFrames) ? overlapAccum_[(i + kWsolaSynthHop) * 2] : 0.0f;
        const float tailR = (i + kWsolaSynthHop < kWsolaWindowFrames) ? overlapAccum_[(i + kWsolaSynthHop) * 2 + 1] : 0.0f;
        const float inL = inBuf_[(srcStart + i + kWsolaSynthHop) * 2];
        const float inR = inBuf_[(srcStart + i + kWsolaSynthHop) * 2 + 1];
        overlapAccum_[i * 2] = tailL + inL * w;
        overlapAccum_[i * 2 + 1] = tailR + inR * w;
    }
    for (int i = overlapFrames; i < kWsolaWindowFrames; ++i) {
        overlapAccum_[i * 2] = 0.0f;
        overlapAccum_[i * 2 + 1] = 0.0f;
    }

    wsolaReadPos_ += analysisHop;

    // Compact consumed input frames once safely behind read position
    const int safeKeep = static_cast<int>(std::floor(wsolaReadPos_)) - kWsolaSearchRadius - 64;
    if (safeKeep > 4096 && safeKeep < inAvailable_) {
        const int remain = inAvailable_ - safeKeep;
        std::memmove(inBuf_.data(), inBuf_.data() + safeKeep * 2, remain * 2 * sizeof(float));
        inAvailable_ = remain;
        wsolaReadPos_ -= safeKeep;
    }
}

int TimePitchProcessor::processChunk(
    const float* inputStereo,
    int inputFramesAvailable,
    float* outputStereo,
    int maxOutputFrames,
    int* outInputFramesConsumed
) {
    if (!inputStereo || !outputStereo || maxOutputFrames <= 0 || inputFramesAvailable <= 0) {
        if (outInputFramesConsumed) *outInputFramesConsumed = 0;
        return 0;
    }

    const float pitchRatio = std::pow(2.0f, pitchSemitones_ / 12.0f);

    // 1. Exact Unity Bypass (100% Tempo & 0.00 Pitch) -> Bit-perfect pass-through
    if (std::abs(tempoRatio_ - 1.0f) < 0.001f && std::abs(pitchSemitones_) < 0.005f) {
        const int frames = std::min(inputFramesAvailable, maxOutputFrames);
        std::memcpy(outputStereo, inputStereo, static_cast<size_t>(frames) * 2 * sizeof(float));
        if (outInputFramesConsumed) *outInputFramesConsumed = frames;
        return frames;
    }

    // 2. Coupled Rate Case (tempoRatio == pitchRatio): pure Cubic Hermite resampling (no WSOLA needed)
    if (std::abs(tempoRatio_ - pitchRatio) < 0.002f) {
        double pos = resamplePhase_;
        int produced = 0;
        while (produced < maxOutputFrames && static_cast<int>(pos) + 2 < inputFramesAvailable) {
            const int idx = static_cast<int>(pos);
            const float frac = static_cast<float>(pos - idx);
            const int im1 = std::max(0, idx - 1);
            const int i0 = idx;
            const int i1 = std::min(inputFramesAvailable - 1, idx + 1);
            const int i2 = std::min(inputFramesAvailable - 1, idx + 2);

            outputStereo[produced * 2] = cubicHermite(
                inputStereo[im1 * 2], inputStereo[i0 * 2], inputStereo[i1 * 2], inputStereo[i2 * 2], frac);
            outputStereo[produced * 2 + 1] = cubicHermite(
                inputStereo[im1 * 2 + 1], inputStereo[i0 * 2 + 1], inputStereo[i1 * 2 + 1], inputStereo[i2 * 2 + 1], frac);

            pos += pitchRatio;
            ++produced;
        }
        const int consumed = std::min(inputFramesAvailable, static_cast<int>(std::floor(pos)));
        resamplePhase_ = pos - consumed;
        if (outInputFramesConsumed) *outInputFramesConsumed = consumed;
        return produced;
    }

    // 3. Independent Tempo + Pitch via Unity-Gain WSOLA + Cubic Hermite Resampler
    const int spaceLeft = kInputBufferCapacity - inAvailable_;
    const int toCopy = std::min(spaceLeft, inputFramesAvailable);
    if (toCopy > 0) {
        std::memcpy(inBuf_.data() + inAvailable_ * 2, inputStereo, static_cast<size_t>(toCopy) * 2 * sizeof(float));
        inAvailable_ += toCopy;
    }
    if (outInputFramesConsumed) *outInputFramesConsumed = toCopy;

    const int neededWsola = static_cast<int>(std::ceil(maxOutputFrames * pitchRatio)) + 8;

    int guard = 0;
    while (wsolaOutAvailable_ < neededWsola && guard < 64) {
        const int prevOut = wsolaOutAvailable_;
        runWsolaStep();
        if (wsolaOutAvailable_ == prevOut) break;
        ++guard;
    }

    double pos = resamplePhase_;
    int produced = 0;
    while (produced < maxOutputFrames && static_cast<int>(pos) + 2 < wsolaOutAvailable_) {
        const int idx = static_cast<int>(pos);
        const float frac = static_cast<float>(pos - idx);
        const int im1 = std::max(0, idx - 1);
        const int i0 = idx;
        const int i1 = std::min(wsolaOutAvailable_ - 1, idx + 1);
        const int i2 = std::min(wsolaOutAvailable_ - 1, idx + 2);

        outputStereo[produced * 2] = cubicHermite(
            wsolaOut_[im1 * 2], wsolaOut_[i0 * 2], wsolaOut_[i1 * 2], wsolaOut_[i2 * 2], frac);
        outputStereo[produced * 2 + 1] = cubicHermite(
            wsolaOut_[im1 * 2 + 1], wsolaOut_[i0 * 2 + 1], wsolaOut_[i1 * 2 + 1], wsolaOut_[i2 * 2 + 1], frac);

        pos += pitchRatio;
        ++produced;
    }

    const int wsolaConsumed = std::min(wsolaOutAvailable_, static_cast<int>(std::floor(pos)));
    if (wsolaConsumed > 0) {
        const int remain = wsolaOutAvailable_ - wsolaConsumed;
        if (remain > 0) {
            std::memmove(wsolaOut_.data(), wsolaOut_.data() + wsolaConsumed * 2, static_cast<size_t>(remain) * 2 * sizeof(float));
        }
        wsolaOutAvailable_ = remain;
    }
    resamplePhase_ = pos - wsolaConsumed;

    return produced;
}

} // namespace musicspeed
