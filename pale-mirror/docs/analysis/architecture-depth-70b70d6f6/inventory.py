from pathlib import Path
import collections as c,re,zipfile,base64,sys
out=Path(__file__).parent
def write(name,h,rows):
 with (out/(name+'.tsv')).open('w') as f:
  print(h.replace(' ','\t'),file=f)
  for row in rows: print(*row,sep='\t',file=f)
D={p:Path(p).read_text() for p in Path('list.txt').read_text().splitlines()}
L={p:len(s.splitlines()) for p,s in D.items()}
def scope(p):return p.split('/')[2]
def mod(p):return p.split('/')[0][12:]
def area(p):return p.split('/palemirror/')[-1].rsplit('/',1)[0]
def group(p):
 if scope(p)!='main':return ''
 return {'frontier/reference':'reference','frontier/v3/model':'model','frontier/v3/process':'process'}.get(area(p),'')
G={p:group(p) for p in D}
T=c.defaultdict(list)
call={};direct=set()
for l in open('methods'):
 p,b,e,a,m,d,n,s=l.rstrip().split('\t')
 call[p,int(b)]=set(n.split(","))
 if d=="true":direct.add((p,int(b)))
 T[p].append((int(b),int(e),a,m,base64.b64decode(s).decode()))
def tests(p):return [t for t in T[p] if t[2]!='-']
def testkind(p):
 if scope(p)=='main' and tests(p):return 'embedded'
 return scope(p)
def stats(ps):
 ps=list(ps)
 return len(ps),sum(L[p] for p in ps),sum(len(tests(p)) for p in ps),sum(e-b+1 for p in ps for b,e,*_ in tests(p))
by=c.defaultdict(list)
for p in D:
 if testkind(p)!='main':by[testkind(p),mod(p)].append(p)
for k,ps in sorted(by.items()):print(k,stats(ps))
print('all test',stats(p for p in D if scope(p)=='test'))
J=zipfile.ZipFile(sys.argv[1])
cls={p.split('/java/')[-1][:-5]:p for p in D if scope(p)=='main'}
refs=c.defaultdict(set);found=set()
for name in J.namelist():
 if not name.endswith('.class'):continue
 p=cls.get(name[:-6].split('$')[0])
 if not p:continue
 found.add(p)
 for x in set(re.findall(rb'io/farfrontier/palemirror/[a-zA-Z0-9_/]+',J.read(name))):
  q=cls.get(x.decode())
  if q and q!=p:refs[q].add(p)
edges=[]
for k in ['reference','process','model']:
 ps=[p for p in D if G[p]==k]
 ext={q for p in ps for q in refs[p] if G[q]!=k}
 print(k,len(ps),sum(L[p] for p in ps),len(set(ps)-found),len(ext),c.Counter(area(q) for q in ext).most_common(6))
 for p in ps:
  edges.extend((k,p,q,testkind(q)) for q in sorted(refs[p]) if G[q]!=k)
write('edges','target_area target consumer scope',edges)
def tags(p):
 s=D[p];a=[]
 if re.search(r'\bhumanPopulation\(\)\s*\.\s*residents?(?:In)?\(',s):a+=['resident']
 if re.search(r'\bHumanPopulation\b|\.humanPopulation\(',s):a+=['population']
 if 'palemirror.frontier.reference' in s or 'SourceGraybox' in s:a+=['old-profile']
 if re.search(r'implements\s+FrontierPayload\b',s):a+=['payload']
 if re.search(r'getDeclared(Method|Field|Constructor)|setAccessible\(',s):a+=['reflection']
 if 'Thread.sleep(' in s:a+=['sleep']
 if '@Disabled' in s:a+=['disabled']
 return a
A={p:tags(p) for p in D}
def summary(p):
 return [p,L[p],len(tests(p)),sum(e-b+1 for b,e,*_ in tests(p)),','.join(A[p])]
write('tests','scope path lines methods method_lines flags',([testkind(p),*summary(p)] for p in D if testkind(p)!='main'))
write('targets','area path lines methods method_lines flags jar internal_users external_users',([G[p],*summary(p),int(p in found),sum(G[q]==G[p] for q in refs[p]),sum(G[q]!=G[p] for q in refs[p])] for p in D if G[p]))
for k in ['reference','process','model','test','embedded']:
 ps=[p for p in D if (G[p] or testkind(p))==k]
 for tag in sorted(set(a for p in ps for a in A[p])):
  print(k,tag,stats(p for p in ps if tag in A[p]))
 print(k,'top',[(Path(p).stem,L[p],len(refs[p])) for p in sorted(ps,key=L.get,reverse=True)[:5]])
 if k in ('model','process','reference'):print('no users',[(Path(p).stem,L[p]) for p in sorted(ps,key=L.get,reverse=True) if not refs[p]][:15])
