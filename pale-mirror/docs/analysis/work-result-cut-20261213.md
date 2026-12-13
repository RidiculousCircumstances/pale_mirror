# E2 shared source effect adoption

Mapped at52c6dd33b;implemented and delivered in ce7b02a68. Existing actual consumers:
- PersistentCultivation.readyToAdopt400–405:jobEFFECT/completed exists,
  optional output accepted by stock AND optional tool lastWork equals exactrequest.
- PersistentForestry.readyToAdopt368–372:same,required output+tool.
- PersistentExtraction.readyToAdopt366–370:same,optional output+requiredtool.
ToolChanged/StockChanged→resumeWork→queueWorkRetry→WorkRetry→source Cell/Log/BlockApplied.
Cultivation queueWorkRetry is immediate coalesced self-message,NOT a200ms nominal
labour wait;200ms timers are failure retry. Shared stock visit remains held until
effects and source adoption;it prevents another farmer overwriting sameowner
extractionreceipt before this consumer settles. Do not replace this by monotonic
sequence inference or invent a demonstrated receipt-loss bug.

Existing modelsource objects already share OwnedWorkEffect(intent,activity,actor,
source). CultivationJob.Completion optionaltool/optionaloutput,Forestry bothrequired,
Mining requiredtool/optionaloutput validate the SAME effect. This is a natural
neutral result-key boundary,not a new workflow engine.

Implemented coherent cut:
1.OwnerWorkResultDependency(OwnedWorkEffect,Optional<ExactEquipmentChange.WorkUsed>,
Optional<ResourceExtractionAccrued>) in modelownership,with parentkey from world/
sourceowner/intent and each child exact OwnerOperation key. Validate sameeffect.
Pure observe reads capturedstock/exacttool and reports eachpart required/unknown/
pending/confirmed;ready requires ALL requiredparts. No caches,queues orbusinessstate.
2.Eachdomain Completion exposes that dependency;all3realreadyToAdopt methods use
the same observation,retaining currentbusinessphase andexclusive visit. No broad
exact-equipment response interpreter or changed retry policy.
3.Graph can project that SAME dependency for current effect adoption in sourcejob,
not reconstruct readiness via separate domain rules. Captured missingpeer isUNKNOWN,
not failedwork;partkeys retain producers and exactrequests. Add parent key to
existing source-applied/resource-accrual trace facts so physical accepted effects
and source adoption correlate. No logging-driven continuation and no extraevents
unless necessary.
4.Reuse existing sourcecontinuation/native effect fixtures. Meaningful edges:
onlyonepartaccepted must not adopt;secondpeer cancomplete atunchangedstockrev;
old/completelydifferent effect cannot satisfynewwork;recovery holds samekey;
nonharvest work maynot have materialoutput. Existing tests already cover many.

Other field waits (authority/toolloan/movement/labour/selection/deposit) still need
actual owner continuation mapping. This effect-adoption cut doesnotclaim entire
fieldmigration or curethroughputbyitself. E2current48k observation supplies the next
real bottleneck while this static map prevents a broad speculative rewrite.

## Delivery and measured limit

50 focused checks and10architecture checks/package/isolated runtime passed.
Compatible native deployment recovered330/330 with no conflicts; exact receipt
`build/economy-causality-migration/e2-work-result-deployment.json` in implementation.
Graph descriptor comes from canonical source EFFECT Completion, not a second
scheduler registration. PENDING means no matching receipt in captured publication;
READY_FOR_SOURCE_ADOPTION is not Applied. Existing traces carry parentkey; exact
equipment publication lastWork is historical and must not be counted as new effect.

The retained48k observation on previous52c delivered2050wheat/772bread and consumed
788bread;248→265hungry. This cut removes duplicated adoption criteria and improves
causal joining, not a proved throughput stall. Next discriminator is actualWORK
phase accounting, not another broad recurrence run.
