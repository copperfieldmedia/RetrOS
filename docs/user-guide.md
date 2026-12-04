# RetrOS user guide

Open **Settings → Help** on Android or press **F1** in the Windows companion to read this guide offline.

## First-time setup

1. [Your first session](#welcome)
2. [Create a game library](#library)
3. [Pair the Windows companion](#pair)
4. [Send your first game](#transfer)
5. [Connect optional accounts](#accounts)
6. [Launch, pause and save](#play)

## Index

**Getting started**

[Your first session](#welcome) · [Create a game library](#library) · [Pair the Windows companion](#pair) · [Send your first game](#transfer) · [Connect optional accounts](#accounts) · [Launch, pause and save](#play)

**Library and media**

[Home, game pages and filters](#browse) · [USB libraries, disc sets and deleting ROMs](#files) · [Find artwork and scrape a system](#artwork) · [Videos, manuals and guides](#media) · [Back up artwork, saves and states](#backups)

**Accounts**

[RetroAchievements account and keys](#ra) · [ScreenScraper member and developer access](#screenscraper) · [TheGamesDB access and allowance](#thegamesdb) · [SteamGridDB artwork](#steamgriddb) · [Steam library, Android games and PC runtimes](#steam)

**Play and save**

[Find and earn achievements](#achievements) · [Choose a core and tune a game](#cores) · [BIOS, keys and Nintendo 3DS preparation](#firmware) · [Snapshots and in-game saves](#states) · [Game patches, cheats and shader presets](#patches) · [Shaders, capture and the performance overlay](#shaders)

**Console settings**

[Controllers, touch and hotkeys](#controls) · [HDMI, TV size and phone screen](#display) · [Default launcher, startup and recovery](#home-mode) · [Themes, background and motion](#appearance)

**Windows companion**

[Manage your Android console from Windows](#manage)

**Troubleshooting**

[Connection, scanning and launch problems](#network)

**Native systems**

[Game Boy, Nintendo and Sega cartridges](#classic) · [Atari, Neo Geo and arcade sets](#arcade) · [PlayStation, Nintendo 64, GameCube and Wii](#disc) · [PSP, Nintendo DS, 3DS and Dreamcast](#handheld) · [Switch and Wii U](#modern)

<a id="welcome"></a>

## Your first session

1. On Android, use touch, a keyboard or a controller. The D-pad or left stick moves focus, A or Enter selects, and B or Escape goes back. Select a text field to open the on-screen keyboard.
2. Start with a small game you already own or an open-source homebrew game. Choose the sample library to explore the interface before adding files. Accounts, a TV and a PC are optional.
3. On Windows, the companion sends games and manages a paired console. Keep the Android device nearby for the first pairing.

Related guides  [Create a game library](#library) · [Pair the Windows companion](#pair) · [Controllers, touch and hotkeys](#controls)

<a id="library"></a>

## Create a game library

1. On Android open Settings → Folders → Create ROM library. Pick a writable parent, such as Documents, and grant access. RetrOS creates RetrOS/ROMs and named folders for the systems it recognises.
2. Put a game in its system folder, then choose Scan library. For example, put a .gba backup in the Game Boy Advance folder. Keep related disc files together. Systems appears as soon as it contains a recognised game.
3. To use an existing folder or USB drive, choose Add folder. Select Use in place to leave the files there, or Import to device to copy into your managed library. For ambiguous file types, choose the source system.

Related guides  [USB libraries, disc sets and deleting ROMs](#files) · [Send your first game](#transfer) · [BIOS, keys and Nintendo 3DS preparation](#firmware)

<a id="pair"></a>

## Pair the Windows companion

1. Connect the PC and Android device to the same local network. On Android open Settings → Transfers. Choose a receiving folder if one is missing, preferably the managed ROMs root, then select Start receiving.
2. On Windows choose Find consoles and select the device. Compare its displayed identity with Android, tick Identity matches Android, enter the six-digit code and choose Pair this computer.
3. The code lasts five minutes. Select New pairing code on Android if it expires. For future connections, turn on Receive when RetrOS opens and start the companion.

Related guides  [Send your first game](#transfer) · [Connection, scanning and launch problems](#network)

<a id="transfer"></a>

## Send your first game

1. On Windows select the destination system in Folders. Drag a file or a whole system folder onto it, or use Add games or Add folder. Use Add folder for a disc with a CUE file and its BIN/audio tracks.
2. Review Queue and choose Send missing. The companion compares the device inventory, skips matching games and preserves conflicting files. Dropping the system folder itself into its matching destination avoids an extra folder level.
3. Watch overall progress, speed and remaining time. After indexing, open the game in Android’s Library. Use On phone to check the destination. If a new title is missing, select Settings → Folders → Scan library on Android.

Related guides  [USB libraries, disc sets and deleting ROMs](#files) · [Manage your Android console from Windows](#manage) · [Connection, scanning and launch problems](#network)

<a id="accounts"></a>

## Connect optional accounts

1. Local games work offline. Add a service when you want covers, achievements or a Steam library. Open Settings → Accounts on Android, or Manage console → Accounts on the paired PC.
2. Choose the service, configure its fields, save, then select Test connection. Open the service guides below for registration and key links. Enter credentials in the app’s private fields.
3. A quota message means the provider has reached its allowance. Keep your saved credentials, use another configured provider or retry after the quota resets.

Related guides  [RetroAchievements account and keys](#ra) · [ScreenScraper member and developer access](#screenscraper) · [TheGamesDB access and allowance](#thegamesdb) · [SteamGridDB artwork](#steamgriddb) · [Steam library, Android games and PC runtimes](#steam)

<a id="play"></a>

## Launch, pause and save

1. Choose a title in Library or Systems, select an available provider and press Play game. A built-in core starts inside RetrOS. Some systems need firmware from your own console.
2. In a built-in game tap Menu or use the configured pause shortcut. Choose States → New state to save a snapshot in a new slot. To resume later, select its thumbnail on the game page or the latest snapshot on Home.
3. To leave, choose Save state and exit or Exit without saving a state. In-game saves are kept. External emulators expose their own pause, save and exit controls.

Related guides  [Snapshots and in-game saves](#states) · [Choose a core and tune a game](#cores) · [Controllers, touch and hotkeys](#controls)

<a id="browse"></a>

## Home, game pages and filters

1. Home shows Continue playing, Recently played, Favourites, Most played and newly added games when available. The snapshot thumbnail resumes that saved point.
2. Library supports title search, system filters, favourites, achievement matching, sort order and layout. Reselect a top tab to scroll it to the top. Systems lists systems that have games.
3. Open a game to see its provider, play time, states and any available pictures, videos, manuals or guides. Use Game options to change its details or add it to favourites.

Related guides  [Videos, manuals and guides](#media) · [Snapshots and in-game saves](#states) · [Find and earn achievements](#achievements)

<a id="files"></a>

## USB libraries, disc sets and deleting ROMs

1. Use in place keeps a link to a source. Unplugging a drive hides unavailable games. Reconnect it and rescan to restore access. Import to device creates an independent copy.
2. Place ambiguous images, playlists and arcade archives in the intended system folder. Keep CUE, BIN and audio tracks together, and retain filenames referenced by playlists. Use compatible ROM sets for the selected arcade core.
3. On Android open the game’s options to delete its ROM. On Windows use Manage console → Library → Delete selected ROM files. Review the files before confirming. Removing a folder link in Folders is a different operation and leaves source files in place.

Related guides  [Create a game library](#library) · [Send your first game](#transfer) · [Back up artwork, saves and states](#backups)

<a id="artwork"></a>

## Find artwork and scrape a system

1. For one title, open the game’s artwork search, select a provider, adjust the search title and confirm the matched cover. On Windows use Manage console → Library → Find artwork.
2. For a system, choose Scrape system in Library or Settings → Batch artwork. Select the system and provider, choose the media to request and confirm Start batch. Review uncertain matches individually.
3. Keep existing artwork when filling gaps. Pause and resume a batch if a provider reaches its allowance. Media availability varies by game and provider.

Related guides  [Videos, manuals and guides](#media) · [Connect optional accounts](#accounts) · [Back up artwork, saves and states](#backups)

<a id="media"></a>

## Videos, manuals and guides

1. In a system folder use images for artwork, videos for previews, manuals for PDFs and guides for supported HTML guides. Match the game filename stem so a rescan can attach your file.
2. Open the game page to view the available preview or read the manual. During a supported native game, open the pause menu to read a linked manual or guide and return to the same session.
3. For portability, export the media through Backups. On the other device, import the archive and scan the matching games.

Related guides  [Find artwork and scrape a system](#artwork) · [Back up artwork, saves and states](#backups)

<a id="ra"></a>

## RetroAchievements account and keys

1. Create a RetroAchievements account and verify your email. Sign in on its website, open the control panel and copy the Web API key from Keys.
2. In RetrOS choose RetroAchievements → Configure, enter the registered username and Web API key, then save and test. This enables profile and library features.
3. For supported native games, also supply the emulator sign-in password in its own field to earn softcore achievements. External emulators may need their own sign-in.

[Create a RetroAchievements account](https://retroachievements.org/createaccount.php) · [Open Keys in your control panel](https://retroachievements.org/controlpanel.php) · [Web API key instructions](https://api-docs.retroachievements.org/getting-started.html)

Related guides  [Find and earn achievements](#achievements)

<a id="screenscraper"></a>

## ScreenScraper member and developer access

1. Register on ScreenScraper. This build also asks for developer credentials authorised for RetrOS. A member account alone provides the last two fields.
2. If you need developer access, sign in, open the WebAPI forum and choose Nouveau Sujet. Describe the app, how it will use the API and its distribution. After approval, sign out and back in, then open Développeur under your username.
3. In Configure, enter Dev Pseudo as App developer ID and the developer page’s Password as App developer password. DebugPassword is for debugging. Enter your normal website username and password in the remaining fields, save and test.

[Register with ScreenScraper](https://www.screenscraper.fr/membreinscription.php) · [WebAPI access forum](https://www.screenscraper.fr/forumsujets.php?frub=12&numpage=0) · [Official API documentation](https://www.screenscraper.fr/webapi2.php)

Related guides  [Find artwork and scrape a system](#artwork)

<a id="thegamesdb"></a>

## TheGamesDB access and allowance

1. Create a TheGamesDB account, sign in, then open API Access Request. Follow the instructions on that page to view or request your API key.
2. Choose TheGamesDB → Configure and enter the API key, save and test. Use it for metadata and front covers. When the allowance is exhausted, wait for its reset or switch artwork provider.

[Create a TheGamesDB account](https://thegamesdb.net/register.php) · [Request TheGamesDB API access](https://api.thegamesdb.net/key.php) · [TheGamesDB website](https://thegamesdb.net/)

Related guides  [Find artwork and scrape a system](#artwork)

<a id="steamgriddb"></a>

## SteamGridDB artwork

1. Sign in to SteamGridDB through its official login page. In Preferences open API, generate or copy your personal API key.
2. In RetrOS choose SteamGridDB → Configure, enter the API key, save and test. Choose SteamGridDB when searching for community artwork. Steam library import uses a separate account entry.

[Sign in to SteamGridDB](https://www.steamgriddb.com/login) · [Open SteamGridDB API preferences](https://www.steamgriddb.com/profile/preferences/api)

Related guides  [Find artwork and scrape a system](#artwork) · [Steam library, Android games and PC runtimes](#steam)

<a id="steam"></a>

## Steam library, Android games and PC runtimes

1. Create or sign in to your Steam account on Valve’s website. Find your 17-digit SteamID in account details and obtain your permitted personal Steam Web API key. The owned-games API needs access to your game details.
2. Enter SteamID64 and the personal Web API key in Settings → Accounts → Steam library. Open Settings → PC & Android games, switch on Enable PC library, then choose Import Steam library. You can also add installed Android games on this page.
3. Set the execution provider on the game page. Android apps run locally, Windows compatibility runtimes translate locally, and streaming uses a separate client. Purchases, Steam Guard, game downloads and compatibility stay with the selected external client.

[Create a Steam account](https://store.steampowered.com/join/) · [Steam account details](https://store.steampowered.com/account/) · [Valve Web API key](https://steamcommunity.com/dev/apikey)

Related guides  [Choose a core and tune a game](#cores)

<a id="achievements"></a>

## Find and earn achievements

1. Configure RetroAchievements, then run the library matching scan or select Check this ROM on its game page. Matching uses the actual release of the game. Another region, revision or patch can match a different set.
2. Matched cards show a trophy. Use the Library achievement filter or open Achievements to browse games, badges and progress. At launch a capsule confirms an active native session for a supported title.
3. Unlocks show the badge and description during play. An unavailable set, unsupported core or missing emulator sign-in can leave a game playable without tracked unlocks.

Related guides  [RetroAchievements account and keys](#ra) · [Home, game pages and filters](#browse)

<a id="cores"></a>

## Choose a core and tune a game

1. Open Settings → Emulation → Installed to see the cores available on this device. Compatibility depends on the device ABI, graphics driver, game format and game itself. A system folder can exist before there is a compatible core.
2. On the game page select its provider. In a native session open Pause → Core options and choose a category. Read the change indicator, resume to apply live options or restart the game for options marked as requiring it.
3. Use the host or core settings to choose defaults or game-specific overrides and restore defaults when needed. For RetroArch and other external apps, use the offered install and core setup screens, then allow their requested Android file access.

Related guides  [Game Boy, Nintendo and Sega cartridges](#classic) · [Atari, Neo Geo and arcade sets](#arcade) · [PlayStation, Nintendo 64, GameCube and Wii](#disc) · [PSP, Nintendo DS, 3DS and Dreamcast](#handheld) · [Switch and Wii U](#modern) · [BIOS, keys and Nintendo 3DS preparation](#firmware) · [Shaders, capture and the performance overlay](#shaders)

<a id="firmware"></a>

## BIOS, keys and Nintendo 3DS preparation

1. Put your own BIOS or key files in the library’s BIOS folder and rescan, or go to Emulation → Storage & BIOS and import the file into the named slot. Check the displayed filename, size or status.
2. ARMSX2 needs a compatible PS2 BIOS. Play! offers a separate HLE provider. Switch and some Wii U disc formats need owner-supplied files. Check the relevant entry before troubleshooting game speed.
3. For 3DS choose Play on a cartridge, a supported ZIP or a base-game CIA. RetrOS verifies stale encryption flags and caches the result. Genuinely encrypted backups need your own aes_keys.txt and some need seeddb.bin. For a console-bound CIA use a decrypted export from its owning device.

Related guides  [Choose a core and tune a game](#cores) · [USB libraries, disc sets and deleting ROMs](#files)

<a id="states"></a>

## Snapshots and in-game saves

1. In the native pause menu choose States → New state for a new slot with a preview thumbnail. To overwrite an existing slot, choose Manage → Replace state. Choose Load to resume directly. The game page shows every available state, and Home offers the latest.
2. Use the game’s own save menu for an in-game save. A snapshot captures emulator state and can depend on its core version. Choose the same game revision and provider when restoring.
3. Use Backups to move supported native saves and states before deleting local data or changing device. Support varies by core. Check the available pause actions for that game.

Related guides  [Back up artwork, saves and states](#backups) · [Launch, pause and save](#play)

<a id="patches"></a>

## Game patches, cheats and shader presets

1. On the game page open Game options and import a compatible patch where offered. In the core’s pause options review the active patches before restarting. Formats and supported patches differ by core.
2. For PS2, Emulation → Storage & BIOS offers the recommended patch archive, local patch and cheat imports. Enable the matching core options. For 3DS, compatible IPS, BPS and layered mods can be applied to the game.
3. To change the image rather than the game data, use Pause → Shaders. You can disable the preset at any time.

Related guides  [Shaders, capture and the performance overlay](#shaders) · [BIOS, keys and Nintendo 3DS preparation](#firmware)

<a id="shaders"></a>

## Shaders, capture and the performance overlay

1. In a native game open Pause → Shaders, select a preset and resume. Settings → Emulation → Shaders lets you download supported presets or import a GLSL or Slang preset ZIP with its referenced files.
2. Try a lighter preset on slower hardware. Previous-frame effects require a supported preset and rendering path. Set the scope to all cores, one core or a game where offered.
3. Use the pause menu to take a screenshot, record video or choose metrics such as FPS. Configure capture shortcuts in controller settings. Android can ask for screen-capture consent.

Related guides  [Controllers, touch and hotkeys](#controls) · [Themes, background and motion](#appearance) · [HDMI, TV size and phone screen](#display)

<a id="controls"></a>

## Controllers, touch and hotkeys

1. Connect a Bluetooth or USB controller before playing. Open Settings → Controllers to test inputs and walk through the binding wizard. Complete and save the profile for that controller.
2. D-pad or left stick moves focus. Left/right changes a highlighted slider. The right stick scrolls vertically, and a horizontal gesture or supported stick action changes tabs. Select text fields to type with the themed keyboard.
3. Open Pause controls for return and capture shortcuts, and Touch controls to choose layout or hide the overlay when a physical controller is connected. RetroArch uses its own quick-menu settings. Check the method shown for your device.

Related guides  [Launch, pause and save](#play) · [HDMI, TV size and phone screen](#display) · [Shaders, capture and the performance overlay](#shaders)

<a id="display"></a>

## HDMI, TV size and phone screen

1. Connect the display and open Settings → Display or Display in the Quick Menu. UI size runs from 75% to 200%, with 100% at the centre. Use left or right on the D-pad to change it in 5% steps. Check the actual HDMI resolution and refresh rate before accepting a mode.
2. Games keep their intended aspect ratio unless you change it. The display settings also cover fullscreen, emulator profiles, cutout handling and focus recovery. On supported setups the phone shows Android settings while the TV owns play.
3. Dim phone is available on stock devices. Turning the internal panel fully off requires a supported, connected display helper. Disconnect HDMI to recover the phone interface and recheck the active output if a cable or adapter changes.

Related guides  [Default launcher, startup and recovery](#home-mode) · [Controllers, touch and hotkeys](#controls)

<a id="home-mode"></a>

## Default launcher, startup and recovery

1. Open Settings → Console mode, select the Home app action and choose RetrOS in Android’s system picker. Start the device with HDMI attached for a TV-first launcher where Android permits.
2. After a restart, Android may require one unlock. Use the Android settings gateway on the phone or the independent recovery interface to switch Home app or restore access.
3. Leave the stock launcher available. If a display disappears, unplug HDMI, open Android Settings from recovery, and choose your usual Home app if you want to leave console mode.

Related guides  [HDMI, TV size and phone screen](#display) · [Connection, scanning and launch problems](#network)

<a id="appearance"></a>

## Themes, background and motion

1. Open Settings → Appearance and choose Main colour or Highlight. Main colour sets the base panels. Highlight colours active tabs, selection rings, raised controls and the ends of primary buttons. Move the marker with the left stick. Press the stick or your confirm button to apply. D-pad left or right changes brightness, and up or down leaves the wheel. On a touchscreen, drag across the disc for colour or around the outer ring for brightness, then lift to apply. You can also save, import and export theme presets.
2. Open Background Studio for symbol packs, colours, motion, density, size and quality. Try reduced effects or fewer icons on lower-end devices.
3. The paired companion inherits the console’s appearance. On Windows open Manage console → Appearance to edit the connected device’s settings, then save.

Related guides  [HDMI, TV size and phone screen](#display) · [Manage your Android console from Windows](#manage)

<a id="backups"></a>

## Back up artwork, saves and states

1. Open Settings → Backups on Android. Select the offered media or save contents, export and choose a file location you can find again. On Windows, pair the console and open Manage console → Backups to export to the PC or import a backup.
2. On the receiving device, add and scan the same games, then import the backup. Review the match and result counts. Portable media can attach to the corresponding games after a scan.
3. For snapshots use the same game revision and compatible core. Check the game page for the cover or state thumbnail, and test a restore before removing your original backup.

Related guides  [Videos, manuals and guides](#media) · [Snapshots and in-game saves](#states) · [USB libraries, disc sets and deleting ROMs](#files)

<a id="manage"></a>

## Manage your Android console from Windows

1. After pairing, choose Manage console. In Library search or filter the actual device catalogue, select a game to see its art and play time, then edit the title, system or favourite and save.
2. Use Artwork for individual searches and system batches, Accounts to configure or test a provider, Appearance for the background and theme, and Settings to rescan and change supported preferences. Backups moves media and save archives between the console and your PC.
3. The main window’s On phone view lists actual files in the selected destination. Queue prepares transfers. Minimising the companion to the tray keeps its window accessible from the pixel R.

Related guides  [Pair the Windows companion](#pair) · [Send your first game](#transfer) · [Back up artwork, saves and states](#backups)

<a id="network"></a>

## Connection, scanning and launch problems

1. If discovery is empty, start receiving on Android, check both devices are on the same private network and use Connect by IP address with the manual address shown in Transfers. Guest Wi-Fi isolation or a VPN can prevent discovery.
2. For a missing game, reconnect the storage, restore folder access, choose the correct system for an ambiguous format and run Scan library. For a missing cover, try an individual provider search and check its allowance.
3. For a failed launch, check provider availability and Storage & BIOS. Revert the game’s overrides or disable its patch or shader. Settings → Diagnostics can export a device compatibility report.

Related guides  [USB libraries, disc sets and deleting ROMs](#files) · [BIOS, keys and Nintendo 3DS preparation](#firmware) · [Find artwork and scrape a system](#artwork)

<a id="classic"></a>

## Game Boy, Nintendo and Sega cartridges

1. Choose SameBoy for Game Boy and Game Boy Color, mGBA for Game Boy Advance, Mesen for NES or bsnes for SNES. A previous SameBoy build is offered for compatible older snapshots.
2. For Mega Drive and Genesis select BlastEm. For Master System, Game Gear or SG-1000 select Gearsystem. Pick the matching system folder before scanning a mixed collection.
3. Begin with device defaults. Open Core options for the core’s own screen, sound and emulation settings, then save game-specific changes if only one title needs them.

Related guides  [BIOS, keys and Nintendo 3DS preparation](#firmware) · [Choose a core and tune a game](#cores) · [Controllers, touch and hotkeys](#controls)

<a id="arcade"></a>

## Atari, Neo Geo and arcade sets

1. Use Stella for Atari 2600, ProSystem for Atari 7800 and Beetle NeoPop for Neo Geo Pocket. Keep their cartridges in the matching system folders.
2. MAME handles supported arcade sets including Neo Geo. Geolith accepts its supported Neo Geo format and may need your Neo Geo firmware in Storage & BIOS. The separate CPS-2 provider handles supported converted CP2 games.
3. Keep arcade ZIP names and required parent or BIOS sets together. Select the correct provider on the game page. An arcade ZIP from a different emulator version can contain different files.

Related guides  [BIOS, keys and Nintendo 3DS preparation](#firmware) · [Choose a core and tune a game](#cores) · [Controllers, touch and hotkeys](#controls)

<a id="disc"></a>

## PlayStation, Nintendo 64, GameCube and Wii

1. Choose SwanStation for PlayStation, Mupen64Plus-Next for Nintendo 64 and Dolphin for GameCube or Wii. Keep multi-track PlayStation images together and select the descriptor for the disc.
2. For PS2 choose ARMSX2 or Play! on the game page. Import your own compatible BIOS for ARMSX2. Start at the device defaults, then check graphics options if the game stutters.
3. Wii games may need a title-specific control layout. Check Input or Core options in the pause menu, and use a separate save slot before changing providers.

Related guides  [BIOS, keys and Nintendo 3DS preparation](#firmware) · [Choose a core and tune a game](#cores) · [Controllers, touch and hotkeys](#controls)

<a id="handheld"></a>

## PSP, Nintendo DS, 3DS and Dreamcast

1. Use PPSSPP for PSP, melonDS DS for DS, Azahar for 3DS and Flycast for Dreamcast. Place disc descriptors and their track files together. Check Storage & BIOS for the mode or game you choose.
2. On 3DS, open Pause → Display → 3DS screens. Choose Full screen for the main screen alone, or Full screen + second-screen tile to choose the tile’s corner and size. The game remembers your layout. DS layouts are available under Pause → Core.
3. Press Select + R3 (Xbox View + right-stick click) to focus the 3DS touchscreen. A hidden touchscreen appears temporarily. Move either stick, press A to tap, or hold A while moving to drag. Press the shortcut again to return. Settings → Controllers lets you change the shortcut. A remapped confirm button also acts as the stylus press.
4. Open Pause → States to see snapshot support for the running core. The 3DS preparation article covers encrypted games and base-game CIA files.

Related guides  [BIOS, keys and Nintendo 3DS preparation](#firmware) · [Choose a core and tune a game](#cores) · [Controllers, touch and hotkeys](#controls)

<a id="modern"></a>

## Switch and Wii U

1. Choose Eden for supported Switch games and Cemu for Wii U on compatible ARM64 hardware. Enter the system-specific folder before adding an ambiguous image.
2. Switch commercial backups can need keys and system firmware from your own console. Wii U supports its listed formats, including a complete extracted title folder. Keep its code, content and meta structure together.
3. Start from the device profile, check the actual video output in Display, and reduce internal resolution if offered. Performance, save-state support and graphics compatibility vary by device and title.

Related guides  [BIOS, keys and Nintendo 3DS preparation](#firmware) · [Choose a core and tune a game](#cores) · [Controllers, touch and hotkeys](#controls)
