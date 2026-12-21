from daily import *
def rows(s,k):
 return [{key:int(a)if a and a.isdigit()else a or 0 for key,a in r.items()} for r in csv.DictReader(open(s+'-'+k+'.csv'))]
def compare():
 d={};o={};stocks={};c={}
 for s in ['before','after']:
  c[s]={int(r['town']):r for r in csv.DictReader(open('census.csv'))if r['version']==s and r['start']=='0' and r['end']=='3'}
 for s in ['before','after']:
  d[s]={r['town']:r for r in rows(s,'daily') if r['start']==0 and r['end']==3}
  o[s]={r['town']:r for r in rows(s,'owner0')}
  stocks[s]={r['town']:r for r in rows(s,'stocks') if r['offset']==72000}
  assert len(d[s])==len(o[s])==len(stocks[s])==13
  assert all(d[s][h]['meals']==o[s][h]['meals']for h in range(13))
 for group in [[(c,'wheat'),(c,'baked'),(c,'consumed'),(d,'meals'),(d,'eaters'),(d,'zero'),(d,'fed')],[(stocks,'aboveReserve'),(stocks,'held'),(stocks,'storedWithoutReservation'),(o,'usedWear'),(o,'toolsUsed'),(o,'manufactures'),(stocks,'wheat')]]:
  for h in [0,*range(1,13)]:
   print('|',h,'|',' | '.join(str(r['before'][h].get(k,0))+' → '+str(r['after'][h].get(k,0))for r,k in group),'|')
  print()
if __name__=='__main__':compare()
