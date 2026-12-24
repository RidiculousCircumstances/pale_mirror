import json,sqlite3,sys,statistics as st
from pathlib import Path
s,r=map(Path,sys.argv[1:3])
def db(p,kind='window'):return sqlite3.connect((p/(kind+'.sqlite')).as_uri()+'?mode=ro',uri=True)
for name in ['control','candidate-v2','repeat-control','repeat-candidate']:
 p=s/('f11-recovery-'+name)
 d=db(p)
 print(name)
 for k in ['EXTRACTION','LOCAL_SUPPLY','FUEL','PRODUCTION_OUTPUT']:
  print(k,d.execute("select item,sum(quantity),min(tick),max(tick) from flows where town='settlement:2' and tick>724906 and tick<=730301 and category=? group by item",(k,)).fetchall())
 for m in map(json.loads,open(p/'production-model.jsonl')):
  if m['id']!='settlement:2' or not 724906<m['worldTick']<=730301:continue
  east=[z for z in m["stockExecution"]["steps"] if "bakery-east" in z["producer"]]
  assert not m["stockExecution"]["stepsTruncated"] and len(east)==1 and east[0]["phase"]=="RESTOCK" and not east[0]["preparationAdmitted"] and east[0]["materials"]=={"minecraft:wheat":3}
  jobs=[(z['phase'],z['economicUse']['step']['value'].split('structure-2-')[-1]) for z in m['stockExecution']['jobs'] if 'oak_log' in z['request']]
  planks=[x['batches'] for x in m['productionDecisionProcesses'] if x['product']=='minecraft:oak_planks']
  print(m['worldTick'],planks,jobs,east[0]['phase'])
p=s/'f11-recovery-player-cold'
key='0fd7abf36288d6b25f46f7d7fa2199797df1bf6ed38f5dd208ec0a69452b9d47'
assert key in (p/'restore-f11-recovery-candidate-v2-terminal.json').read_text() and key in (s/'f11-recovery-candidate-v2/capture-f11-recovery-candidate-v2-terminal.json').read_text()
print('continuation',key)
for t,k,item,n,ref in db(p,'economy').execute("select tick,category,item,quantity,id from flows where town='settlement:2' and tick<=737301 and (item like '%log' or item like '%planks' or item like '%bread') order by tick"):
 print(t,k,item,n,ref[-76:])
d=db(r/'three/long-candidate')
for town in ['settlement:1','settlement:2','settlement:3']:
 for a,b in [(10,20),(20,30)]:
  print(town,a,b)
  for k in ['wheat','bread']:
   f=d.execute("select tick%24000,quantity from flows where town=? and tick>? and tick<=? and item=? and category in ('EXTRACTION','PRODUCTION_OUTPUT')",(town,a*24000,b*24000,'minecraft:'+k)).fetchall()
   print(k,[sum(n for t,n in f if lo<t<=hi) for lo,hi in [(0,4906),(4906,10301),(10301,12000),(12000,24000)]])
  print('wood raw fuel vs sawn',d.execute("select category,sum(quantity) from flows where town=? and tick>? and tick<=? and item like '%_log' and (id like '%bakery%' and category='FUEL' or id like '%woodshop%' and category='PRODUCTION_INPUT') group by category",(town,a*24000,b*24000)).fetchall())
for name in ['control','candidate-v2','repeat-control','repeat-candidate']:
 p=s/('f11-recovery-'+name)
 print('Ashcross',name)
 for t,k,item,n,ref in db(p,'economy').execute("select tick,category,item,quantity,id from flows where town='settlement:1' and tick>724906 and category='PRODUCTION_OUTPUT' and item='minecraft:bread' order by tick"):
  print('in' if t<=730301 else 'after',t,n,'east' if 'bakery-east' in ref else 'main')
for t,n,ref in db(s/'f11-recovery-player-cold','economy').execute("select tick,quantity,id from flows where town='settlement:2' and category='PRODUCTION_OUTPUT' and item='minecraft:bread' order by tick"):
 print(t,n,'east' if 'bakery-east' in ref else 'main')
