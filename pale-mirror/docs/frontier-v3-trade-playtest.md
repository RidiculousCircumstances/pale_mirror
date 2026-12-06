# Autonomous bread trade: current diagnostic playtest

## Current R36 stand — 2026-10-07

Installed from clean detached source `f1a86c0474bd06036c89b15d0e8fbaa926b0c9b8`
in fresh world `frontier-v3-expedition-r36-20261007`, seed20260918065,
ruleset `frontier-v3-trade-playtest-r3`, rules schema17, state262/envelope106.
JAR SHA256 `2cd0233d86086a8b90558f92c167f9fc5838a8c738fe6981e9028bc70d54e744`.
Only source-provenance metadata differs from the accepted native18 artifact;
its executable code/resources are identical. Preflight, installer, checksum,
fresh startup and advancing COLD diagnostics passed. Canonical hold released.
Previous R34 world is preserved; no remote push. This is diagnostic playtest
access, not clean graphical/full-live-trip or human M3 acceptance.

Use the ordinary client updater for the newly hosted artifact. Start at
Clearwater: `/execute in pale_mirror:frontier_graybox run tp @s 140 68 -2`.
Its actual farm anchor is140/64/-12. The ordinary trade profile retains finite
starting stock320 bread and normal treasury100; it is not the expedition native
fixture. One real finite pack asset per settlement is available, not an unlimited
spawn. Carrier selection uses actual capacity; short/light trips may be walking.
The initial Clearwater pack location is90/65/-24. Dispatch/loading consumes real
supplies; personal eating, paid foreign replenishment, delivery/payment and return
are the shared ordinary mechanics, not grants or forced scenario outcomes.
Receipt: implementation `pale-mirror/build/expedition-r36-deployment.json`.

## Accepted source verification — 2026-10-07

The expedition provisioning cut (state262/envelope106, rules schema17) has
functional native verification in `build/frontier-v3-scenarios/expedition-native-18.json`:
actual chest donkey, calculated food loading, portable eating, same-mission
HOT/COLD/graceful restart, independent delivery/payment, return and release.
The pack retained8 unused food. The terminal camera image is not a usable visual
review; human/clean visual acceptance and live release remain separate.
See the canonical continuity handoff for exact source/artifact identities.
The older installed-stand records below are historical, not deployment evidence
for this source cut. R36 above is the actual current deployment.

## Historical R29 stand (2026-10-06)

Sourcefbc69c8b33ab243cd42ddd07ec66c9b35c1714f6 is installed in retained world
frontier-v3-trade-r29-20261006, seed20260918065, state255/envelope99.
PM SHA51210745dc849cd85ecabe54df6b3839b5487252a11452dde88fe00cb1c8420b6f8584a98d64bce6370c0e9646d0b38819957c75cf1a06cbc95ddf3d3c2665be0ec.
Startup/deploy verification passed; advance hold has already been released.
New UnitGroup/TransportMission coordinates an exact carrier and optional
noncombat guide in a pedestrian column, then brings the same crew home.
Recipient acceptance/payment remains independent from return. Native group
HOT/COLD/interruption and clean visual acceptance are still unproved; this is
diagnostic access, not HUMAN_CANDIDATE or an armed-escort feature.

For a useful visit: ordinary client updater, then Clearwater140/68/-2 in
pale_mirror:frontier_graybox. Inspect process settlement:7 for exact current
shipments; their process view names transportMission and worker. The mission
or corresponding unit-group process view gives retained roster, formation
targets and current bodies. Follow a dispatched group toward Hearthvale
near-100/68/-2 or Ironmeadow near380/68/-2, inspect real unloading, then return.
Participants must not be replaced or teleported between loaded/unloaded legs.
The minimal policy may dispatch a solo carrier when no free guide exists.

R28 is preserved for diagnosis. Its08:17:14Z meal quarantine was caused by missing
facility stations in common ground knowledge: an authored workshop floor y64
fell back to natural terrain y63 at(-142,64,-325). The common provider is repaired;
an exact historical snapshot/WAL differential reproduces the failure before and
accepts the same actor's meal route after. No world reset or validation bypass.
See [findings](frontier-v3-r28-station-ground-findings-20261006.md). This offline
proof and R29 healthy recovery are not full native visual acceptance.
The R27 historical receipts below do not describe the currently installed stand.

## Historical R27 evidence

Current status2026-10-06T07:02:24Z: **simulation restored; diagnostic playtest
available, known navigation/performance limitation remains**. The expired-order
failure is fixed and deployed without resetting R27 or repairing its canonical
state. Old pending settlement6 review executed normally, created fresh quotes
and a valid2-bread contract. Summary tick25760/revision15768: green, zero required
conflicts, no new quarantine. Earlier human-confirmed49 bread/98 payment at
Ironmeadow and existing fulfilled contracts are preserved. Couriers still lack
a return-home opportunity. A short active profile also identified their
out-of-home self-care route as a separate costly failure; see below.

