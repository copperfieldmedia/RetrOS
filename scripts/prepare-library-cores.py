"""Record source provenance/notices and generate the new native-core catalogue entries.

Provisioning only; ordinary builds verify these checked-in inventories without network access.
"""
from pathlib import Path
import argparse,hashlib,importlib.util,json,os,re,subprocess

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('source_package',ROOT/'scripts/package-corresponding-source.py')
package=importlib.util.module_from_spec(spec);spec.loader.exec_module(package)
SPECS={
 'stella2023':('Stella 2023','7.0.0-pre+ba52c43','atari2600','libretros_atari2600.so',['a26','bin'],['software-xrgb8888']),
 'prosystem':('ProSystem','1.3.0+8a88014','atari7800','libretros_atari7800.so',['a78','bin'],['software-rgb565','software-xrgb8888']),
 'beetle-ngp':('Beetle NeoPop','1.29.0+a50d5ac','ngp','libretros_ngp.so',['ngp','ngc','ngpc','npc'],['software-rgb565']),
 'geolith':('Geolith','0.5.0+f91bfde.retros1','neogeo','libretros_neogeo.so',['neo'],['software-xrgb8888']),
 'play':('Play!','0.30.0+1f27232.retros2','ps2','libretros_ps2.so',['elf','iso','cso','isz','cue','chd'],[]),
 'mame':('MAME','0.289+5f5a077','arcade','libretros_arcade.so',['zip','7z'],['software-xrgb8888']),
}

