import json,sys
from pathlib import Path
p=Path(sys.argv[1])
def read(f):return json.load(open(p/(f+'.json')))
ctx=read('context')
snapshot=read('proposal')['current']
for x in (ctx,snapshot):
 s=next(s for s in x['stations'] if s['station']['id']['value']=='station:structure-3-forge')
 op=s['machine']['operation']
 print(s['revision'],op['recipeId'],op['outputId'],op['transformed'],op['progress'])
a=read('input-1')['query']['alternatives'][0]
b=a['production']['basis']
print('stock',sorted((k,v) for k,v in b['stock'].items() if v))
print('timing',ctx['startTick'],snapshot['tick'],snapshot['window'],read('outcome')['outcome'])
print('local',sorted(set((v['scope'],v['operatingTicks']) for v in b['local'].values())))
d=next(d for d in a['serviceDemands'] if d['key'].startswith('equipment:field:'))
print('options',len(d['optionLimits']),[(m['key'],m['maximum']) for m in d['metrics']])
print('ticks',sorted(set(x['operationTicks'] for x in b['processes'] if 'hoe' in x['product'])))
print('deadline',sorted(set(x['deadline'] for x in a['production']['requests'] if 'hoe' in x['item'])))
