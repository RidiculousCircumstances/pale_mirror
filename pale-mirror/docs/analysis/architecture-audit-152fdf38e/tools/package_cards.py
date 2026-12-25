import csv,re,subprocess,sys,collections as c,itertools,json,html
from pathlib import Path as P
A=P(__file__).resolve().parents[1];H=A/'handoff';T=A/'implementation-tasks'
subprocess.run([sys.executable,str(A/'tools/cards.py')],check=True)
def data(n):return list(csv.DictReader((H/(n+'.tsv')).open(),delimiter='\t'))
rows=data('matrix')
ev={r['id']:r for r in data('type-evidence')}
tasks={t[0]:t for t in [s.split('|') for s in (A/'tools/tasks.txt').read_text().splitlines()]}
waves=[
('Сначала доказательства и фикстуры','FIX-01 ECO-01 ECO-03 REC-01 HOST-01 NBT-01'),
('Изолированные изменения','DEL-01 PRV-02 FOR-01 NAV-02 ROUTE-01 ROUTE-02 SERVICE-01'),
('Удаление после сверки','DEL-02 PRV-01 PRV-03 PRV-04 PRV-05 API-01 LEG-01 LEG-02'),
('Диагностика и экономика','DIAG-01 OBS-01 ECO-04 GRAPH-01 ECO-02 ECO-05 CYCLE-01 DEM-01 MKT-01 CAP-01 SAT-01'),
('Торговля, публикации и снабжение','TR-01 TR-02 TR-03 PUB-01 LOG-01 ACT-01 CYCLE-03'),
('Продолжение работы и владение','FIELD-01 FIELD-02 BODY-01 NAV-01 CYCLE-02 STOCK-01 ITEM-01 ACK-01 RETIRE-01'),
('Отдельные модули','REF-01 RAIL-01 GEO-01 GEO-02'),
('Обслуживание тестов и инфраструктуры','TEST-01 TEST-02 TEST-03 TEST-04 DOC-01 TOOL-01 FLOW-01')]
invest=set('ECO-01 ECO-03 REC-01 HOST-01 NBT-01 API-01 LEG-01 LEG-02 GRAPH-01 ACT-01 CYCLE-02 CYCLE-03 STOCK-01 ITEM-01 RETIRE-01 GEO-02 TEST-03 TEST-04 DOC-01 TOOL-01 FLOW-01'.split())
gate=set('ECO-02 ECO-04 ECO-05 TR-02 DEL-02 SAT-01 PUB-01 GEO-01 FIELD-01 FIELD-02'.split())
queue=['# Очередь исполнителя · 152fdf38e','','[Как работать](../10-transfer.md) · [Фильтр находок](../handoff/coverage.html) · [Все пересечения](../handoff/overlap.tsv)','','Режим указывает первый допустимый результат. «Анализ» завершается свидетельством. «Условно» требует подтверждения условий в карточке. «Локально» допускает ограниченное изменение после поручения на реализацию и сверки исходников.']
ordered=[];touch={};jobs=[];cnt=c.Counter()
for i,(title,ids) in enumerate(waves):
 queue+=['',f'## {i+1}. {title}','','|ID|Задание|Режим|Риск|После|','|---|---|---|---|---|']
 for key in ids.split():
  _,name,risk,dep,*_=tasks[key]
  assert dep=='—' or dep in ordered
  ordered.append(key)
  mode='Анализ' if key in invest else 'Условно' if key in gate else 'Локально'
  cnt[mode]+=1;queue.append(f'|[{key}]({key}.md)|{name}|{mode}|{risk}|{dep}|')
  f=T/(key+'.md');s=f.read_text();p=set(re.findall(r'^- `([^`]+)`',s,re.M))
  s=s.replace('База 152fdf38e',f'**{mode}** · [правила передачи](../10-transfer.md) · база 152fdf38e')
  if key in invest:s=s.replace('## Порядок','## Порядок\n\nПервый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.')
  rlist=[r for r in rows if r['task']==key];tail=[]
  for r in rlist:
   v=r['id'];tail+=['',f"### {v} · {r['decision']}",'',r['reason'],'']
   for x in r['evidence'].split('; '):
    tail+=['- `'+x+'`']
    if '.java' in x:p.add(x.split('.java')[0]+'.java')
   if v in ev:
    for col in ['java_mentions','other_mentions']:
     for m in filter(None,ev[v][col].split('; ')):
      tail+=['- Упоминание `'+m+'`'];p.add(m)
      if '/src/test/' in m and m.endswith('Test.java'):
       tail+=['  - `./gradlew :'+m.split('/')[0]+":test --tests '"+m.split('test/java/')[1][:-5].replace('/','.')+"'`"]
  for tab in ['tools','docs','tests','test-clones']:
   sub=[r for r in data(tab) if r['task']==key]
   if sub:
    tail+=['',f'### [{tab}](../handoff/{tab}.tsv)','','Обрабатывать по одному файлу или одной группе с одинаковым хешем.']
    for r in sub:
     x=r['path'];p.add(x);tail+=['- `'+x+'` '+(r.get('hash','')+' '+r.get('method','')+' '+r.get('line','')).strip()]
     if tab=='test-clones':tail+=['  - `./gradlew :'+x.split('/')[0]+":test --tests '"+x.split('test/java/')[1][:-5].replace('/','.')+"'`"]
  if tail:s+='\n## Основания и точные пути\n'+'\n'.join(tail)+'\n'
  touch[key]=p;jobs.append((key,i+1,mode,dep,risk,','.join(r['id'] for r in rlist),name))
  f.write_text(s)
assert set(ordered)==tasks.keys() and len(ordered)==len(tasks)
(T/'README.md').write_text('\n'.join(queue)+'\n')
conflicts=[(a,b,'; '.join(sorted(touch[a]&touch[b]))) for a,b in itertools.combinations(ordered,2) if touch[a]&touch[b]]
for n,h,v in [('queue','id wave mode after risk findings title',jobs),('overlap','first second common_files',conflicts),('scope','id path',[(k,x)for k in ordered for x in sorted(touch[k])])]:
 with (H/(n+'.tsv')).open('w') as f:
  w=csv.writer(f,delimiter='\t',lineterminator='\n');w.writerow(h.split());w.writerows(v)
print(cnt,len(conflicts))
body=[]
for r in sorted(rows,key=lambda x:x['id']):
 k=r['task'];link='<a href="../implementation-tasks/'+k+'.md">'+k+'</a>' if k!='—' else '—'
 v=r['symbol'] if r['kind']!='clone' else 'Тела методов'
 body.append('<tr><td>'+r['id']+'</td><td>'+r['decision']+'</td><td>'+link+'</td><td><b>'+html.escape(v)+'</b><p>'+html.escape(r['reason'])+'</p><small>'+html.escape(r['evidence'])+'</small></td></tr>')
(H/'coverage.html').write_text((A/'tools/coverage.template').read_text().replace('<!--ROWS-->','\n'.join(body)))
