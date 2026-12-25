import collections as c,re,json,sys
ids=c.defaultdict(set);n=c.Counter();group=c.Counter();recovered=set()
for l in open(sys.argv[1]):
 if not l.startswith('[15Dec2026 ') or l[11:13]>='10':continue
 if 'PMV3_OWNED_STOCK_OBSERVATION_' not in l:continue
 m=re.search(r'account=SubjectId\[value=([^\]]+)\]',l)
 if not m:continue
 a=m[1]
 if 'RECOVERED' in l:recovered.add(a);continue
 if 'reason=' not in l:continue
 r=l.split('reason=')[1].strip();ids[r].add(a);n[r]+=1
 if r=='BODY_UNAVAILABLE':group[next((x for x in ['custody:courier-','field-work','mining-work','forest-work'] if a.startswith(x)),'other')]+=1
assert n
print(json.dumps(dict(window='2026-12-15 00:00 to 10:00 exclusive +05',wait=n,unique={r:len(s) for r,s in ids.items()},same_id_recovered={r:len(s&recovered) for r,s in ids.items()},body_categories=group),indent=2))
