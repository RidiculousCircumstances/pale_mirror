from pathlib import Path as P
import csv,collections as c,re,ast,urllib.parse as url,posixpath
A=P(__file__).resolve().parents[1];M=A/'metrics';H=A/'handoff'
R=P('/home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror')
def tbl(n):return list(csv.DictReader((M/(n+'.tsv')).open(),delimiter='\t'))
def emit(n,head,data):
 with (H/(n+'.tsv')).open('w') as f:
  w=csv.writer(f,delimiter='\t',lineterminator='\n');w.writerow(head.split());w.writerows(data)
inv={r['path'] for r in tbl('inventory')}
text={p:(R/p).read_text(errors='replace') for p in sorted(inv) if P(p).suffix in ['.java','.py','.md','.yml','.json','.gradle','.sh','.mjs','.js','.properties','.ts','.kts','.html','.txt','.toml','.yaml']}
tests=[];docs=[];links=[];tool=[];mentions=c.defaultdict(set)
for p,s in text.items():
 for t in set(re.findall(r'[\w.-]+\.(?:py|mjs|js|sh|md|json|java|yml|html|toml|ts|properties)\b',s)):mentions[t].add(p)
for p in sorted(inv):
 s=text.get(p,'');name=P(p).name;others=sorted(mentions[name]-{p})
 if p.endswith('.java') and ('/src/test/' in p or '/src/testFixtures/' in p or '/src/pilot/' in p or '@GameTestHolder' in s or '@GameTest(' in s):
  scope=p.split('/src/')[1].split('/')[0] if '/src/' in p else 'extra'
  tag=','.join(re.findall(r'@Tag\("([^"]+)"\)',s))
  t='—';reason='Самостоятельный сценарий или вспомогательный код'
  if name=='SettlementStaffingPolicyTest.java':t='FIX-01';reason='Известный сбой данных профессий'
  elif name=='FrontierV3ForestryDiscoveryDemandTest.java':t='FOR-01';reason='Доступ к внутреннему ранжированию'
  elif name=='FrontierV3PilotAccessorAbiTest.java':reason='Reflection проверяет ABI, оставить'
  elif 'getDeclaredMethod(' in s or 'setAccessible(' in s:t='TEST-01';reason='Зависимость от внутреннего символа'
  elif 'Thread.sleep(' in s:t='TEST-02';reason='Проверить зависимость от времени и GC'
  elif tag:reason='Проверить профиль запуска по тегу'
  elif '@GameTestHolder' in s:reason='Регистрация через GameTestHolder'
  elif scope=='testFixtures':reason='Общий набор данных, включая возможное использование пилотом'
  tests.append([p,scope,len(re.findall(r'@(?:Test|GameTest|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b',s)),tag,s.count('@Disabled'),s.count('setAccessible('),s.count('getDeclaredMethod('),s.count('Thread.sleep('),reason,t])
 if p.endswith('.md'):
  role='historical' if p.startswith(('docs/archive/','docs/work-orders/')) else 'redirect' if p in ['CONTINUITY.md','AGENTS.md'] else 'skill' if name=='SKILL.md' else 'reference'
  bad=[]
  for raw in re.findall(r'\[[^\]\n]*\]\(([^)\s]+)\)',s):
   v=url.unquote(raw.split('#')[0].split('?')[0])
   if not v or v.startswith(('/', '<')) or ':' in v or '$' in v:continue
   target=posixpath.normpath(posixpath.join(posixpath.dirname(p),v))
   if target not in inv and not any(x.startswith(target+'/') for x in inv):
    links.append((p,raw,target));bad.append(target)
  docs.append((p,role,len(s.splitlines()),len(others),len(bad),'DOC-01' if bad or p in ['docs/frontier-v3-contract.md','docs/frontier-v3-architecture-audit.md'] else '—'))
 if p.startswith(('tools/','scripts/','.agents/')) or p.endswith('.gradle') or p=='architecture.yml':
  role='resource';note='';imports=''
  if p.endswith('.py'):
   role='python'
   try:
    tree=ast.parse(s);imports=','.join(sorted({m.module or '.' for m in ast.walk(tree) if isinstance(m,ast.ImportFrom)}|{i.name for m in ast.walk(tree) if isinstance(m,ast.Import) for i in m.names}))
   except SyntaxError as ex:note=str(ex)
  elif p.endswith(('.mjs','.js','.sh','.ts')):role='script'
  elif p.endswith('.gradle'):role='build'
  elif p.endswith('.md'):role='guide'
  elif p.endswith('.java'):role='java'
  elif p.endswith(('.yml','.json','.toml','.properties')):role='config'
  t='TOOL-01' if role in ['python','script'] and (not others or note) else 'FLOW-01' if role=='build' or p=='architecture.yml' else '—'
  tool.append([p,role,len(others),'; '.join(others[:3]),imports,note,t])
emit('tests','path scope annotations tags disabled reflection declared sleep rationale task',tests)
emit('docs','path role lines filename_mentions missing task',docs)
emit('links','source relative resolved',links)
emit('tools','path kind filename_mentions examples python_imports syntax_note task',tool)
dup=c.defaultdict(list)
for r in tbl('methods'):
 if r['body'] and '/src/test/' in r['path']:dup[r['body']].append(r)
emit('test-clones','hash path line method task',((h,r['path'],r['start'],r['name'],'TEST-04') for h,rs in dup.items() if len(rs)>1 for r in rs))
for a in [tests,docs,tool]:print(len(a),c.Counter(r[-1] for r in a),c.Counter(r[1] for r in a))
print('disabled',sum(t[4] for t in tests),'tags',c.Counter(r[3] for r in tests),'bad links',len(links),'python errors',sum(bool(r[5]) for r in tool),'duplicate groups',sum(len(rs)>1 for rs in dup.values()))
