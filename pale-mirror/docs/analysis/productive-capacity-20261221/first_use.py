from daily import *
def run(s):
 paths=[P('logs-before1/exact-equipment-decoded.jsonl')] if s=='before' else []
 paths+=sorted(P('.').glob(s+'-[0-9]*/exact-equipment-decoded.jsonl'))
 if s=='warm':paths=[P('warm/exact-equipment-decoded.jsonl')]
 out={};seen=set()
 for path in paths:
  for x in data(path):
   if (x['pid'],x['seq'])in seen:continue
   seen.add((x['pid'],x['seq']));v=x['value']
   if v['_type']=='Initialized':
    t=v['initial']['lastItem'];k=t['id']['value']
    if not t['itemKind'].endswith('_hoe'):continue
    op=v['source']['operation']
    assert k not in out and op['outputId']['value']==k and op['transformed']
    out[k]=dict(version=s,town=int(t['economicOwnerId']['value'].split(':')[1]),item=k,recipe=op['recipeId']['value'],manufacture=op['id']['value']['value'],completedTick=op['progress']['evaluatedAtTick'],registeredAt=x['time'],wear=0)
   else:
    q=v['change']
    if q['_type']=='WorkUsed':
     k=q['use']['before']['id']['value']
     if k in out:
      rec=out[k];ex=q['effect']['activity']['execution']
      rec.setdefault('firstWork',ex['activityOwnerId']['value']);rec.setdefault('firstWorker',ex['actorId']['value']);rec.setdefault('usedAt',x['time']);rec['wear']+=q['use']['wear']
    if q['_type']=='Closed'and q['applied']:
     request=q['request'];src=request.get('source',{});k=src.get('item',{}).get('id',{}).get('value')
     if k in out and src['direction']=='PLACE':
      out[k].setdefault('firstPlacement',x['time'])
     if k in out and src['direction']=='TAKE' and request['activity']['execution']['activityKind']=='FIELD_HARVEST':
      out[k].setdefault('firstFieldTake',request['activity']['execution']['activityOwnerId']['value'])
     if k in out and src['direction']=='TAKE':
      out[k].setdefault('firstTake',request['activity']['execution']['activityOwnerId']['value'])
 print(s,len(out),sum(x['wear']>0 for x in out.values()),sum(x['wear'] for x in out.values()))
 return list(out.values())
if __name__=='__main__':save('first-use',[r for s in sys.argv[1:]for r in run(s)])
