# Changelog

## 0.3.0 preview 2

- Set the main and highlight colours with a controller or touch colour wheel. The highlight colours focus rings, active tabs, raised surfaces and the ends of primary buttons. Scale the interface from 75% to 200%.
- The Backups page groups each export with its matching restore action. Buttons wrap on narrow displays. Home, Library and Settings buttons share a single rounded outline for the fill and press effect.
- Nintendo 3DS can display the main screen full size with an optional second-screen inset. A controller hotkey switches to a thumbstick stylus.
- Windows CI preserves upstream line endings when verifying the native cores.

## 0.3.0 development — CPS-2 arcade games — 2026-12-03

- Play Dingoo CPS-2 games directly from the Arcade library using the bundled ARM64 MAME 2016 core. The scanner recognises loose `.cp2` files and games wrapped individually in ZIP or 7z. The Windows companion accepts the same files.
- Identify game revisions from their chip checksums and use parent chips stored in the same package. Existing Arcade library entries keep their artwork, favourites and play history when rescanned.

## 0.3.0 development — library follow-up — 2026-11-28

- Fix the Systems crash when a Switch library is present and add a safe identity fallback for future systems.
- Make every core-settings category visible, with cross-category search, an All view and option counts. Label the pause tabs Game settings and Core options.
- Correct Play! audio queuing and PAL frame cadence; expose supported system language, widescreen and audio-batch settings. Keep native PS2 performance limitations explicit.
- Complete the SAF/import/delete, Geolith firmware/state and Eden homebrew lifecycle checks described in the expansion report. The critic was skipped at the user's request.

## 0.3.0 development — dynamic library and companion management — 2026-11-27

- Add live document-tree libraries with use-in-place or verified import, readable managed folders, missing-file reconciliation and confirmed ROM deletion. Source changes cancel obsolete scans before changing grants or rows.
- Expand the paired Windows companion with the device's actual library and covers, game edits, reviewed deletion, private account entry, individual and batch scraping, background customization and selected settings.
- Add activated-only themed text entry and automatic initial controller focus. Improve batch-search normalization while preserving platform and title checks.
- Make artwork archives portable across installations: match by system and content identity, then unambiguous paths or normalized titles. Retain existing covers by default and preserve the destination's favourites, play history and saves.
- Integrate experimental ARM64 Stella 2023, ProSystem, Beetle NeoPop, Geolith, selected MAME drivers, Play! and Eden. Supply pinned sources, patches and notices; no user ROMs, proprietary firmware or keys are bundled. Gameplay, performance and release qualification are recorded in [the expansion report](docs/library-companion-expansion.md).

## 0.3.0 development — Home, Background Studio and expanded systems — 2026-11-26

- Add reactive Home collections, compatible latest-snapshot launch and durable active playtime. External-emulator time is explicitly estimated.
- Add Background Studio with 632 outlines in 62 packs, presets, tabbed controls and portable settings. The authenticated Windows companion inherits the selected scene. Both renderers preserve the N64 SVG transform and cache visible sprites; animation uses bounded work and corrected frame pacing.
- Add all-system artwork ZIP backup/import with deduplication, checksums, provider credits and existing-artwork preservation. A real 1,609-game archive export/import passes on the OPPO.
- Add selectable native performance overlays, phone-display controls with capability checks, and right-thumbstick page/modal scrolling.
- Integrate source-built ARM64 PPSSPP, Flycast and melonDS DS, and Wii through official Dolphin. New profiles remain experimental; Dreamcast retail/VMU testing awaits supplied ROMs.
- Correct PSP system-dialog assets, DS touch/control layout, Wii automatic controller-profile persistence and motion passthrough. Fix Dolphin reopening in the same process after exit.
- Pass 594 release tests across 95 suites, zero lint errors, native ABI contracts and actual APK/signature/resource checks. Independent final critic: 8.2/10, development-phase PASS. See the phase review for device evidence and remaining limits.

## 0.3.0 development — native polish and 3D cores — 2026-11-26

- Add built-in ARM64 N64 (Mupen64Plus-Next), PS1 (SwanStation) and GameCube (official Dolphin adapter), with pinned corresponding sources and complete upstream notices.
- Add multiple named save states with checked previews, date/core information, explicit load/replace/rename/delete and separate exit without a state. New states scroll into view; loading stays paused until Resume.
- Add console-shaped/coloured touch layouts, guided persistent 24-control profiles, profile-aware native menus/dialogs and battery percentage.
- Expose grouped core settings, apply supported live changes and identify restart-only or unsupported settings accurately.
- Repair native controller reconnect and HDMI unplug/replug recovery. The user-confirmed OPPO/Xbox GameCube journey now preserves the paused game and returns usable controls at the correct TV size, with no cutout offset.
- Replace the supplied N64/GameCube background outlines and cache rasterized glow textures in Android and Windows to reduce per-frame vector work. Mixed navigation timings improved; this is not a universal smoothness guarantee.
- Reviewed candidate passes 573 tests / 89 suites, zero lint errors and actual APK/native/resource audits. Independent critic: 8.3/10, scoped local phase PASS. Broader device/catalogue limits remain recorded separately.

