from daily import *
def collect(s):
 jobs=defaultdict(list);effects=defaultdict(Counter)
 with open(s+'-crop-decoded.jsonl')as src:
  for line in src:
   if '"_type":"CellApplied"'in line[:256]:
    v=json.loads(line)['value']
    if v['_type']=='CellApplied':
     j=v['expected'];effects[j['admission']['activity']['owner']['value']][j['work']['outcome']]+=1
   if '"_type":"JobChanged"'not in line[:256]:continue
   row=json.loads(line);v=row['value']
   if v['_type']!='JobChanged':continue
   old=v.get('expected')or{};new=v.get('next')or{}
   job=(new or old)['admission']['activity']['owner']['value']
   if old.get('phase')!=new.get('phase'):
    jobs[job].append((old.get('phase'),new.get('phase')))
 pairs=list(csv.DictReader(open(s+'-pairs.csv')));types=Counter()
 for x in pairs:
  q=jobs[x['job']];a={u for z in q for u in z};reason=[i for i,j in q if j=='TO_RETURN_TOOL']
  seen='none'if not q else 'work'if 'WORK'in a else 'travel'if 'TO_CELL'in a else 'select'if 'SELECT_CELL'in a else 'other'
  x.update(seen=seen,changes=len(q),returnFrom=','.join(reason))
  x.update(effects[x['job']]);x['confirmedCells']=sum(effects[x['job']].values())
  if x['used']=='0':types[seen]+=1
 print(s,types)
 save(s+'-returns',pairs)
if __name__=='__main__':collect(sys.argv[1])
