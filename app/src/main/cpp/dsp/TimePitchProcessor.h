#pragma once

#include <vector>

namespace musicspeed {

// Real-time C++17 WSOLA Time-Stretcher + Cubic Hermite Resampler.
// All buffers are pre-allocated in prepare() for glitch-free audio thread execution.
class TimePitchProcessor {
public:
    void prepare(double sampleRate, int maxOutputFrames);
    void reset();

    void setParameters(float tempoRatio, float pitchSemitones);

    int processChunk(
        const float* inputStereo,
        int inputFramesAvailable,
        float* outputStereo,
        int maxOutputFrames,
        int* outInputFramesConsumed
    );

private:
    static constexpr int kWsolaWindowFrames = 2048;  // ~42.7ms at 48kHz
    static constexpr int kWsolaSynthHop = 512;       // 75% overlap for natural vocals & music
    static constexpr int kWsolaSearchRadius = 576;   // +/- 12ms search covers low fundamentals cleanly
    static constexpr int kInputBufferCapacity = 32768;
    static constexpr int kWsolaOutCapacity = 16384;

    void runWsolaStep();

    double sampleRate_ = 48000.0;
    float tempoRatio_ = 1.0f;
    float pitchSemitones_ = 0.0f;

    std::vector<float> inBuf_;
    int inAvailable_ = 0;
    double wsolaReadPos_ = 0.0;

    std::vector<float> wsolaOut_;
    int wsolaOutAvailable_ = 0;
    double resamplePhase_ = 0.0;

    std::vector<float> wsolaHann_;
    std::vector<float> overlapAccum_;
};

} // namespace musicspeed
