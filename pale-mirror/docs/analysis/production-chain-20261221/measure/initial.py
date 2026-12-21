from daily import *
from statistics import median
import subprocess
for s in ['before','after']:
 z=stocks(s,'0')[-1];a,b=index(s,0);x=json.load(open('range-'+s+'.json'))['start']
 age=[x-v['capturedAtTick']for rec in data(s+'-stock-0/fungible-stock-final.jsonl')if (v:=(rec['value']['allocations']['plan']or{}).get('materialProgramme'))]
 land=sum(int(k.split()[2]) for k in subprocess.check_output(['python3','land.py',s+'-stock-0'],text=True).splitlines())
 print('cmp',s,z['wheat'],z.get('bread',0),z['hoes'],z['aboveReserve'],z['wearAboveReserve'],energy(a,a.keys()),median(age),max(age),land)
