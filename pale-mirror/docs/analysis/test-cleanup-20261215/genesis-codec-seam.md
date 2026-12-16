# T6: remove aggregate serialization from current immutable genesis

Prep source f1aa1afd3 after07d510ddb (tests-only meal retirement). Three package-private
value codecs now own exact existing grammar: FrontierValueCodec(strings,count,
coordinates,custody,diagnostics),ActorLocationCodec(location/contact/navigation),
EconomicLedgerCodec(accounts/reservations/budgets). All outside static calls/imports
to FrontierWorldStateCodec removed; old codec uses the new owners directly, no
forwardingAPI.145method-body lines copied verbatim;1047explicit calls plus wildcard
imports redirected.140files changed, net+37LOC; this removes dependency roots, not
an LOC reduction claim. Original32line helpers+12diagnostic+48location+53finance
verbatim comparison retained. Actual source+consumers compiled;444current owner
cases+10architecture=454PASS0SKIP42s. Initial compile errors uncovered overlooked
wildcard/named/diagnostic imports, corrected; original failure logs retained.
This is a clean private preparatory checkpoint, not yet delivered separately.

## Remaining actual Native root

FrontierV3NaturalGenesis.encode268 embeds full FrontierWorldState.initial through
FrontierWorldStateCodec;decode285 hydrates entire aggregate and process fingerprints,
then rejects progressed state and uses onlybootstrap/forest. Current owner registration
digest usesbootstrap.canonicalSha256/equipment/stock, not manifest serialization.

Read-only task probe decoded actual saved FORMAT2/checksum/applied receipt and
required equality to initialbootstrap+forest. It staged a prototype FORMAT3 with
existing terrain/exact settlement-layout/initial-field codecs and fresh tree
declarations only; never full ForestStateCodec work/aftermath grammar. Result:
old95031544bytes/new93391924bytes,16726trees,exact bootstrap/forest and ALL preimage
bytes equal. Bootstrapcanonical73ffed7efb9cfba29b460e2bb13e19093d430a013fcf41252afad94d00a8135d.
Old manifest029766207dfb19aa6849a6ba09f3fd7ad373ecdad22f729709642fb8f54ecb03;
prototype59c803bfc3a12f090d52868afe203a71e03aac7b8cf92d7ccd067917166903f7.
Raw owning ignored build/test-cleanup-20261215/{GenesisFormatProbe.java,
t6-genesis-format-probe.log,genesis-format3-staging/equivalence.txt}. This is a
prototype, not final production format or delivered migration; world unmodified.

## Accepted transition constraints

Read-only independent adviser confirmed: ordinary compatible resume cannot admit
changed worldTree; rewriting after-stop would mislabel transformed files as a
native save. Existing selected recovery archive FORMAT2 would also be incompatible.
Do not use restore, which currently deletes displaced world on success.

Next implement minimal immutable genesis codec/FORMAT3 rejecting FORMAT2, with
fresh forest constraints from FrontierWorldInitialState: no work,ordinal1,native
source and every tree==ForestTree.initial(declaration). Preserve exact saved survey,
layouts and field metadata, never regenerate geometry. Split useful tree grammar
from ForestStateCodec. Negative checksum/format/progressed-forest checks remain.

Before FORMAT3-only delivery, explicit one-off pack-owned transition must under
existing operation lock verify stopped actualJVM/idleDB/exact clean identity,
worldtree,ownerStop and selectedpair; hash-bind old decoder/new encoder equivalence
proof; prepare immutable full convertedworld+unchangedDB paired image, preserving
old image/files/artifacts without rotation. Existing pending-restore marker fences
partial execution. Only runtime manifest.bin/applied.sha256 may change. Select new
image and write an explicit clean-transition record identifying old native save
and transformation, retaining the EXACT original ownerStop; do not invent a new
native save. Validate all bytes then remove pending marker. No runtime FORMAT2
bridge and no permanent universal migration framework. Normal joint resume then
fresh actualJava/checksums/world/REGISTERED+normal native stop required.

After root removal repeat dependency graph; this does not prove that live geometry
no longer retains old model/validation fields. No blanket dead-code removal.
