from pathlib import Path as P
import csv,collections,sys
d=collections.defaultdict(list)
for r in csv.DictReader(open('metrics/clones.tsv'),delimiter='\t'):d[r['group']].append(r)
for i,v in enumerate(d.values(),1):
 if str(i) not in sys.argv:continue
 r=v[0];f=P('/home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror')/r['path']; s=f.read_text().splitlines();j=int(r['line'])-1
 print(i,' '.join(t.strip() for t in s[j:j+4])[:165])
