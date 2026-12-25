from pathlib import Path
import csv,collections as C,re,base64,sys
d=Path(__file__).parent
def read(n):return list(csv.DictReader(open(d/(n+'.tsv')),delimiter='\t'))
def write(n,h,rows):
 with open(d/(n+'.tsv'),'w') as f:
  print(h.replace(' ','\t'),file=f)
  for row in rows:print(*row,sep='\t',file=f)
def cls(p):return p.split('/java/')[-1][:-5].replace('/','.').replace('ProductionProcessTestLifecycleTest','ProductionProcessLifecycleTest')
def family(p):
 m=p.split('/')[0][12:]
 stem=Path(p).stem
 t=p.split('/palemirror/')[-1].rsplit('/',1)[0]
 if t=='frontier/reference' or stem.startswith('SourceGraybox'):return 'Legacy Reference / SourceGraybox'
 if m=='neoforge':
  if 'ownership' in t or stem.startswith('FrontierV3Owned'):return 'NeoForge / ownership'
  if 'client' in t or 'presentation' in t:return 'NeoForge / клиент'
  if 'v3' in t:return 'NeoForge / V3'
  return 'NeoForge / прочее'
 if m!='frontier':return m
 if t!='frontier/v3/model' and t!='frontier/v3/process':return t.replace('frontier/v3/','')
 for rx,k in [('Birth|Population|Migration|Resident|Labour|Staff|Meal|Hunger|Nutrition|Leisure|Household|Medical|Clinical|Health|Infirmary|RestPlace|Seated|Service|Starvation|Metabolism','Жители и услуги'),('Bakery|Production|Station|Recipe|Company|Workshop|Furnace','Производство'),('Hive|Combat|Guard|Security|Bioform|Defen|Assault|Evasion|Tactical|Weapon|Ranged','Охрана и улей'),('Harvest|Cultivation|Forestry|Extraction|Quarry|Field|Farm|ResourceSite|Land|Tree|Geology','Поля и добыча'),('Shipment|Expedition|Transport|Logistic|Delivery|Courier|Journey|Trade|Market|Goods|Econom|Pricing|Purchase|Supply|Buyer|Seller|Sourcing','Торговля и перевозки'),('Inventory|Item|Physical|Fungible|Storage|Container|Equipment|Stock|Custody|Resource|Lot|Port|Claim','Запасы и вещи'),('Actor|Execution|Activity|Scene|Ambient|Player|Movement|Unit|Body','Акторы и сцены'),('Terrain|FrontierGraybox|Navigation|Route|Settlement|Bridge|Building|Structure|Worldgen|Engineering|Natural|Construction','Мир и инфраструктура')]:
  if re.search(rx,stem):return k
 return 'Состояние мира и прочее'
groups={}
for g in ['pop','linked','control']:
 for l in open(g+'.list'):groups[l.strip().replace('ProductionProcessTestLifecycleTest','ProductionProcessLifecycleTest')]=g
for s in open("neo.list"):groups[s.split("#")[0]]="neo"
def label(trace):
 for k,rx in [
 ('HARVEST','ResourceSiteHarvestProcessTest.java:398|FrontierResourceSiteHarvestFixture.java:162'),
 ('STATION','ProductionStationSelection.java:15|competing usable machine'),
 ('TEAM','OptionalCompanyEmploymentFixture.java:14|BoundProductionAdmissionTest.java:162|FrontierEngineeringFixtures.java:53|InternalShipmentTest.java:186'),
 ('CARE','MedicalEvacuationOperationTest.java:789|ClinicalCareTest.java:20'),
 ('SCOUT','HumanTacticalFunctionProjectionTest.java:384|HiveSettlementAssaultProcessTest.java:413'),
 ('HOUSING','fixture could not create a housing deficit'),
 ('AUTHORITY','FrontierComponentValidation.java:19|FrontierComponentValidation.java:24'),
 ('ROSTER','unknown actor: resident:|unknown resident nutrition subject|FrontierV3FixtureCatalog.java:553|ForestryLifecycleTest.java:36|ResidentNeedProcess.java:68|humanPopulation\\(\\).*resident|ResidentProfile\\.'),
 ('ACTOR','navigation actor declaration|ambient lease requires a living canonical actor|FrontierWorldState.java:809'),
 ('OTHER','.')]:
  if re.search(rx,trace):return k
 return '-'
