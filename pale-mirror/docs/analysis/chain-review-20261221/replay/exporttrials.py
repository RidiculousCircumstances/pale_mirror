import csv,glob,re,os
rows=[]
for s in ['a12','b12','frozen','trial']:
 for path in [s+'.log']+sorted(glob.glob('*/'+s+'.log')):
  lines=open(path).read().splitlines()
  if not any(l.startswith('CPU ms')for l in lines):continue
  work,n,early,essential,cap,items=re.search(r'work=(\d+) queries=(\d+) early=(\d+) essential=(\d+) cap=(\d+) (.*)',next(l for l in lines if l.startswith('CPU ms'))).groups()
  assert work=='384000' and n=='32'
  batches=[l.split()for l in lines if l.startswith('pale_mirror:bread@')]
  fields=sum(int(l.split()[1])for l in lines if l.startswith('field-capacity:'))
  rows.append([s,os.path.dirname(path)or 'baseline',work,n,early,essential,cap,items,fields,sum(int(x[1]) for x in batches if int(x[3])<=12000),max(int(x[3])for x in batches)])
with open('replay.csv','w')as f:
 w=csv.writer(f,lineterminator='\n');w.writerow('input probes work phases early essential capability items harvestBatches bakedBy12000 lastBread'.split());w.writerows(rows)
