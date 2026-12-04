# mGBA for RetrOS

Pinned mGBA **0.10.5**, commit `26b7884bc25a5933960f3cdcd98bac1ae14d42e2`, built as the actual Libretro shared library `retros_mgba`. This adapter selects GBA only and reuses the upstream ARM/GBA/core/util CMake source lists. It does not enable Qt, SDL, OpenGL, scripting, archives, image codecs, networking or the GB core. No proprietary BIOS or game data is present.

The vendored source is unmodified. `source-files.sha256` locks every retained upstream file and CMake rejects mismatches. `scripts/prepare-mgba.ps1 -VerifyOnly` verifies it offline; without that switch the script restores the exact files from the pinned archive and verifies its hash. The upstream HLE BIOS assembly and generated C are retained. Builds use that published generated C; reconstructing identical HLE bytes is a separate reproducibility check, not yet claimed.

Add this directory with `add_subdirectory` to obtain the `retros_mgba` target. It is also a standalone CMake project. Configure with Android's NDK toolchain, `ANDROID_ABI=arm64-v8a` or `x86_64`, `ANDROID_PLATFORM=android-26`, `CMAKE_BUILD_TYPE=Release`, and Ninja. Both targets were cross-built using NDK 28.2.13676358 / CMake 3.22.1 / Clang 19.0.1. ELF inspection confirmed the architecture, `libretros_mgba.so` SONAME, Libretro exports, and only Android libc/libm/libdl dynamic dependencies. This is build evidence; gameplay/device performance needs separate runtime evidence.

Rebuild or relink on Windows with `pwsh -File scripts/build-mgba.ps1 -Abi arm64-v8a` and `pwsh -File scripts/build-mgba.ps1 -Abi x86_64` from the repository. Supply `-AndroidSdk <path>` when the SDK is elsewhere. The script spells out every CMake/toolchain argument and fails on source-integrity/configuration/build errors.

The host must accept software **RGB565**, honor pitch and geometry, and query AV information after loading. Content is an in-memory `.gba`; `need_fullpath=false`. Video is normally 240x160 and stereo output is 32768 Hz. Keep content alive until unload. The optional system-directory file `gba_bios.bin` is loaded only if present and enabled; the included MPL-licensed HLE implementation otherwise works without it. SAVE_RAM exposes battery data. This GBA-only adapter does not expose an RTC memory blob through `RETRO_MEMORY_RTC`; GBA hardware RTC emulation exists internally. State formats are version-specific.

## Licences and source delivery

Do not label this binary simply MPL. Its compiled-source expression is:

`MPL-2.0 AND LGPL-2.1-or-later AND BSD-3-Clause AND MIT AND LicenseRef-Public-Domain AND LicenseRef-Gary-S-Brown-CRC32`

`dependency-audit.json` inventories the actual union of ARM64/x86_64 compiler source/header dependencies. Reproduce it with `scripts/audit-mgba.ps1` after both builds. All other retained source/build inputs are hashed in `source-files.sha256`. Most files explicitly use MPL-2.0. The generated HLE array traces to its MPL assembly; the GBK table and Libretro options use the project licence. Exceptions are Shay Green's LGPL blip_buf, Ben Hoyt's BSD inih, RetroArch MIT headers, Austin Appleby's public-domain MurmurHash3, and Gary S. Brown's unrestricted-use CRC32. Full notices and original file headers are retained.

Binary distribution must provide recipients the MPL-covered source and any changes, retain all notices, and tell recipients how to obtain it. blip_buf is statically linked into this shared core; preserve LGPL-2.1's modification and reverse-engineering rights and distribute the complete library source plus build/relink materials sufficient to rebuild the combined core with a modified blip_buf. The repository's core source, CMake adapter, scripts, exact pins and build instructions supply those materials when delivered with the matching release; an unreleased local folder alone is not public source delivery. No claim that dynamic loading removes these obligations is made. RetrOS-authored files retain Apache-2.0.
