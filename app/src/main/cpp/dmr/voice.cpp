#include "voice.h"
#include <algorithm>

namespace dmr {
void VoiceOutput::reset() {
    head_ = count_ = 0;
    phase_ = last_ = 0;
    mbe_initMbeParms(&current_, &previous_, &enhanced_);
}

void VoiceOutput::push(const Bits& burst) {
    if (count_ + 480 > samples_.size()) reset();
    for (int frame = 0; frame < 3; ++frame) {
        char encoded[4][24]{}, data[49]{}, errors[64]{};
        // 216 traffic bits straddle the 48-bit signalling field. Each 72-bit
        // frame is sent in four interleaved columns of 18 bits.
        for (int k = 0; k < 72; ++k) {
            const int n = frame*72+k;
            const int index = 18*(k%4) + k/4;
            const int row = index < 24 ? 0 : index < 47 ? 1 : index < 58 ? 2 : 3;
            constexpr int end[] = {23,46,57,71};
            encoded[row][end[row]-index] = burst[n < 108 ? n : n+48];
        }
        int e1 = 0, e2 = 0;
        short pcm[160];
        mbe_processAmbe3600x2450Frame(pcm,&e1,&e2,errors,encoded,data,&current_,&previous_,&enhanced_,3);
        for (short sample : pcm) {
            samples_[(head_+count_)%samples_.size()] = sample;
            ++count_;
        }
    }
}

int16_t VoiceOutput::next() {
    if (!count_) { last_ = 0; return 0; }
    const int s = samples_[head_];
    const int value = last_ + (s-last_)*(++phase_)/6;
    if (phase_ == 6) {
        last_ = s;
        phase_ = 0;
        head_ = (head_+1)%samples_.size();
        --count_;
    }
    return static_cast<int16_t>(value);
}
} // namespace dmr
