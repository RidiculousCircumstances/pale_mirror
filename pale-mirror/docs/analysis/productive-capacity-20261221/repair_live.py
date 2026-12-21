from daily import *
def read(k):
 return [x for file in sorted(P('.').glob('live5-[0-9]*/'+k+'-decoded.jsonl'))for x in data(file)]
item='lot:station-station-structure-7-forge-1346'
op='production:station-station-structure-7-forge-2206'
alltools=read('exact-equipment')
pid=next(x['pid']for x in alltools if x['seq']==343 and x['value']['change']['target']['subject']['value']==item)
records=[x for x in alltools if x['pid']==pid]
seq={x['seq']:x['value']['change'] for x in records}
assert [seq[i]['_type']for i in range(343,351)]==['Reserve','Prepared','Applied','Release','Reserve','Prepared','Applied','Closed']
before=seq[343]['expectedItem'];after=seq[344]['after']
assert seq[344]['claim']==seq[343] and seq[345]['request']==seq[344] and seq[346]['reservation']==seq[343]['operation']
assert before['id']['value']==item==after['id']['value']and seq[347]['expectedItem']==after
assert seq[350]['applied']and seq[350]['request']['source']['direction']=='TAKE'
assert all(seq[i]['_type']=='WorkUsed' and seq[i]['use']['before']['condition']['damage']==124+i-351 for i in range(351,356))
proof=dict(item=item,operation=op,before=before,after=after,equipment=[],station=[],household=[],production=[])
for x in records:
 q=x['value']['change']
 proof['equipment'].append(dict(seq=x['seq'],action=q['_type'],time=x['time'],kind=q.get('operation',{}).get('kind'),wear=(q.get('use')or{}).get('wear'),job=((q.get('effect')or{}).get('activity',{}).get('execution',{}).get('activityOwnerId',{}).get('value'))))
for x in read('production-station'):
 v=x['value'];m=v['machine'];job=m.get('operation')
 if not job or job['id']['value']['value']!=op:continue
 assert job['outputId']['value']==item
 if job['transformed']:
  assert seq[345]['completed']==job
  material=job['inputCustody']['materialsInput']['lots']
  proof['material']=material
  assert material=={'SubjectId[value=lot:station-station-structure-7-smeltery-404]':1}
  account=next(q['value'] for q in data('after-stock-72000/fungible-stock-final.jsonl') if q['value']['owner']['subject']['value']=='settlement:7')
  proof['kind']=account['resources']['lots'][next(iter(material))]['itemKind']
 proof['station'].append(dict(seq=x['seq'],time=x['time'],operation=job['id']['value']['value'],tick=(job.get('progress')or{}).get('evaluatedAtTick'),pending=bool(v['pending']),transformed=job['transformed']))
assert sum(x['transformed'] for x in proof['station'])==1
for x in read('settlement-household'):
 v=x['value'];q=v['person'].get('production')or{}
 if op not in str(q):continue
 m=q.get('maintenance')or{};trip=m.get('transport')or{}
 proof['household'].append(dict(seq=x['seq'],actor=v['resident']['value'],tick=q['changedAt'],stage=q['stage'],delivered=m.get('delivered'),reservation=bool(trip.get('reservation')),request=(trip.get('request')or{}).get('_type')))
for f in sorted(P('.').glob('v5/check*-towns.jsonl')):
 q=next(x for x in data(f)if x['kind']=='production_model'and x['id']=='settlement:7')
 proof['production'].append(dict(tick=q['worldTick'],wheat=q['cultivationExecution']['cumulativeOutput']['WHEAT_FIELD'],jobs=q['cultivationExecution']['jobs']))
print('station events',len(proof['station']),'household',len(proof['household']),'wear',sum(z.get('wear')or 0 for z in proof['equipment']),'wheat',proof['production'])
P('repair-live.json').write_text(json.dumps(proof,indent=2)+'\n')
other='lot:station-station-structure-9-forge-1139'
order='production:station-station-structure-9-forge-2342'
prior=[r for r in csv.DictReader(open('after-repairs.csv'))if r['target']==other and r['operation'].endswith('-2267')]
assert len(prior)==19
oid=next(x['pid']for x in alltools if order in str(x['value']))
events={x['seq']:x['value']['change']for x in alltools if x['pid']==oid}
assert [events[k]['_type']for k in range(643,651)]==['Reserve','Prepared','Applied','Release','Reserve','Prepared','Applied','Closed']
assert events[643]['expectedItem']['id']['value']==events[644]['after']['id']['value']==other
assert events[645]['request']==events[644]and events[646]['reservation']==events[643]['operation']
assert events[647]['expectedItem']==events[644]['after']and events[650]['applied']
jobs=[x['value']['machine']['operation']for x in read('production-station')if order in str(x['value'])and (x['value']['machine']['operation']or{}).get('transformed')]
assert jobs==[events[645]['completed']]
proof['other']=dict(item=other,oldCycles=len(prior),oldOperation=prior[0]['operation'],operation=order,before=events[643]['expectedItem'],after=events[644]['after'],tick=jobs[0]['progress']['evaluatedAtTick'],material=jobs[0]['inputCustody']['materialsInput']['lots'],events={k:events[k]['_type']for k in range(643,651)})
P('repair-live.json').write_text(json.dumps(proof,indent=2)+'\n')
