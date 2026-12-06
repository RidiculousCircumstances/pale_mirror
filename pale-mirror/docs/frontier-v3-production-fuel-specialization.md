# Production stations, coal and settlement specialization

Status: accepted for implementation 2026-10-12. Main alone implements; no
subagents. This is the active scoped order, not a claim of code conformance.

## Outcome and scope

Deliver an ordinary-player-visible chain: miners extract finite stone/coal,
haulers store it, bakers deliver ingredients and fuel to a real production
station, the station processes them, and output returns to storage. Settlements
with smaller fields buy grain or bread from productive neighbours. Reuse the
existing resource ledger, storage discovery, transfers, navigation, UAE,
service access, stock policy, group logistics and commercial settlement.

No hive/combat scope, NPC construction, cave-ins, complex underground geology,
arbitrary external-machine compatibility or backward compatibility for test
worlds. A schema/profile change requires a fresh disposable world. Preserve
existing source WIP and Git histories. Preparing a build is not publication or
human acceptance.

## Owners and contracts

- Item-property catalog describes admitted materials and fuel energy. Recipe
  catalog declares ingredient selectors/quantities, outputs, station capability,
  labour and heat requirements. No resource-name branch in generic execution.
  Definitions are immutable and pinned with the canonical ruleset; reloads
  cannot silently retune an in-flight operation or recovered world.
- Station type declares capabilities, semantic ports and processing mode.
  Installed station identity names one instance and its actual inventory;
  facility/production place is a separate relationship. Port-to-slot mapping
  belongs to the adapter, not logistics or the resource ledger.
- Production operation retains its recipe identity, actual reserved inputs,
  progress, remaining processing energy, output-capacity claim and instance
  identity independently of the labourer's activity. Resources remain in the
  existing ledger with station custody; do not add a second stock account system.
- Manual processing requires the current admitted operator. Autonomous
  processing can continue without that operator. Neither mode fabricates
  labour or completes a physical effect while its receipt is unresolved.
  Explicit player run/pause consent is retained separately from the bounded
  attendance interval. A temporary inventory/custody wait may expire that
  interval, never withdraw consent. Renewing physical attendance cannot resume
  explicitly paused work; only an ordinary explicit resume can do so. Pausing
  an owned operation does not require restored material custody and never
  changes resources or an unresolved prepared recipe effect.
- Fuel/capacity waiting belongs to the requested service point. It fences entry
  there, not ordinary travel to it or departure from the previous source. An
  owner may request turnover for a resource wait only at that point's temporary
  footprint. Shared navigation owns the outside approach and observed exit;
  neither awards the retained work goal's completion.
- A registered station adapter owns physical recipe execution and observation;
  generic coordination owns only authority/fencing. Player and NPC use the same
  machine operation, inventory and output rules. If an external machine creates
  output, observe it rather than also creating canonical duplicates.
- HOT/COLD transfer is exclusive. A supported COLD recipe implements the declared
  physical semantics; unsupported machines remain explicit, never approximated
  by an invented output. Current-state projection must not replay old operations.
- Equipment item, installed instance and production place are distinct. Future
  ordinary crafting/haul/trade/placement of equipment uses these same boundaries.
  Genesis installs the same registered station type. Breaking/replacing a bench
  fences pending effects and accounts for drops; coordinates cannot inherit the
  old instance's identity or progress. No NPC building mechanism is required now.
- Extraction owns finite, declared mixed source cells and depletion, using the
  existing generic block-extraction definitions/front/known geometry. Connected
  coal pockets occur in part of graybox quarries under an explicit deterministic
  deposit profile; physical and COLD geometry share one declaration. Clearing
  stone for coal is a resource-bearing prerequisite, not navigation permission.
  Byproducts require storage; no destruction to evade capacity limits.
- Settlement policy derives demand from usable stock, expected supply and
  consumption. Production fuel reserve is protected from export by the shared
  stock policy. Mining settlements have smaller authored fields, agricultural
  settlements larger ones; geometry creates production differences, not forced
  buy commands. Prefer grain when local processing/fuel and time permit; urgent
  shortages or unavailable processing permit bread. Wheat/coal use the same
  trade registry and actual receipt-bound payment/title changes as existing goods.

## Implementation sequence

1. Trace the live bakery admission -> delivery -> station processing -> output
   -> disruption/recovery path. Replace hardcoded recipe validation with an
   explicit catalog consumer; add semantic ports and declared recipe identity.
   Keep the current active path wired while introducing the new boundary.
2. Integrate station-owned operation/energy with existing persistence and
   custody. Register the real mod block/item, block entity and inventory menu;
   migrate genesis bakery projection and all container/native consumers without
   a second active chest-only machine. Separate worker labour from machine
   processing. Support ordinary player ingredients/fuel/output and accounted
   destruction; retain prepared-effect recovery fences.
3. Declare finite coal pockets in existing deposits, register extraction output,
   generalize stock-driven target/preparation selection and hauling for mixed
   resources. Protected/unknown cells and standing supports remain unavailable.
