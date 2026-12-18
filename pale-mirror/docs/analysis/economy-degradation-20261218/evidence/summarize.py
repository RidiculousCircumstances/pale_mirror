import pathlib,json,csv,collections,hashlib,gzip
p=pathlib.Path(__file__).parent
def load(n):
 f=p/(n+'-final.jsonl')
 stream=open(f) if f.exists() else gzip.open(str(f)+'.gz','rt')
 with stream:return [json.loads(l)['value'] for l in stream]
names={s['id']:s['name'] for s in json.load(open(p/'last-snapshot.json'))['settlements']}
def table(n,rows):
 with open(p/(n+'.csv'),'w') as f:
  w=csv.DictWriter(f,fieldnames=list(rows[0]),lineterminator="\n");w.writeheader();w.writerows(rows)
rows=[]
for label,pre in [('355413','baseline-'),('420471','')]:
 tools=collections.defaultdict(collections.Counter)
 for s in load(pre+'exact-equipment'):
  e=s['equipment']
  if e and 'hoe' in e['lastItem']['itemKind']:
   i=e['lastItem'];h=i['economicOwnerId']['value'];rem=i['condition']['maximumDamage']-i['condition']['damage'];tools[h]['hoes']+=1;tools[h]['hoesAbove1']+=rem>1;tools[h]['hoesAt1']+=rem==1
 econ={s['owner']['subject']['value']:s for s in load(pre+'settlement-economy')}
 for s in load(pre+'cultivation'):
  h=s['owner']['subject']['value'];cells=[c for v in s['fields']['cycles'].values() for ch in v['byChunk'].values() for c in ch.values()];cc=collections.Counter(c['crop'] for c in cells)
  wheat=[v for site,v in s['fields']['cycles'].items() if s['fields']['declarations'][site]['kind']=='WHEAT_FIELD'];wc=[c for v in wheat for ch in v['byChunk'].values() for c in ch.values()]
  rows.append(dict(point=label,town=h,name=names[h],cells=len(cells),wheatCells=len(wc),matureWheat=sum(c['crop']=='MATURE' for c in wc),growingWheat=sum(c['crop']=='GROWING' for c in wc),absentWheat=sum(c['crop']=='ABSENT' for c in wc),sowingWheat=sum(len(v['sowing']['cells']) for v in wheat),jobs=len(s['jobs']),producedWheat=s['produced'].get('WHEAT_FIELD',0),agriPermissions=len(econ[h]['permissions']['priorities']['AGRICULTURE']),**tools[h]))
table('field-tools-points',rows)
# Table of stored nutrition, deliberately not accrued to a common tick.
rows=[]
for s in load('settlement-household'):
 h=s['owner']['subject']['value'];people=list(s['people'].values());t=[x['nutrition']['lastEvaluatedTick'] for x in people]
 rows.append(dict(town=h,name=names[h],storedZeroSatiety=sum(x['nutrition']['satietyUnits']==0 for x in people),storedHungry=sum(x['nutrition']['status']!='NOURISHED' for x in people),minEvaluation=min(t),maxEvaluation=max(t)))
table('nutrition-stored',rows)
# Identity verification without restore or runtime writes.
a=pathlib.Path('/home/rd/proj/pale-mirror-work/economy-diagnostics-20261216/current-bc7eeee51/main-observation/checkpoints/planner-refinement-before-355412-c386f6761')
checks=[]
def sha(f):
 h=hashlib.sha256()
 with open(f,'rb') as v:
  for b in iter(lambda:v.read(1024*1024),b''):h.update(b)
 return h.hexdigest()
for label,root,receipt in [('355413',a/'world',json.load(open(p/'checkpoint-manifest.json'))),('420471',pathlib.Path('/home/rd/far-frontier-server/economy-observation-current-seed140-20261216'),json.load(open(p/'clean-stop.json')))]:
 bad=[];files=receipt['worldTree']['files']
 for f in files:
  target=root/f['path']
  if not target.exists() or target.stat().st_size!=f['bytes'] or sha(target)!=f['sha256']:bad.append(f['path'])
 checks.append(dict(point=label,files=len(files),bytes=sum(f['bytes'] for f in files),mismatches=bad,namespace=receipt['ownerStop']['namespace'],root=str(root)))
m=json.load(open(p/'checkpoint-manifest.json'));checks.append(dict(postgresDump=str(a/'postgres.dump'),bytes=(a/'postgres.dump').stat().st_size,sha256=sha(a/'postgres.dump'),expected=m['postgres']['sha256']))
(p/'identity-checks.json').write_text(json.dumps(checks,indent=2));print(json.dumps(checks));print('storedZeroSatiety',sum(r['storedZeroSatiety'] for r in rows))
