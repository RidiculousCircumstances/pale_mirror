import os,json,collections
from pathlib import Path
root=Path(os.environ['s'])
for run in ['control','candidate-v2','repeat-control','repeat-candidate']:
 folder=root/('f11-recovery-'+run)
 for tr in ['regional-review','clearwater-choice']:
  last={}
  print(run,tr)
  for x in map(json.loads,open(folder/tr/'archive/events.jsonl')):
   if x.get('settlement')!='settlement:3':continue
   s=x.get('source');a=x.get('observed_inputs',{});t=x.get('tick')
   if s=='staffing-allocation':v=[(j['target'],j['selected']) for j in a['demands'] if j['kind']=='EXTRACTION']
   elif s=='production-supply':v={i:n for i,n in a.get('remainingBatches',{}).items() if 'extraction' in i and n}
   elif s=='mining-work-selection' and x['phase']!='PREPARING':v=x['phase'],x['reason'],a['peopleEligible'],a['faces'],a['missing']
   else:continue
   if last.get(s)!=v:print(t,s,v);last[s]=v
