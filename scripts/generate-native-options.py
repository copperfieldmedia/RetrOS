"""Export pinned upstream Libretro option tables using the Android compiler/device.

The tiny exporter contains declarations only; it does not load an emulator or a ROM.
The generated schemas are reviewed and committed with the core manifest.
"""
from pathlib import Path
import argparse
import hashlib
import json
import re
import subprocess

ROOT=Path(__file__).resolve().parents[1]
SDK=Path.home()/"AppData/Local/Android/Sdk"
TABLES={
    "sameboy":"native/cores/sameboy/upstream/libretro/libretro_core_options.inc",
    "sameboy_previous":"native/cores/sameboy_previous/upstream/libretro/libretro_core_options.inc",
    "mgba":"native/cores/mgba/upstream/src/platform/libretro/libretro_core_options.h",
    "mesen":"native/cores/mesen/upstream/Libretro/libretro_core_options.h",
}
CODE=r'''
#define HAVE_NO_LANGEXTRA
#include <stdio.h>
#include "HEADER"
static void quote(const char* text) {
    putchar('"');if(text)for(const unsigned char* p=(const unsigned char*)text;*p;p++) {
        if(*p=='"'||*p=='\\'){putchar('\\');putchar(*p);}
        else if(*p<32)printf("\\u%04x",*p);else putchar(*p);
    }putchar('"');
}
int main(void) {
    putchar('[');
    for(unsigned i=0;i<256 && option_defs_us[i].key;i++) {
        const struct retro_core_option_v2_definition* d=&option_defs_us[i];
        if(i)putchar(',');printf("{\"key\":");quote(d->key);
        printf(",\"label\":");quote(d->desc_categorized?d->desc_categorized:d->desc);
        printf(",\"help\":");quote(d->info);printf(",\"group\":");quote(d->category_key);
        printf(",\"default\":");quote(d->default_value?d->default_value:d->values[0].value);
        printf(",\"choices\":[");
        for(unsigned j=0;j<128 && d->values[j].value;j++){if(j)putchar(',');quote(d->values[j].value);}
        printf("]}");
    }printf("]\n");return 0;
}
'''

def run(args):
    return subprocess.run([str(x) for x in args],check=True,capture_output=True,text=True,encoding="utf-8").stdout

