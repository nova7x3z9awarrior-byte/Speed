#pragma once

#include <array>
#include <vector>

namespace musicspeed {

struct ReverbParams {
    bool enabled = false;
    float roomSize = 0.55f; // 0..1
    float damping = 0.45f;  // 0..1
    float mix = 0.25f;      // 0..1
};

// Lightweight pre-allocated Freeverb processor + soft safety limiter.
// Performs zero allocations during real-time audio processing.
class EffectsChain {
public:
    void prepare(double sampleRate);
    void reset();
    void setReverbParams(const ReverbParams& params);
    void processStereoInterleaved(float* buffer, int numFrames);

private:
    struct CombFilter {
        std::vector<float> buf;
        int pos = 0;
        float filterStore = 0.0f;
        void init(int size);
        void clear();
        inline float process(float input, float feedback, float damp1, float damp2);
    };

    struct AllpassFilter {
        std::vector<float> buf;
        int pos = 0;
        void init(int size);
        void clear();
        inline float process(float input);
    };

    double sampleRate_ = 48000.0;
    ReverbParams params_;

    static constexpr int kNumCombs = 8;
    static constexpr int kNumAllpasses = 4;
    std::array<CombFilter, kNumCombs> combsL_, combsR_;
    std::array<AllpassFilter, kNumAllpasses> allpassL_, allpassR_;
};

} // namespace musicspeed
