# Library, companion and core expansion

Test-record filenames below refer to the development checkout.

The Home/Studio release remains frozen separately in
`artifacts/milestones/home-studio-reviewed-20261126`. This report records the following
library/companion development phase. Experimental-core limits remain below.

## Dingoo CPS-2 arcade games — 3 December

The Arcade library automatically selects **CPS-2 · MAME 2016** for a Dingoo `.cp2` game. A ZIP or 7z containing one such game also opens directly, including when the file is inside a subfolder. Existing installations can rescan the library to identify older entries. The Windows companion routes loose `.cp2` games to the CPS-2 folder.

RetrOS reads the game and parent chips inside the package, checks their sizes and CRCs against MAME 0.174, and prepares the identified set in private session storage. The original file stays intact. The core uses MAME's stereo QSound mixer and shares the native pause, input, shader, save-state and core-settings menus. Ordinary chip-set archives continue to use the existing MAME core. A scan of the supplied PC collection matched 58 loose files to 36 distinct board revisions.

All 36 revisions passed short single-player tests on the OPPO CPH2025. The 39 test runs covered the 11 existing 7z library entries, loose games and a ZIP-wrapped game. Each run exercised Coin, Start and action inputs, produced changing video and audible sample data, then closed and reopened the core. Both the first and ninth frames after restoring matched the same points in the original session. Cabinet buttons 1–6 follow the numbered RetrOS touch panel. The release passed 688 unit tests and the package audit. Broader Android hardware, multiplayer and extended play remain untested. Device results (`cps2-device-verification.json`) · APK audit (`cps2-release-audit.json`)

## Delivery follow-up — 28 November

The following observations supersede the pending hardware items in the 27 November
checkpoint below. The user explicitly requested skipping the critic for this pass;
no new critic score or independent acceptance is claimed.

- Systems browsing reproduced an exception for the missing Switch card identity.
  A Switch card and a safe fallback now replace the throwing map lookup. The
  regression test scrolls through and opens every populated system.
- Core options now have visible wrapping categories, an All view, search across
  categories and option counts. Pause tabs distinguish Game settings from Core
  options. All 1,094 declared options across 19 versioned inventories include every
  captured upstream key. Unsupported host features remain visibly unavailable.
- Alien Trilogy ran in the embedded SwanStation core at approximately 59–61 FPS
  (about 100% speed), including playable first-person gameplay. AetherSX2 was not
  used for this measurement. This is one title/device, not a PS1-wide guarantee.
- Play!'s audio adapter now queues consecutive VM writes, respects partial audio
  consumption, synchronizes producer/consumer access and clears pending sound on
  pause/state operations. An OPPO executable test covers ordering, concurrent
  production, reset, partial callbacks and the bounded backlog. PS2 language,
  widescreen and audio batching join the original three core options; PAL cadence
  follows the game's 50 Hz mode. GTA III was below full speed before this change;
  audio correctness is not a claim that Play! now matches AetherSX2's performance.
- The authored SAF fixture passed use-in-place, automatic removal/reappearance,
  verified import and both cancelled and confirmed actual-file deletion. Imported
  and source copies were handled separately. No user ROM was deleted. Physical USB
  unplug/replug coverage remains separate from these document-provider checks.
- Geolith passed normal BIOS import, Baseball Stars 2 coin/start, thumbnail state,
  cold restore, further input and clean exit. Only user-provided BIOS/game data was
  used. Eden's 2048 homebrew passed boot/input/pause and two clean exit/relaunch
  cycles in the same process after fixing address-unmap and vibration-thread
  shutdown. Some active-game screen captures are incomplete; physical display
  confirmation and retail Switch qualification remain outstanding. No Switch save
  states, proprietary keys or firmware are bundled.
- Play! passed fresh GTA III intro and cutscene snapshots through cold restore,
  resume and normal exit. Old incompatible snapshots remain visible and protected.
  Broader PS2 compatibility and full-speed gameplay remain qualification work.
- Companion live management was rechecked against the populated 5,019-game phone.
  Previous tests also covered all five rendered management tabs, write-only
  accounts, private pairing, artwork, stale-write protection and reviewed fixture
  transfer/deletion. Portable artwork backups pass nine matching/integrity tests.

