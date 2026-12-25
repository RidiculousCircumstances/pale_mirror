import re,csv,subprocess,json,gzip
from pathlib import Path
A=Path(__file__).resolve().parents[1]
docs=list(A.rglob('*.md'))
for p in docs:
 for link in re.findall(r'\]\(([^)]+)\)',p.read_text()):
  assert (p.parent/link).is_file(),(p,link)
html=(A/'index.html').read_text()
for link in re.findall('href="([^"]+)"',html):assert (A/link).is_file()
tasks=[x.split('|') for x in (A/'tools/tasks.txt').read_text().splitlines() if x]
after={t[0]:t[3] for t in tasks}
assert len(after)==len(tasks)==59
for key in after:
 done=set()
 while key!='—':
  assert key not in done
  done.add(key);key=after[key]
print(len(docs),'markdown files and links OK, 59 tasks acyclic')
for file,n in [('files',4522),('inventory',7419),('methods',49459),('zero-in',209),('private',110),('history',500),('clones',251)]:
 with (A/'metrics'/(file+'.tsv')).open() as f:
  records=csv.reader(f,delimiter='\t');w=len(next(records));assert sum(1 for r in records if len(r)==w)==n,file
with gzip.open(A/'metrics/edges.tsv.gz','rt') as f:assert sum(1 for _ in f)==58537
print('Metrics OK')
js=html.split('<script>')[1].split('</script>')[0]
pre="""const assert=require('node:assert/strict'),els={},document={getElementById(id){return els[id]??={value:'',classList:{add(){},remove(){}}}},querySelectorAll(){return []}};document.getElementById('scope').value='hot';document.getElementById('sort').value='1';"""
post="""assert.equal(el('total').textContent,'Найдено 12');assert.ok(el('detail').innerHTML.includes('OwnedManufacturing'));el('scope').value='zero';render();assert.equal(el('total').textContent,'Найдено 209');el('scope').value='all';el('q').value='OwnedProductionDemand.java';el('q').oninput();assert.equal(el('total').textContent,'Найдено 1');assert.ok(el('detail').innerHTML.includes('Входящие · 21'));assert.ok(el('detail').innerHTML.includes('Исходящие · 113'));console.log('JS data and filters OK');"""
subprocess.run(['node'],input=pre+js+post,text=True,check=True)
import collections as c,html
def tab(n):
 with (A/(n+'.tsv')).open() as f:return list(csv.DictReader(f,delimiter='\t'))
def h(n):return tab('handoff/'+n)
r=h('matrix');q=h('queue');ids={x['id'] for x in q};types=c.Counter(x['kind'] for x in r)
assert len(ids)==len(q)==59 and ids==after.keys()
assert len({x['id'] for x in r})==len(r)==471
assert types==dict(type=209,method=110,clone=96,scc=42,focus=14)
assert c.Counter(x['decision'] for x in r)==dict(RETAIN=327,INVESTIGATE=92,DELETE=30,ISOLATE=13,MERGE=9)
assert c.Counter(x['mode'] for x in q)=={'Анализ':21,'Условно':10,'Локально':28}
for x in r:
 if x['task']=='—':assert x['decision']=='RETAIN'
 else:
  assert x['task'] in ids
  assert '### '+x['id']+' ·' in (A/'implementation-tasks'/(x['task']+'.md')).read_text()
for name,n in [('tools',1024),('docs',258),('tests',1203),('test-clones',30),('type-evidence',209),('components',2675),('cycles',2675),('overlap',137),('addons',28),('addon-refs',210)]:
 a=h(name);assert len(a)==n,(name,len(a))
 for x in a:assert x.get('task','—') in ids|{'—'}
assert all(not x['refs'] for x in h('addon-refs'))
known={x['path'] for x in tab('metrics/inventory')}
assert all(x['path'] in known for x in h('scope'))
assert {x['symbol'] for x in r if x['kind']=='clone'}=={x['group'] for x in tab('metrics/clones')}
assert {x['id'] for x in r if x['kind']=='scc'}=={'S'+x['scc'] for x in tab('metrics/files') if int(x['size'])>1}
assert {x['symbol'] for x in r if x['kind']=='type'}=={x['path'].split('main/java/')[-1][:-5].replace('/','.') for x in tab('metrics/zero-in')}
assert {x['symbol'] for x in r if x['kind']=='method'}=={x['path'].split('main/java/')[-1].rsplit('/',1)[0].replace('/','.')+'.'+x['class']+'.'+x['method']+x['descriptor'] for x in tab('metrics/private')}
edges=set()
with gzip.open(A/'metrics/edges.tsv.gz','rt') as f:
 for a,b in list(csv.reader(f,delimiter='\t'))[1:]:edges.add((a,b))
group={x['path']:x['id'] for x in h('components')}
names=c.defaultdict(set)
for p,s in group.items():names[s,Path(p).stem].add(p)
for x in h('cycles'):
 chain=x['closed_path'].split(' → ');root=x['root'];s=x['id']
 assert group[root]==s and chain[0]==chain[-1]==Path(root).stem
 cur={root}
 for n in chain[1:]:cur={p for p in names[s,n] if any((u,p) in edges for u in cur)}
 assert root in cur
page=(A/'handoff/coverage.html').read_text()
for p in re.findall('href="([^"]+)"',page):assert (A/'handoff'/p).is_file()
vals=[[html.unescape(re.sub(r'<.*?>','',t)) for t in re.findall(r'<td>(.*?)</td>',row)] for row in re.findall(r'<tr>(.*?)</tr>',page) if '<td>' in row]
assert len(vals)==471
code="""const assert=require('node:assert/strict'), els={},rows="""+json.dumps(vals)+""".map(a=>({textContent:a.join(''),cells:a.map(v=>({textContent:v}))})), document={getElementById(id){return els[id]??={value:''}},querySelectorAll(){return rows}};
"""+page.split('<script>')[1].split('</script>')[0]+"""
assert.equal(pick('count').textContent,471);pick('mode').value='DELETE';filter();assert.equal(pick('count').textContent,30);pick('kind').value='P';filter();assert.equal(pick('count').textContent,29);pick('q').value='routeAdvice';filter();assert.equal(pick('count').textContent,1);"""
subprocess.run(['node'],input=code,text=True,check=True)
print('Coverage, links, queue modes, filters and all 2675 cycle witnesses OK')
