# Trade, stock observation and remaining quantities — 15 December 2026

DIAG-01(H10),OBS-01,ECO-04 implemented together.
Base43bb27fbbc88a670bbfccdccfd3ee16efc9d27af;
result22e4fbab0c55fbd39f23fcc81c57917475ce2ee5.
Original matrix/queue152fdf38e unchanged.

## Architectural result

FrontierV3OwnedTrade no longer renders diagnostic JSON. Its four static rendering
methods(298lines) moved into package-local FrontierV3TradeDiagnostic. Two duplicate
source headers now have one implementation, retaining source order,32request
limit and separate8job limit. Other32row bounds share the same constant.
exchangeFacts remains with trade and the renderer calls it explicitly.
No additional owner reads, forecast initiation, plan changes or canonical writes.

OBS retains the existing observation/scheduling loop and its budget. BODY_UNAVAILABLE
is now a primary reason with exact sequential detail: BODY_OWNER_UNAVAILABLE,
BODY_ENTITY_UNAVAILABLE,BODY_NOT_RECOGNIZED,ACTOR_PRESENTATION_MISSING,
BODY_BINDING_MISSING,BODY_NOT_RUNNING,COLD_AUTHORITY,SLOT_UNSUPPORTED.
Source failures similarly distinguish not ready,undeclared,physical unavailable
and unsupported custody. All predicates/short-circuit order and body lookup sites
remain where they were; no parallel observation or timer added.

One bounded Waits map replaces the old bounded labels map. Same repeated detail
is suppressed; detail changes remain visible under the old primary reason.
Successful physical observation/owner CURRENT evidence is RECOVERED; account
removal is RETIRED; capacity eviction is UNKNOWN. Eviction is never recovery.
At most one retained diagnostic ID is checked per existing channel turn against
the already-read immutable account keySet, rotating through bounded labels.
No full account scan or additional owner request. Empty stock still runs this
single-label retirement before the account-list early return.

Receipt CURRENT can itself delete an emptied account; classify from that receipt
before logging recovery. REFUSED whose receipt proves account absence is also
RETIRED. Existing refusal cache insertion/eviction/clearing remain unchanged:
CURRENT still clears refusal even for a removed account; generic diagnostic
retirement/eviction never mutate this cache. Reviewer caught this distinction;
main corrected it before commit. No scheduling/admission suppression change.

New view:
pale_mirror v3 inspect stock_observation settlement:1
Reports status,active,recovered,retired,evictedOutcomeUnknown,waitsTruncated and
up to32current account/reason/detail rows for the selected stock owner.
Counters are process-local; not persistence,history or proof of gameplay progress.

## Meaning of remaining values (ECO-04)

Existing keys and all numerical limits are unchanged. No stock debit or second
production charge was introduced. Added metadata:
- productionPlanKnown distinguishes absent economy publication/plan from the
  existing productionPlanSequence0 fallback.
- acceptedExecution.remainingOrigin=ACCEPTED_PROGRAMME_LIMITS_MINUS_CHARGES,
  remainingUnit=PROCESS_BATCHES. This derived allowance is not current field
  stock; only admitted orders charge it, once.
- sourceRequests[].remainingOutputItemsOrigin=
  PRODUCER_PROGRESS_AGAINST_SELECTED_REQUEST,remainingOutputItemsUnit=ITEMS,
  remainingOutputItemsKnown. The numeric remainingOutputItems stays absent when
  producer/stock publication is unavailable; absence is not zero.
- Existing stockPlanSequence,stockRevision,producerRevision and
  INDEPENDENT_OWNER_PUBLICATIONS identify the separate owner captures.
  For crops, sourceRequests.remaining and remainingOutputItems both read the
  same CultivationProductionRequests.remaining result in the current code.

The dictionary lives with SourceProductionView and the accepted-programme
publication, rather than a second arithmetic implementation in the renderer.
The helper header reads the same production plan once as before. A programme
allowance3 can coexist with source output remainder0: these are different facts.
No claim is made that historical capture2173 can be reconstructed.

## Verification and limits

