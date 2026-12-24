import sys,json,sqlite3,statistics as st,collections as c,bisect
from pathlib import Path
root=Path(sys.argv[1])
db=sqlite3.connect((root/'window.sqlite').as_uri()+'?mode=ro',uri=True)
assert db.execute('select * from binding').fetchone()[2:]==(3301,723301)
meta=json.load(open(root/'window.json'))
def day(t):return (t-3302)//24000+1
def dec(t):return (day(t)-1)//10
models=c.defaultdict(list);mentions=c.Counter()
for m in map(json.loads,open(root/'production-model.jsonl')):
 for station in ['bakery-west','bakery-east','model']:
  mentions[station]+=int(station=='model' or station in str(m))
 assert m['worldInstance']==meta['world'] and m['processInstance']==meta['process']
 if 10<day(m['worldTick'])<=30:models[m['id']].append(m)
print(mentions)
W='minecraft:wheat'
warehouse={}
fields=c.defaultdict(c.Counter);empty=c.defaultdict(list)
for t,body in db.execute("select tick,body from samples where tick>243301 and tick<=723301 order by tick"):
 x=json.loads(body)
 for a in x['settlements']:
  town=a['id'];r=fields[town,day(t)];r['n']+=1
  if not any(p['town']==town and p['item']=='minecraft:bread' and p['total'] for p in x['stocks']):empty[town].append(t)
  warehouse[town,t]=[sum(p['unclaimedWarehouse'] for p in x['stocks'] if p['town']==town and p['item'].endswith(suffix)) for suffix in ('_log','_planks',':coal')]
  for j in x['jobPhases']:
   if j['town']==town and j['kind']=='CULTIVATION':
    r[j['phase']]+=j['count'];r['total']+=j['count']
def nextat(seq,t):
 i=bisect.bisect_right(seq,t)
 return seq[i] if i<len(seq) else 10**9
