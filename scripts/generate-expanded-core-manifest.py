"""Generate settings from the option contracts captured from the pinned ARM64 engines.

Run native/tests/catalog_probe.cpp on the built library. The checked-in catalog-options.json
is its public, game-independent output. Host limitations stay visible in the settings UI.
"""
from pathlib import Path
import json,re
ROOT=Path(__file__).resolve().parents[1]
SPECS={
    'ppsspp': ('PPSSPP','1.20.4+96a3b91','psp','libretros_psp.so',['iso','cso','chd','pbp','elf','prx'],['opengles3']),
    'flycast': ('Flycast','2026.11.26+12a7f18','dreamcast','libretros_dreamcast.so',['chd','cdi','cue','gdi','elf'],['opengles3']),
    'melonds-ds': ('melonDS DS','1.4.0+f394adb','nds','libretros_nds.so',['nds'],[]),
}
DEFAULTS={
    'ppsspp_backend':'opengl','ppsspp_cropto16x9':'disabled','ppsspp_texture_anisotropic_filtering':'4x',
    'reicast_hle_bios':'enabled','reicast_dcnet':'disabled','reicast_upnp':'disabled',
    'melonds_console_mode':'ds','melonds_sysfile_mode':'builtin','melonds_network_mode':'disabled',
    'melonds_mic_input':'blow','melonds_show_cursor':'timeout','melonds_screen_layout1':'left-right','melonds_screen_layout2':'top-bottom',
}
UNAVAILABLE={
    'ppsspp_backend':'This embedded build uses OpenGL ES. Vulkan and headless rendering are not connected to the host.',
    'ppsspp_mulitsample_level':'MSAA is Vulkan-only in this core; this embedded build uses OpenGL ES.',
    'ppsspp_texture_shader':'Texture shaders are Vulkan-only in this core; this embedded build uses OpenGL ES.',
    'ppsspp_enable_upnp':'UPnP is not compiled into this core.',
    'ppsspp_upnp_use_original_port':'UPnP is not compiled into this core.',
    'ppsspp_vr_mode':'The embedded host does not provide a VR display interface.',
    'melonds_console_mode':'This integration currently supports Nintendo DS. DSi needs a separate NAND, firmware and camera workflow.',
    'melonds_firmware_dsi_path':'DSi is outside this Nintendo DS integration.',
    'melonds_network_mode':'Emulated DS networking is disabled in this integration.',
    'melonds_direct_network_interface':'Direct network adapters are not exposed by this Android host.',
    'melonds_solar_sensor_host_sensor':'The host does not expose a light sensor to the core.',
    'melonds_opengl_filtering':'This Android build uses the threaded software renderer.',
}