## 0.3.0 development — native HDMI reattachment — 2026-11-26

- Both debug and signed release pass 531 tests across 81 suites, zero failures/errors/skips and zero lint errors; warnings are 71 debug / 72 release. Frozen release APK: `c51d3e730a45b4a9429c236941d137ad20935170bc7812990d8710c5b39211ea`; debug: `50cdd3ef4dbe785f26aa95a9fb253529d4747368900822b9c107c4f63f0a6510`. Physical HDMI reconnect still fails on the release: the same paused native session remains on phone display 0 and the TV mirrors it. Unplug phone fallback passes. No phase acceptance or source freeze is claimed.
- Added a bounded foreground request to move the existing native task from the phone to the currently selected public output after HDMI reattachment. Token-only relocation cannot start a new native session; the existing session and original launch intent survive activity recreation, and gameplay remains paused. Focus/lifecycle changes, dialogs, exit, stale replies and changed outputs cancel the request. This path uses public Android APIs and does not require the optional accessibility monitor.
- Moved Play, Favourite and provider controls before long game descriptions; Play above the long paragraph is visually verified on the OPPO. After the failed reconnect, normal Save and return closed the game and restored the same GBC detail on independent HDMI display 6.
- Source identity is base HEAD `daad46d1d14c769b3471c91429cf897651e9bb9d` plus the November 26 working-tree changes, not that commit alone. Matching source archive/rebuild awaits the physical retest and documentation freeze.
- The actual signed APK passes independent signature, component-boundary, native ELF, 16 KiB ZIP, catalogue and licence checks. All 26 native libraries and the binary manifest remain byte-identical to `4d319…`.
- The exact release passes a preserving disposable-emulator update with four complete game rows and five save hashes unchanged. Normal unsafe-ZIP Play shows **Stopped** and the unsafe-path error, returns to the same Game page and leaves Library usable; original diagnostic rows/saves remain unchanged and no escaped/staged fixture remains.
- Work stopped at the user's request. Remaining required local work and separate operational handoffs are listed in the November 26 handoff.
- On the installed `4d319…` candidate, Save and return after the failed HDMI reconnect restored the same scrolled GBC detail on independent 1280 × 800 HDMI display 5. RetrOS was selected as default Home through Android's normal chooser; the optional monitor remains off and native controller-focus recovery remains unverified.

## 0.3.0 development — native hardware follow-up — 2026-11-26

- Both debug and signed release pass 519 tests across 79 suites, with zero failures/errors/skips and zero lint errors. The frozen signed candidate is `4d319334dc862f00c92c52d856e7a4005ffbf168bf9204dbbec5252834d164b3`; its source includes working-tree changes beyond the recorded `daad46d` build-start HEAD.
- Added bounded recovery of an already-running native task after controller reconnect and confirmed phone-launcher focus loss, using optional controller access and single-use authorization. Recovery keeps the game paused and rejects intervening dialogs/other apps. Physical validation remains pending because Android currently blocks enabling the optional accessibility service on the OPPO.
- Failed or closed native sessions now show **Stopped**, with the actionable error retained. The signed candidate passed normal unsafe-ZIP refusal/return on the disposable emulator; its preserving update retained all four fixture rows and five native save files.
- Decode named and numeric entities in game descriptions at display time, preserving literal plain text and stored metadata.
- On the frozen `4d319…` candidate, normal GBC Play and corrected quotation display were observed. Physical HDMI unplug exposed the paused native session on the phone. Reconnect failed: the native activity remained on the phone and HDMI mirrored its phone-format output. The later migration implementation above awaits physical retest; source freeze is withheld. No phone-audio claim follows from the screenshot.
- On the preceding `fa4c…` signed OPPO build, the user confirmed GBC/SameBoy and GBA/mGBA physical Xbox controls, Menu + View pause and clean HDMI audio. Normal Save and return journeys were observed. GBC disconnect paused safely; reconnect focus failed and prompted the new implementation above. These observations do not verify the corrected candidate's reconnect behavior.
- Installed `4d319…` on the OPPO through `adb install -r`, retaining its package UID and prior APK without uninstall/clear. App-private data was not inspected for this update. Source rebinding and hardware qualification remain local-readiness work; off-PC signing-backup custody is a separate operational handoff.

## 0.3.0 development — native emulation integration — 2026-11-21

