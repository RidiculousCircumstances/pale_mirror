import re,statistics
for k in ('final','renewal'):
 for source in ('frozen','geo','zero'):
  values=[(float(x),float(y))for x,y in re.findall('CPU ms=([.0-9]+) firstCompletedPositivePhaseMs=([.0-9]+)',open(k+'-'+source+'.log').read())][1:]
  print(k,source,len(values),[round(f(z),2)for z in zip(*values)for f in (min,statistics.median,max)])
