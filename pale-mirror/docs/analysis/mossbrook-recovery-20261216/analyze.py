#!/usr/bin/env python3
"""Read retained P0 cuts. Does not contact or mutate the game/runtime."""
import json,sys
from pathlib import Path
root=Path(sys.argv[1])
rows=[json.loads(line) for line in (root/'trade.jsonl').read_text().splitlines()]
valid=[r['diagnostic'] for r in rows if r['diagnostic'].get('status')=='ok']
assert valid and all(d['id']=='settlement:10' and d['worldInstance']=='0203ae44-2db0-4025-bb6e-ed3ca6dfe92a' for d in valid)
transitions=[];last=None
for d in valid:
 a=d.get('productionPreparation',{});key=(d.get('productionPlanSequence'),a.get('choiceGeneration'),a.get('outcome'),a.get('admissionGate'),a.get('continuationGate'))
 if key!=last:
  transitions.append(dict(tick=d['worldTick'],plan=key[0],generation=key[1],outcome=key[2],admission=key[3],continuation=key[4]));last=key
graphs=sorted([json.loads(p.read_text()) for p in root.glob('*graph*.json')],key=lambda g:g['metadata']['worldTick'])
orders=[];effects=[]
for g in graphs:
 for n in g['nodes']:
  if n['kind']=='STATION' and 'bakery' in n['id'] and n['facts'].get('hasSupply'):
   supply=n['facts'].get('supply',{});orders.append(dict(tick=g['metadata']['worldTick'],station=n['id'],supply=supply,operation=n['facts'].get('operation'),worker=n['facts'].get('worker')))
  if n['kind']=='MATERIAL_FULFILLMENT' and n['label']=='minecraft:bread' and n['observation']=='STOCK_EFFECT_APPLIED':
   if n['facts'].get('physicalOutput') not in ['lot:station-station-structure-10-workshop-bakery-74','lot:station-station-structure-10-workshop-bakery-east-1']:
    effects.append(dict(tick=g['metadata']['worldTick'],facts=n['facts']))
unique_effects={e['facts']['identity']+'|'+e['facts']['operation']:e for e in effects}
for e in unique_effects.values():
 if e['facts']['physicalOutput']=='lot:station-station-structure-10-workshop-bakery-192':
  assert e['facts']['quantity']==6 and e['facts']['actualMaterials']=={'minecraft:wheat':18}
result=dict(uniqueNextEffects=list(unique_effects.values()),firstTick=valid[0]['worldTick'],lastTick=valid[-1]['worldTick'],validCuts=len(valid),unavailableCuts=len(rows)-len(valid),transitions=transitions,orders=orders,nextEffects=effects,
 firstInvalidations=[dict(tick=g['metadata']['worldTick'],cut=g['metadata']['firstProductionSourceInvalidation']) for g in graphs if g['metadata'].get('firstProductionSourceInvalidation')])
print(json.dumps(result,ensure_ascii=False,indent=2))
