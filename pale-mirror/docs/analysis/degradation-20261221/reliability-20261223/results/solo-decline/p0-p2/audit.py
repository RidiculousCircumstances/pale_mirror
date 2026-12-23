"""Run offline with the economic-reliability-20261223 artefact root as sole argument."""
from collections import Counter
from pathlib import Path
import sqlite3, json, sys, re

root = Path(sys.argv[1])
fuels = ('_log', '_planks', ':coal', ':charcoal')
def amount(b, suffix, field='total'):
    return sum(r[field] for r in b['stocks'] if r['item'].endswith(suffix))

for side in ('solo-a','solo-b'):
    path = root / side
    db = sqlite3.connect((path/'window.sqlite').resolve().as_uri()+'?mode=ro', uri=True)
    days = json.loads((path/'daily-detailed.json').read_text())['days']
    for start,end in [(11,20),(21,30),(30,30)]:
        window = days[start-1]['start'], days[end-1]['end']
        stats = Counter()
        for t,raw in db.execute('select tick,body from samples where tick>? and tick<=? order by tick',window):
            b = json.loads(raw)
            stats['samples'] += 1
            stats['no_fuel'] += not amount(b,fuels)
            if amount(b,':bread'): continue
            stats['empty'] += 1
            if amount(b,':wheat','unclaimedWarehouse') < 3:
                state = 'low_free_wheat'
            elif not amount(b,fuels):
                state = 'no_fuel_stock'
            elif not amount(b,fuels,'unclaimedWarehouse'):
                state = 'no_free_fuel'
            else:
                phases = [j['phase'] for j in b['jobPhases'] if j['kind']=='PRODUCTION']
                state = 'work' if 'WORK' in phases else 'other_operation' if phases else 'no_operation'
            stats[state] += 1
        assert stats['samples'] == 240*(end-start+1)
        flows = Counter()
        for t,k,i,n in db.execute('select tick,category,item,quantity from flows where tick>? and tick<=?',window):
            if k=='FUEL' or (k=='EXTRACTION' and i.endswith(('_log',':coal'))) or (k=='PRODUCTION_OUTPUT' and i.endswith(('_planks','_hoe'))):
                flows[k+'_'+i.split('_')[-1].split(':')[-1]] += n
            if k=='PRODUCTION_OUTPUT' and i=='minecraft:bread':
                flows['receipts'] += 1
                flows['bread'] += n
                if n>=5:
                    flows['large_receipts'] += 1
                    flows['large_bread'] += n
        print(side,start,end,dict(stats),dict(flows))
    for row in (path/'retained-household-production.tsv').read_text().splitlines():
        _,_,actor,t,phase,stage,seq,job = row.split('\t',7)
        if 'bakery' in job:
            print(side,t,actor,stage,re.search('bakery(?:-east|-west)?',job)[0],
                  re.search('work=(\\w+)',job)[1],re.findall(r'batches=\d+|outputQuantity=\d+|sequence=\d+, recipe=',job)[:3])
    db.close()

archive = root/'decline'
tools = Counter()
for row in open(archive/'exact-equipment-final.jsonl'):
    eq = json.loads(row)['value']['equipment']
    item = eq['lastItem']
    if not item or not item['itemKind'].endswith('_hoe'): continue
    remaining = item['condition']['maximumDamage']-item['condition']['damage']
    tools[(item['custody']['_type'],remaining>=2,bool(eq['reservation']))] += 1
print('hoes custody,usable,reserved',dict(tools))
for row in open(archive/'fungible-stock-decoded.jsonl'):
    if 'bakery-95535' not in row: continue
    value = json.loads(row)['value']
    use = value.get('use',{})
    if value['_type']=='StationStockCold' and use['_type']=='Recipe':
        print('recipe',use['operation']['progress'],str(use['output'])[:380])
for row in open(root/'solo-a/forecast-diagnostic-samples-v2.jsonl'):
    x=json.loads(row)
    print(x['worldTick'],x['foodOutlook']['asOfTick'],x['foodOutlook']['householdNeed'],x['foodOutlook']['plannedBake'],
          [(v['station']['value'],v['batches']) for v in x['productionWorkplaces'] if 'bread' in v['recipe']],
          sum(v['batches'] for v in x['productionWorkplaces'] if 'repair_' in v['recipe'] and 'hoe' in v['recipe']))

# Compare the first WORK after a pause with all other observations inside pauses.
for side in ('solo-a','solo-b'):
    path = root / side
    db = sqlite3.connect((path/'window.sqlite').resolve().as_uri()+'?mode=ro', uri=True)
    days = json.loads((path/'daily-detailed.json').read_text())['days']
    for start,end in [(11,20),(21,30)]:
        counter=Counter()
        prev=[]
        for t,raw in db.execute('select tick,body from samples where tick>? and tick<=? order by tick',
                                (days[start-1]['start'],days[end-1]['end'])):
            b=json.loads(raw)
            seq=b['settlements'][0]['productionPlanSequence']
            work=any(j['phase']=='WORK' and j['kind']=='PRODUCTION' for j in b['jobPhases'])
            if len(prev)>=10 and not any(j[1] for j in prev[-10:]):
                change = seq != prev[-2][0]
                counter[('restart' if work else 'still_off', change)] += 1
                if work and len(prev)>=30 and not any(j[1] for j in prev[-30:]):
                    print('long',side,t,prev[-30][0],prev[-2][0],seq,amount(b,':bread'))
            prev.append((seq,work))
        print('review',side,start,end,dict(counter))
    db.close()

for row in open(root/'solo-a/forecast-diagnostic-samples-v2.jsonl'):
    x = json.loads(row)
    s = x['productionPreparation']
    f = s['completedSearches']['DOMESTIC']
    m = s['completedMarketAssessments']['DOMESTIC']
    c = m.get('baselineCoverage',{})
    demand = f['search']['demand']
    print('search',x['worldTick'],m.get('capturedTick'),f['tick'],s['lastDomesticTick'],
          f['key']==s['executionAllowance']['resultKey'],f['search']['assessment'],demand['stop'],demand['work'],
          demand['quantitySampleLimited'],[c.get(k,{}).get('minecraft:bread') for k in ['urgent','quantities','targets']],
          c.get('demandCovered'),len(demand['roots']))
    print('hoe conflicts',Counter((r['item'].split(':')[-1],r['conflict']) for r in demand['roots'] if 'hoe' in r['item']))

for side, first, last in [('solo-a',714866,719100),('solo-a',467171,474100),('solo-b',704000,722402)]:
    db=sqlite3.connect((root/side/'window.sqlite').resolve().as_uri()+'?mode=ro',uri=True)
    print('timeline',side,first,last)
    previous=None
    for t,raw in db.execute('select tick,body from samples where tick between ? and ? order by tick',(first,last)):
        b=json.loads(raw)
        state=(b['settlements'][0]['productionPlanSequence'] if side=='solo-a' else None,
               [(j['phase'],j['count']) for j in b['jobPhases'] if j['kind']=='PRODUCTION'],
               amount(b,':bread'),amount(b,':wheat','unclaimedWarehouse'),amount(b,fuels),amount(b,fuels,'unclaimedWarehouse'))
        if previous!=state: print(t,*state)
        previous=state
    print('fuel and logs',list(db.execute("select tick,category,item,quantity from flows where tick between ? and ? and (category='FUEL' or (category='EXTRACTION' and item like '%log')) order by tick limit 10",(first,last))))
    db.close()
