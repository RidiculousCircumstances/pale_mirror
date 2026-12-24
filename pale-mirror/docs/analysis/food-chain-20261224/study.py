"""Read-only summary of retained 30-day archives, no cross-run joins."""
import collections as c,sys,sqlite3,json,statistics,csv
from pathlib import Path
B='minecraft:bread';W='minecraft:wheat'
out=[]
for folder in sys.argv[1:]:
 p=Path(folder)
 db=sqlite3.connect((p/'window.sqlite').resolve().as_uri()+'?mode=ro',uri=True)
 world,session,start,end=db.execute('select * from binding').fetchone()
 assert json.load(open(p/"artifact.json"))["sha256"]=="bbb35e3e5709faed5eaf47f0b30814ed93f0a08737f2c3221dcf27f88e0a21ab"
 info=json.load(open(p/'window.json'))
 assert info['world']==world and info['start']==start and info['end']==end and end-start==720000
 cont=json.load(open(p/'continuity-review.json')); fc=json.load(open(p/'forecast-accuracy.json'))
 assert cont['session']==fc['session']==session
 print(world,session,start,end,info['process'])
 models=c.defaultdict(list)
 for m in map(json.loads,open(p/'production-model.jsonl')):
  assert m['worldInstance']==world and m['processInstance']==info['process']
  models[m['id']].append(m)
 samples=c.defaultdict(list)
 for t,body in db.execute('select tick,body from samples where tick>? and tick<=? order by tick',(start,end)):
  obj=json.loads(body)
  for x in obj['settlements']:
   town=x['id']; assert x['residents']==30
   stocks={e['item']:e for e in obj['stocks'] if e['town']==town}
   jobs=[j for j in obj['jobPhases'] if j['town']==town]
   samples[town].append((t,x,stocks,jobs))
 for town,v in cont['towns'].items():
  name=v['name'];stock=v['dailyStockBoundaries']
  flows=list(db.execute('select tick,category,item,quantity,id from flows where town=? and tick>? and tick<=? order by tick',(town,start,end)))
  assert not any(k in ('CARGO_IMPORT','CARGO_EXPORT') for _,k,*_ in flows)
  print(name,'samples',len(samples[town]),'model',len(models[town]))
  for a,b in [(0,10),(10,20),(20,30),(27,30),(0,30)]+[(i,i+1) for i in range(30)]:
   lo=start+a*24000;hi=start+b*24000
   f=c.Counter(); fuel=c.Counter(); ovens=c.Counter(); bake=[]
   for t,k,item,n,ref in flows:
    if lo<t<=hi:
     f[k,item]+=n
     if k=='FUEL' and 'bakery' in ref:fuel[item]+=n
     if k=='PRODUCTION_OUTPUT' and item==B:
      ovens['east' if 'bakery-east' in ref else 'west' if 'bakery-west' in ref else 'main' if 'workshop-bakery]' in ref else 'other']+=n
      bake.append((t,n))
   grain=f['EXTRACTION',W];used=f['PRODUCTION_INPUT',W];bread=f['PRODUCTION_OUTPUT',B];eat=f['MEAL',B]
   wheat=lambda j:stock[j][W]['boundaryTotal']
   food=lambda j:stock[j][B]['boundaryTotal']
   assert used==3*bread,(name,a,used,bread)
   ss=[e for e in samples[town] if lo<e[0]<=hi]
   mean=lambda fn:round(statistics.mean(fn(x,s,j) for t,x,s,j in ss),2)
   def work(kind,phase=None):
    return mean(lambda x,s,j:sum(z['count'] for z in j if z['kind']==kind and (phase==None or z['phase']==phase)))
   row=dict(town=name,days=str(a+1)+'-'+str(b),samples=len(ss),grain=grain,sent=f['LOCAL_SUPPLY',W],used=used,bread=bread,meals=eat,openingW=wheat(a),closingW=wheat(b),openingB=food(a),closingB=food(b),wheatResidual=wheat(b)-wheat(a)-grain+used,breadResidual=food(b)-food(a)-bread+eat,main=ovens['main'],east=ovens['east'],west=ovens['west'],other=ovens['other'],bakes=len(bake),maxGap=max(t-s for s,t in zip([lo]+[t for t,n in bake],[t for t,n in bake]+[hi])),fuel=sum(fuel.values()),coal=fuel['minecraft:coal'],hungry=mean(lambda x,s,j:x['hungry']),zero=mean(lambda x,s,j:x['mealProgress']['zeroSatiety']),noBreadPct=mean(lambda x,s,j:100*(s.get(B,{}).get('total',0)==0)),noFreeWheatPct=mean(lambda x,s,j:100*(s.get(W,{}).get('unclaimedWarehouse',0)==0)),freeWheat=mean(lambda x,s,j:s.get(W,{}).get('unclaimedWarehouse',0)),crop=work('CULTIVATION'),fieldWork=work('CULTIVATION','WORK'),noHoePct=mean(lambda x,s,j:100*(sum(it['usable'] for it in x['equipmentWear'] if it['item'].endswith('_hoe'))==0)))
   row['emptyWithWheatPct']=mean(lambda x,s,j:100*(s.get(B,{}).get('total',0)==0 and s.get(W,{}).get('unclaimedWarehouse',0)>=3))
   mm=[m for m in models[town] if lo<m['worldTick']<=hi]
   steps=lambda m:[z for z in m.get('stockExecution',{}).get('steps',[]) if z['recipe']=='pale_mirror:bread']
   supply=[z for m in mm for z in steps(m) if z['phase']=='SUPPLY']
   cold=lambda z:z['currentHeat']<z['targetHeat']
   wheatDue=lambda z:any(g['item']==W and g['remaining']>0 for g in z['grants'])
   row.update(models=len(mm),withBreadStep=sum(bool(steps(m)) for m in mm),breadWork=sum(z['phase']=='WORK' for m in mm for z in steps(m)),breadSupply=len(supply),heatGap=sum(map(cold,supply)),grainDue=sum(map(wheatDue,supply)),both=sum(cold(z) and wheatDue(z) for z in supply),breadDecision=sum(any(d.get('product')==B for d in (m.get('productionDecisionProcesses') or [])) for m in mm),grainDecision=sum(any(d.get('product')==W for d in (m.get('productionDecisionProcesses') or [])) for m in mm))
   def hoe(x,key):
    return sum(it[key] for it in x['equipmentWear'] if it['item'].endswith('_hoe'))
   row.update(hoeReserve=mean(lambda x,s,j:hoe(x,'remaining')),hoeCarried=mean(lambda x,s,j:hoe(x,'carried')),walk=work('CULTIVATION','TO_CELL'),noFieldWorkPct=mean(lambda x,s,j:100*all(z['count']==0 or z['kind']!='CULTIVATION' or z['phase']!='WORK' for z in j)))
   import bisect
   times=[e[0] for e in ss]
   hungryModels=[]
   for m in mm:
    t=m['worldTick']
    pos=bisect.bisect_right(times,t)-1
    if pos>=0 and t-times[pos]<=100 and ss[pos][1]['hungry']>=10:
     hungryModels.append(m)
   row['hungryModels']=len(hungryModels)
   for item,label in [(B,'Bread'),(W,'Grain')]:
    row['hungry'+label]=sum(any(d.get('product')==item for d in (m.get('productionDecisionProcesses') or [])) for m in hungryModels)
   row['need4d'],={r['expected'] for r in fc['rows'] if r['town']==town and r['type']=='NEED' and r['category']=='MEAL' and r['item']==B and r['horizon']==96000}
   out.append(row)
   if b-a in [3,10,30]: print(*list(row.values())[1:])
  for k in ('MEAL','PRODUCTION_OUTPUT'):
   rows=[x for x in fc['rows'] if x['town']==town and x['item']==B and x['category']==k and x['status']=='COMPLETE' and not x['overlapsPrior']]
   print(k,[(x['asOfTick'],x['expected'],x['actual']) for x in rows])
with open('flows.csv','w') as fp:
 w=csv.DictWriter(fp,fieldnames=list(out[0]),lineterminator='\n');w.writeheader();w.writerows(out)