files={cls(x['path']):x for x in read('tests') if x['scope']=='test'}
methods={(cls(x['path']),x['method']):x for x in read('methods') if '/src/test/' in x['path']}
priority={(cls(x['path']),x['method']) for x in read('priority')}
executions=C.defaultdict(list)
inherited=[];unknown=[];raw=[]
for p in sorted(Path('.').glob('*.out')):
 for line in p.read_text().splitlines():
  c,m,s,t=line.split('\t',3)
  if (c,m) not in methods:
   base=c.replace('ProductionProcessLifecycleTest','ProductionProcessTest')
   if (base,m) in methods:inherited.append((c,m,s));continue
   unknown.append((c,m,s));continue
  executions[c,m].append((s,t))
  raw.append((groups[c],c,m,s,t))
print('run events',len(raw),'inherited',len(inherited),'unknown',len(unknown),unknown[:2])
write('events','sample class method status cause',raw)
write('inherited','class method status',inherited)
by=C.defaultdict(list);allrows=[]
for (c,m),x in methods.items():
 e=executions[c,m];f=[t for s,t in e if s=='FAILED'];passed=any(s=='SUCCESSFUL' for s,_ in e)
 status=('MIX' if passed else 'FAIL') if f else 'PASS' if passed else 'SKIP' if e else 'NONE'
 cause=f[0] if f else ''
 k=label(cause)
 p=x['path'];n=int(x['lines'])
 if family(p).startswith('Legacy'):decision='ISOLATE'
 elif k in ('STATION','AUTHORITY'):decision='TRACE'
 elif k in ('HARVEST','TEAM','SCOUT','CARE','HOUSING'):decision='REBASE'
 elif k in ('ACTOR','ROSTER'):decision='OWNER'
 elif k=='OTHER' or f:decision='CHECK'
 elif status=='PASS':decision='KEEP'
 else:decision='UNVERIFIED'
 if c.endswith("EconomicResourceAllocationTest") and m.startswith("admittedDeliveryOutlives"):decision="REPAIR_ASSERTION"
 if c.endswith('PopulationMigrationProcessTest') and k=='HOUSING':decision='RETIRE_SCENARIO'
 if c.endswith('HumanPopulationProcessTest') and m.startswith('bootstrapRegisters'):decision='RETIRE_SCENARIO'
 row=(family(p),groups.get(c,'-'),p,x['line'],m,n,status,len(e),k,decision,int((c,m) in priority),cause)
 by[c].append(row);allrows.append(row)
write('decisions','family sample path line method lines result executions cluster action priority first_failure',allrows)
def counts(a):
 return (len(a),sum(r[5] for r in a),*[sum(r[6]==s for r in a) for s in ['PASS','FAIL','MIX','NONE']],sum(r[5] for r in a if r[6]=='FAIL'))
def summary(cs):
 a=[r for c in cs for r in by[c]]
 return len(cs),sum(int(files[c]['lines']) for c in cs),*counts(a)
def action(c):
 a=by[c]
 if family(files[c]['path']).startswith('Legacy'):return 'ISOLATE'
 if not a:return 'HELPER'
 if any(r[9]=='TRACE' for r in a):return 'TRACE'
 if any(r[6] in ('FAIL','MIX') for r in a):return 'SPLIT' if any(r[6]=='PASS' for r in a) else 'REVIEW'
 if all(r[6]=='PASS' for r in a):return 'KEEP'
 return 'UNVERIFIED'
