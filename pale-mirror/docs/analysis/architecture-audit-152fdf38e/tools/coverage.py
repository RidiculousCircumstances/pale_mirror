from pathlib import Path as P
import collections as c,re,csv,gzip,json,subprocess as sp,zipfile
A=P(__file__).resolve().parents[1];M=A/'metrics';H=A/'handoff';T=A/'tools'
R=P('/home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror')
def read(n):
 return list(csv.DictReader((M/(n+'.tsv')).open(),delimiter='\t'))
def write(n,headers,rows):
 with (H/(n+'.tsv')).open('w') as f:
  w=csv.writer(f,delimiter='\t',lineterminator='\n');w.writerow(headers.split());w.writerows(rows)
def src(p):return (R/p).read_text(errors='replace')
assert sp.check_output(['git','rev-parse','HEAD'],cwd=R,text=True).strip().startswith('152fdf38e')
inv=read('inventory');files=read('files');Z=read('zero-in');priv=read('private')
java={r['path']:src(r['path']) for r in inv if r['path'].endswith('.java')}
terms={P(r['path']).stem for r in Z}
refs=c.defaultdict(list)
for p,s in java.items():
 for t in terms.intersection(re.findall(r'\b[A-Z]\w+',s)):
  if P(p).stem!=t:refs[t].append(p)
non=c.defaultdict(list)
for r in inv:
 p=r['path']
 if P(p).suffix not in ['.md','.json','.yml','.toml','.gradle','.mjs','.py','.sh','.properties','.cfg','.xml','.yaml','.txt','.kts','.js','.rs'] and 'META-INF/services' not in p:continue
 for t in terms.intersection(re.findall(r'\b[A-Z]\w+',src(p))):non[t].append(p)
jar=zipfile.ZipFile('/home/rd/far-frontier-server/mods/pale_mirror-hosted.jar')
mix={}
for p in jar.namelist():
 if p.endswith('mixins.json'):
  m=json.loads(jar.read(p))
  for section in ['client','server','mixins']:
   for t in m.get(section,[]):mix[m['package']+'.'+t]=p+'#'+section
def fq(p):return p.split('main/java/')[-1][:-5].replace('/','.')
out=[];detail=[]
def add(k,area,subject,d,t,why,ev):
 out.append((k,area,subject,d,t,why,ev))
for i,r in enumerate(Z,1):
 p=r['path'];s=java[p];n=P(p).stem;short=n.removeprefix('FrontierV3');d='RETAIN';t='—';idx='Z%03d'%i
 reg=next((x for x in ['@GameTestHolder','@EventBusSubscriber','@JourneyMapPlugin'] if x in s),'')
 if fq(p) in mix:w='Регистрация в поставленном '+mix[fq(p)]
 elif reg:w='Внешняя регистрация '+reg+' на строке '+str(s[:s.index(reg)].count('\n')+1)
 elif n=='DistantHorizonsApiBridge':w='Строковая загрузка DistantHorizonsRuntime.BRIDGE_CLASS:19'
 elif short in ['PhysicalService','ClosedProjectionFence']:d,t,w='DELETE','DEL-02','Пакетный тип без входов. Дополнительно сверить внешние конфигурации'
 elif n in ['FrontierPersistenceIo','FrontierV3StartupExposure']:d,t,w='INVESTIGATE','HOST-01','Установить действующую гарантию записи или запуска до исключения оболочки'
 elif n=='FrontierProjection':w='Два одноимённых типа api и frontier.v3.api. Публичный контракт проверять по полному имени';t='API-01';d='INVESTIGATE'
 elif refs[n]:
  d,t,w='INVESTIGATE','TEST-03','Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру'
 elif re.search(r'^public ',s,re.M):
  d,t,w='INVESTIGATE','API-01','Публичный тип. Проверить поставляемые расширения и договор использования'
 elif short in ['RelationshipInspection','ResourceFieldOwnership','SceneBehaviorRegistration','FrontierHiveActorSlots']:
  d,t,w='INVESTIGATE','LEG-01','Нет прямого входа. Проверить замену проверки или вычисления по смыслу'
 else:
  d,t,w='INVESTIGATE','LEG-02','Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления'
 ev=p+' · '+str(len(s.splitlines()))+' строк'
 add(idx,'type',fq(p),d,t,w,ev)
 detail.append((idx,p,mix.get(fq(p),reg),'; '.join(refs[n]),'; '.join(non[n])))
