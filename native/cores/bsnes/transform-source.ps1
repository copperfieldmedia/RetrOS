# Deterministic, documented retrOS modifications to pinned bsnes sources.
# The prepare script verifies archive SHA-256 before calling this function and
# verifies every resulting file against source-files.sha256 afterwards.
function Convert-BsnesSource([string]$Relative, [string]$Text) {
    if ($Relative -eq 'bsnes/target-libretro/resources.hpp') {
        # Do not redistribute the original SNES sound processor firmware.
        return [regex]::Replace($Text, '(?s)const unsigned char iplrom\[64\] = \{.*?\};', '// retrOS: original IPL bytes excluded; supplied by the user at runtime.')
    }
    if ($Relative -eq 'bsnes/sfc/coprocessor/icd/icd.cpp') {
        $Text = $Text.Replace('#include "boot-roms.cpp"', '// retrOS: proprietary SGB boot ROMs are excluded.')
        return [regex]::Replace($Text, '(?s)auto ICD::load\(\) -> bool \{.*?(?=auto ICD::save\(\))', "auto ICD::load() -> bool {`n  // retrOS currently supports SNES cartridges only, without bundled SGB firmware.`n  return false;`n}`n`n")
    }
    if ($Relative -eq 'bsnes/target-libretro/program.cpp') {
        $Text = $Text.Replace('#include <sfc/interface/interface.hpp>', "#include <sfc/sfc.hpp> // retrOS standard cartridge SRAM integration`n#undef platform")
        $Text = $Text.Replace('#include "resources.hpp"', "#include `"resources.hpp`"`n`n// retrOS: user-supplied 64-byte sound processor IPL, never bundled.`nstatic vector<uint8_t> retros_iplrom;")
        $Text = $Text.Replace('vfs::memory::file::open(iplrom, sizeof(iplrom))', 'vfs::memory::file::open(retros_iplrom.data(), retros_iplrom.size())')
        # Standard cartridge SRAM is loaded/flushed atomically by the host through
        # RETRO_MEMORY_SAVE_RAM. Never let this core create a second .srm writer.
        $saveBranch = [regex]::new('(?s)\tif\(name == "save.ram"\)\r?\n\t\{.*?\r?\n\t\}')
        return $saveBranch.Replace($Text, "`tif(name == `"save.ram`") {`n`t`t// retrOS: SRAM ownership belongs to the Libretro host.`n`t`treturn {};`n`t}", 1)
    }
    if ($Relative -eq 'bsnes/target-libretro/libretro.cpp') {
        $Text = $Text.Replace('"smc|sfc|gb|gbc|bs"', '"smc|sfc"')
        $Text = $Text.Replace('info->library_version  = Emulator::Version;', 'info->library_version  = "115-retros1";')
        $replacement = @'
RETRO_API bool retro_load_game(const retro_game_info *game)
{
    // retrOS build: fail explicitly unless the required user firmware is present.
    if (!game || !game->path) return false;
    const char *system_dir = nullptr;
    if (!environ_cb(RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY, &system_dir) || !system_dir)
        return false;
    retros_iplrom = file::read(string(system_dir, "/ipl.rom"));
    if (retros_iplrom.size() != 64) {
        if (libretro_print) libretro_print(RETRO_LOG_ERROR, "retrOS bsnes requires user-supplied ipl.rom (64 bytes).\n");
        return false;
    }
    retro_pixel_format format = RETRO_PIXEL_FORMAT_0RGB1555;
    if (!environ_cb(RETRO_ENVIRONMENT_SET_PIXEL_FORMAT, &format)) return false;
    emulator->configure("Audio/Frequency", SAMPLERATE);
    flush_variables();
    program->superFamicom.location = string(game->path);
    program->gameBoy.location = "";
    program->bsMemory.location = "";
    program->base_name = string(game->path);
    program->load();
    if (!emulator->loaded()) return false;
    // This profile exposes only the single standard cartridge SRAM allocation.
    // Coprocessor RAM/RTC and additional cartridge slots need separate save mapping.
    const auto& has = SuperFamicom::cartridge.has;
    if (has.ICD || has.MCC || has.DIP || has.Event || has.SA1 || has.SuperFX ||
        has.ARMDSP || has.HitachiDSP || has.NECDSP || has.EpsonRTC || has.SharpRTC ||
        has.SPC7110 || has.SDD1 || has.OBC1 || has.MSU1 || has.Cx4 || has.DSP1 ||
        has.DSP2 || has.DSP4 || has.ST0010 || has.GameBoySlot || has.BSMemorySlot ||
        has.SufamiTurboSlotA || has.SufamiTurboSlotB) {
        if (libretro_print) libretro_print(RETRO_LOG_ERROR,
            "retrOS bsnes standard-cartridge profile does not support this coprocessor/RTC/slot.\n");
        emulator->unload();
        return false;
    }
    emulator->connect(SuperFamicom::ID::Port::Controller1, SuperFamicom::ID::Device::Gamepad);
    emulator->connect(SuperFamicom::ID::Port::Controller2, SuperFamicom::ID::Device::Gamepad);
    return true;
}

RETRO_API bool retro_load_game_special(unsigned, const struct retro_game_info *, size_t)
{
    // SGB, BS-X and multi-ROM subsystems require separate firmware/capability validation.
    return false;
}

'@
        $Text = [regex]::Replace($Text, '(?s)RETRO_API bool retro_load_game\(.*?(?=RETRO_API void retro_unload_game\(\))', $replacement)
        $memoryInterface = @'
// retrOS: expose standard cartridge SRAM so the host owns persistence and backup.
RETRO_API void *retro_get_memory_data(unsigned id)
{
    if (id != RETRO_MEMORY_SAVE_RAM || !emulator || !emulator->loaded()) return nullptr;
    return SuperFamicom::cartridge.ram.data();
}

RETRO_API size_t retro_get_memory_size(unsigned id)
{
    if (id != RETRO_MEMORY_SAVE_RAM || !emulator || !emulator->loaded()) return 0;
    return SuperFamicom::cartridge.ram.size();
}
'@
        return [regex]::Replace($Text, '(?s)// Currently, there is no safe/sensible way.*\z', $memoryInterface)
    }
    return $Text
}
