from daily import *
import glob
import datetime

def inspect(s,lo,hi):
 seen=set();trips={};probes=defaultdict(list)
 cfg=json.load(open("range-"+s+".json"))
 for f in glob.glob(s+'/source/*events.jsonl'):
  for x in data(f):
   t=x['tick']
   if t<0 and x['component']=='transfer':t=cfg['start']+round((datetime.datetime.fromisoformat(x['at']).timestamp()-cfg['epoch'])*20)
   if not lo<=t<hi:continue
   component=x['component'];facts=x['facts']
   if component=='station-readiness' and 'bakery'in x['reference']:
    kind=[]
    if facts['operation']:kind=['operation']
    elif not facts['order']:kind=['no_order']
    else:
     if facts['inputBatches']<=0:kind.append('input')
     if facts['heatPerBatchAtProvisioningSpeed']>facts['heatAtPort']:kind.append('heat')
     if not facts['worker']:kind.append('worker')
     if facts['pendingEffect']:kind.append('pending')
    probes[x['reference']].append((t,'+'.join(kind)or 'other'))
   if component!='transfer' or x['reason']!='APPLIED' or x['phase']!='OWNER_CLOSED' or not x['execution'].startswith('work:courier-'):continue
   key=facts['resultKey']
   if key in seen:continue
   seen.add(key)
   ex=x['execution'];h=int(x['settlement'].split(':')[1])
   a=trips.setdefault(ex,dict(version=s,town=h,execution=ex,item=facts['item'],take=0,place=0,units=0,totalTicks=0,sourceTicks=0))
   assert a['item']==facts['item']
   if facts['direction']=='TAKE':
    a['take']+=facts['quantity'];a['takenAt']=min(t,a.get('takenAt',t))
   if facts['direction']=='PLACE':
    a['place']+=facts['quantity'];a['placedAt']=t;a['target']=facts['container']
 r=json.load(open(s+'-report/report.json'))
 for x in r['timeline']:
  if x['domain']!='COURIER' or x['execution'] not in trips:continue
  a=trips[x['execution']];l=max(lo,x['start']);u=min(hi,x['end'])
  if u<=l:continue
  a['totalTicks']+=u-l
  a['admission']=min(l,a.get('admission',l));a['exit']=max(u,a.get('exit',u))
  if 'TO_SOURCE' in x['phase']:a['sourceTicks']+=u-l
 for a in trips.values():
  if a['place']==a['take'] and a.get('admission',lo)>lo and a.get('exit',hi)<hi:
   a['units']=a['place'];a['ticksPerUnit']=round(a['totalTicks']/a['units'],2)
 save(s+'-trips',trips.values())
 rows=[]
 for station,events in sorted(probes.items()):
  c=Counter();events.sort()
  for (a,x),(b,y)in zip(events,events[1:]):
   if x==y and b-a<=100:c[x]+=b-a
  c['unknown']=hi-lo-sum(c.values())
  rows.append(dict(version=s,town=int(station.split('-')[1]),station=station,**c))
 save(s+'-wait',rows)
 print('transfers',len(trips),'complete',sum(a['units']>0 for a in trips.values()),'stations',len(rows))
if __name__=='__main__':inspect(sys.argv[1],int(sys.argv[2]),int(sys.argv[3]))
