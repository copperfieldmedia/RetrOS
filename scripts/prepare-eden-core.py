"""Generate the embedded Switch catalogue and audit its exact source/dependency inputs."""
from pathlib import Path
import hashlib,importlib.util,json,os,re,subprocess
ROOT=Path(__file__).resolve().parents[1];BASE=ROOT/'native/cores/eden';UP=BASE/'upstream'
PIN='1cd2ecd562c5679c3220129259b64d3f38b862cf'
spec=importlib.util.spec_from_file_location('source_package',ROOT/'scripts/package-corresponding-source.py');package=importlib.util.module_from_spec(spec);spec.loader.exec_module(package)
def git(*args):return subprocess.check_output(['git','-C',str(UP),*args],text=True,encoding='utf-8').strip()
def label(key):
 text=re.sub(r'[_-]+',' ',key).strip().capitalize()
 for word in ['cpu','gpu','rtc','nce','vram','astc','fsr','nvdec','jit','fps','spv','gdb']:
  text=re.sub(r'\b'+word+r'\b',word.upper(),text,flags=re.I)
 return text
def main():
 assert git('rev-parse','HEAD')==PIN
 raw=json.loads((BASE/'catalog-options.json').read_text(encoding='utf-8-sig'));options=[]
 for value in raw:
  key=value['key'];group={'Renderer':'Picture','Cpu':'CPU','Data Storage':'Storage','LibraryApplet':'System applets','WebService':'Online'}.get(value['group'],value['group'])
  option=dict(key=key,label=label(key),default=value['default'],group=group,restartRequired=not value['runtime'],description='Pinned Eden core setting. '+('Applied during play.' if value['runtime'] else 'Takes effect after restarting the game.'))
  if value['enum']:
   option.update(type='choice',choices=[c['value'] for c in value['choices']],choiceLabels={c['value']:label(c['label']) for c in value['choices']})
  elif value['type']=='bool':option['type']='boolean'
  elif value['integer'] or value['float']:
   low=float(value['minimum']);high=float(value['maximum'])
   if low>=-1e9 and high<=4294967295:
    option.update(type='integer' if value['integer'] else 'decimal',minimum=low,maximum=high)
   else:
    option.update(type='text',unavailableReason='This internal 64-bit/core value is not editable in the current host.')
  else:option.update(type='text',maxLength=4096)
  if value['group'] in {'Controls','Network','WebService','Debugging','Data Storage'}:
   option['unavailableReason']={'Controls':'Use RetrOS controller profiles, touch controls and pause settings. This standalone Eden input setting is not connected.',
    'Network':'Switch local/network play is not connected to this host.','WebService':'Eden online services are not included.',
    'Debugging':'Standalone developer/debug-server controls are not enabled in this build.','Data Storage':'RetrOS manages game sources, private system files and in-game saves.'}[value['group']]
  if key.startswith(('console_','builtin_','modern_','handheld_console')) or value['group']=='LibraryApplet':
   option['unavailableReason']='RetrOS provides the console interface. Standalone Eden shell and applet controls are not connected.'
  if key in {'backend','output_engine','fullscreen_mode'}:
   option['unavailableReason']='This integration uses Vulkan, Cubeb audio and the RetrOS display manager.'
  if key.startswith(('frame_gen_','reshade_')):option['unavailableReason']='Optional frame-generation and ReShade components are not included.'
  if key=='backend':option['default']='1'
  if key=='output_engine':option['default']='1'
  if key.endswith('_applet_mode'):option['default']='0'
  options.append(option)
 core=dict(id='eden',displayName='Eden',version='0.2.0-dev+1cd2ecd.retros1',commit=PIN,
  upstream=dict(name='Eden emulator',url='https://git.eden-emu.dev/eden-emu/eden'),spdx='GPL-3.0-or-later',distribution='bundled',abis=['arm64-v8a'],libraryName='libretros_switch.so',
  softwareBackends=[],hardwareBackends=['vulkan'],systems=['switch'],contentExtensions=['nro','nsp','xci'],capabilities=['video','audio','input','analog-input'],
  firmware=[dict(id='switch-prod-keys',filename='prod.keys',required=False),dict(id='switch-title-keys',filename='title.keys',required=False)],
  coreOptions=dict(schemaVersion=1,options=options),minimumHostVersion=2,minimumAndroidApi=30,rollback=dict(supported=False),recommended=True,testedDevices=[],
  contentScope="Experimental Switch engine for ARM64 Android 11+ with Vulkan. Homebrew NRO and compatible user-provided NSP/XCI; supply your own required keys/system files. Uses in-game saves; Eden has no save states. Networking, extra applets and multi-program handoffs are not connected.")
 manifest=ROOT/'app/src/main/assets/core-manifest.json';data=json.loads(manifest.read_text(encoding='utf-8'));data['cores']=[c for c in data['cores'] if c['id']!='eden']+[core];manifest.write_text(json.dumps(data,indent=2,ensure_ascii=False)+'\n',encoding='utf-8')
 patch=git('diff','--binary','HEAD');(BASE/'retros.patch').write_text(patch+'\n',encoding='utf-8')
 digest=hashlib.sha256();proc=subprocess.Popen(['git','-C',str(UP),'archive','--format=tar',PIN],stdout=subprocess.PIPE)
 while chunk:=proc.stdout.read(1024*1024):digest.update(chunk)
 assert proc.wait()==0
 paths=[]
 for directory in [UP,BASE/'dependency-sources']:
  for current,dirs,files in os.walk(directory):
   dirs[:]=[d for d in dirs if d.lower() not in package.DENIED_PARTS]
   paths.extend(p for name in files if (p:=Path(current)/name).is_file() and package.allowed_source(p.relative_to(ROOT).as_posix()))
 # Source-only CMake projects under upstream build/ directories are explicitly pinned.
 for record in json.loads((ROOT/package.PUBLIC_INPUTS).read_bytes())['inputs']:
  file=ROOT/record['path']
  if file.is_relative_to(UP) or file.is_relative_to(BASE/'dependency-sources'):
   if hashlib.sha256(file.read_bytes()).hexdigest()!=record['sha256']:
    raise ValueError('Public Eden dependency changed: '+record['path'])
   paths.append(file)
 paths=sorted(set(paths));(BASE/'source-files.sha256').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.relative_to(BASE).as_posix()+'\n' for p in paths),encoding='utf-8')
 for file in paths:
  if re.match(r'(?i)^(license|licence|copying|copyright|notice)(?:[._-]|$)',file.name):
   dest=BASE/'licenses'/file.relative_to(BASE);dest.parent.mkdir(parents=True,exist_ok=True);dest.write_bytes(file.read_bytes())
 (BASE/'licenses.sha256').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.relative_to(BASE).as_posix()+'\n' for p in sorted((BASE/'licenses').rglob('*')) if p.is_file()),encoding='utf-8')
 provenance=dict(schemaVersion=1,id='eden',version=core['version'],commit=PIN,upstream=core['upstream']['url'],license=core['spdx'],auditedDate='2026-11-26',
  sourceArchive=dict(method='git archive --format=tar '+PIN,sha256=digest.hexdigest()),patches=['retros.patch'],submodules=[],build='scripts/build-eden-core.py: Android NDK r28c, ARM64 API 30, CMake 3.31.6, Ninja 1.13.2, 16 KiB alignment; source-only adapter with statically linked pinned dependencies.',
  dependencySources='dependency-sources/provenance.json')
 (BASE/'provenance.json').write_text(json.dumps(provenance,indent=2)+'\n',encoding='utf-8');print(len(options),'Switch settings;',len(paths),'source files audited',flush=True)
if __name__=='__main__':main()
