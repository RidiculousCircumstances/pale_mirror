from pathlib import Path
from collections import Counter
import json
D=Path('../equipment-recovery-20261220')
for f in ('before','prepare','forge','after'):
 data=next((D/f/'source').glob('*events.jsonl'))
 events=sorted([x for x in map(json.loads,data.open())if x['component']in ('station-order','cargo-receiving-policy','transfer')],key=lambda x:x['sequence'])
 c=Counter();res=[]
 for i,x in enumerate(events):
  v=x['facts']
  if x['component']!='transfer' or v['direction']!='TAKE' or x['reason']!='APPLIED' or not v.get('economicUse'):continue
  e=v['economicUse'];c['take']+=1;drop=None;div=None
  for y in events[i+1:]:
   z=y['facts']
   if y['component']=='station-order' and v.get('intentKey') and z['intentKey']==v['intentKey']:
    if y['phase']=='ADMITTED':break
    if y['phase']=='WITHDRAWN':drop=y
   if y['execution']!=x['execution'] or y['actor']!=x['actor']:continue
   if y['component']=='cargo-receiving-policy' and y['phase']=='SELECT_RECEIVER' and z['container'] in e['destination'] and drop:div=y
   if y['component']=='transfer' and z['direction']!='TAKE' and y['reason']=='APPLIED':break
  else:y=None
  if drop:
   c['withdrawn']+=1
   if div:
    c['redirect']+=1
    ret=bool(y and y['component']=='transfer' and y['facts']['container']==v['container'] and y['facts']['item']==v['item'] and y['facts']['lots']==v['lots'])
    if ret:c['returned']+=1
    res.append((x['actor'],x['execution'].split('-')[-1],v['lots'],drop['facts']['recipe'],drop['facts']['orderSequence'],ret))
 print(f,c,res[:10])
