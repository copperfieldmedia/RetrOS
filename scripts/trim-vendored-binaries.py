"""Remove unused publisher-supplied desktop executables/reference dumps, never user files.

Android compiles these engines from source. These desktop helpers are unnecessary
for that build and have no place in the corresponding-source delivery.
"""
from pathlib import Path
import hashlib,json

ROOT=Path(__file__).resolve().parents[1]
CORES=('mupen64plus-next','swanstation','dolphin')

def trim(core):
    base=ROOT/'native/cores'/core
    upstream=(base/'upstream').resolve()
    provenance=json.loads((base/'provenance.json').read_text(encoding='utf-8'))
    omitted={r['path']:r for r in provenance.get('omittedUnusedBinaries',[])}
    for file in sorted(upstream.rglob('*')):
        if not file.is_file():continue
        relative=file.relative_to(base).as_posix()
        if file.suffix.lower() not in {'.exe','.lib','.a','.jar'} and not relative.startswith('upstream/docs/WiiMote/Dumps/') and relative!='upstream/docs/WiiMote/HID_SPEC_V10.rar':continue
        if not file.resolve().is_relative_to(upstream) or file.is_symlink():raise ValueError('Unsafe vendor input')
        omitted[relative]={'path':relative,'sha256':hashlib.sha256(file.read_bytes()).hexdigest(),'reason':'Unused desktop bootstrap/prebuilt library or protocol reference dump; not part of the Android build.'}
        file.unlink()
    provenance['omittedUnusedBinaries']=list(omitted.values())
    (base/'provenance.json').write_text(json.dumps(provenance,indent=2)+'\n',encoding='utf-8')
    (base/'source-files.sha256').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.relative_to(base).as_posix()+'\n' for p in sorted(upstream.rglob('*')) if p.is_file() and '.FetchContent' not in p.parts),encoding='utf-8')
    print(core,'omits',len(omitted),'unused binary/reference inputs')

if __name__=='__main__':
    for core in CORES:trim(core)
