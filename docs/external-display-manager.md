# External Display Manager

Open **Settings → Display**, or **Start → Display**. Automatic output prefers an available public presentation display. The page shows connected outputs, advertised modes and the observed mode, plus display-specific picture and phone-screen preferences.

With HDMI connected, Android gives the console its own TV task. The phone shows **RetrOS · Android settings** with access to Android settings, the Home chooser and **Return to TV**. The library and animated background are rendered on the console display. Finishing a native game or opening RetrOS again resolves the connected display before revealing the frontend. If a saved TV is missing, RetrOS uses the available external screen. Selecting **Phone** explicitly keeps the console on the handset.

The OPPO Find X2 Pro filled its 1280 × 800 monitor after a cold launch, a phone restart and exits from both tested Wii U games. During the restart Android assigned the same monitor a new display ID. In a 10-second idle check, Android recorded zero new frames from the handset settings panel while the TV frontend continued drawing. On the M40 Pro, disconnecting a simulated display during New Super Mario Bros. U moved the game to the tablet. Reconnecting returned the paused game to the external display and restored the settings panel on the tablet, including when the stock launcher was the default Home app.

**UI size** is available at the top of Display settings and directly in the Quick Menu. It scales the complete frontend, including panels, buttons, covers, text and dialogs, in 5% steps from 100% to 200%. Display also offers 100/125/150/200% presets. The preference follows RetrOS to other televisions and survives restart. It changes app-local layout density; it does not change Android's density, the physical HDMI signal or emulator rendering. Existing Text size remains an additional text-only adjustment. Small windows limit the effective scale to retain a usable 320 × 320 dp viewport and show the applied percentage, while keeping the requested size for larger screens. Dialog windows retain their native Android density while their contents scale, preserving controller focus during adjustment.

## HDMI touchscreen on ColorOS 13

On the OPPO Find X2 Pro (CPH2025), phone gesture navigation can reserve the top and left edges of a USB touchscreen connected alongside HDMI. For full touch coverage, open **Settings → Additional Settings → System navigation → Buttons** on the phone. This also selects button navigation for Home and Back on the handset. RetrOS detects the choice and returns its controls to the outer edges. With Gestures selected, RetrOS places controls inside the reachable area. The game picture uses the full available height in both modes.

## Phone screen controls

- **Keep on** leaves the phone usable.
- **Dim phone** adds a black, non-focusable, touch-to-restore overlay on the internal display. This is not panel power-off. It uses the optional **RetrOS controller return** accessibility service, which observes window identity and controller buttons without retrieving window contents.
- **Turn phone screen off** requires the separate optional ADB helper below. It requests power-off for the identified internal panel only. HDMI and the Android session stay running. Availability and firmware support vary.
- **Restore phone screen** and the ongoing notification restore the phone. **Use phone · safe recovery** also routes the frontend back to the handset.

The selected preference is saved, but blackout consent lasts only for the current session. After restarting, a screen lock, HDMI loss or recovery, choose **Activate for this connection**. A delayed launch or settings write cannot reactivate it. The named RetrOS test display cannot blank the phone. Public APIs do not reliably identify every third-party virtual display: explicit dimming can be available there, but the helper independently refuses true panel-off unless the target is physical HDMI. An unrelated foreground app restores the phone. Verified, non-fullscreen OPPO game overlays and the phone's exact Smart Sidebar window have narrow exemptions; fullscreen activities, other window classes and unverified packages still restore it. Controller input stays with the external window.

## Optional development helper

This is a separate, original-source `app_process` helper running as the Android ADB shell user. The normal APK has no hidden display-power calls, root requirement or new privileged manifest grant. Android TLS wireless debugging works; USB is not required once paired. Start it again after a device reboot. Do not start a permanent unsecured ADB network listener.

From the source workspace in PowerShell, with Android SDK 36/build-tools 36.0.0 and Android Studio's JBR installed:

