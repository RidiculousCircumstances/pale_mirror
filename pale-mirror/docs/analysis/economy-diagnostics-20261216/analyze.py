"""Recompute descriptive tables from retained, single-world observation evidence."""
import collections,csv,gzip,json,os,pathlib,sys,statistics
R=pathlib.Path(os.environ.get("PM_ECONOMY_RAW",str(pathlib.Path(__file__).resolve().parent)))
OUT=pathlib.Path(sys.argv[1]) if len(sys.argv)>1 else R/'analysis'
OUT.mkdir(parents=True,exist_ok=True)
gate=json.loads((R/'observation-gate.json').read_text());W=gate['world']
def retained(table):
    seen=set();result=[]
    with gzip.open(R/(table+'.jsonl.gz'),'rt') as f:
        for line in f:
            x=json.loads(line);assert x['world']==W
            key=x.get('id',x.get('revision'))
            if key not in seen:seen.add(key);result.append(x)
    return result
samples=[json.loads(x['body']) for x in retained('samples')]
samples.sort(key=lambda x:x['tick'])
flows=retained('flows');sales=retained('sales');gaps=retained('gaps')
def writecsv(name,rows):
    if not rows:return
    with (OUT/name).open('w',newline='') as f:
        w=csv.DictWriter(f,fieldnames=list(rows[0]),lineterminator="\n");w.writeheader();w.writerows(rows)
def actors(label):
    return [json.loads(l) for l in (R/'cuts'/label/'actors.jsonl').read_text().splitlines()]
def models(label):
    return {x['town']:x['diagnostic'] for x in map(json.loads,(R/'cuts'/label/'economic.jsonl').read_text().splitlines()) if x['kind']=='production_model' and 'diagnostic' in x}
def stock(b,town,item):
    pub=any(p['status']=='PUBLISHED' and 'kind=RESOURCE_CUSTODY,' in p['owner'] and f'subject=SubjectId[value={town}]' in p['owner'] for p in b['publications'])
    row=next((x for x in b['stocks'] if x['town']==town and x['item']==item),None)
    if row is not None and pub:return row
    return {k:0 if pub else 'UNKNOWN' for k in ['total','stored','carried','other','claimed','unclaimedWarehouse']}
b0=json.loads((R/'baseline-snapshot.json').read_text());bounds=[('baseline',b0)]
for n in range(1,6):
    if (R/f'day-{n}-snapshot.json').exists() and (R/'cuts'/f'day-{n}'/'receipt.json').exists():bounds.append((f'day-{n}',json.loads((R/f'day-{n}-snapshot.json').read_text())))
# A censored run retains a separate final partial interval, never a complete day.
if (R/'final-snapshot.json').exists() and (R/'cuts/final/receipt.json').exists():
    final=json.loads((R/'final-snapshot.json').read_text())
    if final['tick']>bounds[-1][1]['tick']:bounds.append(('final',final))
