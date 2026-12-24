from pathlib import Path
import tempfile,sys,subprocess,json,csv,collections as c
base=Path('/home/rd/proj/pale-mirror-work')
s=base/'settlement-scaling-20261223'
cli=base/'economic-execution-20261222/code/pale-mirror/tools/labour-observatory/labour.py'
three=base/'production-continuity-20261223/three/long-candidate'
for folder in [s/('f11-recovery-'+k)/'regional-review' for k in ['control','candidate-v2','repeat-control','repeat-candidate']]+[three/n for n in ['late-trace-11','late-trace-21','late-trace-28','clearwater-late-choice','clearwater-late-choice-retry']]:
 manifest=json.load(open(folder/'archive/manifest.json'))
 assert manifest['identity']['incarnation']=='56db3b76-36c1-483d-9c86-4379c621cd5d'
 a,b=manifest['window'].values()
 with tempfile.TemporaryDirectory(dir=s/'food-study') as temp:
  out=Path(temp)/'data'
  subprocess.run([sys.executable,cli,'report',folder/'archive','--out',out],check=True,stdout=subprocess.DEVNULL)
  print(folder.parent.name,folder.name,a,b,(out/'summary.txt').read_text().splitlines()[1].split('source: ')[-1])
  def read(name):return list(csv.DictReader(open(out/(name+'.csv'))))
  time=read('timeline');dec=read('decision_evidence')
  for town in read('settlements'):
   name=town['settlement'];v=c.Counter();w=c.Counter()
   for x in time:
    if x['settlement']!=name:continue
    n=float(x['end'])-float(x['start']);v[x['domain']]+=n
    if x['domain']=='NO_CURRENT_GRANT':w[x['availability']]+=n
   assert abs(v.total()-float(town['calendar_ticks']))<0.01 and abs(v['NO_CURRENT_GRANT']-w.total())<0.01
   print(name,'scheduled',town['scheduled_ticks'],'total',town['calendar_ticks'],'concurrent',*[round(v[k]/(b-a),2) for k in ('FIELD_HARVEST','COURIER','PRODUCTION','FORESTRY','EXTRACTION','NO_CURRENT_GRANT','UNKNOWN')],'vacancy',*[round(w[k]/(b-a),2) for k in ('AVAILABLE','UNAVAILABLE','UNKNOWN')])
   if folder.name=='regional-review':
    models=[x for x in map(json.loads,open(folder.parent/'production-model.jsonl')) if x['id']==name and a<=x['worldTick']<b]
    assert all(m['processInstance']==manifest['identity']['process'] for m in models)
    print('hoes',[(m['worldTick'],{k:v['unitWearServiceableItems'] for k,v in m['equipmentWear'].items() if k.endswith('_hoe')}) for m in models])
    print('phases',[(k,round(sum(float(x['ticks']) for x in read('domain_phases') if x['settlement']==name and x['domain']==dom and x['phase']==k)/(b-a),2)) for dom,k in [('COURIER','ROUTE_TIMER:TO_SOURCE'),('COURIER','ROUTE_TIMER:TO_DESTINATION'),('FIELD_HARVEST','WORK')]])
   obs=[(x['source'],x['reason'],json.loads(x['observed_inputs'])) for x in dec if x['settlement']==name]
   staff=[i for k,r,i in obs if k=='staffing-allocation' and 'demands' in i]
   if staff:
    print('target ranges',[(kind,min(seq),max(seq)) for kind in ['AGRICULTURE','PRODUCTION','EXTRACTION','LOGISTICS'] if (seq:=[j['target'] for i in staff for j in i['demands'] if j['kind']==kind])], 'last',*[staff[-1].get(k) for k in ['capturedAtTick','fieldActionableCells','fieldWorkTicks','activeFieldWorkers']])
   print('field',c.Counter(r for k,r,i in obs if k=='field-selection'),'mining',c.Counter(r for k,r,i in obs if k=='mining-selection'))
   supply=[i['remainingBatches'] for k,r,i in obs if k=='production-supply' and 'remainingBatches' in i]
   print('supply',len(supply),{kind:sum(any(kind in key and n>0 for key,n in z.items()) for z in supply) for kind in ['stone_extraction','iron_extraction','coal_extraction','bread']})
