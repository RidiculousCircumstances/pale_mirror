from flows import sql
from daily import save
import collections as c,re
lo=3168000;hi=3288000
assert not sql('select tick from gaps where world=? and tick>=? and tick<?',lo,hi)
d=c.defaultdict(c.Counter);used=c.defaultdict(set)
for t,h,k,m,n,id in sql('select tick,town,item,category,quantity,id from flows where world=? and tick>=? and tick<?',lo,hi):
 for town in (int(h[11:]),0):
  for day in ((t-lo)//24000+1,0):
   a=d[town,day];item=k[10:]
   if item=='bread' and m=='PRODUCTION_OUTPUT':
    st=re.search(r'value=(station:[^\]]+)',id)[1];used[town,day].add(st)
    a['baked']+=n;a['lots']+=1;a['single']+=n==1;a[st.split('bakery')[-1].strip('-') or 'main']+=n
   if item=='bread' and m=='MEAL':a['eaten']+=n
   if item=='wheat' and m=='EXTRACTION':a['wheat']+=n
   if item.endswith('_log') and m=='EXTRACTION':a['timber']+=n
   if item.endswith('_planks') and m=='PRODUCTION_OUTPUT':a['planks']+=n
   if m=='FUEL':a['log' if item.endswith('_log')else 'board' if item.endswith('_planks')else item]+=n
   if item.endswith('_hoe') and m=='PRODUCTION_OUTPUT':a['newHoes']+=n
rows=[dict(town=i,day=j,ovens=len(used[i,j]),**d[i,j])for i in range(13)for j in range(6)]
save('days',rows)
