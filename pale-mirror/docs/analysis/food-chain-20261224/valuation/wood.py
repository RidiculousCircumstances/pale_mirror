import sqlite3,sys,collections as c
from pathlib import Path
db=sqlite3.connect((Path(sys.argv[1])/'window.sqlite').as_uri()+'?mode=ro',uri=True)
assert db.execute("select * from binding").fetchone()[2:]==(3301,723301)
for town in ['settlement:1','settlement:2','settlement:3']:
 for d in [1,2]:
  lo=3301+240000*d
  a=c.Counter();jobs=c.defaultdict(list)
  for t,k,item,n,id in db.execute("select tick,category,item,quantity,id from flows where town=? and tick>? and tick<=? order by tick,id",(town,lo,lo+240000)):
   if k in ('PRODUCTION_INPUT','PRODUCTION_OUTPUT'):jobs[id.split('/PRODUCTION_')[0]].append((k,item,n))
   if item.endswith('_planks'):
    if k=='FUEL':a['ovens' if 'bakery' in id else 'otherFire']+=n
    if k=='PRODUCTION_OUTPUT':a['made']+=n
    if k=='PRODUCTION_INPUT':a['forge' if 'forge' in id else 'otherInput']+=n
   if k=='PRODUCTION_OUTPUT' and item.endswith('_hoe'):a[item[10:]]+=n
  for id,rows in jobs.items():
   if 'forge' not in id:continue
   planks=sum(n for k,i,n in rows if k=='PRODUCTION_INPUT' and i.endswith('_planks'))
   if planks:a['newWoodHoe' if any(k=='PRODUCTION_OUTPUT' and i.endswith('wooden_hoe') for k,i,n in rows) else 'otherProduct' if any(k=='PRODUCTION_OUTPUT' for k,i,n in rows) else 'noOutput']+=planks
  print(town,d,dict(a))
import json,bisect
stocks={}
for t,v in db.execute("select tick,body from samples where tick>243301 and tick<=723301 order by tick"):
 stocks[t]={(x['town'],x['item']):x['unclaimedWarehouse'] for x in json.loads(v)['stocks']}
ts=list(stocks)
co=c.defaultdict(c.Counter)
for m in map(json.loads,open(Path(sys.argv[1])/'production-model.jsonl')):
 t=m['worldTick']
 if not 243301<t<=723301:continue
 home=m['id']; idx=bisect.bisect_right(ts,t)-1
 if idx<0 or t-ts[idx]>100:continue
 v=stocks[ts[idx]]
 if 'productionDecisionProcesses' not in m:continue
 r=co[home,(t-3302)//240000];r['n']+=1
 items=[p['process'] for p in m['productionDecisionProcesses'] if 'hoe' in p['process']]
 if not any('wooden_hoe' in p for p in items):continue
 r['wood']+=1
 if any('stone_hoe' in p or 'iron_hoe' in p for p in items):r['mixed']+=1;continue
 r['woodOnly']+=1
 get=lambda name:v.get((home,'minecraft:'+name),0)
 if get('stick')>=2 and max(get('cobblestone'),get('iron_ingot'))>=2:r['stockAlternatives']+=1
 if get('cobblestone')>=1:r['stone']+=1
 if get('iron_ingot')>=1:r['iron']+=1
for k,v in sorted(co.items()):print(k,v)