```powershell
.\scripts\build-display-bridge.ps1
.\scripts\enable-display-bridge.ps1 -Device 'YOUR_ADB_DEVICE'
```

Then choose **Turn phone screen off** inside RetrOS. Starting the helper alone never turns anything off. Use `adb devices` for the current authorised device identifier. To stop or update the helper:

```powershell
.\scripts\stop-display-bridge.ps1 -Device 'YOUR_ADB_DEVICE'
```

The helper accepts only the installed RetrOS UID over Android Binder. A dedicated provider accepts the helper's Binder only from shell/root and requires Android's DUMP permission at its exported boundary; the APK does not request that permission for itself. Transactions accept only two fixed panel operations with an exact parcel shape, not command execution. An exclusive file lock prevents duplicate helpers. The helper identifies display 0 as INTERNAL and matches its physical unique ID to exactly one SurfaceControl token. It refuses ambiguous identities and nonphysical external outputs. It never powers down every display, sends a global sleep key, locks the device, changes secure settings or bypasses OPPO permission monitoring. The original app-to-shell socket attempt was denied by firmware; Binder avoids needing to relax that policy.

Off requests require a six-second renewable lease, a real HDMI display and a live independent guardian process. A local watchdog restores on lease expiry or output loss; the guardian also restores if the parent helper dies. Atomic lease updates avoid partial reads. Restore failures are not reported as successful acknowledgements. App/backend requests are serialized so a delayed off response cannot override a newer Restore. Binder calls run off the UI thread but have no public per-call timeout; a hung helper is covered by the independent lease guardian, while the UI continues to report restoration as unconfirmed. The helper re-offers its Binder every three seconds, allowing reconnection after an app process restart. The UI distinguishes requests/acknowledgements from physical confirmation; hardware validation remains necessary on each device.

## Picture and emulator profiles

**Low-refresh HDMI audio fix**, under Games, defaults on for RetroArch 1.22.2 with automatic setup and its linked cores folder. On a selected external destination observed at 24–30 Hz, the private launch profile disables VSync to avoid slowing emulation/audio to the display's rate. It saves the previous VSync value or inheritance and restores it on the next phone/faster-output/opted-out launch. Quit and relaunch after changing screens or this setting. This changes timing, not the physical HDMI mode: visible motion can remain uneven, native overrides can take precedence, and Android may decline the requested destination. Audio, shaders and render resolution are not rewritten. See [physical tests and limits](retroarch-performance.md).

Automatic 16:9 first chooses from advertised modes near 60 Hz (including 59.94 Hz), then prefers the largest resolution. This prevents 4K30 from displacing available 1440p60 or 1080p60. If no near-60 mode exists, it prefers the largest mode at 59 Hz or above; slower output is used only when necessary, at the fastest advertised rate. Explicit mode choices remain unchanged. 720p, 1080p, 1440p and 4K appear only when Android advertises them. Selecting a mode previews it for 15 seconds. The manager polls the actual mode on that exact output and enables **Keep picture** only when dimensions and refresh match. An accepted request alone does not qualify. **Revert** or timeout restores the prior request; unconfirmed trials are explained. Android default uses **Save preference**, without claiming a physical change. Saving disables conflicting picture actions, waits for the settings collector and handles persistence/acknowledgement failures. Android may ignore `preferredDisplayModeId`, and a monitor's physical aspect ratio can still create legitimate borders. No global `wm size` or density override is used.

