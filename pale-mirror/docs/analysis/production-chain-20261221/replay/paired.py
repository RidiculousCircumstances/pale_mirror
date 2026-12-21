import re,statistics
for f in ['paired-base.log','paired-candidate.log']:
 a=[(float(x),float(y))for x,y in re.findall('CPU ms=([.0-9]+) firstCompletedPositivePhaseMs=([.0-9]+)',open(f).read())]
 for i in range(0,len(a),9):
  print(f,i,*[round(statistics.median(c),2)for c in zip(*a[i+1:i+9])])
for f in ['weight-base.log','weight-candidate.log','weight-final.log']:
 a=[(float(x),float(y),float(z)/1e6,float(t)/1e6)for x,y,z,t in re.findall('CPU ms=([.0-9]+) firstCompletedPositivePhaseMs=([.0-9]+) bytes=(\\d+) firstBytes=(\\d+)',open(f).read())]
 for i in range(0,len(a),6):
  print(f,i,*[round(statistics.median(c),2)for c in zip(*a[i+1:i+6])])
