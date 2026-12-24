import statistics as st
from pathlib import Path
import sqlite3,json,collections as c,sys
root=Path(sys.argv[1])
db=sqlite3.connect((root/'window.sqlite').as_uri()+'?mode=ro',uri=True)
for town in ['settlement:1','settlement:2','settlement:3']:
 for d in [1,2]:
  lo=3301+240000*d
  a=c.Counter()
  latency=c.defaultdict(list)
  for item,cat,n in db.execute("select item,category,sum(quantity) from flows where town=? and tick>? and tick<=? and item in ('minecraft:cobblestone','minecraft:iron_ingot','minecraft:raw_iron') and category!='LOCAL_SUPPLY' group by 1,2",(town,lo,lo+240000)):a[item[10:],cat]=n
  for m in map(json.loads,open(root/'production-model.jsonl')):
   if m['id']!=town or not lo<m['worldTick']<=lo+240000:continue
   for x in m.get("productionSourceOptions",[]):
    if x["product"].endswith(("cobblestone","raw_iron")):latency[x["product"]].append(x["firstOutputDelayTicks"])
   for key,field in [('productionSourceOptions','product'),('productionDecisionProcesses','product'),('sourceRequests','item')]:
    a[key]+=int(key in m)
    for item in ['cobblestone','raw_iron']:
     if any(x.get(field)=='minecraft:'+item for x in m.get(key,[])):a[key,item]+=1
   a['truncated']+=int(m.get('productionSourceOptionsTruncated',False))
  print(town,d,dict(a))
  print("first output",[(key,st.median(v)) for key,v in sorted(latency.items())])
