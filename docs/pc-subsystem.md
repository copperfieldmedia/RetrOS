# Optional PC subsystem and execution providers

Research date: 12 November 2026. This expands Phase 1's architecture without making PC runtimes a dependency of the retro frontend. Findings below describe upstream projects and source contracts, not measured performance on the user's phone.

## Deferred integration direction — 13 November 2026

The user asked to revisit deeper GameNative and Winlator integration later. The proposed direction is an optional PC gaming module, GameNative as the primary Steam runtime and Winlator as an alternative, with a unified RetrOS library/launch interface and independently updateable runtime components. Embedded login, downloads and configuration would require source integration or a supported bridge, runtime/device tests, and a distribution review of GameNative's GPLv3, Winlator's LGPLv2.1 and component licences. No embedded-runtime work or Steam account setup was started; the existing external-provider boundary remains in place.

## Runtime responsibilities

| Project | Role | Integration decision |
|---|---|---|
| [GameNative](https://github.com/utkarshdalal/GameNative) | Android client with Steam and other store libraries, authenticated downloads and a local PC translation environment. | Separate user-installed application. Its exported `app.gamenative.MainActivity` handles `app.gamenative.LAUNCH_GAME` with integer `app_id` and `game_source=STEAM`. The adapter passes an app ID, never account secrets, private container paths, executable arguments or unvalidated configuration. Users authenticate, download and configure their games inside GameNative. Source contract inspected; ARM64 game execution still requires device testing. |
| [Winlator](https://github.com/brunodev85/winlator) | Android runtime combining Wine with CPU and graphics translation components. | Offer the installed runtime's standard launcher. Do not claim a universal direct-game intent across official releases and forks. A future versioned shortcut adapter must verify exported activity, parameters, storage access and a real game before enabling direct launch. |
| [Wine](https://github.com/wine-mirror/wine) | Windows API implementation and loader for Unix environments. | Runtime component, not a frontend or CPU translator. The external runtime manages Wine prefixes, redistributables and configuration. LGPL obligations and component notices must be audited if ever redistributed. |
| [Box64](https://github.com/ptitSeb/box64) | Runs x86-64 userspace programs on other 64-bit architectures, with native-library wrapping and dynamic translation. | Record exact translator version and settings in compatibility evidence. Host ABI, libraries and 32-bit/WoW64 configuration matter. Do not assume a Box64 installation alone makes a Windows game runnable. |
| [FEX](https://github.com/FEX-Emu/FEX) | x86/x86-64 userspace translation on ARM64 Linux; additional ARM64EC/Wine integration. | Record which FEX path a runtime uses. Normal Linux execution needs a suitable x86 root filesystem. [ARM64EC integration](https://wiki.fex-emu.com/index.php/Development:ARM64EC) has different Wine/graphics build requirements. Neither route is automatically a stock Android installation. |
| [DXVK](https://github.com/doitsujin/dxvk) | Vulkan implementation of Direct3D 8/9/10/11 for Wine. | GPU driver and Vulkan features must match the selected build. Direct3D 12 is a separate VKD3D-Proton concern. Do not infer support or frame rate from the phone's marketing GPU name. |
| [Valve Proton](https://github.com/ValveSoftware/Proton) | Wine-based Steam Play compatibility stack. Current upstream has ARM64 build support. | Upstream requires an ARM64 build host and `--target-arch=arm64`; it explicitly warns that resulting builds cannot be used inside x86 Steam running through FEX. ARM64 Linux/glibc builds are distinct from Android/bionic ports. Use an external runtime's tested, licensed distribution; do not silently combine binaries from unrelated projects. |

GameNative contract evidence: [manifest](https://github.com/utkarshdalal/GameNative/blob/master/app/src/main/AndroidManifest.xml), [IntentLaunchManager](https://github.com/utkarshdalal/GameNative/blob/master/app/src/main/java/app/gamenative/utils/IntentLaunchManager.kt). The implementation was written independently against these observed interfaces; upstream source was not copied into RetrOS.

Winlator's current app is a submodule in [winlator-app](https://github.com/brunodev85/winlator-app). Its [manifest](https://github.com/brunodev85/winlator-app/blob/main/app/src/main/AndroidManifest.xml) marks `XServerDisplayActivity` **not exported**. Its [shortcut list](https://github.com/brunodev85/winlator-app/blob/main/app/src/main/java/com/winlator/ShortcutsFragment.java) passes `container_id` and `shortcut_path` internally. RetrOS must not try that private activity or imply that knowing these extras permits external launching. Opening its exported main launcher remains the supported integration boundary until a public game-launch route is established for a specific version.

## Steam authentication, ownership and downloads

[GE-Proton](https://github.com/GloriousEggroll/proton-ge-custom/blob/master/README.md) is another ARM64-capable implementation: its current official installation instructions select separate `aarch64` and `x86_64` archives. It is a community Proton distribution, not Valve's own release. Those Linux Steam compatibility-tool packages must not be presented as directly installable Android runtimes. RetrOS records the external runtime's actual distribution/version; it does not download or repack a Linux tarball as an Android component.

RetrOS offers an opt-in, explicit import using Valve's [GetOwnedGames Web API](https://partner.steamgames.com/doc/webapi/IPlayerService). The user supplies their own personal Web API key and SteamID64 in the encrypted account vault. Visibility/privacy settings affect results. The imported title/AppID metadata is stored in the existing Room library and receives the same local/provider artwork, favourites and sorting as retro games.

A library response is not a transferable licence or a depot-download token. Valve's [OpenID flow](https://partner.steamgames.com/doc/features/auth) identifies a Steam account; it does not grant arbitrary game downloads. Publisher ownership/ticket APIs have separate publisher scope. RetrOS does not solicit Steam passwords, impersonate a publisher, scrape Steam Guard sessions, extract another app's tokens, download encrypted depots or remove DRM checks.

For downloads, the user opens their separately installed client/runtime and completes that application's login, Steam Guard and ownership checks. GameNative is a third-party client; its documented capabilities are not a claim of Valve endorsement. RetrOS's implemented boundary is external-app handoff, not an embedded authorised depot client. No Steam binaries, proprietary libraries, runtimes, redistributables, games, credentials or compatibility-layer builds are bundled.

## Common execution contract

`execution/GameExecutionProvider.kt` defines:

- `ExecutionDescriptor`: stable provider ID, display name, explicit `EMULATED`, `NATIVE`, `TRANSLATED` or `STREAMING` mode, source website and declared capabilities.
- `GameLaunchRequest`: the shared library entry, provider options, controller-profile reference and optional compatibility-profile reference. Credentials are deliberately absent.
- `supports`, `availability`, and `launch`: a provider validates its own target and platform contract and returns an actionable result. Dispatch is not reported as a proven game boot.
- `ExecutionRegistry`: composes RetroArch/PPSSPP/Dolphin adapters, native Android and GameNative adapters, plus injected external implementations. Screens render descriptors instead of switching on emulator brands.
- `CompatibilityProfile`: schema version, game, exact device/ABI/GPU/driver, provider/runtime/translator/graphics versions, resolution, controller profile, measured outcome, optional FPS and dated evidence. Unknown fields remain unknown.

The existing library representation stays portable: a game has a stable ID, source URI, system, provider preference and shared presentation metadata. Retro entries use SAF document URIs; native apps use `android-app://package`; Steam entries use `steam://rungameid/AppID`. These are typed by each adapter, not converted to shell commands. Source library metadata and execution installation state remain separate concerns.

Native Android app selection is user-triggered and queries launchable activities; no `QUERY_ALL_PACKAGES` permission is requested. Streaming is a defined mode and provider extension point, with no fake streaming service. Future Moonlight/Steam Link/cloud adapters must prove their own host pairing, session identity, controller/latency handling and documented launch contracts.

## Compatibility and performance policy

Use exact device and runtime matches before applying a tested profile. A profile for a different GPU driver, runtime build or game revision is a suggestion at most. Imported community reports must include provenance and date; never convert an unverified report into a detected capability. Keep frame rate, frame pacing, resolution, thermal behaviour, power and controller observations distinct. No FPS or universal compatibility is asserted for Pixel 6, Teclast M40 Pro or OPPO Find X2 Pro without physical-device evidence.

Game details include a local compatibility-profile editor. Records are keyed by game, manufacturer/model, Android API, ABI and execution-provider version. Resolution, component versions, controller profile, optional measured FPS and test notes are stored as dated **user-reported observations**. They are not silently applied to an external runtime. Updating the provider version returns to an unverified profile instead of carrying an old performance claim forward.

Runtime-owned controller mappings stay in the runtime. The common request carries a profile reference so future adapters can apply a documented mapping without changing the frontend. Frontend navigation bindings do not rewrite gameplay bindings. Unsupported configuration remains visible and actionable rather than silently ignored.

Acceptance still requires a real ARM64 device/runtime for translated gameplay, an authorised Steam account for live library/download flows, and contract tests for every added runtime. Local synthetic tests cannot prove these external gates.
