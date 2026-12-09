# Joint production and trip choice — 2026-12-09

Source98cc5a1b1 implements the first accepted slice: common balances, joint
stay-home/trip production choice and finite economic admission. It replaces the
external `benefit > 0` bypass. A previously found weak domestic programme is not
fixed as the only stay-home option. The existing OR-Tools model and bounded
forecast continuation are reused; no new execution owner/service is introduced.

Two physical frames in one CpModel share capture/horizon and finite service
values. Ordinary household roots are free; loading, protected meal dates and
backing for export receipts remain hard. Incumbent value bounds preserve useful
plans. Selection, counterfactual improvement and release-time refinement yield
through the existing scheduler. Compact optimality is checked against optimistic
material bounds and retained bounded event expansion. An unfinished comparison
remains unknown. Empty ordinary roots do not prevent a finite stock sale.

The selected witness is projected through one ordinary OwnedProductionDemand
assembler. It does not rerun household maximization. Export obligations survive
successive projections. Planning closures are stripped before publication.

Service value is an explicit initial policy, not an equilibrium-price claim:
max(catalogue reference, catalogue recipe material/heat + declared labour), with
proportional unmet-demand premium capped at one extra anchor. Values are fixed
before alternatives; quantity caps prevent rewarding nonexistent needs. Treasury,
supplier asks and speculative local opening costs do not set food value. Urgent
meal protection stays physical. Actual production expense still uses batch
prefixes, finite tools, actual input provenance and worker calendars.

## Checks and native delivery

Five new boundary cases pass: a weak domestic incumbent cannot justify a bad
purchase; gross25bread cannot hide22provision load and invoice; useful fuel can
unlock downstream bread; export cargo remains backed after refinement; fully
covered household demand does not prohibit selling spare stock. Existing30chain,
5batch,69owned production,22composed crop/market,6conditional procurement and
10architecture checks passed. Clean packaged-JAR/isolated-runtime checks passed.
One new test incorrectly demanded the globally best24 household loaves from a
compact frame with an early cargo deadline44. The valid4-loaf witness was not a
product defect. The test now verifies finite capacity and the retained40 cargo,
independently of optimality. No production bypass was added to meet that assertion.

Native save/checkpoint/resume deployed98cc5a1b1 to the same330-resident warm world
and DB. SHA2560461c9eadbc24256b0f7eed5d599ac53e8a4df0ff62847db05b05e378d59778e;
processaab70a67-a321-43e9-bfa1-d4bb1255b538, ready1713407. No resources, assignments,
clock speed, HOT loading or player setup were changed. Bounded observer completed
3 paired records. Shared capture/horizon, score arithmetic, projected expense/
cash equality and commodity conservation checks passed.

Town5 capture1715521 selected an actual40bread purchase for160units (quote cap152),
with8loaded provisions and4credited household meals. Scores291.650832→563.519412;
local bake29→37 and40purchased bread appear in the same balanced selected witness.
Town12 had an unresolved retained-domestic result for planks, then selected bread.
Both selected cases remain nonoptimal. Neither advisory choice proves shipment,
settlement or regional sustainability. The old25/22 quotation expired; controlled
regression evidence is not a full immutable-input replay of that old native model.

## Remaining integration boundary

Foreign DEFERRED selections are conditional preparation intentions. Buyer accepted
assessment→peerSelections→organizer selectedOperation→joint trial/transport approval
is a real handshake. DEFERRED goods do not enter readyArrivals. Scoring an invoice
without its unconfirmed goods and erasing the intention would break preparation.
Apply the common physical choice to READY foreign supplies, retaining unrelated
fundable DEFERRED intentions separately. Linked/resumed exchanges need the same
rule with dated cash and distinct purchase provenance; current conditional
TimedSupply is mixed into owned arrivals and would double-price raw imports if
full purchase cash were added without separating it.

Native fallback diagnostics should explicitly distinguish no common solver
witness from a compared refusal, and quote caps from actual selected lots. These
follow-ups remain part of the accepted work. Broader autonomous regional balance
and investment enumeration are not completed by this slice.

Raw proof: implementation `build/joint-trip-choice-20261209/`, including map,
checks, deployment receipts, native-joint.json and observe-joint.log. Observer
closed;20TPS. Source and pack tracked trees clean; preexisting .f0v-baseline
untouched. No push.
