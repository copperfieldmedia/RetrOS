# SameBoy native core

This directory builds SameBoy **1.0.5**, commit `99bd15ccb151f4282e4239297c65a300815bd78d`, as the real Libretro shared library `libretros_sameboy.so`. It contains 76 unchanged upstream files and seven audited open-source bootstrap assets. The Android build needs no network access, SDL, graphics driver API, C++ standard library, RGBDS, or proprietary firmware.

Use `add_subdirectory()` from the host CMake project and depend on target `retros_sameboy`. Its Libretro ABI header is `upstream/libretro/libretro.h`. CMake checks the upstream source inventory and every bootstrap hash, generates C arrays in the build directory, compiles the exact source list from upstream `libretro/Makefile.common`, and exports `retro_*` symbols using upstream `libretro/link.T`.

The checked-in bootstrap binaries come from the official matching release, not a Nintendo firmware dump. `provenance.json` records their individual hashes, the immutable source archive hash, the official release archive hash, and the publisher's checksum URL. Only the seven enumerated bootstrap files are extracted from that archive. No Windows executable or DLL is vendored or executed. Their assembly and artwork inputs remain under `upstream/BootROMs`.

Restore and verify inputs from the repository root:

```powershell
./scripts/prepare-sameboy.ps1
./scripts/prepare-sameboy.ps1 -VerifyOnly
```

The restore command uses the ignored artifact cache, downloads missing archives over HTTPS, and refuses any hash mismatch. `-VerifyOnly` is fully offline. An intentional update requires a new audit of the source pin, full source inventory, bootstrap assets and notices; changing a version label alone does not update this core.

Build independently with the installed Android SDK CMake (replace the SDK path for another machine):

```powershell
$sdkPath = 'C:/Users/robja/AppData/Local/Android/Sdk'
& "$sdkPath/cmake/3.22.1/bin/cmake.exe" -S native/cores/sameboy -B artifacts/native-core-build/arm64-v8a -G Ninja "-DCMAKE_MAKE_PROGRAM=$sdkPath/cmake/3.22.1/bin/ninja.exe" "-DCMAKE_TOOLCHAIN_FILE=$sdkPath/ndk/28.2.13676358/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DCMAKE_BUILD_TYPE=Release
& "$sdkPath/cmake/3.22.1/bin/cmake.exe" --build artifacts/native-core-build/arm64-v8a --parallel 6
```

Use a separate build directory and `-DANDROID_ABI=x86_64` for the Android emulator. Both cross-builds passed on 20 November 2026 using NDK r28c, Clang 19.0.1 and CMake 3.22.1. ELF inspection confirmed AArch64 and x86-64 libraries, `libretros_sameboy.so` SONAME, the exported lifecycle functions, and only Android `libc`, `libm`, and `libdl` dependencies. Compilation is not evidence of device playback; host test results are recorded separately.

The archive-to-source and bootstrap-to-C paths are reproducible from pinned bytes. Independent rebuilding of the bootstrap binaries from RGBDS assembly has **not** yet been verified. Upstream's `make bootroms` needs RGBDS (`rgbasm`, `rgblink`, `rgbgfx`), GNU Make, core utilities and a native C compiler for `BootROMs/pb12.c`. Its `Makefile` is retained as a reference; it expects the complete upstream checkout for other frontend targets. The pinned source archive URL provides that checkout.

The host must accept XRGB8888 video and return a sensible unsigned sample rate, such as 48000, for `RETRO_ENVIRONMENT_GET_TARGET_SAMPLE_RATE` (`81 | RETRO_ENVIRONMENT_EXPERIMENTAL`). Otherwise this release defaults to roughly 2.1 million samples per second. It loads `.gb` and `.gbc` bytes directly (`need_fullpath=false`); query AV information after loading. Copy pixel rows using `pitch`, consume stereo signed 16-bit audio frames, supply input callbacks, and preserve battery RAM and RTC separately before unloading. Save states require at least one executed frame and must retain the core identity/version. Optional APIs must report unsupported accurately.

Ship `licenses/` with every binary distribution and retain it, the complete vendored source, bootstrap inputs, provenance and build/restore scripts in source archives. SameBoy's MIT/Expat licence permits this embedding without relicensing the RetrOS host. The restrictive iOS directory and separate HexFiend code are absent.
