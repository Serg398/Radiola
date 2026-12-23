#include "dmr/stream.h"
#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <random>
#include <string_view>

using namespace dmr;

static void put(Bits& b, int first, uint64_t word, int count) {
    for (int i=0; i<count; ++i) b[first+i] = (word >> (count-1-i)) & 1;
}

// BPTC vectors for standard group voice LC, source 0x010203, TG 250.
// Parity independently calculated using the matrix in ETSI TS 102 361-1, table B.18.
static Bits header(bool privacy) {
    std::string_view payload = privacy ? "00bb4ac010203f007da0fc61a94016001108f640a4830833e"
                                       : "00fa0a4410243f707df0f4a1a84001000d083e006c034832b";
    Bits burst{};
    int index = 0;
    for (char c : payload) {
        const int nibble = c <= '9' ? c-'0' : c-'a'+10;
        for (int bit=3; bit>=0; --bit, ++index)
            burst[index<98 ? index : index+68] = (nibble >> bit) & 1;
    }
    put(burst,98,0xa1dfc >> 10,10);
    put(burst,156,0xa1dfc & 1023,10);
    put(burst,108,syncs[0].bits,48);
    return burst;
}

static void protocol() {
    Call call;
    auto b = header(false);
    assert(slotType(b)==0xa1);
    b[0] ^= 1;
    b[100] ^= 1;
    assert(slotType(b)==0xa1);
    assert(fullLink(b,false,call));
    assert(!call.privacy && call.group && call.from==66051 && call.to==250);
    assert(!fullLink(b,true,call));
    assert(fullLink(header(true),false,call) && call.privacy);
    for (int i=0; i<90; ++i) b[i] ^= i%2;
    assert(!fullLink(b,false,call));

    EmbeddedLink link;
    const int emb[] = {0xa38b,0xa76e,0xa76e,0xa51d};
    const uint32_t fragment[] = {0x0a090905,0x09000000,0x1212111d,0x0c061212};
    for (int i=0; i<4; ++i) {
        put(b,108,emb[i] >> 8,8);
        put(b,148,emb[i],8);
        put(b,116,fragment[i],32);
        const int h = embeddedHeader(b);
        assert(h>>3 == 10);
        assert(link.add(b,h&3,call) == (i==3));
    }
    assert(call.group && call.from == 66051 && call.to == 250 && !call.privacy);
    assert(!link.add(b,2,call));
}

static void send(Decoder& d, const Bits& b, bool second=false, float offset=850) {
    float samples[1440];
    int16_t pcm[1440];
    uint8_t cach[24]{};
    if (second) for (int i : {4,14,18,22}) cach[i]=1;
    for (int i=0; i<144; ++i) {
        const auto* p = i<12 ? cach+i*2 : b.data()+i*2-24;
        const float hz = offset + (1-2*p[0]) * (1+2*p[1]) * 648;
        std::fill_n(samples+i*10,10,hz);
    }
    // Callback boundaries deliberately bisect the sync and slot type.
    for (int i=0; i<1440; i+=97) d.process(samples+i,pcm+i,std::min(97,1440-i));
}

static void interpolation() {
    VoiceInterpolator filter;
    for (int i = 0; i < filter.taps; ++i) filter.process(12000);
    for (auto v : filter.process(12000)) assert(v == 12000);
    filter.reset();
    for (auto v : filter.process(0)) assert(v == 0);

    // 3.4 kHz is near the speech band edge. Its first image is at 4.6 kHz.
    constexpr double pi = 3.141592653589793;
    double real[2]{}, imag[2]{};
    constexpr int length = 800;
    for (int i = -80; i < length; ++i) {
        const auto samples = filter.process(std::lround(16000 * std::sin(2*pi*3400*i/8000)));
        if (i < 0) continue;
        for (int j = 0; j < filter.phases; ++j) {
            const double t = (i*filter.phases+j)/48000.0;
            for (int k = 0; k < 2; ++k) {
                const double angle = 2*pi*(k ? 4600 : 3400)*t;
                real[k] += samples[j]*std::cos(angle);
                imag[k] += samples[j]*std::sin(angle);
            }
        }
    }
    const double gain = std::hypot(real[0],imag[0]) * 2 / (length*filter.phases*16000);
    const double image = std::hypot(real[1],imag[1]) / std::hypot(real[0],imag[0]);
    std::printf("DMR 3400 Hz gain %.3f dB, 4600 Hz image %.1f dBc\n",
                20*std::log10(gain),20*std::log10(image));
    assert(std::abs(gain-1) < 0.001);
    assert(image < 0.001);
}

static void vocoder() {
    // Synthetic zero-index AMBE parameters. The second Golay codeword
    // is whitened with the sequence for a zero first codeword.
    Bits b{};
    for (int frame=0; frame<3; ++frame) {
        unsigned state = 0;
        for (int i=24; i<47; ++i) {
            state = (173*state+13849) & 0xffff;
            const int bit = 72*frame + 4*(i%18) + i/18;
            b[bit<108 ? bit : bit+48] = state>>15;
        }
    }
    VoiceOutput out;
    out.reset();
    int nonzero = 0;
    for (int i=0; i<4; ++i) {
        out.push(b);
        for (int n=0; n<2880; ++n) nonzero += out.next()!=0;
    }
    assert(nonzero > 100);
    for (int n=0; n<(VoiceInterpolator::taps-1)*VoiceInterpolator::phases; ++n) out.next();
    assert(out.next() == 0);
    out.push(b);
    for (int i=0; i<901; ++i) out.next();
    out.reset();
    for (int i=0; i<480; ++i) assert(out.next() == 0);
}

