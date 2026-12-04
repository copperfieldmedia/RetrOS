"""GPL-3.0-or-later. RetrOS modifications to Mesen, 2026-11-20.

Regenerate the marked Libretro lifecycle and host-save adaptations from the
exact pinned upstream files. Upstream copyrights/licences remain intact.
"""
import hashlib
import json
from pathlib import Path
import sys

base = Path(__file__).resolve().parent
upstream = Path(sys.argv[1]) if len(sys.argv) == 2 else base / "upstream"
provenance = json.loads((base / "provenance.json").read_text(encoding="utf-8"))

def replace(text, before, after):
    if text.count(before) != 1:
        raise ValueError("Pinned transformation anchor changed: " + before[:90])
    return text.replace(before, after, 1)

def transform(name, text):
    if name == "Libretro/libretro.cpp":
        text = replace(text, '#include "../Core/BaseMapper.h"', '#include "../Core/BaseMapper.h"\n#include "../Core/BatteryManager.h"')
        text = replace(text, 'static retro_log_printf_t logCallback = nullptr;', '''// RetrOS 2026-11-20: Libretro permits callbacks before retro_init.
static retro_video_refresh_t _videoCallback = nullptr;
static retro_audio_sample_batch_t _audioBatchCallback = nullptr;
static retro_input_poll_t _inputPollCallback = nullptr;
static retro_input_state_t _inputStateCallback = nullptr;
static retro_log_printf_t logCallback = nullptr;''')
        text = replace(text, '\t\t_keyManager.reset(new LibretroKeyManager(_console));', '''\t\t_keyManager.reset(new LibretroKeyManager(_console));
\t\t_console->GetVideoRenderer()->SetVideoCallback(_videoCallback);
\t\t_console->GetSoundMixer()->SetSendAudioSample(_audioBatchCallback);
\t\t_keyManager->SetPollInput(_inputPollCallback);
\t\t_keyManager->SetGetInputState(_inputStateCallback);''')
        text = replace(text, '''\t\t_keyManager->SetSupportsInputBitmasks(false);
\t\t_keyManager.reset();
\t\t_messageManager.reset();

\t\t_console->SaveBatteries();
\t\t_console->Release(true);
\t\t_console.reset();''', '''\t\tif(_keyManager) _keyManager->SetSupportsInputBitmasks(false);
\t\t_keyManager.reset();
\t\t_messageManager.reset();
\t\tif(_console) _console->Release(true);
\t\t_console.reset();
\t\t_saveStateSize = -1;''')
        for before, after in (
            ('\t\t_console->GetVideoRenderer()->SetVideoCallback(sendFrame);', '\t\t_videoCallback = sendFrame;\n\t\tif(_console) _console->GetVideoRenderer()->SetVideoCallback(sendFrame);'),
            ('\t\t_console->GetSoundMixer()->SetSendAudioSample(audioSampleBatch);', '\t\t_audioBatchCallback = audioSampleBatch;\n\t\tif(_console) _console->GetSoundMixer()->SetSendAudioSample(audioSampleBatch);'),
            ('\t\t_keyManager->SetPollInput(pollInput);', '\t\t_inputPollCallback = pollInput;\n\t\tif(_keyManager) _keyManager->SetPollInput(pollInput);'),
            ('\t\t_keyManager->SetGetInputState(getInputState);', '\t\t_inputStateCallback = getInputState;\n\t\tif(_keyManager) _keyManager->SetGetInputState(getInputState);'),
        ):
            text = replace(text, before, after)
        text = replace(text, '\t\t\t{ "Ascii Turbo File", DEVICE_ASCIITURBOFILE },\n', '')
        text = replace(text, '\t\t\t{ "Battle Box", DEVICE_BATTLEBOX },\n', '')
        text = replace(text, '{ pads5, 13 }', '{ pads5, 11 }')
        text = replace(text, '''\t\tif(port < 5 && _inputDevices[port] != device) {
\t\t\t_inputDevices[port] = device;
\t\t\tupdate_core_controllers();
\t\t\tupdate_input_descriptors();
\t\t}''', '''\t\t// RetrOS: these storage peripherals have no Libretro SRAM export.
\t\tif(device == DEVICE_ASCIITURBOFILE || device == DEVICE_BATTLEBOX) return;
\t\tif(port < 5 && _inputDevices[port] != device) {
\t\t\t_inputDevices[port] = device;
\t\t\tif(_console && _console->GetMapper()) {
\t\t\t\tupdate_core_controllers();
\t\t\t\tupdate_input_descriptors();
\t\t\t}
\t\t}''')
        text = replace(text, '\t\tchar *saveFolder;\n\t\tchar *systemFolder;', '\t\tif(!_console || !game) return false;\n\t\tchar *saveFolder = nullptr;\n\t\tchar *systemFolder = nullptr;')
        text = replace(text, 'FolderUtilities::SetFolderOverrides(saveFolder, "", "");', 'FolderUtilities::SetFolderOverrides(saveFolder ? saveFolder : systemFolder, "", "");')
        text = replace(text, '\t\tconst void *gameData = NULL;\n\t\tsize_t gameSize = 0;', '\t\tconst void *gameData = game->data;\n\t\tsize_t gameSize = game->size;')
        text = replace(text, 'if (env_cb(RETRO_ENVIRONMENT_GET_GAME_INFO_EXT, &gameExt)) {', 'if (env_cb(RETRO_ENVIRONMENT_GET_GAME_INFO_EXT, &gameExt) && gameExt) {')
        text = replace(text, '\t\t\tgamePath = game->path;', '\t\t\tgamePath = game->path ? game->path : "content.nes";')
        text = replace(text, '\t\tbool result = _console->Initialize(romData);', '''\t\tbool result = _console->Initialize(romData);
\t\tif(result) {
\t\t\tconst auto expansion = _console->GetSettings()->GetExpansionDevice();
\t\t\tif(!_console->GetBatteryManager()->HostCanPersist(_console->GetMapper()->GetMemorySize(DebugMemoryType::SaveRam)) ||
\t\t\t   expansion == ExpansionPortDevice::AsciiTurboFile || expansion == ExpansionPortDevice::BattleBox) {
\t\t\t\tlogMessage(RETRO_LOG_ERROR, "This cartridge/peripheral uses persistent storage not exposed through Libretro SAVE_RAM.\\n");
\t\t\t\treturn false;
\t\t\t}
\t\t}''')
        text = replace(text, '_mesenVersion = EmulationSettings::GetMesenVersionString();', '_mesenVersion = "0.9.9-retros1";')
        text = text.replace('"nes|fds|unf|unif"', '"nes|unf|unif"')
    elif name == "Core/BatteryManager.h":
        text = replace(text, '\tbool _saveEnabled;', '''\tbool _saveEnabled;
\t// RetrOS 2026-11-20: host owns persistent data; reject unexposed stores.
\tbool _unsupportedHostStorage = false;
\tuint32_t _hostBatteryBytes = 0;''')
        text = replace(text, '\tvoid Initialize(string romName);', '''\tvoid Initialize(string romName);
\tbool HostCanPersist(uint32_t saveRamBytes) const {
\t\treturn !_unsupportedHostStorage && _hostBatteryBytes <= saveRamBytes;
\t}''')
    elif name == "Core/BatteryManager.cpp":
        text = replace(text, '\t_saveEnabled = true;', '\t_saveEnabled = true;\n\t_unsupportedHostStorage = false;\n\t_hostBatteryBytes = 0;')
        text = replace(text, '''void BatteryManager::SaveBattery(string extension, uint8_t* data, uint32_t length)
{''', '''void BatteryManager::SaveBattery(string extension, uint8_t* data, uint32_t length)
{
#ifdef RETROS_HOST_SAVES
\t// RetrOS 2026-11-20: atomic SAVE_RAM persistence belongs to the host.
\treturn;
#else''')
        text = replace(text, '\t\tout.write((char*)data, length);\n}', '\t\tout.write((char*)data, length);\n#endif\n}')
        text = replace(text, '''vector<uint8_t> BatteryManager::LoadBattery(string extension)
{''', '''vector<uint8_t> BatteryManager::LoadBattery(string extension)
{
#ifdef RETROS_HOST_SAVES
\t// Never read basename-based files behind the host's content identity.
\t_unsupportedHostStorage |= extension != ".sav";
\treturn {};
#else''')
        text = replace(text, '\treturn batteryData;\n}', '\treturn batteryData;\n#endif\n}')
        text = replace(text, '\tvector<uint8_t> batteryData = LoadBattery(extension);', '''#ifdef RETROS_HOST_SAVES
\t_hostBatteryBytes = std::max(_hostBatteryBytes, length);
#endif
\tvector<uint8_t> batteryData = LoadBattery(extension);''')
    else:
        raise ValueError("Unexpected modified source: " + name)
    return text

for change in provenance["modifications"]:
    name = change["path"]
    path = upstream / name
    data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != change["originalSha256"]:
        raise ValueError("Transformation requires exact unmodified upstream input: " + name)
    result = transform(name, data.decode("utf-8").replace("\r\n", "\n"))
    path.write_bytes(result.encode("utf-8"))
    print("Transformed", name)
