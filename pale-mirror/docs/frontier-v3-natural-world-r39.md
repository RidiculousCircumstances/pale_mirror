# Natural-world economic cut r39

Status: implementation and integration verification in progress, 2026-11-09.
Delivery authority: [active work order](work-orders/PM-NATURAL-WORLD-20261109.md).
Only CONTINUITY.md owns the current execution state.

## Result and boundaries

The experimental `frontier-v3-natural-world-r39` profile uses real noise terrain
with Terralith 2.6.2, Tectonic 3.0.26-neoforge-21.1 and Lithostitched
1.7.13-neoforge-21.1, Minecraft 1.21.1 / NeoForge 21.1.248, Java 22. Packwiz pins
artifact checksums. C2ME remains disabled. The separate legacy authored-region
provider is explicitly disabled for this profile.

The first selected geography is seed 140, Northwatch at horizontal (3584,2368)
and Stonefield at (3520,2816), with maximum furnished medieval-spruce buildings.
These are reproducible test anchors, not an automatic whole-world settlement
population promise. Both sites must pass the same complete building/resident
admission used by production bootstrap and share a proved depot-to-depot walk.
The accepted private runtime measured 566 pedestrian edges before initial writes.

The developer seed search uses the actual dimension generator codec, loaded
resources, artifact/config identity and independent per-seed RandomState. It
requests no chunks and obeys finite biome/height-query limits. Exact native
OCEAN_FLOOR_WG columns replaced an invalid interpolation shortcut: aquifer solid
barriers disagreed with that shortcut. A retained exploratory full-pack search
used 7,963 budgeted height probes, shortlisted six candidates and repeated 21
native samples in 197.836 seconds. This is a measured search cost, not a TPS or
final-release claim. Pre-feature columns shortlist land; they do not authorize
building plots, soil, forestry sources or economic roles.

## Geography and ownership

Initial native generation is bounded by settlement patches, hive patches and a
connecting corridor: radius 192 / hive radius 48 / corridor half-width 32,
2,304-chunk ceiling, observed depth eight below ground. Accepted private p used
1,363 chunks and 80,177 initial structural cells; preparation took 170,071 ms.
The final survey is recaptured after neighbour features finish. Outside captured
cells, geometry remains unknown.

Persisted source-bound surveys retain exact block geometry and surface climate.
Rain-fed crop rules consume observed temperature, precipitation, downfall and
surface frost rather than biome-name guesses. Crop parcels are initially
unclaimed land, not prepared farms. Natural trees retain biological identity,
exact observed logs and local knowledge; knowledge grants neither timber stock
nor operating rights. Native mineral extraction is not integrated in this cut;
there are no invented ore boxes, ready quarries, groves or starter wheat fields.

The shared placement/route owners prove body clearance, swept transitions,
connected streets and mandatory entrances on actual terrain. Invalid individual
plots are rejected while alternative plots remain available. Initial local
access reuses admitted paving rather than widening a road into unknown slopes.
There is no blanket terrain flattening. An explicit versioned preparation policy
permits only observed vanilla logs/leaves; bounded whole trees and connected
canopy are removed with owned AIR postimages. Unknown boundaries, other solids,
fluids and block entities refuse. Removed vegetation issues no free timber.

Genesis persists a checksummed manifest containing bootstrap, pristine native
forest and every exact block preimage before applying initial fabric. It saves
native chunks before recording completion. Incomplete application accepts only
exact pre/postimages; foreign receipts and drift reject. Completed worlds never
reapply the initial fabric. Survey, policy, rules, seed and generator/source
identity remain bound through recovery. State schema 355 rejects older records;
a changed artifact requires a fresh test world, not provenance rewriting.

## Economic behavior

Existing economic owners choose work, employment, production, land development
and exchange. No settlement is assigned a producer/buyer role. No trade order,
shipment, demand or resource stock is injected for acceptance. Explicit finite
starter food from the inherited rules remains 128 bread per settlement; graybox
demonstration wheat and extra bread grants do not apply. The native catalog
retains seven distinct vanilla timber species and their actual plank/stick/fuel
recipes. Its finite commodity-catalog bound is 64, with 36 declared commodities;
this is catalog breadth, not a raised physical-scene or active-mob limit.

The accepted private p runtime autonomously declared fields, harvested native
wheat and delivered bread from that harvest. At tick 54,110, output
`lot:job-production-settlement-2-settlement_produce_bread-117-output` held two
bread in `container:authored-7f1303d3-9993-3aab-8210-1f544ab4ae2e`. Its recipe
lineage names the exact harvested wheat lot observed at tick 46,650. The fully
consumed input lot is legitimately retired, with earlier evidence retaining its
harvest provenance. Four additional bread were still carried toward delivery
and are not counted as terminal in that receipt.

Actual paid exchange was also observed: one oak plank by seller delivery at
30,967; 45 oak planks at buyer pickup 42,501; 33 sticks at buyer pickup 42,561.
Buyer ownership after pickup is distinct from the remaining return journey.
Retired contracts do not invalidate retained atomic sale/payment receipts.
Food trade itself has not been observed; no artificial shortage is introduced to
make that outcome appear. Current grain-to-bread recipes and ration/work balance
remain unchanged. Milling and automation are later scope.

## Survey geometry and measured planning cost

The follow-up commit `c7d0f7590efe52b891be3ab252c8d295761c95c7` fixes repeated
invalidation of the shared navigation views. The surveyed-terrain provider had
returned a new wrapper for unchanged immutable bootstrap facts on every read.
The shared composer uses exact provider-image identity, so unrelated reads
rebuilt route views and discarded bounded local-access exploration. The provider
now reuses a bounded immutable image for its complete bootstrap input. Actual
navigation observations still replace the captured route view; the new negative
coverage checks that distinction. No route permission, collision or economic
priority was relaxed.

