"""Reproduce the verified archived V115 source chain from four saved release ZIPs.
Run against a fresh output directory. This is not running-image proof.
"""
import argparse,hashlib,zipfile,io,json,ast,re
from pathlib import Path
parser=argparse.ArgumentParser(description='Recover only archived direct_v115 source; never deploys')
parser.add_argument('archives',type=Path);parser.add_argument('output',type=Path)
a=parser.parse_args();p=a.archives;out=a.output
out.mkdir(exist_ok=False)
tree=out/'app/direct_v115';tree.mkdir(parents=True)
def sha(b):return hashlib.sha256(b).hexdigest()
def member(z,suffix):
 n=[n for n in z.namelist() if n.endswith('/'+suffix)]
 assert len(n)==1,(suffix,n)
 return z.read(n[0])
def verify(z):
 nums=member(z,'SHA256SUMS').decode().splitlines()
 root=next(n for n in z.namelist() if n.endswith('/SHA256SUMS')).rsplit('/',1)[0]
 for line in nums:
  h,name=line.split(maxsplit=1);name=name.lstrip('*').removeprefix('./')
  key=root+'/'+name
  if key not in z.namelist():
   key=key.encode('utf-8').decode('cp437')
  assert sha(z.read(key))==h,(key,h)
 print('PASS outer package manifest:',root,len(nums))
base=zipfile.ZipFile(p/'TianXian-V115-CLOSED-RELEASE-PREP.zip')
verify(base)
raw=member(base,'accepted-source.zip')
assert sha(raw)=='4a0508a2007f7d15886a6c7ed104713c7a29d9f724d94652f558fa19c9ce24ca'
z=zipfile.ZipFile(io.BytesIO(raw));verify(z)
stage=member(z,'stage_server.py').decode()
m=next(n for n in ast.parse(stage).body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='MODULES' for t in n.targets))
modules=ast.literal_eval(m.value)
# Apply exact transformation from source stage, without invoking deployment.
names='|'.join(modules)
for name in modules:
 src=member(z,name+'.py').decode()
 src=re.sub(rf'^(\s*)from ({names}) import ',r'\1from .\2 import ',src,flags=re.M)
 src=re.sub(rf'^(\s*)import ({names})( as \w+)?\s*$',lambda m:m[1]+'from . import '+m[2]+(m[3] or ''),src,flags=re.M)
 compile(src,name+'.py','exec')
 (tree/(name+'.py')).write_text(src)
(tree/'__init__.py').write_text('"""Candidate direct business V115."""\n')
print('PASS exact archived V115 stage',len(list(tree.glob('*.py'))))
for file in ('TianXian-V115-HISTORY-COMPAT-CLOSED-DEPLOY.zip','TianXian-V115-RC5E-DISPLAY-RELEASE-FIX1.zip','TianXian-V115-RC1B-CLOSED-RELEASE.zip'):
 z=zipfile.ZipFile(p/file);verify(z)
 if 'HISTORY-COMPAT' in file:
  delta=json.loads(member(z,'delta.json'))
  for rel,v in delta.items():
   path=out/rel;before=sha(path.read_bytes()) if path.is_file() else None
   assert before==v['before'],(rel,before,v['before'])
   data=member(z,'patch/'+rel);assert sha(data)==v['after']
   path.write_bytes(data)
 else:
  before=json.loads(member(z,'staged-base-hashes.json'))
  for name,h in before.items():
   actual=sha((tree/name).read_bytes());assert actual==h,(name,actual,h,file)
  for n in z.namelist():
   if '/staged-app/app/direct_v115/' in n and n.endswith('.py'):
    (tree/Path(n).name).write_bytes(z.read(n))
 print('PASS preimage chain',file)
for f in tree.glob('*.py'): compile(f.read_bytes(),str(f),'exec')
manifest={str(f.relative_to(out)):sha(f.read_bytes()) for f in sorted(tree.glob('*.py'))}
(out/'direct_v115.sha256.json').write_text(json.dumps(manifest,indent=2)+'\n')
print('PASS reconstructed archived direct_v115 files',len(manifest))
