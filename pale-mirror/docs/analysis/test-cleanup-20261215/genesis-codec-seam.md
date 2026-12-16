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

## Implemented and delivered — source1d6e6cb86

FrontierGenesisCodec now persists only immutable world/seed/rules fingerprint,
exact retained terrain/layout/field declarations and fresh native tree descriptors.
TreeDescriptorCodec grammar extracted; initial forest validation is consolidated
in ForestState.requireGenesis and reused by initial world/codec. Native manifest
FORMAT3 rejects FORMAT2. No old reader or runtime compatibility bridge added.
21scopedPASS0SKIP42s (frontier6+architecture10;NeoForge5). Initial run surfaced an
unrelated stale r38 literal hash; installed fb074 artifact independently confirmed
same different hash. Removed the uncontracted frozen historical hash assertion,
kept concrete policy checks and wrong registered-fingerprint negative. Original
failure retained in observed-failures.tsv/rawlog. Clean artifacts/boundariesPASS7s.

Final production-codec read-only conversion:95031544->93391929bytes;bootstrapcanonical
and16726trees and all preimage bytes identical. Final manifest SHA256
89b0d95c480f5f5af11d924d6ace96738baa5c128483d8de12c49c7d593ecc63.
Prototype hash above is NOT the installed final format. Raw final
GenesisFormatFinalProbe.java,t6-genesis-format-final-probe.log,
genesis-format3-final-staging/equivalence.json.

Explicit task-local pack operation build/test-cleanup-20261215/transition-natural-genesis.py
imports existing baseline owners/operation lock. The first attempt stopped before
staging because prior selected recovery pointer lacked config compatibility:
archive config1a56965e... vs current06eb3857...; missing compatibleConfigSha256.
This was existing metadata error,not permission to restore. Old archive was then
verified under its own recorded historical identity and preserved; actual clean
native6917/worldtree/receipt and current DB were used for the NEW pair.

Completed image:
/home/rd/proj/pale-mirror-work/main-causal-handoff-checkpoints-20261214/genesis3-1797388440-1d6e6cb8
contains convertedworld, original full native-world, native source artifacts,
original clean/selected records, converter proof and unchanged idle DB dump.
No rotation/deletion/restore/DBwrite. Exactly manifest.bin/applied.sha256 changed
in current world. The same ownerStop was retained; clean TRANSITION identified
source native tree and transformation rather than asserting a new native save.
Existing pending-restore marker fenced the two atomic replacements and selection;
no additional runtime admission mechanism remains. The old selected archive also
remains. No false claim it is compatible with the current settings.

Pack publish/install and ordinary --resume-clean with new exact identity succeeded.
Actual Java1805878/Temurin22/CWD verified. Same namespace3b6f6706-4880-47a0-be14-44ab30f5b3d1,
REGISTERED330/330+12/12,0failed/conflicted,inspect7315;process3443f2ce-4f4f-4d58-8b8d-7a2f240c657e.
Normal native stop saved7451/surveys7/pending0/all dimensions/Javaexit. Current
clean marker is now genuine native FORMAT3 save. Selected new pair identity,
complete worldtree, retained original native world and pg_restore --list verified;
no actual DB restore claimed. Pack validationPASS,trackedclean.
Raw t6-immutable-genesis-{artifact-proof,process,runtime-status,clean-stop-proof}.json,
verify.log/stop.log; t6-genesis-checkpoint-transition.json/final.log.

Repeat inventory still required: no current Native references full-state codec,
but historical tests and shared payload grammar still root old models/registries.
Next cut current generic payload IO out of FrontierWorldPayloadCodecs, preserving
its wire grammar, then remove only proven orphan aggregate code/tests. Entire
T1–T10 stillopen:69/103failingclasses disposed,34remain;3935baseline methodsPENDING.
