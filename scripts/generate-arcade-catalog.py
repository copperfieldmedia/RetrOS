"""Generate game names and parent dependencies from the pinned, bundled MAME drivers."""
from pathlib import Path
import json,re
ROOT=Path(__file__).resolve().parents[1]
DRIVERS=['capcom/cps1.cpp','capcom/cps2.cpp','capcom/cps3.cpp','snk/neogeo.cpp','pacman/pacman.cpp','galaxian/galaxian.cpp','namco/galaga.cpp','nintendo/dkong.cpp','capcom/1942.cpp','taito/bublbobl.cpp','taito/taito_f2.cpp','konami/tmnt.cpp','konami/simpsons.cpp','konami/xmen.cpp']
def arguments(text,start):
    result=[];part='';depth=1;quoted=False;escaped=False
    for char in text[start:]:
        if quoted:
            part+=char
            if escaped:escaped=False
            elif char=='\\':escaped=True
            elif char=='"':quoted=False
        elif char=='"':quoted=True;part+=char
        elif char=='(':depth+=1;part+=char
        elif char==')':
            depth-=1
            if depth==0:return result+[part.strip()]
            part+=char
        elif char==',' and depth==1:result.append(part.strip());part=''
        else:part+=char
    raise ValueError('Incomplete driver macro')
def main():
    games={}
    drivers=list(DRIVERS);scanned=set()
    def read(driver):
        text=(ROOT/'native/cores/mame/upstream/src/mame'/driver).read_text(encoding='utf-8-sig')
        fingerprints={match[1]:sorted(set(re.findall(r'CRC\(\s*([a-fA-F0-9]{8})\s*\)',match[2]))) for match in re.finditer(r'ROM_START\(\s*([a-z0-9_]+)\s*\)(.*?)ROM_END',text,re.S)}
        for match in re.finditer(r'^\s*(?:GAME|GAMEL|CONS)\s*\(',text,re.M):
            values=arguments(text,match.end())
            if len(values)<11 or not re.fullmatch('[a-z0-9_]+',values[1]):raise ValueError('Unexpected driver declaration')
            title=json.loads(values[9]);name=values[1];parent='' if values[2]=='0' else values[2]
            row=dict(name=name,title=title,parent=parent,system='neogeo' if driver=='snk/neogeo.cpp' else 'arcade',bios='MACHINE_IS_BIOS_ROOT' in values[10],crcs=fingerprints.get(name,[]))
            if name in games and games[name]!=row:raise ValueError('Conflicting set: '+name)
            games[name]=row
    definitions={}
    while True:
        for driver in drivers:
            if driver not in scanned:read(driver);scanned.add(driver)
        absent={game['parent'] for game in games.values() if game['parent'] and game['parent'] not in games}
        if not absent:break
        if not definitions:
            source=ROOT/'native/cores/mame/upstream/src/mame'
            for file in source.rglob('*.cpp'):
                for found in re.finditer(r'^\s*(?:GAME|GAMEL|CONS)\s*\(\s*[^,]+,\s*([a-z0-9_]+)\s*,',file.read_text(encoding='utf-8-sig'),re.M):definitions[found[1]]=file.relative_to(source).as_posix()
        for parent in sorted(absent):
            if parent not in definitions:raise ValueError('Missing parent '+parent)
            if definitions[parent] not in drivers:drivers.append(definitions[parent])
        if len(drivers)>64:raise ValueError('Unexpectedly broad arcade dependency set')
    assert len(games)>500
    output=ROOT/'app/src/main/assets/arcade-catalog.json'
    output.write_text(json.dumps(dict(schema=1,commit='5f5a07748ce5c239c4118463ce8e6473743d4859',drivers=drivers,games=sorted(games.values(),key=lambda g:g['name'])),ensure_ascii=False,separators=(',',':'))+'\n',encoding='utf-8')
    print(len(games),'arcade sets;',len(drivers),'driver files')
if __name__=='__main__':main()