rows=[];nutrition=[];fieldrows=[];previous_actors={};prevmodels={}
for label,b in bounds:
    aa=actors(label);mm=models(label)
    for town in b['settlements']:
        tid=town['id'];group=[x for x in aa if x['town']==tid];known=[x['diagnostic'] for x in group if x.get('diagnostic',{}).get('status')=='ok'];alive=[d for d in known if d.get('authorityDead') is False];fed=[d for d in alive if isinstance(d.get('nutritionCurrentSatiety'),int)];hungry=sum(d['nutritionCurrentSatiety']<1001 for d in fed);first=known[0] if known else {}
        nutrition.append({'cut':label,'town':tid,'name':town['name'],'populationSnapshot':town['residents'],'profilesExpected':len(group),'profilesKnown':len(known),'alive':len(alive),'dead':sum(d.get('authorityDead') is True for d in known),'nutritionKnown':len(fed),'nutritionUnknown':len(group)-len(known)+len(alive)-len(fed)+sum(not isinstance(d.get('authorityDead'),bool) for d in known),'hungry':hungry,'hungryFraction':hungry/len(fed) if fed else 'UNKNOWN','starving':sum(d['nutritionCurrentSatiety']==0 for d in fed),'actorTickMin':min((d['worldTick'] for d in known),default='UNKNOWN'),'actorTickMax':max((d['worldTick'] for d in known),default='UNKNOWN'),'mealOperationsActive':sum(d.get('mealStage') not in (None,'NONE') for d in alive),'homeBread':first.get('homeBread','UNKNOWN'),'homeBoundBread':first.get('homeBoundBread','UNKNOWN'),'homeMealsConsumed':first.get('homeMealsConsumed','UNKNOWN'),'individualMealsConsumed':sum(d.get('mealsConsumed',0) for d in known),'homeColdSources':first.get('homeColdSources','UNKNOWN'),'homeLoadingSources':first.get('homeLoadingSources','UNKNOWN'),'homeSourceConflicts':first.get('homeSourceConflicts','UNKNOWN')})
        fieldrows.append({'cut':label,'town':tid,'fieldCount':first.get('fieldCount','UNKNOWN'),'fieldCells':first.get('fieldCells','UNKNOWN'),'fieldGrowing':first.get('fieldGrowing','UNKNOWN'),'fieldMature':first.get('fieldMature','UNKNOWN'),'fieldBare':first.get('fieldBare','UNKNOWN'),'fieldBlocked':first.get('fieldBlocked','UNKNOWN'),'fieldJobs':first.get('fieldJobs','UNKNOWN'),'fieldPendingColumns':first.get('fieldPendingColumns','UNKNOWN'),'cumulativeHarvests':json.dumps(mm.get(tid,{}).get('cultivationExecution',{}).get('cumulativeHarvests','UNKNOWN'),sort_keys=True),'cumulativeOutput':json.dumps(mm.get(tid,{}).get('cultivationExecution',{}).get('cumulativeOutput','UNKNOWN'),sort_keys=True),'residentsWithEconomicWorkKinds':sum(bool(d.get('economicWorkKinds')) for d in alive),'mealActive':sum(d.get('mealStage') not in (None,'NONE') for d in alive),'productionActive':sum(d.get('productionStage') not in (None,'NONE') for d in alive),'personalPurposes':json.dumps(dict(collections.Counter(d.get('personalPurpose','UNKNOWN') for d in alive)),sort_keys=True),'bodyGates':json.dumps(dict(collections.Counter(d.get('bodyColdGate','UNKNOWN') for d in alive)),sort_keys=True)})
    if label=='baseline':previous_actors={x['id']:x.get('diagnostic',{}) for x in aa};prevmodels=mm;continue
    priorlabel,prior=bounds[bounds.index((label,b))-1]
    for town in b['settlements']:
        tid=town['id'];starttown=next(t for t in prior['settlements'] if t['id']==tid);lo=starttown['asOfTick'];hi=town['asOfTick'];ff=[f for f in flows if f['town']==tid and lo<f['tick']<=hi];ss=[s for s in sales if (s['seller']==tid or s['buyer']==tid) and lo<s['tick']<=hi]
        a=stock(prior,tid,'minecraft:bread');z=stock(b,tid,'minecraft:bread')
        def qty(item,cat):return sum(f['quantity'] for f in ff if f['item']==item and f['category']==cat)
        produced=qty('minecraft:bread','PRODUCTION_OUTPUT');debited=qty('minecraft:bread','MEAL');delta=z['total']-a['total'] if isinstance(z['total'],int) and isinstance(a['total'],int) else 'UNKNOWN';residual=delta-produced+debited if isinstance(delta,int) else 'UNKNOWN'
        nr=next(n for n in nutrition if n['cut']==label and n['town']==tid);fr=next(n for n in fieldrows if n['cut']==label and n['town']==tid)
        relevant_gaps=[g for g in gaps if lo<g['tick']<=hi]
        row={'period':label,'town':tid,'name':town['name'],'tickStart':lo,'tickEnd':hi,'ticks':hi-lo,'fullScheduledDay':label.startswith('day-'),'populationDeclared':town['residents'],'aliveKnown':nr['alive'],'deadKnown':nr['dead'],'profilesExpected':nr['profilesExpected'],'profilesKnown':nr['profilesKnown'],'nutritionUnknown':nr['nutritionUnknown'],'hungry':nr['hungry'],'nutritionKnown':nr['nutritionKnown'],'hungryFraction':nr['hungryFraction'],'starving':nr['starving'],'breadStart':a['total'],'breadEnd':z['total'],'breadProduced':produced,'breadMaterialMealDebit':debited,'breadImportsDelivered':'UNKNOWN','breadExportsDelivered':'UNKNOWN','breadLosses':'UNKNOWN','unexplainedResidual':residual,'breadStored':z['stored'],'breadCarriedMixedActorsCargo':z['carried'],'breadOther':z['other'],'breadClaimedSubset':z['claimed'],'breadUnclaimedAllCustody':z['total']-z['claimed'] if isinstance(z['total'],int) and isinstance(z['claimed'],int) else 'UNKNOWN','breadWithResidents':'UNKNOWN','breadInTransit':'UNKNOWN','breadUnclaimedWarehouse':z['unclaimedWarehouse'],'breadSalesToTown':sum(s['quantity'] for s in ss if s['item']=='minecraft:bread' and s['buyer']==tid),'breadSalesFromTown':sum(s['quantity'] for s in ss if s['item']=='minecraft:bread' and s['seller']==tid),'wheatExtracted':qty('minecraft:wheat','EXTRACTION'),'wheatProductionInputDebit':qty('minecraft:wheat','PRODUCTION_INPUT'),'wheatEnd':stock(b,tid,'minecraft:wheat')['total'],'wheatStored':stock(b,tid,'minecraft:wheat')['stored'],'wheatCarriedMixedActorsCargo':stock(b,tid,'minecraft:wheat')['carried'],'wheatUnclaimedWarehouse':stock(b,tid,'minecraft:wheat')['unclaimedWarehouse'],'fieldCells':fr['fieldCells'],'fieldGrowing':fr['fieldGrowing'],'fieldMature':fr['fieldMature'],'fieldBare':fr['fieldBare'],'fieldJobs':fr['fieldJobs'],'productionActiveResidents':fr['productionActive'],'completedBreadBatchesFromOutput':produced,'batchesStarted':'UNKNOWN','bakeryUtilization':'UNKNOWN','telemetryGapCount':len(relevant_gaps)}
        current=[x for x in aa if x['town']==tid];common=[(x['diagnostic'],previous_actors[x['id']]) for x in current if x.get('diagnostic',{}).get('status')=='ok' and previous_actors.get(x['id'],{}).get('status')=='ok' and isinstance(x['diagnostic'].get('mealsConsumed'),int) and isinstance(previous_actors[x['id']].get('mealsConsumed'),int)];row['individualMealConsequencesDelta']=sum(d.get('mealsConsumed',0)-p.get('mealsConsumed',0) for d,p in common);row['mealCounterMatchedProfiles']=len(common)
        rows.append(row)
    previous_actors={x['id']:x.get('diagnostic',{}) for x in aa};prevmodels=mm
