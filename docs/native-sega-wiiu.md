# Master System, Game Gear, SG-1000 and Wii U

Open a game in the RetrOS library and choose **RetrOS · Gearsystem** or **RetrOS · Cemu**. Both run inside the native player. Open **Core** in the pause menu for emulation settings or **Shaders** for display filters. The core menus indicate which changes need a restart.

## Gearsystem

The Master System, Game Gear and SG-1000 folders accept `.sms`, `.gg` and `.sg` cartridges respectively. Othello Multivision cartridges use `.mv` in the SG-1000 folder. A ZIP may contain one supported game. The Android player uses Sega's two-button layout with Pause or Start as appropriate. Battery-backed saves and thumbnail save states are available. Boot ROMs are optional. To enable one, import your own `bios.sms` or `bios.gg` through **Emulation → Storage & BIOS**.

## Wii U

Cemu requires 64-bit ARM Android 9 or later and a Vulkan 1.1 GPU. Add WUA, WUD, WUX, Wii U ISO, RPX or ELF files in the Wii U folder. For extracted games, keep each title’s `code`, `content` and `meta` directories together. For an installable title, keep `title.tmd` with its content and ticket. The companion preserves that directory structure. RetrOS lists the game once. Large seekable disc images open directly from the library. Providers that cannot expose a seekable file and extracted titles require local staging space.

For an encrypted WUD or WUX, import your own matching Cemu `keys.txt` in **Storage & BIOS**, or place it in the library’s BIOS folder and rescan. Games and keys are supplied by the user. Cemu’s TV and GamePad layouts are in **Core**. Press **Select + R3** to cycle the configured layouts. Touch input is available on the GamePad view.

Use the game's own save feature. Cemu keeps its virtual Wii U storage in the app’s private `native-wiiu-saves/Cemu/mlc01` directory across launches. Cemu does not implement libretro save states. The pause menu reflects that limit. The shared player currently exposes one controller and stereo output.

For games that use Wii U Mii resources, import your own `FFLResHigh.dat`, `FFLResHighLG.dat`, `FFLResMiddle.dat` and `FFLResMiddleLG.dat` in **Storage & BIOS**. RetrOS checks their sizes and makes them available in Cemu’s virtual system storage at the next launch. For supported revisions of New Super Mario Bros. U and New Super Luigi U, RetrOS also enables Cemu’s community title-screen fix. You can turn it off in **Core → Game fixes** and relaunch. [Cemu’s title-specific compatibility notes](https://wiki.cemu.info/wiki/New_Super_Mario_Bros._U)

On the OPPO Find X2 Pro, RetrOS automatically uses its bundled Mesa Turnip driver for Wii U games. The Adreno 650 system driver lost the Vulkan device when drawing these two Mario titles. The driver selection applies to Cemu within RetrOS. [Driver source and build receipt](../native/cores/cemu/turnip/README.md)

On the Teclast M40 Pro, the Wii U profile uses quarter resolution, one frame of render-ahead and smaller BC1 textures. The optional **Super Mario Bros. U · Portable graphics** pack also scales the GamePad, shadows and blur buffers for supported Mario and Luigi titles. Quarter resolution gives Mario a 320 × 180 TV image. To trade speed for a sharper picture, change **Internal Resolution** in the game's **Core options** and relaunch. A per-game choice takes precedence over the device profile.

## Hardware checks

| Device | Game | Result |
| --- | --- | --- |
| M40 Pro | Astro Force, Jazz Jackrabbit, Cheril Perils | Master System, Game Gear and SG-1000 each rendered a game and restored a save state. The Master System check also saved and loaded a thumbnail state through the pause menu. |
| OPPO Find X2 Pro | Terraria | The Wii U disc produced video and stereo audio. The installed player passed pause, resume and shutdown checks. |
| OPPO Find X2 Pro | New Super Mario Bros. U (Europe) | Rendered the opening sequence with Mario and Luigi. The signed player produced video and audio and resumed after pausing. |
| OPPO Find X2 Pro | Mario Tennis: Ultra Smash (USA) | Launched from the game’s library page on HDMI and reached the court during testing. The signed player produced video and audio and resumed after pausing. |
| M40 Pro | New Super Mario Bros. U (Europe) | On the same save-data screen the median increased from 14.4 to 38.0 presented game FPS after startup. With input advancing the game, the measured windows ranged from 19 to 39 FPS. Landscape video was also checked on the tablet itself. |

Wii U compatibility is experimental. The Space Game RPX also stopped during startup on the M40 Pro. When a running core process exits unexpectedly, Android returns to the RetrOS frontend.

## Source and builds

Gearsystem uses the upstream libretro adapter. Cemu uses the Android ARM64 libretro port and a Vulkan presentation path in RetrOS. The pinned revisions, licences, local patches and the option definitions read from the cores are in `native/cores/gearsystem` and `native/cores/cemu`. Gradle builds both from source. The first Cemu build fetches the pinned vcpkg checkout and its dependencies. On Windows, set `RETROS_CEMU_WORK` to a path without spaces if the temporary directory contains spaces.

Upstream references are [Gearsystem](https://github.com/drhelius/Gearsystem), [Cemu libretro](https://github.com/WizzardSK/cemu-libretro) and the [Cemu core documentation](https://docs.libretro.com/library/cemu/).
