#pragma once
#include <algorithm>
#include <cstdint>

// Publish mode and mixer frequency together, including when a mode change
// moves the tuner without changing the frequency shown to the user.
struct TuningPlan {
    uint32_t centerHz;
    int16_t offsetHz;
    uint8_t mode;
    bool hardwareRetune;

    int64_t frequencyHz() const { return int64_t(centerHz) + offsetHz; }
    uint64_t packed() const { return (uint64_t(centerHz) << 32) | uint32_t(offsetHz); }

    static constexpr int shiftHz(int mode) {
        switch (mode) {
            case 1: return 20000; // AM: up to 10 kHz either side
            case 3: case 4: case 5: return 10000; // USB, LSB, CW
            default: return 0; // WFM and NFM (including raw LoRa IQ)
        }
    }

    static TuningPlan forFrequency(int64_t frequencyHz, int64_t currentCenterHz, int mode = 0) {
        const int64_t hz = std::clamp<int64_t>(frequencyHz, 500000, 1766000000);
        int shift = shiftHz(mode);
        // Stay on the same side of the V3 direct sampling and V4 input switches.
        const auto crosses = [=](int64_t edge) { return hz < edge && hz + shift >= edge; };
        if (hz + shift > 1766000000 || crosses(24000000) || crosses(28800000) || crosses(250000000))
            shift = -shift;
        const auto center = static_cast<uint32_t>(hz + shift);
        return {center, static_cast<int16_t>(-shift), static_cast<uint8_t>(mode), currentCenterHz != center};
    }
};
static_assert(sizeof(TuningPlan) == sizeof(uint64_t));
