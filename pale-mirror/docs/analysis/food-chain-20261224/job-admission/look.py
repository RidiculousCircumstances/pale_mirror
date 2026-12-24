import os,json
for m in map(json.loads,open(os.environ['z']+'/production-model.jsonl')):
 if m['id']!='settlement:3':continue
 print(m['worldTick'],m.get('projectedEquipmentDeficits',[{}])[0],[(x['item'].split(':')[-1],x.get('remaining'),x.get('status')) for x in m['sourceRequests']],[(x['process'].split(':')[-1],x['batches']) for x in m.get('productionDecisionProcesses',[]) if 'hoe' in x['process'] or 'extraction' in x['process']],[(x['recipe'].split(':')[-1],x['phase']) for x in m['stockExecution']['steps'] if 'hoe' in x['recipe']])
