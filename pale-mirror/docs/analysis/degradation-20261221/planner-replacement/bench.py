"""Deterministic finite benchmark. No game or external libraries required."""
import csv, json, math, random, statistics, sys, time
from pathlib import Path
from collections import defaultdict
from itertools import product
D=Path(__file__).resolve().parent
def save(name, keys, rows):
    with (D/name).open('w',newline='') as f:
        w=csv.writer(f,lineterminator='\n')
        w.writerow(keys.split())
        w.writerows(rows)

def region():
    towns=defaultdict(list)
    for row in csv.DictReader((D/'nine-branch-comparison.csv').open()):
        if row['scope']!='region':
            assert int(row['covered'])==16000
            towns[row['scope']].append(float(row['mean']))
    assert len(towns)==12 and all(len(v)==9 for v in towns.values())
    print('retrospective envelope',round(sum(map(min,towns.values())),3))
    people=defaultdict(list)
    for r in csv.DictReader((D/'population.csv').open()):
        people[int(r['town'])].append(int(r['metabolism_permille']))
    rates=sorted(sum(people.values(),[]))
    assert len(rates)==330
    # daily rate = metabolism permille / 500
    def sustained(pop,food):
        remaining=food*500
        for j,m in enumerate(sorted(pop)):
            remaining-=m
            if remaining < -1e-8:
                return j
        return len(pop)
    target=sum(rates[:240])/500
    print('floor/day',target,'grain',3*target,'all',sum(rates)/500)
    stats=defaultdict(list)
    for r in csv.DictReader((D/'flows.csv').open()):
        stats[r['branch']].append((int(r['town']),*[int(r[k]) for k in ['grain','baked','eaten']]))
    result=[]
    for name,rows in stats.items():
        grain,baked,eaten=[sum(col) for col in list(zip(*rows))[1:]]
        scale=24000/23400
        pooled=sustained(rates,baked*scale)
        local=sum(sustained(people[t],b*scale) for t,g,b,e in rows)
        result.append((name,grain,baked,eaten,round(baked*scale,2),pooled,local,
                       round(3*target-grain*scale,2),round(target-baked*scale,2)))
        print(*result[-1])
    save('region.csv','branch grain baked eaten baked_per_day pooled_people local_people grain_gap_per_day bread_gap_per_day',result)

