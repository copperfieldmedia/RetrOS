"""Capture the public option contracts of locally built, pinned ARM64 cores."""
from pathlib import Path
import argparse,json,subprocess

ROOT=Path(__file__).resolve().parents[1]
SDK=Path.home()/'AppData/Local/Android/Sdk'
LIBRARIES={'stella2023':'libretros_atari2600.so','prosystem':'libretros_atari7800.so',
           'beetle-ngp':'libretros_ngp.so','geolith':'libretros_neogeo.so','mame':'libretros_arcade.so','play':'libretros_ps2.so'}

def run(*args):
    return subprocess.run(list(map(str,args)),check=True,capture_output=True,text=True,encoding='utf-8').stdout

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--device',required=True);parser.add_argument('--core',action='append',choices=LIBRARIES);args=parser.parse_args()
    compiler=SDK/'ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe'
    binary=ROOT/'artifacts/library-pass/catalog-probe'
    run(compiler,'--target=aarch64-linux-android26','-O2','-std=c++17','-static-libstdc++','-I',
        ROOT/'native/cores/sameboy/upstream/libretro',ROOT/'native/tests/catalog_probe.cpp','-ldl','-o',binary)
    adb=SDK/'platform-tools/adb.exe';remote='/data/local/tmp/retros-core-probe'
    def device(*tail):return run(adb,'-s',args.device,*tail)
    device('shell','mkdir','-p',remote);device('push',binary,remote+'/probe');device('shell','chmod','700',remote+'/probe')
    for name,library in LIBRARIES.items():
        if args.core and name not in args.core:continue
        path=ROOT/'artifacts/core-builds'/('mame' if name=='mame' else 'retros-'+name+'-arm64')/library
        if name=='play':path=path.parent/'Source/ui_libretro/play_libretro_android.so'
        device('push',path,remote+'/'+library)
        output=device('shell',remote+'/probe',remote+'/'+library,*(['--no-init'] if name=='play' else []))
        record=json.loads(next(line for line in output.splitlines() if line.startswith('{"name":')))
        (ROOT/'native/cores'/name/'catalog-options.json').write_text(json.dumps(record,indent=2)+'\n',encoding='utf-8')
        print(name,record['version'],len(record['options']),'options',flush=True)

if __name__=='__main__':main()
