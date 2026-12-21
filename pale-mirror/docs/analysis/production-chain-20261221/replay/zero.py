import json
f=json.load(open('frozen.json'))
def p(x):return dict(x=0,y=64,z=0)
def update(v):
 if isinstance(v,dict):
  if 'labourCalendar'in v and 'stock'in v:
   scope=sorted(set(s['scope']for s in v['local'].values()))
   h=dict(depot=p(0),stations={s:p(10+i*2) for i,s in enumerate(scope)},stores={i:[dict(account='warehouse',point=p(0),quantity=n)]for i,n in v['stock'].items()if n},couriers={w:dict(position=p(i),freeAt=0,blocksPerTick=0.12,budget=n)for i,(w,n) in enumerate(sorted(v['labour'].items()))},loads={i:64 for i in v['stock']},busyUntil={})
   v['haul']=h;return
  for e in v.values():update(e)
 elif type(v)==list:
  for e in v:update(e)
update(f)
json.dump(f,open('zero.json','w'))