for k in range(1,4):
 town=f'settlement:{k}'
 for t,n in db.execute("select tick,quantity from flows where town=? and category='EXTRACTION' and item=? and tick>243301 and tick<=723301",(town,W)):fields[town,day(t)]['grain']+=n
 for d in [1,2]:
  rows=[fields[town,v] for v in range(10*d+1,10*d+11)]
  r=sum(rows,c.Counter());assert r['n']==2400
  mm=[m for m in models[town] if dec(m['worldTick'])==d]
  hoes=[sum(v['unitWearServiceableItems'] for item,v in m['equipmentWear'].items() if item.endswith('_hoe')) for m in mm]
  jobs=[m['cultivationExecution']['jobs'] for m in mm]
  print('low vs high',[(len(part),round(st.mean(part),2)) for part in [[n for n,x in zip(jobs,hoes) if x<=6],[n for n,x in zip(jobs,hoes) if x>6]] if part])
  print(town,d,'field',dict(r),'grain/100 work',round(100*r['grain']/r['WORK'],2),'hoes/jobs',round(st.mean(hoes),2),round(st.mean(jobs),2),'models',len(mm),'jobs>=hoes',sum(x>=y for x,y in zip(jobs,hoes)))
  print('daily grain/work',[(v['grain'],v['WORK']) for v in rows])
 import csv
 wear=c.defaultdict(c.Counter);gain=c.defaultdict(c.Counter)
 with open(root/'equipment-journal/wear-effects.tsv') as inp:
  for row in csv.DictReader(inp,delimiter='\t'):
   if row['owner']==town and row['kind'].endswith('_hoe'):
    delta=int(row['physicalWearAfter'])-int(row['physicalWearBefore'])
    if delta>0:gain[(int(row['cut'][4:6])-1)//10][row['kind'][10:-4]]+=delta
   if row['owner']==town and row['change']=='WorkUsed' and row['kind'].endswith('_hoe'):
    wear[int(row['cut'][4:6])][row['kind'][10:-4]]+=1
 def timecost(v):return (2*v['wooden']+v['stone']+v['iron']/1.5)/v.total()
 for d in [1,2]:
  v=sum([wear[q] for q in range(d*10+1,d*10+11)],c.Counter())
  print('wear',d,v,round(timecost(v),3),'gain',gain[d])
 xx=[timecost(wear[q]) for q in range(11,31)]
 yy=[fields[town,q]['WORK']/fields[town,q]['grain'] for q in range(11,31)]
 print('corr',round(st.correlation(xx,yy),3),'pairs',[(round(x,2),round(y,2)) for x,y in zip(xx,yy)])
 graphs=[json.load(open(root/f'graph-day{d}-town0{k}.json')) for d in [10,20,28]]
 gt=[g['metadata']['worldTick'] for g in graphs]
 ts=sorted(set(empty[town]+gt+[m['worldTick'] for m in models[town]]))
 flows=list(db.execute("select tick,category,item,quantity,id from flows where town=? and id like '%bakery%' and tick>3301 order by tick",(town,)))
 cold=set(ts);grain={};fuel={};sup=[];fire=[];bread=[];delivery=[]
 for east in [False,True]:
  ev=[v for v in flows if ('bakery-east' in v[-1])==east and 'bakery-west' not in v[-1]]
  i=w=f=end=0
  for t in ts:
   while i<len(ev) and ev[i][0]<=t:
    a,cat,item,n,ref=ev[i];i+=1
    if item==W:
     w+=n if cat=='LOCAL_SUPPLY' else -n
     if not east and cat=='LOCAL_SUPPLY':delivery.append(a)
    if cat=='FUEL':
     end=a+(1600 if item.endswith(':coal') else 300)
     if not east:fire.append(a);f-=n
    if not east and cat=='LOCAL_SUPPLY' and item!=W:sup.append(a);f+=n
    if not east and cat=='PRODUCTION_OUTPUT':bread.append(a)
   if end>=t:cold.discard(t)
   if not east:grain[t]=w;fuel[t]=f
  if not east:
   facts=[next(v['facts'] for v in g['nodes'] if v['kind']=='STATION' and v['id'].endswith('workshop-bakery')) for g in graphs]
   off=[v['ports']['INPUT'].get(W,0)-grain[t] for t,v in zip(gt,facts)]
   assert len(set(off))==1
   grain={t:n+off[0] for t,n in grain.items()}
   print('fuel corrections',[(t,sum(v['ports']['FUEL'].values())-fuel[t]) for t,v in zip(gt,facts)])
 cond=lambda t:t in cold and grain[t]>=3 and dec(t)==2
 selected=[t for t in empty[town] if cond(t)]
 s=[t for t in selected if nextat(sup,t)<=nextat(fire,t)<10**9]
 print('empty,cold,grain',len(selected),'first supply then fire',len(s),'fire before supply',sum(nextat(fire,t)<nextat(sup,t) for t in selected),'unknown',sum(nextat(fire,t)==10**9 for t in selected))
 print('medians t-supply,supply-fire,fire-bread',*[st.median(v) for v in [[nextat(sup,t)-t for t in s],[nextat(fire,t)-nextat(sup,t) for t in s],[nextat(bread,t)-nextat(fire,t) for t in s if nextat(bread,t)<10**9]]])
 print('supplies',len(set(nextat(sup,t) for t in s)),'within300',sum(nextat(fire,t)-nextat(sup,t)<=300 for t in s))
 unique=set(nextat(sup,t) for t in s)
 print('unique median delivery to fire',st.median(nextat(fire,t-1)-t for t in unique),'within300',sum(nextat(fire,t-1)-t<=300 for t in unique))
 count=c.Counter();statuses=c.Counter();missing=c.Counter()

 for m in models[town]:
  t=m['worldTick']
  if not cond(t) or min(abs(t-u) for u in empty[town])>50:continue
  stock=m['stockExecution']
  truncated=any(stock[x+'Truncated'] for x in ('steps','jobs','deliveryNeeds'))
  js=[j['phase'] for j in stock['jobs'] if 'bakery-0-fuel-' in j['request']]
  need=any('bakery-0-fuel-' in n['id'] for n in stock['deliveryNeeds'])
  statuses['truncated' if truncated else tuple(sorted(js)) or ('need' if need else 'no request')]+=1
  steps=[x for x in m['stockExecution']['steps'] if x['producer'].endswith('workshop-bakery')]
  if not truncated and not js and not need:
   wh=warehouse[town,min(empty[town],key=lambda u:abs(t-u))]
   missing[tuple(z['phase'] for z in steps), 'planks/coal' if sum(wh[1:]) else 'log' if wh[0] else 'empty']+=1
  if not steps:count['none']+=1;continue
  x=steps[0];fg=any(g['remaining']>0 and g['item']!=W for g in x['grants'])
  count[x['phase'],fg,x['currentHeat']<x['targetHeat']]+=1
 print('missing',missing)
 print('models at cold empty',count,statuses)
 print('west steps',sum('bakery-west' in str(m['stockExecution']) for m in models[town]))