writecsv('settlements-days.csv',rows);writecsv('nutrition-cuts.csv',nutrition);writecsv('field-worker-cuts.csv',fieldrows)
worldrows=[]
for label,b in bounds:
    bread=[s for s in b['stocks'] if s['item']=='minecraft:bread'];nr=[n for n in nutrition if n['cut']==label]
    worldrows.append({'cut':label,'snapshotTick':b['tick'],'townTickMin':min(t['asOfTick'] for t in b['settlements']),'townTickMax':max(t['asOfTick'] for t in b['settlements']),'allPublicationsReady':all(p['status']=='PUBLISHED' for p in b['publications']),'breadTotalAllEconomicOwners':sum(s['total'] for s in bread),'breadStored':sum(s['stored'] for s in bread),'breadCarriedMixedActorsCargo':sum(s['carried'] for s in bread),'breadOther':sum(s['other'] for s in bread),'breadClaimedSubset':sum(s['claimed'] for s in bread),'breadOwnersOutside12Towns':json.dumps([s for s in bread if s['town'] not in {t['id'] for t in b['settlements']}]),'livingProfilesKnown':sum(n['alive'] for n in nr),'deadKnown':sum(n['dead'] for n in nr),'hungryKnown':sum(n['hungry'] for n in nr),'starvingKnown':sum(n['starving'] for n in nr),'nutritionUnknown':sum(n['nutritionUnknown'] for n in nr),'mealConsequencesCumulative':sum(n['individualMealsConsumed'] for n in nr)})
