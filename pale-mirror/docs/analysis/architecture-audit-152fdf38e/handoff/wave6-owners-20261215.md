# Remaining wave 6 · 15 December 2026

Baseb957267b20520241efbcbaf52cb33f990989ff56.
Resultbb3072b595c8b12d1792a5e529e17de0fe4f0b1f;verified and deployed.
User requested the whole remaining seven-card block,not another three-card pause.
Original matrix/queue152fdf38e remain baseline;decisions go toprogress.tsv.

## Outcomes

| Card / findings | Decision and useful simplification |
| --- | --- |
| BODY-01 | One private core for3stored-body receipt matches;retain3typed entry points and distinct contents obligations. |
| NAV-01 | One shared WALK Goal/ticks/lazy passages builder forfield,forest,mine;family authorization/MovementOrder revisions stay local. |
| CYCLE-02 / S1535,S1507 | Separate pure admitted crop progress from admission/tool allocation;move mining stock-loan release toexisting MiningJob beside access(),removing state→review dependency. |
| STOCK-01 / D076,D077 | Research complete,retain2short cleanup loops;no reachable missing-state exception;new helper more complex than2checks. |
| ITEM-01 / D045 | Research complete,retain4typed Pending.accepts;no suitable common typed observation contract. |
| ACK-01 / D074 | Existing operation ledger now owns known UUID find→closeOwner→forgetCheckpoint;3effects choose their own acknowledgement moment. |
| RETIRE-01 / D062,D063,D064 | Reuse existing retirement-account status mapper for4families;retain each family's exact Binding fact construction. |

## BODY / NAV

Core match preserves short-circuit identity/entity ID,actor,kind,owner,LIVE_BODY,
authority revision,epoch,residence,concrete native type,observed body andhealth.
Ambient requires onlycore. Scene checks hands only when specified. ActorBody
requires exact hands,attached storage,departure pose,pockets. Existing stored-wheat
case now explicitly distinguishes an unspecified scene hand from known-empty
actor hands,with both rejecting and accepting body images.

Movement order remains in each family. Field revision is target.generation+1 or1;
forest/mine use movementRevision. Grant/job/toolRequest guards stay beforeGoal.
Helper receives immutable endpoints/order and still reads resource stores only
inside Supplier. grant.controller==home.owner was checked before the helper,so
owner substitution is exact. Actor ID is the same MovementOrder actor. No new
business interface,owner registry or route search. HOT/COLD shareexisting goals.
Body core and navigation builder expand exactly to their originals modulo
whitespace and proven immutable aliases;wave6-source-equivalence.json.

## CYCLE-02

Package-local CultivationProductionProgress owns7pure functions: credited,
output,harvests,read,remaining,pendingOutput,pendingHarvests. They read the same
immutable owner+stock publications at their former call positions. No planning,
matching,reservation,forecast or cache inside this reader. All7bodies match
original source. ToolSupport now consumes these facts without a reverse reference
to the admission class. Four public Requests methods remain as delegates because
they have real consumers;policy/witness/admission signatures are unchanged.
Confirmed pending output is still credited once;pending cell output/harvests
remain separate from completed output/actions and actual wear. No quota union.

Mining graph was separately traced: opportunity references immutable extraction
proposal/state;actual reverse behavioral edge was state invalidation calling
MiningWorkReview.release for a stock loan. Its sole implementation now belongs
to existing MiningJob.releaseStock beside MiningJob.access. All callers,
including PersistentExtraction,OwnedMiningWork and MiningClearingTest migrated.
No duplicate old wrapper. Existing request→access→RESOURCE_RELEASE generation
calculation is unchanged. Current28installed addons including Visuals/nestedJAR
scan have zero MiningWorkReview FQCN references;known source consumers checked.
Receipt wave6-mining-external-proof.json. No public codec/schema change.

## STOCK-01: retain

Both loops read current owner job,check stock acceptance or dropped/mismatched
job request,then optionally cargo.rejected,completeCold,iterator.remove inthat
order. All caller paths guard resource publication presence. ResourceHandle view
is private,monotonically published and never reset to null;the missing-state
exception premise was not reproduced/reachable in current paths. Presence does
not mean every old request remains accepted forever;do not merge multiple reads
into one snapshot merely as a textual cleanup. No changed read/receipt semantics.

Both loops are short;typed job maps and owner-specific cleanup stay at owners.
A new helper/decision wrapper for two boolean checks would add more plumbing than
it removes. retireColdTools remains separate. No new registry or callback layer.
Existing ResourceStockColdRecovery/Forestry/AbandonedMining tests cover changed
neighboring code;unchanged research does not need another game experiment.

## ITEM-01: retain

All4Pending.accepts require exact concrete request identity first. First answer
and exact repeat are allowed. A prior AMBIGUOUS may be refined only with matching
operation,nativeTicket,nativeFingerprint. A resolved different answer or one-field
stamp difference is rejected. Common ExactEquipmentChange only exposes target
andoperation,not outcome/ticket/fingerprint. Consolidation would need a new
interface/container,multiargument helper,Object or reflection solely for this
short rule;none justified. Four record types and family closure/retirement/
creative-discard semantics remain distinct and unchanged. No test rewrite.

