"""Create portable, reduced test cases from read-only retained observations."""
import hashlib, json, csv, os
from pathlib import Path
from collections import defaultdict
D = Path(__file__).resolve().parent
W = Path(os.getenv('PM_WORK', '/home/rd/proj/pale-mirror-work'))
A = W / 'economy-architecture-00-10-20261222'
records = []
def read(path):
    raw = path.read_bytes()
    records.append((str(path.relative_to(W)), hashlib.sha256(raw).hexdigest()))
    return raw
def write(name, header, rows):
    with (D / name).open('w', newline='') as f:
        w = csv.writer(f, lineterminator='\n')
        w.writerow(header.split())
        w.writerows(rows)
def extract():
    cases = []
    old = list(csv.DictReader((D.parent/'economy-references-20261222/inputs.csv').open()))
    saved = json.loads((D/'cases.json').read_text()) if (D/'cases.json').exists() else None
    paths = [W/r['source'] for r in old] + ([
        W/r['source'] for r in saved[15:]] if saved else sorted(A.rglob('input-*.json')))
    for j,path in enumerate(paths):
        raw = path.read_bytes()
        x = json.loads(raw)
        if x.get('kind') != 'PORTFOLIO':
            continue
        sha = hashlib.sha256(raw).hexdigest()
        if j < 15:
            assert sha == old[j]['sha256']
        if saved:
            assert sha == saved[j]['sha']
        alt, = x['query']['alternatives']
        p = alt['production']
        b = p['basis']
        assert not (p['accepted'] or p['reservations'] or b['used'])
        assert alt['earlyServices']['minecraft:bread']['withinTicks'] == 12000
        bakers = sorted([m for m in b['processes'] if m['product']=='minecraft:bread'
                         and m['operationTicks']==298], key=lambda m:m['id'])
        fuels = bakers[0]['fuels']
        mills = {}
        for key,heat in fuels.items():
            assert (key.endswith(('_log','_planks')) and heat==300) or (key=='minecraft:coal' and heat==1600)
            if key.endswith('_log'):
                mills[key] = next(m for m in b['processes'] if m['inputs']=={key:1} and
                    m['product'] in fuels and m['outputPerBatch']==4 and m['operationTicks']==38)
        sites = []
        for m in bakers:
            assert m['inputs']=={'minecraft:wheat':3} and m['outputPerBatch']==1
            assert m['fuels']==fuels and m['burnTicksPerBatch']==298 and m['maximumBatches']>=40
            v = b['local'][m['id']]
            assert set(v['fuels']) <= set(fuels)
            sites.append([v['scope'],v['inputs'].get('minecraft:wheat',0),
                v['heat']+sum(fuels[k]*t for k,t in v['fuels'].items()),bool(v['predecessors'])])
        assert len({s[0] for s in sites})==len(sites)==3
        stock=b['stock']
        cases.append(dict(id=len(cases)+1, source=str(path.relative_to(W)), sha=sha,
            sites=sites, grain=stock.get('minecraft:wheat',0),
            boards=sum(stock.get(k,0) for k in fuels if k.endswith('_planks')),
            logs=sum(stock.get(k,0) for k in mills),coal=stock.get('minecraft:coal',0),
            need=alt['earlyServices']['minecraft:bread']['quantity']))
    (D/'cases.json').write_text(json.dumps(cases,indent=2)+'\n')
    return cases
def region():
    census = [json.loads(s) for s in read(A/'trade-current/d1.jsonl').splitlines()]
    assert len(set(r['id'] for r in census))==len(census)==330
    towns = defaultdict(list)
    for r in census:
        towns[int(r['owner'].split(':')[1])].append(r['nutritionMetabolismPermille'])
    write('population.csv','town metabolism_permille',[(k,m)for k in sorted(towns)for m in sorted(towns[k])])
    rows=[]
    for folder in ['canonical-mining-remainder-live','forestry-execution-live','forestry-contact-geometry-live',
                   'fuel-feedstock-live','blocked-source-discovery-live']:
        for gap in (['near-day-gaps.json'] if (A/folder/'near-day-gaps.json').exists() else ['matched-gaps.json','tail-gaps.json']):
            assert not json.loads(read(A/folder/gap))
        bytown=defaultdict(lambda:[0,0,0])
        for x in json.loads(read(A/folder/'near-day-flows.json')):
            assert 4067600<=x['tick']<4091000
            for k,pair in enumerate([('EXTRACTION','minecraft:wheat'),('PRODUCTION_OUTPUT','minecraft:bread'),('MEAL','minecraft:bread')]):
                if (x['category'],x['item'])==pair:
                    bytown[int(x['town'].split(':')[1])][k]+=x['quantity']
        for k in sorted(towns):
            rows.append((folder,k,*bytown[k]))
    write('flows.csv','branch town grain baked eaten',rows)
    write('evidence.csv','source sha256',records)
if __name__=='__main__':
    print(len(extract()))
    region()
