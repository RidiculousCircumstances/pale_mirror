import json,sqlite3,sys
from pathlib import Path
p=Path(sys.argv[1])
meta=json.load(open(p/'window.json'))
d=sqlite3.connect((p/'window.sqlite').resolve().as_uri()+'?mode=ro',uri=True)
for m in map(json.loads,open(p/'production-model.jsonl')):
 t=m['worldTick']
 if not 610000<t<642000 or m['id']!='settlement:2':continue
 assert meta['world']==m['worldInstance'] and meta['process']==m['processInstance']
 x=json.loads(d.execute('select body from samples where tick<=? order by tick desc limit 1',(t,)).fetchone()[0])
 def n(key):return sum(v['unclaimedWarehouse'] for v in x['stocks'] if v['town']==m['id'] and v['item'].endswith(key))
 def wear(key):return sum(v['unitWearServiceableItems'] for k,v in m['equipmentWear'].items() if k.endswith(key))
 print(t,x['tick'],wear('_hoe'),wear('_axe'),n('_log'),n('_planks'),n('cobblestone'),n('stick'),[k.split(':')[-1] for k,v in m['acceptedExecution']['remaining'].items() if v and ('axe' in k or 'hoe' in k) and 'forestry' not in k],[(s['recipe'],s['phase']) for s in m['stockExecution']['steps'] if 'forge' in s['producer']])
for row in d.execute("select tick,category,item,quantity from flows where town='settlement:2' and tick between 610000 and 642000 and id like '%forge%' order by tick"):print(*row)
for row in d.execute("""select tick,category,item,quantity,id from flows where town='settlement:2'
 and tick between 612173 and 631039 and (item like '%planks' or item like '%log')
 and category!='FUEL' order by tick"""):print(*row[:4],row[4].split('/LOCAL_SUPPLY')[0][-55:])
