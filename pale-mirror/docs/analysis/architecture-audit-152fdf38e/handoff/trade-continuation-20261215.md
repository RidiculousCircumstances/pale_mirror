# TR-01 / TR-02 / TR-03 · 15 December 2026

Base761918646b4babfcd5a8d5ee5996d1de98fa3dbb. Result626369a8dc51120681ad02a8edb68d7865f94d3c; verified and deployed.
Original matrix/queue152fdf38e remain unchanged.

## Actual ownership and removal

OwnedTrade with no state.job calls group.prepare/offer, including one-person
expeditions. GroupTradeReview admits the selected exact lot against its
PurchaseConsent, economic purchase coverage, current participants/quotes and
current cash. GroupTradeJob owns the commerce; TransportOwner owns expedition,
provisioning and physical participants; finance and resource owners retain
exclusive custody/mutation. PersistentTrade serializes owner transitions.

The other OwnedTrade branch reads an existing state.job. Its only production
TradeReview.Input always supplied offer=empty. Therefore primary admission in
TradeReview was unreachable in runtime, yet tests still exercised it and its
obsolete indicative-price veto. Removed Input.offer, offerCurrent and the
primary-admission branch. Every real constructor consumer migrated. Existing
TradeJob, TradeOwnerState, TradeOwnerCodec and PersistentTrade transitions stay;
continuation, money/resource/seller reconciliation, interruption/resumption,
refunds, release and completion remain active. No save migration or schema edit.
PersistentTrade.Review is a live command, not an encoded journal/snapshot schema.

Public-boundary check: current source/pilot/Visuals consumers searched; known
28 installed addon hashes match original audit, and recursive class/resource
scan including nested JARs finds no TradeReview FQCN. Evidence under
implementation build/architecture-audit/tr-external-proof.json. Original audit
addon proof is preserved. No supported external caller/serialization contract
was found; hypothetical consumers do not justify retaining an unused mechanism.

## Test obligations and decision

Journey's default constructor still describes unaccepted data, so group fixtures
cannot acquire a historical job accidentally. Journey.admitted explicitly seeds
an already accepted job and round-trips it through the real owner codec without
advancing the initial simulation tick. Only the six continuation scenarios use
this entry: suspended export, refused money, full receiver/replacement,
death after title transfer, pre-pickup provisioning failure and post-pickup
reconciliation. They still run actual reviews and downstream owner changes to
completion or cancellation, not merely object construction assertions.

TradeConsentCurrency now uses GroupTradeReview with one participant, a real
transport proposal, purchase coverage and the selected exact lane consent.
Withdrawn interest, insufficient quantity, expiry, withdrawn seller and wrong
seller remain negative. Quote renewal is positive. A low indicative bid is now
positive when exact purchase consent is funded, matching the current policy;
this replaces the obsolete negative expectation. GroupTradeJourney retains
missing exact consent, inadequate economic coverage, wrong lane/lot negatives
and two-parcel connected completion/recovery. TransportPurchaseJourney retains
road provisioning purchases, financial/seller delays, failures and completion.
S1448 remains RETAIN with current connected execution evidence.

## Candidate initialization

TR-03/H06: prepareCandidates owns only the former contiguous initialization
block in the same planner. refreshPreparations stays before it, reconcile after
it, followed by pendingRouteIndex. No new queue, owner, solver or cursor.
Original bySupplyPriority ordering, monotonically increasing nextOrdinal,
nextTask/nextInspectionTask initialization, basis assignment and retryAfter
semantics retained. No route continuation or finalization logic moved.

Source expansion of prepareCandidates exactly reproduces original planner
modulo whitespace. The retained TradeReview tail from money reconciliation
onward is byte-identical. Receipt tr-source-equivalence.json in ignored build.
A temporary diagnostic exercises empty initial market, retry boundary, queue
identity/ordinal across repeated turns, sequence invalidation and quote expiry;
its source/evidence are retained under build, not as a permanent private-helper
test. Existing startup/crew behavior tests remain permanent.

## Verification and delivery

Baseline36 checks PASS before source changes. Candidate37 checks PASS including
27 trading scenarios and10 architecture cases; one added consent-policy case.
Startup3 and DeferredTradeCrew15 also PASS, total55 distinct checks.
The temporary startup diagnostic passed all branches and was removed from source;
final compileTestJava recompiled the unchanged permanent startup tests. Main,
test/pilot, JAR and verifyPackagedJar PASS. Receipts under implementation
build/architecture-audit/tr-{baseline,frontier,neoforge,package}.log,
tr-baseline-results.json,tr-frontier-results.json,tr-verification.json.
No assertion failure or hidden regression this series.

Seven files104added/58deleted,net+46; production net−15,tests net+61.
No file/class deletion. One dead public predicate,one unused input field and one
unreachable admission branch removed; one retained candidate-initialization block
separated without duplicating state. Added test setup is the real current
one-person transport/consent fixture, not a production compatibility layer.

Preflight183-file index,clean detached source,publication and pinned installation
PASS. Installed SHA2567c51ed29c33f098d2951a638074764183fbc37655bae62a3e75190adf6f91f04.
SHA512d9c682175af0b1574a176568644c912ccf4f9d690a335b40313f3cb4c7ecd2d4e009baefce12d21b8a4079c1db674f46f694138030fe6c1a23d59e676f29fce4.
No reset/rollback: explicit clean compatible resume from old36a709793... .
Visuals and native kernel unchanged.165GiBfree before staging;23GiBhostavailable
with server stopped before launch. Fresh deployment verification PASS,notBefore1797348294,port25565,
far-frontier-v3-live.service MainPID1971424,actualJava1971450.
Process7e5eb8d2-e9f1-4191-9719-9f979c55fe95;
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1.
At51807 fresh REGISTERED,recovered330/failed0/conflicted0,
security12recovered/failed0. Runtime /home/rd/far-frontier-server,
world natural-causal-handoff-seed140-20261214,DBpm_main_causal_handoff_20261214.
Receipt tr-{deploy-preflight,publish,install,deployment-verify}.log,
tr-live-status.json,tr-final-receipt.json. RCON included a players record before
status; final receipt explicitly selects kind=status. Service14.05GB,
hostavailable11GiB afterstartup. No task-owned test/client/capture remains.
Source and pack tracked clean; .f0v-baseline and unrelated governance WIP/original
untracked audit materials preserved.
Source/runtime index is stale/partial; graph gives hints only, current source
and reference/codec checks decide removal. Read-only independent reviewer found
no blocking defect or unique obligation loss. All edits/checks by main.

No full-suite, performance or native physical movement acceptance claim.
Existing GEO-02 projection discrepancy and broad guardrail size failures remain.
Native kernel reused; fresh Rust build unavailable/not claimed.
Server stopped normally before all heavy solver checks; --max-workers=1.
No SSH, push, runtime config/schema change or unrelated WIP mutation.