## ACK / RETIRE

Ledger acknowledgeOwner does not invent unknown tickets and preserves closure
before checkpoint removal. Existing checkpoint scenario now tests unknown UUID,
foreign-ticket isolation,repeated acknowledgement and restoration after
closeOwner but beforeforgetCheckpoint. Existing conditional-child closure guards
still apply;effects choose when to call the protocol.

Retirement mapping: UNKNOWN_AFTER_RESTART→RETAIN_AMBIGUOUS_RECOVERY;others→
REJECT_STALE_ONCE. One existing implementation now serves all callers.
Family facts remain:

| Family | Carrier/lease | Commitment |
| --- | --- | --- |
| Infrastructure | exact cause/engineering/project role | none orSOURCE_ITEM/EQUIPMENT |
| Strategy | exact decontamination task/cause | verified reagent |
| Population | CheckedNone | exact medical supply/provision allocation |
| Resource preparation | exact preparation job | CheckedNone |
| Harvest lineage | retained worker | retained depot account |
| Active harvest | exact job worker,plus5relations | depot account |

Other families' relations stay CheckedNone. Harvest CONFIRMED continuation still
binds exact coldProgress(job).id(). No verifyReduced/epoch/tombstone/unknown-intent
or NO_PHYSICAL_INPUT guard changed. No second registry or duplicate effect.

## Checks and corrective fixture

153distinct cases PASS,2configured journal cases SKIP,155selected total.
Neo first64PASS/2SKIP:stored-body,independentbody,route,ledger/checkpoint,
cultivation/forestry continuation,staffing. Frontier89PASS:hierarchical routes,
mining tool/source/clearing/abandoned return,cold stock recovery,physical intent
composition/architecture,and10shared architecture checks. Final selective
composition12+stored-body10 reused for the fixture/assertion updates;not added to
unique count. Sources compile main/test/pilot;no full-suite claim.

First compile caught unqualified mining release calls and lambda variable
shadowing after extraction;fixed before behavioral checks. One existing test
failed before reaching its intended negative assertion: unfair owner-share
fixture declared all supported harvest-owner kinds but only one role schema.
Reproduced same IllegalArgumentException with all5RETIRE source files restored
to base;WIP restored in finally. Fixture now obtains exact complete schema set
from its existing test declaration helper while retaining257/256unfair share and
assertThrows. Safety contract is unchanged,not weakened. Case passes afterwards.
Baseline and corrections retained inwave6-retire-baseline.log/result.json,
wave6-frontier-first-results.json,wave6-final-cases.log.

Verification receipts in implementation ignored build/architecture-audit/:
wave6-{neoforge,frontier,final-cases}.log,wave6-verification.json,
wave6-source-equivalence.json,wave6-equivalence.py. Read-only independent reviewer
found no blockers;all edits/checks bymain. Graph stale/partial;current source,
exact Serena symbols and checked references authoritative. No changed nativekernel
or freshRust claim. GEO-02 projection discrepancy/general sizeguardrails remain.
No performance/native physical-gameplay/formalproduct acceptance claim.

Server stopped normally before all heavy work;no OOM this series. Worker1,
22GiBhostavailable,154GiBdiskfree before staging. Prior globalhostOOM remains
OPS-01;clean test completion is not its root-cause resolution. No task-owned
clients/captures. No SSH/push/config/schema/reset. 23files138added/135deleted;mainJava−10,testJava+13,total+3. One package-local
progress fact reader added,no class/file deletion. The gain is fewer duplicate
protocol/policy implementations and fewer behavioral dependency cycles.
JAR/verifyPackagedJar PASS from clean source. Pack183-file preflight,publish,
checksum-pinned install PASS;Visuals and nativekernel unchanged.
InstalledSHA25612b09b5f99f82d2c9971ea59f8462cca4a7a89d707269c7116a0df531bd17edf.
SHA5123935f685492220414a48b3e141bc48112dc9e7a231732550bbd4d3ef4d24a3f054fce23f573533b4e1c362e2362e8b8aab3c6efd1fd564c00bbfb2e646e50af6.
Compatibleclean resume fromolda7fb7124...,same world/database,no rollback.
FreshdeployverifyPASS notBefore1797350990,port25565,
far-frontier-v3-live.service MainPID2244163,actualJava2244188.
Processa12d42b9-fd85-4735-baaa-13f7f8875898,
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1.
At6298REGISTERED,recovered330/failed0/conflicted0,security12recovered/failed0.
Runtime/home/rd/far-frontier-server,worldnatural-causal-handoff-seed140-20261214,
DBpm_main_causal_handoff_20261214. Evidence wave6-{package,preflight,publish,
install,deployment-verify}.log,wave6-live-status.json,wave6-final-receipt.json,
wave6-diff-metrics.json. Hostavailable11GiBafterstartup;globalhostcapacity remains
unresolved OPS-01. No task-owned tests/client/display/capture remains. Source and
pack trackedclean;unrelated governance WIP/original untracked audit and pack
.f0v-baseline preserved. No SSH/push/runtime config/schema modification.