writecsv('world-cuts.csv',worldrows)
partialrows=[]
if (R/'partial-end-snapshot.json').exists():
    end=json.loads((R/'partial-end-snapshot.json').read_text());start=bounds[-1][1]
    for town in end['settlements']:
        tid=town['id'];lo=next(t['asOfTick'] for t in start['settlements'] if t['id']==tid);hi=town['asOfTick'];a=stock(start,tid,'minecraft:bread');z=stock(end,tid,'minecraft:bread');ff=[f for f in flows if f['town']==tid and lo<f['tick']<=hi]
        produced=sum(f['quantity'] for f in ff if f['item']=='minecraft:bread' and f['category']=='PRODUCTION_OUTPUT');debit=sum(f['quantity'] for f in ff if f['item']=='minecraft:bread' and f['category']=='MEAL')
        partialrows.append({'period':'PARTIAL_AFTER_DAY_3','town':tid,'name':town['name'],'tickStart':lo,'tickEnd':hi,'ticks':hi-lo,'days':(hi-lo)/24000,'populationDeclared':town['residents'],'nutritionAtEnd':'UNKNOWN_NOT_CAPTURED','breadStart':a['total'],'breadEnd':z['total'],'breadProduced':produced,'breadMaterialMealDebit':debit,'unexplainedResidual':z['total']-a['total']-produced+debit if isinstance(a['total'],int) and isinstance(z['total'],int) else 'UNKNOWN','wheatEnd':stock(end,tid,'minecraft:wheat')['total'],'breadImportsDelivered':'UNKNOWN','breadExportsDelivered':'UNKNOWN','breadLosses':'UNKNOWN'})
writecsv('partial-period.csv',partialrows)
graphrows=[]
for path in sorted((R/'graphs').glob('*/settlement-*.json')):
    graph=json.loads(path.read_text());meta=graph['metadata'];assert meta['incarnation']==W
    nodes={n['id']:n for n in graph['nodes']};field=nodes.get('source:field:WHEAT_FIELD',{});facts=field.get('facts',{});bread=nodes.get('recipe:pale_mirror:bread',{});bf=bread.get('facts',{});stations=[n for n in graph['nodes'] if n['kind']=='STATION' and n['facts'].get('capability')=='BAKING'];need=nodes.get('need:nutrition',{}).get('facts',{});trade=nodes.get('need:intersettlement-trade',{}).get('facts',{});tool=nodes.get('source:field:WHEAT_FIELD/tool',{}).get('facts',{})
    graphrows.append({'cut':path.parent.name,'town':meta['settlement'],'tick':meta['worldTick'],'allPublicationsReady':meta['allCapturedPublicationsReady'],'wheatCells':facts.get('cells','UNKNOWN'),'wheatStates':json.dumps(facts.get('cropStates','UNKNOWN'),sort_keys=True),'wheatGrowthStages':json.dumps(facts.get('plantGrowthStages','UNKNOWN'),sort_keys=True),'wheatSowingCells':facts.get('sowingCells','UNKNOWN'),'wheatBlockedWorkAccess':facts.get('workAccessBlockedCells','UNKNOWN'),'lastBiologicalTick':facts.get('lastBiologicalTick','UNKNOWN'),'wheatJobs':len(facts['jobs']) if 'jobs' in facts else 'UNKNOWN','bakeriesPublished':len(stations),'bakeriesWithWorker':sum(bool(n['facts'].get('worker')) for n in stations),'bakeriesWithOperation':sum(bool(n['facts'].get('hasOperation')) for n in stations),'bakeriesWithSupply':sum(bool(n['facts'].get('hasSupply')) for n in stations),'breadRecipeConnection':bread.get('connection','UNKNOWN'),'breadRecipeObservation':bread.get('observation','UNKNOWN'),'breadRecipeReasons':json.dumps(bread.get('reasons','UNKNOWN')),'breadPermittedWorkers':bf.get('workCapacity',{}).get('permittedWorkers','UNKNOWN'),'dailyBreadMaintenanceEstimate':need.get('dailyBreadMaintenance','UNKNOWN'),'breadImmediateDemandEstimate':need.get('breadImmediate','UNKNOWN'),'serviceableFieldToolsObserved':tool.get('serviceableObservedToolCount','UNKNOWN'),'fieldToolUsableWear':tool.get('observedUsableWear','UNKNOWN'),'breadBuyIntents':sum(i.get('quantity',0) for i in trade.get('intents',[]) if i.get('item')=='minecraft:bread' and i.get('side')=='BUY'),'breadSellIntents':sum(i.get('quantity',0) for i in trade.get('intents',[]) if i.get('item')=='minecraft:bread' and i.get('side')=='SELL'),'tradeIncoming':json.dumps(trade.get('incoming','UNKNOWN'),sort_keys=True)})
    record=graphrows[-1]
    record['bakeryPorts']=json.dumps({n['label']:n['facts'].get('ports','UNKNOWN') for n in stations},sort_keys=True)
    record['bakeryOperations']=json.dumps({n['label']:n['facts'].get('operation') for n in stations},sort_keys=True)
    fuelitems={}
    for edge in graph['edges']:
        if edge['to']=='recipe:pale_mirror:bread/fuel' and edge['relation']=='FUEL_ALTERNATIVE':
            item=nodes.get(edge['from'],{}).get('facts',{});known=item.get('stockObserved') is True
            fuelitems[edge['from']]={'burnTicksPerItem':edge['quantity'],'stockObserved':known,'totalOwned':item.get('totalOwned','UNKNOWN') if known else 'UNKNOWN','storedUnclaimed':item.get('storedUnclaimed','UNKNOWN') if known else 'UNKNOWN'}
    record['breadFuelAvailability']=json.dumps(fuelitems,sort_keys=True)
