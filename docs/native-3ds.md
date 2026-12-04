# Nintendo 3DS in RetrOS

Azahar is bundled with the ARM64 Android installer. Open a game under **Systems → Nintendo 3DS** and choose **RetrOS · Azahar**. Place games in the managed Nintendo 3DS folder, or add an existing games folder in Settings. RetrOS recognises the existing `n3ds` folder name. The Windows companion routes loose 3DS cartridges and homebrew into the same folder.

## Games and controls

Choose **Play** on a 3DS, CCI, CXI, 3DSX or base-game CIA, including a ZIP containing one supported game. The first launch of a cartridge with stale encryption flags verifies the executable and the game's filesystem and prepares a private playable copy. A cartridge's separate system-update partition can stay encrypted. Further launches reuse the verified copy. The original file, library entry, saves and play history stay in place.

For genuinely encrypted games, import your own **aes_keys.txt** in **Emulation → Storage & BIOS** or place it in your library's BIOS folder and rescan. Seed-encrypted games also need the corresponding entry in your own **seeddb.bin**. For a console-specific CIA ticket, use a decrypted export from its owning 3DS. A base-game CIA launches its boot content directly. DLC and updates require their base title and are not standalone games.

Preparation runs offline. Its cache is disposable and uses up to 8 GiB. Android can reclaim it, and RetrOS can rebuild it from the original backup. The packaged conversion components and their licences are recorded in the project. [Pinned cia3ds-android source](https://github.com/Hinoaaaaaf212/cia3ds-android/tree/bd34fc356f84fc655aa3b79964027b8f8eeeee99)

**Pause → Display → 3DS screens** changes the layout for the current game. Choose **Full screen** for the main screen alone, or **Full screen + second-screen tile** to keep the touchscreen in view. Choose any corner and a tile width of 20%, 30% or 40%. The default layout places both screens side by side. Press the left stick or the on-screen **Swap** button to exchange screens.

Press **Select + R3** (Xbox **View + right-stick click**) to focus the touchscreen. A cursor appears on the lower screen, including a temporary tile when the lower screen is hidden. Move either stick, press your confirm button (normally **A**) to tap, or hold it while moving to drag. Press the shortcut again to restore game controls and your previous layout. Change the shortcut under **Settings → Controllers → 3DS touchscreen focus**. Direct touch works on the lower screen. The Input tab also offers a dedicated C-Stick mapping.

Homebrew using the standard libctru sound API receives the open-source OpenDSP component on its virtual SD card. RetrOS preserves any existing DSP file.

## Settings, states and patches

**Pause → Core options** exposes all 35 settings reported by this Azahar build, grouped into System, Graphics, Layout, Input, Audio, CPU and Storage. The menu identifies changes that take effect after relaunch. Start with the 1× OpenGL ES renderer. Software rendering is available for comparison and can be substantially slower. The optional frontend microphone uses Android's microphone permission.

**Pause → Shaders** uses the same preset picker as other native cores. **Pause → States** saves multiple slots with previews. Load a slot there or from the game details page. Normal saves and state backups use the existing RetrOS managers. Changing the core storage option switches between that game's virtual 3DS and a virtual 3DS shared with other titles.

**Game options → Import patch** and **Pause → Core options → Patches for this game** accept IPS, BPS and layered mod ZIPs. ZIPs can contain `romfs/`, `romfs_ext/` or `exefs/`, optionally inside the program's 16-digit title-ID folder. Relaunch after changing a patch. The game page lets you disable a patch even if it prevents the game from starting. Title-specific patches need content with a program ID. Standalone 3DSX programs commonly lack one.

## Build and test

The Android build uses the offline source snapshot, checksums and licence notices in `native/cores/azahar/`. The upstream commit, submodule revisions and local changes are recorded in `provenance.json` and `retros.patch`. To refresh the same snapshot, apply that patch to the pinned checkout with the listed submodules and run `scripts/vendor-azahar.py`. The option catalogue comes from the compiled core's libretro definitions.

Physical checks used the author's Super Haxagon 3.9.1 homebrew and a separate stylus/button tester. Both IPS and BPS patches changed a visible label in Super Haxagon on the OPPO. The tablet restored a thumbnail save directly from the game page and rendered the LCD shader during play.

On 4 December 2026 the OPPO booted its existing US **Ocarina of Time 3D** from both the loose `Ocarina_3D.3ds` and the Rev 1 ZIP. Both copies retained an encryption flag on their already-decrypted game partition. The automatic checks passed without imported keys. The M40 Pro also booted an independently encrypted Super Haxagon test CIA through the same preparation path. Each hardware check produced video and non-silent audio, switched screen layouts and resumed from a saved state. On the final installer, choosing **Play** on the tablet’s original `Ocarina_3D` library card reached the title screen and recorded the launch on that card.

The decrypted US cartridges for **Ocarina of Time 3D** on the M40 Pro and **Majora’s Mask 3D** on the OPPO both passed video, non-silent audio, a screen-layout change and save-state restoration. One earlier Majora’s Mask capture was blank during the introduction. The later capture contained the opening story text and its save restored successfully. **Pokémon Ultra Moon** reached Professor Kukui’s introduction on the M40 Pro and continued after restoring a state. Its first test process exited during teardown. A repeat passed, including shutdown. These checks cover startup and early play. A full playthrough and a retail-game mod remain unverified.
