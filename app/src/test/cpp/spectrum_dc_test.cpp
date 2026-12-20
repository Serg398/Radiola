#include "spectrum_dc.h"
#include <array>
#include <cassert>
#include <chrono>
#include <cstdio>

int main() {
    constexpr int rate = 2880000;
    std::array<uint8_t, 32768> iq{};
    // Fractional ADC bias of -1/8 + j/16. No mutation of demodulator input.
    for (int k = 0; k < int(iq.size()) / 2; ++k) {
        iq[2*k] = 127 + (k % 8 < 3);
        iq[2*k+1] = 127 + (k % 16 < 9);
    }
    const auto original = iq;
    SpectrumDc dc;
    std::complex<float> bias;
    const std::complex<float> expected(-0.125f, 0.0625f);
    for (int i = 0; i < 352; ++i) bias = dc.update(iq.data(), iq.size(), rate);
    assert(std::abs(bias - expected) < 0.001f);
    assert(iq == original);
    for (int k : {-1, 0, 1}) {
        std::complex<double> actual{};
        for (int i = 0; i < 8192; ++i) {
            const double window = 0.5 - 0.5 * cos(2*M_PI*i/8191);
            actual += std::complex<double>(expected) * std::polar(window/128, -2*M_PI*i*k/8192);
        }
        assert(std::abs(actual - std::complex<double>(SpectrumDc::contribution(bias, k, 8192))) < 0.012);
    }
    // Continuous IQ across a sweep keeps the estimate. Only a new stream
    // or returning from meter-only mode should start with a cold filter.
    for (int step = 0; step < 60; ++step)
        assert(std::abs(dc.update(iq.data(), iq.size(), rate) - expected) < 0.001f);
    dc.reset();
    assert(std::abs(dc.update(iq.data(), iq.size(), rate)) < 0.003f);
    dc.reset();
    // A large coherent signal cannot be learned as an arbitrary ADC offset.
    iq.fill(140);
    for (int i = 0; i < 352; ++i)
        assert(std::abs(dc.update(iq.data(), iq.size(), rate)) <= 0.201f);
    dc.reset();
    iq = original;
    using Clock = std::chrono::steady_clock;
    const auto start = Clock::now();
    for (int i = 0; i < 4000; ++i) {
        iq[0] = uint8_t(i);
        bias = dc.update(iq.data(), iq.size(), rate);
    }
    const auto ns = std::chrono::duration<double, std::nano>(Clock::now() - start).count();
    printf("Spectrum DC OK. %.0f ns/block at 32768 bytes, %.3f%% of one core, bias %.5f %.5f\n",
        ns / 4000, ns / 4000 * rate / 16384 * 1e-7, bias.real(), bias.imag());
}
