# R20 bakery clearance and service geometry

Scope: user-authorized correction of two confirmed issues, same-world diagnostic
deployment and connection of PMTestPilot; not full UAE acceptance or a world reset.
Baseline source1fbcb11b, schema247, world frontier-v3-uae-r20-20261004.

The live baker's confirmed delivery waited about four minutes for one preferred
exit support133,63,14. The native path ended133,64,13 and reported unreachable.
It eventually completed, so this is a confirmed delay, not permanent deadlock.
The physical cause of that particular path rejection is not fully attributed.
Source nevertheless incorrectly required an exact exit destination when the
semantic obligation was simply leaving the service access boundary.

The retained30-second JFR for Java3217649 contains1092 server-thread execution/
native samples;503 include SettlementServiceAccessPoints.forDepot. Availability
and work-yield checks repeatedly compiled the entire waiting area, including
boundary sets and linear list membership checks. This is an inclusive sampled
call-path attribution, not46% exclusive CPU or a TPS measurement. Baseline and
bounded text analyzer: implementation pale-mirror/build/r20-performance-20261004.
The earlier12-second stall is not attributed by this window. Whole-field ledger
durability remains outside this correction; required pre-effect flush is preserved.

Implementation:

- Bakery DELIVERED retains the service boundary anchor for scene demand, not an
  exact navigation destination. Creating an exact station order for this phase
  is rejected. Diagnostics expose clearance rather than a false station target.
- One shared native service-exit provider serves bakery and meals, retaining
  captured body/execution/scope authority, ordinary Minecraft navigation and
  real supported exit observation. No body is moved by finalization.
- The shared COLD provider tries the bounded exit region and truncates travel
  at the first actual boundary clearance. No HOT custody is bypassed.
- Availability queries obtain only the egress perimeter. Full waiting geometry
  is compiled lazily and reused by facility/shared known-view identity and live
  population count. Bootstrap support maps are reused by bootstrap identity.
  Membership deduplication uses an insertion-ordered set, preserving selection
  order. Caches retain only the current world and bounded latest facility views.
- Dynamic occupancy, access permits, meals and resource claims are never cached.
  Physical deltas, organ overlays and route topology replace the shared known
  view; population changes rebuild waiting capacity. Hydration/bootstrap changes
  cannot retain old-world geometry.

Focused tests cover the connected bakery delivery/alternative exit/custody and
recovery path, shared meal/worker access, geometry reuse under actor movement,
physical-obstruction invalidation and world hydration. Two initial added fixtures
incorrectly passed a structure ID where the API explicitly requires the depot
container ID; these were corrected, without weakening production identity checks.

Final verification and runtime identity are recorded in CONTINUITY.md and the
local deployment receipt. No measured speedup or whole-product completion is
claimed from the structural correction alone.

## Connected live edge discovered before handoff

Initial c3a60fcc deployment and ordinary player admission exposed baker7-9 at
133.451,65,14.504. Supported-body capture correctly did not acknowledge its exit,
but exit selection returned only the approximate centre-derived133,64,14,
which physical navigation rejected as blocked-support. The selector's early
`outside boundary -> [start]` branch bypassed support validity. This is a concrete
shared-provider contradiction, not a reason to mark the already delivered bread
failed or fabricate an exit receipt. The corrected early completion candidate
requires the known support datum and traversability; a sill-straddling position
continues toward the bounded supported exit region. HOT completion still requires
independent actual supported-body observation. A focused uneven-support regression
covers the observed position and legitimate already-supported exit.
