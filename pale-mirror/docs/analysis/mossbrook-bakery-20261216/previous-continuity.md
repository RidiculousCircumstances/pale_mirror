# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Current assignment/result

User switched from completed test-cleanup handoff to docs/analysis/economy-diagnostics-12-settlements.txt; then corrected scope: latest completed game logic/build, verify/install currentJAR, prefer main server/observatory, fresh natural12world after preserving previous allowed. No gameplay/mechanic/defect/balance changes. No push. During observation user asked two RAM questions; read-only host/process/tmpfs breakdown answered. At that stage no cleanup was performed; later user explicitly authorized project-owned tmpfs cleanup (see latest result below).

Economy diagnostics COMPLETED AS PRELIMINARY:3full24000tick days plus0.144partial, target5not achieved due sustained slowdown and full6GiBheap. Report docs/analysis/economy-diagnostics-20261216/README.md;36dailyrows,12partialrows,summary/actor/field/graph/performanceCSV and reproducible analyze.py there. Source/root unchanged. Previous cleanup ledger archived report/previous-continuity.md; cleanup not resumed. Preserve unrelated protocol/material-flow WIP and frozen untracked audits, root.f0v-baseline.

## Latest task: project-owned tmpfs cleanup COMPLETE

User explicitly authorized inspect/drop only our project tmpfs artifacts. Removed 259 inactive exactpaths from /tmp, 694.01MiBallocated (mostly ORTools683MiB plusnav8MiB). Oldscratchscripts/logs/lifecyclefixtures and sourceaudit skeletons preserved onSSD before removal; no worlds/DB/economicproof/source changes. No matched active fd/map/cwd references in accessibleprocesses, no tmp bindmounts inDocker; onlyJDT JVM alive,serverinactive. Foreign/restricted processes not fullyinspectable, no blanket privileged-audit claim. /dev/shm8.6GiB untouched; largeStreamMiner/unknown dirs left. Report docs/analysis/economy-diagnostics-20261216/tmpfs-cleanup.md. Fullinventory/receipts/retainedtinyarchives /home/rd/proj/pale-mirror-work/tmpfs-cleanup-20261216/0700. Mainunlink deltaShmem−342.54MiB/SwapFree+349.80MiB; tmpfsallocatedfree+693.99MiB. No drop_caches/swapoff,other service stops,or serverstart. Last substantive update 14:19UTC: cleanup performed and verified; scoped documentation checkpoint next; no further runtime actions.

## Identity and measurement

Clean implementation HEAD bc7eeee511373e64224cca5d2227189e676b3f4b; treea99646e2ab0fa6f30bc90e7878fb8ee3a11b79ca, gameplay5c1f52f45 included. Buildpm-bc7eeee51-economy-20261216. InstalledmainSHA256b38e7c9cd4e6e36df51c5f9c72ea86109cfde5312f82c7e1bd75cbbd0108836f. Main/Visuals packages+4source guards PASS. Native module unchangedb5f8d5107→bc7; stagedbinary reused, no Rust compile claim. Pack preflight/publish/checksum installer PASS. No fullsuitegreen claim (prior cleanup retained known failures).

Main runtime /home/rd/far-frontier-server; selectedworld economy-observation-current-seed140-20261216, namespace0203ae44-2db0-4025-bb6e-ed3ca6dfe92a, DBpm_economy_observation_20261216;seed140/r43,12towns330. Processb63b997f-8c08-4bc2-bf5e-f68b173bf66c, observerSessioneda95ad1-6615-4f41-a02c-29b23540577a. Bootstrap native6309 + initialpairedcapture; ordinary --resume-clean no rollback. Pre-observation gate12:43UTC tick7882 all ownersPUBLISHED/330actorprofilesknown/currentJARSHA/process/world verified. No players/HOT/acceleration/resource grants. Existing observatory far-frontier-economy.service polls main runtime/SQLite and retained sameworld; STOPPED final.

Raw root /home/rd/proj/pale-mirror-work/economy-diagnostics-20261216/; PRIMARY current-bc7eeee51/main-observation/. All otherworlds/attempts excluded. Stock cuts7882/31918/55950/80021; nutrition7172–7363/31944–32499/56007–56937/80073–80938,330known each. Hunger=currenteffectiveSatiety<1001,empty0; storedsnapshot.hungry not used. MaterialMEAL≠nutritionconsequence; repeated home totals not summed. Owner snapshots skew11–29ticks. Imports/exports/lossesUNKNOWN due cargo coverage; sales not delivery.

