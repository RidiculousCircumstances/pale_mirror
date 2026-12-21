import sys,json,collections
import pathlib
folder=sys.argv[1]
version,offset=folder.split('-stock-')
start=json.load(open('range-'+version+'.json'))['start']+int(offset)
d={}
for line in open(sys.argv[1]+'/cultivation-final.jsonl'):
 v=json.loads(line)['value']; k=int(v['owner']['subject']['value'].split(':')[1]);f=v['fields'];cells=[]
 for id,a in f['declarations'].items():
  if a['kind']!='WHEAT_FIELD': continue
  cycle=f['cycles'][id]
  c=[value for chunk in cycle['byChunk'].values() for value in chunk.values()]
  assert len(c)==len(cycle['layout']['cells'])
  cells.extend(c)
 hist=collections.Counter(c['growthStage'] for c in cells)
 # One growth stage per 3000-tick boundary at best, matured immediately harvested and reseeded.
 def limit(ticks):
  stages=(start+ticks-1)//3000-v['plantTick']//3000
  return sum((c['growthStage']+stages)//7 for c in cells)
 d[k]=(len(cells),hist[7],sum(hist[i] for i in range(1,7)),hist[0],limit(24000),limit(72000))
for k in sorted(d):print(k,*d[k])