def git(directory,*args):return subprocess.check_output(['git','-C',str(directory),*args],text=True,encoding='utf-8').strip()
def archive_hash(directory,pin):
    digest=hashlib.sha256()
    process=subprocess.Popen(['git','-C',str(directory),'archive','--format=tar',pin],stdout=subprocess.PIPE)
    while chunk:=process.stdout.read(1024*1024):digest.update(chunk)
    if process.wait()!=0:raise RuntimeError('git archive failed')
    return digest.hexdigest()

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--core',action='append',choices=SPECS);args=parser.parse_args()
    chosen=args.core or list(SPECS)
    manifest=ROOT/'app/src/main/assets/core-manifest.json';data=json.loads(manifest.read_text(encoding='utf-8'))
    data['cores']=[c for c in data['cores'] if c['id'] not in chosen]
    for name,(label,version,system,library,extensions,software) in SPECS.items():
        if name not in chosen:continue
        base=ROOT/'native/cores'/name;upstream=base/'upstream';pin=git(upstream,'rev-parse','HEAD')
        path=base/'provenance.json'
        provenance=json.loads(path.read_text()) if path.exists() else dict(schemaVersion=1,id=name,commit=pin,
            upstream='https://github.com/jpd002/Play-',license='BSD-2-Clause',auditedDate='2026-11-26')
        if provenance['commit']!=pin:raise RuntimeError('Unexpected source pin: '+name)
        print(name,'hashing pinned source archive',flush=True)
        provenance.update(version=version,sourceArchive=dict(method='git archive --format=tar '+pin,sha256=archive_hash(upstream,pin)))
        provenance['submodules']=[]
        for line in git(upstream,'submodule','status','--recursive').splitlines():
            pieces=line.strip().split();commit=pieces[0];relative=pieces[1]
            if not re.fullmatch('[a-f0-9]{40}',commit):raise RuntimeError('Unpinned submodule: '+line)
            provenance['submodules'].append(dict(path=relative,commit=commit,archiveSha256=archive_hash(upstream/relative,commit)))
        # zlib's out-of-tree configure renames zconf.h inside the libchdr checkout.
        # A "-dirty" gitlink is not a patch and cannot be applied to the pinned source.
        patch=git(upstream,'diff','--ignore-submodules=dirty','--binary','HEAD')
        if patch:
            (base/'retros.patch').write_text(patch+'\n',encoding='utf-8')
            provenance['patches']=['retros.patch']
        print(name,'inventorying source inputs',flush=True)
        paths=[]
        for current,directories,files in os.walk(upstream):
            directories[:]=[d for d in directories if d.lower() not in package.DENIED_PARTS and not (name=='mame' and d=='generated')]
            paths.extend(p for filename in files if (p:=Path(current)/filename).is_file() and package.allowed_source(p.relative_to(ROOT).as_posix()))
        paths.sort()
        (base/'source-files.sha256').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.relative_to(base).as_posix()+'\n' for p in paths),encoding='utf-8')
        notices=base/'licenses';notices.mkdir(exist_ok=True)
        for file in paths:
            if re.match(r'(?i)^(license|licence|copying|copyright|notice)(?:[._-]|$)',file.name):
                destination=notices/file.relative_to(upstream);destination.parent.mkdir(parents=True,exist_ok=True);destination.write_bytes(file.read_bytes())
        (base/'licenses.sha256').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.relative_to(base).as_posix()+'\n' for p in sorted(notices.rglob('*')) if p.is_file()),encoding='utf-8')
        provenance['build']='Android NDK r28c, ARM64, API 26, 16 KiB ELF alignment; see scripts/build-expanded-cores.py or CMakeLists.txt.'
        if name=='mame':provenance['build']='Android NDK r28c, ARM64, API 24, 16 KiB ELF alignment; scripts/build-arcade-core.py; drivers from app/src/main/assets/arcade-catalog.json.'
        path.write_text(json.dumps(provenance,indent=2)+'\n',encoding='utf-8')
        raw=json.loads((base/'catalog-options.json').read_text());options=[]
        for value in raw['options']:
            key=value['key'];group=value['category']
            if not group:group='Controls' if re.search('paddle|lightgun',key) else 'Audio' if 'stereo' in key else 'Picture'
            option=dict(key=key,label=value['label'],type='choice',default=value['default'],choices=value['values'],
                description=value['description'][:4096],group=group,restartRequired='restart' in (value['label']+value['description']).lower())
            if key=='stella_console':option['restartRequired']=True
            if name=='play':
                if key=='play_res_multi':option['description']='Internal rendering resolution. Keep 1x for the best performance; higher values increase GPU work.'
                if key=='play_bilinear_filtering':option['description']='Force smooth texture filtering. Leave off to preserve the game’s own filtering.'
                if key=='play_presentation_mode':option['description']='Core image fit. RetrOS controls the final display aspect ratio and fullscreen layout.'
                if key=='play_widescreen':
                    option.update(group='System',restartRequired=True,description='Report a 16:9 PS2 screen and present a widescreen image. The game must support this setting; it is not a widescreen patch.')
                if key=='play_system_language':
                    option.update(group='System',restartRequired=True,description='PS2 system language reported to games. Available translations depend on the game.')
                if key=='play_audio_blocks':
                    option.update(group='Audio',description='SPU blocks per audio batch. 22 is about 22 ms; smaller batches reduce batching latency. This does not make a slow game run faster.')
                if key=='play_ee_clock':
                    option.update(group='Performance',restartRequired=True,description='Game preset uses a 50% emulated CPU clock for GTA III (USA) and original 100% timing for other discs. You can select a fixed clock for this game.')
                if key=='play_blending':
                    option.update(group='Picture',restartRequired=True,description='Game preset selects Basic for GTA III (USA) and Accurate elsewhere. Basic favours speed and can change shadows or transparency. Accurate uses GPU framebuffer fetch where supported.')
            if key=='stella_palette':option['choices']=['standard','z26'];option['description']='Built-in palettes. Custom palette-file import is not connected.'
            if key in {'stella_lightgun_crosshair','stella_paddle_mouse_sensitivity'}:option['unavailableReason']='Mouse/lightgun devices are not connected to this host.'
            if key=='geolith_system_type':option['default']='mvs'
            if key=='geolith_aspect':option['default']='4:3'
            if key.startswith('geolith_cd_'):option['unavailableReason']='This integration supports Neo Geo cartridges in .neo format. Neo Geo CD is not connected.'
            if key=='geolith_4player':option['unavailableReason']='This host currently assigns one controller port.'
            if name=='mame':
                option['restartRequired']=True
                if key=='mame_rotation_mode':option['default']='internal';option['choices'].remove('libretro');option['description']='Rotate inside MAME so vertical arcade games display correctly. Tate modes are for physically rotated screens.'
                if key=='mame_mouse_enable':option['default']='disabled'
                if key in {'mame_mouse_enable','mame_lightgun_mode','mame_lightgun_offscreen_mode'}:option['unavailableReason']='Mouse and lightgun devices are not connected to this host.'
                if key in {'mame_mame_paths_enable','mame_read_config','mame_write_config'}:option['unavailableReason']='RetrOS manages private game paths and settings profiles.'
                if key in {'mame_softlists_enable','mame_softlists_auto_media','mame_media_type','mame_boot_to_bios','mame_boot_to_osd','mame_autoloadfastforward'}:option['unavailableReason']='This build launches the included arcade ZIP sets directly. Computer/media software lists and CD systems are not included.'
                if key in {'mame_auto_save','mame_saves'}:option['unavailableReason']='Use the RetrOS state manager. MAME NVRAM is kept separately.'
                if key=='mame_buttons_profiles':option['unavailableReason']='RetrOS uses the standard MAME button order with its saved controller profiles and matching touch layout.'
            options.append(option)
        scope={
            'atari2600':'Atari 2600 cartridges. Joystick, console Select/Reset and gamepad paddle input; mouse/lightgun devices are not connected.',
            'atari7800':'Atari 7800 cartridges. Two-button controller, console Select/Pause/Reset and dual-stick mapping.',
            'ngp':'Neo Geo Pocket and Pocket Color cartridges. Built-in replacement firmware; Option is mapped to Start.',
            'neogeo':'Neo Geo cartridges in .neo format. Supply your own neogeo.zip for MVS/Universe BIOS or aes.zip for AES. Arcade ZIP sets use MAME instead. Neo Geo CD is not connected.',
            'ps2':'PlayStation 2 discs and ELF homebrew with Play! HLE firmware. Compatibility and performance vary by game. Uses OpenGL ES 3.2; memory cards remain in private per-game storage.',
            'arcade':'Selected classic arcade, CPS-1/2/3 and Neo Geo MVS ZIP sets. Use original set names and matching parent/BIOS ZIPs in the same folder. CHD sets and software lists are not connected. See the bundled arcade catalogue for exact drivers; not all MAME systems are included.'}[system]
        core=dict(id=name,displayName=label,version=version,commit=pin,upstream=dict(name=provenance['upstream'].split('github.com/')[-1],url=provenance['upstream']),
            spdx=provenance['license'],distribution='bundled',abis=['arm64-v8a'],libraryName=library,softwareBackends=software,
            systems=[system],contentExtensions=extensions,capabilities=['video','audio','input','analog-input','serialize','reset','save-ram'],
            firmware={'geolith':[dict(id='neogeo-mvs',filename='neogeo.zip',required=False),dict(id='neogeo-aes',filename='aes.zip',required=False)],
                'prosystem':[dict(id='atari7800-ntsc',filename='7800 BIOS (U).rom',required=False,sizeBytes=4096),
                dict(id='atari7800-pal',filename='7800 BIOS (E).rom',required=False,sizeBytes=16384)]}.get(name,[]),
            coreOptions=dict(schemaVersion=1,options=options),minimumHostVersion=1,rollback=dict(supported=False),recommended=True,testedDevices=[],contentScope=scope)
        if name=='play':core['hardwareBackends']=['opengles3'];core['capabilities'].remove('save-ram')
        if name=='mame':core['systems']=['arcade','neogeo'];core['capabilities'].remove('save-ram');core['firmware']=[dict(id='neogeo-mvs',filename='neogeo.zip',required=False)]
        data['cores'].append(core)
        print(name,len(paths),'source inputs;',len(options),'core options',flush=True)
    manifest.write_text(json.dumps(data,indent=2,ensure_ascii=False)+'\n',encoding='utf-8')

if __name__=='__main__':main()
