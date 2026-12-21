from daily import *
import statistics
def evaluate(s,n):
 cfg=json.load(open('range-'+s+'.json'));epoch=cfg['epoch']
 begin={x['pid']:x['seq'] for x in data(s+'-stock-0/exact-equipment-final.jsonl')}
 last=begin.copy()
 actions=[];holes=Counter()
 for f in sorted(P('.').glob(s+'-[0-9]*/exact-equipment-decoded.jsonl')):
  for x in data(f):
   pid=x['pid'];seq=x['seq']
   if seq<=last.get(pid,0):continue
   if seq!=last.get(pid,0)+1:holes[pid]+=seq-last.get(pid,0)-1
   last[pid]=seq
   t=round((float(x['time'])-epoch)*20);v=x['value'];q=v.get('change')or{}
   if q.get('_type')=='WorkUsed':
    u=q['use'];item=u['before'];event=q['effect']['activity']['execution'];kind='USED'
   elif q.get('_type')=='Closed'and q['applied']:
    req=q['request'];src=req.get('source',{});event=req['activity']['execution']
    if event['activityKind']!='FIELD_HARVEST':continue
    item=src['item'];kind=src['direction']
   else:continue
   if not item['itemKind'].endswith('_hoe'):continue
   actions.append((t,int(item['economicOwnerId']['value'].split(':')[1]),event['activityOwnerId']['value'],event['actorId']['value'],item['id']['value'],kind))
 rows=[];pairs=[]
 for i,j in [(i,i+offset) for i in range(0,n*24000,24000)for offset in [3800,24000]]+([(0,n*24000)]if n>1 else []):
  for home in range(13):
   picks={};uses=Counter();placed={};actors=set();tools=set()
   for t,h,job,person,tool,kind in actions:
    if home and home!=h or not i<=t<j:continue
    if kind=='TAKE':picks[job]=t
    if kind=='PLACE':placed[job]=t
    if kind=='USED':
     uses[job]+=1;actors.add(person);tools.add(tool)
   matched=[k for k in picks if k in placed and placed[k]>=picks[k]]
   if home and j-i==24000:
    pairs.extend(dict(version=s,town=home,day=i//24000,job=k,pick=picks[k]+cfg['start'],returned=placed[k]+cfg['start'],used=uses[k])for k in sorted(matched))
   duration=[placed[k]-picks[k]for k in matched]
   rows.append(dict(version=s,town=home,start=i,end=j,pickups=len(picks),returns=len(placed),used=len(uses),uses=sum(uses.values()),people=len(actors),items=len(tools),
      paired=len(matched),noUse=sum(k not in uses for k in matched),pairTicksMedian=statistics.median(duration)if duration else None))
 print(s,'holes',len(holes),sum(holes.values()))
 save(s+'-wear',rows);save(s+'-pairs',pairs)
if __name__=='__main__':evaluate(sys.argv[1],int(sys.argv[2]))
