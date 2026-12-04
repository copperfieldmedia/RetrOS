"""Collect original pinned engine/dependency notices for the APK and source archive."""
from pathlib import Path
import hashlib,json,re

ROOT=Path(__file__).resolve().parents[1]
COMMENTS=re.compile(r'/\*.*?\*/|(?:^[ \t]*//[^\n]*(?:\n|$))+',re.DOTALL|re.MULTILINE)
TERMS=re.compile(r'copyright|spdx-license-identifier|permission is hereby granted|redistribution and use|public domain',re.I)

def collect(core):
    base=ROOT/'native/cores'/core
    previous=base/'notices.sha256'
    if previous.is_file():
        for line in previous.read_text(encoding='utf-8').splitlines():
            _,relative=line.split('  ',1);target=(base/relative).resolve()
            if not target.is_relative_to((base/'licenses').resolve()):raise ValueError('Unsafe generated notice')
            target.unlink(missing_ok=True)
    files=[];headers={}
    for line in (base/'source-files.sha256').read_text(encoding='utf-8').splitlines():
        expected,relative=line.split('  ',1)
        name=Path(relative).name.lower()
        if Path(relative).suffix.lower() in {'.c','.h','.cc','.hh','.cpp','.hpp','.cxx','.hxx','.inl','.m','.mm','.rs'}:
            data=(base/relative).read_bytes()
            if hashlib.sha256(data).hexdigest()!=expected:raise ValueError('Source header changed: '+relative)
            if b'\0' not in data:
                try: source=data.decode('utf-8')
                except UnicodeDecodeError: source=data.decode('latin-1')
                for match in COMMENTS.finditer(source):
                    comment=match.group().strip()
                    if TERMS.search(comment):headers.setdefault(comment,[]).append(relative)
        notice=(re.match(r'^(licen[cs]e|copying|copyright|notice)([.\-_s]|$)',name) or
                name in {'font-licenses.txt','osd_font_veramono_copyright.txt','dsp_rom_readme.txt','gpl-license','lgpl-license','font-license','gettext-license.txt'})
        if not notice or Path(relative).suffix in {'.py','.sh','.zip','.cmake','.cfg','.json'}:continue
        data=(base/relative).read_bytes()
        if hashlib.sha256(data).hexdigest()!=expected:raise ValueError('Notice changed: '+relative)
        data.decode('utf-8') # Do not mistake a binary fixture for a notice.
        name=relative.removeprefix('upstream/').replace('/','__')
        if not name.endswith(('.txt','.md')):name+='.txt'
        output='licenses/'+name
        target=base/output;target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(data)
        files.append((expected,output))
    intro=('Copyright and licensing comments retained from the inventoried upstream sources.\n'
           'Includes optional source which is not selected in the Android build.\n'
           'Standalone full licence texts are packaged alongside this document.\n\n')
    chunks=[];chunk=intro
    for comment,paths in headers.items():
        entry='Sources:\n'+'\n'.join(sorted(set(paths)))+'\n\n'+comment+'\n\n'
        if len((chunk+entry).encode('utf-8'))>750000 and chunk!=intro:chunks.append(chunk);chunk=intro
        chunk+=entry
    if chunk!=intro:chunks.append(chunk)
    for index,chunk in enumerate(chunks,1):
        data=chunk.encode('utf-8');assert len(data)<=2*1024*1024
        output=f'licenses/source-header-notices-{index:02}.txt'
        (base/output).write_bytes(data);files.append((hashlib.sha256(data).hexdigest(),output))
    (base/'notices.sha256').write_text(''.join(h+'  '+p+'\n' for h,p in files),encoding='utf-8')
    print(core,len(files),'notice documents;',len(headers),'distinct source-header notices retained')

if __name__=='__main__':
    for core in ('mupen64plus-next','swanstation','dolphin'):collect(core)
