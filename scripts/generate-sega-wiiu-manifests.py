"""Update the bundled options from native/tests/catalog_probe.cpp output for these cores."""
import json
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
manifest=ROOT/"app/src/main/assets/core-manifest.json"
catalogue=json.loads(manifest.read_text(encoding="utf-8"))
specs={
    "gearsystem": ("Gearsystem","libretros_gearsystem.so",["mastersystem","gamegear","sg-1000"]),
    "cemu": ("Cemu","libretros_wiiu.so",["wiiu"])
}
mii_files = {"FFLResHigh.dat": 3871104, "FFLResHighLG.dat": 3856000,
             "FFLResMiddle.dat": 1490368, "FFLResMiddleLG.dat": 1489600}
for core,(label,library,systems) in specs.items():
    base=ROOT/"native/cores"/core
    contract=json.loads((base/"catalog-options.json").read_text(encoding="utf-8"))
    pin=json.loads((base/"provenance.json").read_text())
    options=[]
    for raw in contract["options"]+contract.get("titleOptions",[]):
        key=raw["key"]
        if not raw["values"]: continue
        group=raw["category"] or ("Screen" if "layout" in key or "drc" in key else "System")
        replacement={"cemu_next_screen_layout_button":"Select + R3","cemu_internal_resolution":"0.75x"}
        value=replacement.get(key,raw["default"])
        if value not in raw["values"]:value=raw["default"]
        option=dict(key=key,label=raw["label"],type="choice",default=value,choices=raw["values"],
                    choiceLabels=raw.get("labels",{}),group=group,description=raw["description"],
                    restartRequired=(key.startswith("cemu_zgp_") or "restart" in (raw["label"]+group+raw["description"]).lower()
                    or key in {"gearsystem_mapper","gearsystem_system","gearsystem_region","gearsystem_timing",
                               "gearsystem_bios_sms","gearsystem_bios_gg","cemu_cpu_mode"}))
        if key.startswith(("cemu_install_","cemu_uninstall_")):
            option["unavailableReason"]="Library file changes are managed by RetrOS. These Cemu title-manager commands require writable source paths."
        if key in {"gearsystem_lightgun_input","gearsystem_lightgun_color","gearsystem_lightgun_offset_x","gearsystem_lightgun_offset_y",
                   "gearsystem_lightgun_crosshair","gearsystem_lightgun_crosshair_offset_x","gearsystem_lightgun_crosshair_offset_y",
                   "gearsystem_lightgun_shape","gearsystem_paddle_sensitivity","gearsystem_sports_pad_sensitivity"}:
            option["unavailableReason"]="This setting requires an emulated Light Phaser, paddle or Sports Pad. RetrOS currently connects a standard Sega controller."
        if key=="cemu_stick_deadzone_p2":
            option["unavailableReason"]="RetrOS currently connects player one."
        if key=="cemu_rumble_strength":
            option["unavailableReason"]="Controller vibration is unavailable through the Wii U host."
        if key=="cemu_audio_thread":
            option["unavailableReason"]="RetrOS delivers the core's stereo audio with each frame."
        if key=="cemu_audio_channels":
            option["description"]+=" RetrOS mixes surround output down to stereo."
        if group=="Graphics (Restart)":
            option["group"]="Graphics"
            if key in {"cemu_gx2drawdone_sync","cemu_vk_accurate_barriers"}:
                option["restartRequired"]=False
        if key=="cemu_precompiled_shaders":
            option["unavailableReason"]="This cache belongs to Cemu's OpenGL renderer. Android uses Vulkan."
        options.append(option)
    gear=core=="gearsystem"
    caps=["video","audio","input","reset"]+(["save-ram","serialize"] if gear else ["analog-input"])
    entry=dict(id=core,displayName=label,version=pin["version"],commit=pin["commit"],
               upstream=dict(name=pin["upstream"].split("github.com/")[-1],url=pin["upstream"]),spdx=pin["license"],
               distribution="bundled",abis=["arm64-v8a","armeabi-v7a","x86","x86_64"] if gear else ["arm64-v8a"],
               libraryName=library,softwareBackends=["software-rgb565"] if gear else [],systems=systems,
               contentExtensions=contract["extensions"].split("|"),capabilities=caps,
               firmware=([dict(id="sms-boot-rom",filename="bios.sms",required=False),dict(id="gg-boot-rom",filename="bios.gg",required=False)]
                         if gear else [dict(id="wiiu-disc-keys",filename="keys.txt",required=False)] +
                         [dict(id="wiiu-mii-"+name.split(".")[0].lower(),filename=name,required=False,sizeBytes=size)
                          for name,size in mii_files.items()]),
               coreOptions=dict(schemaVersion=1,options=options),minimumHostVersion=1,rollback=dict(supported=False),
               recommended=True,testedDevices=[],contentScope=("Master System, Game Gear and SG-1000 cartridges, including Othello Multivision. Standard controller, battery saves and snapshots."
                   if gear else "Wii U discs, extracted titles and homebrew. The GamePad and TV share the selected screen layout. Cemu stores in-game saves in its emulated Wii U storage."))
    if not gear:entry.update(hardwareBackends=["vulkan"],minimumAndroidApi=28)
    catalogue["cores"]=[v for v in catalogue["cores"] if v["id"]!=core]+[entry]
manifest.write_text(json.dumps(catalogue,indent=2,ensure_ascii=False)+"\n",encoding="utf-8")
