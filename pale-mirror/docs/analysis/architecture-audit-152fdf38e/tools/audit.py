import collections as C, csv,re,subprocess as sp,sys,zipfile,itertools as it, gzip
from pathlib import Path as P
A=P(__file__).resolve().parents[1]/'metrics'
def git(*a):return sp.check_output(['git',*a]).decode()
def emit(name,fields,rows):
 with (gzip.open(A/name,'wt') if name.endswith('.gz') else (A/name).open('w')) as f:
  w=csv.writer(f,delimiter='\t',lineterminator='\n');w.writerow(fields.split());w.writerows(rows)
files=git('ls-files','-z').strip('\0').split('\0')
def kind(p):
 if p.startswith('tools/'):return 'tools'
 return p.split('/src/')[1].split('/')[0] if '/src/' in p else p.split('/')[0]
emit('inventory.tsv','path scope bytes',((p,kind(p),P(p).stat().st_size) for p in files))
j={p:P(p).read_text() for p in files if p.endswith('.java')}
main={p:s for p,s in j.items() if kind(p)=='main'}
sym={p.split('main/java/')[-1][:-5]:p for p in main}
assert len(sym)==len(main)
z=zipfile.ZipFile('/home/rd/far-frontier-server/mods/pale_mirror-hosted.jar')
edges={p:set() for p in main};rev={p:set() for p in main};counts=C.Counter()
rx=re.compile(rb'(?:io/farfrontier/palemirror|com/google/ortools)/[\w/]+')
for name in z.namelist():
 if not name.endswith('.class'):continue
 p=sym.get(name[:-6].split('$')[0])
 if not p:continue
 counts[p]+=1
 for token in set(rx.findall(z.read(name))):
  q=sym.get(token.decode())
  if q and q!=p:edges[p].add(q);rev[q].add(p)
emit('edges.tsv.gz','from to',((p,q) for p in main for q in sorted(edges[p])))
sys.setrecursionlimit(20000);seen=set();order=[];scc={}
def visit(p,graph,k):
 if p in seen:return
 seen.add(p)
 for q in sorted(graph[p]):visit(q,graph,k)
 if k is None:order.append(p)
 else:scc[p]=k
for p in main:visit(p,edges,None)
seen.clear()
for i,p in enumerate(reversed(order)):visit(p,rev,i)
size=C.Counter(scc.values())
log=git('log','-500','--format=format:@%h %as %s','--name-only').split('\n@')
touch=[C.Counter(),C.Counter()];pairs=C.Counter();fix=C.Counter();hist=[]
for i,commit in enumerate(log):
 h,*changed=commit.splitlines();paths=sorted({x.removeprefix('pale-mirror/') for x in changed}&main.keys())
 if i<100:touch[0].update(paths)
 touch[1].update(paths)
 if re.search(r'\b(fix|fixes|correct|repair|prevent|restore)\b',h,re.I):fix.update(paths)
 if 1<len(paths)<=40:pairs.update(it.combinations(paths,2))
 hist.append([h,len(paths)])
emit('history.tsv','commit main_files',hist)
emit('pairs.tsv','count jaccard first second',((n,round(n/(touch[1][p]+touch[1][q]-n),3),p,q) for (p,q),n in pairs.most_common() if n>=3))
methods=C.defaultdict(list);dup=C.defaultdict(list)
for m in csv.DictReader((A/'methods.tsv').open(),delimiter='\t'):
 p=m['path'];methods[p].append(m)
 if m['body'] and p in main:dup[m['body']].append(m)
emit('clones.tsv','group path line method cc',((k,m['path'],m['start'],m['name'],m['cc']) for k,ms in dup.items() if len(ms)>1 for m in ms))
def row(p):
 ms=methods[p];fields=[set(m['field_names'].split(',')) for m in ms if m['field_names']]
 shared=[bool(a&b) for a,b in it.combinations(fields,2)]
 return [p,len(main[p].splitlines()),counts[p],len(rev[p]),len(edges[p]),scc[p],size[scc[p]],touch[0][p],touch[1][p],fix[p],len(ms),sum(int(m['cc'])-1 for m in ms),*(max([int(m[k]) for m in ms] or [0]) for k in ['cc','burden','nesting','params']),round(sum(shared)/len(shared),3) if shared else '']
