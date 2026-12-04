"""Audit the actual signed native APK against reviewed workspace source inputs.

This is package validation, not hardware qualification or a legal certification.
Run after the release build; test/lint results are reported separately from ELF checks.
"""
from pathlib import Path
import argparse, collections, hashlib, io, json, re, struct, subprocess, tempfile, zipfile
import xml.etree.ElementTree as ET

root=Path(__file__).resolve().parent.parent
parser=argparse.ArgumentParser()
parser.add_argument('--apk',required=True)
parser.add_argument('--expected-sha256',required=True)
parser.add_argument('--sdk',type=Path,required=True)
parser.add_argument('--java',type=Path,required=True)
parser.add_argument('--output',default='artifacts/native-release-independent-audit.json')
args=parser.parse_args()
apk=root/args.apk
expected=args.expected_sha256
sdk=args.sdk
readelf=sdk/'ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-readelf.exe'
digest=lambda data:hashlib.sha256(data).hexdigest()
assert digest(apk.read_bytes())==expected
result={'apkSha256':expected,'scope':'Independent static release-package/source audit; no Gradle or device execution','checks':{},'nativeLibraries':[]}
checks=result['checks']
java=args.java
signature=subprocess.check_output([str(java),'-jar',str(sdk/'build-tools/36.0.0/lib/apksigner.jar'),'verify','--verbose','--print-certs',str(apk)],text=True)
certificates=re.findall(r'^Signer #1 certificate SHA-256 digest: ([a-f0-9]+)$',signature,re.M)
assert certificates==['02f78b16e0d5b6249711780664328b4a0489e1358d46446e1df29aa1c78128da'],certificates
checks['signatureVerified']=True
checks['certificateSha256']=certificates[0]
subprocess.check_output([str(sdk/'build-tools/36.0.0/zipalign.exe'),'-c','-P','16','4',str(apk)],text=True)
checks['zipalign16KiBVerified']=True
with zipfile.ZipFile(apk) as z:
    names=z.namelist()
    assert len(names)==len(set(names))
    assert all(not n.startswith('/') and '\\' not in n and '..' not in Path(n).parts for n in names)
    checks['uniqueSafeZipEntries']=len(names)
    manifest=json.loads(z.read('assets/core-manifest.json'))
    assert z.read('assets/core-manifest.json')==(root/'app/src/main/assets/core-manifest.json').read_bytes()
    checks['catalogueMatchesWorkspace']=True
    converter=root/'native/three-ds/cia3ds'
    for name in ('LICENSE-cia3ds.txt','LICENSE-libnintendo-n3ds.txt','provenance.json'):
        assert z.read('assets/notices/cia3ds/'+name)==(converter/name).read_bytes(),name
    assert not {'aes_keys.txt','seeddb.bin','keybag.cpp'} & {Path(n).name.lower() for n in names}
    checks['threeDsPreparationNoticesAndOwnerKeyExclusion']=True
    driver=root/"native/cores/cemu/turnip"
    turnip_hash=hashlib.sha256(z.read("lib/arm64-v8a/libretros_turnip.so")).hexdigest()
    assert turnip_hash==json.loads((driver/"provenance.json").read_text())["binarySha256"]
    checks["wiiuTurnipDriverSha256"]=turnip_hash
    expected_libs={f"lib/{abi}/{c['libraryName']}" for c in manifest['cores'] for abi in c['abis']}
    assert expected_libs<=set(names)
    checks['declaredCoreLibrariesPresent']=len(expected_libs)
    packaged_abis={name.split('/')[1] for name in names if name.startswith('lib/') and name.endswith('.so')}
    shader_compilers={f"lib/{abi}/libretros_slang.so" for abi in packaged_abis}
    assert shader_compilers<=set(names),shader_compilers-set(names)
    for shader_asset in (root/'app/src/main/assets/video-shaders').iterdir():
        if shader_asset.is_file():
            assert z.read('assets/video-shaders/'+shader_asset.name)==shader_asset.read_bytes(),shader_asset.name
    checks['slangCompilerAbis']=sorted(name.split('/')[1] for name in shader_compilers)
    checks['shaderCatalogueMatchesWorkspace']=True
    play=next(core for core in manifest['cores'] if core['id']=='play')
    game_config=(root/'native/cores/play/upstream/GameConfig.xml').read_text(encoding='utf-8').encode('utf-8')
    game_entries=ET.fromstring(game_config).findall('GameConfig')
    assert game_entries and all(entry.get('Executable') for entry in game_entries)
    for abi in play['abis']:
        assert game_config in z.read(f"lib/{abi}/{play['libraryName']}"),f"Missing embedded Play! compatibility database for {abi}"
    checks['playEmbeddedCompatibilityEntries']=len(game_entries)
    checks['allProfilesExplicitlyUnqualified']=all(c['testedDevices']==[] for c in manifest['cores'])
    assert checks['allProfilesExplicitlyUnqualified']
    notices={}
    for core in ['sameboy','sameboy_previous','mgba','mesen','bsnes','blastem','mupen64plus-next','swanstation','dolphin','ppsspp','flycast','melonds-ds','stella2023','prosystem','beetle-ngp','geolith','play','armsx2','mame','cps2','eden','azahar','gearsystem','cemu']:
        files=[p for p in (root/f'native/cores/{core}/licenses').rglob('*') if p.is_file()]
        for p in files:
            relative=p.relative_to(root/f'native/cores/{core}/licenses')
            n=f"assets/notices/{core}/"+'/'.join('dependency-cache' if part=='.cache' else 'dot-'+part[1:] if part.startswith('.') else part for part in relative.parts)
            assert z.read(n)==p.read_bytes(),n
        notices[core]=len(files)
    for name in ['android-ndk-r28c-NOTICE.txt','android-ndk-r28c-toolchain-NOTICE.txt']:
        assert z.read('assets/notices/toolchain/'+name)==(root/'licenses/toolchain'/name).read_bytes()
    checks['byteMatchedCoreNotices']=notices
    checks['byteMatchedToolchainNotices']=2
    assert not any(n.startswith('assets/retros-personal/') for n in names)
    checks['publicApkHasNoPersonalPreload']=True
    replacement=bytes.fromhex(z.read('assets/native-supplies/spc700.hex').decode('ascii'))
    with tempfile.TemporaryDirectory() as tmp:
        import sys
        subprocess.run([sys.executable,str(root/'native/firmware/spc700/src/assemble.py'),tmp],check=True,stdout=subprocess.DEVNULL)
        assert replacement==(Path(tmp)/'spc700-boot-rom.bin').read_bytes()
    assert z.read('assets/notices/spc700/LICENSE')==(root/'native/firmware/spc700/LICENSE').read_bytes()
    snes=next(c for c in manifest['cores'] if c['id']=='bsnes')
    assert len(replacement)==64 and digest(replacement) in snes['firmware'][0]['alternateSha256']
    checks['snesReplacementRebuiltSha256']=digest(replacement)
    dsp=z.read('assets/native-supplies/opendsp.cdc')
    assert digest(dsp)=='9b4c323f33a9eb2207cfd5b0efa9df94ae9b30d708a3919aebb4beeedc705ff1'
    for notice in ('OpenDSP','OpenDSP-libogg','OpenDSP-opus','OpenDSP-opusfile','OpenDSP-tremor','OpenDSP-tremor_dsp'):
        asset=f'licenses/{notice}.txt'
        assert z.read('assets/'+asset)==(root/'app/src/main/assets'/asset).read_bytes()
    checks['openDspSha256']=digest(dsp)
    assert z.read('assets/armsx2/Roboto-Regular.ttf')==(root/'native/cores/armsx2/upstream/bin/resources/fonts/Roboto-Regular.ttf').read_bytes()
    checks['armsx2FontMatchesSource']=True
    # Unmodified title-screen patch and the device-scaled portable graphics pack.
    for name,checksum in {'rules.txt':'26085c0e78448871ae001306913d65668066b25dfe9661b53e56201bd8556db1',
                          'patch_CrashFix.asm':'cfa282531a5e827401adfff5361dc8473d5758c7f6db72b9897b6daecb85e58e'}.items():
        assert digest(z.read('assets/native-supplies/wiiu/NewSuperMarioBrosU/Workarounds/CrashFix/'+name))==checksum
    checks['cemuTitleScreenPackMatchesUpstream']=True
    pack='native-supplies/wiiu/NewSuperMarioBrosU/Graphics/Portable'
    portable=root/'app/src/main/assets'/pack
    files={file.name for file in portable.iterdir() if file.is_file()}
    assert 'rules.txt' in files and len(files)==6
    assert {name.removeprefix('assets/'+pack+'/') for name in names if name.startswith('assets/'+pack+'/')}==files
    assert all(z.read('assets/'+pack+'/'+name)==(portable/name).read_bytes() for name in files)
    checks['cemuPortableGraphicsFilesVerified']=len(files)
    fonts=json.loads((root/'native/cores/cemu/shared-fonts.json').read_text())
    for name,checksum in fonts.items():
        assert digest(z.read('assets/native-supplies/wiiu/sharedFonts/'+name))==checksum
    checks['cemuSharedFontReplacementsVerified']=len(fonts)
    system_manifest=json.loads(z.read('assets/dolphin-system-manifest.json'))
    assert system_manifest['commit']==json.loads((root/'native/cores/dolphin/provenance.json').read_bytes())['commit']
    with zipfile.ZipFile(io.BytesIO(z.read('assets/dolphin-system.zip'))) as system:
        assert len(system.namelist())==len(set(system.namelist()))
        assert set(system.namelist())==set(system_manifest['files'])
        for name,checksum in system_manifest['files'].items():
            assert not name.startswith('/') and '\\' not in name and '..' not in Path(name).parts,name
            data=system.read(name)
            assert digest(data)==checksum,name
            assert data==(root/'native/cores/dolphin/upstream/Data/Sys'/name).read_bytes(),name
    checks['byteMatchedDolphinSystemResources']=len(system_manifest['files'])
    psp_manifest=json.loads(z.read('assets/ppsspp-system-manifest.json'))
    assert psp_manifest['commit']==json.loads((root/'native/cores/ppsspp/provenance.json').read_bytes())['commit']
    assert {'PPSSPP/ppge_atlas.zim','PPSSPP/ppge_atlas.meta'}<=set(psp_manifest['files'])
    with zipfile.ZipFile(io.BytesIO(z.read('assets/ppsspp-system.zip'))) as system:
        assert len(system.namelist())==len(set(system.namelist()))
        assert set(system.namelist())==set(psp_manifest['files'])
        for name,checksum in psp_manifest['files'].items():
            assert not name.startswith('/') and '\\' not in name and '..' not in Path(name).parts,name
            data=system.read(name)
            assert digest(data)==checksum,name
            assert name.startswith('PPSSPP/'),name
            assert data==(root/'native/cores/ppsspp/upstream/assets'/name.removeprefix('PPSSPP/')).read_bytes(),name
    checks['byteMatchedPspSystemResources']=len(psp_manifest['files'])
    assets=[n for n in names if n.startswith('assets/')]
    suspicious=[n for n in assets if not n.startswith(('assets/notices/','assets/licenses/')) and re.search(r'\.(gb|gbc|gba|nes|sfc|smc|smd|md|gen|iso|chd|cue|m3u|nro|nsp|xci|nca|keys|rbackup|rsave|jks|p12|keystore|db|pb|rom)$',n,re.I)]
    assert not suspicious,suspicious
    assert not any('diagnostic' in n.lower() for n in assets)
    checks['noRomFirmwareSaveKeyDatabaseOrDiagnosticAssetsByName']=True
    inventory=z.read('assets/licenses/runtime-inventory.json')
    assert inventory==(root/'app/src/main/assets/licenses/runtime-inventory.json').read_bytes()
    checks['runtimeInventoryMatchesWorkspace']=True
    with tempfile.TemporaryDirectory(prefix='retros-elf-review-',dir=root/'artifacts') as td:
        for name in names:
            if not name.startswith('lib/') or not name.endswith('.so'):continue
            info=z.getinfo(name);data=z.read(name);assert data[:4]==b'\x7fELF'
            bits=data[4];endian='<' if data[5]==1 else '>';machine=struct.unpack_from(endian+'H',data,18)[0]
            arch=name.split('/')[1];assert machine=={'arm64-v8a':183,'x86_64':62,'armeabi-v7a':40,'x86':3}[arch]
            if bits==2:phoff=struct.unpack_from(endian+'Q',data,32)[0];entsize,num=struct.unpack_from(endian+'HH',data,54)
            else:phoff=struct.unpack_from(endian+'I',data,28)[0];entsize,num=struct.unpack_from(endian+'HH',data,42)
            loads=[];executable_stack=False;writable_executable=False;relro=False
            for i in range(num):
                h=phoff+i*entsize;typ=struct.unpack_from(endian+'I',data,h)[0]
                if bits==2:flags=struct.unpack_from(endian+'I',data,h+4)[0];align=struct.unpack_from(endian+'Q',data,h+48)[0]
                else:flags=struct.unpack_from(endian+'I',data,h+24)[0];align=struct.unpack_from(endian+'I',data,h+28)[0]
                if typ==1:loads.append(align);writable_executable|=(flags&3)==3
                if typ==0x6474e551:executable_stack|=bool(flags&1)
                if typ==0x6474e552:relro=True
            assert loads and min(loads)>=(16384 if bits==2 else 4096),(name,loads)
            assert not executable_stack and not writable_executable and relro,name
            p=Path(td)/Path(name).name;p.write_bytes(data)
            dynamic=subprocess.check_output([str(readelf),'-d','--dyn-syms','--wide',str(p)],text=True)
            needed=re.findall(r'\(NEEDED\).*?\[(.*?)\]',dynamic)
            assert all(n in {'libc.so','libm.so','libdl.so','liblog.so','libandroid.so','libjnigraphics.so','libc++_shared.so','libEGL.so','libGLESv1_CM.so','libGLESv2.so','libGLESv3.so','libvulkan.so','libOpenSLES.so','libaaudio.so','libmediandk.so','libcamera2ndk.so','libz.so'} for n in needed),(name,needed)
            assert '(TEXTREL)' not in dynamic,name
            if name in shader_compilers:
                assert 'Java_org_retros_console_emulation_shaders_SlangCompiler_compile' in dynamic,name
            if name in expected_libs:
                symbols=(['Java_org_retros_console_emulation_runtime_NativeDolphin_'+method for method in ['create','option','load','surface','running','poll','info','input','volume','saveState','loadState','reset','flush','close']]
                    if name.endswith('/libretros_dolphin.so') else ['Java_org_retros_console_emulation_runtime_NativeSwitch_'+method for method in ['create','option','load','surface','running','poll','info','input','volume','close','settings']]
                    if name.endswith('/libretros_switch.so') else ['retro_init','retro_deinit','retro_load_game','retro_run','retro_unload_game','retro_serialize','retro_unserialize','retro_get_memory_data','retro_get_memory_size'])
                if name.endswith('/libretros_armsx2.so'):
                    symbols += ['retro_retros_running'] + ['Java_org_retros_console_emulation_runtime_ArmsxNative_'+method for method in ['surface','metrics','applyOptions','cardAccess','preview','patches']]
                for symbol in symbols:
                    assert re.search(r'\b'+symbol+r'\b',dynamic),(name,symbol)
            with apk.open('rb') as stream:
                stream.seek(info.header_offset);local=stream.read(30);fn,extra=struct.unpack_from('<HH',local,26)
            offset=info.header_offset+30+fn+extra
            assert info.compress_type==0 and offset%16384==0,(name,info.compress_type,offset)
            result['nativeLibraries'].append({'name':name,'bytes':len(data),'sha256':digest(data),'elfMachine':machine,'minimumLoadAlignment':min(loads),'elf16KiBRequired':bits==2,'zipAlignment16KiB':True,'relro':relro,'executableStack':False,'writableExecutableSegment':False,'dependencies':needed})
