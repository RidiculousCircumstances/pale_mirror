"""Read saved diagnostic files only. Run with Python 3 and raw observation directory as argv[1]."""
import collections as c,csv,gzip,json,statistics as st,sys
from pathlib import Path
out=Path(__file__).resolve().parent
d=out.parent/'economy-diagnostics-20261216'
a=Path(sys.argv[1])
def table(name):
    with (d/(name+'.csv')).open() as f:return list(csv.DictReader(f))
world=json.loads((a/'observation-gate.json').read_text())['world']
def raw(name):
    seen=set()
    with gzip.open(a/(name+'.jsonl.gz'),'rt') as f:
        for line in f:
            r=json.loads(line)
            assert r['world']==world
            key=r.get('id',r.get('revision'))
            if key in seen:continue
            seen.add(key)
            yield r
flows=list(raw('flows'))
graph=table('graph-cuts')
days=table('settlements-days')
perf=table('performance-samples')
def cut(t,x):return [r for r in graph if r['town']==t and r['cut']==x][0]
buckets=c.Counter()
orders=c.Counter()
prev=None
samples=sorted((json.loads(r['body']) for r in raw('samples')),key=lambda x:x['tick'])
for r in samples:
    if prev:
        dt=min(80021,r['tick'])-max(55950,prev['tick'])
        if dt>0:
            for j in prev['jobs']:
                if j['kind']=='PRODUCTION':buckets[j['town'],j['item']]+=dt
            for j in prev['orders']:
                if j['item'] in ('minecraft:bread','minecraft:wheat'):orders[j['side'],j['item'],j['town']]+=dt
    prev=r
print('samples',len(samples),'max gap',max(y['tick']-x['tick'] for x,y in zip(samples,samples[1:])))
print('order ticks',[(k,v) for k,v in orders.items() if k[0]=='SELL'])
for lo,hi in [(7882,31918),(31918,55950),(55950,72000),(72000,80021),(80021,83519)]:
    ts=[float(r['tps']) for r in perf if r['tps'] and lo<int(r['tick'])<=hi]
    print(lo,hi,len(ts),round(st.median(ts),2),min(ts),sum(x<15 for x in ts),sum(f['quantity'] for f in flows if f['category']=='PRODUCTION_OUTPUT' and f['item']=='minecraft:bread' and lo<f['tick']<=hi))
for day in ['baseline','day-1','day-2','day-3']:
    group=[r for r in graph if r['cut']==day]
    actors=[json.loads(l)['diagnostic'] for l in (a/'cuts'/day/'actors.jsonl').read_text().splitlines()]
    sv=[j['starvationCurrentSeverity'] for j in actors]
    print(day,'severity',sum(v>0 for v in sv),st.median(sv),max(sv),'satiety',st.median(j['nutritionCurrentSatiety'] for j in actors),'need',sum(int(r['dailyBreadMaintenanceEstimate']) for r in group),'states',sum((c.Counter(json.loads(r['wheatStates'])) for r in group),c.Counter()),'no staff',sum(r['breadPermittedWorkers']=='0' for r in group))
