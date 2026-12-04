"""Build the pinned GPL MAME subset matching the frontend arcade catalogue."""
from pathlib import Path
import argparse,hashlib,json,os,shutil,subprocess,sys

ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser();parser.add_argument('--sdk',type=Path);parser.add_argument('--output',type=Path);args=parser.parse_args()
sdk=args.sdk or Path(os.environ.get('ANDROID_HOME',Path(os.environ['LOCALAPPDATA'])/'Android/Sdk'))
ndk=sdk/'ndk/28.2.13676358'
catalog=json.loads((ROOT/'app/src/main/assets/arcade-catalog.json').read_text())
source=ROOT/'native/cores/mame/upstream'
pin=(subprocess.check_output(['git','-C',str(source),'rev-parse','HEAD'],text=True).strip() if (source/'.git').exists()
     else json.loads((source.parent/'provenance.json').read_text())['commit'])
assert pin==catalog['commit'], 'Regenerate the arcade catalogue for this source pin.'
inventory=source.parent/'source-files.sha256'
if inventory.is_file():
    for line in inventory.read_text(encoding='utf-8').splitlines():
        expected,relative=line.split('  ',1)
        assert hashlib.sha256((source.parent/relative).read_bytes()).hexdigest()==expected, 'Vendor source changed: '+relative
# GENie and make otherwise exceed Windows command/path limits in this checkout.
drive=Path('R:/')
if not drive.exists():subprocess.run(['subst','R:',str(ROOT)],check=True)
assert os.path.samefile(ROOT,drive), 'R: is occupied by another location. Free that mapping or use an isolated build checkout.'
env=os.environ.copy();env['ANDROID_NDK_HOME']=ndk.as_posix()
env['PATH']='C:/Program Files/Git/usr/bin;C:/Program Files/Git/cmd;'+env['PATH']
clang_version=subprocess.check_output([str(ndk/'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'),'-dumpversion'],text=True).strip()
command=[str(ndk/'prebuilt/windows-x86_64/bin/make.exe'),'REGENIE=1','OSD=retro','TARGET=mame','SUBTARGET=retros',
    'CLANG_VERSION='+clang_version,
    'SOURCES='+','.join('src/mame/'+driver for driver in catalog['drivers']),
    'CONFIG=libretro','NOWERROR=1','IGNORE_GIT=1','NO_USE_MIDI=1','NO_USE_PORTAUDIO=1','USE_QTDEBUG=0','DONT_USE_NETWORK=1','NOASM=1',
    'GENIE=R:/artifacts/core-builds/retros-host-tools/genie.exe',
    'PYTHON_EXECUTABLE='+os.environ.get('RETROS_MAME_PYTHON','"'+sys.executable.replace('\\','/')+'"'),
    'LDFLAGS=-Wl,-z,max-page-size=16384','-j2','android-arm64']
subprocess.run(command,cwd=drive/'native/cores/mame/upstream',env=env,check=True)
output=source/'retros_libretro_android.dll'
assert output.read_bytes()[:4]==b'\x7fELF', 'Expected an Android ELF shared object.'
destination=ROOT/'artifacts/core-builds/mame/libretros_arcade.so';destination.parent.mkdir(parents=True,exist_ok=True)
subprocess.run([str(ndk/'toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe'),'--strip-unneeded','-o',str(destination),str(output)],check=True)
print('Built',destination,destination.stat().st_size,flush=True)
if args.output:
    packaged=args.output/'jniLibs/arm64-v8a'/destination.name;packaged.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(destination,packaged)
