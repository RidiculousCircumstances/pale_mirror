import csv,statistics as st
rows=list(csv.DictReader(open('audit.csv')))
for part in ['mid','day']:
 for start,end in [(10,19),(20,29),(30,30)]:
  for town in ['Ashcross','Hearthvale','Clearwater']:
   ss=[x for x in rows if x['part']==part and start<=int(x['day'])<=end and x['town']==town]
   if not ss:continue
   print(part,start,town,*[round(st.mean(float(x[k]) for x in ss),1) for k in 'harvest delivered used bread eaten mainHeat eastHeat hungry zero empty emptyWithWheat freeW freePlanks'.split()])
for town in ['Ashcross','Hearthvale','Clearwater']:
 print(town)
 for x in rows:
  if x['part']=='day' and x['town']==town and int(x['day'])>=20:
   print(*[x[k] for k in 'day harvest delivered used bread main east mainHeat eastHeat freePlanks'.split()])
