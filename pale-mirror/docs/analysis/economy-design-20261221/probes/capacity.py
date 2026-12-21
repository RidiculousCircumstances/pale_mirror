from flows import sql
from look import models
from daily import save
import re,csv,collections as c,json,glob,subprocess
e='../chain-review-20261221/'
z=c.defaultdict(c.Counter);ov=c.defaultdict(set);used=c.defaultdict(set)
for l in open(glob.glob(e+'b/source/*events.jsonl')[0]):
 if 'station-readiness'in l and 'bakery' in l:
  x=json.loads(l);ov[int(x['settlement'][11:])].add(x['reference'])
for t,k,m,q,id in sql("select town,item,category,quantity,id from flows where world=? and tick>=3168000 and tick<3192000 and (category='FUEL' or (item='minecraft:bread' and category='PRODUCTION_OUTPUT'))"):
 h=int(t[11:]);station=re.search(r'value=(station:[^\]]+)',id)[1]
 if m=='FUEL':
  z[h]['otherFuel' if 'bakery' not in station else 'logFuel' if k.endswith('_log')else 'coal' if k.endswith('coal') else 'boards']+=q
 else:
  assert station in ov[h]
  used[h].add(station);z[h]['baked']+=q;z[h]['lots']+=1;z[h]['single']+=q==1
land={int(l.split()[0]):int(l.split()[1])for l in subprocess.check_output(['python3','land.py','b-stock-0'],cwd=e,text=True).splitlines()}
for l in open(e+'b0.jsonl'):
 x=json.loads(l);z[int(x['owner'][11:])]['metabolism']+=x['nutritionMetabolismPermille']
inv={int(r['town']):r for r in csv.DictReader(open(e+'inventory.csv')) if r['version']=='b' and r['offset']=='0'}
rows=[]
for row in list(csv.DictReader(open(e+'b-outcome.csv')))[1:]:
 h=int(row['town']);a=z[h];assert a['baked']==int(row['baked'] or 0)
 demand=a.pop('metabolism')/500
 grain=demand*3
 rows.append(dict(town=h,need=demand,cells=land[h],grainNeeded=round(grain,3),harvest=row['wheat'],wearAvailable=inv[h]['wearAboveReserve'],ovensSeen=len(ov[h]),ovensUsed=len(used[h]),**a))
save('capacity',rows)
print(sum(r['need'] for r in rows),sum(r['cells'] for r in rows),sum(map(len,used.values())),sum(z.values(),c.Counter()))