writecsv('graph-cuts.csv',graphrows)
jobtimes=collections.defaultdict(float)
for a,b in zip(samples,samples[1:]):
    if b['tick']<=gate['anchorTick']:continue
    dt=b['tick']-max(a['tick'],gate['anchorTick'])
    if not 0<dt<500:continue
    for job in a['jobs']:jobtimes[(job['town'],job['kind'],job['phase'],'WORK_PREFERENCE' if a['tick']%24000<12000 else 'FREE_PREFERENCE')]+=dt
writecsv('job-phase-sampled-ticks.csv',[{'town':k[0],'kind':k[1],'phase':k[2],'baseSchedulePreference':k[3],'sampledJobTicks':v,'meaning':'snapshot-weighted occupancy; preference is NOT actual arbitration/idle/stall'} for k,v in sorted(jobtimes.items())])
summary={'world':W,'sourceCommit':gate['sourceCommit'],'anchorTick':gate['anchorTick'],'lastRetainedTick':samples[-1]['tick'] if samples else None,'cuts':[x[0] for x in bounds],'samples':len(samples),'flows':len(flows),'sales':len(sales),'gaps':gaps,'breadFlows':[x for x in flows if x['item']=='minecraft:bread'],'flowTotals':[{'town':k[0],'item':k[1],'category':k[2],'quantity':v} for k,v in sorted(collections.Counter({}).items())]}
counter=collections.Counter()
for f in flows:
    if f['tick']>gate['anchorTick']:counter[(f['town'],f['item'],f['category'])]+=f['quantity']
summary['flowTotals']=[{'town':k[0],'item':k[1],'category':k[2],'quantity':v} for k,v in sorted(counter.items())]
(OUT/'summary.json').write_text(json.dumps(summary,indent=2)+'\n')
perf={}
with gzip.open(R/'performance.jsonl.gz','rt') as f:
    for line in f:
        x=json.loads(line).get('data',{});latest=x.get('latest') or {}
        if latest.get('worldInstance')!=W or latest.get('processInstance')!=gate['process']:continue
        for point in x.get('history',[]):
            if point['at']>=gate['at']:perf[point['at']]=point
points=sorted(perf.values(),key=lambda p:p['at']);tps=[p['tps'] for p in points if isinstance(p.get('tps'),(int,float))]
performance={'process':gate['process'],'points':len(points),'tpsKnown':len(tps),'minTPS':min(tps) if tps else None,'medianTPS':statistics.median(tps) if tps else None,'samplesBelow15TPS':sum(t<15 for t in tps),'latestPoints':points[-10:],'scope':'deduplicated cached performance samples, not a whole-run profiler; no post-GC live-set claim'}
(OUT/'performance-summary.json').write_text(json.dumps(performance,indent=2)+'\n')
writecsv('performance-samples.csv',points)
print(json.dumps({'cuts':summary['cuts'],'samples':len(samples),'flows':len(flows),'lastTick':summary['lastRetainedTick'],'rows':len(rows)}))
