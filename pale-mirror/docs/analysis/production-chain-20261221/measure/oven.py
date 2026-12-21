"""Observed station timing from owner journal, Observatory and frozen accepted forecasts."""
from census import *
import re, statistics

def outputs(lo,hi):
 result=defaultdict(list)
 for tick,n,key in db.execute("select tick,quantity,id from flows where world=? and tick>=? and tick<? and item='minecraft:bread' and category='PRODUCTION_OUTPUT' order by tick",(world,lo,hi)):
  result[re.search(r'value=(station:[^\]]+)',key)[1]]+=[tick]*n
 return result

def evaluate(s,days):
 cfg=json.load(open('range-'+s+'.json'))
 lo=cfg['start'];hi=lo+days*24000
 assert db.execute('select last_tick from worlds where world=?',(world,)).fetchone()[0]>=hi
 assert not db.execute('select tick from gaps where world=? and tick>=? and tick<?',(world,lo,hi)).fetchall()
 home=lambda k:int(k.split('-')[1])
 actual=outputs(lo,hi)
 previous={};heat={};starts={};orders={};stops={};errors=Counter();gaps=[];summary=defaultdict(Counter)
 def burn(m):
  q=m['combustion']
  if q:
   key=m['stationId']['value'],q['startedAtTick']
   if key in heat:assert heat[key]==q
   heat[key]=q
 for x in data(f'{s}-stock-0/production-station-final.jsonl'):
  previous[x['pid']]=x;burn(x['value']['machine'])
 for f in sorted(P('.').glob(s+'-[0-9]*/production-station-decoded.jsonl')):
  for x in data(f):
   pid=x['pid']
   if pid not in previous:
    # A station first used in this window may have no base snapshot.
    m=x['value']['machine'];previous[pid]=x;burn(m)
    errors[home(m['stationId']['value'])]+=x['seq']-1
    print('first observed station',m['stationId']['value'],x['seq'])
    continue
   prior=previous[pid]
   if prior['seq']>=x['seq']:continue
   t=lo+round(20*(float(x['time'])-cfg['epoch']))
   if t>=hi:continue
   previous[pid]=x;v=x['value'];m=v['machine'];burn(m)
   station=m['stationId']['value'];h=home(station)
   if x['seq']!=prior['seq']+1:
    errors[h]+=x['seq']-prior['seq']-1;stops.pop(station,None);continue
   if 'bakery' not in station:continue
   old=prior['value'];u=v['supply'];o=m['operation']
   if u:orders.setdefault(u['output']['value'],t)
   if old['machine']['operation'] and not o:stops[station]=t
   if o and not old['machine']['operation'] and o['recipeId']['value'].endswith('bread'):
    lot=o['outputId']['value'];assert lot not in starts
    starts[lot]=t
    priorStop=stops.get(station);ordered=orders.get(lot)
    gaps.append(dict(version=s,town=h,station=station,lot=lot,order=ordered,start=t,qty=o['outputQuantity'],sinceOrder=t-ordered if ordered is not None else None,sinceClear=t-priorStop if priorStop is not None else None))
    summary[h]['starts']+=1
    if t%24000>=12000:summary[h]['nightStarts']+=1
 for x in data(f'{s}-stock-{days*24000}/production-station-final.jsonl'):
  burn(x['value']['machine'])
 for (k,t),record in heat.items():
  end=record['endsAtTick'];item=record['itemKind'];z=summary[home(k)]
  if t>=hi or end<=lo:continue
  z['openingFire']+=max(0,end-lo) if t<lo else 0
  z['lit']+=end-t if t>=lo else 0
  z['lights']+=int(t>=lo)
  z['elapsed']+=min(hi,end)-max(t,lo)
  z['closingFire']+=max(end-hi,0)
 for town,item,count in db.execute("select town,item,sum(quantity) from flows where world=? and tick>=? and tick<? and category='FUEL' group by town,item",(world,lo,hi)):
  h=int(town.split(':')[1]);z=summary[h]
  assert item.endswith(('_log','_planks',':coal'))
  z['burnItems']+=count
  z['nominal']+=count*(1600 if item.endswith(':coal') else 300)
 for h in range(1,13):
  z=summary[h];z['missingSeq']=errors[h]
  z['netFire']=z['openingFire']+z['nominal']-z['closingFire']
  times=[x['sinceOrder']for x in gaps if x['town']==h and x['sinceOrder'] is not None]
  if times:z.update(timedOrders=len(times),medianWait=statistics.median(times),maxWait=max(times))
  assert z['openingFire']+z['lit']==z['elapsed']+z['closingFire']
 save(s+'-fire',[dict(version=s,town=h,**z)for h,z in sorted(summary.items())])
 save(s+'-oven',gaps)
 forecasts=[]
 for j in range(days):
  a=lo+j*24000;b=a+24000
  for row in data(f'{s}-stock-{24000*j}/fungible-stock-final.jsonl'):
   p=row['value']['allocations']['plan'] or {};programme=p.get('materialProgramme')
   if not programme:continue
   captured=programme['capturedAtTick'];cum=Counter()
   for event in sorted(programme['witness']['events'],key=lambda e:e['releasedAt']):
    if event['product']!='minecraft:bread':continue
    k=event['scope'];cum[k]+=event['output'];deadline=captured+event['releasedAt']
    q=[t for t in actual[k]if a<=t<b]
    predicted=cum[k];met=q[predicted-1]if len(q)>=predicted else None
    forecasts.append(dict(version=s,day=j,town=home(k),station=k,fromTick=a,sequence=p['sequence'],captured=captured,plannedStart=captured+event['startsAt'],plannedRelease=deadline,planned=predicted,realized=len(q),onTime=sum(t<=deadline for t in q),actualRelease=met,error=met-deadline if met else None,usable=int(captured<=a<=deadline<b)))
 save(s+'-dates',forecasts)
 print('gaps',errors,'starts',len(starts),'orders',len(orders))
 u=[x for x in forecasts if x['usable']];m=[x['error'] for x in u if x['error'] is not None]
 print(len(u),len(m),statistics.median(m)if m else None)
if __name__=='__main__':evaluate(sys.argv[1],int(sys.argv[2]))
