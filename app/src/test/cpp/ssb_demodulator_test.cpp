#include "ssb_demodulator.h"
#include "tuning_plan.h"
#include <cassert>
#include <vector>
#include <cstdio>

constexpr double pi = 3.14159265358979323846;
struct Result { double rms, purity; size_t count; };
Result tone(int mode, int carrierOffset, int audioHz, int mixerHz = 250000, int dc = 0) {
    SsbDemodulator demod;
    demod.reset(); demod.setFrequencyOffset(mixerHz);
    if (dc && mode != 5) demod.setBandwidth(mode, 3000);
    std::vector<uint8_t> iq(32768);
    std::vector<int16_t> pcm;
    int16_t output[2048];
    for (size_t start = 0; start < DspProfiles::iqRate; start += iq.size()/2) {
        const size_t samples = std::min<size_t>(iq.size()/2, DspProfiles::iqRate-start);
        for (size_t i = 0; i < samples; ++i) {
            const double phase = 2*pi*(mixerHz+carrierOffset)*(start+i)/double(DspProfiles::iqRate);
            iq[2*i] = static_cast<uint8_t>(std::round(127.5+dc+40*std::cos(phase)));
            iq[2*i+1] = static_cast<uint8_t>(std::round(127.5+dc+40*std::sin(phase)));
        }
        const auto count = demod.process(iq.data(), samples*2, mode, output, 2048);
        pcm.insert(pcm.end(), output, output+count);
    }
    double energy = 0, real = 0, imag = 0;
    for (size_t i = 9600; i < pcm.size(); ++i) {
        energy += double(pcm[i])*pcm[i];
        real += pcm[i]*std::cos(2*pi*audioHz*i/48000);
        imag += pcm[i]*std::sin(2*pi*audioHz*i/48000);
    }
    const double count = pcm.size()-9600;
    return {std::sqrt(energy/count), energy > 0 ? 2*(real*real+imag*imag)/(count*energy) : 0, pcm.size()};
}
int main() {
    bool passed = true;
    for (int mode = 3; mode <= 5; ++mode) {
        const int offset = mode == 3 ? 1000 : mode == 4 ? -1000 : 0;
        const auto wanted = tone(mode, offset, mode == 5 ? 700 : 1000);
        const auto rejected = tone(mode, mode == 5 ? 1500 : -offset, mode == 5 ? 2200 : 1000);
        const double rejection = 20*std::log10(wanted.rms/std::max(rejected.rms, 0.01));
        const bool pass = wanted.count == 48000 && wanted.rms > 2000 && wanted.purity > 0.98 && rejection > 35;
        std::printf("%s mode=%d samples=%zu rms=%.1f tone_purity=%.4f rejection_db=%.1f\n", pass ? "PASS" : "FAIL", mode, wanted.count, wanted.rms, wanted.purity, rejection);
        passed = passed && pass;
    }
    // Match the inclusive notch bands in tuner_r82xx.c, on both sides
    // of every edge. RTL-TCP may not provide a dongle model.
    auto notchOff = [](int f) {
        return f <= 2200000 || (f >= 85000000 && f <= 112000000) ||
               (f >= 172000000 && f <= 242000000);
    };
    for (int mode : {RadioMode::AM, RadioMode::USB, RadioMode::LSB, RadioMode::CW}) {
        for (int edge : {2200001, 24000000, 28800000, 85000000, 112000001,
                         172000000, 242000001, 250000000, 345000001}) {
            const int shift = TuningPlan::shiftHz(mode);
            for (int hz : {edge - shift - 1, edge - shift, edge - 1, edge, edge + 1}) {
                const auto plan = TuningPlan::forFrequency(hz, 0, mode);
                assert(plan.frequencyHz() == hz && std::abs(plan.offsetHz) == shift);
                assert((hz < edge) == (plan.centerHz < unsigned(edge)));
                assert(notchOff(hz) == notchOff(plan.centerHz));
            }
        }
    }
    for (const auto hz : {14115383, 23999999, 28799999, 249999999, 1766000000}) {
        for (int mode = 0; mode <= 5; ++mode) {
            const auto plan = TuningPlan::forFrequency(hz, 0, mode);
            assert(plan.frequencyHz() == hz);
            assert(int64_t(plan.packed() >> 32) + int32_t(plan.packed()) == hz);
            assert(plan.centerHz <= 1766000000);
            for (int edge : {24000000, 28800000, 250000000})
                assert((hz < edge) == (plan.centerHz < unsigned(edge)));
            const int shift = mode == 1 ? 20000 : mode >= 3 ? 10000 : 0;
            assert(std::abs(plan.offsetHz) == shift);
            const auto back = TuningPlan::forFrequency(plan.frequencyHz(), plan.centerHz, 2);
            assert(back.centerHz == unsigned(hz) && back.hardwareRetune == (shift != 0));
        }
    }
    for (int mode = 3; mode <= 5; ++mode) {
        const int offset = mode == 3 ? 1000 : mode == 4 ? -1000 : 0;
        const int audioHz = mode == 5 ? 700 : 1000;
        for (int hz : {14115383, 23999999}) {
            const auto plan = TuningPlan::forFrequency(hz, 0, mode);
            const auto signal = tone(mode, offset, audioHz, plan.offsetHz, 20);
            const auto spur = tone(mode, -plan.offsetHz, audioHz, plan.offsetHz);
            std::printf("mode=%d mixer=%d wanted=%.1f purity=%.4f dc_rms=%.2f\n",
                mode, plan.offsetHz, signal.rms, signal.purity, spur.rms);
            assert(signal.rms > 6000 && signal.purity > 0.98 && spur.rms < 10);
        }
    }
    return passed ? 0 : 1;
}
