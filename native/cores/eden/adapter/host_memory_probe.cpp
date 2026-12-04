// SPDX-License-Identifier: GPL-3.0-or-later
#include <cstdio>
#include <stdexcept>
#include "common/host_memory.h"

int main() {
    constexpr size_t span = 1ULL << 38;
    for (int cycle = 0; cycle < 3; ++cycle) {
        Common::HostMemory memory(16 * 1024 * 1024, span);
        auto* data = memory.VirtualBasePointer();
        if (!data) throw std::runtime_error("No fastmem reservation");
        const auto base = reinterpret_cast<size_t>(data);
        memory.EnableDirectMappedAddress();
        memory.Map(base + 0x4000, 0, 0x4000, Common::MemoryPermission::ReadWrite, false);
        data[0x4000] = 37;
        memory.Unmap(0, base, false);
        memory.Unmap(base + span, 0x1000, false);
        if (data[0x4000] != 37) throw std::runtime_error("Outside unmap changed live memory");
        memory.Unmap(0, 1ULL << 39, false);
        memory.Map(base + 0x4000, 0, 0x4000, Common::MemoryPermission::ReadWrite, false);
        if (data[0x4000] != 37) throw std::runtime_error("Backing memory changed on remap");
        memory.Unmap(base + 0x4000, 0x4000, false);
        std::printf("NCE shutdown range cycle %d PASS\n", cycle + 1);
    }
}
