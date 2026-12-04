"""Prevent nested upstream Git attributes from rewriting audited source bytes on checkout."""
from pathlib import Path
import hashlib,json
ROOT=Path(__file__).resolve().parents[1]
RULE=b'\n# RetrOS: preserve the inventoried source bytes on every checkout.\n* -text -eol -filter -ident -working-tree-encoding\n'

def protect(core):
    changed=[]
    for path in (core/'upstream').rglob('.gitattributes'):
        if '.FetchContent' in path.parts:continue
        data=path.read_bytes()
        if RULE not in data:path.write_bytes(data+RULE);changed.append(path.relative_to(core).as_posix())
    inventory=core/'source-files.sha256'
    lines=[]
    for line in inventory.read_text(encoding='utf-8').splitlines():
        _,relative=line.split('  ',1)
        lines.append(hashlib.sha256((core/relative).read_bytes()).hexdigest()+'  '+relative)
    inventory.write_text('\n'.join(lines)+'\n',encoding='utf-8')
    record=core/'provenance.json';data=json.loads(record.read_text(encoding='utf-8'))
    note='Append checkout-preservation attributes to nested .gitattributes; emulator source bytes are not normalized or filtered.'
    modifications=data.setdefault('sourceModifications',[])
    if note not in modifications:modifications.append(note)
    record.write_text(json.dumps(data,indent=2)+'\n',encoding='utf-8')
    print(core.name,len(changed),'nested attribute files protected')

if __name__=='__main__':
    for name in ('mupen64plus-next','swanstation','dolphin'):protect(ROOT/'native/cores'/name)
