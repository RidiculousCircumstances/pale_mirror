import sqlite3,json,csv,pathlib,subprocess,collections
out=pathlib.Path(__file__).parent
w='0203ae44-2db0-4025-bb6e-ed3ca6dfe92a'
c=sqlite3.connect('file:/home/rd/far-frontier-economy/data/economy.sqlite?mode=ro',uri=True);c.row_factory=sqlite3.Row;c.execute('BEGIN')
flows=[dict(r) for r in c.execute('select * from flows where world=?',(w,))]
samples=[json.loads(r[0]) for r in c.execute('select body from samples where world=? order by revision',(w,))]
last=samples[-1];names={r['id']:r['name'] for r in last['settlements']}
def save(name,rows):
 with open(out/(name+'.csv'),'w') as f:
  writer=csv.DictWriter(f,fieldnames=list(rows[0]),lineterminator="\n");writer.writeheader();writer.writerows(rows)
def total(a,b,town=None,cat='EXTRACTION',item='minecraft:wheat'):
 return sum(r['quantity'] for r in flows if a<r['tick']<=b and r['category']==cat and r['item']==item and (town is None or r['town']==town))
rows=[]
for t,n in names.items():
 a,b=total(307413,331413,t),total(396431,420431,t)
 h=[r['tick'] for r in flows if r['town']==t and r['category']=='EXTRACTION' and r['item']=='minecraft:wheat']
 rows.append(dict(town=t,name=n,before=a,after=b,loss=a-b,lastHarvest=max(h,default=0)))
save('harvest-settlements',rows)
rows=[]
for phase in [0,19413,12431]:
 for a in range(phase,420432-24000,24000):
  if a<260000:continue
  rows.append(dict(start=a,end=a+24000,phase=phase,harvest=total(a,a+24000),**{names[t]:total(a,a+24000,t) for t in names}))
save('harvest-days',rows)
rows=[]
for t,n in names.items():
 stocks={r['item']:r for r in last['stocks'] if r['town']==t};s=next(r for r in last['settlements'] if r['id']==t)
 rows.append(dict(town=t,name=n,hungry=s['hungry'],residents=s['residents'],wheat=stocks.get('minecraft:wheat',{}).get('total',0),bread=stocks.get('minecraft:bread',{}).get('total',0),breadOutput=total(396431,420431,t,'PRODUCTION_OUTPUT','minecraft:bread'),meals=total(396431,420431,t,'MEAL','minecraft:bread'),wheatInput=total(396431,420431,t,'PRODUCTION_INPUT'),jobs=len([r for r in last['jobs'] if r['town']==t])))
save('food-final',rows)
(out/'last-snapshot.json').write_text(json.dumps(last))
(out/'coverage.json').write_text(json.dumps({'world':dict(c.execute('select * from worlds where world=?',(w,)).fetchone()),'gaps':[dict(r) for r in c.execute('select * from gaps where world=?',(w,))],'sampleCount':len(samples),'firstSample':samples[0]['tick'],'flowsCount':len(flows),'flowMin':min(r['tick'] for r in flows),'eventKinds':[tuple(r) for r in c.execute('select kind,count(*),min(tick),max(tick) from events where world=? group by kind',(w,))]},indent=2))
# preserve bounded analytical source rows, not the 1GiB database
with open(out/'flows.jsonl','w') as f:
 for r in flows:f.write(json.dumps(r)+'\n')
# latest snapshots + retained journal for crop and economic state only, READ ONLY SQL
prefixes=['cultivation','settlement-economy','production-station','settlement-household','resident-body','exact-equipment']
for prefix in prefixes:
 p=prefix+'-'+w
 sql=f"BEGIN READ ONLY; SELECT persistence_id,seq_nr,write_timestamp,encode(snapshot,'hex') FROM (SELECT DISTINCT ON(persistence_id) * FROM snapshot WHERE persistence_id LIKE '{p}|%' ORDER BY persistence_id,seq_nr DESC) s ORDER BY persistence_id; COMMIT;"
 r=subprocess.run(['docker','exec','pm-persistent-owner-combined-20261112','psql','-X','-q','-U','probe','-d','pm_economy_observation_20261216','-At','-F','\t','-c',sql],capture_output=True,text=True,check=True)
 (out/(prefix+'-snapshots.tsv')).write_text(r.stdout)
 if prefix in ['cultivation','settlement-economy','production-station','settlement-household']:
  sql=f"BEGIN READ ONLY; SELECT persistence_id,seq_nr,db_timestamp,encode(event_payload,'hex') FROM event_journal WHERE persistence_id LIKE '{p}|%' AND length(event_payload)>0 ORDER BY persistence_id,seq_nr; COMMIT;"
  r=subprocess.run(['docker','exec','pm-persistent-owner-combined-20261112','psql','-X','-q','-U','probe','-d','pm_economy_observation_20261216','-At','-F','\t','-c',sql],capture_output=True,text=True,check=True)
  (out/(prefix+'-events.tsv')).write_text(r.stdout)
print(json.dumps({'harvestBefore':total(307413,331413),'harvestAfter':total(396431,420431),'hungry':sum(s['hungry'] for s in last['settlements']),'residents':sum(s['residents'] for s in last['settlements'])}))
