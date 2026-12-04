<p align="center"><img src="shared/pixel-r.svg" width="76" alt="RetrOS pixel R"></p>

# RetrOS

Turn an Android phone or tablet into a controller-operated retro console. Play from its screen or a TV, resume a snapshot from Home, and manage the same library from a Windows PC.

**[⬇ Download RetrOS for Android (.apk)](https://github.com/copperfieldmedia/RetrOS/releases/latest/download/RetrOS.apk)　·　[⬇ Download the Windows installer (.exe)](https://github.com/copperfieldmedia/RetrOS/releases/latest/download/RetrOS-Companion-Setup-x64.exe)**

Install the APK on an Android 8 or newer phone or tablet. The optional companion runs on a Windows 10 or 11 PC that supports x64 apps. This is a public preview.

<details>
<summary><strong>New to RetrOS? Install both apps and send your first game</strong></summary>

1. **On Android**, tap the Android download above. Open the downloaded `RetrOS.apk` from the notification or **Files → Downloads**. If Android asks, tap **Settings**, allow this browser or file manager to install apps, then go back and select **Install → Open**.
2. In the RetrOS setup guide select **Create ROM library**, choose a writable folder such as **Documents**, then **Use this folder → Allow**. The app creates the system folders for your games.
3. **On the PC**, click the Windows download above. Open `RetrOS-Companion-Setup-x64.exe` from **Downloads**, follow the wizard and select **Install → Finish**. Find **RetrOS Companion** in Start. The installer includes the required .NET runtime.
4. Put both devices on the same home network. In Android RetrOS open **Settings → Transfers**, choose your receiving folder if prompted, and select **Start receiving**. In Windows choose **Find consoles**, select the device, compare the identities, tick **Identity matches Android**, enter the six-digit code and click **Pair this computer**.
5. Drop a game or a whole system folder onto its destination in the companion and choose **Send missing**. When the transfer and scan finish, open **Library** on Android, select the game and choose **Play game**.

The Windows installer is unsigned. The installation guide explains publisher prompts, updates, removing the apps and what to do if pairing fails. [Full installation guide](docs/installation.md)

</details>

**[Installation help](docs/installation.md) · [Screenshots](#screenshots-from-the-oppo) · [User guide](docs/user-guide.md#index) · [Native systems](#native-systems) · [Release notes and checksums](https://github.com/copperfieldmedia/RetrOS/releases/latest)**

[![The OPPO’s Home tab with Pokémon Ruby, its latest save snapshot and covers from Recently played](docs/images/oppo-home.webp)](docs/images/oppo-home.webp)

## Screenshots from the OPPO

These are captures from a configured OPPO with a 5,674-game library. Select any picture to see it at full size.

| Library | Systems |
|---|---|
| [![Nintendo 64 search results with box art for Mario Kart, Mario Party and Dr. Mario, plus achievement trophy icons](docs/images/oppo-library.webp)](docs/images/oppo-library.webp) | [![System cards on the OPPO with original console logos, release years and game counts](docs/images/oppo-systems.webp)](docs/images/oppo-systems.webp) |
| Filter by console, title and achievement support. | Open a system to browse the games on the device. |
| **Game details** | **Settings** |
| [![F-Zero X with cover art, gameplay preview, manual, back cover and two save slots](docs/images/oppo-game-details.webp)](docs/images/oppo-game-details.webp) | [![RetrOS Settings with Display, Transfers, Accounts, Backups and controller options](docs/images/oppo-settings.webp)](docs/images/oppo-settings.webp) |
| Play, resume a snapshot or open the manual from the same page. | Set up the console, storage, appearance and controllers. |

### RetroAchievements

| Profile and matched games | Individual achievement badges |
|---|---|
| [![RetroAchievements on the OPPO showing points and each recently played game’s achievement progress](docs/images/oppo-achievements.webp)](docs/images/oppo-achievements.webp) | [![F-Zero X achievement cards with badge artwork, descriptions, point values and earned or locked status](docs/images/oppo-achievement-badges.webp)](docs/images/oppo-achievement-badges.webp) |

“Player One” replaces the account name in the profile picture. The points, game progress and badges are from the device. The trophy on a library card marks a matched game. During supported native play, a connection capsule confirms the active set and an unlock capsule shows the badge and description. [See the live connection capsule on F-Zero X](docs/images/oppo-achievement-connection.webp) · [Set up RetroAchievements](docs/user-guide.md#ra)

### Games with touch controls

| F-Zero X · Nintendo 64 | Pokémon Ruby · Game Boy Advance |
|---|---|
| [![F-Zero X mid-race in Mupen64Plus-Next, with the analogue stick, C buttons, triggers and Start visible](docs/images/oppo-f-zero-x.webp)](docs/images/oppo-f-zero-x.webp) | [![A wild Poochyena encounter in Pokémon Ruby on mGBA, with the GBA directional pad, shoulder and face buttons visible](docs/images/oppo-pokemon-ruby.webp)](docs/images/oppo-pokemon-ruby.webp) |

The controls follow the emulated console. Game artwork and footage shown here belong to their respective owners.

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

**Nintendo 3DS.** Run the main screen full size, add an optional second-screen inset and use a controller hotkey to operate the touch screen with a thumbstick. RetrOS accepts supported cartridges, ZIPs and base-game CIA files. For encrypted games you can import your own keys. [Nintendo 3DS guide](docs/native-3ds.md)

**Video and input.** Supported native paths offer GLSL and Slang presets, per-game overrides, capture and a selectable performance overlay. Remap a controller, configure hotkeys, or hide touch controls when a physical controller connects. [Shaders](docs/native-video-shaders.md) · [Controllers](docs/user-guide.md#controls)

## Around the game

- **Artwork and reading material.** Search or batch-scrape available covers and media. Link your own images, videos, PDF manuals and HTML guides. Open supported manuals and guides from the game page or pause menu. [Library media](docs/user-guide.md#media)
- **Achievements.** Match compatible releases, filter by the trophy icon and see supported native softcore unlocks during play. The guide distinguishes profile API access from emulator sign-in. [RetroAchievements setup](docs/user-guide.md#ra)
- **External displays.** Use HDMI as the main interface, control UI size separately from the physical HDMI mode, and recover on the phone after disconnecting. The optional display helper can power down the phone panel on supported devices. [Display guide](docs/user-guide.md#display)
- **Other launch providers.** Add native Android games, import permitted Steam library metadata, or hand off to an installed emulator, PC compatibility runtime or streaming client. The selected client handles its own downloads, authentication and ownership checks. [PC and Android](docs/user-guide.md#steam)
- **Local transfers.** The companion discovers consoles on the LAN, pins the paired certificate and checks transferred content. Accounts are optional. Scraped media and console backups can move between devices. [Transfer setup](docs/user-guide.md#pair)

## Build from source

The Android project targets Android 8 or later. The complete native build uses a Windows-tested toolchain with JDK 21, the Android SDK and pinned NDK, CMake, Ninja and native host tools. Follow the source instructions before running Gradle. Wii U needs compatible 64-bit ARM hardware, Android 9 or later and Vulkan 1.1. [Source and toolchain instructions](docs/source-distribution.md)

The repository includes the native source trees. On Windows, use the source package attached to the release or follow the checkout instructions to preserve the upstream file hashes. From the extracted or checked-out project directory, run the following commands. [Windows source checkout](docs/source-distribution.md#check-out-the-source-on-windows)

```powershell
python testing/native/generate-diagnostic.py
.\scripts\build.ps1
```

For the **Windows x64 companion**, install the .NET 10 SDK. From the repository root:

```powershell
dotnet run --project windows/RetrOS.Companion.Tests --configuration Release -- --offline
dotnet publish windows/RetrOS.Companion/RetrOS.Companion.csproj -c Release -o artifacts/windows
```

To build the Windows setup wizard or publish a new GitHub release with both downloads and matching source, follow the [maintainer release procedure](docs/publishing-releases.md).

The APK and companion are separate applications. Games, proprietary BIOS, personal keys and service accounts come from the user. [Windows companion](docs/windows-companion.md) · [Security](SECURITY.md)

## Licence and credits

RetrOS-authored code uses Apache 2.0. The integrated cores and other upstream components retain their own licences, including GPL, LGPL and permissive terms. See the accompanying notices and corresponding-source instructions before distributing a combined binary. Console names and marks belong to their respective owners. [Licence](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Contributing](CONTRIBUTING.md)
