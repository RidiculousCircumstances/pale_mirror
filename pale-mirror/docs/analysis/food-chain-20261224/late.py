import json,sys,collections
from pathlib import Path
p=Path(sys.argv[1])
w=json.load(open(p/'window.json'))
print(json.load(open(p/'artifact.json'))['source'],w['start'],w['end'])
for m in map(json.loads,open(p/'production-model.jsonl')):
 assert m['worldInstance']==w['world'] and m['processInstance']==w['process']
 print(m['id'],m['worldTick'],sum(x['unitWearServiceableItems'] for k,x in m['equipmentWear'].items() if k.endswith('_hoe')),sum(x['missingUnits'] for x in m.get('projectedEquipmentDeficits',[]) if x['pool'].startswith('field:')),m['acceptedExecution']['checkpoint'],[k for k,v in m['acceptedExecution']['remaining'].items() if 'hoe' in k and v>0],[s['recipe'] for s in m['stockExecution']['steps'] if 'hoe' in s['recipe']])
