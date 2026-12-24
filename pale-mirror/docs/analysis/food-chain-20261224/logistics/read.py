import subprocess as sp, pathlib as pl,hashlib,json,sys,collections
def rows(archive):
 with archive.open('rb') as handle:
  job=sp.Popen(['docker','exec','-i','pm-persistent-owner-combined-20261112','nice','-n','15','pg_restore','--data-only','--file','-'],stdin=handle,stdout=sp.PIPE)
  current=None
  for line in job.stdout:
   if line.startswith(b'COPY public.'):
    current=line[12:].split(b' ')[0]
   elif line.startswith(b'\\.'):current=None
   elif current in [b'event_journal',b'snapshot']:
    row=line.rstrip(b'\n').split(b'\t')
    if len(row)>=8:
     yield current,row
  assert job.wait()==0
for title in sys.argv[1:]:
 root=pl.Path('/home/rd/proj/pale-mirror-work/production-continuity-20261223/three/checkpoints')/('f11-recovery-'+title+'-terminal')
 path=root/'postgres.dump'
 with path.open('rb') as f: assert hashlib.file_digest(f,'sha256').hexdigest()==json.load(open(root/'manifest.json'))['postgres']['sha256']
 c=collections.Counter()
 with open(title+'.tsv','w') as out:
  for source,r in rows(path):
   kind=r[1].rsplit(b'-',5)[0].decode()
   c[kind]+=1
   if len(r[7])>3 and (kind=="logistics" or kind=="resident-body" and b"work:courier" in __import__("zlib").decompress(bytes.fromhex(r[7][3:].decode()))):
    print(kind,source.decode(),r[2].decode(),r[3].decode(),r[7][3:].decode(),sep='\t',file=out)
 print(c)