This is a useful exploratory human test, not formal Step5/M3 acceptance.
Stone, trade UI, caravan guards and recurring guaranteed exports are not present.
Step3 policies choose their own orders and matches; no contract or shipment is seeded.

## Exact stand

- Source: `62136897b4d0f44da688978ae9fd964482d7c65a`.
- Pack: `d0fca592eadb884e6de0669c1b858aea86bbe57b`.
- Runtime: `/home/rd/far-frontier-server`, port25565, Java22/NeoForge21.1.248.
- Preserved R27 world: `frontier-v3-trade-r27-20261006`, seed20260918065, state schema254.
- Installed ruleset: `frontier-v3-trade-playtest-r1`, ruleset schema15.
- PM JAR SHA512:
  `5c4bcca9a9cc295d66ac2360049748be1c6549d45b199cfbf2b9b1ebac525dd5187a087e92adceecfe6f54f70c2f1479b2b5894c9b5b3b194b67cc6c5de64430`.
- Visuals remains unchanged, SHA512:
  `2fd468cb382d64fa62eaa2cb2239d7bd75c89a4a06c21ce1bf2a15f0775db02e5daf2591b91863b74d4dc87a90067ef714dd631e4174daf79c9caad78f994601`.

The old R24, failed R25 and diagnostic R26 worlds are preserved, not reused. Source and pack were built/validated
from clean detached refs; unrelated workspace WIP is untouched. No remote push.
Public Clearwater starts with its normal64 bread plus a finite256 bread lot,
total320. No money is added; every public treasury retains its normal100.
The policies, prices, worker admission, navigation, resources and payments are
the ordinary shared implementation. Additional stock is hashed genesis data,
not a fixture selector, recurring market grant or runtime repair command.
Default production R12 and its genesis remain unchanged.

## Player steps

Update the client through its ordinary pack updater before joining.
The original fresh stand held canonical time at0. The current preserved stand
is already advancing beyond24059; its normal restart hold was released after
recovery. The hold is test time control, not a repair of stock, work or a
commercial result. It is not necessary to release it again until another restart.

1. Enter `pale_mirror:frontier_graybox`; start at Clearwater140/68/-2:
   `/execute in pale_mirror:frontier_graybox run tp @s 140 68 -2`.
2. Inspect its food depot and roads. Simulation is already running. Only if
   a subsequent restart reapplied the hold, begin ordinary simulation once:
   `/pale_mirror v3 release_advance_hold`.
3. Watch the logistics resident collect real bread and leave toward a known
   trading partner. Fresh worlds now initialize mutual knowledge of all twelve
   public settlements, rather than the former two-neighbour chain. Hearthvale
   (`settlement:6`, near-100/68/-2) and Ironmeadow (`settlement:8`, near380/68/-2)
   are nearby examples, not the exclusive permitted counterparties.
4. Follow the road/courier, or visit the recipient. A contract reserves real
   stock/funds; a shipment carries the seller's goods. Delivery must put bread
   in the recipient depot. Recipient acceptance, not departure or mere arrival,
   transfers title and pays for the accepted quantity.
5. Optionally leave the region and return to inspect HOT/COLD continuity. An
   unloaded section advances abstractly; loading must project current position,
   not replay travel from the initial home. Do not expect a constant caravan
   stream: demand, finite money, protected food and available carriers constrain it.

The initial hold is reapplied on each server restart by this stand's launch
configuration; release it again if the stand was restarted.

Do not fast-forward while observing a HOT pickup/unload. The ordinary operator
command may correctly reject it for pending physical work; that is not a stalled
trade. Once released, ordinary simulation triggers trade without a fast-forward;
stock notifications can wake a review before its regular400-tick cadence.

## Diagnosis

Read-only player commands:

```text
/pale_mirror v3 inspect process settlement:7
/pale_mirror v3 inspect process settlement:6
/pale_mirror v3 inspect process settlement:8
/pale_mirror v3 inspect summary
```

The participant view exposes stock, protected minimum, funds, quotes, contracts,
accepted/remaining quantities and exact shipment IDs. Inspect an emitted ID with
`/pale_mirror v3 inspect process <shipment-id>` to find its exact resident,
phase, position, cargo, receiver and pending effect. Policy decisions such as
`NO_FUNDS` or no mutually known quote are explanations, not engine failures.
Report settlement/coordinates and visible symptom; server diagnostics can bind
them to this source/JAR/world. A board alone cannot establish commercial payment.

## Verification limits

Clock correction62136897: focused trade29/29 and architecture6/6 PASS, guardrails,
adapter test compilation, JAR/package checks PASS. Read-only replay of the exact
failed snapshot/WAL uses the fixed registered planner at execution24059, rather
than deadline24000; expired24012 consent cannot create a new deal. Fresh quotes
expire48059. Existing accepted obligations remain payable after quote expiry.
The live unchanged R27 world recovered and its overdue participant review
continued normally; next periodic review24459. No guard was relaxed and neither
quote lifetime nor schema was changed. Current service start2026-10-06T07:00:34Z,
invocation`f452d179b0274c959ba96c8d75784fee`, wrapper3617268/Java3617329.
Pinned install, clean-ref preflight and fresh-start deploy verification PASS.
Local commit only; no remote push. Native receipts under `build/trade-r27-clock-*`
are exploratory continuation evidence, not Step5/release/HUMAN certification.

