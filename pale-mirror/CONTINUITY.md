Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## [P0–P2 execution](docs/analysis/degradation-20261221/execution.md) · 22 Dec 02:21 Almaty

Executor economy_00_09 active. Source 86d9beb73 clean, commits 28a0495dc mining exact scope, f95231f32 direct recovery ranking, 4c3347b34 bounded service substitution, 96ba17b00 current policy next-harvest test, 86d9beb73 preserve selected feedstock during fuel fallback. Full Frontier2418 pass/21 fails, 20 known exact, 21st flaky SurveyedTerrainGeometry reproduced on C.jar run7, unchanged geometry. Scoped Frontier775, NeoForge965 passed,7 skipped, package verify PASS. Latest D2 installed SHA b4f5bf60…, wrapper2393908 java2393933 process a7797034-4a7b-4d02-9050-18ace1133aad ready3162955, same world and joint restored PG pair3162943 SHA9f016adb…, preflight183/pack verification OK. Live observer PID2395477 session43555, /home/rd/proj/pale-mirror-work/economy-degradation-final-20261222, paired start3168000/end3288000 (~02:32). Prior D f952 two days C→D wheat3310→3154, eaten829→730; concrete fallback burned four planks intended sticks, stop last harvest3201311. Outside pair exact new stone hoe3223546, first crop3224782 same WorkUsed and resident1-31, six harvests in trace. C last3203289 and no recovery by5 days. Four frozen v6 inputs unchanged 384000, true exhausted old D packet exact replay4/4 and early17/essential49/cap9, controls CPU close. №7 local two bakeries exact fuel→bread→meal, #4 prior cargo delivered and used after order renewal, #2 known nine isolated suitable cells and concrete long provisionless trade routes; no speculative balance or generation changes. Earlier evidence /home/rd/proj/pale-mirror-work/economy-degradation-20261221. D2 at00:55: exact stone hoe2237 repaired3165892 damage130→65, same WorkUsed216 by resident1-19 and crop3169444 via exact intent, second harvest3169717. Start wear C7059→D2 7124 solely +65 in town1 (one cobble consumed before window); 330, need661.874, zero194→195. First matched phase C→D2 work43202→37174, economic75.14→69.72, grain168→138, baked0→7, meals2→12. D2 first full day C→D2 wheat2461→2449, eaten371→358, wear4598→4935, new hoes0→2, zero161→168. №1 wheat171→220, eaten45→42, wear122→138. №2 zero food; №4 eaten63→47, №7 17→16 one new hoe, №11 44→30. Fungible balances all close; missing exact wear revisions recorded. Second paired day C→D2 wheat3310→3461, eaten829→840, wear3933→4118, zero118→123. №1 293→330 wheat, eaten105→68, wear0→28, third shift already16 grain. №2 1→1, №4 121→140, №7 28→37, №11 99→100. True renewal choice3208668 replay1/1, full48 bread, artificial one root cap64 at same budget; three limited shortlist experiments still48, discarded outside source. D2 third shift №1 exhausted after 28 more grain at3222093 (C3203289); previous oak log granted to bakery before selected sticks, then retained lawful cargo and burned3220368. New actual exhausted choice17MB exact replay1/1, full32/80/9, manufacture ready1831 and 106 grain conditional. D2 third paired day C→D2 wheat4121→4407, eaten1181→1299, new hoes4→9, zero135→105, wear3435→3880. №1 wheat293→358, eaten112→133, wear0→130. №2 1→1, №4 164→190, №7 56→61, №11 163→157. Latest №2 trace3246062…3247865: closer №4 6132 edges/230450t NO_TRANSPORT, №9 pack535400t food52 available0; two grain, no import. Exact repeat chain oak plank5820→sticks5842→stone hoe3937 made3237776→WorkUsed14 crop3240738 resident1-31, +13 crops trace. Interruption18645 vs old D23471. All fungible balances close. Four paired days C→D2 grain4889→5182, eaten1456→1576 (55.0→59.53%), wear3301→3950, zero160→135, new9→15, №1 grain293→386, eaten112→143, new0→2; №2 1→1, №4 238→232, №7 70→96, №11 173→192. Exact third renewal stone hoe3958 made3253104 WorkUsed14 resident1-13 first crop3264946, 14 grain on this hoe and12 on3937 in complete day5 trace. Initial phase live CPU median C296.9/17 samples→D2 387.6/16, different decisions, fixed-input control separately. 5d end ~02:32. No push.

