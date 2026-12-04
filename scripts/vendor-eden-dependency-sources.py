"""Collect exact corresponding source and build recipes for Eden's pinned CI dependencies."""
import hashlib,json,pathlib,subprocess,tarfile
ROOT=pathlib.Path(__file__).resolve().parents[1]
SPECS=[
 ('ffmpeg','FFmpeg/FFmpeg','946fcce07b6dcd0331c8cc609192aeff5e1924f8'),
 ('openssl','openssl/openssl','b64f68a94e61fa2363c598c75444482b48056697'),
 ('ffmpeg-recipes','crueter-ci/FFmpeg','9.0.2-1790726865-946fcce07b'),
 ('openssl-recipes','crueter-ci/OpenSSL','4.0.1-1789774337-b64f68a94e'),
 ('sirit','eden-emulator/sirit','v1.0.7')]
def main():
 base=ROOT/'native/cores/eden/dependency-sources';base.mkdir(parents=True,exist_ok=True)
 downloads=ROOT/'artifacts/core-downloads';downloads.mkdir(parents=True,exist_ok=True);records=[]
 for name,repo,revision in SPECS:
  url=f'https://codeload.github.com/{repo}/tar.gz/{revision}';archive=downloads/(name+'-'+revision+'.tar.gz')
  if not archive.exists():subprocess.run(['curl.exe','--fail','--location','--retry','3',url,'--output',str(archive)],check=True)
  destination=base/name;destination.mkdir(exist_ok=True)
  with tarfile.open(archive,'r:gz') as tar:
   for entry in tar:
    parts=pathlib.PurePosixPath(entry.name).parts[1:]
    if not parts:continue
    if any(p in {'.','..'} or ':' in p or '\\' in p for p in parts):raise ValueError('Unsafe source member')
    target=destination.joinpath(*parts)
    if entry.isdir():target.mkdir(parents=True,exist_ok=True)
    elif entry.isfile():
     target.parent.mkdir(parents=True,exist_ok=True)
     with tar.extractfile(entry) as stream:target.write_bytes(stream.read())
    else:raise ValueError('Source member needs explicit link handling: '+entry.name)
  records.append(dict(name=name,repository='https://github.com/'+repo,revision=revision,sourceArchiveSha256=hashlib.sha256(archive.read_bytes()).hexdigest()))
  print(name,'source and recipes collected',flush=True)
 (base/'provenance.json').write_text(json.dumps({'schemaVersion':1,'dependencies':records},indent=2)+'\n',encoding='utf-8')
if __name__=='__main__':main()
