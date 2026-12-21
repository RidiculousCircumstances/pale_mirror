"""Cross-check fixed Observatory intervals against owner publication sequences."""
from census import *
import re

def stock(version,offset,tick):
    totals=defaultdict(Counter)
    seq={}
    meta={}
    for rec in data(f'{version}-stock-{offset}/fungible-stock-final.jsonl'):
        state=rec['value']
        h=int(state['owner']['subject']['value'].split(':')[-1])
        resources=state['resources']
        for account in resources['accounts'].values():
            for lot,n in account['lotQuantities'].items():
                kind=resources['lots'][lot]['itemKind'].split(':')[-1]
                totals[h][kind]+=n
        for key,n in state['operationSequences'].items():
            seq[h,key]=n
        for key,op in state['stationUses'].items():
            op=op['operation']
            seq[h,'Requester[client='+key+', kind='+op['kind']+']']=op['sequence']
        plan=state['allocations']['plan'] or {}
        evidence=plan.get('materialProgramme') or {}
        captured=evidence.get('capturedAtTick')
        meta[h]=dict(version=version,offset=offset,town=h,tick=tick,sequence=plan.get('sequence'),
                forecastAge=tick-captured if captured else None,events=len(evidence.get('witness',{}).get('events',[])))
    ids=set()
    for rec in data(f'{version}-stock-{offset}/exact-equipment-final.jsonl'):
        item=rec['value']['equipment']['lastItem']
        assert item['id']['value'] not in ids
        ids.add(item['id']['value'])
        h=int(item['economicOwnerId']['value'].split(':')[-1])
        totals[h][item['itemKind'].split(':')[-1]]+=1
    assert len(meta)==12
    return totals,seq,meta

def evaluate(version,days=3):
    start=json.load(open('range-'+version+'.json'))['start']
    end=start+days*24000
    assert db.execute('select last_tick from worlds where world=?',(world,)).fetchone()[0]>=end+200
    assert not db.execute('select 1 from gaps where world=? and tick>=? and tick<?',(world,start,end)).fetchone()
    rows=[]
    moments=[stock(version,i*24000,start+i*24000) for i in range(days+1)]
    save(version+'-age',[r for _,_,values in moments for r in values.values()])
    for i,j in [(t,t+1) for t in range(days)]+([(0,days)] if days>1 else []):
        lo,hi=start+24000*i,start+24000*j
        initial,a,_=moments[i]
        final,b,_=moments[j]
        actions=defaultdict(Counter)
        for tick,home,item,category,n,op in db.execute('select tick,town,item,category,quantity,id from flows where world=? and tick>=? and tick<?',(world,lo-200,hi+200)):
            town=int(home.split(':')[-1])
            item=item.split(':')[-1]
            match=re.search(r'OwnerOperationId\[producer=(.*?), sequence=(\d+)\]',op)
            fits=lo<=tick<hi
            physical=fits
            if match:
                key=(town,'Requester[client='+match[1]+']')
                if key in b: physical=a.get(key,0)<int(match[2])<=b[key]
            sign=1 if category in ('EXTRACTION','PRODUCTION_OUTPUT') else -1
            if fits: actions[town,item][category]+=n
            if physical!=fits:actions[town,item]['boundaryCorrection']+=sign*n*(1 if physical else -1)
        for seller,buyer,item,n in db.execute('select seller,buyer,item,quantity from sales where world=? and tick>=? and tick<?',(world,lo,hi)):
            for home,key in [(seller,'sold'),(buyer,'bought')]:
                actions[int(home.split(':')[-1]),item.split(':')[-1]][key]+=n
        for h in range(1,13):
            for item in sorted(initial[h].keys()|final[h].keys()|{k for t,k in actions if t==h}):
                flow=actions[h,item]
                net=flow['EXTRACTION']+flow['PRODUCTION_OUTPUT']+flow['bought']-flow['sold']-flow['PRODUCTION_INPUT']-flow['FUEL']-flow['MEAL']
                diff=final[h][item]-initial[h][item]-net
                rows.append(dict(version=version,start=i,end=j,town=h,item=item,opening=initial[h][item],closing=final[h][item],**dict(flow),
                    residual=diff-flow['boundaryCorrection']))
    save(version+'-balance',rows)
    bad=Counter()
    for row in rows:
        if row['start']==0 and row['end']==days and row['residual']:bad[row['item']]+=abs(row['residual'])
    print('unmatched',bad)

if __name__=='__main__':evaluate(sys.argv[1],int(sys.argv[2]))