Current build, installation, option audit and package records are in
`artifacts/library-pass/nov28-*` and `artifacts/library-pass/installed-update.json`.
The exact delivery APK and corresponding source are bound by the milestone manifest.
The historic checkpoint below is retained for provenance, not as an open-work list.

Delivery APK SHA-256:
`ba49b7421bb746a6eb761a71b0c78dcf25ce988affed278796da9a055baf80fe`.
The full release workflow passes 634 tests / 99 suites, zero failures/errors/skips,
zero lint errors (89 warnings), signature/16 KiB verification and the actual APK
audit (39 ELF libraries, 25 declared core libraries and 543 matched notices).
Delivery directory: `artifacts/milestones/library-companion-20261128-ba49b742`.

## Intended behaviour

- A chosen document-tree source can be indexed in place or copied into the internal RetrOS library. Polling and media/content notifications reconcile the live index. Missing entries disappear from the UI while their history, artwork and saves remain available after reconnection.
- Deleting ROMs requires a review of the actual files. Disc companions are included, shared tracks are retained, and the selection is revalidated before deletion. Import verifies copied bytes and never replaces a different destination file.
- The paired Windows companion manages the real device library, artwork, account configuration, scraping, themes and selected device settings. Existing TLS certificate pinning and paired authentication apply. Account secrets cannot be read back.
- Text entry opens a themed keyboard on activation. Focus alone does not open it. New windows acquire controller focus automatically.
- Artwork searches normalise dump/region labels and retry shorter queries while retaining strict title/platform matching.

## Verification so far — 27 November

Candidate `6bab3ab07eee837518ab2abbc7fa83ffd316262a10098ad1b1c0680da61496a4` is installed on the OPPO CPH2025 / Android 13 through a preserving update. It passes 632 release tests / 98 suites with no failures/errors/skips, zero lint errors (89 warnings), signature/16 KiB checks and the actual APK audit: 39 ELF libraries, 25 declared core libraries, 543 byte-matched core notices and the Dolphin/PSP resources. No uninstall or data clearing was used. The phone locked during the build; final hardware checks await its normal unlock. Earlier frontend observations below used interim `19a401e9…`; the new Play state, Geolith startup and Eden adapters need the specific follow-up tests stated below.

- Nine portable artwork-backup tests pass: cross-device/root restoration, renamed/compressed games, duplicate copies, ambiguous editions, conflicting covers, legacy archives and corrupt/path-invalid input without damaging existing covers. Unavailable history cannot take a cover intended for an installed edition. Scan destination games before importing; unmatched covers are reported rather than queued for future games. Accounts, ROMs and states are excluded.
- Live companion tests pass paged library/artwork retrieval, account-field privacy, authentication failures, stale settings and all five management tabs. An authored temporary ROM passed verified transfer, automatic indexing, edits, declined/confirmed deletion, replay refusal and exact theme restoration. Windows publish and offline checks pass.
- ScreenScraper returned four matches and a valid bounded JPEG for a normalized F-Zero query through the paired API. The saved queue and installed covers were unchanged. This is not a full-library scrape or a TheGamesDB quota reset.
- Eight standalone native ABI/lifecycle contracts pass on the OPPO. Full release regression, lint and the actual candidate package audit pass. Android 8/9 use the public document-ancestry API for opaque IDs; a dedicated API 26 test verifies accepted and rejected ancestry. Packaging remaps hidden licence directory names so AAPT retains every notice.
- Controller navigation is available without an initial A press; activating search opens the themed keyboard. The Add Source dialog is now wrapped in the current theme. Folder changes cancel/join old scans and serialize storage operations, preventing a background scan from racing the picker or recreating unlinked rows. Linking an unrelated source no longer requires stopping the receiver. Reconciliation uses indexed URI lookups.

## Native additions and scoped evidence

All new profiles are experimental ARM64 builds. Synthetic input, captured frames and audio sample callbacks are separate from physical-controller and listening confirmation.

