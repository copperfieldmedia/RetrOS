"""Omit unused upstream test binaries and record exact public build-source exceptions.

Only operates on the three pinned, inventoried vendor trees. Does not inspect app
data, credentials, downloads or user ROMs. Android builds use none of the omitted
desktop tools, certificate fixtures, packaged test images or sample audio.
"""
from pathlib import Path
import hashlib,json,runpy
ROOT=Path(__file__).resolve().parents[1]
CORES=('ppsspp','flycast','melonds-ds')

def main():
    ns=runpy.run_path(str(ROOT/'scripts/package-corresponding-source.py'))
    record=ROOT/'native/source-package-public-inputs.json'
    public=json.loads(record.read_text())
    records={r['path']:r for r in public['inputs']}
    for core in CORES:
        base=ROOT/'native/cores'/core;upstream=(base/'upstream').resolve()
        provenance=json.loads((base/'provenance.json').read_text())
        omitted={r['path']:r for r in provenance.get('omittedUnusedBinaries',[])}
        expected={p:h for h,p in (line.split('  ',1) for line in (base/'source-files.sha256').read_text().splitlines())}
        for relative,checksum in list(expected.items()):
            path=base/relative
            assert path.resolve().is_relative_to(upstream) and not path.is_symlink()
            data=path.read_bytes();assert hashlib.sha256(data).hexdigest()==checksum,relative
            name=path.relative_to(ROOT).as_posix()
            keep_resource=(core=='ppsspp' and relative=='upstream/assets/shaders/smiley_16x16_rgba.bin') or (core=='flycast' and relative=='upstream/fonts/biosfont.bin.zip')
            if not keep_resource and (path.suffix.lower() in ns['DENIED_SUFFIXES']|{'.bin','.dylib','.spv'} or path.suffix.lower()=='.jar'):
                omitted[relative]={'path':relative,'sha256':checksum,'reason':'Unused upstream sample/test binary, desktop helper, certificate fixture or archive; not part of the embedded Android build.'}
                path.unlink();expected.pop(relative);records.pop(name,None)
            elif not ns['allowed_source'](name) or ns['SECRET'].search(data):
                item={'path':name,'sha256':checksum,'reason':'Hash-pinned public upstream source/build metadata or open-source shader resource. Not app data or user content.'}
                if ns['SECRET'].search(data):
                    assert any(part.lower() in {'test','tests','testing','testdata','examples','unittest','unittests','testsuites'} or 'test' in part.lower() for part in Path(relative).parts),relative
                    item['publicTestKeyLiteral']=True
                    item['reason']='Public upstream cryptographic test fixture embedded in source, pinned by SHA-256; never a RetrOS account or signing key.'
                records[name]=item
        provenance['omittedUnusedBinaries']=list(omitted.values())
        (base/'provenance.json').write_text(json.dumps(provenance,indent=2)+'\n')
        (base/'source-files.sha256').write_text(''.join(h+'  '+p+'\n' for p,h in sorted(expected.items())))
        print(core,'recorded',len(omitted),'unused vendor omissions')
    public['inputs']=list(records.values());record.write_text(json.dumps(public,indent=2)+'\n')

if __name__=='__main__':main()