def main():
    manifest=ROOT/'app/src/main/assets/core-manifest.json';data=json.loads(manifest.read_text(encoding='utf-8'))
    data['cores']=[c for c in data['cores'] if c['id'] not in SPECS]
    for name,(label,version,system,library,extensions,hardware) in SPECS.items():
        base=ROOT/'native/cores'/name;provenance=json.loads((base/'provenance.json').read_text())
        raw=json.loads((base/'catalog-options.json').read_text());options=[]
        for value in raw['options']:
            key=value['key'];default=DEFAULTS.get(key,value['default']);assert default in value['values'],(key,default)
            category=re.sub(r'[^A-Za-z0-9 &()/-]','',value['category'])[:48]
            restart=bool(re.search(r'cpu_core|psp_model|fast_memory|hle_bios|region|broadcast|cable_type|threaded_rendering|device_port|dc_32mb|console_mode|boot_mode|sysfile|firmware|jit_|sdcard|nand|network|wlan|ad_hoc|mac_address',key)) or key in {'ppsspp_backend','ppsspp_software_rendering','ppsspp_cheats','melonds_slot2_device','melonds_threaded_renderer'}
            # Honour upstream's contract as well as startup-only host choices. These two
            # PPSSPP options require a restart only on Vulkan, which this build does not use.
            if key not in {'ppsspp_cropto16x9','ppsspp_internal_resolution'}:
                restart=restart or 'restart' in (value['label']+' '+value['description']).lower()
            option=dict(key=key,label=value['label'][:160],type='choice',default=default,choices=value['values'],
                restartRequired=restart,group=category,description=value['description'][:4096])
            reason=UNAVAILABLE.get(key)
            if key.startswith('melonds_dsi_'):reason='DSi is outside this Nintendo DS integration.'
            if key.startswith(('reicast_device_port2','reicast_device_port3','reicast_device_port4','reicast_lightgun')):reason='This host currently assigns one gamepad. Light guns and additional controller ports are not connected.'
            if reason:option['unavailableReason']=reason
            if key=='melonds_firmware_nds_path':
                # The bare-core probe has no firmware. RetrOS installs the optional image at this relative system path.
                option.update(default='firmware.bin',choices=['firmware.bin','/notfound'])
            if key=='melonds_mic_input':
                option['choices']=[x for x in option['choices'] if x!='microphone']
                option['description']+=' RetrOS supports simulated blowing/noise using L3; live microphone capture is not available.'
            options.append(option)
        core=dict(id=name,displayName=label,version=version,commit=provenance['commit'],
            upstream=dict(name=provenance['upstream'].split('github.com/')[-1],url=provenance['upstream']),spdx=provenance['license'],
            distribution='bundled',abis=['arm64-v8a'],libraryName=library,softwareBackends=['software-xrgb8888'] if not hardware else [],
            systems=[system],contentExtensions=extensions,capabilities=['video','audio','input','analog-input','serialize','reset']+(['save-ram'] if system=='nds' else []),
            firmware={'ppsspp':[],'flycast':[dict(id='dc-boot',filename='dc_boot.bin',required=False,sizeBytes=2097152)],
                'melonds-ds':[dict(id='ds-arm7',filename='bios7.bin',required=False,sizeBytes=16384),
                dict(id='ds-arm9',filename='bios9.bin',required=False,sizeBytes=4096),dict(id='ds-firmware',filename='firmware.bin',required=False)]}[name],
            coreOptions=dict(schemaVersion=1,options=options),minimumHostVersion=1,rollback=dict(supported=False),recommended=True,testedDevices=[],
            contentScope={'psp':'PSP games and homebrew; HLE firmware and bundled replacement fonts. Memory Stick progress is stored automatically per game.',
                'dreamcast':'Dreamcast games and homebrew using HLE BIOS. VMU files persist automatically per game. Naomi, Atomiswave, light guns and multiplayer are not connected.',
                'nds':'Nintendo DS with replacement BIOS/firmware, software rendering, touchscreen, dual-screen layouts and simulated microphone. DSi and live microphone input are not connected.'}[system])
        if hardware:core['hardwareBackends']=hardware
        data['cores'].append(core)
        provenance['version']=version;(base/'provenance.json').write_text(json.dumps(provenance,indent=2)+'\n')
    dolphin=next(c for c in data['cores'] if c['id']=='dolphin');dolphin['systems']=['gamecube','wii']
    dolphin['contentScope']='GameCube and Wii discs. Wii Remote, Nunchuk, sideways Remote and Classic Controller profiles; touch/right-stick pointer and simulated shake/tilt. One player; physical Wii Remote passthrough and network services are not connected.'
    opts=dolphin['coreOptions']['options'];opts[:]=[o for o in opts if not o['key'].startswith('RetrOS.Wii.')]
    for option in opts:
        if option['key'] in {'Main.Core.WiiSDCard','Main.Core.WiiSDCardFilesize','Main.Core.WiiSDCardAllowWrites','Main.Core.WiimoteEnableSpeaker','Main.Core.OverrideBootIOS'}:option.pop('unavailableReason',None)
        elif 'outside this GameCube adapter' in option.get('unavailableReason',''):option['unavailableReason']='This peripheral, networking or external-device setting is not connected to the embedded host.'
    opts.extend([
        dict(key='RetrOS.Wii.Controller',label='Wii controller',type='choice',default='Auto',choices=['Auto','Nunchuk','Remote','Sideways','Classic'],group='Wii controls',restartRequired=False,
            description='Auto uses a sideways Remote for New Super Mario Bros. Wii and a Nunchuk otherwise. Right stick aims the pointer (tilt when sideways); L3 shakes, R3 recentres. L1/L2 are Nunchuk C/Z. Start + Select opens the RetrOS pause menu.'),
        dict(key='RetrOS.Wii.PointerSpeed',label='Pointer speed',type='decimal',default='1.0',minimum=.25,maximum=4.0,group='Wii controls',restartRequired=False,description='Right-stick cursor speed. Touching the game image also points and presses Wii Remote A.')])
    manifest.write_text(json.dumps(data,indent=2,ensure_ascii=False)+'\n',encoding='utf-8')

if __name__=='__main__':main()
