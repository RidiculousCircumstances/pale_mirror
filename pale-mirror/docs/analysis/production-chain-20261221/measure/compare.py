from daily import *
import statistics
R=('before','after')
def read(s,k):
 return list(csv.DictReader(open(s+'-'+k+'.csv')))
def value(row,k):
 return float(row.get(k)or 0)
def supply():
 overview={s:read(s,'overview')for s in R}
 def compare(h,k):
  return '→'.join(next(x[k]for x in overview[s]if int(x['town'])==h)or '—'for s in R)
 def md(name,head,keys):
  with open(name+'.md','w')as f:
   print('| № | '+' | '.join(head)+' |',file=f)
   print('|---|'+'---:|'*len(keys),file=f)
   for h in range(13):
    print('| '+(str(h)if h else 'Регион')+' | '+' | '.join(compare(h,k)for k in keys)+' |',file=f)
 md('food',['Потребность','Пшеница','Испекли','Съели','Едоки','Сыты вначале','Сыты в конце','Ноль в конце'],['need','wheat','baked','consumed','eaters','fed0','fed','zero'])
 md('land',['Клетки','Зрелые вначале','Предел 72 тыс.','Зрелые в конце','Зерно на старте','Зерно в конце','Порог вверх','Вниз'],['cells0','mature0','max720','mature72000','wheat_opening','wheat_closing','rose','fell'])
 md('wood',['Брёвна добыты','Распил и изделия','Брёвна сожжены','Доски выпущены','Доски в рецептах','Доски сожжены','Уголь сожжён'],['logs_EXTRACTION','logs_PRODUCTION_INPUT','logs_FUEL','boards_PRODUCTION_OUTPUT','boards_PRODUCTION_INPUT','boards_FUEL','coal_FUEL'])
 for s in R:
  print(s,overview[s][0])
  for suffix in ('','night'):
   time=read(s+suffix,'time')[0]
   print(s+suffix,[(k,time.get(k,'0')) for k in ('lo','hi','economicTicks','avgJobs','FIELD_HARVEST','FORESTRY','PRODUCTION','COURIER','EXTRACTION','MEAL','NO_CURRENT_GRANT','UNKNOWN','fieldPeak','planted','harvested','plansWithCost','cpuMedian')])
  fire=read(s,'fire')
  print('fire',[(k,int(sum(value(x,k)for x in fire)))for k in ['openingFire','lit','lights','elapsed','closingFire','burnItems','nominal','missingSeq','netFire']])
  for h in ('4','10','12'):
   ovens=[r for r in read(s,'oven')if r['town']==h];a=[value(r,'sinceOrder')for r in ovens if r['sinceOrder']];b=[value(r,'sinceClear')for r in ovens if r['sinceClear']]
   print(h,'oven',len(ovens),len(a),statistics.median(a)if a else None,len(b),statistics.median(b)if b else None)
  pairs=read(s,'returns')
  for h in (0,4,9):
   q=[x for x in pairs if not h or int(x['town'])==h]
   z=[x for x in q if not int(x['used'])]
   print(h,'pairs',len(q),len(z),sum(int(x['confirmedCells'])>0 for x in z))
if __name__=='__main__':supply()
