# Native 3D integration — 26 November 2026

The ARM64 application now includes Mupen64Plus-Next for N64, SwanStation for PS1 and a dedicated adapter for current official Dolphin for GameCube. They run inside RetrOS's isolated `:emulation` process. External emulator providers remain available. These profiles are experimental: one passing title does not qualify a console's whole catalogue.

## Execution and settings

N64 uses ARM64 dynarec, GLideN64 GLES3 and HLE RSP. SwanStation supports OpenGL/software rendering and defaults to 2x resolution; supported scale choices stop at 4x to fit the host's 4096-pixel render-target bound. Their common EGL host implements GPU framebuffer/procedure callbacks and screenshot readback. Context destruction happens before game unload, because SwanStation's callback still requires its emulated GPU.

Dolphin owns its CPU/GPU/Cubeb audio threads. The RetrOS adapter handles Android surfaces, input, pause, configuration, state transactions and preview capture. Defaults are Vulkan, 1x internal resolution and HLE DSP. No Nintendo IPL is packaged. The official free DSP/font replacements are bundled with their notices. The adapter disables analytics and supplies an empty Android metadata callback required by upstream's lazy analytics object.

The catalogue exports 65 N64, 114 SwanStation and 235 Dolphin options. Dolphin has 178 editable options; unsupported Wii/peripheral/path features stay visible with a reason instead of advertising ineffective switches. Tabs and groups use upstream labels where available. Audited dynamic options apply while paused; startup-only choices show that they apply on the next game launch. PS1 renderer/BIOS/region and Dolphin renderer/CPU/DSP changes require restart. Game overrides persist; session and inherited host settings remain separate.

Large files are streamed to a bounded private staging area. CUE tracks use validated relative names; RVZ is read through Dolphin. Compressed 7z/RAR disc archives must be extracted first. This phase provides one native player; four-player assignment, PS1 disc swapping and Wii peripherals are not advertised.

## Saves and controllers

Each game has multiple named state slots and checksum-bound thumbnails, visible in its information page and running pause menu. State metadata includes date, size and exact core/version/ABI identity. Load and replacement are explicit, with rename/delete actions. A cold state launch stays paused until Resume. Exit without state does not create a new state; ordinary cartridge RAM or memory-card persistence still applies. Loading a state is separate from importing cartridge saves.

Dolphin state payloads are compressed and bounded, with rollback on failed restore. GameCube memory cards live in managed per-game Dolphin storage and are saved by the engine. The generic cartridge RAM import/export buttons are hidden for GameCube because they do not export these cards; full portable GameCube-card backup is a further feature.

Native controller profiles capture 24 digital/analogue controls, calibrate axes and identify hardware without persisting transient Android device IDs. Standard Android mappings work by default. Custom profiles also map pause-menu controls. Reconnect clears held input and pauses; GameCube supports analogue L/R pressure. Only the assigned player supplies analogue input. Digital-only pads can steer N64/GameCube; neutral analogue sticks do not turn the D-pad into an analogue stick.

## Build and source

Exact upstream pins and selected dependencies are in each core's provenance. `source-files.sha256` verifies retained bytes. Source import scripts preserve Git byte identity, omit 39 unused desktop executables/static libraries/reference dumps with recorded hashes, and collect complete notices (21 N64, 8 SwanStation, 63 Dolphin, including full copyright/licensing comments retained from inventoried source headers).

Dolphin builds separately with CMake 3.31.6 and NDK 28.2.13676358; set `RETROS_DOLPHIN_CMAKE` to that executable. Its pinned Cubeb source is supplied and FetchContent downloads are disabled. The other native targets use SDK CMake 3.22.1. `scripts/build-native-cores.ps1` builds both graphs for ARM64. Gradle packages the resulting library and verified Sys resources automatically.

The corresponding-source package contains nine core trees and the host/adapter/build changes. `native/source-package-public-inputs.json` lists 220 exact-hash upstream resource/build/test inputs which would otherwise match conservative archive exclusion rules. Four reviewed public crypto test-key/PEM-header literals are narrowly allowed by path and hash. No account, signing key, user ROM, firmware dump or save is included. See [source distribution](source-distribution.md); no public distribution is implied by preparing a private archive.

## Evidence and remaining qualification

On OPPO CPH2025, N64 F-Zero X runs around 60 emulated FPS, PS1 Alien Trilogy around 60 FPS and PAL GameCube Hot Wheels World Race around 50 FPS. The user confirmed physical Xbox gameplay controls, native pause and HDMI audio for all three: GameCube on e766…/e062…, PS1 on e062…, N64 on 7de5…. These are short observations, not an endurance or arbitrary-game guarantee.

Multiple GameCube and N64 states restore visibly different game positions with matching previews. Rename persists on the library page; replacement updates the preview/timestamp; deletion keeps other slots; exit without a state leaves the slot count unchanged. Cold state launches remain paused until Resume. PS1 clean exit returns to the same detail with its emulation process alive and no new crash.

Physical GameCube controller reconnect and HDMI unplug/replug now pass on e062…: usable phone while disconnected, the same paused session returns at correct TV size and controller navigation works. Logs preserve the same task/process moving to the newly enumerated output. Accessibility stayed off; no restricted-setting bypass was used. The earlier failed candidates remain in the chronological progress record. This is one tested OPPO/Xbox journey, not a universal focus lock.

The final critic corrections remove ineffective Dolphin audio latency controls, narrow N64 accessories to memory/no pak, and route custom HAT and axis-bound confirmation through native menus and dialogs. Full all-controller-model, physical 24-step wizard, extended per-core endurance and other-OEM tests remain future qualification. Repeated Dolphin surface replacements retain old native windows until session exit for GPU safety; extended hotplug resource behavior needs measurement. Multiplayer, PS1 disc swapping, native achievement earning and portable GameCube-card export are separate future features.
