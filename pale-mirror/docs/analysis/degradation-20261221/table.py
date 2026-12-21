"""Run from economy-implementation-20261221 with PYTHONPATH=../production-chain-20261221:../food-after-20261221"""
import csv, sys, json
from daily import index, energy
from flows import sql, end, c
lo, hi = 3168000, 3240000
assert end>=hi and not sql('select tick from gaps where world=? and tick>=? and tick<?',lo,hi)
snap=[index('c',k) for k in range(4)]
for people,towns in snap:
    assert all(t['processInstance']=='a3bb82e3-d258-4607-8a34-e569c0fb2eef' for t in towns.values())
out=csv.writer(sys.stdout,lineterminator='\n')
out.writerow('version day town pop need wheat baked eaten newHoes wearStart wearEnd zero low fed'.split())
for version,rows in [('B',json.load(open('baseline-flows.json'))),('C',sql('select tick,town,item,category,quantity from flows where world=? and tick>=? and tick<?',lo,hi))]:
    counts=c.defaultdict(c.Counter)
    for tick,h,item,kind,n in rows:
        if lo<=tick<hi:
            for town in (h,'all'):
                r=counts[(tick-lo)//24000,town]
                r[item,kind]+=n
                if item.endswith('_hoe') and kind=='PRODUCTION_OUTPUT':r['hoes']+=n
    for day in range(3):
        a,b=snap[day]
        z,d=snap[day+1]
        for town in ['all']+sorted(b,key=lambda h:int(h.split(':')[1])):
            group=[h for h in b if town in ('all',h)]
            persons=[p for p in a if a[p]['owner'] in group]
            need=sum(a[p]['nutritionMetabolismPermille'] for p in persons)/500
            def wear(towns):
                return sum(v['remainingWear']-v['items'] for h in group for k,v in towns[h]['equipmentWear'].items() if k.endswith('_hoe'))
            r=counts[day,town]
            grain=r['minecraft:wheat','EXTRACTION']
            baked=r['minecraft:bread','PRODUCTION_OUTPUT']
            assert r['minecraft:wheat','PRODUCTION_INPUT']==3*baked
            stats=[wear(b),wear(d),*energy(z,persons)] if version=='C' else ['']*5
            out.writerow([version,day+1,town,len(persons),need,grain,baked,r['minecraft:bread','MEAL'],r['hoes'],*stats])
