#include "audio_agc.h"
#include "mono_audio_level.h"
#include "am_demodulator.h"
#include "ssb_demodulator.h"
#include "tuning_plan.h"
#include <cassert>
#include <cstdio>
#include <vector>

double meanLevel(int amplitude, bool enabled) {
    std::vector<int16_t> pcm(96000);
    for (size_t i = 0; i < pcm.size(); ++i) pcm[i] = static_cast<int16_t>(amplitude * std::sin(6.28318530718 * 1000 * i / 48000));
    AudioAgc agc;
    agc.process(pcm.data(), pcm.size(), enabled);
    double mean = 0;
    for (size_t i = 72000; i < pcm.size(); ++i) mean += std::abs(static_cast<int>(pcm[i]));
    return mean / 24000;
}


// Detector output is in ADC counts, including fractional counts after filtering.
static void checkDetectorLevels() {
    MonoAudioLevel level;
    assert(level.render(0.125f) == 32);
    assert(level.render(-30.f) == -7680);
    level.setAutomatic(true);
    auto tone = [&](float amplitude, int frames) {
        int peak = 0;
        for (int i = 0; i < frames; ++i) {
            const int sample = level.render(amplitude * std::sin(6.28318530718 * i / 48));
            if (i >= frames - 4800) peak = std::max(peak, std::abs(sample));
        }
        return peak;
    };
    const int weakPeak = tone(0.5f, 48000);
    assert(weakPeak > 6300 && weakPeak < 6600);
    // Pauses must not pump up the next syllable.
    for (int i = 0; i < 6000; ++i) assert(level.render(0.f) == 0);
    assert(std::abs(level.render(0.5f) - weakPeak) < 10);
    // A sudden full-scale station after a quiet channel must not clip.
    assert(std::abs(level.render(-127.f)) <= 18000);
    const int strongPeak = tone(80.f, 48000);
    assert(strongPeak > 6300 && strongPeak < 6600);
    assert(tone(0.5f, 144000) > 6200);
    level.reset();
    const int floorPeak = tone(0.01f, 96000);
    assert(floorPeak > 150 && floorPeak <= 164);
    level.setAutomatic(false);
    assert(tone(0.5f, 4800) <= 8192);
    assert(level.render(0.5f) == 128);
    level.setAutomatic(true);
    assert(tone(0.5f, 48000) > 6300);
    std::printf("Detector peaks: weak=%d strong=%d floor=%d\n", weakPeak, strongPeak, floorPeak);
}


// The same modulated IQ signal at two RF levels separated by 25 dB.
// One 1 ms period contains integer cycles of both the mixer and test tone.
static double detectorRms(int mode, double amplitude, bool automatic) {
    const int offset = -TuningPlan::shiftHz(mode);
    const int toneHz = mode == 3 ? 1000 : mode == 4 ? -1000 : 0;
    std::array<uint8_t, 2 * DspProfiles::iqRate / 1000> iq{};
    for (size_t k = 0; k < iq.size() / 2; ++k) {
        const double t = 2 * M_PI * k / DspProfiles::iqRate;
        const double envelope = mode == 1 ? amplitude * (1 + 0.5 * std::sin(1000 * t)) : amplitude;
        iq[2*k] = std::lround(127.5 + envelope * std::cos((offset + toneHz) * t));
        iq[2*k+1] = std::lround(127.5 + envelope * std::sin((offset + toneHz) * t));
    }
    AmDemodulator am;
    SsbDemodulator ssb;
    am.reset(); ssb.reset();
    am.setFrequencyOffset(offset); ssb.setFrequencyOffset(offset);
    am.setAudioAgc(automatic); ssb.setAudioAgc(automatic);
    std::array<int16_t, 48> pcm{}, decoder{}, referencePcm{};
    SsbDemodulator reference;
    reference.reset();
    reference.setFrequencyOffset(offset);
    double energy = 0;
    for (int ms = 0; ms < 1000; ++ms) {
        const size_t n = mode == 1 ? am.process(iq.data(), iq.size(), pcm.data(), pcm.size())
            : ssb.process(iq.data(), iq.size(), mode, pcm.data(), pcm.size(), nullptr, decoder.data());
        if (mode != RadioMode::AM && automatic) {
            assert(reference.process(iq.data(), iq.size(), mode, referencePcm.data(), referencePcm.size()) == n);
            assert(referencePcm == decoder);
        }
        assert(n == pcm.size());
        if (ms >= 800) for (int x : pcm) energy += double(x) * x;
    }
    return std::sqrt(energy / 9600);
}

static void checkIqLevels() {
    for (int mode : {1, 3, 4, 5}) {
        const double weak = 40 * std::pow(10., -25. / 20);
        const double manual = 20 * std::log10(detectorRms(mode, 40, false) / detectorRms(mode, weak, false));
        const double automatic = 20 * std::log10(detectorRms(mode, 40, true) / detectorRms(mode, weak, true));
        std::printf("Mode %d: 25 dB RF step, manual %.2f dB, automatic %.2f dB\n", mode, manual, automatic);
        assert(std::abs(manual - 25) < 1);
        assert(std::abs(automatic) < 1);
    }
}

static void checkRetune() {
    for (float strong : {10.f, 40.f, 100.f}) {
        MonoAudioLevel level;
        level.setAutomatic(true);
        auto playMs = [&](float amplitude) {
            int peak = 0;
            for (int i = 0; i < 48; ++i) {
                const int pcm = level.render(amplitude * std::sin(2 * M_PI * i / 48));
                peak = std::max(peak, std::abs(pcm));
            }
            return peak;
        };
        for (int i = 0; i < 1000; ++i) playMs(strong);
        level.setAutomatic(true, true);
        for (int i = 0; i < 80; ++i) playMs(strong); // queued old IQ
        int ms = 0;
        while (ms < 300 && playMs(.5f) < 5800) ++ms;
        std::printf("Retune %.1f dB, within 1 dB after %d ms\n", 20 * std::log10(strong / .5), ms);
        assert(ms < 300);
        assert(playMs(strong) <= 18000);
        for (int i = 0; i < 500; ++i) playMs(strong);
        for (int i = 0; i < 120; ++i) playMs(0);
        assert(std::abs(playMs(strong) - 6500) < 100);
    }
}

int main() {
    checkRetune();
    checkIqLevels();
    checkDetectorLevels();
    const double weak = meanLevel(500, true);
    const double strong = meanLevel(10000, true);
    const double manualWeak = meanLevel(500, false);
    const double manualStrong = meanLevel(10000, false);
    const bool passed = weak > 2000 && strong > 2000 && strong / weak < 2 && manualStrong / manualWeak > 19;
    std::printf("%s: auto_weak=%.1f auto_strong=%.1f manual_ratio=%.1f\n", passed ? "PASS" : "FAIL", weak, strong, manualStrong / manualWeak);
    return passed ? 0 : 1;
}