write('type-evidence','id path registration java_mentions other_mentions',detail)
names=[fq(r['path']).rsplit('.',1)[0]+'.'+r['class'] for r in priv]
cmd=[str(P.home()/'.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin/javap'),'-p','-s','-l','-classpath',jar.filename]
blocks=sp.check_output(cmd+sorted(set(names)),text=True).split('Compiled from ')[1:]
loc={}
for b in blocks:
 name=re.search(r'(?:class|enum|interface|record) ([\w.$]+)',b)[1]
 for m in re.finditer(r'^  private [^\n]*? ([\w$]+)\([^\n]*\n    descriptor: (\S+)\n    LineNumberTable:\n      line (\d+):',b,re.M):loc[name,m[1],m[2]]=int(m[3])
for i,(r,q) in enumerate(zip(priv,names),1):
 p=r['path'];n=r['method'];cls=r['class'];line=loc[q,n,r['descriptor']]
 text=java[p].splitlines();at=max((j for j in range(max(0,line-30),line) if 'private ' in text[j] and n+'(' in text[j]),default=line-1)
 attrs=re.findall(r'@(?:[\w.]+\.)?(\w+)', '\n'.join(text[max(0,at-6):at+1]))
 if fq(p) in mix:
  d,t,w='RETAIN','—','Mixin '+mix[fq(p)]+' · '+','.join(attrs)
 elif n in ['routeAdvice','labour']:d,t,w='DELETE','DEL-01','Подтверждена точная сигнатура. Сохранить рабочие альтернативы'
 elif cls=='FrontierV3ClosedProjectionFence':d,t,w='DELETE','DEL-02','Удаление только вместе с типом'
 elif 'Ledger' in cls or 'Codec' in cls:d,t,w='INVESTIGATE','PRV-02','Сверить старые форматы, версии и восстановление, затем исключить только бездействующий помощник'
 elif 'GameTests' in cls or 'Pilot' in cls:d,t,w='INVESTIGATE','PRV-03','Проверить сценарии, запуск по имени, внешние фикстуры'
 else:d,t,w='INVESTIGATE','PRV-01','Отсутствует Methodref. Сверить перегрузки, reflection и внешнюю регистрацию'
 add('P%03d'%i,'method',q+'.'+n+r['descriptor'],d,t,w,p+':'+str(line))
def notes(name):
 ans={}
 for row in (T/(name+'.txt')).read_text().splitlines():
  ids,t,w=row.split(' ',2)
  for k in ids.split(','):
   assert int(k) not in ans
   ans[int(k)]=(t,w)
 return ans
for i,(k,a,b,d,t,w,e) in enumerate(out):
 if k=='Z105':d,t,w='RETAIN','TEST-03','Вызов из src/pilot/FrontierV3OperationStorageGameTests.java:35. Сохранить key(owner,step)'
 if k=='Z062' or k=='P016':d,t,w='INVESTIGATE','REC-01','Установить, кто отвергает позднюю проекцию после закрытия, до удаления всего типа'
 if a=='method' and 1<=int(k[1:])<=33 and k not in ['P016','P007','P031']:
  num=int(k[1:]);d='DELETE';w='Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.'
  if num in [26,27,28]:d,t,w='INVESTIGATE','NBT-01','Вспомогательная проверка TAG_LONG строже load. Сначала зафиксировать семантику отсутствующего pos.'
  elif num in [17,20,22]:t='PRV-04';w+=' Проверить связанное поле и его инициализацию.'
  elif num in [8,9]:t='PRV-02';w+=' Регистрация событий сохраняется, чтение XYZ встроено в активный кодек.'
  elif num in [14,15,23,24,25,32,33]:t='PRV-03'
  elif num>=18:t='PRV-05'
  else:t='PRV-01'
 out[i]=(k,a,b,d,t,w,e)
