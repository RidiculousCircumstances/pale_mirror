"""Read-only, fixed prefix of existing native performance counters."""
from pathlib import Path
import sys,json,statistics
root=Path(sys.argv[1])
def dist(xs):
    return [round(statistics.median(xs),2),sorted(xs)[(95*len(xs)-1)//100],max(xs)]
for path,start,homes in [('solo/long-final',2404,1),('three/long-control',3303,3),('three/long-candidate',3301,3)]:
    data=[]
    for line in open(root/path/'performance-samples.jsonl'):
        p=json.loads(line)['performance']
        if 240000<=p['worldTick']-start<=600000:
            data.append(p)
    assert len({p['processInstance'] for p in data})==1
    a,b=data[0],data[-1]
    ticks=b['worldTick']-a['worldTick']
    print(path,len(data),a['worldTick'],b['worldTick'],b['runtimeSoftBudgetMillis'])
    def stages(p):
        return {s['kind']:s for s in p['metrics']['stages']}
    for k,y in stages(b).items():
        if 'economy' not in k and k not in ('minecraft-complete-tick','pm-ready-continuation','resident-native/bodies/ready'): continue
        x=stages(a)[k]
        print(k,round((y['samples']-x['samples'])/ticks,4),round((y['totalNanos']-x['totalNanos'])/ticks/1e6,4))
    for k in ['queued','completionQueued','currentQueued','oldestWaitMillis']:
        print(k,dist([p['economicReady'][k] for p in data]))
    print('taken/tick/home',round((b['economicReady']['taken']-a['economicReady']['taken'])/ticks/homes,3))
    print('cumulative wait ms',b['economicReady']['meanWaitMillis'],{k:v['meanWaitMillis'] for k,v in b['economicReady']['completedByOwnerKind'].items()})
    elapsed=b['jvm']['uptimeMillis']-a['jvm']['uptimeMillis']
    print('observed TPS, process CPU ms/tick',round(1000*ticks/elapsed,2),round((b['jvm']['processCpuNanos']-a['jvm']['processCpuNanos'])/ticks/1e6,3))
    times=[]
    for lo,hi in zip(data,data[1:]):
        dt=hi['worldTick']-lo['worldTick']
        if dt<=0:continue
        times.append((stages(hi)['resident-native/economy']['totalNanos']-stages(lo)['resident-native/economy']['totalNanos'])/dt/1e6)
    print('intervals mean ordinary > 9 ms/tick',sum(v>9 for v in times),'/',len(times),'median',round(statistics.median(times),3))
