from daily import *
import csv
def rows(kind):
 for f in sorted(P('.').glob('after-1*/'+kind+'-decoded.jsonl')):
  yield from data(f)
def detail():
 r=next(x for x in csv.DictReader(open('lineage.csv'))if x['version']=='after' and x['town']=='settlement:3')
 lot=r['grain']
 assert r['inputQty']==r['harvested']==r['spent']=='3'and r['outputQty']=='1' and json.loads(r['meals'])==[[2672050,'resident:3-23',1,500,0,1]]
 uses={}
 for x in rows('exact-equipment'):
  q=x['value'].get('change')or{}
  if q.get('_type')=='WorkUsed' and q['use']['before']['id']['value']==r['tool']:
   uses[q['effect']['intent']]=q
 effects=[]
 for x in data('after/archive/events.jsonl'):
  if x.get('lot')!=lot or x.get('kind')!='result':continue
  intent=x['work_result_key'].split('/')[-1];use=uses[intent];before=use['use']['before']
  assert x['confirmed'] and x['execution']==r['grant'] and x['resident']==r['worker'] and x['quantity']==1
  assert use['effect']['activity']['execution']['activityOwnerId']['value']==r['grant']
  effects.append(dict(intent=intent,tick=x['tick'],damage=before['condition']['damage'],debit=use['use']['wear'],quantity=x['quantity'],receipt=x['result_key']))
 assert sorted((e['damage'],e['debit'])for e in effects)==[(8,1),(9,1),(10,1)]
 dual=next(x for x in csv.DictReader(open('lineage.csv'))if x['town']=='settlement:4'and x['worker']=='resident:4-28'and x['version']=='after')
 path=[]
 for x in data('town3-decoded.jsonl'):
  v=x['value']
  if (v.get('actor')or{}).get('value')!=dual['worker'] or not 46459<=x['seq']<=46463:continue
  j=v['next'];p=j['delivery']and j['delivery']['portion']
  if p:
   assert p['lotQuantities']=={'SubjectId[value='+dual['grain']+']':10}
  path.append(dict(seq=x['seq'],phase=j['phase'],tick=j['changedAt'],destination=p and p['destinationAccountId']['value'],command=(j['stock']or{}).get('request',{}).get('_type')))
 assert [x['command']for x in path]==[None,'Borrow','Transfer','Release',None]
 assert path[-1]['phase']=='SELECT_CELL' and dual['spent']=='10'and dual['inputQty']=='24'
 P('example.json').write_text(json.dumps(dict(single=r,receipts=effects,pooled=dual,deposit=path),indent=2)+'\n')
if __name__=='__main__':detail()
