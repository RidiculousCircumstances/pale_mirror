import json,sys
for ticks in [0,148,149,298,12000,96000]:
 q=json.load(open(sys.argv[1]))
 a=q['query']['alternatives'][0];p=a['production']
 def change(v):
  if isinstance(v,dict):
   if v.get('scope')=='station:structure-3-forge' and 'operatingTicks' in v:
    assert v['operatingTicks']==0
    v['operatingTicks']=ticks
   for w in v.values():change(w)
  elif isinstance(v,list):
   for w in v:change(w)
 change(q)
 json.dump(q,open(f'forge{ticks}.json','w'))
