# PlayStation 2 integration

For the built-in ARMSX2 core, BIOS setup, game settings and save compatibility, see [native PS2 support](ps2-native-handoff.md). The external Android emulator launchers are also available.

Android RetrOS adds a PS2 library system, the shared execution-provider launch route, and [ScreenScraper system 58](https://www.screenscraper.fr/systemeinfos.php?plateforme=58) / [RetroAchievements system 21](https://retroachievements.org/system/21-playstation-2/games) metadata mappings. Artwork and the frontend's achievement display use the existing optional account integrations. Achievement earning remains the emulator's responsibility.

## Runtime and setup

The initial runtime is [NetherSX2 2.1 (4248)](https://github.com/Trixarian/NetherSX2-patch/releases/tag/2.1), explicitly labelled stable by the [maintainer](https://github.com/Trixarian/NetherSX2-patch). Its repository also offers 2.2n as a development build; GitHub's generic latest-release link currently leads there. The original NetherSX2 author identifies this repository as the maintained continuation. Download through that project rather than unofficial sites bearing the emulator's name.

The verified stable APK has SHA-256 `A39FE9F88DE54D35A39152CE4C003EC15C9DD82064CAD57B0455AC1A5CD61050`, matching GitHub's published asset digest. Its v2/v3 APK signatures verify. It targets Android API 32; on the Android 16 test phone, Play Protect warned about the older target and the user manually chose Install anyway.

Open NetherSX2 normally once, use its setup wizard to import a BIOS from your PS2, select the BIOS and complete setup. Keep BIOS files outside the scanned game directory. Configure controls, graphics and memory cards in the emulator. Then import/transfer games through RetrOS and explicitly assign **PlayStation 2** for shared disc formats. Existing ISO/BIN/CHD/CSO/ELF transfers use the Windows companion without a protocol change. CSO is shared with PSP and is no longer inferred to be PSP automatically.

The single **NetherSX2 / AetherSX2** provider represents their shared `xyz.aethersx2.android` package. It sends `ACTION_MAIN` to the exported `xyz.aethersx2.android.EmulationActivity`, with the original document URI as String extra `bootPath` and a read-only ClipData URI grant. Exact stable-APK inspection confirmed the export and String extra in `onCreate`. No speculative warm-intent/task flags, BIOS path, account credentials or save-state path are passed. Installed variants that do not expose this activity fail with setup guidance; unpatched AetherSX2 and other forks do not inherit NetherSX2's device verification. PS2 has no RetroArch default core.

## Limits and other runtimes

On the tested Samsung SM-S928B (Android 16/API 36), the initial OpenGL setting opened Burnout 3 but displayed a black game surface. Changing NetherSX2 **Settings → Graphics → GPU Renderer → Vulkan** restored visible rendering. **Settings → General → Emulation Screen Orientation → Landscape** was also selected; native resolution and the other Optimal/Safe defaults were retained. These settings belong to the external runtime and persist there. This observation is not a diagnosis of every OpenGL/device combination or a performance benchmark.

The maintainer documents restrictions for newer CHD compression, save-state incompatibility between the 3668 and 4248 families, and some newer RetroAchievements features. The frontend cannot remove those runtime limits. BIOS import alone is not gameplay verification; game compatibility and speed vary by title, device and settings.

[Play!](https://purei.org/downloads.php) was researched as an alternative. Its official stable source exposes an ACTION_VIEW URI route through MainActivity and uses its own BIOS implementation; it does not import the user's PS2 BIOS. This change does not add or claim a tested Play! adapter. The extensible provider interface can accommodate it separately later.

## Verification

The exact-version launch contract, URI grants, system isolation, online-system IDs, one installed family provider, absence of a RetroArch fallback, and actual SAF indexing of explicitly selected PS2 folders have regression tests. Physical gameplay and final-build hashes are recorded in the main [verification report](test-report.md) after the device journey completes.

On 12 November 2026, the installed RetrOS APK SHA-256 was `6EAFB23A5925463428FB03FF8BDAAC675F45CB7315DDA9BDA394F6393F4246B8`. The independent full run passed 114 tests across 20 suites and lint with zero errors/39 warnings. The prior Windows executable was unchanged; the physical transfer helper reused its saved pairing.

The user's Burnout 3: Takedown (USA) ISO (2,867,822,592 bytes) transferred through the companion's pinned TLS connection with checksum verification, identical retry and rescan. Its PS2 SYSTEM.CNF/SLUS file was checked before transfer because the supplied folder also contained other consoles' files. A user-supplied USA v01.60 BIOS was imported through NetherSX2's picker, outside the game scan folder. The ISO was explicitly assigned PS2 in RetrOS; neither original file was modified.

RetrOS Play reached Burnout 3 (SLUS-21050 / BEBF8793). After the Vulkan correction, a new BURNOUT profile was saved to the newly created empty virtual memory card. The initial race accepted held Cross acceleration and analogue steering; race frames show changed vehicle location/trajectory. The displayed MPH is in-game speed, not emulator FPS. Android Back → **Exit Game** returned to RetrOS, confirmed by the foreground activity. A second Play launch in the same retained emulator process rendered correctly and displayed **Load successful** for the saved profile, followed by the main menu. This verifies initial-profile persistence, not completed-career restoration or save-state compatibility.

Non-account local evidence: `artifacts/ps2-transfer.log`, `ps2-gameplay-accelerator-preview.png`, `ps2-gameplay-steering-preview.png`, `ps2-normal-return-preview.png`, `ps2-warm-load-prompt-preview.png` and `ps2-profile-restored-preview.png` under `artifacts/screenshots`. The BIOS, game, downloaded runtime and screenshots are excluded from source/review archives.

A separate cold-runtime check first exited normally to RetrOS, then stopped the idle emulator process solely to prepare the test. RetrOS Play created a new runtime process; Vulkan/landscape settings persisted. Start → Load Profile → Profile 1 displayed the saved BURNOUT profile, and selecting it again produced **Load successful**. Exit Game returned normally once more. Evidence: `ps2-cold-profile-slot-preview.png` and `ps2-cold-profile-success-preview.png`. Switching straight from a still-running PS2 game, other disc formats, other titles and other package versions remain unverified.

The existing authorized TheGamesDB account also returned the correct **Burnout 3: Takedown / Sony Playstation 2** artwork candidate when searched as **Burnout 3**. The full ROM filename initially returned no match; the UI's shorter-query guidance resolved that without changing the library title. Applying the candidate saved the cover, which remained visible on Home after stopping/restarting RetrOS. Evidence: `ps2-artwork-short-search-preview.png`, `ps2-artwork-applied-preview.png` and `ps2-artwork-restarted-preview.png`. No account dialog or key was inspected. This is TheGamesDB evidence, not ScreenScraper live verification.
