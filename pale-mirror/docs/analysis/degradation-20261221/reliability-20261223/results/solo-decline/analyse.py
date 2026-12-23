"""Offline analysis of the retained 30-day Labour Observatory window exports."""
import csv,json,sqlite3,sys,re
from pathlib import Path
from collections import Counter
root=Path(sys.argv[1])
def count(b,i,k='total'):
 return sum(a[k] for a in b['stocks'] if a['item'].endswith(i))
for side in ['solo-a','solo-b']:
 path=root/side
 days=json.load(open(path/'daily-detailed.json'))['days']
 db=sqlite3.connect((path/'window.sqlite').resolve().as_uri()+'?mode=ro',uri=True)
 results=[]
 for day,x in enumerate(days,1):
  assert x['complete'] and x['samples']==240
  stat=x['statistics']['settlement:1']
  flows=x['flows']
  def q(cat,suffix):
   return sum(n for _,i,c,n in flows if c==cat and i.endswith(suffix))
  def stock(item,k='total'):
   return sum(a[k] for a in x['closing']['stocks'] if a['item'].endswith(item))
  z=Counter()
  for t,b in db.execute('select tick,body from samples where tick>? and tick<=? order by tick',(x['start'],x['end'])):
   b=json.loads(b)
   z['empty']+=count(b,'bread')==0
   z['grain']+=count(b,'bread')==0 and count(b,'wheat','unclaimedWarehouse')>=3
   z['nofuel']+=count(b,'bread')==0 and count(b,'wheat','unclaimedWarehouse')>=3 and not count(b,('_planks','_log',':coal',':charcoal'))
   z['maxmove']=max(z['maxmove'],b['settlements'][0]['mealProgress']['oldestMoveTicks'])
   for a in b['jobPhases']:
    z[a['kind']]+=a['count']
  r=dict(day=day,hungry=round(stat['meanHungry'],3),zero=round(stat['meanZeroSatiety'],3),wheat=q('EXTRACTION',':wheat'),used=q('PRODUCTION_INPUT',':wheat'),baked=q('PRODUCTION_OUTPUT',':bread'),eaten=q('MEAL',':bread'),bread=stock(':bread'),grain=stock(':wheat'),free=stock(':wheat','unclaimedWarehouse'),carried=stock(':wheat','carried'),empty=z['empty'],withgrain=z['grain'],nofuel=z['nofuel'],logs=q('EXTRACTION','_log'),boards=q('PRODUCTION_OUTPUT','_planks'),burnboard=q('FUEL','_planks'),burnlog=q('FUEL','_log'),burncoal=q('FUEL',':coal'),fuelstock=stock(('_planks','_log',':coal',':charcoal')),hoes=q('PRODUCTION_OUTPUT','_hoe'),maxmove=z['maxmove'])
  for k in ['CULTIVATION','PRODUCTION','FORESTRY','EXTRACTION','LOGISTICS']:r[k]=round(z[k]/240,2)
  results.append(r)
 with open(side+'.csv','w') as f:
  out=csv.DictWriter(f,fieldnames=results[0],lineterminator='\n');out.writeheader();out.writerows(results)
 with open(side+'-bakery.csv','w') as f:
  out=csv.writer(f,lineterminator='\n');out.writerow('day start end ovens_main east west batches max_gap no_bread_free_wheat_free_fuel grain_fuel_carried_only no_bread_with_free_wheat_and_no_production_jobs no_bread_with_free_wheat_and_no_production_work empty_hungry nonempty_hungry'.split())
  for x in days[10:]:
   l,r=x['start'],x['end'];z=Counter()
   ts=[l]
   for t,i,n in db.execute("select tick,id,quantity from flows where tick>? and tick<=? and item='minecraft:bread' and category='PRODUCTION_OUTPUT' order by tick",(l,r)):
    z[re.search(r'workshop-bakery([-a-z]*)\]',i)[1]]+=n;ts.append(t)
   for t,b in db.execute('select tick,body from samples where tick>? and tick<=?',(l,r)):
    b=json.loads(b);h=b['settlements'][0]['hungry']
    z['e' if not count(b,'bread') else 's']+=h
    if count(b,'bread') or count(b,'wheat','unclaimedWarehouse')<3:continue
    fuel=('_planks','_log',':coal',':charcoal')
    if count(b,fuel,'unclaimedWarehouse'): z['free']+=1
    if count(b,fuel)==count(b,fuel,'carried'):z['carry']+=1
    pr=[v for v in b['jobPhases'] if v['kind']=='PRODUCTION']
    z['idle']+=not pr;z['nowork']+=not any(v['phase']=='WORK' for v in pr)
   out.writerow([1+(l-days[0]['start'])//24000,l,r,z[''],z['-east'],z['-west'],len(ts)-1,max(v-u for u,v in zip(ts,ts[1:]+[r])),z['free'],z['carry'],z['idle'],z['nowork'],z['e'],z['s']])
 for first,last in [(11,20),(21,30),(28,30),(30,30)]:
  l,r=days[first-1]['start'],days[last-1]['end']
  c=Counter();ts=[l]
  for t, in db.execute("select tick from flows where tick>? and tick<=? and item='minecraft:bread' and category='PRODUCTION_OUTPUT' order by tick",(l,r)):ts.append(t)
  ts.append(r)
  for t,b in db.execute('select tick,body from samples where tick>? and tick<=? order by tick',(l,r)):
   b=json.loads(b);h=b['settlements'][0]['hungry'];c['n']+=1
   if not any(v['kind']=='PRODUCTION' for v in b['jobPhases']):c['idle']+=1
   if count(b,'bread'):continue
   c['empty']+=1
   if count(b,'wheat','unclaimedWarehouse')<3:continue
   c['grain']+=1
   if not count(b,('_planks','_log',':coal',':charcoal'),'unclaimedWarehouse'):continue
   c['fuel']+=1
   if not any(v['kind']=='PRODUCTION' for v in b['jobPhases']):
    c['bothIdle']+=1
    if t%24000<12000:c['workIdle']+=1
  print(side,first,last,dict(c),'batches',len(ts)-2,'max_gap',max((b-a,a,b) for a,b in zip(ts,ts[1:])))
 if side=='solo-a':
  with open('boundaries.csv','w') as f:
   out=csv.writer(f,lineterminator='\n');out.writerow(['day','lastSample','end','grainSample','grainChange','grainAtEnd','breadSample','breadChange','breadAtEnd'])
   for day,x in enumerate(days,1):
    row=[day,x['last'],x['end']]
    for item in ('minecraft:wheat','minecraft:bread'):
     n=sum(a['total'] for a in x['closing']['stocks'] if a['item']==item)
     delta=db.execute("select coalesce(sum(case when category in ('EXTRACTION','PRODUCTION_OUTPUT') then quantity else -quantity end),0) from flows where tick>? and tick<=? and item=?",(x['last'],x['end'],item)).fetchone()[0]
     row.extend([n,delta,n+delta])
    out.writerow(row)
  with open('boundaries.csv') as f:
   boundaries=list(csv.DictReader(f))
  for k in range(10,30):
   for item,plus,minus in [('grainAtEnd','wheat','used'),('breadAtEnd','baked','eaten')]:
    assert int(boundaries[k-1][item])+results[k][plus]-results[k][minus]==int(boundaries[k][item]),(k+1,item)