## [P0–P2 implementation plan](docs/analysis/degradation-20261221/plan.md) · 21 Dec 22:45 Almaty

Planning only, base 5a2ef042d. Verified the 78-row comparison and referenced tests. First step on implementation is tracing №1 repair limit through actual admission and receipt. Existing observation unchanged.

## [Three-day degradation analysis](docs/analysis/degradation-20261221/README.md) · 21 Dec 22:36 Almaty

Read-only review, ongoing five-day observation unchanged. B → C [3168000,3240000) grain 2353 → 4121, bread eaten 760 → 1181, new hoes 10 → 4. C available uses 7059 → 3435. Zero satiety 118 → 135 on day three, №1 9 → 24 with exhausted hoes and no harvest. Next isolate renewal and local supply.

## [Economy implementation](docs/analysis/economy-design-20261221/implementation.md) · 21 Dec 21:02 Almaty

Executor economy_implementation, substantive 22:25. [Plan](docs/analysis/economy-design-20261221/plan.md) stages 0–6. 37b4ac376 → e6c279a3d, 9bb5f32bc, 84804cac5, e9b4530d0, ff793838f. B12 8/24 → 12/44, 35 harvest. №2 exhausted walk 4096, zero new cells. Paired baseline verify PASS. NeoForge 965 passed, 7 skipped, packaged. Full Frontier 2410 passed, 23 failures, 22 also on base. Fixed new top-up failure 0c1ab6eaa and two baseline export failures 5a2ef042d, 40 and 55 tests passed respectively. Scoped gate 769 Frontier, 965 NeoForge passed, 7 skipped. Joint restore PASS, 5a2ef042d deploy verify OK, PID 2099143 Java 2099168 a3bb82e3-d258-4607-8a34-e569c0fb2eef. 330 residents, ready tick 3162958. First day [3168000,3192000) no gaps. B → C wheat 1006 → 2461, bread 254 → 377, meals 250 → 371, fed 46 → 83, wear above reserve B 7178→6622 C 7052→4574. №2 all 22 at zero, 3 early cotton returns. Trace work 38702 → 43202 over 1801 ticks. Paired five-day flows and census 7974, stock 11808 to 3288000 (~23:16), full Frontier 2413 passed and 20 baseline failures, final-check.log. Two days [3168000,3216000) no gaps. B → C grain 1698→3310, bread 469→832, eaten 465→829. C 107 fed, 118 zero. Remaining uses 3933 and two new hoes. Day 1 report 95a2ea502. At 3227520 meals 546→908, new hoes 8→3. Next verify supply renewal and server. Evidence /home/rd/proj/pale-mirror-work/economy-implementation-20261221.

## [Economy design evidence](docs/analysis/economy-design-20261221/README.md) · complete 21 Dec 20:32 Almaty

37b4ac376 review only. B [3168000,3288000) no gaps, five days 3783 grain, 1234 baked/eaten, 23/36 bakeries issued output, no west. №2 two cells, one bread, needs land or imports. Offline B12 identical-input continuation stuck on residual 274 despite valid Tail. Intermediate sizes raise early 8→12 and total 24→44 with 35 harvest. Fixed per-probe caps mixed. №10 after fourth withdrawal ingot held by courier with RESTOCK only. Exact cancellation triggers still require per-transition evidence. Ready to plan bounded search, repair tracing and continuity, fuel alternatives and local supply separately. No server change, all diagnostic processes exited. Evidence /home/rd/proj/pale-mirror-work/economy-design-20261221.

## [Paired chain review](docs/analysis/chain-review-20261221/README.md) · complete 21 Dec 19:03 Almaty

Joint world + PG production-chain-pair-20261221 tick 3162943 verified. A 4b2b16f14 → B 37b4ac376, [3168000,3192000) no gaps. Grain 938→1006, baked 213→254, eaten 213→250 vs need 660, zero satiety 207→189, fed 45→46 from 54→57 initially. B restored and verified pid 1842892 process ebe7979c-5cde-43af-83c3-8863556bee2c. All observers exited. /home/rd/proj/pale-mirror-work/chain-review-20261221. Recorded B12 same-budget root scheduling probes improve urgent 8→14 or 8→12 and total 24→44 with 35 harvest. Historical №10 four withdrawn preparations then fifth repaired and used. Review only, no gameplay edits. Next decision concerns bounded search and continuity of tool repairs.

