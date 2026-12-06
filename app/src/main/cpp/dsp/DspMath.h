#pragma once

#include <algorithm>
#include <cmath>

namespace musicspeed {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline float softClip(float x) {
    if (x > 1.25f) return 0.99f;
    if (x < -1.25f) return -0.99f;
    return std::tanh(x);
}

} // namespace musicspeed
