from daily import *
import statistics,glob
def trace(s,lo,hi):
 r=json.load(open(s+'-report/report.json'))
 assert r['complete']and not r['integrity']['issues']
 assert r['window']['start']<=lo<hi<=r['window']['end']
 dt=hi-lo
 ev=[x for f in glob.glob(s+'/source/*events.jsonl') for x in data(f) if lo<=x['tick']<hi and x['component']in('field-peer','field-decision','field-selection','staffing-allocation','station-order','station-readiness','meal-consequence')]
 econ={'FIELD_HARVEST','EXTRACTION','FORESTRY','COURIER','PRODUCTION','EQUIPMENT_SERVICE','TRANSPORT'}
 rows=[];phases=[]
 for i in range(13):
  keep=lambda x:not i or x['settlement']=='settlement:'+str(i)
  n=sum(keep(x) for x in r['residents']);d=Counter();p=Counter();events=Counter();ep=Counter();active=set()
  for x in r['timeline']:
   if not keep(x):continue
   a=max(x['start'],lo);b=min(x['end'],hi)
   if a>=b:continue
   kind=x['domain'];phase=x['phase'];d[kind]+=b-a;p[kind,phase]+=b-a
   if kind in econ:
    active.add(x['resident']);k='unspecified'
    if phase=='WORK':k='work'
    elif 'RETURN_TOOL'in phase or phase=='RELEASE_TOOL':k='returnTool'
    elif phase.startswith(('ROUTE_TIMER:', 'TO_')):k='route'
    elif phase.startswith(('WAIT','SELECT','OVERDUE_ROUTE_CONFIRMATION')):k='waitSelect'
    elif phase!='UNKNOWN':k='handling'
    ep[k]+=b-a
    if kind=='FIELD_HARVEST' and phase=='WORK':
     events[a]+=1;events[b]-=1
  assert abs(sum(d.values())-dt*n)<.05
  peak=cur=0
  for t in sorted(events):cur+=events[t];peak=max(peak,cur)
  ovens=Counter();lost=set();pursuit=set();pick={};returned={};started=set();denied=set();endwork=set();permissions=[];results=Counter();seen=set();meals=Counter()
  for x in ev:
   if not keep(x):continue
   c=x['component'];f=x['facts'];job=x['execution']
   if c=='field-peer' and x['phase']=='SETTLED':
    if x['reason']=='TAKE_TOOL':pick[job]=x['tick']
    if x['reason']=='RETURN_TOOL':returned[job]=x['tick']
   if c=='station-readiness' and 'bakery'in x['reference']:
    if f['operation']:k='operation'
    elif not f['order']:k='noOrder'
    elif f['inputBatches']==0:k='noInput'
    elif f['heatAtPort']<f['heatPerBatchAtProvisioningSpeed']:k='lowHeat'
    elif f['supplied']:k='supplied'
    else:k='other'
    ovens[k]+=1
   if c=='field-decision':
    if f.get('jobPhase')=='TO_CELL':pursuit.add(job)
    if f.get('jobPhase')=='TO_CELL' and x['phase']=='ACCEPTED' and f.get('bodyTravelling') and f.get('staffing')and f.get('ordinaryWork'):lost.add(job)
    if f.get('jobPhase')=='WORK':started.add(job)
    if f.get('jobPhase')=='SELECT_CELL':
     if not f.get('staffing'):denied.add(job)
     if not f.get('ordinaryWork'):endwork.add(job)
   if c=='staffing-allocation':
    permissions.extend(len(m['selected'])for m in f['demands']if m['kind']=='AGRICULTURE')
   if c=='meal-consequence':meals[f['resultKey']]=sum(f['lots'].values())
  for x in data(s+'/archive/events.jsonl'):
   if x["kind"]=="operation" and keep(x) and x.get("confirmed") and lo<=x["tick"]<hi and x["result_key"] not in seen:
    seen.add(x["result_key"]);results[x["outcome"]]+=1
   if x['kind']=='result' and keep(x)and x['confirmed'] and lo<=x['tick']<hi and x['result_key']not in seen:
    seen.add(x['result_key']);results[x['item']]+=x['quantity']
  early={j for j in pick if j in returned and j not in started and pick[j]<returned[j]}
  cpu=[x['cpu_nanos']/1e6 for x in r['planning']if keep(x)and x['scope']=='DOMESTIC'and x.get('cpu_nanos')!=None]
  q=round(sum(d[k]for k in econ),3)
  row=dict(version=s,town=i,lo=lo,hi=hi,pop=n,peopleWithGrant=len(active),economicTicks=q,avgJobs=round(q/dt,3),fieldPeak=peak,issued=len(pick),returned=len(returned),backBeforeWork=len(early),permissionLost=len(early&denied),ordinaryLost=len(early&endwork),unresolved=len(pick.keys()-returned.keys()-started),staffDecisions=len(permissions),meanSelected=round(statistics.mean(permissions),3)if permissions else None,planted=results['PLANTED'],tilled=results['TILLED'],harvested=results['HARVESTED'],grain=results['minecraft:wheat'],bread=results['minecraft:bread'],mealUnits=sum(meals.values()),mealEvents=len(meals),plansWithCost=len(cpu),cpuMedian=round(statistics.median(cpu),3)if cpu else None)
  for k,v in {**d,**ep}.items():row[k]=round(v,3)
  row['retiredInTransit']=len(early&lost)
  row['reachedTravel']=len(early&pursuit)
  row['bakerySamples']=sum(ovens.values())
  row.update({'bakery_'+k:v for k,v in ovens.items()})
  rows.append(row)
  phases.extend(dict(version=s,town=i,domain=k,phase=h,ticks=round(v,3))for (k,h),v in p.items())
  if not i:print(row)
 save(s+'-time',rows);save(s+'-phases',phases)
if __name__=='__main__':trace(sys.argv[1],int(sys.argv[2]),int(sys.argv[3]))
