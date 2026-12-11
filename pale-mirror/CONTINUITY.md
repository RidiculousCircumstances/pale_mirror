# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Current assignment/result — 2026-12-11 03:35 UTC

User requested comprehensive read-only scan/map of current economic obstacles,
not implementation. Completed mapping source + 12 town graphs/trade diagnostics,
5 exact game-day flows, field/tool diagnostics and one60s COLD trace.
Canonical result: docs/analysis/economy-obstacle-map-20261211.md (E01–E10,
evidence/unknowns/owner boundaries/next discriminators/acceptance/order).
User clarified priority after the map: first prove reliable repeatable local
production without technical stalls; trade is a subsequent stage, not an
independent primary explanation or a substitute for fixing local execution.
Map updated accordingly. Local reliability does not require every settlement
to be self-sufficient; distinguish real work/travel/growth time from lost
continuations and unexplained delays. No implementation authorized by this
clarification alone; current delivery is the corrected map and priorities.
Broader autonomous food/trade goal remains unproved and original goal paused.
No code/stock/roles/world/time-rate changes, reset, build, deployment or push.
Source clean2a5c70e1fa524c6fe4280c971ae156ad2fe68e11; packtrackedclean;
existing packuntracked.f0v-baseline preserved. Governance docs committed separately.
No capture/observer/client/accelerator remains running. Authorized read-only
reviewer /root/db_retention_review checked the final map: no material contradiction;
E02 clarified that a costly search is proven, excess exploration is not yet proven.

Fresh census4320448:225/330hungry,1763wheat/1bread/0coal/6rawiron/0ingots.
End4335172:230hungry. Twelve graphs4320581..4320650, independent publications,
not atomic. At dawn36ovens0operations/35emptyFUEL is a SNAPSHOT, not idle fraction.
5 exact24000tick windows4200448..4320448:
harvest1156/949/988/1203/1111, bread319/370/493/393/340,
meal310/381/483/379/364. Mean1081.4grain/383bread vsneed~667bread/day.
5745wheat consumed vs5407harvested =>338stock drawdown. No gaps in exactwindow.
Field diagnostics4333746..4335202:10826cells,2726growing/3389mature/4711bare,
INCLUDINGcotton; bycrop separate graph. Do not call everymaturecellwheat or
infer permanentidle from end-of-workday jobs. Tool list often truncated:
positive counts lowerbounds, listed0 not absence. Actual5daycapitalflows:
45wooden+5stonehoes/7woodaxes,24coal,657logs,1564planks,8thread/2cloth/4bandages;
no ironextraction/ingots/pickaxes recorded. Not automatic globaldeadlock proof.

P0 confirmed: Stonefield2-13/19/7 TO_RETURN_TOOL for~3.93m ticks (>163days).
All3 realhoes in actorcustody/reserved/usableWear51/50/51; receiverREADY,
bodySequence unchanged across fulltrace. RouteUNKNOWN_GEOMETRY/
LOCAL_PLACE_EXACT_SCOPE_EXHAUSTED/actualmissing(-8202,66,4506), notNO_PATH.
Awaitable readnotdelivered is NOT proof lostfinalresult. Needproducerofmissing
geometry and recovery/alternative return. Separate2-12 DRAIN>101days, immutable
body; nexttreegateNO_TIMBER_DEMAND8/READY1 does not prove returnblockedbydemand.
Needdomaincargo/tool/grant predicates before fixing.
Navigation8-12 goal82XZblocks:14.7mwork/2527regions/SECTOR_CONNECTIVITY_IN_PROGRESS;
9-1 goal348XZblocks:19.1mwork/1338regions. restarts0; hostturns notticks/seconds.
ABSENT oldversion withretainedcalculation isnotorphan. Queues~1.8slifetimemean,
13.8smax,4workers; do not attribute multi-daystalls solely toqueues/threadcount.

Important NEWsource-proven observationbugE10: logistics PREPARING/PICKUP_READY
10times/min withrequests0 is RETIREDobserved cursor. currentNeeds removes tasks,
retire() doesn'tclearobserved, observation() repeatsit. Not live57sdeliveryhang.
ActorinputEquipment* withoutguardappointment is guardrecruitmentseed, notdomain
tool. CONNECTED graph is registration, notthroughput. productioninputsReady is
notphysicalheat/input/staffing. AtRedwillow no courierrequests/stationorders in
initialgraph despitebreadrequest; boundaryupstreamofactualshipment. Need
acceptedprocess->allocation->supply->request->ports->staffing->bread map.
LOCAL_RENEWAL cancels acceptedoldDOMESTICtail; riskofstarvation notproven,
othercurrentcompletedplans exist. Trade bids/options notsales; noactivemissions
incensus, historicalpaidturnover exists. ClinicalNO_PATIENT normalidle.

Proof build/economy-map-20261211 (~31MiB) incl fulltrace f9803c80-b050-45b8-9cad-
8b0c3ba643ab/stall:1725events,0sequencegap/JFRloss/producererror/truncation,
03:22:56..03:23:57UTC20TPS. All observers ended.
Toolindex current2a5/Java usable/7nonJava partial/0unusable, Serena bound tosource;
manual read thisturn. Current source authoritative. Free151GiB, noheavybuild;
rawproofcap64GiB/freefloor64GiB. Last substantive progress03:28UTC; material
report03:35UTC. Next authorized work requires following user instruction;
current task concludes with reviewed map, not codefix.

## Retained comparison and delivered work

Previous regression map docs/analysis/economy-regression-20261211.md/proof
build/economy-regression-20261211 retains oldf43c3809e natural-regional-freight-
seed140-20261202/40TPS. REALproductiveperiodmean75/min62hungry+4missions.
Fourdaybread845/726/393/321, hungry84/81/129/178 SAMEbuild; notjustbootstrap
eating, but not sustained60–80. No singlebadcommit proved. Same330population/
12coords/r43declaredspeed/rations. FieldAgronomy58c4 unsuitableclimate fallback
removed; currentaffectedcellcount unknown. No pairedrestoredstateABclaim.

Installed delivered d14b04b50+2a5c70e1f warehouse loan/continuation fix remains;
docs/analysis/forestry-stock-handoffs-20261210.md retains exact12loghandoff10ticks/
0.183098s, notregionalbalance. Previousad3f214e5 forestryforecast continuation,
bf4de bakeryINPUTfilter, miningcontinuation documented in linked maps.
No need rerun already sound local evidence as reassurance.
Alwayssorteventsbyat; old54scourierclaim was file-ordererror, corrected.
Admin contracts projection hardcodedempty; inspect actualmissions/payment.
view.gaps global100tail, not selectedwindow; SQLiteflows independent ofsamples.

## Runtime

/home/rd/far-frontier-server; user far-frontier-v3-live.service;
25565/admin192.168.0.103:8093/artifact8092. Worldnatural-joint-food-seed140-20261208,
DBpm_main_joint_food_20261208, PGcontainerpm-persistent-owner-combined-20261112,
userprobe. Namespace7248c987-6f98-4b2e-9dd4-b6070124a6ed,
process58b90b36-f9d3-42ac-99bd-e7e9e7af7e34 REGISTERED330/recovered330/failed0.
Installed SHA256 ce9c1e7eb074467756e33d78fb995261ffd1dd21a505e310a16922fa1d41a9d4.
Java22/RustABI6/GenZGC12GiBheap/hard20GiB/highinfinity. No deploymentthisturn.
