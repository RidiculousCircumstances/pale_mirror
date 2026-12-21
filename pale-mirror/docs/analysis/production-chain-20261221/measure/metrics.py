"""Generate compact review tables, preserve raw evidence under the run directory."""
from census import *
import subprocess as sp
import oven,reconcile,statistics,trace,routes
def run(s,days):
 cfg=json.load(open('range-'+s+'.json'));a=cfg['start'];b=a+days*24000
 def read(name):return list(csv.DictReader(open(s+'-'+name+'.csv')))
 intervals=[(k,k+1) for k in range(days)]
 if days>1:intervals.append((0,days))
 land=[]
 for off in range(0,days*24000+1,24000):
  folder=s+'-stock-'+str(off)
  for owner,codec in [('cultivation','CultivationOwnerCodec'),('production-station','ProductionStationOwnerCodec')]:
   if not P(folder+'/'+owner+'-final.jsonl').is_file():sp.run(['bash','decode.sh',folder,owner,codec],check=True)
  for line in sp.check_output(['python3','land.py',folder],text=True).splitlines():
   k,n,m,g,z,d1,d3=map(int,line.split())
   land.append(dict(version=s,offset=off,town=k,cells=n,mature=m,growing=g,stage0=z,max24=d1,max72=d3))
 save(s+'-land',land)
 pop,_=index(s,0)
 c=[r for i,j in intervals for r in count(s,a,b,i,j)]
 for r in c:
  r['need']=round(sum(v['nutritionMetabolismPermille'] for v in pop.values() if r['town']==0 or v['owner']=='settlement:'+str(r['town']))*(r['end']-r['start'])/500,3)
  r['eatenPct']=round(100*r['consumed']/r['need'],1)
 save(s+'-census',c)
 save(s+'-daily',summary(s,days))
 save(s+'-stocks',[r for i in range(days+1) for r in stocks(s,str(i*24000))])
 reconcile.evaluate(s,days)
 oven.evaluate(s,days)
 sp.run(['python3','owner.py',s,str(a),str(b),str(cfg['epoch']),'0'],check=True)
 if days==3:sp.run(['python3','owner.py',s,str(a),str(b),str(cfg['epoch']),'2'],check=True)
 dates=[x for x in read('dates') if x['usable']=='1']
 bal=read('balance');overview=[]
 for h in range(13):
  row=dict(next(x for x in c if x['start']==0 and x['end']==days and x['town']==h))
  def matches(x):return h==0 or int(x['town'])==h
  z=Counter()
  for x in bal:
   if (int(x['start']),int(x['end']))!=(0,days)or not matches(x):continue
   item=x['item']
   key='logs'if item.endswith('_log')else 'boards'if item.endswith('_planks')else item
   if key not in ['logs','boards','coal','wheat','bread']:continue
   for k in ['opening','closing','EXTRACTION','PRODUCTION_INPUT','PRODUCTION_OUTPUT','FUEL','MEAL','bought','sold','boundaryCorrection','residual']:
    z[key+'_'+k]+=int(x.get(k)or 0)
  row.update(z)
  for x in read('daily'):
   if (int(x['start']),int(x['end']),int(x['town']))==(0,days,h):
    for k in ('pop','meals','eaters','zero0','low0','fed0','zero','low','fed','rose','fell'):row[k]=int(x[k])
  f=[x for x in dates if matches(x)]
  dif=[int(x['error'])for x in f if x['error']]
  row.update(forecasts=len(f),confirmed=len(dif),onTime=sum(q<=0 for q in dif),medianError=statistics.median(dif)if dif else None)
  for off in (0,days*24000):
   fields=[x for x in land if x['offset']==off and matches(x)]
   for k in ['cells','mature','growing','stage0','max72']:
    row[k+str(off)]=sum(x[k] for x in fields)
  overview.append(row)
 save(s+'-overview',overview)
 print('overview',overview[0])

def labour(suffixes=('','night')):
 for suffix in suffixes:
  sides=('before'+suffix,'after'+suffix)
  cfg=[json.load(open('range-'+s+'.json'))['start'] for s in sides]
  windows=[json.load(open(s+'-report/report.json'))['window']for s in sides]
  left=max(w['start']-t for t,w in zip(cfg,windows));right=min(w['end']-t for t,w in zip(cfg,windows))
  for s,t in zip(sides,cfg):
   trace.trace(s,t+left,t+right);routes.inspect(s,t+left,t+right)
if __name__=='__main__':
 if sys.argv[1]=='labour':labour()
 else:run(sys.argv[1],int(sys.argv[2]))
