from pathlib import Path
from collections import defaultdict
import csv
A=Path(__file__).resolve().parents[1]
paths=defaultdict(list)
for row in csv.DictReader((A/'metrics/inventory.tsv').open(),delimiter='\t'):
 p=Path(row['path'])
 if p.suffix=='.java':paths[p.stem].append(p.as_posix())
index=['# Очередь заданий','','Зависимости технические. Порядок работ и условные развилки см. в [плане](../08-plan.md). Переход к изменению кода требует отдельного поручения.','', '|ID|Задача|Риск|После|','|---|---|---|---|']
for row in (A/'tools/tasks.txt').read_text().splitlines():
 if not row:continue
 key,title,risk,deps,files,tests,why,steps,accept,stop=row.split('|')
 found=[];cmd=defaultdict(list)
 for f in (files+' '+tests).split():
  if f.startswith('N.'):f='FrontierV3'+f[2:]
  assert len(paths[f])==1,(key,f,paths[f])
  p=paths[f][0];found.append('- `'+p+'`')
  if '/src/test/' in p:cmd[p.split('/')[0]].append(f)
 lines=['# '+key+' · '+title,'','База 152fdf38e · риск '+risk+' · зависимость '+deps+'.','',why,'','## Исходники и проверки','']+found+['','## Порядок','']+[str(i)+'. '+s for i,s in enumerate(steps.split('~'),1)]+['','## Готово, когда','',accept,'','## Остановиться, если','',stop,'','## Проверка после согласованного изменения','','Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.','', '```bash','git diff --check']
 if not cmd:
  lines+=['git status --short'] if key in ['FLOW-01','TEST-03','TEST-04','TOOL-01','DOC-01','API-01'] else ['./gradlew :pale-mirror-neoforge:compileJava :pale-mirror-neoforge:compileTestJava']
  lines+=['# Для конкретной пары модуля и теста см. приложение к задаче.'] if key in ['TEST-03','TEST-04'] else []
 for mod,ts in cmd.items():lines+=['./gradlew :'+mod+':test '+' '.join("--tests '*."+t+"'" for t in ts)]
 lines+=['```','','Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.']
 (A/'implementation-tasks'/(key+'.md')).write_text('\n'.join(lines)+'\n')
 index.append(f'|[{key}]({key}.md)|{title}|{risk}|{deps}|')
(A/'implementation-tasks/README.md').write_text('\n'.join(index)+'\n')
