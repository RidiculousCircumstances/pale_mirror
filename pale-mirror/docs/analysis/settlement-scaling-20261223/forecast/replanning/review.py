"""Offline counts only. Each input is a separate process, no joining by game tick."""
import sqlite3
import collections as c, json, sys
from pathlib import Path
for path in sys.argv[1:]:
    rows=c.defaultdict(list)
    for raw in open(Path(path)/'production-preparation.jsonl'):
        r=json.loads(raw)
        rows[r['processInstance'],r.get('id','solo')].append((r['worldTick'],r['preparation']))
    print(Path(path).parent.name,Path(path).name)
    allstarts=c.Counter()
    db=sqlite3.connect((Path(path)/"window.sqlite").resolve().as_uri()+"?mode=ro",uri=True)
    world,session,start,end=db.execute("select * from binding").fetchone()
    window=json.loads((Path(path)/"window.json").read_text())
    assert world==window["world"] and start==window["start"] and end==window["end"]
    print(world,session,start,end)
    for (process,home),events in sorted(rows.items()):
        assert process==window["process"]
        valid=[(t,p) for t,p in events if 'startReasons' in p]
        assert all(t<u for (t,_),(u,_) in zip(valid,valid[1:]))
        t0,first=valid[0]
        t1,last=valid[-1]
        starts=c.Counter(last['startReasons'])-c.Counter(first['startReasons'])
        for (_,prev),(_,nxt) in zip(valid,valid[1:]):
            assert not c.Counter(prev['startReasons'])-c.Counter(nxt['startReasons'])
            for k in ('localRenewals','invocation','projections','continuations','rejections'):
                assert nxt[k]>=prev[k]
        causes=c.Counter()
        for k,v in starts.items():
            reason=k.split('/')[1]
            causes['SOURCE' if reason.startswith('SOURCE_') else reason]+=v
        allstarts.update(causes)
        delta={k:last[k]-first[k] for k in ('invocation','localRenewals','projections','continuations','rejections','choiceGeneration','forecasts')}
        local=sum(causes[k] for k in ['SOURCE','PREPARATION_CHANGED','UNBACKED_REMAINDER','LOCAL_ALLOWANCE_RENEWAL'])
        assert local+delta['invocation']==sum(starts.values())
        print(home,process,t0,t1,len(valid),'of',len(events),'starts',sum(starts.values()),'local starts',local,'accepted local',delta['localRenewals'])
        print('starts',dict(causes))
        print('delta',delta)
        print('basis',dict(c.Counter(last['basisChanges'])-c.Counter(first['basisChanges'])))
        # In each subinterval, at most one pending flag (or one local task)
        # predates the interval. Maximise the sum of valid lower bounds on
        # disjoint subintervals. dp[i]=max_j dp[j]+max(0,x[i]-x[j]-1).
        def minimum(xs):
            best=0
            offset=-xs[0]
            for x in xs[1:]:
                best=max(best,x+offset-1)
                offset=max(offset,best-x)
            check=[0]
            for i in range(1,len(xs)):
                check.append(max(check[j]+max(0,xs[i]-xs[j]-1) for j in range(i)))
            assert best==check[-1]
            return best
        flag=[]
        adoption=[]
        for _,p in valid:
            sc=c.Counter(p['startReasons'])
            flag.append(sc['DOMESTIC/OPTIONAL_REFINEMENT']-sc['DOMESTIC/CURRENT_SUPPLY_CHANGED'])
            other=sum(v for k,v in sc.items() if k.startswith('DOMESTIC/SOURCE_') or k in ('DOMESTIC/PREPARATION_CHANGED','DOMESTIC/LOCAL_ALLOWANCE_RENEWAL'))
            adoption.append(p['localRenewals']-other)
        print('min optional after local flag',minimum(flag),'min accepted from UNBACKED incl left boundary adjustments',minimum(adoption))
        count=c.Counter()
        examples=[]
        for t,p in valid:
            un=p['unbackedProcesses']
            wait=p['awaitingSelectedPredecessors']
            faults=p['materialUnknown']
            a=p.get('executionAllowance',{})
            active=p['preparations'].get('LOCAL_RENEWAL')
            bread='pale_mirror:bread'
            if active: count['active']+=1
            if not un:continue
            count['unbacked']+=1
            if bread not in un:continue
            count['bread']+=1
            if wait.get(bread,0)>0:count['partialBread']+=1
            causes_bread={v for k,v in faults.items() if k.startswith(bread+'@')}
            count.update(causes_bread)
            if active:
                count['activeBread']+=1
                if a.get('expiresAt',0)>t and a.get('chargedOrders',0)>0:
                    count['activeBreadCharged']+=1
            if active and a.get('expiresAt',0)>t and a.get('chargedOrders',0)>0 and len(examples)<1:
                examples.append((t,un[bread],wait.get(bread,0),sorted(causes_bread),a['chargedOrders'],a['expiresAt']))
        print('sample flags',dict(count),examples)
        seen=c.Counter()
        example=[]
        physical=[]
        ids=set()
        known=set()
        for (t,p),(u,q) in zip(valid,valid[1:]):
            new=q['preparations'].get('LOCAL_RENEWAL')
            if new and t<new['capturedTick']<=u:
                diff=c.Counter(q['startReasons'])-c.Counter(p['startReasons'])
                reasons={k for k in diff if k.startswith('DOMESTIC/SOURCE_') or k in ('DOMESTIC/PREPARATION_CHANGED','DOMESTIC/UNBACKED_REMAINDER','DOMESTIC/LOCAL_ALLOWANCE_RENEWAL')}
                if reasons=={'DOMESTIC/UNBACKED_REMAINDER'}:
                    known.add((new['traceProcess'],new['traceTaskId']))
            def key(state):
                v=state['preparations'].get('LOCAL_RENEWAL',{})
                return (v.get('traceProcess'),v.get('traceTaskId'))
            k=key(p)
            if not all(k) or k!=key(q):continue
            seen['same local task']+=1
            if p['choiceGeneration']!=q['choiceGeneration']:continue
            if not p.get('executionAllowance') or p['executionAllowance']['resultKey']!=q.get('executionAllowance',{}).get('resultKey'):continue
            seen['same accepted generation']+=1
            ids.add(k)
            if k in known:seen['only_unbacked_start']+=1
            if home!='solo':
                receipts=db.execute("select tick,category,quantity from flows where town=? and tick>? and tick<? and item='minecraft:bread' and category in ('PRODUCTION_OUTPUT','MEAL') order by tick",(home,t,u)).fetchall()
                output=sum(n for _,cat,n in receipts if cat=='PRODUCTION_OUTPUT')
                meals=sum(n for _,cat,n in receipts if cat=='MEAL')
                if output:
                    if k in known:
                        seen['only_unbacked_with_output']+=1
                        seen['only_unbacked_output_qty']+=output
                        if ('firstProof' not in seen and q['continuations']>p['continuations'] and q['executionAllowance']['chargedOrders']>p['executionAllowance']['chargedOrders']):
                            print('proof',t,u,k,p['choiceGeneration'],p['continuations'],q['continuations'],p['unbackedProcesses'].get('pale_mirror:bread'),p['executionAllowance']['chargedOrders'],q['executionAllowance']['chargedOrders'],receipts[:8])
                            seen['firstProof']=1
                    seen['interval_with_output']+=1
                    seen['bread_output']+=output
                    if p['unbackedProcesses'].get('pale_mirror:bread',0)>0:
                        seen['initial_flag_and_output']+=1
                        physical.append((t,u,k[1],p['choiceGeneration'],p['executionAllowance']['resultKey'],p['unbackedProcesses']['pale_mirror:bread'],output,meals,receipts[:6]))
                if meals: seen['interval_with_meals']+=1
            if q['continuations']<=p['continuations']:continue
            if k in known:seen['only_unbacked_and_continuation']+=1
            seen['accepted continuation']+=1
            if p['unbackedProcesses'].get('pale_mirror:bread',0)>0:seen['bread initially flagged']+=1
            if q['executionAllowance']['chargedOrders']>p['executionAllowance']['chargedOrders']:seen['more charges']+=1
            if q['executionAllowance']['chargedOrders']>p['executionAllowance']['chargedOrders'] and p['unbackedProcesses'].get('pale_mirror:bread',0)>0 and len(example)<1:
                example.append([t,u,k[1],p['choiceGeneration'],p['continuations'],q['continuations'],p['executionAllowance']['chargedOrders'],q['executionAllowance']['chargedOrders'],p['executionAllowance']['resultKey']])
        print('paired',dict(seen),len(ids),example)
        print('physical',physical[:2])
    print('all starts',sum(allstarts.values()),dict(allstarts))