# One mill, three parallel stations. One consolidated dispatch from the mill.
# A station can use local stock immediately, shared inputs at L and mill output
# at 2L+38m. Each loaf has an indivisible 298-tick operation.
def menu(site, supply, late, L, due):
    _,g,h,_=site
    w,f,c,p=supply
    nmax=min((w+g)//3,(h+300*(f+p)+1600*c)//298,due//298)
    yield (0,0,0,0),0
    for n in range(1,nmax+1):
        used=max(0,3*n-g)
        for coal in range(c+1):
            units=max(0,(298*n-h-1600*coal+299)//300)
            # Spend late fuel first where the deadline permits. Earlier stock
            # can always stand in for later stock at the next site.
            pre=max(0,n-(due-late)//298)
            direct=max(0,units-p,(298*pre-h-1600*coal+299)//300)
            if direct>f: continue
            milled=units-direct
            if milled>p: continue
            # Last finishing time for ordered unit jobs with threshold releases.
            before=min(g//3,h//298)
            mid=(h+1600*coal+300*direct)//298
            end=max(298*n, L+298*(n-before) if n>before else 0,
                    late+298*(n-mid) if n>mid else 0)
            if end<=due:
                yield (used,direct,coal,milled),n

def solve(r,L,kind):
    best=(-1,0,())
    work=0
    mills=[0] if kind=='direct' else range(r['logs']+1)
    for m in mills:
        stock=(r['grain'],r['boards']+r['logs']-m,r['coal'],4*m)
        if 2*L+38*m>12000 and m: continue
        states={stock:(0,())}
        for site in r['sites']:
            nxt={}
            for s,(total,path) in states.items():
                for use,n in menu(site,s,2*L+38*m,L,12000):
                    work+=1
                    left=tuple(a-b for a,b in zip(s,use))
                    assert min(left)>=0
                    new=(total+n,path+(n,))
                    if left not in nxt or nxt[left]<new:
                        nxt[left]=new
            if kind!='exact':
                width={'beam4':4,'beam16':16}.get(kind,1)
                order=sorted(nxt,key=lambda k:(-nxt[k][0],-k[0],-300*(k[1]+k[3])-1600*k[2],k))
                states={s:nxt[s] for s in order[:width]}
            else:states=nxt
        for total,path in states.values():
            best=max(best,(min(total,r['need']),-m,path))
    return best[0],-best[1],best[2],work

# Independent exhaustive certificate for the best schedule of the reduced model.
# Given counts of loaves per site and a coal placement, test each time threshold:
# by each job's latest start the required wheat/energy must have arrived.
def check(r,L):
    best=0
    for m in range(r['logs']+1):
        later=2*L+38*m
        if m and later>12000:continue
        direct=r['boards']+r['logs']-m
        for coal in ([-1,0,1,2] if r['coal'] else [-1]):
            opts=[]
            for i,(_,g,h,_) in enumerate(r['sites']):
                rows=[]
                for n in range(min(40,(g+r['grain'])//3)+1):
                    a=b=0
                    for j in range(1,n+1):
                        t=12000-(n-j+1)*298
                        if t<L and (g<j*3 or h<j*298):break
                        fuel=max(0,(298*j-h-(1600 if coal==i and t>=L else 0)+299)//300)
                        if t<later:a=fuel
                        b=fuel
                    else:
                        if a<=direct and b<=direct+4*m:
                            rows.append((n,max(0,3*n-g),a,b))
                opts.append(rows)
            for x,y,z in product(*opts):
                if (x[1]+y[1]+z[1]<=r['grain'] and x[2]+y[2]+z[2]<=direct
                    and x[3]+y[3]+z[3]<=direct+4*m):
                    best=max(best,x[0]+y[0]+z[0])
    return min(r['need'],best)

def run():
    data=json.loads((D/'cases.json').read_text())
    keys=['direct','greedy','beam4','exact']
    rows=[]
    for r in data:
        assert r['coal'] in (0,1)
        for L in [0,1300,2700,5500,6000]:
            z=[solve(r,L,k) for k in keys]
            exact=check(r,L)
            assert exact==z[-1][0] and all(0<=a[0]<=exact for a in z),(r['id'],L,z,exact)
            rows.append((r['id'],L,*[a[0] for a in z],z[-1][1],*z[-1][2],*[a[3] for a in z]))
    save('results.csv','id L direct greedy beam4 exact logs_milled n1 n2 n3 direct_steps greedy_steps beam4_steps exact_steps',rows)
    for L in sorted(set(r[1] for r in rows)):
        a=[r for r in rows if r[1]==L]
        print('L',L,'sums',*[sum(r[k] for r in a) for k in range(2,6)],'positive',sum(r[5]>0 for r in a),
              'misses',*[sum(r[k]<r[5] for r in a) for k in range(2,5)],'work',*[sum(r[k] for r in a) for k in range(10,14)])
    if '--time' in sys.argv:
        for k in keys:
            ts=[]
            for _ in range(7):
                for r in data:
                    for l in (0,1300,2700,5500,6000):
                        t=time.perf_counter_ns()
                        solve(r,l,k)
                        ts.append((time.perf_counter_ns()-t)/1e6)
            print(k,'ms median, p95',statistics.median(ts),sorted(ts)[math.ceil(.95*len(ts))-1])
def stress(name='stress',number=512,init=71):
    seed = random.Random(init)
    keys=['direct','greedy','beam4','exact']
    output=[]
    for i in range(number):
        r=dict(sites=[[str(j),seed.randint(0,30),seed.choice([0,0,600,900]),False] for j in range(3)],
               need=80,coal=seed.randint(0,1),logs=seed.randint(0,3),
               grain=seed.randint(0,24),boards=seed.randint(0,8))
        L=[2700,5500,6000,1300][i%4]
        z=[solve(r,L,k) for k in keys]
        assert check(r,L)==z[-1][0] and all(a[0]<=z[-1][0] for a in z), (i,r,L,check(r,L),z)
        output.append((i,L,*(a[0] for a in z),*(a[3] for a in z),json.dumps(r,separators=(',',':'))))
    save(name+'.csv','id L direct greedy beam4 exact direct_steps greedy_steps beam4_steps exact_steps input',output)
    for j,k in enumerate(keys):
        print(k,'misses',sum(r[2+j]<r[5] for r in output),'missing units',sum(r[5]-r[2+j] for r in output),
              'steps',sum(r[6+j] for r in output))

def upper(r,L):
    max_mill=min(r['logs'],max(0,(12000-2*L)//38))
    heat=sum(s[2] for s in r['sites'])+300*(r['boards']+r['logs']+3*max_mill)+1600*r['coal']
    return min(r['need'],120,(r['grain']+sum(s[1] for s in r['sites']))//3,heat//298)

def adaptive(r,L):
    bound=upper(r,L)
    cost=0
    best=0
    if not bound:return (0,0,0,'bound')
    for k in ('greedy','beam4','beam16'):
        v,_,_,steps=solve(r,L,k)
        cost+=steps
        best=max(best,v)
        if best==bound:break
    return best,bound,cost,k

def compare():
    rows=[]
    for group in ('results','stress','holdout'):
        data=json.loads((D/'cases.json').read_text())
        for row in csv.DictReader((D/(group+'.csv')).open()):
            r=data[int(row['id'])-1] if group=='results' else json.loads(row['input'])
            best,bound,cost,k=adaptive(r,int(row['L']))
            assert best<=int(row['exact'])<=bound
            rows.append((group,row['id'],row['L'],best,row['exact'],bound,int(best==bound),cost,k))
        sub=[r for r in rows if r[0]==group]
        print(group,len(sub),'miss',sum(x[3]<int(x[4]) for x in sub),'cert',sum(x[6] for x in sub),
              'work',sum(x[7] for x in sub),'max',max(x[7] for x in sub))
    save('adaptive.csv','group id L value exact bound certified steps last',rows)

if __name__=='__main__':
    region()
    run()
    stress()
    stress('holdout',2048,81913)
    compare()