write('classes','family path lines methods method_lines pass fail mixed unrun fail_lines action',((family(x['path']),x['path'],x['lines'],*counts(by[c]),action(c)) for c,x in files.items()))
families=sorted(set(family(x['path']) for x in files.values()))
write('families','family files lines methods method_lines pass fail mixed unrun fail_lines',((k,*summary([c for c,x in files.items() if family(x['path'])==k])) for k in families))
for a in ['pop','linked','control','all','priority','ownership','other']:
 rr=[r for r in allrows if (r[1]==a or a=='all' or a=='priority' and r[10] or a=='ownership' and r[0]=='model/ownership' or a=='other' and r[0]!='model/ownership' and r[1]=='pop')]
 print(a,counts(rr))
for i,name in [(8,'clusters'),(9,'actions')]:
 b=[]
 for k in sorted(set(r[i] for r in allrows)):
  a=[r for r in allrows if r[i]==k]
  b.append((k,len(set(r[2] for r in a)),*counts(a)))
 write(name,'group files methods method_lines pass fail mixed unrun fail_lines',b)
for n,f in [('complete',lambda a:all(r[6]=='FAIL' for r in a)),('mixed',lambda a:any(r[6]=='PASS' for r in a)and any(r[6]=='FAIL' for r in a)),('green',lambda a:all(r[6]=='PASS' for r in a)),('first-wave',lambda a:all(r[6]=='FAIL' and r[8] in {'TEAM','CARE','HARVEST','HOUSING','SCOUT'} for r in a)),('pop-missed',lambda a:all(r[10]==0 for r in a)and any(r[6]=='FAIL' for r in a))]:
 print(n,summary([c for c in files if by[c] and f(by[c])]))
print('pending',[c.split('.')[-1] for c in groups if not any(r[7] for r in by[c])][:28])
blocks=[]
for name,select in [('frontier-pop-no-ownership',lambda r:r[1]=='pop' and r[0]!='model/ownership'),('frontier-linked',lambda r:r[1]=='linked'),('ownership',lambda r:r[0]=='model/ownership'),('neo',lambda r:r[1]=='neo'),('priority',lambda r:r[10]),('all-tested',lambda r:True)]:
 a=[r for r in allrows if select(r) and r[7]]
 blocks.append((name,len(set(r[2] for r in a)),*counts(a)))
write('samples','selection files methods method_lines pass fail mixed unrun fail_lines',blocks)
for c in ['MedicalEvacuationOperationTest','ResidentMealProcessTest','ActorIdentityDeclarationsTest','HumanPopulationProcessTest','PopulationMigrationProcessTest','InitialResidentOwnershipTest','FrontierGrayboxPlanTest','ServiceAccessCapabilitiesTest','ProductionProcessTest','ClockOwnerPreparationTest','StationSupplyOrderTest','EconomicResourceAllocationTest']:
 print(c,counts(next(a for k,a in by.items() if k.endswith('.'+c))))
print('duplicate',sum(s=='FAILED' and any(x[0]=='FAILED' for x in executions[c.replace('ProductionProcessLifecycleTest','ProductionProcessTest'),m]) for c,m,s in inherited))
print('three clusters',counts([r for r in allrows if r[8] in ('HARVEST','STATION','TEAM')]))
print('flag misses',counts([r for r in allrows if not r[10] and r[6]=='FAIL']))
print('uncertain',counts([r for r in allrows if r[8]=='OTHER' and r[6]=='FAIL']))
def retirement(a):return a and all(r[6]=='FAIL' and r[8] in {'TEAM','CARE','HARVEST','HOUSING','SCOUT'} for r in a)
write('first-wave','path file_lines methods failed_method_lines clusters',((files[c]['path'],files[c]['lines'],len(a),sum(r[5] for r in a),','.join(sorted(set(r[8] for r in a)))) for c,a in by.items() if retirement(a)))
write('fully-failing','path file_lines methods failed_method_lines clusters',((files[c]['path'],files[c]['lines'],len(a),sum(r[5] for r in a),','.join(sorted(set(r[8] for r in a)))) for c,a in by.items() if a and all(r[6]=='FAIL' for r in a)))