def main():
    p=argparse.ArgumentParser();p.add_argument("--device",required=True);args=p.parse_args()
    adb=SDK/"platform-tools/adb.exe"
    assert run([adb,"-s",args.device,"shell","getprop","ro.product.model"]).strip()=="CPH2025"
    output=ROOT/"artifacts/research/native-options";output.mkdir(parents=True,exist_ok=True)
    compiler=SDK/"ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"
    records={}
    for core,relative in TABLES.items():
        header=ROOT/relative;source=output/(core+".c");binary=output/(core+"-options")
        source.write_text(CODE.replace("HEADER",header.as_posix()),encoding="utf-8")
        try:run([compiler,"--target=aarch64-linux-android26","-O2","-I",header.parent,"-I",ROOT/"native/cores/sameboy/upstream/libretro",source,"-o",binary])
        except subprocess.CalledProcessError as e:raise RuntimeError(e.stderr) from e
        run([adb,"-s",args.device,"push",binary,"/data/local/tmp/retros-options-export"])
        run([adb,"-s",args.device,"shell","chmod","700","/data/local/tmp/retros-options-export"])
        records[core]=json.loads(run([adb,"-s",args.device,"shell","/data/local/tmp/retros-options-export"]))
        (output/(core+".json")).write_text(json.dumps(records[core],indent=2),encoding="utf-8")
        print(core,len(records[core]))
    records["bsnes"]=[]
    source=(ROOT/"native/cores/bsnes/upstream/bsnes/target-libretro/libretro.cpp").read_text()
    table=source.split("static const retro_variable vars[] = {",1)[1].split("};",1)[0]
    for key,definition in re.findall(r'\{\s*"([^"]+)"\s*,\s*"([^"]+)"\s*\}',table):
        label,values=definition.split("; ",1);choices=values.split("|")
        records["bsnes"].append(dict(key=key,label=label,help="",group="",default=choices[0],choices=choices))
    # BlastEm builds model/crop lists at runtime. Export its exact local binary's
    # registration table without retro_init/load_game or access to app storage.
    binary=output/"core-options-export"
    library=ROOT/"app/build/intermediates/stripped_native_libs/release/stripReleaseDebugSymbols/out/lib/arm64-v8a/libretros_blastem.so"
    run([compiler,"--target=aarch64-linux-android26","-O2","-I",ROOT/"native/cores/sameboy/upstream/libretro",ROOT/"scripts/native-options-export.c","-ldl","-o",binary])
    remote="/data/local/tmp/retros-core-audit"
    run([adb,"-s",args.device,"shell","mkdir","-p",remote])
    run([adb,"-s",args.device,"push",binary,remote+"/export"])
    run([adb,"-s",args.device,"push",library,remote+"/blastem.so"])
    run([adb,"-s",args.device,"shell","chmod","700",remote+"/export"])
    run([adb,"-s",args.device,"shell",remote+"/export",remote+"/blastem.so",remote+"/options.json"])
    records["blastem"]=json.loads(run([adb,"-s",args.device,"shell","cat",remote+"/options.json"]))
    (output/"blastem.json").write_text(json.dumps(records["blastem"],indent=2),encoding="utf-8")
    manifest_path=ROOT/"app/src/main/assets/core-manifest.json"
    manifest=json.loads(manifest_path.read_text())
    baseline=json.loads(run(["git","-C",ROOT,"show","b9af4ff:app/src/main/assets/core-manifest.json"]))
    for core in manifest["cores"]:
        identity="sameboy_previous" if core["id"]=="sameboy" and core["version"]=="1.0.4" else core["id"]
        if identity not in records:continue
        prior=next(c for c in baseline["cores"] if c["id"]==core["id"] and c["version"]==core["version"])
        original={o["key"]:o for o in prior["coreOptions"]["options"]}
        options=[]
        for raw in records[identity]:
            item=dict(key=raw["key"],label=raw["label"],type="choice",default=raw["default"],choices=list(dict.fromkeys(raw["choices"])))
            item["restartRequired"]="restart" in (raw["label"]+raw["help"]).lower()
            item["description"]=raw["help"][:4096]
            item["group"]={"video":"Picture","audio":"Audio","input":"Controls","system":"System"}.get(raw["group"],"")
            previous=original.get(item["key"])
            if previous:
                item.update(previous)
                if item["type"]!="choice":item.pop("choices",None)
            if re.search(r'(link|player[12]|_[12]$|screen_layout|audio_output)',item["key"]) and identity.startswith("sameboy"):
                item["unavailableReason"]="Linked cartridges are not supported by this host."
            if "rumble" in item["key"]:item["unavailableReason"]="Rumble is not supported by this host yet."
            if "lightgun" in item["key"]:item["unavailableReason"]="Lightgun input is not supported by this host."
            if identity=="mgba" and (item["key"] in {"mgba_gb_model","mgba_sgb_borders","mgba_gb_colors","mgba_gb_colors_preset"}):
                item["unavailableReason"]="This build is configured for Game Boy Advance. Use SameBoy for GB/GBC."
            if identity=="blastem":
                item["restartRequired"]=not item["key"].startswith("blastem_overscan")
                if item["key"] in {"blastem_system_type","blastem_sms_model","blastem_rf5c164_gain","blastem_cdda_gain"}:
                    item["unavailableReason"]="This build supports Mega Drive cartridges only."
                if item["key"]=="blastem_model":item["unavailableReason"]="Alternative models require firmware and have not been enabled in this build."
                if item["key"]=="blastem_megawifi":item["unavailableReason"]="Network cartridge hardware is not enabled by this frontend."
                if item["key"]=="blastem_io_2":
                    item["default"]="none"
                    item["unavailableReason"]="A second player port is not supported by this host yet."
            options.append(item)
        core["coreOptions"]["options"]=options
    manifest_path.write_text(json.dumps(manifest,indent=2,ensure_ascii=False)+"\n",encoding="utf-8")
    print("Updated pinned option schemas")

if __name__=="__main__":main()
