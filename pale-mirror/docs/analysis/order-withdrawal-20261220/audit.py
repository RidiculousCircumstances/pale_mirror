from pathlib import Path
from collections import defaultdict,Counter
import json,datetime,hashlib
D=Path('../equipment-recovery-20261220')
def rows(path):return map(json.loads,(D/(path+'.jsonl')).open())
events=defaultdict(dict)
for k in ['mid','midway','four','five','six','post','last']:
 for p,n,t,x in rows(k+'-db/production-station-events'):
  m=x['machine']; station=m['stationId']['value'];o=m['operation'];z=x['supply']
  entry=(t,(z['sequence'],z['recipe']['value'][12:],z['output']['value']) if z else None,(o['outputId']['value'],o['transformed'],o['recipeId']['value'][12:])if o else None,bool(x['worker']),bool(x['pending']))
  assert events[station].setdefault(n,entry)==entry
lo='2026-12-20 12:09:02';hi='2026-12-20 12:17:44'
out=[];gaps=[]
for s,es in events.items():
 prev=None
 for n,(t,z,o,w,q) in sorted(es.items()):
  if not lo<=t<hi:continue
  if prev and n!=prev+1:gaps.append((s,prev,n))
  prev=n
  if not z or z[0]!=n:continue
  i,r,id=z;state='open';walk=w;pending=q;u=t
  for j in range(n+1,max(es)+1):
   if j not in es:state='gap';break
   if es[j][0]>=hi:break
   u,v,a,b,c=es[j]
   if a and a[0]==id and a[2]==r:
    state='finished' if a[1] else 'started'
    if a[1]:break
   elif state=='started':state='interrupted';break
   elif not v or v!=z:
    state='removed' if not v else 'changed';break
   else:walk|=b;pending|=c
  out.append((int(s.split('-')[1]),s,i,r,state,t[11:23],u[11:23],walk,pending))
print('stations',len(events),'gaps',len(gaps),gaps[:3])
for k in ('all','bread','tools','hoe','repair'):
 subset=[x for x in out if k=='all' or k=='tools' and x[3].startswith(('make_','repair_')) or k in x[3]]
 print(k,Counter(x[4]for x in subset),Counter(x[0]for x in subset if x[4]=='removed'),sum(x[7]for x in subset if x[4]=='removed'))
print('removed',Counter(x[3]for x in out if x[4]=='removed'))
for row in sorted(out):
 if row[0]==7 and 'forge' in row[1]:print(row)
json.dump(sorted(out),open('orders.json','w'))
seen={}
for f in ('before','prepare','forge','after'):
 data=next((D/f/'source').glob('*events.jsonl'))
 orders=[json.loads(line)for line in data.open()if '"component":"station-order"' in line]
 dropped=[x for x in orders if x['phase']=='WITHDRAWN']
 ids={(x['facts']['station'],x['facts']['orderSequence'])for x in dropped}
 observed={(s,i)for _,s,i,r,state,*_ in out if state=='removed'}
 print(f,len(ids),len(ids&observed),Counter(x['reason']for x in dropped))
 if f!='before':seen.update({(x['facts']['station'],x['facts']['orderSequence']):x['facts']['observedPlanSequence']for x in dropped})
print('confirmed',len(seen),[i for i in seen.items() if 'structure-7-forge'in i[0][0]])
for k,es in events.items():
 for n,(t,z,o,w,q) in es.items():
  if lo<=t<hi and z and z[0]>n:raise Exception()
print('sameStationNext')
for k in ('all','hoe','repair'):
 q=Counter()
 for h,s,i,r,state,t,u,w,pend in out:
  if state!='removed' or k!='all' and k not in r:continue
  nxt=min((a for a in out if a[1]==s and a[2]>i),default=None)
  if not nxt:q['noNext']+=1;continue
  if any(n not in events[s] for n in range(i,nxt[2]+1)):q['gap']+=1;continue
  q['sameRecipe' if nxt[3]==r else 'different']+=1
  if nxt[3]==r and nxt[4]=='removed':q['repeatRemoved']+=1
 print(k,q)
for (s,i),plan in seen.items():
 if (s,i)not in observed:print('absent',s,i,[(n,v[0],str(v[1])[:40])for n,v in events[s].items() if abs(n-i)<=1])
for row in sorted(out):
 h,s,i,r,state,t,u,w,pend=row
 if h==2 and 'forge' in s and 'repair' in r:
  print(i,r,events[s][i][1][2],seen.get((s,i)),t,u)
