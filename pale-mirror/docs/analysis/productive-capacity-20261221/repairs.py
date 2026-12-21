from daily import *
def review(s):
 jobs=defaultdict(list);other=Counter();table=[]
 for f in sorted(P('.').glob(s+'-[0-9]*/settlement-household-decoded.jsonl')):
  for x in data(f):
   r=x['value'];q=r['person'].get('production')
   if not q or not q.get('maintenance'):continue
   m=q['maintenance'];tr=m['transport'];actor=r['resident']['value'];op=q['work'].get('operation',{})
   key=(actor,q['admission']['operation']['sequence'])
   jobs[key].append((q['stage'],q['changedAt'],op.get('id',{}).get('value',{}).get('value',''),m['delivered'],tr.get('reservation')is None,tr.get('request')is None,tr['target']['subject']['value'],q['phase']))
 for (who,num),j in jobs.items():
  same=len({v[2:]for v in j})==1
  if [v[0]for v in j]!=['ADMITTING','ACTIVE','RELEASING'] or not same or j[0][3:6]!=(True,True,True):other[tuple(v[0]for v in j)]+=1;continue
  table.append(dict(version=s,who=who,seq=num,admit=j[0][1],active=j[1][1],release=j[2][1],operation=j[0][2],target=j[0][6],phase=j[0][7]))
 print(len(table),len(jobs),Counter(x['operation']for x in table).most_common(5),other.most_common(3))
 if table:save(s+'-repairs',table)
review(sys.argv[1])
