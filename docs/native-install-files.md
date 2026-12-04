# Native firmware and patches

Install `RetrOS.apk`. On a supported ARM64 phone it includes the cores listed under Settings → Emulation → Installed. The catalogue includes 23 current providers and a previous SameBoy version for rollback. The game process waits for the first-run setup of bundled files before opening a game. A signed update preserves the library, saves, scraped artwork, logins and previously imported firmware.

| Systems and cores | Supplied by RetrOS | Files and settings for individual systems |
| --- | --- | --- |
| Game Boy and GBC · SameBoy | Replacement boot ROMs for both bundled core versions | Ready to play |
| Game Boy Advance · mGBA | Built-in BIOS emulation | `gba_bios.bin` |
| NES · Mesen, Mega Drive · BlastEm, Atari 2600 · Stella, Neo Geo Pocket · Beetle NeoPop | The supported cartridge formats boot directly | Ready to play |
| SNES · bsnes | StackBlender's verified SPC700 sound boot ROM for supported cartridges | An existing verified original `ipl.rom` also works |
| N64 · Mupen64Plus-Next | Built-in PIF boot emulation | Ready to play |
| PlayStation · SwanStation | OpenBIOS | Regional `scph5500.bin`, `scph5501.bin` or `scph5502.bin` |
| GameCube and Wii · Dolphin | Dolphin system resources and the per-game configuration files shipped with this build | Defaults are applied by the core for the detected game |
| PSP · PPSSPP | Emulated system services, replacement fonts and rendering assets | Ready to play |
| Dreamcast · Flycast | Built-in BIOS emulation by default | `dc_boot.bin` is exposed at the core's `dc/dc_boot.bin` path. Disable HLE BIOS in core options to select console firmware |
| Nintendo DS · melonDS DS | Replacement DS BIOS and firmware by default | Supply `bios7.bin`, `bios9.bin` and `firmware.bin`. In the System options select Native BIOS/Firmware Mode and restart |
| Atari 7800 · ProSystem | Direct cartridge boot | The core selects `7800 BIOS (U).rom` or `7800 BIOS (E).rom` by game region when available |
| Neo Geo · Geolith and MAME, arcade · MAME | Compiled arcade drivers, including supported CPS boards | `neogeo.zip` supplies the applicable board BIOS, and Geolith AES mode accepts `aes.zip`. Individual games may require a matching parent set |
| PlayStation 2 · ARMSX2 | Renderer resources and an automatic first-launch download of the pinned PS2 patch collection | Requires one compatible 4 MiB PS2 BIOS dump. Up to three can be configured. The first available slot is the default |
| PlayStation 2 · Play! | Built-in BIOS emulation | Play! saves and states remain associated with Play! |
| Switch · Eden | Supported homebrew can boot directly | User-specific keys are imported on the device. Game and system requirements vary by title |

## Adding your firmware

Put the BIOS files you use in the `BIOS` folder of a ROM library, including a library on a USB drive. The next library scan imports recognised files into RetrOS and leaves the originals in place. Subfolders are supported. Use the names in the table above. ARMSX2 also recognises compatible regional PS2 dumps with names such as `SCPH39001.bin`. The copies remain available when the drive is unplugged.

To import another folder, open **Settings → Emulation → Storage & BIOS → Import BIOS folder**. Both paths keep firmware and patch collections already configured. To change a particular file, use its individual import button there. Switch keys use their own import control.

RetrOS downloads the recommended PS2 patch collection when first opened online, and retries on a later start if the device was offline. For offline setup, include a `patches.zip` PNACH collection in the BIOS folder. Storage & BIOS also offers a manual download and a patch ZIP import. The downloader checks the upstream checksum and validates archive entries before installing. Each game uses patches matching its serial and executable CRC. **Pause → Core options → Patches for this game** shows the matched groups and active count. See the [native PS2 handoff](ps2-native-handoff.md).

The public build uses StackBlender's 64-byte GPL replacement for the SNES sound ROM. The matching assembler and licence are in the source package. The default PS2 collection is pinned to the Android assets of the same ARMSX2 revision as the core. Each upstream package has its own scope and provenance. [SPC700 source](https://github.com/StackBlender/snes-spc700-boot-rom/tree/6f3f92686b6477654fdc76289516281e91e8d509) · [ARMSX2 patches](https://github.com/ARMSX2/ARMSX2/blob/b97f4f1e499da20c6a4e979a9340c26929ea7685/platforms/android/app/src/main/assets/resources/patches.zip)

On the OPPO CPH2025 the packaged bsnes core rendered 1,260 F-Zero frames over three launches and produced non-silent audio using only the replacement sound ROM. In native DS firmware mode the packaged melonDS core opened all three supplied DS images and ran GoldenEye: Rogue Agent for 1,800 frames with video and non-silent audio.