rows=[]
for v in days:
    t=v['town']
    assert int(v['breadStart'])+int(v['breadProduced'])-int(v['breadMaterialMealDebit'])==int(v['breadEnd'])
    if v['period']!='day-3':continue
    h=cut(t,'day-3')
    ff=[f for f in flows if f['town']==t and f['item']=='minecraft:bread' and f['category']=='PRODUCTION_OUTPUT' and f['tick']<=int(v['tickEnd'])]
    stock=int(next(x['wheatEnd'] for x in days if x['town']==t and x['period']=='day-2'))
    grain=int(v['wheatExtracted'])
    assert stock+grain-int(v['wheatProductionInputDebit'])==int(v['wheatEnd'])
    rows.append(dict(town=v['name'],need=int(h['dailyBreadMaintenanceEstimate']),grain_start=stock,harvest=grain,food_ceiling=(stock+grain)//3,baked=int(v['breadProduced']),grain_end=int(v['wheatEnd']),warehouse=int(v['wheatUnclaimedWarehouse']),carried=int(v['wheatCarriedMixedActorsCargo']),permitted_d2=int(cut(t,'day-2')['breadPermittedWorkers']),permitted_d3=int(h['breadPermittedWorkers']),bread_job_ticks=buckets[t,'minecraft:bread'],other_production_job_ticks=sum(n for (town,item),n in buckets.items() if town==t and item!='minecraft:bread'),last_bread=max((f['tick'] for f in ff),default=0),output_events=len(ff),meal_debit=int(v['breadMaterialMealDebit']),meal_counter_change=int(v['individualMealConsequencesDelta'])))
with (out/'towns.csv').open('w') as f:
    w=csv.DictWriter(f,fieldnames=list(rows[0]),lineterminator='\n');w.writeheader();w.writerows(rows)
print({k:sum(t[k] for t in rows) for k in rows[0] if k!='town'})
for label in ('day-2','day-3'):
    group=[json.loads(l)['diagnostic'] for l in (a/'cuts'/label/'actors.jsonl').read_text().splitlines()]
    print(label,c.Counter(x['mealsConsumed'] for x in group), c.Counter(x['mealPlanningGate'] for x in group),c.Counter(x['mealPhase'] for x in group))
    tick=55950 if label=='day-2' else 80021
    print('meal items',c.Counter(r['quantity'] for r in flows if r['category']=='MEAL' and r['tick']<=tick))
for town in ('settlement:10','settlement:8','settlement:7','settlement:2'):
    tail=[r for r in samples if 62041<r['tick']<=80021]
    def wheat(r):return next((s['unclaimedWarehouse'] for s in r['stocks'] if s['item']=='minecraft:wheat' and s['town']==town),0)
    print(town,len(tail),min(map(wheat,tail)),max(map(wheat,tail)),sum(wheat(r)>=18 for r in tail),c.Counter(j['item'] or j['kind'] for r in tail for j in r['jobs'] if j['town']==town),sum(any(o['town']==town and o['item']=='minecraft:bread' and o['side']=='BUY' for o in r['orders']) for r in tail))
print('trade',sum(bool(r['contracts']) for r in samples),sum(bool(r['missions']) for r in samples),c.Counter(o['item'] for r in samples for o in r['orders'] if o['side']=='SELL'))
cross=c.Counter();overlap=c.Counter(); examples={}
for r in samples:
    if not 7882<=r['tick']<=80021:continue
    valid=[o for o in r['orders'] if o['expires']>r['tick'] and o['quantity']>0]
    for item in sorted({o['item'] for o in valid if o['side']=='SELL'}):
        pairs=[(b,s) for b in valid if b['side']=='BUY' and b['item']==item for s in valid if s['side']=='SELL' and s['item']==item and s['town']!=b['town']]
        if pairs:overlap[item]+=1
        pairs=[(b,s) for b,s in pairs if b['priceRaw']>=s['priceRaw']]
        if pairs:
            cross[item]+=1
            examples[item]=(r['tick'],pairs[0][0]['town'],pairs[0][1]['town'],pairs[0][0]['priceRaw'],pairs[0][1]['priceRaw'])
print('overlap',overlap,'cross',cross,examples)
for item in ['minecraft:oak_planks','minecraft:wheat']:
    q=[(r['tick'],next((s['unclaimedWarehouse'] for s in r['stocks'] if s['town']=='settlement:10' and s['item']==item),0)) for r in tail]
    print('Mossbrook',item,q[0],q[-1],min(v for _,v in q),max(v for _,v in q))
print('Mossbrook bread',[(r['tick'],j['phase']) for r in tail for j in r['jobs'] if j['town']=='settlement:10' and j['item']=='minecraft:bread'])
print('first 5',[(r['tick'],r['town'],r['quantity']) for r in sorted(flows,key=lambda x:x['tick']) if r['category']=='MEAL'][:5])
print('day3 job ticks',c.Counter({k:sum(v for (_,i),v in buckets.items() if i==k) for _,k in buckets}))
for lo,hi in [(8072,31918),(31918,55950),(55950,72000),(72000,80021),(80021,83519)]:
    q=[min(perf,key=lambda v:abs(int(v['tick'])-n)) for n in (lo,hi)]
    print('effective TPS',*[r['tick'] for r in q],round((int(q[1]['tick'])-int(q[0]['tick']))/(float(q[1]['at'])-float(q[0]['at'])),2))
facts=[]
for path in sorted((a/'graphs').glob('*/settlement-*.json')):
    graph_raw=json.loads(path.read_text())
    assert graph_raw['metadata']['incarnation']==world
    facts.extend(n['facts'] for n in graph_raw['nodes'] if n['id']=='need:intersettlement-trade')
print('trade graphs',len(facts),{x:sum(bool(f.get(x)) for f in facts) for x in ('sales','incoming','job','exchange','resourcePending','moneyPending')})
print('3 days meal',c.Counter(r['quantity'] for r in flows if r['category']=='MEAL' and r['tick']<=80021))
print('samples in 3 days',sum(7882<=r['tick']<=80021 for r in samples))