cl=c.defaultdict(list)
for r in read('clones'):cl[r['group']].append(r)
cn=notes('clones');assert set(cn)==set(range(1,97))
for i,(h,v) in enumerate(cl.items(),1):
 t,w=cn[i];ev='; '.join(r['path']+':'+r['line']+' '+r['method'] for r in v)
 add('D%03d'%i,'clone',h,'RETAIN' if t=='—' else 'MERGE' if t not in ['STOCK-01','ACT-01','ITEM-01','RETIRE-01','GEO-02'] else 'INVESTIGATE',t,w,ev)
gr=c.defaultdict(set);groups=c.defaultdict(set)
with gzip.open(M/'edges.tsv.gz','rt') as f:
 for p,q in list(csv.reader(f,delimiter='\t'))[1:]:gr[p].add(q)
for r in files:
 if int(r['size'])>1:groups[int(r['scc'])].add(r['path'])
sn=notes('cycles');assert set(sn)==set(groups)
members=[];witness=[]
for k,v in sorted(groups.items(),key=lambda e:(-len(e[1]),e[0])):
 t,w=sn[k];idx='S'+str(k)
 members.extend((idx,p,len(gr[p]&v),len(gr[p]-v)) for p in sorted(v))
 def loop(root):
  todo=c.deque([[root]]);seen={root}
  while todo:
   path=todo.popleft()
   for nxt in sorted(gr[path[-1]]&v):
    if nxt==root:return path+[root]
    if nxt not in seen:todo.append(path+[nxt]);seen.add(nxt)
  raise AssertionError(root)
 routes=[]
 for p in sorted(v):
  seq=loop(p); routes.append(seq)
  witness.append((idx,p,' → '.join(P(x).stem for x in seq)))
 sample=max(routes,key=len)
 add(idx,'scc',str(len(v))+' файлов','RETAIN' if t=='—' or k in [3516,1448] else 'ISOLATE' if k==402 else 'INVESTIGATE',t,w,' → '.join(P(p).stem for p in sample))
write('components','id path internal_out external_out',members)
write('cycles','id root closed_path',witness)
hot={'HierarchicalPedestrianSearch':'NAV-02','OwnedProductionDemand':'DEM-01','CpSatProductionPlanning':'SAT-01','OwnedFieldWork':'FIELD-02','OwnedForestryWork':'FOR-01','OwnedGroupTradePlanning':'TR-03','OwnedLogistics':'LOG-01','OwnedManufacturing':'MKT-01','OwnedProductionAllocation':'CAP-01','OwnedTrade':'DIAG-01','ResidentEconomy':'ACT-01','SecurityOwners':'PUB-01','CultivationWorkReview':'FIELD-01','EconomyGraph':'GRAPH-01'}
titles={x.split('|')[0]:x.split('|')[1] for x in (T/'tasks.txt').read_text().splitlines()}
for r in files:
 n=P(r['path']).stem.removeprefix('FrontierV3')
 if n in hot and (n!='OwnedForestryWork' or P(r['path']).stem.startswith('FrontierV3')):
  t=hot[n];add('H%02d'%(list(hot).index(n)+1),'focus',n,'ISOLATE' if t not in ['GRAPH-01','ACT-01'] else 'INVESTIGATE',t,titles.get(t,t),r['path']+' · CC '+r['maxcc']+' · касаний '+r['n500'])
write('matrix','id kind symbol decision task reason evidence',out)
print(c.Counter(r[1] for r in out),c.Counter(r[3] for r in out))