The development television was identified over its local-network JointSpace API as **Philips 50PUS8500/05**. Its [official manual](https://www.documents.philips.com/assets/20250702/f53472b486ff4e4fa966b30e0083f752.pdf) lists 1080p60 and 4K60 input support. Standard and Optimal HDMI Ultra HD modes both allow 4K; the user confirmed that their menu offers no Off choice. On the OPPO CPH2025, the exact advertised 1080p60 preference was accepted but the actual output remained 4K30. Temporary system preferences were restored. Network discovery identifies the TV; it does not establish control of the phone's physical HDMI timing. An EDID manager with a documented 1080p60 profile is a possible future hardware test, not a verified fix for this cable/phone.

Preferences use a best-effort public display identity and resolution/rate keys, not transient display/mode IDs. Identical display models can share preferences. Unavailable modes fall back to Android. Frontend cutout and immersive layout remain per-window; an external display does not inherit the handset's camera padding. The starting theme fills the screen before Compose starts, and the Start menu and other dialogs apply their own external cutout policy. On Android 12+ the system splash uses the dark RetrOS background.

Each emulator has output and phone-screen overrides. Launches use its existing component, URI permissions and extras plus supported Android display routing. Runtime blanking requires an actual external display ID from an Android 13+ accessibility window event; unknown IDs and phone placement keep the handset on. Older Android versions retain frontend dimming but do not infer a game's placement from its launch request. Native fullscreen, rendering resolution, game aspect ratio and user configuration are preserved. The stock frontend cannot universally rewrite third-party settings or force a runtime to honour output requests. On the tested OPPO, the ordinary per-app **Show front camera** setting remains necessary for several runtimes, and also affects their handset layout. Existing adapters leave room for future documented emulator configuration interfaces without changing library/UI code.

## Recovery and testing

HDMI loss restores the phone and disarms blanking. Android owns migration of a running third-party task; RetrOS does not seize focus or discard a game. Once the frontend resumes, its normal routing falls back to the phone. Runtime-specific disconnect handling and any native save behavior still require physical tests. Mode previews expire and blackout consent is not restored from disk.

The opt-in instrumentation test creates/releases/recreates a public, own-content-only 720p virtual display. It checks inventory, stable preference identity despite a new display ID and simulation classification without mirroring another app or powering off a panel:

```powershell
.\scripts\test-external-display.ps1 -Device 'YOUR_ADB_DEVICE'
```

The script builds APKs, updates with `adb install -r`, and invokes one opt-in instrumentation class directly. It never uninstalls or clears application data and stops on update/signature errors. Do not run Gradle `connected*AndroidTest` on a populated phone: its cleanup removed the development APK and private data during verification. Those Gradle tasks are now blocked unless explicitly opted into with `-Pretros.disposableTestDevice=true` for a disposable test device. Android may disconnect the optional accessibility service during instrumentation; re-enable it normally if required.

Pure tests cover modes, routing, expired/delayed launches, unrelated windows, pending choices and restore ordering. Device evidence and the scoped critic review are recorded separately. Other OEMs, simultaneous monitors, physical 4K/1440p and boot-to-TV firmware behavior are not implied by one-device validation.

Booting directly into a television console without the original phone UI remains the launcher/AOSP workstream. A future privileged backend can implement `PanelPowerBackend`; stock inventory, routing, library and UI remain independent.

## API references

- [Android preferredDisplayModeId](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#preferredDisplayModeId) defines a window preference, not an unconditional physical mode change.
- [Android multi-display architecture](https://source.android.com/docs/core/display/multi_display/displays) separates logical displays and their physical output.
- [Public own-content virtual displays](https://developer.android.com/reference/android/hardware/display/DisplayManager#VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY) support simulation without automatic mirroring.
- [Android 13 AccessibilityService source](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android13-release/core/java/android/accessibilityservice/AccessibilityService.java) provides display/window contexts with accessibility-overlay tokens.
- [AccessibilityRecord display ID](https://developer.android.com/reference/android/view/accessibility/AccessibilityRecord#getDisplayId()) is public from API 33 and lets the manager distinguish actual runtime output from a launch request.
- [scrcpy Device source](https://github.com/Genymobile/scrcpy/blob/master/server/src/main/java/com/genymobile/scrcpy/device/Device.java) illustrates why a general screen-power helper must be inspected before use with HDMI: versions can apply power changes to multiple physical outputs. RetrOS instead matches one internal panel.
