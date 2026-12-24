import sqlite3,json,csv,statistics as st,sys,collections as c
from pathlib import Path
r,s=map(Path,sys.argv[1:3])
runs=['control','candidate-v2','repeat-control','repeat-candidate']
out=[]
for label,p in [('long',r/'three/long-candidate')]+[(x,s/('f11-recovery-'+x)) for x in runs]:
 info=json.load(open(p/'window.json'));db=sqlite3.connect((p/'window.sqlite').as_uri()+'?mode=ro',uri=True)
 world,session,start,end=db.execute('select * from binding').fetchone()
 assert world==info['world'] and start==info['start'] and end==info['end']
 assert world=='56db3b76-36c1-483d-9c86-4379c621cd5d'
 assert json.load(open(p/"artifact.json"))["source"].startswith("50fe9a7b2" if label=="long" else "2b78fddbd" if "control" in label else "d2f02dedb")
 print(label,json.load(open(p/'artifact.json'))['source'][:9],start,end)
 periods=[(j*24000+4906,j*24000+10301,'mid') for j in range(1,30)]+[(j*24000,(j+1)*24000,'day') for j in range(1,30)] if label=='long' else [(724906,730301,'mid')]
 panels=c.defaultdict(list)
 for t,raw in db.execute('select tick,body from samples order by tick'):
  v=json.loads(raw)
  for x in v['settlements']:
   town=x['id']
   stocks={z['item'][10:]:z for z in v['stocks'] if z['town']==town}
   def stock(k,field='total'):return stocks.get(k,{}).get(field,0)
   panels[town].append((t,x['hungry'],x['mealProgress']['zeroSatiety'],stock('bread'),stock('wheat'),stock('wheat','unclaimedWarehouse'),sum(z['unclaimedWarehouse'] for k,z in stocks.items() if k.endswith('_planks')),stock('coal','unclaimedWarehouse'),sum(z['unclaimedWarehouse'] for k,z in stocks.items() if k.endswith('_log'))))
 for town,ss in panels.items():
  name=['Ashcross','Hearthvale','Clearwater'][int(town[-1])-1]
  flows=list(db.execute("select tick,category,item,quantity,id from flows where town=? order by tick",(town,)))
  if label=='long':
   bal=c.Counter();mins=c.Counter()
   for t,k,item,n,ref in flows:
    if 'bakery' in ref and item=='minecraft:wheat':
     station='E' if 'bakery-east' in ref else 'M'
     bal[station]+=n if k=='LOCAL_SUPPLY' else -n
     mins[station]=min(bal[station],mins[station])
   print(name,bal,mins)
  for lo,hi,part in periods:
   f=c.Counter();lots=c.Counter(); fuels=c.Counter()
   for t,k,item,n,ref in flows:
    if not lo<t<=hi: continue
    f[k,item[10:]]+=n
    if 'bakery' not in ref:continue
    station='E' if 'bakery-east' in ref else 'M'
    if k=='PRODUCTION_OUTPUT':lots[station]+=n;lots['events']+=1
    if k=='FUEL' or k=='LOCAL_SUPPLY' and item!='minecraft:wheat':
     assert item.endswith(('_log','_planks',':coal'))
     fuels[k,station]+=n*(1600 if item.endswith(':coal') else 300)
   rows=[x for x in ss if lo<x[0]<=hi]
   avg=lambda j:round(st.mean(x[j] for x in rows),3)
   pct=lambda fn:round(100*sum(fn(x) for x in rows)/len(rows),2)
   made=f['PRODUCTION_OUTPUT','bread']
   assert made*3==f['PRODUCTION_INPUT','wheat']
   out.append(dict(label=label,town=name,part=part,day=lo//24000,n=len(rows),harvest=f['EXTRACTION','wheat'],delivered=f['LOCAL_SUPPLY','wheat'],used=made*3,bread=made,eaten=f['MEAL','bread'],batches=lots['events'],main=lots['M'],east=lots['E'],mainHeat=fuels['FUEL','M'],eastHeat=fuels['FUEL','E'],mainIn=fuels['LOCAL_SUPPLY','M'],eastIn=fuels['LOCAL_SUPPLY','E'],hungry=avg(1),zero=avg(2),empty=pct(lambda x:x[3]==0),emptyWithWheat=pct(lambda x:x[3]==0 and x[5]>=3),emptyNoPlanks=pct(lambda x:x[3]==0 and x[6]==0),freeW=avg(5),freePlanks=avg(6),freeCoal=avg(7),freeLogs=avg(8),firstW=rows[0][4],lastW=rows[-1][4],firstH=rows[0][1],lastH=rows[-1][1]))
with open('audit.csv','w') as stream:
 w=csv.DictWriter(stream,fieldnames=out[0],lineterminator='\n');w.writeheader();w.writerows(out)