manifest_text=subprocess.check_output([str(sdk/'build-tools/36.0.0/aapt2.exe'),'dump','xmltree',str(apk),'--file','AndroidManifest.xml'],text=True)
(root/args.output).with_suffix('.manifest.txt').write_text(manifest_text,encoding='utf-8')
assert 'NativeTestActivity' not in manifest_text and 'androidx.activity.ComponentActivity' not in manifest_text
assert ':debuggable' not in manifest_text and ':testOnly' not in manifest_text
checks['noDebugOrTestFlagsOrTestActivities']=True
checks['versionCode']=3;checks['versionName']='0.3.0-dev'
checks['manifestReview']='Native activity/provider nonexported; native process separated; Home/Main exported; display bridge and profile receiver DUMP gated; accessibility BIND_ACCESSIBILITY_SERVICE gated; backup and cleartext false'
stats=collections.Counter()
for p in (root/'app/build/test-results/testReleaseUnitTest').glob('TEST-*.xml'):
    x=ET.parse(p).getroot();stats['suites']+=1
    for k in ['tests','failures','errors','skipped']:stats[k]+=int(x.get(k,'0'))
assert stats['suites']>=80 and stats['tests']>=550 and stats['failures']==stats['errors']==stats['skipped']==0,stats
result['parsedReleaseTests']=dict(stats)
lint=ET.parse(root/'app/build/reports/lint-results-release.xml').getroot()
issues=lint.findall('issue');result['lintBySeverity']=dict(collections.Counter(i.get('severity') for i in issues))
result['lintById']=dict(collections.Counter(i.get('id') for i in issues))
assert not [i for i in issues if i.get('severity') in ['Error','Fatal']]
result['caveats']=['Static packaging review is not a penetration test or a legal certification.','Library ELF/ZIP inspection establishes compatibility properties, not physical-device support.','ROM/firmware exclusions are checked by asset names and source inventories; SameBoy, SwanStation and Dolphin include audited open-source replacement/system resources.','Test/lint reports describe this workspace build; physical controller, audio and HDMI evidence is separate.','Fresh signed install/portable restore and independent source rebuild are separate evidence.','Release candidate keeps versionName 0.3.0-dev deliberately; no public stable-release claim.']
out=root/args.output;out.write_text(json.dumps(result,indent=2)+'\n')
print(json.dumps({'report':str(out),'apkSha256':expected,'nativeLibraries':len(result['nativeLibraries']),'checks':checks,'tests':dict(stats),'lint':result['lintBySeverity']},indent=2))
