from daily import *
import statistics
def asint(x):return int(x)if x else 0
for s in sys.argv[1:]:
 def read(t):return list(csv.DictReader(open(s+'-'+t+'.csv')))
 print(s,'total')
 for name in ['time','phases','offers','releases','projections','wait','trips']:
  if not P(s+'-'+name+'.csv').exists():continue
  a=read(name)
  if name=='wait':
   n=sum(sum(asint(v)for k,v in r.items()if k not in('version','town','station'))for r in a)
   print('wait',n,sum(int(r['unknown'])for r in a))
  if name=='trips':
   complete=[r for r in a if int(r['units'])>0]
   print('trips',len(a),len(complete),sum(int(r['units'])for r in complete),round(sum(float(r['totalTicks'])for r in complete)),round(sum(float(r['sourceTicks'])for r in complete)))
  if name=='releases':
   b={r['intentKey']:r for r in a}
   print('releases',len(a),len(b),sum(bool(r.get('began'))for r in b.values()),sum(bool(r.get('witnessStartsAt'))for r in b.values()))
  if name=='projections':
   proj={tuple(r[k]for k in ('station','resultKey','choiceGeneration','stockRevision','stationRevision','requested','limit','accepted','reason','fuelAtPort','burnRemaining','futureHeat')):r for r in a if r['accepted']}
   print('projections',len(proj),Counter(r['reason']for r in proj.values()))
   for h in [4,10,12]:
    first=next((r for r in proj.values()if int(r['town'])==h and int(r['accepted'])<int(r['requested'])),None)
    if first:print('limit',h,*[first[k]for k in ('tick','seq','reason','requested','limit','accepted','burnRemaining','fuelAtPort','futureHeat')])
  if name=='offers':
   q={r['courierJob']:r for r in a}
   cuts=[r for r in q.values()if asint(r['remainingAfter'])>asint(r['acceptedQuantity'])]
   print('offers',len(q),'cuts',len(cuts),'wheat',sum(r['item']=='minecraft:wheat' for r in cuts))
   for r in cuts:
    if r['item']=='minecraft:wheat'and r.get('PLACE'):
     print('cut',*[r.get(k)for k in ('town','seq','remainingAfter','availableAtPickup','allocationLimit','offeredQuantity','acceptedQuantity','usefulQuantity','TAKE','PLACE','effortRejectedDetours','deadlineRejectedDetours')])