| System / core | Observed evidence | Limits / remaining checks |
| --- | --- | --- |
| Atari 2600 / Stella 2023 | Asteroids frontend launch around 60 FPS, pause, thumbnail state, cold restore, exit without a state; three 420-frame standalone state/reset runs. | Attract sample generated no nonzero audio; wider title/input qualification remains. |
| Atari 7800 / ProSystem | Ms. Pac-Man PAL frontend launch around 50.4 FPS, touch/pause; standalone state/reset and nonzero audio samples. | Physical listening/controller and wider catalogue qualification remain. |
| Neo Geo Pocket / Beetle NeoPop | Bust-A-Move Pocket frontend launch around 60 FPS; Sonic standalone state/reset and nonzero audio samples. | Broader titles and physical input qualification remain. |
| Arcade / selected MAME drivers | Renamed Magic Sword ZIP identified by chip CRCs, coin/start/play around 59.7 FPS, pause and state preview. | 1,833 selected sets from 26 driver files. The separate CPS-2 core now handles Dingoo caches. CPS-3 gameplay still needs a compatible set for verification. |
| Neo Geo ZIP / MAME | Baseball Stars 2 frontend launch, coin/start, four-button touch layout, around 59.5 FPS and state preview, using the user's BIOS. | Wider set/clone/BIOS coverage remains. |
| Neo Geo `.neo` / Geolith | User-owned Baseball Stars 2 converted with upstream Lithogen for private testing; three 420-frame runs, state/reset and 598,950 nonzero audio samples. Boot settings now resolve before firmware selection. | Frontend firmware/import journey pending. Neo Geo CD and multiplayer are not exposed as supported. |
| PS2 / Play! | GTA III boots through intro/cutscene in the embedded GLES core, responds to touch/start and pauses. JVM registration, geometry bounds and tagged-allocation compatibility corrected. | Initial cold restore failed. Complete VM timing/state serialization and pause ownership corrected in the installed candidate; fresh save/cold restore/resume/exit retest pending. The observed GTA III segment was below full speed. |
| Switch / Eden | Source-built Vulkan/Cubeb engine, JNI/session adapter, 220 inventoried settings, API 30 gate, private key slots and bounded recoverable firmware import. | Homebrew frontend boot pending. No retail claim. In-game saves only; Eden has no states. Network/multiplayer, extra applets and multi-program handoffs are not connected. |

Evidence: `artifacts/library-pass/` and `artifacts/library-pass-*.png`. Exact source pins, local patches and full notices are under `native/cores/`. The final review will bind observed results to the packaged candidate.

## Core licensing and integration

RetrOS is free/open-source GPL software. Bundle only compatible components with their notices and matching source/build instructions. Free distribution alone does not resolve every licence restriction. The bundled arcade candidate is current MAME, whose combined licence is GPL-2.0-or-later, rather than FinalBurn Neo's non-commercial licence. Play! uses BSD-2-Clause; Geolith uses BSD-3-Clause; Stella/ProSystem/Beetle NGP use GPL-2.0-or-later. Eden uses GPL-3.0-or-later. Each candidate still needs dependency, build and hardware qualification.

The Switch integration must use only user-provided, authorised game/system data; it must not bundle proprietary firmware or keys. A standalone external emulator is not evidence of an embedded native core.

## Remaining release gates

After the phone unlocks: exercise use-in-place, deletion/reappearance, verified import and reviewed deletion with the authored SAF fixture; retest the final source-edit/theme fixes; boot the prepared 2048 NRO in Eden and check input/pause/exit/relaunch; verify a new Play state through cold restore and clean exit; complete Geolith's frontend BIOS-import journey; rerun paired companion checks against this APK. Physical USB hotplug, listening/controller qualification of the additions and broad game compatibility remain separate from synthetic/UI evidence. Prepare and verify matching source, then use the critic for the final review only. No new 8/10 acceptance is claimed yet.

The full-bundle CI now selects Windows for MAME/Eden's bootstrap, uses pinned Ninja/Make downloads and source-built host tools, and passes produced debug/test APKs to a separate disposable Ubuntu AVD. YAML parsing passes; this updated workflow has not run remotely.
