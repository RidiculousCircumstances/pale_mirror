"""Read retained files only. Does not contact server or write world/database."""
import pathlib,gzip,json,csv,collections
p=pathlib.Path(__file__).parent;old=pathlib.Path('/home/rd/proj/pale-mirror-work/economy-degradation-20261218')
def records(path):
 if not path.exists() and pathlib.Path(str(path)+'.gz').exists():path=pathlib.Path(str(path)+'.gz')
 with (gzip.open(path,'rt') if str(path).endswith('.gz') else open(path)) as f:return [json.loads(l) for l in f]
def write(name,rows):
 with open(p/(name+'.csv'),'w') as f:
  w=csv.DictWriter(f,fieldnames=list(rows[0]),lineterminator='\n');w.writeheader();w.writerows(rows)
flows=records(old/'flows.jsonl.gz');rows=[]
for end in range(300431,420432,24000):
 for family in ['hoe','axe','pickaxe']:
  a=[r for r in flows if end-24000<r['tick']<=end and r['category']=='PRODUCTION_OUTPUT' and r['item'].endswith('_'+family)]
  rows.append(dict(start=end-24000,end=end,family=family,output=sum(r['quantity'] for r in a)))
write('manufacture-days',rows)
frames={pre:{r['pid']:r for r in records(old/(pre+'exact-equipment-final.jsonl.gz'))} for pre in ['baseline-','']}
names={r['id']:r['name'] for r in json.load(open(old/'last-snapshot.json'))['settlements']}
items=[]
for pre,frame in frames.items():
 for pid,r in frame.items():
  e=r['value']['equipment'];i=e['lastItem'];family=i['itemKind'].rsplit('_',1)[-1]
  if family not in ['hoe','axe','pickaxe']:continue
  cs=i['custody'];rem=i['condition']['maximumDamage']-i['condition']['damage'];h=i['economicOwnerId']['value']
  items.append(dict(point=355413 if pre else 420471,town=h,name=names[h],item=i['id']['value'],kind=i['itemKind'],family=family,remaining=rem,usableWearUpper=max(0,rem-1),custody=cs['_type'],container=cs.get('containerId',{}).get('value',''),slot=cs.get('slot',''),actor=cs.get('actorId',{}).get('value',''),reserved=e['reservation'] is not None,sequence=r['seq'],pid=pid))
write('tool-items',items)
pointRows=[]
for point in [355413,420471]:
 for h in names:
  for family in ['hoe','axe','pickaxe']:
   a=[i for i in items if i['point']==point and i['town']==h and i['family']==family]
   pointRows.append(dict(point=point,town=h,name=names[h],family=family,count=len(a),above1=sum(i['remaining']>1 for i in a),at1=sum(i['remaining']==1 for i in a),usableWearUpper=sum(i['usableWearUpper'] for i in a),stored=sum(i['custody']=='ContainerSlot' for i in a),carried=sum(i['custody']=='Actor' for i in a),reserved=sum(i['reserved'] for i in a),stationPort=sum('station' in i['container'] for i in a)))
write('tool-points',pointRows)
period=records(p/'wear-maintenance.jsonl');wear=collections.Counter();restored=collections.Counter()
for r in period:
 b=frames['baseline-'].get(r['pid']);c=frames[''].get(r['pid'])
 if not (b and c and b['seq']<r['seq']<=c['seq']):continue
 if r['type'].endswith('$WorkUsed'):wear[r['pid']]+=r['wear']
 elif r['type'].endswith('$Applied'):restored[r['pid']]+=r['afterRemaining']-r['beforeRemaining']
rows=[]
for pid,b in frames['baseline-'].items():
 if pid not in frames['']:continue
 bi=b['value']['equipment']['lastItem'];ci=frames[''][pid]['value']['equipment']['lastItem'];family=ci['itemKind'].rsplit('_',1)[-1]
 if family not in ['hoe','axe','pickaxe']:continue
 delta=ci['condition']['damage']-bi['condition']['damage'];assert delta==wear[pid]-restored[pid],ci['id']
 rows.append(dict(town=ci['economicOwnerId']['value'],family=family,item=ci['id']['value'],wear=wear[pid],netDamage=delta,restored=restored[pid]))
write('tool-balance-items',rows)
# Evidence for the priority orphaned maintenance target and accepted source request.
stocks=records(p/'stock-final.jsonl');stock=next(r['value'] for r in stocks if r['value']['owner']['subject']['value']=='settlement:5')
source=stock['sources']['containers']['SubjectId[value=container:structure-5-forge-station]'];plan=stock['allocations']['plan'];request=next(r for r in plan['sourceRequests'] if r['witness']['_type']=='CultivationProductionWitness')
small={'stockRevision':stock['revision'],'containerSource':{k:source[k] for k in ['container','generation','phase','savedExactImage']},'planSequence':plan['sequence'],'capturedAtTick':request['witness']['capturedAtTick'],'requestId':request['id']['value'],'quantity':request['quantity'],'toolPools':[r['available'] for r in request['witness']['tools']['requirements']],'shortfalls':plan['shortfalls'],'steps':plan['steps'],'programmeEvents':plan['materialProgramme']['witness']['events']}
(p/'ashcross-joined.json').write_text(json.dumps(small,indent=2))
# Successful ordinary manufacture -> exact item -> subsequent real work control.
control=next(r for r in frames[''].values() if r['value']['equipment']['lastItem']['id']['value']=='lot:station-station-structure-3-forge-952')
c=control['value'];operations=[r for r in period if r.get('item')=='lot:station-station-structure-3-forge-952'];(p/'control-manufacture.json').write_text(json.dumps({'pid':control['pid'],'sequence':control['seq'],'origin':c['declaration']['source'],'currentItem':c['equipment']['lastItem'],'workEventsRetained':len(operations),'wearRetained':sum(r['wear'] for r in operations),'firstWork':operations[0],'lastWork':operations[-1]},indent=2))
# Supply boundary, not a diagnosis of unrecorded route decisions.
logistics={r['value']['owner']['subject']['value']:r['value'] for r in records(p/'logistics-final.jsonl')};stations=records(old/'production-station-final.jsonl.gz');rows=[]
for h in ['settlement:4','settlement:8']:
 s=next(r['value'] for r in stations if r['value']['owner']['subject']['value']==f"station:structure-{h.split(':')[1]}-forge")
 st=next(r['value'] for r in stocks if r['value']['owner']['subject']['value']==h);accounts=[]
 for a in st['resources']['accounts'].values():
  amounts=collections.Counter()
  for lot,q in a['lotQuantities'].items():amounts[st['resources']['lots'][lot]['itemKind']]+=q
  if any(k in amounts for k in ['minecraft:iron_ingot','minecraft:stick','minecraft:acacia_planks']):accounts.append({'account':a['id']['value'],'custody':a['custody'],'items':dict(amounts)})
 jobs=[]
 for actor,j in logistics[h]['jobs'].items():
  if 'forge' in j['request']['value']:
   part=j['cargo']['trip']['take']['portion']; place=j['cargo']['trip']['place']; jobs.append({'actor':actor,'request':j['request']['value'],'phase':j['phase'],'activity':j['admission']['activity']['owner']['value'],'itemKind':part['itemKind'],'quantity':sum(part['lotQuantities'].values()),'sourceAccount':part['sourceAccountId']['value'],'destinationCustody':place['portion']['destinationCustody'],'economicUse':j['economicUse']})
 (p/(h.replace(':','-')+'-forge-supply.json')).write_text(json.dumps({'station':s,'accounts':accounts,'couriers':jobs},indent=2))
print('Manufacture, item tables, wear conservation and joined evidence PASS')
