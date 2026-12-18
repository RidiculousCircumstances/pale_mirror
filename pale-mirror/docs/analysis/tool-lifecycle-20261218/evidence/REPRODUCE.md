Offline diagnostics only; leave Minecraft OFF. Existing baseline355413 and current420471 stay unchanged.

Frozen prior evidence: /home/rd/proj/pale-mirror-work/economy-degradation-20261218/. Keep files there; scripts read them through gzip. audit.py uses retained owner states, compact wear history, stock/logistics states, flows and recomputes manufacture, per-item wear conservation and joined evidence; it has no network/world/DB writes. tool-points count includes maintenance slots; usableWearUpper is condition.remaining-1 and is not a route/admission proof.

fetch.py captures only READ ONLY PostgreSQL SELECTs; decoder Decode.java applies typed codec events after latest snapshots. History.java streams selected exact envelope WorkUsed/Maintenance records and writes compact facts. Equipment envelope inner tag offsets are recorded in fetch.py. Probe.java uses captured exact states and actual equipment/access/occupancy/deficit functions; its46wear fragment is not a replay of a full economic query.

JDK22: /home/rd/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin/{javac,java}. Existing classpath: previous evidence reader-classpath.txt. Add source pale-mirror-frontier/src/main/resources for domain catalogs. Bound Java to -Xmx512m (History256m); execute serially. Compile local diagnostic sources only, do not invoke Gradle/server.

For recomputation of raw decodes, gzip -dk only needed generated TSV inputs in this task folder, invoke Decode PREFIX CODEC: stock/ResourceStockCodec; logistics/LogisticsOwnerCodec; ashcross-items/ExactEquipmentOwnerCodec. History takes wear-maintenance-events.tsv and output wear-maintenance.jsonl. Then audit.py. Frozen JSONL outputs may likewise be decompressed locally; no game-state restore. Raw hashes listed in canonical raw-index.json.

Initial diagnostic-only compile/field-name mistakes were corrected; they are not evidence of game bugs. Full input capture of the historical repair cancellation and pending courier route decisions is absent. No A/B/game experiment or permanent game tests were run.
