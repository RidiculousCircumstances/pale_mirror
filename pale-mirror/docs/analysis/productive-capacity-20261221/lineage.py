from daily import *
import csv
def bind(s):
 def records(k):
  paths=([P('logs-before1/'+k+'-decoded.jsonl')] if s=='before' else [])+sorted(P('.').glob(s+'-[0-9]*/'+k+'-decoded.jsonl'))
  seq={}
  for f in paths:
   for x in data(f):
    if x['seq']<=seq.get(x['pid'],0): continue
    seq[x['pid']]=x['seq']
    yield x
 start=2571203 if s=='before' else 2667203
 fresh={x['item']:x for x in csv.DictReader(open('first-use.csv')) if x['version']==s or(s=='after'and x['version']=='warm')}
 work={};grains={};baked={};meals=defaultdict(list)
 for x in data(s+'/archive/events.jsonl'):
  if not x.get('confirmed')or not start<=x['tick']<start+1796:continue
  if x['kind']=='result'and x['item']=='minecraft:wheat'and x.get('effect_correlated'):
   grains.setdefault(x['lot'],{})[x['result_key']]=x
  if x['kind']=='operation':work[x['result_key']]=x
 tools={}
 for x in records('exact-equipment'):
  q=x['value'].get('change')or{}
  if q.get('_type')!='WorkUsed':continue
  effect=q['effect'];key=effect['intent']
  if key not in work:continue
  e=effect['activity']['execution']
  assert e['activityOwnerId']['value']==work[key]['execution']and e['actorId']['value']==work[key]['resident']
  tools[key]=q['use']['before']['id']['value']
 for x in records('production-station'):
  m=x['value']['machine'];op=m.get('operation')
  if not op or not op['transformed'] or 'bread'not in op['recipeId']['value']:continue
  bread=op['outputId']['value'];lots={k[16:-1]:n for k,n in op['inputCustody']['lots'].items()}
  if bread in baked or not lots.keys()&grains.keys():continue
  fire=m.get('combustion')or{}
  baked[bread]=(op,lots,fire)
 prior={}
 for x in records('settlement-household'):
  q=x['value'];person=q['person'];who=q['resident']['value'];m=person.get('meal')
  last=prior.get(who);prior[who]=(x['seq'],person)
  if not m or m['stage']!='CLEARING'or not last or person['mealsConsumed']!=last[1]['mealsConsumed']+1 or person['nutrition']['lastEvaluatedTick']!=m['phaseAt']:continue
  portion=m['activity']['portion'];nut=person['nutrition']['satietyUnits'];vol=sum(portion['lotQuantities'].values())
  for k,n in portion['lotQuantities'].items():
   bread=k[16:-1]
   if bread not in baked:continue
   meals[bread].append((m['phaseAt'],who,n,nut,last[1]['nutrition']['satietyUnits'],vol))
 out=[];spent=Counter()
 for bread,(op,lots,fire)in baked.items():
  assert sum(lots.values())==op['inputQuantity']and sum(n for t,a,n,*_ in meals[bread])<=op['outputQuantity']
  for k,n in lots.items():
   if k not in grains:continue
   group=sorted(grains[k].values(),key=lambda g:g['tick'])
   g=group[0];intent=g['work_result_key'].split('/')[-1];tool=tools.get(intent,'')
   assert all(v['resident']==g['resident']and v['execution']==g['execution']for v in group)
   if k!='lot:crop-'+intent:continue
   qty=sum(v['quantity']for v in group)
   spent[k]+=n
   out.append(dict(version=s,town=g['settlement'],harvest=g['tick'],worker=g['resident'],grant=g['execution'],work=intent,tool=tool,manufactured=fresh.get(tool,{}).get('completedTick'),grain=k,harvested=qty,spent=n,knownOfInput=sum(v for j,v in lots.items()if j in grains),inputQty=op['inputQuantity'],oven=op['stationId']['value'],bake=op['progress']['evaluatedAtTick'],fuel=fire.get('itemKind'),lit=fire.get('startedAtTick'),burnsTo=fire.get('endsAtTick'),bread=bread,outputQty=op['outputQuantity'],meals=json.dumps(meals[bread])))
 print(s,'work',Counter(x['outcome']for x in work.values()),'linked tools',len(tools),'harvest',sum(y['quantity']for x in grains.values()for y in x.values()),'baked grain',sum(spent.values()),'bakes',len(baked),'servings',sum(n for q in meals.values() for t,a,n,*_ in q),'links',len(out),'new',sum(bool(q['manufactured'])for q in out))
 return out
if __name__=='__main__':save('lineage',[r for s in ('before','after') for r in bind(s)])
