import subprocess,pathlib
p=pathlib.Path(__file__).parent
archive=pathlib.Path('/home/rd/proj/pale-mirror-work/economy-diagnostics-20261216/current-bc7eeee51/main-observation/checkpoints/planner-refinement-before-355412-c386f6761/postgres.dump')
for table,suffix,col,ts in [('snapshot','snapshots',7,4),('event_journal','events',8,4)]:
 with archive.open('rb') as f:
  proc=subprocess.Popen(['docker','exec','-i','pm-persistent-owner-combined-20261112','pg_restore','-a','-t',table,'-f','-'],stdin=f,stdout=subprocess.PIPE,text=True)
  inside=False;latest={};events={};header=None
  for line in proc.stdout:
   if line.startswith('COPY '):header=line.strip();inside=True;print(header);continue
   if line.startswith('\\.'):inside=False;continue
   if not inside:continue
   a=line.rstrip('\n').split('\t')
   # determine columns from COPY header
   columns=header.split('(',1)[1].split(')',1)[0].split(', ');r=dict(zip(columns,a));pid=r['persistence_id']
   prefix=pid.split('-0203')[0]
   if prefix not in ['cultivation','settlement-economy']:continue
   payload=r['snapshot' if table=='snapshot' else 'event_payload']
   if not payload.startswith('\\\\x') or len(payload)<=3:continue
   row='\t'.join([pid,r['seq_nr'],r['write_timestamp' if table=='snapshot' else 'db_timestamp'],payload[3:]])+'\n'
   if table=='snapshot':
    if pid not in latest or int(r['seq_nr'])>latest[pid][0]:latest[pid]=(int(r['seq_nr']),row)
   else:events.setdefault(prefix,[]).append(row)
  assert proc.wait()==0
  if table=='snapshot':
   for prefix in ['cultivation','settlement-economy']:(p/('baseline-'+prefix+'-'+suffix+'.tsv')).write_text(''.join(row for pid,(seq,row) in latest.items() if pid.startswith(prefix+'-')))
  else:
   for prefix,rows in events.items():(p/('baseline-'+prefix+'-'+suffix+'.tsv')).write_text(''.join(sorted((r for r in rows if r.split('\t')[3].strip()),key=lambda r:(r.split('\t')[0],int(r.split('\t')[1])))))
