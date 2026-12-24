from collections import defaultdict,deque,Counter
from pathlib import Path
import csv,statistics as st
trips=defaultdict(dict);jobs=defaultdict(set);graphs=defaultdict(lambda:defaultdict(set))
def point(p):return tuple(map(int,p.split(',')))
def shortest(adj,start,end):
 q=deque([(start,0)]);seen={start}
 while q:
  p,n=q.popleft()
  if p==end:return n
  for a in adj[p]:
   if a not in seen:q.append((a,n+1));seen.add(a)
for line in open('all'):
 f,rev,kind,job,*more=line.split();f=Path(f).stem
 if f=='player-cold':f='candidate-v2'
 key=f,job
 if kind=='JOB':
  phase,src,dst,req,lot=more
  if phase in ['TO_DESTINATION','PLACE'] and 'delivery:station-' in req:
   jobs[key].add((point(src),point(dst),req,lot))
 elif kind.startswith('CHECK'):
  t,until,pace,path=more
  if int(t)<724906 or int(kind[5:])!=int(until):continue
  nodes=list(map(point,path.split(';')))
  assert int(until)-int(t)==int(pace)*(len(nodes)-1)
  trips[key][int(rev)]=(int(t),int(until),nodes,int(pace))
  for a,b in zip(nodes,nodes[1:]):graphs[f][a].add(b)
out=[]
for key,js in sorted(jobs.items()):
 if len(js)!=1:continue
 src,dst,req,lot=next(iter(js));f,job=key
 if src==dst:continue
 for rev,(t,b,nodes,pace) in sorted(trips[key].items()):
  if t<=724906 or nodes[0]!=src:continue
  path=nodes[:];end=b;wait=0;count=1
  while path[-1]!=dst and rev+2 in trips[key]:
   a2,b2,nextnodes,speed=trips[key][rev+2]
   if nextnodes[0]!=path[-1] or pace!=speed or a2<end:break
   path.extend(nextnodes[1:]);wait+=a2-end;end=b2;count+=1;rev+=2
  if path[-1]!=dst:continue
  dist=sum(abs(x-y) for x,y in zip(src,dst));length=len(path)-1
  shortestSeen=shortest(graphs[f],src,dst)
  if "woodshop-5375" in lot:
   print(f,src,dst,[(a,b,len(pathpart)-1,pathpart[-1]) for a,b,pathpart,_ in sorted(trips[key].values()) if t<=a<end])
  out.append(dict(run=f,job=job,request=req,lot=lot,src=src,dst=dst,begin=t,end=end,segments=count,pace=pace,steps=length,manhattan=dist,ratio=round(length/dist,3),movement=end-t-wait,between=wait,observedPath=shortestSeen,loops=len(path)-len(set(path)),minX=min(x[0] for x in path),maxX=max(x[0] for x in path)))
  break
print('jobs',len(jobs),'ambiguous',sum(len(x)!=1 for x in jobs.values()),'matched',len(out))
with open('routes.csv','w') as h:
 w=csv.DictWriter(h,fieldnames=out[0],lineterminator='\n');w.writeheader();w.writerows(out)
for name in ['all','bakery','woodshop','forge','wheat','fuel','woodshop-5375']:
 ss=[x for x in out if (name=='all' or name in x['request'] or name in x['lot']) and x['end']<=730301]
 if not ss:continue
 print(name,len(ss),*[st.median(x[k] for x in ss) for k in ['steps','manhattan','ratio','movement','between']],sum(x['steps']>=2*x['manhattan'] for x in ss),sum(x['observedPath']<x['steps'] for x in ss))
print(Counter(x['run'] for x in out if x['end']<=730301))