// Start during a call, without a voice LC header. A carries sync,
// B through E carry the four fragments of embedded link control.
static void embeddedVoice(Decoder& d, float offset, uint32_t errorMask, bool pi = false) {
    Bits a{};
    put(a,108,syncs[1].bits,48);
    send(d,a,false,offset);
    constexpr uint16_t emb[] = {0xa38b,0xa76e,0xa76e,0xa51d};
    constexpr uint32_t fragments[] = {0x0a090905,0x09000000,0x1212111d,0x0c061212};
    for (int i = 0; i < 4; ++i) {
        send(d,Bits{},true,offset);
        assert(!d.snapshot().playing);
        Bits b{};
        const int word = emb[i] ^ (pi && i == 2 ? 0x09c9 : 0);
        put(b,108,word >> 8,8);
        put(b,148,word,8);
        put(b,116,fragments[i] ^ (i == 0 ? errorMask : 0),32);
        send(d,b,false,offset);
    }
    send(d,Bits{},true,offset);
}

static void lateEntry(float offset, uint32_t errorMask, bool valid = true) {
    Decoder d;
    embeddedVoice(d,offset,errorMask);
    const auto& s = d.snapshot().slots[1];
    if (!valid) {
        assert(!d.snapshot().playing && s.audio == Audio::Unknown);
        return;
    }
    assert(s.audio == Audio::Playing && s.call.to == 250 && s.call.from == 66051);
}

static void privacyRecovery() {
    for (bool protectedHeader : {false,true}) {
        Decoder d;
        if (protectedHeader) {
            send(d,header(true));
            send(d,Bits{},true);
        }
        embeddedVoice(d,850,0,true);
        assert(d.snapshot().slots[1].audio == Audio::Encrypted);
        embeddedVoice(d,850,0x01010000);
        assert(d.snapshot().slots[1].audio == Audio::Encrypted);
        embeddedVoice(d,850,0);
        assert(d.snapshot().slots[1].audio == (protectedHeader ? Audio::Encrypted : Audio::Playing));
    }
}

static void voice() {
    Bits v{};
    put(v,108,syncs[1].bits,48);
    Decoder d;
    for (bool privacy : {false,true}) {
        d.reset();
        d.select(0);
        send(d,header(privacy));
        send(d,header(true),true);
        send(d,v);
        send(d,v,true);
        send(d,Bits{});
        assert(d.snapshot().slots[1].kind == Voice);
        assert(d.snapshot().slots[1].call.privacy == privacy);
        assert(d.snapshot().slots[2].call.privacy);
        assert(d.snapshot().playing == (privacy ? 0 : 2));
        const auto expected = privacy ? Audio::Encrypted : Audio::Playing;
        assert(d.snapshot().slots[1].audio == expected);
        assert(d.snapshot().slots[2].audio == Audio::Encrypted);
        d.select(2);
        assert(!d.snapshot().playing);
        assert(d.snapshot().slots[1].audio == (privacy ? Audio::Encrypted : Audio::OtherSlot));
        assert(d.snapshot().history[1].audio == expected);
    }
    d.reset();
    d.select(2);
    send(d,header(false));
    send(d,header(false),true);
    send(d,v);
    send(d,v,true);
    send(d,Bits{});
    assert(d.snapshot().slots[1].audio == Audio::OtherSlot);
    assert(d.snapshot().slots[2].audio == Audio::Playing);
    assert(d.snapshot().history[0].audio == Audio::Playing);
    assert(d.snapshot().history[1].audio == Audio::OtherSlot);
    d.select(0);
    assert(d.snapshot().playing == 3);
    assert(d.snapshot().slots[2].audio == Audio::Playing);
    for (int i = 0; i < 2; ++i) {
        d.reset();
        if (i) {
            auto bad = header(false);
            for (int bit=0; bit<90; ++bit) bad[bit] ^= bit%2;
            send(d,bad);
            send(d,Bits{},true);
        }
        send(d,v);
        send(d,Bits{});
        assert(d.snapshot().slots[1].audio == Audio::Unknown);
        assert(d.snapshot().history[0].audio == Audio::Unknown);
        assert(!d.snapshot().playing);
    }
    const auto version = d.snapshot().historyVersion;
    d.clearHistory();
    assert(!d.snapshot().historySize && d.snapshot().historyVersion > version);
    const auto cleared = d.snapshot().historyVersion;
    d.reset();
    assert(d.snapshot().historyVersion > cleared);
    float noise[480];
    int16_t pcm[480];
    std::mt19937 rng(42);
    for (int i=0; i<500; ++i) {
        for (auto& f:noise) f = std::normal_distribution<float>(0,3200)(rng);
        d.process(noise,pcm,480);
        for (auto sample : pcm) assert(sample==0);
    }
    for (int i=0; i<d.snapshot().historySize; ++i) {
        const auto& s = d.snapshot().history[i];
        fprintf(stderr,"unexpected signal at %lld TS%d type %d CC%d\n",(long long)s.at,s.slot,s.kind,s.color);
    }
    assert(!d.snapshot().historySize && d.snapshot().slots[1].kind < 0);
}

int main() {
    protocol();
    interpolation();
    vocoder();
    voice();
    privacyRecovery();
    lateEntry(0,0);
    lateEntry(0,0x01000000); // one bad parity bit
    lateEntry(0,0x01010000,false); // two bad parity bits
    lateEntry(0,0x80800000,false); // double error in a protected row
    lateEntry(2100,0);
    lateEntry(-2100,0);
    std::puts("DMR link control, embedded LC, 4FSK, privacy, slot selection and noise passed");
}
