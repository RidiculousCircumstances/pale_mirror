from pathlib import Path
import json,sqlite3,sys,collections
sides=['cr24-e2-control-f0730b30b', 'cr24-e2-case-e53202925-frozen']
lower, upper=724907,730302
def load(p):return json.loads(p.read_text())
def summarize(side):
 d=Path(side)
 rows=[]
 with sqlite3.connect('file:'+str(d/'window.sqlite')+'?mode=ro',uri=True) as db:
  points=db.execute('select tick,body from samples where tick>=? and tick<? order by tick',(lower,upper)).fetchall()
  assert points and min(t for t,_ in points)<lower+210 and max(t for t,_ in points)>upper-210
  gaps=db.execute('select reason,count(*) from gaps group by reason').fetchall()
  counts=db.execute('select town,category,item,sum(quantity),min(tick),max(tick),count(*) from flows where tick>=? and tick<? group by town,category,item order by town,category,item',(lower,upper)).fetchall()
  events=db.execute('select tick,town,category,item,quantity from flows where tick>=? and tick<? order by tick,town,item',(lower,upper)).fetchall()
 samples=[(t,json.loads(q)) for t,q in points]
 cuts=[json.loads(line) for line in open(d/'production-model.jsonl') if lower <= json.loads(line)['worldTick'] < upper]
 for x in samples[0][1]['settlements']:
  town=x['id']
  facts=[m for m in cuts if m['id']==town]
  assert all(m['status']=='ok' and not m['sourceRequestsTruncated'] for m in facts)
  def statuses(t,q):
   centre=next(a for a in q['settlements'] if a['id']==town)
   jobs=collections.Counter()
   for a in q['jobPhases']:
    if a['town']==town:jobs[a['kind']+'/'+a['phase']]+=a['count']
   stocks={a['item']:a['total'] for a in q['stocks'] if a['town']==town}
   return {'tick':t,'asOf':centre['asOfTick'],'residents':centre['residents'],'hungry':centre['hungry'],
     'zero':centre['mealProgress']['zeroSatiety'],'meals':centre['mealProgress']['mealsConsumed'],
     'bread':stocks.get('minecraft:bread',0),'wheat':stocks.get('minecraft:wheat',0),'stone':stocks.get('minecraft:cobblestone',0),
     'jobs':dict(jobs),'hoes':[a for a in centre['equipmentWear'] if 'hoe' in a['item']]}
  states=[statuses(t,q) for t,q in samples]
  steps=[s['tick']-f['tick'] for f,s in zip(states,states[1:])]
  assert min(steps)>0
  def weighted(key):return sum(t*s[key] for t,s in zip(steps,states))/sum(steps)
  def relevant(m):
   return {'tick':m['worldTick'],'sequence':m['productionPlanSequence'],'generation':m['acceptedExecution'].get('generation'),
    'sources':[(r['item'],r['selectedBatches'],r['remainingOutputItems']) for r in m.get('sourceRequests',[])],
    'activities':[(a['process'].split('@')[0],a['batches']) for a in m['acceptedExecution'].get('processes',[]) if any(s in a['process'] for s in ['hoe','extraction','bread'])],
    'steps':[(s['recipe'],s['phase'],s.get('preparationAdmitted'),s.get('materials'),s.get('currentHeat'),s.get('targetHeat')) for s in m['stockExecution'].get('steps',[]) if 'hoe' in s['recipe'] or 'bread' in s['recipe']]}
  rows.append({'town':town,'first':states[0],'last':states[-1],'samples':len(states),'maxSampleGap':max(steps),
   'meanHungry':round(weighted('hungry'),3),'meanZero':round(weighted('zero'),3),'zeroBread':round(sum(t for t,v in zip(steps,states) if not v['bread'])/sum(steps),4),
   'flows':[v[1:] for v in counts if v[0]==town],'firstPlanChanges':[relevant(x) for x in facts],
    'signals':[r for r in events if r[1]==town and any(m in r[3] for m in ('hoe','cobblestone','iron_ingot','raw_iron'))],
   'wear':[ (s['tick'],[(v['item'],v.get('remaining'),v.get('usable'),v.get('carried'),v.get('reserved')) for v in s['hoes']]) for s in states]})
 return dict(side=side,world=load(d/'window.json'),bounds=[lower,upper],gaps=gaps,records=rows)
if __name__=='__main__':
 for side in sys.argv[1:]:
  assert side in sides
  result=summarize(side)
  Path(side+'-measurement.json').write_text(json.dumps(result,indent=2)+'\n')
  for record in result['records']:
   print(record['town'],record['meanHungry'],record['meanZero'],len(record['firstPlanChanges']),[(v[0],v[1],v[2]) for v in record['flows'] if v[0] in ['EXTRACTION','PRODUCTION_OUTPUT','MEAL']][:6])