Ignored implementation build/architecture-audit/ retains:
- diag-owned-trade-before.java: exact pre-extraction rendering source.
- diagnostic-json-probe/: temporary old-renderer comparison source and20JSON
  outputs. Ten pairs compare trade/production_model on the SAME immutable
  owner bindings:unknown,pending,0/32/33requests. Old JSON fields agree; only
  new productionPlanKnown excluded. Both renderers invoke current shared
  SourceProductionView; its additive metadata is independently tested.
  Reflection installed frozen fixture publications only in this disposable
  comparison probe. Probe source removed from test tree after the check;
  no production/test hook or permanent duplicate renderer retained.
- diagnostic-json-comparison.log:10pairs PASS through actual JSON serialization.
- diagnostics-current-results/:86existing/new selected cases,82pass/4fail.
  ResourceObservation3,TradeBudget4,LogisticsDemand18,CropDemand40of44,
  stockColdRecovery7,architecture10pass.
- diagnostics-focused-final.log:8/8pass after adding one producer-remainder
  contract case. Thus87distinct retained cases:83pass/4baseline failures.
  New coverage:0/32/33ordered/truncated JSON and unknown vs zero; producer output
  0/1/3 with stock pending/adopted and independent revisions,while programme
  remains3; bounded wait dedup,COLD-to-success,missing presentation,retirement
  including empty stock and unknown eviction. Existing recovery negatives kept.
- diagnostics-baseline-results/,diagnostics-baseline-comparison.json and
  diagnostics-baseline-failures.log:four crop failures recur after restoring
  the two affected allocation/SourceProductionView files to43bb27fbb in finally-
  protected check. Those are the only changed production files reached by these
  calculation tests; their differences are diagnostic metadata only.
  Two failure messages match exactly. Two fail at the same assertion/type but
  include different map ordering/planning detail; numerical equivalence of those
  diagnostic payloads is NOT claimed. Causes unresolved; tracked TEST-06.
- Initial new test compilation used wrong package for FiniteProductionCapacity;
  corrected to model.supply. No production failure hidden by this correction.
- diagnostics-package.log:main/test/pilot compilation,jar/verifyPackagedJar PASS.
  git diff --check PASS. No full-suite/product acceptance claim.
- Native kernel reused unchanged SHA256
  c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928;
  no fresh Rust claim.190GiBfree before packaging/delivery.
- Codebase Memory root correct but graph stale/partial; used as navigation hints,
  verified in current source and precise Serena method ranges.

Read-only reviewer /root/eco_independent_review examined the mapped slice,
retirement/receipt ordering and refusal-cache separation. It ran no tests or
mutations. Main owns final code and checks.

## Delivery

GameSHA25676122645f903bdedf3e15f3b93688d0a8350886438a23940885c2bf9ca4ea288.
SHA512afd582a0325d97bda657911222ef62961a4fd84d1e6e2a78c2cf12842119cc3622790291af5ca1a7ecb17ebbf7859a5a4b3ffcc6462320f84619c7127de1673f.
Pack preflight/publication before native RCON stop; all dimensions saved.
Checksum-pinned install,compatible clean resume from
9d668e6df57e15c664b79a65d0c6c24cafd01cb5d03387d5872737094b905cf8.
Fresh deployment verification PASS,notBefore1797343102,
MainPID1534525,Java1534568,port25565. Process83c7bd5b-7074-4282-9d7f-596008be746c;
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1, same
natural-causal-handoff-seed140-20261214 / pm_main_causal_handoff_20261214.
Fresh status at364704 REGISTERED,recovered330/failed0/conflicted0;
security12recovered/failed0. Trade status ok; production_model pending with
published plan known (a status report,not a new planning/recovery acceptance).
Both live source rows show known remaining0, producerRevision28402,
stockPlanSequence3776/stockRevision16037 and explicit producer-progress origin.
AcceptedExecution is empty in this post-restart capture; no programme receipt
is invented. stock_observation at364708:11active,5retired,0recovered/evicted,
with SOURCE_UNAVAILABLE/SOURCE_NOT_READY labels.
See diagnostics-deployment-verify.log and diagnostics-live-*.json.
An initial status command had a trailing blank and Brigadier rejected it;
the corrected exact command succeeded, with no server intervention.
Pack183index entries matched;native kernel/Visuals unchanged. Source/pack tracked
clean, pack preexisting .f0v-baseline retained. Governance protocol/material-flow
WIP and original untracked audit preserved. No SSH/push/world reset/config edit.
No task-owned client,display,capture,simulation or monitor remains.
