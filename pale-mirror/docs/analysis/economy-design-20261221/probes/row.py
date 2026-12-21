import re,sys,pathlib
p=pathlib.Path(sys.argv[1]);s=p.read_text()
v=re.search(r'work=(\d+) queries=\d+ early=(\d+) essential=(\d+) cap=(\d+)',s).groups()
def fuel(k):return sum(int(n)for l in s.splitlines() if l.startswith('pale_mirror:bread@') for n in re.findall('_'+k+'=(\\d+)',l))
print(*p.stem.split('-'),*v,sum(int(l.split()[1])for l in s.splitlines()if l.startswith('field-capacity:')),fuel('log'),fuel('planks'),sep=',')
