# Phase 2 — default launcher, startup and recovery

## Stock Android contract

Console mode is optional. Settings → Console mode requests Android's Home role using `RoleManager` on Android 10+, or opens Home settings on Android 8–9. Ownership is queried after returning; cancellation never counts as approval. Changing the default remains an Android-controlled action.

The primary Home entry is a lightweight activity in the isolated `:recovery` process. It forwards on a fresh Home request, never on every resume. MainActivity stays an ordinary task so the existing HDMI routing can move it without secondary-HOME restrictions. Neither Home nor startup automatically launches a game. Returning from Settings leaves a usable Home/recovery surface rather than an automatic redirect loop.

Android may require the user's first unlock after reboot. The application does not replace the lock screen, bypass authentication, claim firmware boot ownership, or start background activities from a boot receiver. `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` may post an **opt-in** notification with explicit immutable frontend/recovery intents. The receiver starts no data-sync service, transfer, artwork scrape or network request. Notification denial and channel blocking leave Home and in-app recovery available. This is a restart/update shortcut, not a guarantee of unattended startup.

## Escape and failure recovery

Console mode, Quick menu and the Back/exit dialog expose Android Settings, Home selection, and explicit installed alternative launchers. Android's negative-priority placeholder Home is excluded. Opening another launcher does not change the default. Intentional handoffs cancel external focus recovery and restore the phone panel; the app does not pull users back from Settings.

Recovery uses native Android widgets and standard D-pad, stick, A/Enter input, independent of Room, DataStore, Koin, accounts and theme initialization. The application skips normal initialization in that process. Failed normal initialization, a 30-second readiness timeout, or two failed starts inside two minutes routes to this screen. A timed-out background frontend defers recovery until it returns to the foreground. The startup counter clears after the frontend is ready and stable for ten seconds. Recovery offers a deliberate retry and retains all games, credentials, saves and preferences. Retry replaces a failed/stalled ViewModel; an Application-level initialization failure requires restarting the app process after correcting its cause. Recovery and Android escape remain available in that case.

Home settings and alternate Home apps open on the primary display because the OPPO's system Home-selection screen could leave an empty secondary-display window during a switch. Initial Home-role consent was verified on HDMI. Recovery has a separate task affinity; explicit recovery clears stale system-settings pages within that recovery task only, while normal frontend/game tasks use reorder/reuse without clearing game activities.

Startup health distinguishes an off, binding and connected controller-return service. Users who previously enabled return get a non-blocking setup action on the frontend if connection is still absent after four seconds. No service is silently enabled. Optional phone screen-off helper availability is shown separately: a missing helper never blocks normal console use, and screen-off is never armed automatically after a process restart/reboot.

## Validation

Candidate `0.2.0-dev` / versionCode 2, APK SHA-256 `2490FB506AFE639EA17E634E26C15806E823921850D42F568A9427AFADDA4EC3`, passes 306 tests across 47 suites (zero failures/errors/skips), lint with zero errors and 68 warnings, and APK v2 signature verification. Test XML is archived in `artifacts/phase2-full-tests.zip`; build and check records are `phase2-build-10.log` and `phase2-checks.json`.

On OPPO CPH2025 / Android 13, preserving installation retained the UID, all 1,242 exact game rows and 210 artwork/encrypted-vault files. Physical evidence under `artifacts/` includes:

| Check | Result / evidence |
|---|---|
| Home ownership | Cancelling the role chooser retained System Launcher; accepting selected the separate Home entry. The Android Home settings page changed to System Launcher and back successfully. `phase2-home-system-selected-preview.png`, `phase2-home-reselected-preview.png` |
| Repeated Home / HDMI | One Main instance and one primary Home entry remain after repeated Home requests. Main settles focused on HDMI at the saved 150% size. `phase2-home-repeat-settled.json`, `phase2-final-home-settled.json` |
| Intentional escape | Android Settings and explicit System Launcher remain accessible without a focus-stealing loop. Recovery D-pad/A opens Settings and Back returns to recovery. `phase2-alternate-settled.json`, `phase2-android-settings-settled.json`, `phase2-recovery-settings-return-preview.png` |
| Shared emulator task | NetherSX2's existing EmulationActivity survives Home, resumes the same game intro, and its native Exit Game returns to RetrOS. `phase2-ps2-home-return.json`, `phase2-ps2-resumed-preview.png`, `phase2-ps2-exit-preview.png` |
| Separate emulator task | RetroArch's existing runtime survives Home, resumes, and native touch Close Content / Quit returns focus to HDMI. No synthetic input was sent inside RetroArch; controller key filtering remains false. `phase2-ra-home-settled.json`, `phase2-ra-native-exit.json` |
| Startup failure / retry | A controlled startup-counter fixture and debugger-induced main-process crash leave independent Recovery usable on the phone with its panel on. Retry restores HDMI and the complete library; the healthy counter clears after ten seconds. `phase2-startup-fault-crash.json`, `phase2-fault-retry.json` |
| Recovery readability | Native recovery scales on the external screen and shows clear cyan focus, all escape choices and a scroll fallback. `phase2-recovery-accepted-build-preview.png` |

The user confirmed the real reboot/unlock result: “RetrOS appeared on HDMI.” The debugging connection changed after reboot; a complete immediately-after-boot service snapshot was not captured. A fresh 20 November observation finds the return service connected, native RetroArch exit selected, key filtering off and the phone on/unarmed; the optional display helper is unavailable. The user now has System Launcher selected and is connected by USB without HDMI, so that preference is preserved.

The 20 November review corrected the service return intent to reorder the frontend rather than clear intervening shared-task emulator activities, added direct Home settings to the exit dialog and fixed the disposable CI test command. Full assembly, unit tests and lint passed (`phase2-nov20-build.log`); the focused return/native-policy suite passes 10 tests. Checkpoint APK SHA-256 is `EFF03DCAB8C379D31F72CBA50FF36D3F331F676D92FA7FF91AB31B94AFD8E33C`. A fresh preserving update retained all 1,981 exact game rows and 936 artwork/encrypted-vault files (`phase2-nov20-update.json`); no old snapshot was restored. This is a working rollback checkpoint, not final acceptance of the new M0–M7 unified-emulation roadmap.

Device tests use preserving APK updates only. No uninstall, data clear, connected Gradle instrumentation runner, synthetic RetroArch input, accessibility-permission bypass or automatic settings reset is permitted.

## References

- [Android Home roles](https://developer.android.com/reference/android/app/role/RoleManager)
- [Home settings intent](https://developer.android.com/reference/android/provider/Settings#ACTION_HOME_SETTINGS)
- [Direct Boot and first unlock](https://developer.android.com/privacy-and-security/direct-boot)
- [Background activity starts](https://developer.android.com/guide/components/activities/background-starts)
- [Android 15 stopped-state behavior](https://developer.android.com/about/versions/15/behavior-changes-all#stopped-state)
- [AOSP secondary Home checks](https://android.googlesource.com/platform/frameworks/base/+/android-13.0.0_r1/services/core/java/com/android/server/wm/RootWindowContainer.java#1637)
