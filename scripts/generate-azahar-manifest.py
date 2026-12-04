"""Publish every option and value reported by the bundled Android core's catalog_probe."""
import json
from pathlib import Path

root=Path(__file__).resolve().parents[1]
base=root/"native/cores/azahar"
raw=json.loads((base/"catalog-options.json").read_text())
pin=(base/"upstream/GIT-COMMIT").read_text().strip()
options=[]
overrides={"citra_layout_option":"side_by_side","citra_graphics_api":"OpenGL",
           "citra_language_value":"English","citra_input_type":"none"}
restart={"citra_audio_emulation","citra_use_libretro_save_path","citra_use_virtual_sd",
         "citra_input_type","citra_custom_textures","citra_dump_textures","citra_language_value",
         "citra_enable_motion","citra_motion_sensitivity","citra_use_disk_shader_cache"}
notes={"citra_use_libretro_save_path":"LibRetro Default keeps this game's system data separate. Azahar Default shares a 3DS system across games in RetrOS.",
       "citra_input_type":"Frontend uses the Android microphone with your permission. Static noise needs no microphone.",
       "citra_resolution_factor":"1× is the recommended starting point. Higher factors increase GPU and memory usage.",
       "citra_analog_function":"Right stick moves the stylus in pointer mode. Press the right stick to tap.",
       "citra_swap_screen_mode":"Press the left stick or the Swap touch button to switch screens."}
for opt in raw["options"]:
    key=opt["key"]
    value=overrides.get(key,opt["default"])
    assert value in opt["values"],key
    description=opt["description"]
    if key in notes: description+=" "+notes[key]
    options.append(dict(key=key,label=opt["label"],type="choice",default=value,choices=opt["values"],choiceLabels=opt.get("labels",{}),
        restartRequired=key in restart or "restart" in description.lower(),group=opt["category"],description=description))
category_order=["System","Graphics","Layout","Input","Audio","CPU","Storage"]
options.sort(key=lambda o:(category_order.index(o["group"]),o["label"]))
core=dict(id="azahar",displayName="Azahar",version="2026.12.4+"+raw["version"],commit=pin,
    upstream=dict(name="azahar-emu/azahar",url="https://github.com/azahar-emu/azahar"),spdx="GPL-3.0-or-later",
    distribution="bundled",abis=["arm64-v8a"],libraryName="libretros_3ds.so",
    softwareBackends=["software-xrgb8888"],hardwareBackends=["opengles3"],systems=["n3ds"],
    contentExtensions=raw["extensions"].split("|"),capabilities=["video","audio","input","analog-input","serialize","reset"],
    firmware=[dict(id="3ds-aes-keys",filename="aes_keys.txt",required=False),dict(id="3ds-title-seeds",filename="seeddb.bin",required=False)],coreOptions=dict(schemaVersion=1,options=options),minimumHostVersion=1,rollback=dict(supported=False),
    recommended=True,testedDevices=[],contentScope="3DS cartridges, base-game CIA packages and homebrew. RetrOS verifies and prepares the playable content on demand. Encrypted games use your imported 3DS keys and optional title seeds. Dual screens, Circle Pad, C-stick, touch and game patches. Game saves use the emulated SD card and NAND.")
manifest=root/"app/src/main/assets/core-manifest.json"
data=json.loads(manifest.read_text(encoding="utf-8"))
for index,existing in enumerate(data["cores"]):
    if existing["id"] == "azahar":
        core["testedDevices"] = existing.get("testedDevices", [])
        data["cores"][index] = core
        break
else:
    data["cores"].append(core)
manifest.write_text(json.dumps(data,indent=2,ensure_ascii=False)+"\n",encoding="utf-8")
