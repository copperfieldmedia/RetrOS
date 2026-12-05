# Corresponding source and relinking

This repository prepares a source distribution for the combined RetrOS APK, including its host, UI, build scripts and the bundled native core implementations. RetrOS-authored files keep their Apache-2.0 licence. The GPL-covered combined APK must be distributed under GPLv3-compatible conditions, with the obligations of GPL-3.0-only met because the selected Mesen dependencies and bsnes include GPLv3-only code. Each upstream file keeps its original licence; the root Apache licence is not a claim that every vendored file is Apache-licensed. The full GPLv3 text is in `licenses/GPL-3.0.txt`.

Each release includes a corresponding-source ZIP bound to its signed APK, with checksums in the same release. The ZIP preserves the original bytes of the vendored cores and includes the runtime dependency sources. [Public releases](https://github.com/copperfieldmedia/RetrOS/releases) · [Development source](https://github.com/copperfieldmedia/RetrOS)

### Check out the source on Windows

The attached `retros-corresponding-source.zip` can be extracted directly. For a Git checkout, use a short path. Set the checkout rules before the first checkout so Git preserves the byte hashes in the native inventories. Some nested upstream projects supply their own line-ending and keyword-expansion rules.

```powershell
git clone --no-checkout -c core.longpaths=true -c core.autocrlf=false -c core.eol=lf https://github.com/copperfieldmedia/RetrOS.git
cd RetrOS
Add-Content -LiteralPath .git/info/attributes -Encoding ascii -Value 'native/cores/** -text -eol -filter -ident -working-tree-encoding'
git checkout main
```

## Included material

The Android ARM64 ARMSX2 engine is built separately by `scripts/build-armsx2.py` using NDK r28c, CMake 3.31 and Ninja. Set `RETROS_ARMSX2_CMAKE` to the CMake executable if necessary. The pinned upstream code, shader compiler dependencies, patch, Android adapter and source inventories are under `native/cores/armsx2/`. Run `python scripts/generate-armsx2-options.py --check` to compare the settings catalogue with the pinned core definitions. BIOS images, game discs and optional user-imported patch collections are supplied separately.

The current manifest lists 23 active providers and the previous SameBoy version. The November 27 table below records the earlier expansion. Consult `app/src/main/assets/core-manifest.json` and the per-core provenance for the current versions.

### Expanded Windows bootstrap

On Windows, use Android Studio's JetBrains Runtime 21 for the Android JVM tests. Its file replacement behaviour matches the Android filesystem used by save states and backups. CI uses JBR 21.0.9 build 1163.94.

The complete bundle is tested with Windows, JDK 21, Android NDK 28.2.13676358, CMake 3.31.6, Ninja 1.13.2, Python 3.10+, Git for Windows, MSYS GNU Make 4.4.1 and MSVC x64 build tools. In addition to the normal SDK/JDK setup:

1. Install CMake into `local-tools/cmake-python` (`py -3 -m pip install --target local-tools/cmake-python cmake==3.31.6`), or set `RETROS_EDEN_CMAKE` to its executable. Set `RETROS_DOLPHIN_CMAKE` to the same CMake executable.
2. Put Ninja at `local-tools/ninja-1.13.2/ninja.exe`, or set `RETROS_NINJA`. Set `RETROS_VCVARS64` if the MSVC environment script differs from `C:\Program Files\Microsoft Visual Studio\18\Community\VC\Auxiliary\Build\vcvars64.bat`.
3. Run `scripts/build-host-tools.cmd` to build GENie and the host glslang shader compiler from the supplied source. Set `RETROS_GLSLANG` only if using a different location.
4. Supply the MSYS make executable at `local-tools/msys-make/usr/bin/make.exe`, or set `RETROS_MAKE`. Git Bash supplies its MSYS runtime; set `RETROS_BASH` if Git is installed elsewhere. Use the official GNU Make package from `repo.msys2.org/msys/x86_64/`. Host tools are development prerequisites and are not bundled into the APK.
5. Leave drive letters R:, S: and T: free, or already mapped to the same checkout/build paths. The scripts verify mappings before using them. Set `RETROS_NATIVE_JOBS` to bound Eden parallelism (default two).
6. Run the normal Gradle build. `buildEmbeddedArcade` builds the selected MAME drivers; `buildExpandedNativeCores` includes Play!; `buildEmbeddedSwitch` builds Eden and the supplied FFmpeg source. The FFmpeg flags and host compiler bootstrap are in `scripts/build-eden-ffmpeg.sh` and `.cmd`. Other host platforms require porting/qualifying this bootstrap; they are not claimed to build this full bundle unchanged.

Eden's first build restores only SHA-512-pinned upstream dependency artifacts from the repositories in its `cpmfile.json`. Their matching source, exact recipes, revisions and archive hashes are retained under `native/cores/eden/dependency-sources/`. FFmpeg is built directly from that source, without the upstream binary CI recipe's unavailable optional patch. The source package includes the cached source inputs and full notices. Wii U also uses a hash-pinned ARM64 Mesa Turnip driver with its build recipe and provenance in `native/cores/cemu/turnip/`. No account or console firmware is a build prerequisite.

The archive contains the preferred application/host/native source and all selected core sources, headers, assembly, generation inputs, CMake adapters, transformations and notices used by this build. It also includes the original source generators for the small diagnostic and parser fixtures, the Windows companion/display bridge source, the Gradle wrapper, and full notices for the pinned Android NDK/LLVM runtimes and Gradle build bootstrap. Per-core provenance and hash inventories record source selections and changes.

| Core directory | Version | Exact upstream commit | Shared library |
| --- | --- | --- | --- |
| sameboy | 1.0.5 | `99bd15ccb151f4282e4239297c65a300815bd78d` | `libretros_sameboy.so` |
| sameboy_previous | 1.0.4 | `98da08c3117a7bf39c7329fc662c0d18cb54707d` | `libretros_sameboy_previous.so` |
| mgba | 0.10.5 | `26b7884bc25a5933960f3cdcd98bac1ae14d42e2` | `libretros_mgba.so` |
| mesen | 0.9.9-retros1 | `0102910c39ad1a62bc3f784466f3f67ca9eae335` | `libretros_nes.so` |
| bsnes | 115-retros1 | `63ee22f7af8f5d1ada295c2c98fd7bf261fa62a7` | `libretros_snes.so` |
| blastem | 1.0.1-pre-ec73825 | `ec73825ece2a134beb7825a5fd6fd21a398ff12e` | `libretros_blastem.so` |
| mupen64plus-next | 3.0 | `8623e490a8773fcb6c10f424cebbdb0ac44e88ea` | `libretros_n64.so` |
| swanstation | 1.0.0 | `631f0fb31b809e0f889d7c551fe695788e39c1d3` | `libretros_ps1.so` |
| dolphin | 2026.11.26 | `44a1e006d172b426c489581ee1c362b82438438d` | `libretros_dolphin.so` |
| ppsspp | 1.20.4+96a3b91 | `96a3b9134c58dc2760afe3b9f7fe12bd8efe0580` | `libretros_psp.so` |
| flycast | 2026.11.26+12a7f18 | `12a7f18b81c0c7dc2e52c29b6615c7fe0d496ee5` | `libretros_dreamcast.so` |
| melonds-ds | 1.4.0+f394adb | `f394adbacb5722ee97c1b37c8064da9a25818310` | `libretros_nds.so` |
| stella2023 | 7.0.0-pre+ba52c43 | `ba52c43b9eda950eb0c0eec69cda9b17dee8c39b` | `libretros_atari2600.so` |
| prosystem | 1.3.0+8a88014 | `8a88014287c7a01cd568067e5a557d0a2b2a051f` | `libretros_atari7800.so` |
| beetle-ngp | 1.29.0+a50d5ac | `a50d5ac288a81f2104ddf43195a4efdd15c72227` | `libretros_ngp.so` |
| geolith | 0.5.0+f91bfde.retros1 | `f91bfdee1e821c4078cea68187f72d7ee0f59d1b` | `libretros_neogeo.so` |
| mame | 0.289+5f5a077 | `5f5a07748ce5c239c4118463ce8e6473743d4859` | `libretros_arcade.so` |
| play | 0.30.0+1f27232.retros2 | `1f27232772e484bfb79364b751b84f41f4c87481` | `libretros_ps2.so` |
| eden | 0.2.0-dev+1cd2ecd | `1cd2ecd562c5679c3220129259b64d3f38b862cf` | `libretros_switch.so` |

`dependency-sources/runtime/` contains the published source JAR and POM for each release artifact in `app/src/main/assets/licenses/runtime-inventory.json`. Debug CI also resolves `debugRuntimeClasspath` through `writeDebugRuntimeInventory` and supplies its inventory to `collect-runtime-sources.py --additional-inventory`, so debug-only tooling sources are included too. The supplemental inventory is retained and hashed inside the source archive. `source-index.json` records public repository URLs and SHA-256 values. These are source containers, not runtime binaries. They preserve the published source and metadata; they are not full upstream Git checkouts. Gradle rebuilds the application using its pinned public Maven dependencies. Rebuilding an upstream dependency itself may also require that project's build checkout/tooling identified by its POM and source notices. Resolve any further corresponding-source requirement for a changed dependency before distributing that changed dependency; a source JAR alone must not be represented as a verified, independently reproducible upstream build.

No user ROM, proprietary firmware dump, save, account credential, signing key, private device artifact, build output or Git history is included. The archive includes the MIT SameBoy-authored replacement bootstraps and their source, SwanStation's MIT OpenBIOS, and Dolphin's free DSP/font replacement resources with upstream notices. It does not include Nintendo or Sony firmware dumps. SameBoy official release bootstrap bytes are verified and converted deterministically to C; identical assembly reproduction has not been established. The Gradle wrapper JAR is a documented build bootstrap exception.

The exact path/hash entries in `native/source-package-public-inputs.json` permit legitimate upstream build inputs, resources and test fixtures which otherwise match conservative archive exclusions. Public upstream cryptographic test-key/header literals are explicitly identified and hash-locked, not blanket exemptions for secrets. Unused desktop executables/libraries and protocol dumps are removed with hashes and reasons in provenance. Generated diagnostic game binaries are excluded and recreated from their original source when needed.

MAME’s `upstream/scripts/build/` directory contains Python source for layout, driver and resource generation. Play! also builds Zstandard from CMake sources under its dependency’s `build/cmake/` directory. The per-core inventories and public input list include these source files. The native host uses the shared `native/cores/verify-source.cmake` helper to check the files at configure time.

GitHub Actions builds the seven independent Android native bundles on separate Windows runners. Each uses the same Gradle task as a local build. The Android verification job collects the bundles from its own workflow run, builds the remaining libraries and checks every ABI and core listed in the packaged manifest. A cache hit requires an exact fingerprint of the native source tree, build scripts, Android build configuration, catalogues and workflow toolchain.

Inside the APK's notices only, `.cache` directory components are named `dependency-cache` and other dot-directory names use a `dot-` prefix so Android's asset packager does not omit their licences. Notice bytes remain unchanged; the package audit verifies this mapping against every source notice.

## Produce and verify the archive

Run from the project root with Python 3.10+ and PowerShell 7. The core trees already contain offline build inputs; `-VerifyOnly` never downloads a core. The collector downloads only public source JARs and POMs into ignored artifacts. It does not execute them.

```powershell
foreach ($core in @('sameboy','sameboy-previous','mgba','mesen','bsnes','blastem')) {
    & "./scripts/prepare-$core.ps1" -VerifyOnly
}
python scripts/collect-runtime-sources.py
python scripts/package-corresponding-source.py create
python scripts/package-corresponding-source.py verify artifacts/source-compliance/retros-corresponding-source.zip --check-workspace
```

The output includes a deterministic ZIP, a SHA-256 sidecar and a manifest. Entries have fixed timestamps, sorted names and fixed permissions. The default uses stored entries. Compressed output is deterministic with the same compression implementation. Every source input is hashed; the packager checks each configured core’s upstream inventory, bootstrap hashes, licence inventory and runtime-source hashes. The allowlist excludes build/cache/private paths. High-confidence credential patterns are rejected. This is an additional safeguard, not a substitute for reviewing the included source and release materials.

To bind a final APK candidate, build from the selected source tree, then rerun:

```powershell
python scripts/package-corresponding-source.py create --apk app/build/outputs/apk/release/app-release.apk
python scripts/package-corresponding-source.py verify artifacts/source-compliance/retros-corresponding-source.zip --check-workspace --apk app/build/outputs/apk/release/app-release.apk
```

Use the actual signed APK path. No APK or signing material is copied into the source ZIP. The binding records the APK hash; it does not prove which source built an arbitrary supplied APK. Retain the build log and provenance separately, verify the packaged native library hashes and catalogue against that build, and regenerate the source candidate after any source edit. If working from an extracted source archive, its bundled dependency sources can be reused with `create --runtime-sources dependency-sources/runtime`.

## Rebuild the APK

Required publicly available tools are JDK 21, Android SDK platform 36/build-tools 36.0.0, Android NDK **28.2.13676358**, CMake **3.22.1** with Ninja plus **3.31.6** for Dolphin, Python 3.10+, and PowerShell 7 for the convenience scripts. The wrapper pins Gradle **9.3.1**, including its distribution SHA-256. The project pins AGP 9.1.0 and the Compose compiler plugin 2.2.10. The Java source target is 17. Install SDK components using the Android SDK Manager and set `ANDROID_HOME`/`JAVA_HOME` locally; local SDK paths are intentionally excluded from the archive.

```powershell
# Set RETROS_DOLPHIN_CMAKE to your CMake 3.31.6 executable.
# Generates only the original test cartridge from the included CC0 source.
python testing/native/generate-diagnostic.py
./gradlew.bat assembleDebug testDebugUnitTest lintDebug --console=plain
```

Use the expanded Windows bootstrap above for this complete bundle. Earlier core build paths also support Linux/macOS, but the new MAME/Eden host bootstrap needs porting before the full APK can build there. A first Gradle build needs public Maven/Gradle repositories or a trusted dependency cache. Emulator libraries compile from supplied source; Eden restores the documented hash-pinned support dependencies. A fully network-isolated toolchain/bootstrap is not claimed.

The full Android CI build uses Windows 2025, JDK 21 and Python 3.10.11 with pinned SDK/NDK/CMake/Ninja/Make inputs and source-built GENie/glslang. A separate Ubuntu emulator job installs those produced debug/test APKs into a disposable x86_64 AVD. It does not rebuild the Windows-only native bootstrap or target a personal device. Source and licence files are protected from Git newline conversion by `.gitattributes`. The workflow prepares matching source alongside its APK; the [Android build history](https://github.com/copperfieldmedia/RetrOS/actions/workflows/android.yml) records the result for each commit.

Android API 26 is the native minimum. The six original cores build for arm64-v8a and x86_64. The current app also builds current SameBoy and the host for its two configured 32-bit ABIs; expansion cores and the previous SameBoy package are guarded to the two 64-bit ABIs. The N64, PS1 and dedicated Dolphin targets currently build for ARM64 only; they are not advertised on x86 or 32-bit devices. CPU DSL generation for BlastEm uses the pinned portable C implementations and deterministic Python hash ordering. The exact local deviations and firmware exclusions appear in each provenance file.

## Modify and relink a core

All application/core source required to rebuild and relink this combination is supplied; recipients may modify LGPL-covered components and debug those modifications. No extra restriction on reverse engineering for that purpose is imposed. For a convenient standalone native rebuild:

```powershell
./scripts/build-native-cores.ps1 -Abi arm64-v8a -Jobs 2
./scripts/build-native-cores.ps1 -Abi x86_64 -Jobs 2
```

The script builds the exact root CMake graph, including JNI and the supported shared libraries, followed by the separate Dolphin build on ARM64. Individual targets are `retros_sameboy`, `retros_sameboy_previous`, `retros_mgba`, `retros_nes`, `retros_snes` and `retros_blastem`, plus ARM64 `retros_n64` and `swanstation_libretro`. `scripts/build-dolphin.py` builds the separate `retros_dolphin` target from its offline vendored submodules/Cubeb. Rebuilding a complete core after changing its LGPL component relinks it with the other supplied source, so no closed object-only application segment is needed for this native relink path. The NDK supplies the standard compiler/runtime objects. Full toolchain notices and exact LLVM base/Android patch revisions are retained under `licenses/toolchain`.

Audited input hashes deliberately reject unrecorded upstream changes. For an intentional modification, preserve the original provenance, mark modified files and dates, update the relevant `source-files.sha256` entry to the modified bytes and update `notices.sha256` if a notice changed. Update the catalogue version/commit identity for a changed implementation so states remain isolated. `prepare-*.ps1` without `-VerifyOnly` restores the audited upstream version; do not run it over your intentional modifications. BlastEm's `generate.py` and bsnes's `transform-source.ps1` show the existing marked modifications.

Then rebuild the APK. It packages the new libraries through the root CMake configuration; no signature bypass, external executable download or arbitrary library-loading feature is required. Debug builds use a locally generated development key. For release builds, the Windows `prepare-release-signing.ps1` and `build-release.ps1` scripts create/use your own local DPAPI-protected identity, or configure your own signing key through Android Studio/Gradle. See `release-signing.md` for backup and password-handling details. No distributor private key is required to create a modified installable build.

To install beside an existing installation without deleting its private data, use a different `applicationId` in your local `app/build.gradle.kts`, build and sign that variant, and install the resulting APK through Android's normal package installer or `adb install`. If replacing the existing package, Android requires the matching signing key for an update. A different key requires a separate application ID or uninstall; uninstall erases private app data, so deliberately export saves first. The source package does not include credentials or a method to bypass Android's signature rules. RetrOS does not enforce a distributor-only core signature or remote authorization server. Check the actual product's installation constraints when a GPL User Product distribution makes additional installation information applicable.

The two SameBoy versions share battery data through the host's core-family identity. Save states remain isolated by version, commit and ABI. Retain a previous verified save before changing builds. The SNES core accepts StackBlender's GPL-licensed sound IPL or an existing verified original. The public APK carries the replacement, its licence and its SHA-256. Its source assembler is under `native/firmware/spc700/src/`.

The package audit rebuilds the SNES IPL, checks its bytes and licence, and verifies that the installer excludes personal firmware assets. Distribute the single APK with its matching source archive. The app imports console dumps from the owner's BIOS folder on each device. See [native installation files](native-install-files.md).

## Deliver source with a binary release

Provide the exact source archive and its hash through the same recipient-accessible release route as the corresponding APK, without extra charge for source access. Preserve access to prior matching source releases for distributed binary versions. Link the exact source revision and matching source archive from the binary release notes. Keep all copyright, licence and modification notices, including nested core and runtime notices, intact. Ensure app-store terms and any EULA do not remove GPL/LGPL recipient rights. MPL-covered source must remain available under MPL terms.

Primary terms are the retained GPLv3 text (sections 5–6), the LGPL-2.1 texts under the affected cores (especially section 6), the mGBA MPL-2.0 text, and each compatible permissive notice. See [the pinned BlastEm GPL text](https://github.com/libretro/blastem/blob/ec73825ece2a134beb7825a5fd6fd21a398ff12e/COPYING), [LGPL 2.1](https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html), [MPL 2.0](https://www.mozilla.org/en-US/MPL/2.0/), and [Android's C++ runtime documentation](https://developer.android.com/ndk/guides/cpp-support). The file-by-file audit and remaining runtime validation boundaries are in `core-licensing.md` and `core-licensing-expansion-nes-snes.md`.

## Expanded native inputs — November 26

PPSSPP, Flycast and melonDS DS are source-built offline through `scripts/build-expanded-cores.py` using NDK 28.2.13676358, CMake 3.31.6, ARM64/API 26 and static libc++. The vendoring script pins recursive dependencies; inventories record local patches and omitted unused binaries. PPSSPP includes its free replacement fonts and complete UI atlas, Flycast includes its source-generated replacement font, and melonDS DS includes replacement DS BIOS/firmware. No user game or original console firmware dump is bundled. Wii reuses the existing pinned official Dolphin tree and RetrOS adapter.

The archive includes the native source trees named in its manifest. Verification accepts at most 5 GiB expanded and 64 MiB per entry, checks filenames and symlinks, and compares the exact inventories. For downloadable releases use the packager’s `--compress` switch. [Publish a release](publishing-releases.md)
