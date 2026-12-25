import csv,json,gzip
from pathlib import Path
A=Path(__file__).resolve().parents[1]
rows=list(csv.DictReader((A/'metrics/files.tsv').open(),delimiter='\t'))
ids={r['path']:i for i,r in enumerate(rows)}
graph=[[] for _ in rows]
with gzip.open(A/'metrics/edges.tsv.gz','rt') as f:
 for p,q in list(csv.reader(f,delimiter='\t'))[1:]:graph[ids[p]].append(ids[q])
data=[[p]+[int(rows[i][k]) for k in 'n500 n100 maxcc in out lines size classes'.split()]+[graph[i]] for p,i in ids.items()]
(A/'index.html').write_text((A/'tools/view.template').read_text().replace('/*DATA*/',json.dumps(data,separators=(',',':'))))
