from census import *
for s,a in [('before',2859200),('after',3003200)]:
 b=a+int(sys.argv[1]);assert db.execute('select last_tick from worlds where world=?',(world,)).fetchone()[0]>=b
 print(s,list(db.execute('select tick from gaps where world=? and tick>=? and tick<?',(world,a,b))))
 for h in ["%",'settlement:4','settlement:9']:
  print(h,{k:v for k,v in db.execute("select category,sum(quantity) from flows where world=? and tick>=? and tick<? and item in ('minecraft:wheat','minecraft:bread') and town like ? group by category",(world,a,b,h))})
