#include "lora/receiver.h"
#include <cstdio>
#include <cstdlib>

int main(int argc, char** argv) {
    if (argc != 5) return 2;
    static lora::Receiver decoder;
    decoder.reset({std::atoi(argv[1]), std::atoi(argv[2]), std::atoi(argv[3])});
    uint8_t buffer[8194];
    FILE* f = std::fopen(argv[4], "rb");
    if (!f) return 1;
    while (auto count = std::fread(buffer, 1, sizeof(buffer), f)) {
        decoder.process(buffer, count, 2880000, [](const lora::Packet& p) {
            std::printf("%d %d %d %d ", p.sf, p.bandwidth, p.sync, p.cr);
            for (int i = 0; i < p.size; ++i) std::printf("%02x", p.bytes[i]);
            std::puts("");
        });
    }
    std::fclose(f);
}
