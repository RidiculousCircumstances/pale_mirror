import json,collections
for k in ('base','candidate'):
 counts=collections.Counter();incl=collections.Counter()
 for e in json.load(open(k+'-samples.json'))['recording']['events']:
  v=e['values']
  if v['sampledThread']['javaName']!='main' or not v['stackTrace']:continue
  seen=[]
  for frame in v['stackTrace']['frames']:
   m=frame['method'];t=m['type']['name']
   if 'model/supply/'not in t:continue
   seen.append(t.split('/')[-1]+'.'+m['name'])
  if seen:counts[seen[0]]+=1;incl.update(set(seen))
 print(k,sum(counts.values()),counts.most_common(5))
 print('incl',[(t,v) for t,v in incl.items() if any(x in t for x in ['Schedule.<init>','Schedule.deliver','Schedule.require','Schedule.work'])])
