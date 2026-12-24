import csv,statistics as stats,sys,json,sqlite3
from pathlib import Path
rows=list(csv.DictReader(open('audit.csv')))
for part in ('mid','day'):
 for start,end in [(10,19),(20,29),(30,30)]:
  ss=[x for x in rows if x['part']==part and start<=int(x['day'])<=end]
  if not ss:continue
  print(part,start,len(ss),*[round(sum(float(x[k]) for x in ss),2) for k in 'harvest delivered used bread eaten main east mainHeat eastHeat hungry zero'.split()])
for start,end in [(10,19),(20,29),(10,29)]:
 pair=[]
 for day in range(start,end+1):
  pair.append([sum(int(x['bread']) for x in rows if int(x['day'])==day and x['part']==part) for part in ('mid','day')])
 print(start,end,pair,round(stats.correlation(*zip(*pair)),3))
s,r=map(Path,sys.argv[1:3])
for name in ['control','candidate-v2','repeat-control','repeat-candidate','player-cold']:
 p=s/('f11-recovery-'+name)
 w=json.load(open(p/'window.json'))
 lo,hi=(724906,730301) if name!='player-cold' else (w['start'],w['end'])
 d=sqlite3.connect((p/'window.sqlite').as_uri()+'?mode=ro',uri=True)
 print(name,[(t,sum(x['hungry'] for x in v),sum(x['mealProgress']['zeroSatiety'] for x in v)) for t,v in [(t,json.loads(b)['settlements']) for t,b in d.execute('select tick,body from samples where tick>? and tick<=? order by tick',(lo,hi))][::53]],d.execute("select category,sum(quantity) from flows where item='minecraft:bread' and tick>? and tick<=? group by category",(lo,hi)).fetchall())
 if name=='player-cold': print(d.execute("select town,category,sum(quantity) from flows where item='minecraft:bread' group by town,category").fetchall())
for name in ['control','candidate-v2','repeat-control','repeat-candidate']:
 p=s/('f11-recovery-'+name)
 d=sqlite3.connect((p/'window.sqlite').as_uri()+'?mode=ro',uri=True)
 samples=[json.loads(x[0]) for x in d.execute('select body from samples where tick>724906 and tick<=730301 order by tick')]
 def stats0(x):return sum(y['hungry'] for y in x['settlements']),sum(y['mealProgress']['zeroSatiety'] for y in x['settlements'])
 h,z=stats0(samples[0])
 v=[x for x in rows if x['label']==name]
 meals=d.execute("select item,quantity,count(*) from flows where category='MEAL' and tick>724906 and tick<=730301 group by 1,2").fetchall()
 print(name,h,z,h+2*z,meals,[(k,sum(int(x[k]) for x in v)) for k in ['harvest','delivered','used','firstW','lastW','bread','eaten']],stats0(samples[-1]))
 assert len(samples)==54
 print('empty count and with free grain',*[sum(round(float(x[k])*int(x['n'])/100) for x in v) for k in ['empty','emptyWithWheat']])
for start in [10,20]:
 v=[x for x in rows if x['part']=='day' and start<=int(x['day'])<start+10]
 print(start,'best harvest only bread',sum(int(x['harvest']) for x in v)/3,'wheat left vs baked',sum(int(x['harvest'])-int(x['used']) for x in v))
