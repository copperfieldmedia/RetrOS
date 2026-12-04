# Native PlayStation 2 in RetrOS

ARMSX2 3.0.1, pinned to `b97f4f1e499da20c6a4e979a9340c26929ea7685`, runs inside the RetrOS native game activity on Android 10 and later on ARM64. The build supports Vulkan, OpenGL ES and a software renderer. Vulkan at native resolution is the default. Existing games keep their selected provider. To switch a game, open its details, select the provider underneath Play game, and choose **RetrOS · ARMSX2**. Play! remains available for its existing saves and HLE BIOS support.

## Setup and menus

- Open **Settings → Emulation → Installed → ARMSX2 → PS2 BIOS and patches**. Import a 4 MiB BIOS from your console into any of the three slots. Auto selects an available BIOS. A specific slot can be selected under System.
- **Settings → Emulation → Core options** exposes profiles for ARMSX2. **Pause → Core options** changes the running game's profile. The same catalogue drives both menus. Its 24 settings cover Video, Filtering, Performance, System, Input and Patches. Restart-only choices show a notice and apply on relaunch. Host settings separately control the controller profile, touch controls, display placement and sound level.
- **Import patch archive** accepts a ZIP of PCSX2 PNACH files. It validates the entries and game identifiers and installs a replacement atomically. Collections may contain nested folders. Individual patches and cheats can also be imported. The engine matches patches to the game serial and executable CRC. **Pause → Core options → Patches for this game** shows the matched groups and the engine's active counts. Widescreen and no-interlacing use their core switches. Named game-specific patches and cheats can be selected individually. For widescreen choose the patch and set the game aspect ratio to 16:9.
- **Pause → States** saves and restores thumbnails through the existing state gallery. **Pause → Backups** exports and restores the game's two memory cards as one verified backup. Raw cards remain authoritative between sessions, and an interrupted two-card import is recovered before the next boot. Play! and ARMSX2 use separate storage and state identities.

## Implementation

The Android adapter passes the window managed by RetrOS to the emulator's graphics thread. The existing host supplies audio, digital and analogue input, content staging and state identity. The metrics overlay reads engine speed and internal FPS independently. A PS2 game rendering at 30 FPS can still be running at 100% emulation speed. See `native/cores/armsx2/adapter/`, `scripts/build-armsx2.py` and the upstream option comparison in `scripts/generate-armsx2-options.py`.

ARMSX2 detaches its base and secrets settings layers after its emulation thread has joined, then releases the game's INI objects. Deinitialisation also clears the layers after an early load failure. This permits back-to-back launches in an Android process that retains the core library and keeps existing save-state compatibility.

## OPPO verification, 2 December 2026

The earlier isolated GLES capture at approximately 40 seconds showed an animated GTA III title transition. A longer run produced the title, cutscene and playable bridge with valid graphics. The GLES probe fell to roughly 70–78% speed in gameplay. The integrated Vulkan build reached the same playable scene at 30 internal FPS and 100% engine speed on the OPPO CPH2025 over HDMI using the system GPU driver.

The installed integration passed alternate BIOS-slot import and automatic selection, launching GTA III from its library page, touch input, pause, saving a state with a gameplay thumbnail, reloading that state, saving a separate Resume snapshot, exporting both cards and restoring them from the 17.30 MB backup. The pause menu applied a live aspect-ratio change and persisted a restart-required widescreen option. Device screenshots and build logs are in the workspace under `artifacts/ps2-integrated-*` and `artifacts/ps-performance-dec02/`.

The OPPO imported 4,437 PNACH files. For GTA III (SLUS-20062, CRC 5E115FB6) ARMSX2 reported one active widescreen patch and rendered the game in 16:9. The tester confirmed steering, acceleration, HDMI audio and the controller pause shortcut. With the game paused, unplugging HDMI showed the same session on the phone. Reconnecting restored it at the correct TV size with controller navigation working. The current single installer imports owner firmware from a library BIOS folder. See [native installation files](native-install-files.md).

The earlier personal test build also launched The Simpsons: Hit & Run from the library on the OPPO. Its opening mission rendered on HDMI, the touch controls moved Homer, and the RetrOS pause menu reported 59.9 FPS. The patches panel identified SLUS-20624 / FC99EC8C and offered its matching widescreen group, initially off. This check covered the first playable scene.

On the same OPPO, isolated fresh directories exercised the installed release setup without clearing the user's library. Public setup installed the verified sound IPL and downloaded all 4,437 patches from the pinned upstream collection. Personal setup installed and verified the sound IPL and eleven personal firmware files, including both PS2 BIOS dumps, and installed the complete patch collection offline. The release passed 650 unit tests and release lint with zero errors.

The earlier PS1 baseline and comparison with the standalone ARMSX2 app are recorded in [the PlayStation investigation](ps-emulation-investigation-20261202.md).