4. Add pinned fuel demand/reserve and coal/wheat trade. Author smaller mining
   fields, bounded bootstrap food/fuel, and real grain-versus-bread purchase
   eligibility. Diagnose starvation/overstock with the existing UI/trace owners.
5. Verify the coherent changed chain and prepare an exact built candidate for
   manual testing. Update materialization inventory and architecture ownership.

## Acceptance and verification economy

Source review precedes repeated client runs. Extend focused existing checks for
catalog rejection, conservation, station exclusivity, independent energy/labour,
fuel exhaustion/resupply, mixed extraction, preparation capacity, protected
reserves and actual trade choice. Include changed snapshot/WAL recovery and
player mutation boundaries. Remove tests of genuinely retired mechanics, not
live semantic obligations. No reassurance matrices or per-helper campaigns.

Native checks exercise the actual station, normal inventory interactions and
actual extraction loot. A checked-in ordinary-player scenario must cover the
connected fuelled production story, HOT/COLD return and graceful restart, with
terminal resource/payment outcomes and bounded semantic progress evidence.
Frames show the station/worker and extraction where those are claimed. Use one
on-demand 20-FPS pilot; stop it after checks. A diagnostic build can precede full
acceptance but must say what remains unverified. User playtest establishes human
comprehension, not an excuse to skip the executor's product check.

Completion requires all five increments connected and relevant negative/recovery
checks; models/catalogs alone do not deliver the accepted feature. Record actual
progress in CONTINUITY.md; this document is the plan, not a second ledger.

## Manual test configuration and expectations

Use a fresh disposable world and the explicit genesis selector
`-Dpale_mirror.frontier_v3.ruleset=frontier-v3-quarry-graybox-r9` (state schema282,
ruleset schema25). Historical free-recipe profiles remain separate test content;
neither the old live world nor an unchanged historical selector demonstrates this
cut. Preparing the JAR does not publish it or update the live server/client pack.

- The workshop machine is an actual `pale_mirror:production_bench`, not a chest.
  Its ordinary menu has input, output and fuel ports, processing and stored heat.
  One coal supplies1600heat; complete3wheat portions yield1bread and cost80heat
  per portion. Player start/pause and attendance use the same machine clock as
  NPC work; a paused attended operation cannot finish merely because time passes.
- Bakers physically pick up ingredients, deliver them to the installed machine,
  operate it, collect output and deliver it to suitable storage. Shared internal
  logistics supplies fuel. A working machine holds the resources; the baker's
  hand does not perform the recipe. A machine's replacement gets a fresh identity
  and zero inherited heat, and compatible pending supply keeps its original cargo.
- Coal is finite physical ore in three of six existing quarries,8ore cells each.
  Actual extraction yields coal through the common Minecraft loot adapter.
  Stone removed to reach it remains real byproduct, requiring ordinary storage.
- Mining homes have8x8 authored fields; agricultural homes keep16x16 fields.
  Initial128bread/4coal per settlement is bounded bootstrap, not recurring supply.
  Public commerce protects fuel and food and can buy grain when local processing
  is usable or bread when food is urgent/processing unavailable. A quote or a
  contract alone is not proof of delivered goods/payment; inspect actual accepted
  receipts and stock, not forced buy commands.

Manual review checks readability and interference in this connected cut. It does
not expand scope to NPC construction, tools production or arbitrary mod machines.


## Accepted extension — wood, material compartments and timed combustion (2026-10-26)

The current assignment extends the same owners with log/plank/stick production,
multiple simultaneous recipe inputs and a carpenter bench. Exact starter axes
are explicitly authorized for initial forestry crews; this is genesis equipment,
not recurring grants or restored unrelated starter tools. Vanilla recipe ratios
and admitted item/tag/fuel properties are compiled by the Minecraft adapter into
immutable definitions. Generic execution does not classify a recipe by product
name or rediscover material roles from inventory order.

A machine declares logical input/output/fuel/maintenance compartments, implemented
by bounded physical slot groups. Input slots accept any compatible ingredient;
wood may independently occupy input and fuel. Resource/claim custody retains the
chosen compartment even in COLD, rather than inferring it from item type. One
station operation retains the complete material allocation; normal logistics may
need multiple deliveries before it starts. Partial input cannot create partial
output or silently consume a second owner's stock.

This extension SUPERSEDES the earlier indefinite stored-heat/prepaid-energy model:
fuel remains an item until a witnessed ignition, then burns for a finite interval
of simulation time, including idle and missing operator time. New fuel is ignited
only for eligible production demand. Wood's smaller duration does not imply lower
temperature. Temperature/cooling, electrical networks and intermod EU/FE/kinetic
conversion are outside this cut. HOT/COLD/restart settle the same retained burn
and processing intervals, with semantic boundary schedules rather than per-tick
WAL writes. Supply/cost/capacity forecasts use that same actual processing model.
The old numbers in Manual test configuration above describe historical profiles,
not acceptance for the new wood world.

Implementation/acceptance plan in the active source checkout:
`docs/wood-production-and-combustion-plan.md`. Existing source/resource, operation,
physical effect, activity, navigation, recovery and diagnostic contracts remain.
