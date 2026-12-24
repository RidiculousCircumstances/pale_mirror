import sqlite3,sys,json,csv,collections,statistics
from pathlib import Path
root=Path(sys.argv[1])
db=sqlite3.connect((root/'window.sqlite').as_uri()+'?mode=ro',uri=True)
assert db.execute('select * from binding').fetchone()[2:]==(3301,723301)
samples=collections.defaultdict(list)
for t,raw in db.execute('select tick,body from samples where tick>3301 and tick<=723301 order by tick'):
 obj=json.loads(raw)
 for x in obj['settlements']:
  town=x['id']
  if not any(z['town']==town and z['item']=='minecraft:bread' and z['total']>0 for z in obj['stocks']):
   samples[town].append(t)
def graph(day,k):return json.load(open(root/f'graph-day{day}-town0{k}.json'))
for k in [1,2,3]:
 town=f'settlement:{k}'
 a=[graph(day,k) for day in [10,20,28]]
 times=[g['metadata']['worldTick'] for g in a]
 flows=list(db.execute("select tick,category,item,quantity,id from flows where town=? and id like '%bakery%' and tick>3301 order by tick",(town,)))
 stock=[];heat=[]
 for station in ['bakery','bakery-east','bakery-west']:
  facts=[next(x['facts'] for x in g['nodes'] if x['kind']=='STATION' and x['id'].endswith('workshop-'+station)) for g in a]
  events=[row for row in flows if ('bakery-east' if 'bakery-east' in row[-1] else 'bakery-west' if 'bakery-west' in row[-1] else 'bakery')==station]
  if station=='bakery-west':
   print(town,station,'revisions',[x['revision'] for x in facts],len(events))
   continue
  wheat=until=0;w={};h={};index=0
  for t in sorted(set(times+samples[town])):
   while index<len(events) and events[index][0]<=t:
    tick,cat,item,n,ref=events[index];index+=1
    if item=='minecraft:wheat':
     assert cat in ('LOCAL_SUPPLY','PRODUCTION_INPUT')
     wheat+=n if cat=='LOCAL_SUPPLY' else -n
    if cat=='FUEL':
     assert n==1 and item.endswith(('_log','_planks',':coal'))
     until=tick+(1600 if item.endswith(':coal') else 300)
   w[t]=wheat;h[t]=max(0,until-t+1)
  delta=[x['ports']['INPUT'].get('minecraft:wheat',0)-w[t] for t,x in zip(times,facts)]
  print(town,station,'offset',delta,'min',min(w[t]+delta[0] for t in samples[town] if t>times[0]),'heat pairs',[(x['burnRemaining'],h[t]) for t,x in zip(times,facts)])
  if station=='bakery':assert len(set(delta))==1
  stock.append({t:max(0,w[t]+min(delta)) for t in w});heat.append(h)
 for start in [10,20]:
  tt=[t for t in samples[town] if start*24000+3301<t<=(start+10)*24000+3301]
  cold=[t for t in tt if stock[0][t]>=3 and all(q[t]==0 for q in heat)]
  print(town,start,'empty',len(tt),'coldMainWheat',len(cold),'atLeast12',sum(stock[0][t]>=12 for t in cold))
