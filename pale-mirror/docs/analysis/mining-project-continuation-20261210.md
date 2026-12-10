# Mining continuation through byproduct delivery

2026-12-10. User outcome: keep the next tool-compatible cut of an economic mining
project across intermediate deposition, then observe fresh fuel reaching baking.
This increment is not a proof of stable regional food/trade balance.

## Actual chain / breaks

Worker preparation ranks required source projects and obtains a resident and an
exact tool loan. Work pays for one block; extraction owner applies depletion;
stock and equipment owners confirm output/wear. Both native acknowledgement and
COLD completion reach PersistentExtraction.acknowledged. It selected followingCut,
prepared the next unpaid Work, then either continued at the contact or DRAINed.
DRAIN already deposits actual cargo, waits for stock closure, and validates the
retained work, source, reservation, carried tool, permissions and working window
before returning to TO_FACE. It otherwise returns the tool/releases authority.

Breaks at the choice/visit boundary:

- followingCut accepted only the same carried product. Stone revealing coal
  dropped the next cut, so DRAIN returned the pick and required new admission.
- Merely allowing coal was insufficient: sameVisit tested contact equality, so
  stone and coal at the same station would try to append incompatible cargo and
  stall at resource preparation. Different/full cargo must unload even there.
- Selecting any exposed child could choose unrequested ore. Independent source
  review found the reachable fork; current raw demand must qualify the branch.

## Implemented correction

Source bb0e4077a: fix(mining): retain required cuts across byproduct delivery.

OwnedMiningWork.followingCut filters ready cells with existing neededCuts over
current stock-owner rawRequirements, then prefers compatible direct successors
of the paid cut, with distance/ID tie breaks. An unrelated ready same-output cut
remains a fallback only when required and its output fits the current batch.
No demanded branch, wrong/worn tool or unavailable source yields normal cleanup.

The pure acknowledged decision moved from the Pekko adapter to OwnedMiningWork;
the actual owner delegates to it. A carried batch needing another contact, another
product, or more capacity goes through DRAIN with the same unpaid next Work.
No-output cut or fitting same-contact batch can continue. Existing stock loan
release/deposit protocol and the same resident/tool claim remain authoritative.
No output is credited for the saved next cut. No new scheduler, peer, persistent
field, migration or second inventory was introduced. Genuine cancellation still
clears the unpaid step while retained cargo is deposited/returned normally.

## Checks and installation

Existing MiningClearingTest now follows real stone COLD effect/depletion/wear,
same-contact coal continuation, codec roundtrip, typed actor-to-container ledger
handoff, same grant/tool TO_FACE and separate new coal lot. Earlier-ID unrequested
iron, withdrawn raw demand and wrong tool reject. Existing cancellation and
independent batch-lot checks remain. First fixture run lacked an explicit
resource-container source after deposition; fixed the fixture, no production
fallback. Connected check plus NeoForge compilation PASS46s; package/verification
PASS8s. Earlier mining renewal checks passed in the affected run.

Published/installed by pack scripts from clean bb0e4077a, SHA256
30d23f0965c986829d95b36aac471d9b667727dbf30f14fa888a5bf07239a3af.
Native clean-stop paired world/database resumed without another unused manual
archive. Process2d64d79d-ba76-4e06-b630-eaaa0a320149 registered330 at2759430,
same world incarnation7248c987-6f98-4b2e-9dd4-b6070124a6ed.
Proof implementation build/mining-project-continuation-20261210/.

## Native result

Probe73085 completed on its first fuel-to-bread witness (~222s accelerated
progression), ticks2759964..2771220, COLD/0players, same330resident geographic
world.20TPS restored and trace closed normally. No stock, worker, route, tool or
completion injected. Initial bakery graph2759988 has no operation, no input/output
or fuel, burnRemaining0. Positive receipts establish:

- resident12-10 / mining-work514 / generation412 extracts coal cell15 of source7
  at2766019. Resource owner accrues exact lot
  lot:mineral-mining-work-settlement-12-514-6 (sequence5926).
- Same job deposits1coal (seq6329), retains next cell16 and resumes TO_FACE at
  2766786 (seq6536); extracts it2767558. No replacement loan/generation needed.
- Same job also extracts coal17, deposits the accumulated2coal (seq8731), retains
  stone18 needed for the next coal19, returns TO_FACE2770043 and extracts stone18
  at2770913. This is the native cargo-type-changing continuation. Stone→coal at
  the identical station is covered by the connected domain test; coal19 is queued
  at trace end, so do not claim its native completion in this capture.
- Main bakery burns exactly lot...514-6 (seq8422), yielding1600heat. Readiness at
  2769091 shows5batches with0completedwork and sufficient heat; subsequent work
  clock reaches1600000. STATION_RECIPE at2770377 (seq9747) creates5bread from15wheat.
  This is a new station operation after the initially empty oven, not injected
  bread or an unrelated historical stock count.

Curated `native-summary.json` joins deployed checksum/process, original receipt
sequences, mixedCargoContinuations (one distinct boundary), coal/fuel/bread chain,
job phases and observed journey timetables. `final-witnesses.json`/raw events,
start/final graphs and model/trade captures retain independent context.
Capture11457events,3producererrors/incomplete,0sequence gaps/0JFRloss. Use the
positive correlated receipts above; missing events do not prove global absence.
This is diagnostic functional evidence, not a formal release promotion or a
controlled throughput gain. Regional food balance/trade stability remain unproved.

## Observed time split / limits

First source input snapshot was2760188; canonical ADMITTING appears2762814.
The2626tick interval includes preparation and waits before admission. OFFERED
carries the old snapshot tick and must not be interpreted as a delayed already
ready command. Do not attribute the whole interval to search CPU.

| First-cut stage | Observed phase ticks | Timed COLD movement | Outside that timetable |
| --- | ---: | ---: | ---: |
| TO_TOOL2763042→2763425 | 383 | 220 (22edges×10) | 163 |
| TO_FACE2763550→2765693 | 2143 | 2030 (203edges×10) | 113 |
| TO_STORE2766190→2766470 | 280 | 220 (22edges×10) | 60 |
| Resume TO_FACE2766786→2767071 | 285 | 220 (22edges×10) | 65 |

First WORK spans2765693→2766019 (326ticks). Observed labour deadline2765827
allows134ticks of paid work, with192ticks after that deadline until the effect.
Other handoffs: admitting/reserving228ticks, takingtool125, preparing deposit171,
deposit→DRAIN206, DRAIN→nextTO_FACE110. These are observed phase/publication bounds,
not exact per-method CPU or all navigation wait. The journey timetable defines
actual COLD progression; time outside it can include preparation, dispatch and
owner/result delivery.60TPS functional progression does not establish20TPS latency.

The loop now progresses without the avoidable tool-return/new-admission cycle.
First-admission preparation, transition delivery and source ETA approximations
remain candidates for later timing work; do not call this all economic delays
resolved. No further game run was made merely to repeat positive receipts.
