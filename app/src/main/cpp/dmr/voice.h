#pragma once
#include "protocol.h"
#include <cstddef>
extern "C" {
#include "third_party/mbelib/mbelib.h"
}

namespace dmr {
// A single selected slot delivers three 20 ms AMBE+2 frames every 60 ms.
// Keep only the current burst plus timing headroom. No unbounded audio queue.
class VoiceOutput {
public:
    void reset();
    void push(const Bits& burst);
    int16_t next();
private:
    mbe_parms current_{}, previous_{}, enhanced_{};
    std::array<short, 640> samples_{};
    std::size_t head_ = 0, count_ = 0;
    int phase_ = 0;
    int last_ = 0;
};
} // namespace dmr
