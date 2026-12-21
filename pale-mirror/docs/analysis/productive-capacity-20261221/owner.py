from daily import *
import subprocess,time
def dayrows(s,start,end,offset=0):
 epoch=float(sys.argv[4])
 towns=defaultdict(Counter)
 houses=defaultdict(set)
 def rows(k):
  last={}
  for f in sorted(P('.').glob(s+'-[0-9]*/'+k+'-decoded.jsonl')) if s!='before' else [P('logs-before1/'+k+'-decoded.jsonl')]+sorted(P('.').glob(s+'-[0-9]*/'+k+'-decoded.jsonl')):
   for x in data(f):
    if not epoch+offset*1200<=float(x['time'])<epoch+3600:continue
    pid=x['pid']
    if x['seq']<=last.get(pid,0):continue
    if pid in last and x['seq']>last[pid]+1:holes[k]+=x['seq']-last[pid]-1
    last[pid]=x['seq'];yield x['value']
 holes=Counter();ops=set();oven=set();phys=set();born=set();food={};meals=set()
 for x in rows('production-station'):
  op=x['machine']['operation']
  if not op or not op['transformed']:continue
  uid=op['id']['value']['value'];t=op['progress']['evaluatedAtTick']
  if uid in ops or not start+offset*24000<=t<end:continue
  ops.add(uid);h=op['initiator']['settlementId']['value'];k=op['recipeId']['value'];c=towns[h]
  if 'bread'in k:
   c['bakes']+=1;c['bread']+=op['outputQuantity'];c['grainInput']+=op['inputQuantity'];food[op['outputId']['value']]=h
  if 'hoe'in k:
   key='repairs' if 'repair'in k or 'maintenance'in k else 'manufactures'
   c[key]+=1;born.add(op['outputId']['value']);print(s,h,t,k,op['outputId']['value'])
 a,b=index(s,offset);l=(end-start)//24000;d,e=index(s,l)
 for x in rows('settlement-household'):
  p=x['person'];m=p['meal'];r=x['resident']['value']
  if not m or m['stage']!='CLEARING':continue
  counter=p['mealsConsumed']
  if not a[r]['mealsConsumed']<counter<=d[r]['mealsConsumed']or(r,counter)in meals:continue
  if p['nutrition']['lastEvaluatedTick']!=m['phaseAt']:continue
  meals.add((r,counter));c=towns[a[r]['owner']];portion=m['activity']['portion']
  units=sum(portion['lotQuantities'].values())
  c['identifiedMeals']+=1;c['units']+=units;c['nutrition']+=units*portion['nutritionPerItem']
  c['fromObservedBakes']+=sum(n for k,n in portion['lotQuantities'].items()if k[16:-1] in food)
  c[portion['itemKind']]+=units
 loans={};returned=set();worked=set();hands=defaultdict(set);uses=defaultdict(set);newUse=set()
 for v in rows('exact-equipment'):
  q=v.get('change') or {}
  if v['_type']=='Initialized':
   eq=v['initial']['lastItem']
   if eq['itemKind'].endswith('_hoe'):
    towns[eq['economicOwnerId']['value']]['admittedBirths']+=1;born.add(eq['id']['value'])
  if q.get('_type')=='WorkUsed':
   u=q['use'];item=u['before']
   if not item['itemKind'].endswith('_hoe'):continue
   h=item['economicOwnerId']['value'];c=towns[h];uid=item['id']['value']
   c['usedWear']+=u['wear'];uses[h].add(uid);ex=q['effect']['activity']['execution']
   worked.add(ex['activityOwnerId']['value']);hands[h].add(ex['actorId']['value'])
   if uid in born:newUse.add(uid)
  elif q.get('_type')=='Closed' and q['applied']:
   request=q['request'];src=request.get('source',{});ex=request['activity']['execution']
   if ex['activityKind']!='FIELD_HARVEST':continue
   h=src['item']['economicOwnerId']['value'];j=ex['activityOwnerId']['value']
   if src['direction']=='TAKE':
    loans[j]=h;towns[h]['pickups']+=1
   if src['direction']=='PLACE':
    returned.add(j);towns[h]['returns']+=1
 out=[]
 for i in range(1,13):
  h='settlement:'+str(i);c=towns[h]
  c['toolsUsed']=len(uses[h]);c['peopleUsing']=len(hands[h]);c['newToolsUsed']=len(uses[h]&newUse)
  c['matchedReturns']=sum(k in returned for k,v in loans.items()if v==h)
  c['returnsWithoutWear']=sum(k in returned and k not in worked for k,v in loans.items()if v==h)
  c['meals']=sum(d[k]['mealsConsumed']-v['mealsConsumed'] for k,v in a.items() if v['owner']==h)
  out.append(dict(version=s,town=i,**c))
 total=sum(towns.values(),Counter());out.append(dict(version=s,town=0,**total));print('holes',holes,'region',total);save(s+'-owner'+str(offset),out)
if __name__=='__main__':dayrows(sys.argv[1],int(sys.argv[2]),int(sys.argv[3]),int(sys.argv[5]))