## [PM-PRODUCTION-CHAIN-20261221](docs/work-orders/PM-PRODUCTION-CHAIN-20261221.md) — delivered 37b4ac376, economic benefit unconfirmed

Executor programme_replacement, 21 Dec 17:00 Almaty substantive. [Engineering report](docs/analysis/production-chain-20261221/README.md) · [Outcomes](docs/analysis/production-chain-20261221/results.md) · [Labour](docs/analysis/production-chain-20261221/labour.md). 735 Frontier and 965 NeoForge passed, 7 skipped. Pack verified wrapper 1597131 Java 1597156 process 43739ec5-01fb-49de-a55c-47cc993141a0 same r43. All observers exited, 54 tables retained. Sequential V [2859200,2931200) → 37b4ac376 [3003200,3075200), zero gaps and balanced items. Wheat 2647→2420, baked 948→821, eaten 943→821, fed above 1000 at end 62→43. Shorter median station delays versus forecast do not establish improved food availability. Different stocks, readiness and wear. №4 processed fewer logs, №10 began without working hoes and recovered in day 3. Next decision would need a common initial state. Retained evidence /home/rd/proj/pale-mirror-work/production-chain-20261221. No push.

## [Production chain audit](docs/analysis/production-chain-audit-20261221/README.md) · [Implementation plan](docs/analysis/production-chain-audit-20261221/plan.md)

21 Dec 12:33 Almaty substantive. Read-only 4b2b16f14. Frontier probes and retained night journal comparison passed. Warehouse input has no local haul delay in batch scheduling. FREE excludes forecast labour despite 36 observed night starts and completions before V. Repartitioning dispatched cells can accelerate harvest. First proposed task is linked decision evidence, then dated local haul and work calendars. No implementation, deployment or capture started.

## [PM-PRODUCTIVE-CAPACITY-20261221](docs/work-orders/PM-PRODUCTIVE-CAPACITY-20261221.md) — I–V, deployed 4b2b16f14

Executor programme_replacement. 21 Dec 12:21 Almaty substantive. [Report](docs/analysis/productive-capacity-20261221/README.md) · [Three days](docs/analysis/productive-capacity-20261221/region.md) · [Time and food](docs/analysis/productive-capacity-20261221/shift.md). I 64f33d958, II 970dcade1, III d7dbdbf02, IV c4f5e0c43 and b5188e411, V 4b2b16f14. Final 714 Frontier, 963 NeoForge passed, 7 skipped. Verified build, packaging, install and same world restart. No push, no active capture or deployment.

c93e68cc4 vs b5188e411, ticks 2571200–2643200 and 2667200–2739200. Observatory 727→2245 wheat, 226→639 bread, census 212→463 meals, 115→190 distinct eaters, 0→25 above 1000. New wheat covers 37.69% of maintenance. Real repairs verified separately after V in 7 (1346, 14 wear after release) and 9 (1139, 19 earlier cycles). Order 2167 in 10 had changed. Remaining losses include returns without wear in 2 and 12 and insufficient grain. [Early grain and bakery analysis](docs/analysis/food-after-20261221/README.md) · [Bakery and fields](docs/analysis/bakery-throughput-20261221/README.md).

## [Hoe choice and field staffing](docs/analysis/hoe-choice-20261221/README.md)

21 Dec 07:16 Almaty. Read-only c93e68cc4. Frozen Northwatch same 16 trials, replacing one finds strictly preferred 19 bread plus 3 stone hoes and iron axe. Recovery extends wear within fixed crew. Settlement 2 lacked free cells when permits were withdrawn. Settlement 7 trace ended without full choice packet. No active capture or implementation.

## [Bread and field capacity](docs/analysis/bread-chain-20261221/README.md)

21 Dec 07:06 Almaty. Read-only c93e68cc4, same process. 4531 wheat in 16.4 days covers about 13.9% of maintenance. Late inventory 17 of 433 hoes above reserve. Early trace confirms pickup refusals and separate staffing withdrawals in 2. Fuel and delivery delayed baking. Why extra hoes lose planning choices remains open. No active capture or code change.

## [PM-PROGRAMME-REPLACEMENT-20261220](docs/work-orders/PM-PROGRAMME-REPLACEMENT-20261220.md) — I–V, deployed c93e68cc4