- Added a separate-process Libretro host with software video, paced audio, controller routing, recovery bookkeeping and the RetrOS pause overlay.
- Added an audited bundled core catalogue for SameBoy, Mesen, bsnes, mGBA and BlastEm, plus the real previous SameBoy implementation for version rollback. Native profiles remain experimental; hardware-rendered candidates are explicitly gated.
- Reused the existing library, settings, theme, display and companion interfaces. Added layered core/game/session settings, firmware validation, typed controller-operable options, pinned providers and local opt-in performance reports.
- Added atomic paired battery/RTC storage, version/ABI-isolated states, explicit portable backup/import, captured document-picker requests and terminal protection against disappearing native memory regions.
- Preserved played games' external providers to avoid silently changing save stores. Launch-history failures now report separately from successful game dispatch.
- Added bounded SMD normalization for validated malformed copier headers without modifying source ROMs, retained upstream licences and corresponding-source packaging, and a local release-signing workflow.
- Removed unsupported native Player 2 controls, safely retired earlier saved port-2 preferences, and documented the one-player limit. Both variants pass 496 tests; fresh signed-install battery recovery and native-process crash recovery pass on a disposable emulator.
- Apply saved output-mode preferences to native game windows through immutable launch snapshots; refresh requests and insets after display changes. Android retains control of physical HDMI timing.
- Added authenticated portable signing backups and independent in-memory recovery checks; off-PC custody remains a user handoff. Verified an offline normal-library NES launch/save/load/exit on the OPPO.
- Actual OPPO playback/state and rollback evidence is recorded in `docs/native-compatibility-matrix.md`. At this checkpoint physical native controller/audio/HDMI evidence was still pending; the November 26 follow-up above records the later observations. Remaining release and recovery gates are in `docs/native-release-checklist.md`; the M0–M7 phase is not yet accepted.

## 0.1.0 development review — 2026-11-12

- Added versioned direct APK download buttons for RetroArch variants, PPSSPP, Dolphin and NetherSX2 in Settings → Emulators, using the original projects' HTTPS downloads and Android's normal installation flow.

- Native Compose frontend, SAF/Room libraries, themes, diagnostics, RetroArch/PPSSPP/Dolphin adapters and optional online provider clients.
- Windows companion with local discovery, encrypted pairing, checksum-verified uploads and an internal-storage Android receiver.
- Extensible execution providers for retro, native Android, optional GameNative PC translation and future streaming; Steam library metadata import and Winlator manager handoff.
- Added bounds for document providers and archive inspection, contrast-safe custom themes, explicit backup exclusions and natural keyboard/dialog regression coverage.
- Fixed gamepad A/B and joystick delivery to dialog windows, vertical navigation out of single-line editors, and long option-list traversal.
- Added bounded, encrypted offline achievement snapshots with fetch timestamps and account-change invalidation.
- Fixed portrait artwork scrolling, per-game editor/search state, short landscape navigation and standalone emulator preference. PPSSPP uses its physically verified stable URI launch and documented two-step exit.
- Fixed Android hardware-backed TLS compatibility; verified real LAN discovery, saved pairing, transfers, cancellation, no-overwrite and checksum rejection on the connected phone.
- Added cancellable bounded Windows folder indexing and corrected device labels, accessibility names, button contrast and keyboard focus.
- Verified RetroAchievements profile/progress/recovery, TheGamesDB cover application/persistence, and NES/PSP/GameCube gameplay and returns on Android 16 ARM64.
- Removed verbose page introductions and coordinated panels, borders, navigation and buttons with the selected main colour. Fixed contrast on translucent/glowing surfaces and a colour-rounding loop stall; verified custom-colour persistence on the phone.
- Verified nine more console journeys: SNES, Game Boy, GBA, N64, Mega Drive, Atari 7800, Neo Geo, PlayStation and Wii. All launched from RetrOS, accepted gameplay input and returned normally. Ten additional files transferred and retried successfully; the PlayStation CUE/BIN set remains one library entry.
- Corrected the PCE/SuperGrafx default core and added audited cartridge/computer format aliases to Android and Windows. Shared formats require system selection; unsupported CCD/MDS descriptors do not create duplicate/orphan launch entries.
- Added PS2 through NetherSX2 2.1, verified Burnout 3 transfer, BIOS setup, race input and normal return on the Samsung phone using Vulkan. Added explicit shared CSO classification and launch-access regressions.
- Clarified ScreenScraper app developer approval versus member login, with a forum shortcut, access guide and unsent application draft.
- 114 Android tests and build/lint pass; 21 isolated Windows checks pass alongside the earlier live protocol/GUI journeys. Independent score remains **8.8125/10**. ScreenScraper/SteamGridDB live verification, systems without test content and remaining hardware/runtime checks stay open; see the verification report.