Remaining performance finding: the30-second active JFR has1359/1579 server-thread
samples in meal route search. Resident7-12, after a real33-bread delivery, is at
(-111,64,14), hungry with a retained MOVE meal for its home Clearwater depot
(135,65,14). The meal uses the local known-route scope(radius96) for destinations
roughly246 blocks away, exhausts searches over waiting stations and retries every
20 canonical ticks without obtaining a route. Runtime attribution records22
such planning samples totalling16.37s, max1.014s. This is a proven separate
cross-settlement self-care/navigation defect; the clock fix does NOT solve it.
The normal NeoForge report20TPS/0.260ms, sampled with zero players, does not
include the full cost exposed by Post-tick Frontier stacks and cannot establish
healthy full-loop or HOT performance. No broad performance repair was folded
silently into the quotation fix. No test client/background recording remains on.

Focused ruleset/real autonomous trade checks and launch ownership checks passed;
the three previously retained assembly diagnostic failures also passed after the
company scheduled-reference repair. Guardrails, JAR and packaged-JAR validation
passed on the clean committed stand. Exact installer, preflight and fresh startup
verification passed. Broader prior aggregate receipts remain historical failures,
not silently promoted green. Prior Step2 native carriage/restart evidence retains
only its unchanged generic-carriage scope. A new repeatable autonomous native
lifecycle and formal release/HUMAN promotion remain open.

Preparation incident log (not a ready-stand claim): R25 was quarantined by an
actual courier release defect. The loaded demand-hysteresis path bypassed the
existing registered owner's release preflight, then submitted a release while
the cargo hand was still bound. Source1f27dc8c uses the shared preflight before
changing the loaded lease to DRAINING. R25 log/evidence is retained; no state was
repaired or promoted.

R26 native preview on1f27dc8c observed real HOT bread pickup and saved-hand
departure/COLD continuation without quarantine. It also exposed a separate
generic route-cache defect: after a transient local hint failure, the selected
distant fallback was retained forever even when Minecraft could not reach that
goal in one search. Courier7-18 remained at288/64/11, target375/64/14; path ended
at334/64/12. Source3ca626e4 reconsiders nearby route hints at the native provider's
bounded retry cadence only when the fallback is BLOCKED; a progressing path is
never cancelled. Focused route/admission/actuation14/14 PASS and guards/package
PASS. R26 restart on3ca626e4 retained the same cargo/body and resumed the stuck
courier through nearby route hints. Another courier physically delivered11 bread
to Ironmeadow; normal buyer acceptance increased its public bread64→75 and paid22
to Clearwater. This is exploratory real-client evidence, not formal Step5/M3.

That preview also exposed a foreign-facility turnover defect: a visiting courier
remained at Ironmeadow's depot after delivery, obstructing the next courier.
Sourcee8c7db09 discovers the actually occupied declared service area independently
of the resident's home, validates its explicit facility owner, and wakes the
ordinary activity selector after terminal unloading. Departure remains separate
from recipient acceptance/payment and uses the shared navigator. The latest
focused47/47 checks, including trade, visitor service exit, activity and mandatory
architecture checks, pass; guardrails/JAR/package validation also pass. Native
confirmation of this last turnover correction is part of the user's R27 visit.

R27's first attempted launch was rejected by the startup guard because the new
world lacked its managed graybox datapack. No Minecraft world was created and no
canonical state was repaired. The ordinary pack installer then provisioned the
datapack, followed by a successful fresh-world deploy preflight before launch.
Fresh service start:2026-10-06T05:00:30Z, invocation
`6d5180cb7c3a40e88bba9f59ee3d7609`, wrapper PID3405390/Java PID3405436.
Deploy verification PASS with exact new world, checksum and fresh startup.
Initial read-only checks:tick0,12 settlements,366 residents, zero conflicts,
Clearwater320 public bread and no contracts/orders. Owned20FPS full-pack client
joined the actual graybox; scene frame
`build/trade-r27-depot-scene.png` was opened and shows its roads/buildings.
The initial loading/sky frames are not acceptance evidence. The depot's real
chest is ACTIVE/OBSERVED_CURRENT with five64-bread stacks, exact custody acquired,
no slot mismatch. Read-only receipts:
`build/trade-r27-initial-stand.jsonl`, `build/trade-r27-initial-projection.jsonl`.
The closer depot frame was occluded by the yellow building and does not prove a
view of its inventory. Inventory evidence above is read-only server inspection.
Owned client/Xvfb593 stopped after inspection; server remains active and held at0
for the human tester. This verifies useful starting conditions, not a complete
trade lifecycle on R27. Implementation and detached source/pack are clean; the
outer pack's pre-existing `.f0v-baseline/`, original nested repository WIP and
governance WIP are preserved. No push.
