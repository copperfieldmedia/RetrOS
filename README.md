<p align="center"><img src="shared/pixel-r.svg" width="76" alt="RetrOS pixel R"></p>

# RetrOS

Turn an Android phone or tablet into a controller-operated retro console. Play from its screen or a TV, resume a snapshot from Home, and manage the same library from a Windows PC.

**[First-time setup](docs/user-guide.md#first-time-setup) · [User guide](docs/user-guide.md#index) · [Native systems](#native-systems) · [Build from source](#build-from-source)**

![RetrOS Home on Android with the built-in sample library](docs/images/console.png)

## Two apps, one library

| | Android console | Windows companion |
|---|---|---|
| Games | Browse by system, recent play, favourites, play time or achievement support. Play with a controller or console-specific touch controls. | Inspect the device’s actual files and cover art, edit details and favourites, or review and confirm a ROM deletion. |
| Resume | Save multiple labelled slots with thumbnails where the core supports snapshots. Resume from the pause menu, game page or Home. | Export or import compatible save and artwork backups on the PC. |
| Storage | Create a managed ROM library, import from USB or use a source in place. Reconnect removable storage to bring its games back. | Drop a whole system or disc folder. Send missing files, preserve the disc structure, and follow progress, speed and time remaining. |
| Presentation | Choose a theme, animated outline packs, reduced motion, TV sizing and per-device display preferences. | Inherit the connected console’s theme and background, and edit supported preferences remotely. |

![The Windows companion with destination folders, transfer queue and console pairing](docs/images/companion.png)

## Get playing

1. On Android choose **Create ROM library** in the startup guide. Select a writable parent folder and grant access. You can also link an existing library or explore the fictional sample collection.
2. Put a game you own in its system folder. For Wi-Fi transfer, open **Settings → Transfers → Start receiving**. In the Windows companion select the console, compare the identity, and pair with the six-digit code.
3. Drop files onto their system in the companion and choose **Send missing**. Open the game in the Android library, choose a provider and press **Play game**.
4. Open **Menu** during a native game for snapshots, controls, core options, shaders and available metrics. An in-game save and a snapshot serve different purposes.

The indexed guide is included in both apps and can be reopened at any time. It covers accounts, firmware, transfers, backups and recovery. [Read the complete guide](docs/user-guide.md)

## Native systems

The ARM64 catalogue has **23 current core providers**, plus an older SameBoy for rollback. Core availability depends on architecture and graphics support. Compatibility and speed vary by title, and native profiles remain experimental.

| Systems | Included providers |
|---|---|
| Game Boy, Game Boy Color, Game Boy Advance, NES, SNES | SameBoy, mGBA, Mesen, bsnes |
| Master System, Game Gear, SG-1000, Mega Drive / Genesis | Gearsystem, BlastEm |
| Atari 2600, Atari 7800, Neo Geo Pocket / Color | Stella 2023, ProSystem, Beetle NeoPop |
| Arcade, CPS-2, Neo Geo | MAME, CPS-2 / MAME 2016, Geolith |
| Nintendo 64, GameCube, Wii, Wii U | Mupen64Plus-Next, Dolphin, Cemu |
| Nintendo DS, Nintendo 3DS | melonDS DS, Azahar |
| PlayStation, PlayStation 2, PSP, Dreamcast | SwanStation, ARMSX2, Play!, PPSSPP, Flycast |
| Nintendo Switch | Eden |

**Game-specific settings.** Available options are grouped in the pause menu. The UI identifies changes that require a restart. Multiple providers can share a library card while keeping their own saves. [Core and firmware guide](docs/native-install-files.md)

**3DS preparation.** Play handles supported cartridges, ZIPs and base-game CIA files, verifies stale encryption flags and preserves the source file. Genuinely encrypted games can use the owner’s imported keys. [Nintendo 3DS](docs/native-3ds.md)

**Video and input.** Supported native paths offer GLSL and Slang presets, per-game overrides, capture and a selectable performance overlay. Remap a controller, configure hotkeys, or hide touch controls when a physical controller connects. [Shaders](docs/native-video-shaders.md) · [Controllers](docs/user-guide.md#controls)

## Around the game

- **Artwork and reading material.** Search or batch-scrape available covers and media. Link your own images, videos, PDF manuals and HTML guides. Open supported manuals and guides from the game page or pause menu. [Library media](docs/user-guide.md#media)
- **Achievements.** Match compatible releases, filter by the trophy icon and see supported native softcore unlocks during play. The guide distinguishes profile API access from emulator sign-in. [RetroAchievements setup](docs/user-guide.md#ra)
- **External displays.** Use HDMI as the main interface, control UI size separately from the physical HDMI mode, and recover on the phone after disconnecting. The optional display helper can power down the phone panel on supported devices. [Display guide](docs/user-guide.md#display)
- **Other launch providers.** Add native Android games, import permitted Steam library metadata, or hand off to an installed emulator, PC compatibility runtime or streaming client. The selected client handles its own downloads, authentication and ownership checks. [PC and Android](docs/user-guide.md#steam)
- **Local transfers.** The companion discovers consoles on the LAN, pins the paired certificate and checks transferred content. Accounts are optional. Scraped media and console backups can move between devices. [Transfer setup](docs/user-guide.md#pair)

## Build from source

The Android project targets Android 8 or later. The complete native build uses a Windows-tested toolchain with JDK 21, the Android SDK and pinned NDK, CMake, Ninja and native host tools. Follow the source instructions before running Gradle. Wii U needs compatible 64-bit ARM hardware, Android 9 or later and Vulkan 1.1. [Source and toolchain instructions](docs/source-distribution.md)

The repository includes the native source trees. On Windows, clone into a short path and enable long filenames for this checkout.

```powershell
git clone -c core.longpaths=true https://github.com/copperfieldmedia/RetrOS.git
cd RetrOS
python testing/native/generate-diagnostic.py
.\scripts\build.ps1
```

For the **Windows x64 companion**, install the .NET 10 SDK. From the repository root:

```powershell
dotnet run --project windows/RetrOS.Companion.Tests --configuration Release -- --offline
dotnet publish windows/RetrOS.Companion/RetrOS.Companion.csproj -c Release -o artifacts/windows
```

The APK and companion are separate applications. Games, proprietary BIOS, personal keys and service accounts come from the user. [Windows companion](docs/windows-companion.md) · [Security](SECURITY.md)

## Licence and credits

RetrOS-authored code uses Apache 2.0. The integrated cores and other upstream components retain their own licences, including GPL, LGPL and permissive terms. See the accompanying notices and corresponding-source instructions before distributing a combined binary. Console names and marks belong to their respective owners. [Licence](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Contributing](CONTRIBUTING.md)
