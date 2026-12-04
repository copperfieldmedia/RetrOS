# NES and SNES source-build audit

Audit date: 2026-11-20. This report covers the selected source files and local build adaptations, not every file in either upstream repository. It does not establish game compatibility, sustained performance, controller correctness or display behaviour on a device. Device results belong in the project validation record.

## Selected upstreams and build identities

| System | Upstream and exact revision | Local target / library | Redistribution profile |
| --- | --- | --- | --- |
| NES | [libretro/Mesen](https://github.com/libretro/Mesen/tree/0102910c39ad1a62bc3f784466f3f67ca9eae335), `0102910c39ad1a62bc3f784466f3f67ca9eae335`, committed 2026-04-20; core version 0.9.9-retros1 | `retros_nes` / `libretros_nes.so` | GPL-3.0-only combined binary; Mesen itself GPL-3.0-or-later, with additional compatible dependency terms below |
| SNES | [libretro/bsnes](https://github.com/libretro/bsnes/tree/63ee22f7af8f5d1ada295c2c98fd7bf261fa62a7), `63ee22f7af8f5d1ada295c2c98fd7bf261fa62a7`, committed 2026-09-04; local version 115-retros1 | `retros_snes` / `libretros_snes.so` | GPL-3.0-only, with compatible dependency terms below; standard cartridges only |

The exact archive URLs and SHA-256 values are recorded in each core's `provenance.json`. Mesen archive SHA-256 is `375a885c397685a5aad82bd14f68e1b30d8e78405471344629a6f2a04c8a9e04`; bsnes archive SHA-256 is `8c6b703c063514c2f5e88850dd3ccd9307a89da9532bc00faa21fc29dd268ebf`. Recent upstream commits establish source provenance, not a promise of stability. Both are Libretro development revisions.

## Licence findings

Mesen's [pinned README licence declaration](https://github.com/libretro/Mesen/blob/0102910c39ad1a62bc3f784466f3f67ca9eae335/README.md) grants GPL version 3 or later. Its compiled xBRZ dependency specifies GPL version 3 with an additional MAME linking exception. That exception is not needed or invoked here. The combined profile therefore elects GPL version 3, rather than asserting that every component permits a later GPL version.

| Mesen component | Source licence assertion | Preserved evidence |
| --- | --- | --- |
| Core, mapper headers, database, Libretro implementation and ordinary utilities | GPL-3.0-or-later | `upstream/README.md`, `upstream/LICENSE` |
| xBRZ | GPL-3.0 with MAME exception, not used | File headers and `licenses/xBRZ-GPL3-notice.txt` |
| Scale2x/Scale3x | GPL-2.0-or-later; GPL3 election permitted | File headers; `licenses/GPL-2.0.txt` |
| blip_buf, nes_ntsc, HQX | LGPL-2.1-or-later | File headers; `licenses/LGPL-2.1.txt`; dependency notices |
| KreedSaiEagle filters | GPL-3.0-or-later | File headers crediting the RetroArch contributors |
| Libretro API and inline headers | MIT | `licenses/libretro-MIT.txt` |
| OPLL / emu2413 and picoPNG | Zlib | `licenses/OPLL-zlib.txt`, `licenses/picoPNG-zlib.txt` |
| CRC32 adaptation | Zlib | Source declaration plus original author's [pinned licence](https://github.com/stbrumme/crc32/blob/7a028136d54f8fe93b7cf533ca098f0bf30c3fbd/LICENSE), copied as `licenses/CRC32-zlib.txt` |
| stb_vorbis | MIT OR Unlicense; MIT elected | `licenses/stb-vorbis-MIT-Unlicense.txt` |
| miniz | Unlicense | `licenses/miniz-Unlicense.txt` |
| MD5 | Public-domain dedication with explicit permissive fallback | `licenses/md5-public-domain.txt` |
| SHA1 and SevenZip/LZMA SDK C subset | Public-domain declarations | Source headers, `licenses/SHA1-public-domain.txt`, dependency notices |

bsnes's [pinned licence](https://github.com/libretro/bsnes/blob/63ee22f7af8f5d1ada295c2c98fd7bf261fa62a7/LICENSE.txt) explicitly grants GPL version 3 and no other version for bsnes, and ISC for nall/libco. Its selected tree includes the following additional components:

| bsnes component | Source licence assertion | Preserved evidence |
| --- | --- | --- |
| Emulator, SNES processors, cartridge code, filters and Libretro implementation | GPL-3.0-only | `upstream/LICENSE.txt`, `upstream/GPLv3.txt` |
| nall, libco | ISC | `licenses/bsnes-ISC.txt` and source notices |
| SameBoy C subset used by upstream's SGB implementation | MIT | `licenses/SameBoy-MIT.txt` (SGB loading is disabled in this build) |
| SPC_DSP and snes_ntsc | LGPL-2.1-or-later | File headers; `licenses/LGPL-2.1.txt`; dependency notices |
| LZMA SDK implementation | Public-domain declarations | Individual source headers and dependency notices |
| Libretro API header | MIT | `licenses/libretro-MIT.txt` |
| S-DD1 decompressor | Public-domain original with bsnes port under repository terms | Source header crediting Andreas Naive |

DSP-4 and ST-0010 contributor notices are retained in the source and dependency notices. Those files carry no separate noncommercial restriction in the selected upstream tree and are distributed under the repository's GPL3 declaration. Their cartridges are rejected by the limited runtime profile. No Snes9x source tree, prebuilt core, noncommercial licence, commercial game or original firmware binary is bundled by this integration.

The retained Hitachi DSP `data-rom.cpp` consists of mathematical lookup tables; its source explicitly describes the tables as noncopyrightable. That upstream assertion is recorded here rather than treating its array name as permission for arbitrary firmware. Hitachi DSP cartridges are rejected by the runtime profile.

`native/cores/{mesen,bsnes}/license-inventory.tsv` maps every vendored file and its SHA-256 to the applicable source assertion. Files without an individual override inherit the repository or component declaration; that is explicitly identified in the evidence column. The inventory is a source-level licence audit, not an independent reconstruction of every contributor's chain of title. Full notices reside in each core's `licenses/` directory and are hashed by `notices.sha256`.

## Combined APK obligations

Bundling these linked GPL cores means the combined distribution must satisfy GPL version 3. The project's own Apache-2.0 notices and licences should be retained; this change does not replace the repository's licence. Apache confirms that [Apache-2.0 code may be included in GPLv3 works](https://www.apache.org/licenses/GPL-compatibility.html). An APK containing these cores must not be represented as an Apache-only binary.

Before distributing the combined APK, supply the complete corresponding source for that exact build, including the app/host, audited core source, local modifications, build scripts and build instructions; preserve all copyright and licence notices; identify modifications; and fulfil applicable GPL installation-information requirements. Keep required LGPL terms or the permitted GPL conversion election with the source distribution. The included source directories and preparation scripts support these obligations but do not replace a release-specific source package and distribution process. No executable-code downloader is introduced.

## Firmware and runtime scope

**Mesen:** software XRGB8888 rendering, standard Libretro controllers, states, and exposed cartridge save RAM. Catalogue extensions are `nes`, `unf`, `unif`; the RetrOS wrapper no longer advertises FDS. No FDS BIOS is bundled. The marked `0.9.9-retros1` adaptation stores video/audio/input callbacks independently before initialization, applies them after initialization, and safely accepts later updates. This fixes the upstream wrapper's pre-initialization null dereferences under the [documented Libretro startup order](https://docs.libretro.com/development/cores/developing-cores/). It also consumes the basic game-info data/size fields when extended game info is unavailable.

The same adaptation disables all direct BatteryManager filesystem reads/writes, so host-owned atomic SAVE_RAM storage is the sole cartridge battery persistence route. It rejects content requesting persistent stores not represented by exposed SAVE_RAM: CHR battery, EEPROM, flash/FDS patches, and extra Namco audio battery bytes. ASCII Turbo File/Battle Box storage peripherals are not advertised and cannot be selected. It does not silently claim those saves are preserved. Standard cartridge SRAM remains exposed. `transform-source.py` recreates the three marked files from the exact pinned archive; provenance retains original and modified hashes, author/date, and the file licence inventory is updated. Disk control, unusual controllers, HD packs, filters and every mapper are not claimed as device-validated features.

**bsnes:** software 0RGB1555 rendering, `sfc`/`smc` standard cartridges, two joypads, save states, and one standard cartridge SRAM allocation. The source adaptation deliberately excludes the original sound-processor IPL bytes and SGB boot arrays. Every launch requires a user-supplied `ipl.rom` in the Libretro system directory:

- Size: 64 bytes.
- Expected SHA-256: `c95f88b299030d5afa55b1031e2b5ef2dff650c4b4e6bb6f8b1359436521278f` (calculated from the pinned upstream reference without retaining those bytes in the vendored source).
- The core checks presence/size; the host firmware validator should enforce the catalogue hash.

This is an intentional difference from upstream's embedded-IPL behaviour. Do not advertise zero-firmware SNES launch for this package. Do not download firmware automatically.

The bsnes profile rejects all coprocessor, RTC, auxiliary-slot, SGB, BS-X and subsystem configurations. This includes DSP cartridges, SA-1, SuperFX, S-DD1, SPC7110, OBC1, MSU1, Cx4, ST-0010 and additional cartridge slots. These engines may exist in upstream source, but their save-memory/firmware contracts have not been integrated here. Standard LoROM/HiROM cartridges expose `cartridge.ram` through `RETRO_MEMORY_SAVE_RAM`; direct standard `.srm` reads and writes are disabled so the host owns atomic persistence and backups. State files are specific to this core revision, profile and ABI; do not migrate or substitute them across cores or revisions.

The local changes are deterministic in `native/cores/bsnes/transform-source.ps1`. `provenance.json` records both original and transformed SHA-256 for each modified file. The four adapted files are:

1. `resources.hpp`: remove embedded original IPL bytes; keep the board-description data.
2. `icd.cpp`: remove the original SGB boot include and reject SGB loading; `boot-roms.cpp` is excluded entirely.
3. `program.cpp`: obtain IPL from user-supplied memory; disable direct standard SRAM file access; include cartridge definitions for the host-save interface.
4. `libretro.cpp`: report `115-retros1`, negotiate software pixel format, validate firmware presence, propagate failed loads, reject unsupported cartridges/subsystems, and expose standard cartridge SRAM.

## Offline build and verification

The checked-in source selection contains core code, required headers/data, original build descriptions, licence evidence and attribution. Desktop UI, rendering frontends and unrelated application resources are omitted. CMake uses explicit source lists matching the pinned upstream Libretro build rules. Source and notice hashes are verified by the preparation scripts; source hashes are checked again when CMake configures. No network call occurs during normal CMake/Gradle builds.

From the repository root in PowerShell:

```powershell
./scripts/prepare-mesen.ps1 -VerifyOnly
./scripts/prepare-bsnes.ps1 -VerifyOnly

$sdkRoot = Join-Path $env:LOCALAPPDATA 'Android/Sdk'
$cmakeTool = Join-Path $sdkRoot 'cmake/3.22.1/bin/cmake.exe'
$ninjaTool = Join-Path $sdkRoot 'cmake/3.22.1/bin/ninja.exe'
$ndkToolchain = Join-Path $sdkRoot 'ndk/28.2.13676358/build/cmake/android.toolchain.cmake'
foreach ($core in @('mesen', 'bsnes')) {
    foreach ($abi in @('arm64-v8a', 'x86_64')) {
        $buildPath = "artifacts/native-$core-$abi"
        & $cmakeTool -S "native/cores/$core" -B $buildPath -G Ninja `
            "-DCMAKE_MAKE_PROGRAM=$ninjaTool" "-DCMAKE_TOOLCHAIN_FILE=$ndkToolchain" `
            "-DANDROID_ABI=$abi" -DANDROID_PLATFORM=android-26 `
            -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release
        if ($LASTEXITCODE) { throw "Configure failed: $core/$abi" }
        & $cmakeTool --build $buildPath --parallel 4
        if ($LASTEXITCODE) { throw "Build failed: $core/$abi" }
    }
}
```

Omit `-VerifyOnly` to restore exactly the inventory from the pinned SHA-256-verified archive, downloading it only if missing from the cache. bsnes transformations occur before writing firmware-containing archive entries to the vendored tree; excluded SGB firmware is never extracted there. Upstream archives cached under ignored `artifacts/` are research inputs and are not release artifacts.

Build validation uses NDK 28.2.13676358 (Clang 19.0.1), CMake 3.22.1, Android API 26 and static libc++. Both targets were built from source for `arm64-v8a` and `x86_64`. ELF inspection checks machine type, exported Libretro symbols, shared-library dependencies and 16 KiB load-segment alignment. Mesen exposes 26 `retro_` symbols; bsnes exposes 25. The resulting libraries depend only on Android system libraries. Compiler warnings from the upstream code remain recorded in build logs and have not been treated as device validation. Exact local output hashes and commands are recorded in each core's `build-validation.json`.

The initial catalogue status should remain experimental and the bsnes firmware requirement must be visible. Successful compilation is not successful gameplay. The main task separately records any physical-device video/audio/input/state/SRAM tests and unresolved issues.