A bounded 30-second async-profiler sample of the old native candidate contained
506 of 850 CPU samples in resident service turnover through local clearance
search. On the same saved checkpoint at tick 35,053 / revision 104,745, repeated
selection for the same three residents took roughly 16–37 ms in clean c4dc and
2.4–3.8 ms with the fixes, returning the same empty opportunities. Cold first
calls were not faster. These are component measurements, not a whole-world TPS
or completed native latency claim.

The immutable terrain tile directory also used open addressing with densely
clustered coordinate hashes. A copied, unmodifiable bucket map retains the same
facts and encoded bytes. In the actual 1,363-tile survey, one million mixed
lookups took 186–217 ms with the former map and 4.5–6.5 ms with the replacement,
with identical checksums. No global coordinate hash, scan ceiling, physical-scene
limit or worker count was raised. Native COLD re-entry on the final artifact is
still an acceptance requirement; a restart alone did not establish a chunk fix.

## Verification evidence and limits

Current clean candidate is source `c7d0f7590efe52b891be3ab252c8d295761c95c7`,
tree `8cb840b2da4b799d0b72c17d009d894a719d8923`, JAR SHA-256
`02856570676994fa23907a50bcdb6f27ad36620659ec41c608d82643af738edf`.
It was built in the clean detached checkout
`/home/rd/proj/pm-natural-world-release-cache-20261109`. The packaged runtime
identity and installed private bytes match that tree/artifact. The main service
remains stopped; these are private verification results, not public delivery.

In fresh world `natural-cache-seed140-20261109`, native genesis verified all
80,177 exact block/NBT postimages in 1,363 chunks before recording completion.
The survey checksum is
`e59b7ece7b6b4881c786f9e48f888873340414d8bb7e5f1fab952f2288a0442e`;
the applied manifest is
`2e51116ff62a828365ac2ff73bb133855baa6bd65b9d6bf82b32788e7ff46507`.
Preparation took 272,643 ms under concurrent verification load; it is not an
isolated generation benchmark. Source `c4dc6a87f` repaired initial half doors:
intermediate native neighbour survival updates had destroyed the lower door
before the upper half was written. Complete initial intents now preserve the
known shape and prove all postimages before issuing structure receipts.
Completed worlds never repaste their initial fabric.

The initial private run ended through the server watchdog during severe host
memory pressure while broad tests, the server and client overlapped. The log
records 60.69 seconds; the enormous seconds value in the exception is a
NeoForge nanosecond-formatting error. A single captured stack in WAL encoding
does not establish the cause of the whole delay. No kernel OOM was established.
The interrupted graphical run is retained as failed, not acceptance evidence.
The same artifact/world subsequently recovered without reset and reported zero
retained conflicts. Its effective heap is now explicitly 2–6 GiB; the client
was separately verified with a 6 GiB maximum. Bounded GC/safepoint logs and a
10-second host-memory sampler retain the subsequent evidence. Heavy native
test servers and graphical verification now run separately.

The checked-in layout scenario then completed all 47 actions and produced
12 reviewed frames, run `aff02457-ddd7-44d6-b422-4b1810e5d65e`. Both towns'
Hall, kitchen, farm, depot and housing targets rendered. Unfilled areas near
the second overview's render boundary remain under investigation; this result
does not prove complete COLD re-entry or the previous chunk defect fixed.
The client/private display exited after the bounded check. A subsequent
same-invocation COLD day and graphical return remain required. The current
candidate's own-harvest bread, paid exchange, ordinary save/restart and loaded
workload acceptance are still pending.

The complete integration gate finished in 44 minutes:

- Guardrails, packaged-JAR verification, 324 domain tests, 942 NeoForge JVM
  tests, 487 native GameTests, 79 Visuals JVM tests and 40 Visuals native tests
  passed.
- Frontier ran 2,509 tests with 151 failures. All failed names also failed in
  the earlier full `305e96110` run; 147 messages match exactly. Three differ
  only in collection presentation order and retain the same values; the
  Clearwater case now passes cache identity and exposes an independently
  reproduced older road-footprint assertion. Four former cache-identity
  failures now pass. This gate is not green.
- Of those 151 failed cases, 150 were also reproduced at original
  `09e9b6903`. The remaining unchanged extraction fixture expects 64 cobblestone
  at a particular depot while actual selection chooses a coal batch; the
  original `305e96110` run also failed it. It was not separately rerun for
  another long baseline campaign. Receipts retain this distinction:
  `evidence/frontier-full-gate-c7d0f7590.json` and
  `evidence/head-baseline-frontier-debts.json`.
- Four full-Node failures were reproduced at original HEAD. The unchanged
  legacy `visualsIntegrationHarness` authored-region selector also failed its
  separate placement budget. Its assertion was not weakened; r39 disables
  that separate provider.

Earlier economic evidence is retained with its original identity and scope.
Clean `305e96110` stopped normally at tick 58,677 / revision 127,424 with
60 residents, eight sites and zero inventory conflicts. Harvested-wheat
lineage led to one baked bread in a container; ten bread were actor-carried,
not terminal delivery. Both parties retained paid sales of 58 oak planks and
six sticks. Private p additionally retained the two-bread container receipt
at 54,110 and its earlier harvest lineage, described above. These prove their
own ordinary canonical economic flow, not current-candidate acceptance,
continuous loaded bakery work or observed food trade. Evidence lives under
`build/natural-world/` in the implementation checkout.

No private Xvfb frame establishes human M3 acceptance. Final clean deployment,
current native workload, COLD return and economic/recovery receipts remain
open until actually observed and bound to the delivered candidate.