rows=[];copies=c.defaultdict(list)
for p in D:
 if testkind(p)=='main':continue
 for b,e,a,m,s in T[p]:
  if e-b>=5:copies[s].append((p,b,m,a,e-b+1))
  if a=='-':continue
  flags=[]
  if re.search(r"humanPopulation[(][)][.]residents?(?:In)?[(]",s):flags.append("resident")
  if (p,b) in direct:flags.append('deref')
  seen=set()
  pending=list(call[p,b])
  while pending:
   nm=pending.pop()
   if nm in seen:continue
   seen.add(nm)
   for line,_,ann,key,_ in T[p]:
    if ann=='-' and nm==key:
     if (p,line) in direct:flags.append('helper-deref:'+nm)
     pending.extend(call[p,line]-seen)
  if re.search(r'humanPopulation\(\)\.residents\(\)\.(?:values|keySet)\(\)\.iterator\(\)\.next\(',s):flags.append('first')
  if 'assertThrows(' in s:flags.append('throws')
  if 'assertNull(' in s or 'isEmpty()' in s:flags.append('empty-or-null')
  rows.append((p,b,m,a,e-b+1,','.join(flags)))
write('methods','path line method kind lines flags',rows)
write('duplicates','group path line method kind lines',((i,*x) for i,v in enumerate([v for v in copies.values() if len(v)>1],1) for x in v))
zero=[p for p in G if G[p] and not refs[p]]
zrows=[]
for p in zero:
 pat=re.compile(r'\b'+Path(p).stem+r'\b')
 for q,s in D.items():
  if q==p or Path(p).stem not in s:continue
  for i,line in enumerate(s.splitlines(),1) if pat.search(s) else ():
   if pat.search(line):
    a=next((m for b,e,k,m,_ in tests(q) if b<=i<=e),'helper/import')
    zrows.append((p,L[p],q,i,a))
 if not any(x[0]==p for x in zrows):zrows.append((p,L[p],'-',0,'-'))
write('review','type lines consumer line method',zrows)
print('zero',len(zero),sum(L[p] for p in zero),len(set((x[2],x[4]) for x in zrows if x[4] not in ('-','helper/import'))))
for k in ('test','embedded','pilot'):
 print(k,'profile by path',stats(p for p in D if testkind(p)==k and (area(p)=='frontier/reference' or Path(p).stem.startswith('SourceGraybox'))))
for k,n in c.Counter(area(p) for p in D if scope(p)=='test').most_common(10):print(k,stats(p for p in D if scope(p)=='test' and area(p)==k))
for flag in ['resident','deref','helper-deref','first']:
 r=[a for a in rows if scope(a[0])=='test' and flag in a[-1]]
 print(flag,len(r),len(set(a[0] for a in r)),sum(a[4] for a in r))
for k in ['model','process','reference']:
 ps=[p for p in G if G[p]==k]
 print(k,'small<=40',stats(p for p in ps if L[p]<=40),'large>=400',stats(p for p in ps if L[p]>=400))
 print('exposed',sum(any(G[q]!=k for q in refs[p]) for p in ps))
print('sourcegraybox',stats(p for p in D if testkind(p)=='main' and Path(p).stem.startswith('SourceGraybox')))
print('dups',sum(len(v)>1 for v in copies.values()),sum(sum(x[-1] for x in v[1:]) for v in copies.values()))
import csv
risk=[r for r in rows if scope(r[0])=='test' and any(f in r[-1] for f in ('deref','first'))]
write('priority','path line method kind lines flags',risk)
for k,r in [('direct',[a for a in risk if 'deref' in a[-1].split(',')]),('risk',risk),('direct/first',[a for a in risk if 'deref' in a[-1].split(',') or 'first' in a[-1]])]:
 print(k,len(r),len(set(a[0] for a in r)),sum(a[4] for a in r))
for k in ('reference','model','process'):
 print(k,'no-users',stats(p for p in zero if G[p]==k))
print('GT',c.Counter(a[3] for a in rows if scope(a[0])=='main'))
print('reference callers',c.Counter(testkind(q) for q in set(q for k,p,q,_ in edges if k=='reference')))
print('protected',stats(p for p in D if scope(p)=='test' and not tests(p)))
print('source overlap',[(a[0].split('/')[-1],a[1]) for a in risk if a[0].split('/')[-1].startswith('InitialResident')])
patterns={p:p.split('/java/')[-1][:-5].encode() for p in zero}
rx=re.compile(b'|'.join(v.replace(b'/',b'[/.]') for v in patterns.values()))
hits=[];jars=0
for jar in sorted(Path(sys.argv[1]).parent.glob('*.jar')):
 if jar.resolve()==Path(sys.argv[1]).resolve():continue
 jars+=1
 with zipfile.ZipFile(jar) as z:
  for n in z.namelist():
   if n.endswith(('.class','.json','.toml','.cfg','.xml','.properties')):
    for f in set(rx.findall(z.read(n))):hits.append((jar.name,n,f.decode()))
print('other jars',jars,len(hits))
write('addons','jar entry match',hits)