Full3days70breadoutput−69MEAL=1stock; each town/day residual0. Day3:328hungry/302empty,0dead,52cumulativefoodconsequences;497wheat,299stored/198carried,210freewarehouse.11towns localbread,Stonefield0wheat/0bread,0WHEAT_FIELD cells andNO_SUITABLE_CONFIRMED_CELLS. Partialto83480:+9bread−7MEAL,stock3,wheat515; finalnutritionUNKNOWN. Firstgrain48556,firstbread52881. Dailymaintenance667estimate vsday3output61, not actualconsumption. Steadyselfsufficiency not established.

## Stop, resources and preservation

Sustained lateTPS3–7, maxtick10.155s, ZHeap6144Mused/capacity; thread sample allocationVoxelShape.toAabbs→NavigationShapes.capture. No live-set/retention root proof, not established leak/gamebug. Stopped natively13:52UTC before worsening; no gameplayfix/restart. JVM2731017 absent; far-frontier-v3-live.service inactive. All task collectors/RCON/JFR finished, no activeexec/agents. Read-only reviewer completion_review finished earlier.

Finalnative save83519, clean-stopPASS; ledgerpending1 retained, not all economic workcompleted. Official joint capture+verify economy-final-20261216 PASS in PRIMARY/checkpoints/,world469423269B,PG28809163B; worldtreeSHA256c3d660f61f8f924043be0eae05f3a89d849c848014fdfbff5044e371b3c407c3,PGSHA25615ac32e28351ac35762f5640b6697cd38e078c3e00e85b70821e14590552b071. Pointer+officialcleanmarker rebound to finalarchive. Originalops/whitelist/access keys restored, keeping currentJAR/newworld/heap2/6. Server staysSTOPPED as initially; future start needs deliberate resource assessment. Original world/DB/archives retained, none deleted.

Heap2/6GiB; cgroup12→16GiB near70954/13:38 after hostRAM freed; oldhigh/max/OOMcounters0, no serverrestart. Collector6648 intentionallyterminated143; flushedgziporiginals retained,0partialJSONbytes, recompressed validstreams; replacement63070 backfilledSQLite/skippedpriorcuts. Both collectors nowexited; no sequence/sessiongap. Later manualstop provenance separate from collector's serverinactive reason. Tail appended afterexit;696uniquesnapshots/2495flows/0sales incl pre-gatepreparation; no registeredgapsinsidewindow. Evidence manifest141selectedfiles.

Old b5f8d5107 world3b6f6706… initialepisode11:53–11:55GLOBALOOM, no full day; exactcrashworld/DB/JAR/config/1.14GBobservatorySQLite preserved raw/preserved-pre-current0700, not calledclean. Superseded currentbuild7052438a… setup two failures:8GiBsoftthrottling/watchdog then9GiBcgroupOOM (our inadequateoperationalcap), crashcopy bootstrap-attempt-2/preserved. Never combinedwithprimary.

RAM questions: PM10.8–11.6GiB incl6GiBheap/~4.7outside, PMSerena/JDT2.8GiB, separateQEMU5.5GiB, Node/editor~4.5GiB; tmpfs/devshm8.6GiB+/tmp4.4GiB includes oldtestenvs/ORToolscopies, partlyswapped. Swap8GiBfullhistorical, si/so0 sampled; no primaryhost/cgroupOOM. AfterstopMemAvailable~24GiB. Shared/kcache totals overlap processRSS; exact breakdown report/memory-breakdown.md. No sharedtoolservices stopped. Diskfree82GiB, raw<64GiBcap.

## Delivery

Governance preparation checkpointadce996c0; finalreport/ledger ready in scoped documentation checkpoint. No push. Skills test-server-ops/release-verification applied; existing source tools used, no new simulationharness. Raw capture scripts only evidence acquisition. Next: deliver report/table links and limits to user; no automatic resumed experiment, cleanup, deployment or productfix. Last substantive update14:06UTC: tables reconcile, finaljointarchive verified, RAMfreed, finishing report/commit. Doc/CSV/link/balance validation PASS; implementation clean, pack tracked clean with preexisting.f0v-baseline only. Final report ready for delivery; no remaining authorized runtime work; subsequent explicit tmpfs cleanup completed as recorded above.
