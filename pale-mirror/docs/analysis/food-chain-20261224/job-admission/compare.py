from packet import *
import sqlite3,collections as c
for run in ['control','candidate-v2','repeat-control','repeat-candidate']:
 f=pathlib.Path(os.environ['s'])/('f11-recovery-'+run)
 db=sqlite3.connect((f/'economy.sqlite').as_uri()+'?mode=ro',uri=True)
 for i in range(1,4):
  town='settlement:'+str(i); models=[m for m in map(json.loads,open(f/'production-model.jsonl')) if m['id']==town and 724906<m['worldTick']<=730301]
  assert all(m['worldInstance']==read('context')['incarnation'] for m in models)
  requests=c.Counter(x['item'][10:] for m in models for x in m['sourceRequests'] if x['producerKind']=='EXTRACTION')
  flows=db.execute("select tick,item,quantity from flows where town=? and tick>724906 and tick<=730301 and (category='EXTRACTION' and item in ('minecraft:coal','minecraft:raw_iron','minecraft:cobblestone') or category='PRODUCTION_OUTPUT' and item like '%_hoe') order by tick",(town,)).fetchall()
  jobs=[(t,j['actor'],j['phase']) for t,v in db.execute("select tick,body from samples where tick>724906 and tick<=730301 order by tick") for j in json.loads(v)['jobs'] if j['town']==town and j['kind']=='EXTRACTION']
  print(run,town,len(models),requests,flows,'jobs',len(jobs),jobs[:1],jobs[-1:])
 for file in sorted((f/'clearwater-choice/source').glob('choice-*/input-*.json')):
  raw=json.load(open(file))
  if raw['kind']!='PORTFOLIO':continue
  p=raw['query']['alternatives'][0]['production']
  print(file.name,sorted(set(x['deadline'] for x in p['requests'] if 'stone_hoe' in x['item'])),[(x['firstOutputDelayTicks'],x['operationTicks']) for x in p['basis']['processes'] if x['product']=='minecraft:cobblestone'])
