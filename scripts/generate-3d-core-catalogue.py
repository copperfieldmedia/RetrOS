"""Export the actual compiled N64/PS1 option tables and create reviewed descriptors."""
from pathlib import Path
import argparse,importlib.util,json,subprocess

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('existing',ROOT/'scripts/generate-native-options.py')
existing=importlib.util.module_from_spec(spec);spec.loader.exec_module(existing)

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--device',required=True);args=parser.parse_args()
    sdk=Path.home()/'AppData/Local/Android/Sdk';adb=sdk/'platform-tools/adb.exe'
    run=existing.run
    assert run([adb,'-s',args.device,'shell','getprop','ro.product.model']).strip()=='CPH2025'
    compiler=sdk/'ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'
    output=ROOT/'artifacts/research/native-options';output.mkdir(parents=True,exist_ok=True)
    manifest_file=ROOT/'app/src/main/assets/core-manifest.json';manifest=json.loads(manifest_file.read_text())
    for name,header,system,library in [
        ('mupen64plus-next','libretro/libretro_core_options.h','n64','libretros_n64.so'),
        ('swanstation','src/libretro/libretro_core_options.h','psx','libretros_ps1.so')]:
        core_dir=ROOT/'native/cores'/name;upstream=core_dir/'upstream'
        source=output/(name+'.c');binary=output/(name+'-options')
        preamble='#include <libretro.h>\nstatic retro_environment_t g_retro_environment_callback;\n' if name=='swanstation' else ''
        source.write_text(preamble+existing.CODE.replace('HEADER',(upstream/header).as_posix()),encoding='utf-8')
        includes=[upstream/'custom',upstream/'mupen64plus-core/src',upstream/'libretro-common/include',ROOT/'native/cores/mupen64plus-next/upstream/libretro-common/include']
        command=[compiler,'--target=aarch64-linux-android26','-O2','-D__LIBRETRO__','-DHAVE_OPENGLES','-DHAVE_OPENGLES3','-DGLES3']
        if name=='mupen64plus-next':command.append('-DDYNAREC')
        for inc in includes:command+=['-I',inc]
        try:run(command+[source,'-o',binary])
        except subprocess.CalledProcessError as failure:raise RuntimeError(failure.stderr) from failure
        remote='/data/local/tmp/retros-options-export'
        run([adb,'-s',args.device,'push',binary,remote]);run([adb,'-s',args.device,'shell','chmod','700',remote])
        raw=json.loads(run([adb,'-s',args.device,'shell',remote]))
        (output/(name+'.json')).write_text(json.dumps(raw,indent=2),encoding='utf-8')
        options=[]
        for row in raw:
            item=dict(key=row['key'],label=row['label'],type='choice',default=row['default'],choices=list(dict.fromkeys(row['choices'])),
                description=row['help'][:4096],group={'gliden64':'Graphics','input':'Controls','console':'Console','enhancement':'Enhancements','display':'Display','port':'Controllers & cards','advanced':'Advanced','compatibility':'Compatibility','audio':'Audio'}.get(row['group'],row['group'].replace('_',' ').title() or 'System'),
                restartRequired=True)
            # Audited against update_variables/update_controllers and SwanStation's
            # UpdateSettings/CheckForSettingsChanges at the pinned revisions.
            key=item['key']
            if name=='mupen64plus-next':
                if key.endswith(('-pak1','-astick-deadzone','-astick-sensitivity','-alt-map')):item['restartRequired']=False
                if key.endswith('-rdp-plugin'):item['choices']=['gliden64'];item['default']='gliden64';item['description']+=' This build includes GLideN64.'
                if key.endswith('-cpucore'):item['default']='cached_interpreter';item['restartRequired']=True
                if key.endswith('-rsp-plugin'):item['choices']=['hle'];item['default']='hle';item['description']+=' This build includes HLE RSP.'
                if key.endswith('-alt-map'):item['default']='False'
                if key.endswith('-pak1'):
                    item['choices']=['none','memory'];item['default']='memory'
                    item['description']+=' RetrOS supports no accessory or the memory pak. Rumble and Transfer Pak are not connected by this host.'
                if key.endswith(('-pak2','-pak3','-pak4')):item['unavailableReason']='Additional player ports are not connected by this host yet.'
                if key.endswith('-ThreadedRenderer'):item['choices']=['False'];item['default']='False';item['unavailableReason']='The GPU context is owned by the RetrOS emulation thread.'
            else:
                item['restartRequired']='restart' in (row['label']+' '+row['help']).lower() or key.startswith('swanstation_BIOS_') or key in {'swanstation_GPU_Renderer','swanstation_Console_Region'}
                if key=='swanstation_GPU_Renderer':
                    item['choices']=['OpenGL','Software'];item['default']='OpenGL';item['description']+=' RetrOS currently provides OpenGL ES and software rendering; Vulkan needs a separate host interface.'
                if key=='swanstation_GPU_ResolutionScale':
                    item['default']='2';item['choices']=[v for v in item['choices'] if v in ('1','2','3','4')];item['description']+=' RetrOS supports 1x–4x within its 4096-pixel GPU target limit.'
                if key=='swanstation_Controller_EnableRumble':item['default']='false';item['unavailableReason']='Controller vibration is not connected by this host yet.'
                if key.startswith(('swanstation_Controller2_','swanstation_Controller3_','swanstation_Controller4_','swanstation_Controller5_','swanstation_Controller6_','swanstation_Controller7_','swanstation_Controller8_')) or 'Multitap' in key:
                    item['unavailableReason']='Additional player ports are not connected by this host yet.'
                if key=='swanstation_MemoryCards_Card1Type':
                    item['choices']=['Libretro'];item['default']='Libretro';item['description']+=' RetrOS owns the primary memory card and its verified backups.'
                if key=='swanstation_MemoryCards_Card2Type':
                    item['choices']=['None'];item['default']='None';item['unavailableReason']='Only the primary memory card is managed by this host.'
            assert item['default'] in item['choices'],(name,key,item['default'],item['choices'])
            options.append(item)
        if name=='swanstation':options.append(dict(key='retros_controller_device',label='Controller type',group='Controllers & cards',description='Select the emulated controller. Your physical controller profile stays the same.',type='choice',default='DualShock',choices=['Digital','DualShock','Analog Joystick'],restartRequired=False))
        provenance=json.loads((core_dir/'provenance.json').read_text())
        descriptor=dict(id=name,displayName='Mupen64Plus-Next' if system=='n64' else 'SwanStation',version=provenance['version'],commit=provenance['commit'],upstream=dict(name=name,url=provenance['upstream']),spdx=provenance['license'],distribution='bundled',abis=['arm64-v8a'],libraryName=library,
            softwareBackends=[] if system=='n64' else ['software-xrgb8888'],hardwareBackends=['opengles3'],systems=[system],contentExtensions=['n64','v64','z64'] if system=='n64' else ['cue','chd','pbp','bin','img','iso','exe'],
            capabilities=['video','audio','input','analog-input','save-ram','serialize','reset'],firmware=[],coreOptions=dict(schemaVersion=1,options=options),minimumHostVersion=2,rollback=dict(supported=False),recommended=True,testedDevices=[],
            contentScope='Nintendo 64 cartridges, GLideN64/HLE, one player.' if system=='n64' else 'PlayStation discs and homebrew. OpenBIOS fallback; optional user-supplied console BIOS. One player.')
        if system=='psx':descriptor['firmware']=[dict(id='ps1-'+region,filename=filename,required=False,sizeBytes=524288) for region,filename in [('j','scph5500.bin'),('u','scph5501.bin'),('e','scph5502.bin')]]
        manifest['cores']=[c for c in manifest['cores'] if c['id']!=name]+[descriptor]
        print(name,len(options),'options')
    manifest_file.write_text(json.dumps(manifest,indent=2,ensure_ascii=False)+'\n',encoding='utf-8')

if __name__=='__main__':main()
