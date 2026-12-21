"""Extract sampled economic and physical decisions without inventing missing links."""
from daily import *
import glob
def analyse(s):
 projections=[];trips=[];releases=[];demands=defaultdict(list);log=Counter()
 events=sorted((x for f in glob.glob(s+'/source/*events.jsonl')for x in data(f)),key=lambda x:x['sequence'])
 claims={}; transfers=defaultdict(Counter);applied=set()
 for x in events:
  k=x['component'];p=x['phase'];a=x['facts'];intent=a.get('intentKey','');r=x['reason']
  row=dict(version=s,town=int(x['settlement'].split(':')[-1])if x['settlement'].startswith('settlement:')else '',tick=x['tick'],seq=x['sequence'],reason=r)
  if 'omittedSamples'in a:log['optionalSamplesSkipped']+=1
  if p=='PRODUCER_ERROR':log['unknown']+=1
  if k=='production-checkpoint'and p=='PROJECTION'and a.get('recipe')=='pale_mirror:bread':
   projections.append({**row,**{key:(json.dumps(v,sort_keys=True,separators=(',',':'))if isinstance(v,(list,dict))else v)for key,v in a.items() if key!='recipe'}})
  if k=='production-release'and p=='ACCEPTED'and a.get('recipe')=='pale_mirror:bread':
   releases.append({**row,**{key:a[key] for key in ('station','resultKey','choiceGeneration','intentKey','witnessStartsAt','witnessReleasedAt','orderBatches','operationLimit','preexistingPhysicalOrder','programmeBatches')if key in a}})
  if k=='station-operation'and p=='STARTED'and intent:
   claims[intent]=(x['tick'],a['outputQuantity'])
  if k=='logistics-demand'and p=='REQUEST'and intent:
   demands[(intent,a['request'])].append((x['tick'],a))
  if k=='logistics-preparation'and p=='OFFER'and 'acceptedQuantity'in a:
   request=a['request']['value'] if isinstance(a.get('request'),dict) else a.get('request')
   q={**row,'request':request,**{key:a[key]for key in ('intentKey','courierJob','item','remainingAfter','availableAtPickup','allocationLimit','offeredQuantity','acceptedQuantity','usefulQuantity','usefulByTick','excludedLotCount','deadlineRejectedDetours','effortRejectedDetours','directTicks','pickupTicks') if key in a}}
   history=demands.get((intent,request),[])
   if history:
    t,facts=history[-1];q['demandAt']=t;q['required']=facts.get('requiredQuantity')
   trips.append(q)
  if k=='transfer'and p=='OWNER_CLOSED'and r=='APPLIED'and a['resultKey']not in applied:
   applied.add(a['resultKey']);transfers[x['execution']][a['direction']]+=a['quantity']
 for r in releases+trips:
  if r.get('intentKey')in claims:
   t,n=claims[r['intentKey']]
   if t>=r['tick']:r.update(began=t,output=n)
  if r.get('courierJob') in transfers:r.update(transfers[r['courierJob']])
 print(s,'projection',Counter(x['reason']for x in projections),'release',len(releases),'offers',len(trips),'log',log)
 if projections:save(s+'-projections',projections)
 if trips:save(s+'-offers',trips)
 if releases:save(s+'-releases',releases)
if __name__=='__main__':analyse(sys.argv[1])