Executor programme_replacement. 21 Dec 01:37 Almaty substantive. [Report and measured limits](docs/analysis/programme-replacement-20261221/README.md). 499eb398a provisional admission, forecast and fuel, c93e68cc4 repair manifest. Clean candidate 689 Frontier and 959 NeoForge passed, 7 skipped. All 22 wider intermediate failures reproduced on base 64c617f3b. Package and clean restart verified. No push, no capture or rollout active.

Complete 90 s traces. Withdrawals 33 → 5, same-search reissues 21 → 3, returns 8 → 0. Matched 1761 ticks, couriers 29.08 → 21.33, workshops 3.14 → 5.12, wheat 43 → 55, bread 3 → 6. End nourished 3 → 1, unchanged within each census pair. Four newly baked lots eaten after update, none crossed threshold. If resumed, follow grain to baking in 7 across a longer interval. Some reissues remain and terminal replacement can still withdraw repairs.

## Activity trace cache — deployed 64c617f3b on 20 Dec 17:24 Almaty

8192 keys per capture. NeoForge 956 passed, 7 skipped, packaged verification passed. Boundary test covers duplicate suppression and first eviction. Previous two regional traces had 4866 and 4856 keys. No new regional capture. No economy changes or push.

## [PM-EQUIPMENT-RECOVERY-20261220](docs/work-orders/PM-EQUIPMENT-RECOVERY-20261220.md) — delivered I–V

[Report, fixed inputs, costs, matched windows and one verified meal](docs/analysis/equipment-recovery-20261220/README.md) · [Contract](docs/economy-planning.md)

20 Dec 17:19 Almaty substantive. Sole executor, detached clean 200205ac5a628fecf5daac6d68c241580f25955b from 31f. I 91f055508, II 8b7626635, III 70e01335c, IV 200205ac5. Frontier 505 passed, NeoForge 955 passed, 7 skipped. Build, packaged verification, clean resume and pack verification passed. No balance, limits, pack or JVM changes. No push. No active capture or deployment.

One hoe, dated curve 18 with usable wear 10. With fuel, 3 → 6 forecast bread, 3 immediately eligible plus tool preparation. Without fuel both 3, more search work. Two 60-step attempts advance 2 → 3 on compatible input. Frozen Northwatch unchanged 19 bread, early 3, wheat 50. Warm thread CPU median 1.23 → 1.35 s.

V matched work phase 1353620 and 1377618, 1801 ticks each. Both incomplete due to cache evictions. Assigned economic concurrency 73.20 → 66.17, field 9.79 → 9.54, wheat 31 → 29, bread 9 → 10, meals between censuses 9 → 12. End nourished 9 → 2 and empty 286 → 280. No regional recovery claim. Of four towns with no remaining hoe wear at restart, 6 regained working capacity. Hoe 2167 produced 1375915, 11 harvests, bakery 38592 transformed three new wheat after the window and 6-23 consumed its bread at 1380370, satiety 0 → 500. No confirmed completed repair in sampled records. 7, 9 and 12 still had no observed recovery by the final matched census. In 7, investigate repeated preparation changes if resumed. Plan 10872 in 7 dropped order 1507 with no transformation. Cause of reselection unknown.

## [Production plan review](docs/analysis/production-recovery-20261220/plan-review.md)

Static review on 31f. Separate budget causes, conditional source quantities and safe return before implementation. No game changes.

## [Food capacity, 20 Dec 14:21 Almaty](docs/analysis/production-recovery-20261220/capacity.md)

31f unchanged. 307 wheat across nearly two shifts. Full second shift 81.8% without grant, 8.47 field shifts. Five towns at hoe reserve after work, four by night. Night census 3 nourished, 35 hungry, 292 empty. Next diagnostic question is timely parallel hoe replacement and repair. No observer or active rollout.

## Recheck 14:14 Almaty — [nutrition and jobs](docs/analysis/production-recovery-20261220/recheck-1414.md)

31f running unchanged. Census 1 nourished, 19 hungry, 310 empty. 57 meals for 40 people over ~1.29 days. Six towns show work, but Redwillow, Ashcross and Ironmeadow have no meals over that interval. No active observer.

## [PM-PRODUCTION-RECOVERY-20261220](docs/work-orders/PM-PRODUCTION-RECOVERY-20261220.md) — I and II

[Report and evidence](docs/analysis/production-recovery-20261220/README.md) ·
[Planning contract](docs/economy-planning.md)

