from pathlib import Path
from collections import Counter
import json
D=Path('../equipment-recovery-20261220')
for f in ('before','prepare','forge','after'):
 file=next((D/f/'source').glob('*events.jsonl'))
 ev=sorted([x for x in map(json.loads,file.open()) if x['component']in('production-checkpoint','station-order','economic-allocation','production-release')],key=lambda x:x['sequence'])
 release={};receipts={};steps={};drops=[];adm=[]
 for x in ev:
  v=x['facts'];s=x['settlement'];k=x['component']
  if k=='production-release':release.setdefault(v['intentKey'],(v['resultKey'],x['sequence']))
  if k=='production-checkpoint'and x['phase']=='ACCEPTED':
   key=s,x['revision'];assert key not in receipts;receipts[key]=v
  if k=='economic-allocation' and x['phase']=='ADMITTED':steps[s,v['sequence']]=v['steps']
  if k=='station-order':(drops if x['phase']=='WITHDRAWN' else adm).append(x)
 c=Counter();rc=Counter();per=Counter()
 for x in drops:
  v=x['facts'];s=x['settlement'];n=v['observedPlanSequence'];r=receipts.get((s,n),{})
  reason=r.get('checkpoint','?');c[reason,r.get('continuation')]+=1
  rc[reason,v['recipe'][12:]]+=1
  if 'hoe'in v['recipe'] or 'repair'in v['recipe']:print('detail',f,s,n,v['orderSequence'],v['recipe'][12:],reason,steps.get((s,n)),r.get('remaining',{}).get('pale_mirror:bread'))
  if not steps.get((s,n),-1):c['empty',reason]+=1
  if reason=='LOCAL_RENEWAL':
   per[s]+=1
   if 'DOMESTIC_EVENT_REFINEMENT'in r.get('pending',[]):c['pending']+=1
  if 'hoe'in v['recipe'] or 'repair'in v['recipe']:rc[reason]+=1
  nxt=next((y for y in adm if y['sequence']>x['sequence'] and y['facts']['station']==v['station']),None)
  if nxt and nxt['facts']['recipe']==v['recipe']:
   c['same',reason]+=1
   m=nxt['facts'].get('observedPlanSequence');new=receipts.get((s,m),{})
   if r.get('resultKey')and release.get(nxt['facts']['intentKey'],(None,0))[0]==r['resultKey'] and release[nxt['facts']['intentKey']][1]>x['sequence']:c['sameKey',reason]+=1
   if r.get('resultKey')and release.get(nxt['facts']['intentKey'],(None,0))[0]==r['resultKey'] and release[nxt['facts']['intentKey']][1]>x['sequence']:print('same',f,s,n,v['orderSequence'],m,nxt['facts']['orderSequence'],v['recipe'][12:],new.get('checkpoint'),new.get('continuation'),r['resultKey'].split('/')[-1])
 print(f,'receipts',Counter((v['checkpoint'],v['continuation']) for v in receipts.values()),'withdrawn',c,'repairs/hoes',rc,'localTowns',len(per))
