# Windows companion

On Windows 10 or 11 with x64 app support, run the per-user setup wizard to install RetrOS Companion. It includes the .NET runtime, creates a Start menu shortcut and supports upgrades and uninstall through Windows Settings. [Download the installer](https://github.com/copperfieldmedia/RetrOS/releases/latest/download/RetrOS-Companion-Setup-x64.exe) · [First-time installation and pairing](installation.md) · [Build and publish the installer](publishing-releases.md)

The WPF/.NET 10 companion discovers Android RetrOS receivers on the local IPv4 network and sends queued files/folders to a user-selected **internal-storage** SAF tree. Android Settings → Transfers provides the destination, receiver switch, identity and expiring pairing code. The receiver is optional and has a stop notification; automatic startup occurs only while opening RetrOS after the user enables it.

Build on Windows with a .NET 10 SDK:

```powershell
dotnet publish windows/RetrOS.Companion/RetrOS.Companion.csproj -c Release -o artifacts/windows
dotnet run --project windows/RetrOS.Companion.Tests --configuration Release
```

Output: `artifacts/windows/RetrOS Companion.exe`, a self-contained x64 application. No global runtime installation is needed to run it. Public distribution should use a separately managed code-signing certificate; this development executable is unsigned.

The paired console's colours and animated background are inherited automatically. The companion supports both the original gaming symbols and the 632-icon Background Studio packs. Changes normally arrive within five seconds. Animation pauses while hidden/minimized, and follows Windows animation accessibility preferences. [Background controls and boundaries](gaming-background.md) describe fallback behaviour and local animation timing.

## Device management — November 27

**Manage console** opens the actual device library with cover thumbnails, title/system edits, favourites and confirmed ROM deletion. The Accounts tab accepts new credentials privately; saved values are never returned by the phone or prefilled on Windows. It can test or remove an account. Artwork provides individual searches and the phone's resumable system-wide scraper. Background Studio edits the shared colours, packs, motion and quality; Settings exposes a bounded set of useful display/library preferences and rescan. Closing or changing the paired console closes its manager.

Management uses authenticated POST `/v1/console/<operation>` requests on the existing pinned TLS connection. Library snapshots are paged, expire after five minutes, and use opaque identifiers. Thumbnails have size/dimension limits and a bounded Windows cache. Deletion first returns a five-minute, single-use review token listing the actual files, including disc companions; Cancel is the default. Commit revalidates the files and preserves shared disc tracks. Saves and artwork are retained. Settings writes compare the previous revision so a stale Windows window cannot silently replace newer phone changes.

OPPO LAN tests cover the populated library, artwork download, authentication failures, account field privacy, stale-setting refusal and all five management tabs. An authored temporary ROM passed transfer, automatic indexing, title/favourite edits, declined deletion, theme change/restoration and confirmed deletion with replay rejection. These are separate from arbitrary USB-provider and long-running network endurance qualification. Account tests and provider quotas still depend on the user's own services.

Discovery uses UDP 43821 with a fresh nonce. File/control requests use TLS on TCP 43822, TLS 1.2/1.3 only. The Android certificate private key stays in Android Keystore. The user compares the displayed 64-bit identity prefix before entering a six-digit code (five minutes, five attempts). Subsequent requests pin the full SHA-256 certificate fingerprint. Pairing tokens are encrypted with Android Keystore and Windows CurrentUser DPAPI. The first-pair identity comparison matters because unauthenticated local discovery alone cannot identify a trusted device.

The Windows app never requests Windows administrator privileges or silently changes firewall settings. Allow local/private-network access if Windows prompts. Guest Wi-Fi, access-point isolation, VPN routes and emulator NAT can prevent broadcast discovery; the UI provides an explicit IP fallback. UDP tests on this PC are distinct from an Android device reached through `adb forward` and from a physical Wi-Fi router test.

Transfers preserve relative directories and use fixed Content-Length, SHA-256 verification and owned temporary documents. Identical existing content can be verified on retry; different existing content is preserved. CUE/BIN/audio/M3U sets should be added as a whole folder. No archive extraction, executable invocation or ROM modification occurs in the companion. The Android scanner remains conservative about ambiguous formats.

The protocol is deliberately small: POST `/v1/pair`, authenticated GET `/v1/status`, POST `/v1/check`, PUT `/v1/file`, and POST `/v1/scan`. One HTTP/1.1 request per TLS connection; no proxy, redirect, chunked upload or arbitrary filesystem path. Paths are URL-safe Base64 UTF-8 relative names with bounded depth/length; absolute paths, traversal, controls and provider-sanitized names are rejected. Uploads are serialized. A received file is finalized only after its hash matches. Owned partial URIs are retained for safe cleanup after process death.

Receiver lifecycle, cancellation, revoked SAF grants, same-name files, loss of the success response and background behaviour are covered by the acceptance matrix; see the latest test report for observed results. A source review or successful build is not evidence that these runtime tests passed.

## Observed physical integration, 12 November 2026

The final companion was independently exercised against the Samsung Android 16 phone on the actual LAN: UDP discovery, pinned TLS pairing, saved pairing reconnect, four file uploads, identical retries, different-content refusal, cancellation, bad-checksum rejection and rescan passed. Destination inspection found no rejected/cancelled final files or owned partials. `artifacts/phone-lan-transfer-retry.log` records the full run; `phone-final-reconnect.log` confirms the saved pairing and verified retry after the final APK update. No ADB forwarding was used for these phone runs.

Windows GUI checks exercised Add folder, keyboard selection, Send, checksum verification and the rescan request. Folder indexing supports cancellation, stages the selection before updating the queue, and caps each selection at 10,000 files. Follow [Send your first game](user-guide.md#transfer) to try the current transfer flow.

The phone exposed an additional Keystore raw-RSA padding requirement during Conscrypt TLS signing. The corrected key authorises that operation, rotates identity after clearing prior pairing tokens, and uses a separate identity lock to avoid blocking UI state. TLS versions and pinning remain unchanged. One UDP probe missed; repeated discovery as used by the app succeeded. Phone sleep/background endurance and Wi-Fi interruption are still unverified.

## Earlier emulator evidence

`artifacts/transfer-device-test-7.log` records a real Windows .NET client talking to the API 28 Android app over `adb forward tcp:43822 tcp:43822`: public identity match, rejected unauthenticated request, persisted pairing, rejected changed certificate, verified file delivery/retry, different-content refusal, active HTTP upload cancellation, HTTP 422 for a bad checksum, and library rescan. Destination inspection found no cancelled or checksum-rejected final game and no leftover temporary file. The library screenshot shows the received original NES fixture and a user-authorised NES test file from the user's existing catalogue. Source files were not changed.

The first attempt exposed a TLS key-digest issue; the corrected key authorizes Conscrypt's pre-hashed signature operation and selects its certificate alias explicitly. A second issue came from API 28's provider: it renamed the file, then threw while resolving the old name. The receiver now accepts that recovery only after locating the exact final name and independently rechecking size and SHA-256. This is verified transfer evidence, not a claim of physical Wi-Fi discovery, phone sleep behaviour or modern Android foreground-service endurance.

The real picker granted the AOSP `home:` Documents alias with persisted read/write permissions. Both `home:` and `primary:` local roots are supported. The alias-to-Documents relationship follows [AOSP ExternalStorageProvider](https://android.googlesource.com/platform/frameworks/base/%2B/ba23e54/packages/ExternalStorageProvider/src/com/android/externalstorage/ExternalStorageProvider.java). TLS key purposes follow [Android KeyGenParameterSpec](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder).

## Background Studio inheritance — November 26

The companion consumes the authenticated presentation-only Studio payload, including resolved pack selection, quality, count, colours and motion. It uses the same 632 supplied outline SVGs with full viewBoxes, cached raster masks and bounded frame rates (15/30/60). Animation stops when hidden/minimised or reduced motion is requested. Live OPPO TLS/status checks passed for Studio enabled, 24 icons, balanced quality and three packs; anonymous status requests remain denied (`artifacts/native-next/ambient-live.log`). Offline rendering checks cover changes of pack, glow and cycling colour, plus battery limits.
