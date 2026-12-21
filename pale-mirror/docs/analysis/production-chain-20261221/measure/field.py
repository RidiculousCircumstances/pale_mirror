"""Check admitted requests versus physical plots and assignments at each day boundary."""
from census import *
import subprocess
def probe(s,i):
 offset=24000*i
 states={}
 if i>=0:
  directory=f'{s}-stock-{offset}/cultivation-final.jsonl'
  for x in data(directory):
   v=x['value'];states[v['owner']['subject']['value']]=v
 a=json.load(open('range-'+s+'.json'))['start']
 flows=defaultdict(Counter)
 horizon=a+offset+3800
 if 0<=i<3 and db.execute('select last_tick from worlds where world=?',(world,)).fetchone()[0]>=horizon:
  assert not db.execute('select tick from gaps where world=? and tick>=? and tick<?',(world,a+offset,horizon)).fetchall()
  for town,key,n in db.execute("select town,category,sum(quantity) from flows where world=? and tick>=? and tick<? and ((category='EXTRACTION' and item='minecraft:wheat') or (category='PRODUCTION_OUTPUT' and item='minecraft:bread') or (category='MEAL' and item='minecraft:bread')) group by town,category",(world,a+offset,horizon)):flows[town][key]=n
 for x in data(s+(str(i) if i>=0 else '-end')+'-towns.jsonl'):
  if x['kind']!='production_model':continue
  key=x['id'];town=int(key.split(':')[1])
  q=[d for d in x['sourceRequests'] if d['producerKind']=='CULTIVATION']
  remaining=(x.get('acceptedExecution')or{}).get('remaining',{})
  out=dict(version=s,day=i,town=town,tick=x['worldTick'],seq=x['productionPlanSequence'],truncated=x['sourceRequestsTruncated'],
       projectedBread=remaining.get('pale_mirror:bread',0),fieldOrders=len(q),selected=sum(t['selectedBatches']for t in q),
       unitsLeft=sum(t['remainingOutputItems']for t in q if t['remainingOutputItemsKnown']),jobs=x['cultivationExecution']['jobs'])
  if states:
   j=states[key]['jobs'];out['priorJobs']=len(j);out.update(Counter(v['phase']for v in j.values()))
  if flows:out.update(firstWheat=flows[key]['EXTRACTION'],firstBread=flows[key]['PRODUCTION_OUTPUT'],firstEaten=flows[key]['MEAL'])
  yield out
if __name__=='__main__':
 s=sys.argv[1];n=int(sys.argv[2])
 rows=[v for i in [0,-1,*range(1,n+1)] for v in probe(s,i)]
 save(s+'-field',rows)
 for v in rows:
  if v['town']in(4,9)and v['day']>=0:print(s,v['day'],v['town'],v['projectedBread'],v['selected'],v['unitsLeft'],v['priorJobs'],v.get('firstWheat'))
