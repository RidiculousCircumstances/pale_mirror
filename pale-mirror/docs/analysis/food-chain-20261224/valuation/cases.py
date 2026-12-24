import json,sys
for label,capacity,stone,iron in [('base',0,0,1),('closed',0,16,16),('open',12000,0,1),('stone',12000,16,1),('iron',12000,0,16),('both',12000,16,16),('local',12000,16,16)]:
 q=json.load(open(sys.argv[1]))
 assert len(q['query']['alternatives'])==1
 b=q['query']['alternatives'][0]['production']['basis']
 assert b['stock'].get('minecraft:cobblestone',0)==0 and b['stock']['minecraft:iron_ingot']==1
 if label!='local':
  if stone:b['stock']['minecraft:cobblestone']=stone
  b['stock']['minecraft:iron_ingot']=iron
 for x in b['local'].values():
  if x['scope']=='station:structure-3-forge':
   assert x['operatingTicks']==0
   x['operatingTicks']=capacity
   if label=='local':x['inputs'].update({'minecraft:cobblestone':stone,'minecraft:iron_ingot':iron-1})
 json.dump(q,open(label+'.json','w'))
for label in ['close','limit','stoneHere','ironHere','west','westOnly','faster']:
 q=json.load(open('both.json'))
 b=q['query']['alternatives'][0]['production']['basis']
 if label=='close':b['haul']['stations']['station:structure-3-forge']=b['haul']['depot']
 if label=='faster':
  for x in b['haul']['couriers'].values():x['blocksPerTick']=1.0
 if label=='limit':q['workLimit']=6000
 if label in ['stoneHere','ironHere']:
  item,n=('minecraft:cobblestone',16) if label=='stoneHere' else ('minecraft:iron_ingot',15)
  b['stock'][item]-=n
  for x in b['local'].values():
   if x['scope']=='station:structure-3-forge':x['inputs'][item]=n
 if label in ['west','westOnly']:
  for x in b['local'].values():
   if x['scope'].endswith('bakery-west'):
    x['inputs']['minecraft:wheat']=3;x['fuels']['minecraft:oak_planks']=2
   if x['scope'].endswith(('bakery','bakery-east')):
    x['inputs'].clear();x['fuels'].clear()
    if label=='westOnly':x['operatingTicks']=0
 json.dump(q,open(label+'.json','w'))
for label in ['grainWest','fuelWest','stone2','stone1','stone4','stone8','noHaul','plainWest']:
 q=json.load(open('base.json' if label=='plainWest' else 'both.json'))
 b=q['query']['alternatives'][0]['production']['basis']
 if label=='noHaul':del b['haul']
 if label.startswith('stone'):
  n=int(label[5:]);b['stock']['minecraft:cobblestone']-=n
  for x in b['local'].values():
   if x['scope']=='station:structure-3-forge':x['inputs']['minecraft:cobblestone']=n
 if label.endswith('West'):
  for x in b['local'].values():
   if label!='fuelWest':
    if x['scope'].endswith('bakery-west'):x['inputs']['minecraft:wheat']=3
    if x['scope'].endswith('bakery-east'):x['inputs'].clear()
   else:
    if x['scope'].endswith('bakery-west'):x['fuels']['minecraft:oak_planks']=2
    if x['scope'].endswith('bakery'):x['fuels'].clear()
 json.dump(q,open(label+'.json','w'))
