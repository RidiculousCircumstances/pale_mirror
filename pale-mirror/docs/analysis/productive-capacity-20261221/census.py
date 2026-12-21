from daily import *
import sqlite3
db=sqlite3.connect('file:/home/rd/far-frontier-economy/data/economy.sqlite?mode=ro',uri=True)
world='0203ae44-2db0-4025-bb6e-ed3ca6dfe92a'
def count(s,lo,hi,i,j):
 a,b=lo+24000*i,lo+24000*j
 assert b<=hi and db.execute('select last_tick from worlds where world=?',(world,)).fetchone()[0]>=b
 assert not db.execute('select tick from gaps where world=? and tick>=? and tick<?',(world,a,b)).fetchall()
 amounts=defaultdict(Counter)
 for home,item,category,n in db.execute('select town,item,category,sum(quantity) from flows where world=? and tick>=? and tick<? group by town,item,category',(world,a,b)):
  for h in (int(home.split(':')[1]),0):
   amounts[h][item.split(':')[1],category]+=n
 for h in range(13):
  x=amounts[h]
  bread=x['bread','PRODUCTION_OUTPUT']
  assert x['wheat','PRODUCTION_INPUT']==bread*3
  row=dict(version=s,start=i,end=j,lo=a,hi=b,town=h,wheat=x['wheat','EXTRACTION'],baked=bread,input=bread*3,consumed=x['bread','MEAL'],hoes=sum(n for (item,c),n in x.items()if item.endswith('_hoe')and c=='PRODUCTION_OUTPUT'))
  if not h:print(row)
  yield row
if __name__=='__main__':save('census',[r for s,a in [('before',2571200),('after',2667200)]for i,j in [(0,1),(1,2),(2,3),(0,3)]for r in count(s,a,a+72000,i,j)])