Source 31fdfdba2c0ad60a8fb733a5bc0aa8eb03d7484a, clean detached,
from 811831813. Independent work now survives blocked food in Idle/Phases.
First viable variant uses up to half the remaining steps on a joint draft.
Only the owner can admit the result. Deferred requests rotate through strategic
reviews. Uncertain empty results retain useful work. No stage III, balance,
limit, pack or JVM changes. No push. Frontier focused 383 passed, full NeoForge
955 passed and 7 skipped. Build and packaged verification passed. Frozen
Northwatch still 19 bread, urgent 3, wheat source 50, work 384000. Median
thread CPU in five warm runs rose from 1.17 to 1.34 s.

## Running world

Leave far-frontier-v3-live.service running. Wrapper 1064655, Java 1064680,
22.0.2+9 in /home/rd/far-frontier-server, port 25565, process
e970e386-4aae-4ecf-b62c-f9bf4c059422. Installed SHA256
337915d9ec4e1da69ca7c225e3b846cbed4920b6d718bd2e94f331d756cb33e1.
Verified deploy, clean-stop, resume-clean, fresh readiness and world registration.
Ordinary frontier-v3-natural-twelve-r43, economy-observation-current-seed140-20261216,
namespace 0203ae44-2db0-4025-bb6e-ed3ca6dfe92a, PostgreSQL
pm_economy_observation_20261216 in pm-persistent-owner-combined-20261112.
Same live pair without rollback or reset. Raw evidence under
/home/rd/proj/pale-mirror-work/productive-capacity-20261221.

## Previous 31f observations and limits

Before and next-day matched shift openings, each 1801 ticks. Regional economic
workers 22 to 61, previous six 0 to 30. Separate first window after deployment
had 25 in six and confirmed 8 planks and 4 sticks. At regional end census
0 nourished, 10 hungry, 320 empty. No meals in the six across those censuses.
Over one mixed-version day 26 meals for 21 people in the other towns.
Same phase does not control for stock changes and restart. No durable nutrition
or regional causal claim. In later Hearthvale observations, iron from order 910
went to hoe 2064, used by 6-25 for wheat. This is outside the regional totals.

Two local follow-up windows in Hearthvale confirm 12 wheat within the windows,
14 across owner snapshots. Two bread receipts. Order 35620 used two new wheat
and one other, resident 6-2 consumed that lot at 1134218, satiety 0 to 500.
Order 35485 used three new wheat. Consumption of that second lot unknown.
No proof for all six or long-term stability. These observations predate the equipment assignment.

## Earlier work

[Static idle audit](docs/analysis/idle-static-20261220/README.md),
[regional impact](docs/analysis/economy-impact-20261220/README.md),
[previous search implementation](docs/analysis/production-search-20261220/README.md),
[prior live cycles](docs/analysis/production-search-live-verification-20261220/README.md),
[fresh check on 811](docs/analysis/production-search-live-verification-20261220/fresh-1210.md).
Historical handoff retained in governance commit 304b410dc.

## Retained prior diagnoses

[Northwatch full choice](docs/analysis/northwatch-choice-20261219/README.md),
[preliminary stage](docs/analysis/northwatch-choice-20261219/offline-stage.md),
[production demand](docs/analysis/production-demand-20261219/README.md),
[independent audit](docs/analysis/static-production-search-20261220/README.md),
[Labour Observatory](docs/analysis/labour-observatory-20261219/README.md),
[persistence/labour](docs/analysis/labour-observation-20261218/README.md),
[tool return](docs/analysis/tool-return-fix-20261218/README.md),
[tool lifecycle](docs/analysis/tool-lifecycle-20261218/README.md),
[harvest decline](docs/analysis/economy-degradation-20261218/README.md).
Historical3816 WHY2 remains unknown: full historicalQuery missing. Known446→2→
6wheat−2available=source4; new frozen case/fixes do not reproduce that old choice.
r43 correction: NW75bread/224wheatday,SG41/123,12oldplans unchanged; oldr35 rates
withdrawn. Originalunclean854885 pair+certified420471 archive preserved. Original
19Dec04:35:43Almaty oomd was parent user@1000 pressure56.02%>50for>20s/reclaim,
servercgroup12.2GiB/swappeak1.1GiB, not proof JavaheapOOM/leak. User explicitly
accepted progress loss for prior recovery; current standing lifecycle authority
is in AGENTS. Historical runtime/source statements inside prior reports are superseded.
