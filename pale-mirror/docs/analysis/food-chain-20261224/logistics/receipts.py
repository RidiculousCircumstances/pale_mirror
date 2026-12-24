import sqlite3,sys,pathlib
for name in ['candidate-v2','player-cold','repeat-control','control','repeat-candidate']:
 db=sqlite3.connect((pathlib.Path(sys.argv[1])/('f11-recovery-'+name)/'economy.sqlite').as_uri()+'?mode=ro',uri=True)
 print(name,db.execute("select tick,quantity,category from flows where id like '%woodshop-5375/%' order by tick").fetchall())
 print(db.execute("select max(tick) from samples").fetchone())
 for t,c,item,n,ref in db.execute("select tick,category,item,quantity,id from flows where town='settlement:1' and id like '%bakery%' and category != 'LOCAL_SUPPLY' and tick>724906 and tick<=731357 order by tick"):
  print(t,c,item,n,'east' if 'bakery-east' in ref else 'main')
import json
for line in open(pathlib.Path(sys.argv[1])/'f11-recovery-candidate-v2/production-model.jsonl'):
 a=json.loads(line)
 if a['id']=='settlement:1' and a['worldTick']==729848:
  assert 'workshop-bakery-84063' in line
  i=line.index('workshop-bakery-84063')
  print(a['worldTick'],line[i:i+268].rstrip())
