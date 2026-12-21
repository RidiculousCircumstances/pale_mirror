import sys,json,csv,collections,pathlib
from collections import Counter,defaultdict
P=pathlib.Path
def data(path):return map(json.loads,open(path))
def save(name,rows):
 with open(name+'.csv','w')as f:
  w=csv.DictWriter(f,list(dict.fromkeys(k for row in rows for k in row)),lineterminator='\n')
  w.writeheader();w.writerows(rows)
def index(s,t):
 a={x['id']:x for x in data(s+str(t)+'.jsonl')}
 b={x['id']:x for x in data(s+str(t)+'-towns.jsonl')if x['kind']=='production_model'}
 assert len(b)==12 and len(a)==330 and all(x['status']in('ok','pending')and not x['equipmentKindsTruncated'] for x in b.values())
 return a,b
def crops(b,h):
 x=b[h]['cultivationExecution'];return x['cumulativeOutput'].get('WHEAT_FIELD',0)
def energy(a,people):
 v=[a[p]['nutritionCurrentSatiety'] for p in people]
 return sum(x==0 for x in v),sum(1<=x<=1000 for x in v),sum(x>1000 for x in v)
def summary(s,n):
 out=[]
 for i,j in [(k,k+1)for k in range(n)]+([(0,n)] if n>1 else []):
  a,b=index(s,i);c,d=index(s,j)
  assert a.keys()==c.keys() and all(p['owner']==c[x]['owner'] and p['nutritionMetabolismPermille']==c[x]['nutritionMetabolismPermille'] and p['life']==c[x]['life']=='ALIVE' for x,p in a.items())
  for town in range(13):
   homes=[h for h in b if not town or h=='settlement:'+str(town)]
   people=[p for p in a if a[p]['owner'] in homes]
   q=[c[p]['mealsConsumed']-a[p]['mealsConsumed'] for p in people];assert min(q)>=0
   need=sum(a[p]['nutritionMetabolismPermille']*(c[p]['worldTick']-a[p]['worldTick'])for p in people)/24000/500
   first=energy(a,people);last=energy(c,people)
   crossed=sum(a[p]['nutritionCurrentSatiety']<=1000<c[p]['nutritionCurrentSatiety']for p in people)
   wheat=sum(crops(d,h)-crops(b,h)for h in homes)
   def wear(z,v):return sum(g[v] for h in homes for k,g in z[h]['equipmentWear'].items()if k.endswith('_hoe'))
   row=dict(version=s,start=i,end=j,town=town,pop=len(people),wheat=wheat,need=round(need,2),coverage=round(100*wheat/3/need,2),meals=sum(q),eaters=sum(x>0 for x in q),zero0=first[0],low0=first[1],fed0=first[2],zero=last[0],low=last[1],fed=last[2],rose=crossed,fell=first[2]+crossed-last[2],hoes0=wear(b,'items'),hoes=wear(d,'items'),wear0=wear(b,'remainingWear'),wear=wear(d,'remainingWear'),townFrom=min(b[h]['worldTick']for h in homes),townTo=max(d[h]['worldTick']for h in homes),resFrom=min(a[p]['worldTick']for p in people),resTo=max(c[p]['worldTick']for p in people))
   out.append(row)
   if not town:print(row)
 return out
def stocks(s,t):
 z=defaultdict(Counter)
 p=P(s+'-stock-'+str(t))
 for k in ['fungible-stock','exact-equipment']:
  seq={}
  for m in ['snapshots','events']:
   for l in open(p/(k+'-'+m+'.tsv')):
    pid,rev,*_=l.split('\t')
    if m=='events':assert seq.get(pid,0)+1==int(rev)
    seq[pid]=int(rev)
  for rec in data(p/(k+'-final.jsonl')):
   assert seq.pop(rec['pid'])==rec['seq']
   v=rec['value']
   if k=='exact-equipment':
    q=v['equipment'];a=q['lastItem']
    if not a['itemKind'].endswith('_hoe'):continue
    c=z[a['economicOwnerId']['value']];cond=a['condition'];c['hoes']+=1
    usable=cond['maximumDamage']-cond['damage']-1
    if usable>0:
     c['aboveReserve']+=1;c['wearAboveReserve']+=usable
     c['held']+=a['custody']['_type']=='Actor'
     c['storedWithoutReservation']+=a['custody']['_type']=='ContainerSlot'and q['reservation']==None
   else:
    c=z[v['owner']['subject']['value']];r=v['resources']
    for a in r['accounts'].values():
     for lot,n in a['lotQuantities'].items():
      item=r['lots'][lot]['itemKind'].split(':')[-1]
      if item.endswith('_log'): item='logs'
      if item.endswith('_planks'): item='planks'
      if item in ['bread','wheat','coal','logs','planks']:
       c[item]+=n;c[item+'_'+a['custody']['_type']]+=n
       if a['custody']['_type']=='Container':c[item+'_'+a['custody']['section']['value']]+=n
  assert not seq
 assert len(z)==12
 rows=[dict(version=s,offset=t,town=int(h.split(':')[1]),**v)for h,v in z.items()]
 rows.append(dict(version=s,offset=t,town=0,**sum(z.values(),Counter())))
 print(rows[-1]);return rows
if __name__=='__main__':
 s=sys.argv[1];n=int(sys.argv[2]);save(s+'-daily',summary(s,n))
 if len(sys.argv)>3:save(s+'-stocks',[r for t in sys.argv[3:]for r in stocks(s,t)])