emit('files.tsv','path lines classes in out scc size n100 n500 fix_hint methods branches maxcc maxburden nesting params shared_fields',map(row,main))
tokens=C.defaultdict(set)
for p,s in j.items():
 for t in set(re.findall(r'\b[A-Z]\w+\b',s)):tokens[t].add(p)
emit('zero-in.tsv','path other_main_mentions other_java_mentions',((p,len((tokens[P(p).stem]-{p})&main.keys()),len(tokens[P(p).stem]-{p})) for p in main if counts[p] and not rev[p]))
print(len(main),len(counts),sum(counts.values()),sum(map(len,edges.values())),size.most_common(6),len(log),hist[-1],len([x for x in dup.values() if len(x)>1]))
# Read CONSTANT_Methodref / InterfaceMethodref, including bootstrap targets.
import struct
def parse_class(binary):
 pos=8
 def u(n=2):
  nonlocal pos
  v=int.from_bytes(binary[pos:pos+n],'big');pos+=n;return v
 cp=[None]*u();i=1
 while i<len(cp):
  t=u(1)
  if t==1:
   n=u();cp[i]=binary[pos:pos+n].decode('utf8','replace');pos+=n
  elif t in [7,8,16,19,20]:cp[i]=(t,u())
  elif t in [9,10,11,12,17,18]:cp[i]=(t,u(),u())
  elif t in [5,6]:pos+=8;i+=1
  elif t in [3,4]:pos+=4
  elif t==15:pos+=3
  else:raise ValueError(t)
  i+=1
 def owner(i):return cp[cp[i][1]]
 u();here=owner(u());u();n=u();pos+=2*n
 for e in cp:
  if isinstance(e,tuple) and e[0] in [10,11]:
   _,a,b=cp[e[2]];refs.add((owner(e[1]),cp[a],cp[b]))
 for k in range(2):
  for _ in range(u()):
   flags=u();name=cp[u()];desc=cp[u()]
   if k and flags&2 and not flags&4096 and name[0]!='<' and here.split('$')[0] in sym:
    private.add((here,name,desc))
   for _ in range(u()):
    u();n=u(4);pos+=n
refs=set();private=set()
for entry in z.namelist():
 if entry.endswith('.class'):parse_class(z.read(entry))
emit('private.tsv','path class method descriptor',((sym[h.split('$')[0]],h.split('/')[-1],n,d) for h,n,d in sorted(private-refs)))
dag=C.defaultdict(set)
for p,es in edges.items():
 for q in es:
  if scc[p]!=scc[q]:dag[scc[p]].add(scc[q])
from functools import cache
@cache
def depth(k):return max((depth(i)+1 for i in dag[k]),default=0)
emit('components.tsv','id files depth modules example',((k,n,depth(k),','.join(sorted(set(p.split('/')[0] for p in main if scc[p]==k))),next(P(p).stem for p in main if scc[p]==k)) for k,n in size.most_common()))
print('private',len(private),len(private-refs),'max DAG',max(map(depth,size)))
print('unmapped',len([n for n in z.namelist() if n.startswith('io/farfrontier/palemirror/') and n.endswith('.class') and n.split('$')[0].removesuffix('.class') not in sym]))
emit('state-hints.tsv','path enums record_declarations assign_ops map_puts mutation_calls',((p,len(re.findall(r'\benum\s+\w+',s)),len(re.findall(r'\brecord\s+\w+',s)),sum(int(m['writes']) for m in methods[p]),s.count('.put('),len(re.findall(r'\.(?:add|addAll|replace|remove|merge|clear|set|computeIfAbsent|putAll|replaceAll)\(',s))) for p,s in main.items()))
emit('test-hints.tsv','path annotations reflection sleeps declared_private',((p,len(re.findall(r'@(?:Test|ParameterizedTest|GameTest)\b',s)),s.count('setAccessible('),s.count('Thread.sleep('),s.count('getDeclaredMethod(')) for p,s in j.items() if kind(p) in ['test','testFixtures'] or '@GameTest' in s))
emit('languages.tsv','suffix files bytes',((k,n,sum(P(p).stat().st_size for p in files if P(p).suffix==k))for k,n in C.Counter(P(p).suffix for p in files).most_common()))
emit('module-edges.tsv','caller dependency count',((p,q,n)for (p,q),n in C.Counter((p.split('/')[0],q.split('/')[0])for p in main for q in edges[p] if p.split('/')[0]!=q.split('/')[0]).most_common()))
