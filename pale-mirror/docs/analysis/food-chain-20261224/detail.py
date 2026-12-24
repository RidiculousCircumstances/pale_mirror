import json,sys,statistics as st,collections as c,glob,csv
from pathlib import Path
for root in map(Path,sys.argv[1:]):
 meta=json.load(open(root/'window.json'))
 names=json.load(open(root/'continuity-review.json'))['towns']
 for path in sorted(root.glob('graph-day*-town*.json')):
  g=json.load(open(path)); m=g['metadata']; assert m['incarnation']==meta['world']
  nodes={x['id']:x['facts'] for x in g['nodes']}
  f=nodes['source:field:WHEAT_FIELD']; u=nodes['source:field:WHEAT_FIELD/tool']
  k=next((x['facts'] for x in g['nodes'] if x['kind']=='FIELD_WORKER_PREPARATION'),{})
  p=k.get('lastPreparationOutcome',{})
  print(names[m['settlement']]['name'],path.name[9:11],m['worldTick'],f['cells'],f['cropStates'].get('MATURE',0),f['workAccessBlockedCells'],f['pendingMutationCells'],len(f['jobs']),sum('FIELD_HARVEST' in z['execution'] for z in f['jobs']),u['serviceableObservedToolCount'],u['observedToolCount'],u['observedUsableWear'],u['observedToolsTruncated'],p.get('reason'),p.get('exclusions'))
 groups=c.defaultdict(list)
 for m in map(json.loads,open(root/'production-model.jsonl')):
  assert m["worldInstance"]==meta["world"] and m["processInstance"]==meta["process"]
  day=(m['worldTick']-meta['start']-1)//24000+1
  if 10<day<=30:
   req=[x for x in m['sourceRequests'] if x.get('item')=='minecraft:wheat']
   groups[names[m['id']]['name'],(day-1)//10].append((m,req))
 for k,ms in sorted(groups.items()):
  rs=[x for m,r in ms for x in r]
  avg=lambda field:round(st.mean(x[field] for x in rs if field in x),2)
  print(*k,len(ms),sum(bool(r) for m,r in ms),len(rs),avg('toolCount'),avg('workerCount'),avg('remaining'),sum(x['remaining']==0 for x in rs),c.Counter(x['portfolioReviewReason'] for x in rs))
 import sqlite3,re
 db=sqlite3.connect((root/'window.sqlite').as_uri()+'?mode=ro',uri=True)
 read=lambda name:list(csv.DictReader(open(root/'equipment-journal'/(name+'.tsv')),delimiter='\t'))
 states=read('exact-states');effects=read('wear-effects')
 day=lambda x:int(x['cut'][4:6])
 for t,v in names.items():
  name=v['name']
  for i in (1,2):
   a=i*10;b=a+10
   ms=[m for m,r in groups[name,i] if 'decisionEquipmentNeeds' in m]
   wear=lambda m:sum(x['unitWearServiceableItems'] for k,x in m['equipmentWear'].items() if k.endswith('_hoe'))
   need=lambda m:sum(z['concurrentUnits'] for z in m['decisionEquipmentNeeds'] if z['pool'].startswith('field:'))
   gap=lambda m:sum(z['missingUnits'] for z in m['projectedEquipmentDeficits'] if z['pool'].startswith('field:'))
   fix=lambda m:any('hoe' in z['recipe'] for z in m['stockExecution']['steps'])
   plan=lambda m:any('hoe' in z['process'] for z in m['productionDecisionProcesses'])
   s=[x for x in effects if x['owner']==t and x['kind'].endswith('_hoe') and a<day(x)<=b]
   val=lambda x:int(x['physicalWearAfter'])-int(x['physicalWearBefore'])
   fresh=sum(val(x) for x in s if x['change']=='Initialized')
   repair=sum(val(x) for x in s if x['change']!='Initialized' and val(x)>0)
   used=-sum(min(0,val(x)) for x in s)
   total=lambda d:sum(int(x['physicalWear']) for x in states if x['owner']==t and x['kind'].endswith('_hoe') and day(x)==d)
   assert total(a)+fresh+repair-used==total(b)
   print('wear',name,i,total(a),fresh,repair,used,total(b),total(a)+fresh+repair-used-total(b),[round(st.mean(fn(m) for m in ms),2) for fn in [wear,need,gap]],len(ms),sum(gap(m)>0 for m in ms),sum(plan(m) for m in ms),sum(fix(m) for m in ms),c.Counter(x['kind'][10:] for x in s if x['change']=='Initialized'))
   lots=c.defaultdict(lambda:[[],[]])
   for tick,item,ref in db.execute("select tick,item,id from flows where category='LOCAL_SUPPLY' and town=? and tick>? and tick<=? and id like '%bakery%'",(t,meta['start']+a*24000,meta['start']+b*24000)):
    if '/use:lot:' in ref:lots[ref.split('/use:')[1].split('/')[0]][int(item!='minecraft:wheat')].append(tick)
   delays=[max(f)-max(w) for w,f in lots.values() if w and f]
   print('lots',name,i,len(lots),len(delays),sum(d>0 for d in delays),st.median(delays),sum(d>1000 for d in delays),sum(d< -1000 for d in delays))
   if i==2:
    for j in range(21,31):
     z=[x for x in s if day(x)==j]
     u=[m for m in ms if j==(m['worldTick']-meta['start']-1)//24000+1]
     print('day',name,j,round(st.mean(map(wear,u)),1),sum(val(x) for x in z if val(x)>0),-sum(min(0,val(x)) for x in z),total(j))
   def omitted(m):
    return not fix(m) and not any('hoe' in k and v>0 for k,v in m['acceptedExecution']['remaining'].items())
   relevant=[m for m in ms if gap(m)>0]
   missing=[m for m in relevant if omitted(m)]
   print('omit',name,i,len(relevant),len(missing),sum(m['acceptedExecution']['checkpoint']=='LOCAL_RENEWAL' for m in missing),sum('pale_mirror:bread' in m['acceptedExecution']['remaining'] for m in missing),len({m['acceptedExecution']['generation'] for m in missing}),sum(m['equipmentNeedsTruncated'] or m['equipmentKindsTruncated'] for m in ms))
   if name=='Hearthvale' and i==2:
    for m in missing:
     if 618000<m['worldTick']<631000:
      x=json.loads(db.execute('select body from samples where tick<=? order by tick desc limit 1',(m['worldTick'],)).fetchone()[0])
      print('case',m['worldTick'],wear(m),gap(m),m['acceptedExecution']['generation'],m['acceptedExecution']['checkpoint'],[s['recipe'] for s in m['stockExecution']['steps']],next(z['hungry'] for z in x['settlements'] if z['id']==t),[(k,v) for k,v in m['acceptedExecution']['remaining'].items() if 'hoe' in k])
   needs=[z for m in ms for z in m['stockExecution']['deliveryNeeds'] if 'bakery' in z['requester']]
   print('priority',name,i,c.Counter((z['priority'],'grain' if z['payload'].get('kind')=='minecraft:wheat' else 'other') for z in needs),sum(m['stockExecution']['stepsTruncated'] for m in ms))
   if name=='Clearwater' and i==2:
    print('example',[(lot,w,f) for lot,(w,f) in lots.items() if w and f and max(f)-max(w)>1000][:2])
   confirmed=set(); inTransit=set()
   for m in ms:
    tick=m['worldTick']
    for z in m['stockExecution']['steps']:
     ident=z['id']
     if ident not in lots or z['phase']!='SUPPLY' or z['currentHeat']>=z['targetHeat']:continue
     w,f=lots[ident]
     if not w or not f or not max(w)<tick<max(f):continue
     if z['grantsTruncated'] or any(g['item']=='minecraft:wheat' and g['remaining'] for g in z['grants']):continue
     if not any(g['item']!='minecraft:wheat' and g['remaining'] for g in z['grants']):continue
     confirmed.add(ident)
     for j in m["stockExecution"]["jobs"]:
      use=j.get("economicUse") or {}
      if use.get("step",{}).get("value")==ident and use["destination"]["section"]["value"]=="fuel":
       inTransit.add(ident)
       if name=="Clearwater" and i==2:print("fuel",ident,tick,max(w),max(f),j["phase"],j["actor"],use["item"])
   print('thermal',name,i,len(confirmed),len(inTransit))
