from pathlib import Path
import zipfile,io,re,csv,collections,hashlib
H=Path(__file__).resolve().parents[1]/'handoff'
names={r['symbol']:r['id'] for r in csv.DictReader((H/'matrix.tsv').open(),delimiter='\t') if r['kind']=='type'}
names['io.farfrontier.palemirror.frontier.v3.model.ownership.TradeReview']='TR-02'
hits=collections.defaultdict(set);data=[]
pattern=re.compile(rb'io[./]farfrontier[./]palemirror[./][\w./]+')
def scan(z,where,depth=0):
 for e in z.infolist():
  if e.is_dir():continue
  if e.filename.endswith('.jar'):
   if depth>3 or e.file_size>128*1024**2:skips.append(e.filename);continue
   with zipfile.ZipFile(io.BytesIO(z.read(e))) as sub:scan(sub,where+'!'+e.filename,depth+1)
  if not e.filename.endswith(('.class','.json','.cfg','.toml','.properties','.xml','.js','.mf','.txt')) and 'META-INF/services' not in e.filename:continue
  if e.file_size>12*1024**2:skips.append(e.filename);continue
  b=z.read(e);stats['files']+=1
  if b'palemirror' not in b:continue
  for token in set(pattern.findall(b)):
   t=token.decode().replace('/','.').rstrip('.')
   if t in names:hits[names[t]].add(where+'!'+e.filename)
for p in sorted((Path.home()/'far-frontier-server/mods').glob('*.jar')):
 if p.name=='pale_mirror-hosted.jar':continue
 stats=collections.Counter();skips=[]
 with zipfile.ZipFile(p) as z:scan(z,p.name)
 with p.open('rb') as f:sha=hashlib.file_digest(f,'sha256').hexdigest()
 data.append((p.name,sha,stats['files'],','.join(skips)))
for n,header,rows in [('addons','jar sha256 entries skipped',data),('addon-refs','id type refs',[(v,k,'; '.join(sorted(hits[v]))) for k,v in names.items()])]:
 with (H/(n+'.tsv')).open('w') as f:
  w=csv.writer(f,delimiter='\t',lineterminator='\n');w.writerow(header.split());w.writerows(rows)
print(len(data),sum(x[2] for x in data),sum(bool(x[3]) for x in data),[(k,len(v)) for k,v in hits.items() if v])
