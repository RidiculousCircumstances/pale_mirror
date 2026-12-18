import pathlib,subprocess,hashlib
p=pathlib.Path(__file__).parent;w='0203ae44-2db0-4025-bb6e-ed3ca6dfe92a'
def query(q,name):
 r=subprocess.run(['docker','exec','pm-persistent-owner-combined-20261112','psql','-X','-q','-U','probe','-d','pm_economy_observation_20261216','-At','-F','\t','-c','BEGIN READ ONLY; '+q+'; COMMIT;'],capture_output=True,text=True,check=True);(p/name).write_text(r.stdout);print(name,len(r.stdout))
pids=[f"fungible-stock-{w}|"+hashlib.sha256(('frontier:graybox\0settlement:'+str(i)).encode()).hexdigest() for i in [1,4,5,8]]
cond='persistence_id IN ('+','.join("'"+x+"'" for x in pids)+')'
query(f"SELECT persistence_id,seq_nr,write_timestamp,encode(snapshot,'hex') FROM (SELECT DISTINCT ON(persistence_id) * FROM snapshot WHERE {cond} ORDER BY persistence_id,seq_nr DESC) s ORDER BY persistence_id",'stock-snapshots.tsv')
query(f"SELECT e.persistence_id,e.seq_nr,e.db_timestamp,encode(e.event_payload,'hex') FROM event_journal e WHERE {cond} AND e.seq_nr>coalesce((SELECT max(s.seq_nr) FROM snapshot s WHERE s.persistence_id=e.persistence_id),0) AND length(e.event_payload)>0 ORDER BY persistence_id,seq_nr",'stock-events.tsv')
# Typed equipment envelope: format6, Changed2, length4, inner format, inner tag.
query(f"SELECT persistence_id,seq_nr,db_timestamp,encode(event_payload,'hex') FROM event_journal WHERE persistence_id LIKE 'exact-equipment-{w}|%' AND length(event_payload)>7 AND get_byte(event_payload,1)=2 AND get_byte(event_payload,7) IN (34,35,36,37) ORDER BY persistence_id,seq_nr",'wear-maintenance-events.tsv')
# All retained history of the three priority items; old journal prefixes may be pruned.
ids=['lot:station-station-structure-5-forge-'+s for s in ['39','613','1337']]
pids=[f'exact-equipment-{w}|'+hashlib.sha256(('frontier:graybox\0'+s).encode()).hexdigest() for s in ids]
cond='persistence_id IN ('+','.join("'"+x+"'" for x in pids)+')'
query(f"SELECT persistence_id,seq_nr,db_timestamp,encode(event_payload,'hex') FROM event_journal WHERE {cond} AND length(event_payload)>0 ORDER BY persistence_id,seq_nr",'ashcross-items-events.tsv')
