"""Build the pinned ARM64 PPSSPP, Flycast and melonDS DS engines without network access."""
from pathlib import Path
import argparse, hashlib, json, os, shutil, subprocess, sys, zipfile

ROOT=Path(__file__).resolve().parents[1]
CORES={
    'ppsspp': ('ppsspp_libretro','libretros_psp.so',[
        'LIBRETRO=ON','HEADLESS=OFF','UNITTEST=OFF','ATLAS_TOOL=OFF','USING_GLES2=ON',
        'USE_DISCORD=OFF','USE_MINIUPNPC=OFF','USE_SYSTEM_LIBPNG=OFF','USE_CCACHE=OFF']),
    'flycast': ('flycast_libretro','libretros_dreamcast.so',[
        'LIBRETRO=ON','USE_GLES=ON','USE_VULKAN=OFF','USE_HOST_LIBZIP=OFF','USE_HOST_SDL=OFF',
        'USE_OPENMP=OFF','USE_BREAKPAD=OFF','USE_LUA=OFF','USE_DISCORD=OFF']),
    'melonds-ds': ('melondsds_libretro','libretros_nds.so',[
        'ENABLE_OPENGL=OFF','ENABLE_COMPUTE_RENDERER=OFF','ENABLE_JIT=ON','BUILD_TESTING=OFF','ENABLE_TESTING=OFF']),
    'play': ('play_libretro','libretros_ps2.so',['BUILD_PLAY=OFF','BUILD_TESTS=OFF','BUILD_LIBRETRO_CORE=ON','RETROS_PLAY_VERSION=0.30.0+1f27232'])
}

def run(*args): subprocess.run(list(map(str,args)),check=True)

def build(sdk,output,jobs,selected):
    windows=sys.platform=='win32'; suffix='.exe' if windows else ''
    local=ROOT/'local-tools/cmake-python/cmake/data/bin'/('cmake'+suffix)
    cmake=os.environ.get('RETROS_CORE_CMAKE') or (str(local) if local.is_file() else shutil.which('cmake'))
    if not cmake: raise RuntimeError('CMake 3.31.6 is required; set RETROS_CORE_CMAKE.')
    ndk=sdk/'ndk/28.2.13676358'; ninja=sdk/('cmake/3.22.1/bin/ninja'+suffix)
    if not ndk.is_dir() or not ninja.is_file(): raise RuntimeError('Android NDK r28c and SDK Ninja are required.')
    jni=output/'jniLibs/arm64-v8a';jni.mkdir(parents=True,exist_ok=True)
    host='windows-x86_64' if windows else ('darwin-x86_64' if sys.platform=='darwin' else 'linux-x86_64')
    for name in selected:
        base=ROOT/'native/cores'/name;target,library,flags=CORES[name]
        for line in (base/'source-files.sha256').read_text(encoding='utf-8').splitlines():
            expected,relative=line.split('  ',1)
            if hashlib.sha256((base/relative).read_bytes()).hexdigest()!=expected: raise RuntimeError('Vendor source changed: '+name+'/'+relative)
        builddir=ROOT/'artifacts/core-builds'/('retros-'+name+'-arm64')
        run(cmake,'-S',base/'upstream','-B',builddir,'-G','Ninja',
            '-DCMAKE_MAKE_PROGRAM='+str(ninja),'-DCMAKE_TOOLCHAIN_FILE='+str(ndk/'build/cmake/android.toolchain.cmake'),
            '-DANDROID_ABI=arm64-v8a','-DANDROID_PLATFORM=android-26','-DANDROID_STL=c++_static',
            '-DCMAKE_BUILD_TYPE=Release','-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384',
            '-DCMAKE_MODULE_LINKER_FLAGS=-Wl,-z,max-page-size=16384',
            '-DFETCHCONTENT_FULLY_DISCONNECTED=ON','-DFETCHCONTENT_UPDATES_DISCONNECTED=ON',
            *('-D'+flag for flag in flags))
        run(cmake,'--build',builddir,'--target',target,'--parallel',jobs)
        candidates=list(builddir.rglob('play_libretro_android.so' if name=='play' else library))
        if len(candidates)!=1: raise RuntimeError('Expected one built '+library+': '+str(candidates))
        destination=jni/library;shutil.copyfile(candidates[0],destination)
        run(ndk/'toolchains/llvm/prebuilt'/host/'bin'/('llvm-strip'+suffix),'--strip-unneeded',destination)
        print('Packaged',name,destination.stat().st_size,'bytes',flush=True)
        if name=='ppsspp': package_psp_assets(base,output/'assets')

def package_psp_assets(base,output):
    output.mkdir(parents=True,exist_ok=True)
    pin=json.loads((base/'provenance.json').read_text())['commit']
    assets=base/'upstream/assets'; inventory={}
    # Upstream redistributable core resources only, excluding UI art and unrelated languages.
    accepted=['compat.ini','compatvr.ini','knownfuncs.ini','ppge_atlas.zim','ppge_atlas.meta']
    files=[p for p in sorted(assets.rglob('*')) if p.is_file() and
        (p.relative_to(assets).as_posix() in accepted or p.relative_to(assets).parts[0] in {'flash0','shaders'})]
    assert files
    with zipfile.ZipFile(output/'ppsspp-system.zip','w',zipfile.ZIP_DEFLATED,compresslevel=6) as archive:
        for file in files:
            name='PPSSPP/'+file.relative_to(assets).as_posix();data=file.read_bytes();inventory[name]=hashlib.sha256(data).hexdigest()
            entry=zipfile.ZipInfo(name,(2026,11,26,0,0,0));entry.compress_type=zipfile.ZIP_DEFLATED;archive.writestr(entry,data)
    (output/'ppsspp-system-manifest.json').write_text(json.dumps({'commit':pin,'files':inventory},sort_keys=True),encoding='utf-8')

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--sdk',type=Path,required=True);parser.add_argument('--output',type=Path,required=True)
    parser.add_argument('--jobs',type=int,default=3,choices=range(1,33));parser.add_argument('--core',action='append',choices=CORES)
    args=parser.parse_args();build(args.sdk,args.output,args.jobs,args.core or list(CORES))
