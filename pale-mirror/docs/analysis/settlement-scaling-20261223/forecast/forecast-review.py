"""Offline analysis of the retained P0 delay trace and preparation samples."""
import collections as c, csv, json, pathlib, statistics, subprocess, sys, re
root = pathlib.Path(sys.argv[1])
trace = root / 'delay-trace'
tasks = c.defaultdict(list)
scope = {}
homes = c.defaultdict(list)
for line in (root/'production-preparation.jsonl').read_text().splitlines():
    row = json.loads(line)
    p = row['preparation']
    homes[row['id']].append((row['worldTick'],p))
    for v in p.get('preparations',{}).values():
        if 'traceTaskId' in v:
            scope[(v['traceProcess'],str(v['traceTaskId']))] = v['decisionScope']
for home, data in homes.items():
    (t,a),(u,b) = data[0],data[-1]
    print(home,len(data),t,u,{k:b[k]-a[k] for k in ('forecasts','foodPublications','rejections','localRenewals','prefixPublications','supplyContinuations','projections')})
    for k in ('startReasons','rejectionReasons','incompleteCounts'):
        print(k,dict(c.Counter(b[k])-c.Counter(a[k])))
with (trace/'causal-points.tsv').open() as f:
    for r in csv.DictReader(f,delimiter='\t'):
        if r['type']=='ECONOMIC_FORECAST':
            tasks[(r['traceProcess'],r['id'])].append(r)
stats = c.defaultdict(c.Counter)
detail = []
for key,rows in tasks.items():
    rows.sort(key=lambda r:int(r['monotonicNanos']))
    phases=c.Counter(r['phase'] for r in rows)
    labels=set(r['reference'] for r in rows if r['phase']=='PREFIX_OBSERVED')
    urgency = next((r['reference'] for r in rows if r['phase']=='URGENCY'),'edge')
    group = scope.get(key, 'trade' if any(r['operation'].startswith('executor:group-trade-plan/') for r in rows) else 'other-'+urgency)
    h=rows[0]['executionOwnerSubject']
    start=None
    cpu=0
    slices=0
    for r in rows:
        if r['phase']=='RUNNING':start=int(r['cpuNanos'])
        if r['phase'] in ('SLICE_END','FAILED') and start is not None:
            assert 0<=start<=int(r['cpuNanos'])
            cpu+=int(r['cpuNanos'])-start
            slices+=1
            start=None
    t=stats[group]
    t.update({k:phases[k] for k in ('QUEUED','READY','CANCELLED','OBSERVED')})
    t.update(dict(tasks=1,slices=slices,cpu=cpu,prefix=int(bool(labels)),cancel_cpu=cpu if phases['CANCELLED'] else 0))
    detail.append((cpu,key[1],h,group,urgency,slices,phases['READY'],phases['CANCELLED'],','.join(labels)))
for group,t in sorted(stats.items()):
    print(group,dict(t))
for row in sorted(detail,reverse=True)[:14]: print(' '.join(map(str,row)).rstrip())
print('CPU seconds by home')
for home in homes:
    print(home,{g:round(sum(r[0] for r in detail if r[2]==home and r[3]==g)/1e9,3) for g in stats})

print('scope / prefix / outcome')
agg=c.defaultdict(c.Counter)
for cpu,task,h,g,u,n,ready,cancel,labels in detail:
    k=(g,labels,'ready' if ready else 'cancel' if cancel else 'open')
    agg[k].update(n=1,cpu=cpu)
for k,v in sorted(agg.items()): print(k,v['n'],round(v['cpu']/1e9,3))
print('profile from JDK execution samples')
proc=subprocess.Popen(['jfr','print','--events','jdk.ExecutionSample','--stack-depth','64',str(trace/'recording.jfr')],stdout=subprocess.PIPE,text=True)
top=c.Counter()
inclusive=c.Counter()
threads=0
sample=False
for line in proc.stdout:
    if 'sampledThread =' in line:
        sample='pm-forecast-dispatcher-' in line
        path=[]
    elif sample and line.startswith('    io.farfrontier.palemirror.'):
        path.append('.'.join(line.split('(')[0].split('.')[-2:]))
    elif sample and line.startswith('}'):
        threads+=1
        top[path[0] if path else 'no PM frame']+=1
        inclusive.update(set(path))
        sample=False
assert proc.wait()==0
print(threads,top.most_common(15))
print(inclusive.most_common(20))

groups={}
totals=c.defaultdict(c.Counter)
for cpu,task,h,g,u,n,ready,cancel,labels in detail:
    group=('LOCAL_RENEWAL' if labels=='LOCAL_RENEWAL' else
           'production_unsplit' if g in ('DOMESTIC','other-ORDINARY') else g)
    groups[task]=group
    totals[group].update(cpu=cpu,cancel=cancel,ids=1)
    if cancel:
        rr=next(rows for k,rows in tasks.items() if k[1]==task)
        stop=next(int(r['monotonicNanos']) for r in rr if r['phase']=='CANCELLED')
        if any(r['phase']=='PREFIX_OBSERVED' and int(r['monotonicNanos'])<stop for r in rr):
            totals[group].update(prior=1,prior_cpu=cpu)
for line in open(sys.argv[2]):
    task,m=line.split()
    mask=int(m)
    totals[groups.get(task,'unassigned')].update(samples=1,quote=mask&1,process=(mask>>1)&1,
        both=int(mask&3==3),prepared=(mask>>2)&1,project=(mask>>3)&1)
for g,t in totals.items():print('result',g,dict(t))
delays=c.defaultdict(list)
for (_,task),rows in tasks.items():
    group=groups[task]
    first={}
    for r in rows:first.setdefault(r['phase'],int(r['monotonicNanos']))
    for stage in ('RUNNING','PREFIX_OBSERVED','READY'):
        if stage in first and 'QUEUED' in first:
            delays[group,stage].append((first[stage]-first['QUEUED'])/1e6)
for k,v in sorted(delays.items()):
    print('elapsed ms from QUEUED',*k,len(v),round(statistics.median(v),2),round(sorted(v)[(95*len(v)-1)//100],2))
for group in ['trade','nontrade','all']:
    q=[]
    for (_,task),rows in tasks.items():
        if group!='all' and (groups[task]=='trade')!=(group=='trade'):continue
        times={}
        for r in rows:times.setdefault(r['phase'],int(r['monotonicNanos']))
        if 'RUNNING' in times and 'QUEUED' in times:q.append((times['RUNNING']-times['QUEUED'])/1e6)
    print('first start ms',group,len(q),round(statistics.median(q),2),round(sorted(q)[(95*len(q)-1)//100],2))
assert len({p for p,_ in tasks})==1
assert len(groups)==len(tasks)
assert sum(v['cpu'] for v in totals.values())==236112988900
assert sum(v['samples'] for v in totals.values())==threads
assert sum(v['quote'] for v in totals.values())==inclusive['SupplyPlanner$QuoteKey.equals']
