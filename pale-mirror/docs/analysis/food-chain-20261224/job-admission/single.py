from packet import *
for typ in ['all','repair_stone_hoe','stone_hoe','breadRepair','breadMake']:
 for deadline in [7976,96000]:
  q=read('input-1');p=q['query']['alternatives'][0]['production']
  for x in p['requests']:
   if 'stone_hoe' in x['item']:x['deadline']=deadline
  if typ!='all':
   target={'breadRepair':'repair_stone_hoe','breadMake':'stone_hoe'}.get(typ,typ)
   x=next(x for x in p['requests'] if x['item'].split(':')[-1]==target)
   p['requests']=[r for r in p['requests'] if r is x or typ.startswith('bread') and r['item']=='minecraft:bread'];x['maximum']=1
  json.dump(q,open(typ+str(deadline)+'.json','w'))
for n in [1,16,48,64,72,100]:
 q=json.load(open('breadRepair96000.json'))
 for x in q['query']['alternatives'][0]['production']['requests']:
  if x['item']=='minecraft:bread':x['maximum']=n
 json.dump(q,open('cap'+str(n)+'.json','w'))
for label in ['cap64','cap72','all96000','repair_stone_hoe96000']:
 for period in [8815,20815]:
  q=json.load(open(label+'.json'))
  for x in q['query']['alternatives'][0]['production']['basis']['processes']:
   if x['id'].endswith('stone_extraction'):
    assert x['operationTicks']==39487
    x['operationTicks']=period
  json.dump(q,open(label+'period'+str(period)+'.json','w'))
