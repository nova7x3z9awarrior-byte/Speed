#include <cassert>
#include <cmath>
#include <iostream>
#include <vector>
#include "../dsp/EffectsChain.h"
#include "../dsp/TimePitchProcessor.h"

using namespace musicspeed;

static std::vector<float> generateSineStereo(double freqHz, int sampleRate, int frames, float amp = 0.5f) {
    std::vector<float> pcm(frames * 2);
    for (int i = 0; i < frames; ++i) {
        float s = amp * std::sin(2.0f * 3.14159265f * static_cast<float>(freqHz) * i / sampleRate);
        pcm[i * 2] = s;
        pcm[i * 2 + 1] = s;
    }
    return pcm;
}

int main() {
    constexpr int kSr = 48000;
    auto sine = generateSineStereo(440.0, kSr, kSr * 2, 0.5f);

    // 1. Unity bypass (100% tempo, 0 pitch) preserves exact signal amplitude
    {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(1.0f, 0.0f);
        std::vector<float> out(2048);
        int consumed = 0;
        int produced = proc.processChunk(sine.data(), 4096, out.data(), 1024, &consumed);
        assert(produced == 1024);
        assert(consumed == 1024);
        for (int i = 0; i < produced * 2; ++i) {
            assert(std::abs(out[i] - sine[i]) < 1e-5f);
        }
    }

    // 2. WSOLA COLA normalization check across tempo values (15%..500%) - no +6dB overdrive
    const float tempos[] = {0.15f, 0.50f, 0.85f, 1.25f, 1.50f, 2.0f, 3.5f, 5.0f};
    for (float t : tempos) {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(t, 0.0f);
        std::vector<float> out(2048);
        int totalProduced = 0;
        float maxAbs = 0.0f;
        int offset = 0;
        for (int block = 0; block < 16 && offset < kSr; ++block) {
            int consumed = 0;
            int produced = proc.processChunk(sine.data() + offset * 2, 16384, out.data(), 1024, &consumed);
            offset += consumed;
            totalProduced += produced;
            for (int i = 0; i < produced * 2; ++i) {
                assert(std::isfinite(out[i]));
                float a = std::abs(out[i]);
                if (a > maxAbs) maxAbs = a;
            }
        }
        assert(totalProduced > 0);
        // Peak output for 0.5 amplitude sine must remain clean & unclipped (<= 0.65)
        assert(maxAbs > 0.25f && maxAbs <= 0.65f);
    }

    // 3. Pitch shifting (-24..+24 semitones)
    const float pitches[] = {-24.0f, -12.0f, -1.5f, 0.5f, 2.0f, 12.0f, 24.0f};
    for (float p : pitches) {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(1.0f, p);
        std::vector<float> out(2048);
        int consumed = 0;
        int produced = proc.processChunk(sine.data(), 24576, out.data(), 1024, &consumed);
        assert(produced > 0);
        for (int i = 0; i < produced * 2; ++i) {
            assert(std::isfinite(out[i]));
            assert(std::abs(out[i]) <= 0.9f);
        }
    }

    // 4. EffectsChain Reverb + soft limiter
    {
        EffectsChain fx;
        fx.prepare(kSr);
        ReverbParams rp;
        rp.enabled = true;
        rp.roomSize = 0.76f;
        rp.damping = 0.40f;
        rp.mix = 0.34f;
        fx.setReverbParams(rp);

        auto fxBuf = generateSineStereo(440.0, kSr, 4096, 0.8f);
        fx.processStereoInterleaved(fxBuf.data(), 4096);
        for (float v : fxBuf) {
            assert(std::isfinite(v));
            assert(std::abs(v) <= 1.0f);
        }
    }

    std::cout << "All C++17 DSP tests passed!" << std::endl;
    return 0;
}
