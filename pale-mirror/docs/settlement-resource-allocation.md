# Settlement production allocation

The settlement economy selects one finite production branch using
`ProductionChainAllocation`. Its retained `SettlementProductionPlan` identifies
recipes, quantities, upstream requirements and stable station output IDs. A
different settlement prepares and admits its own decision independently.

`SettlementProductionPlanning` preserves executing and prospective accepted
orders, subtracts their commitments, then fits additional preparations against
one material budget. Station executors consume those preparations instead of
independently choosing competing recipes. Future output is a dependency, never
spendable stock.

Finite selection binds recipe alternatives to individual workplaces. Their INPUT,
FUEL and remaining heat support only that workplace; alternatives share and
consume those local budgets. Current orders retain their materials and heat.
Warehouse stock stays globally transferable, and partial contributions from
several workplaces can satisfy one demand. Folding advice back to public recipe
IDs does not multiply its batch budget across stations. Demand forecasts retain
the full shortage while admitted preparations use only the feasible quantity.

## Stock admission and spending

`PersistentSettlementEconomy` persists a proposal and sends it to the existing
stock actor. It admits another generation only after stock acknowledgment.
`ResourceAllocationState` assigns permissions against actual unclaimed warehouse
stock; the resource ledger remains the sole quantity authority. Conversion
materials precede fuel, so a furnace cannot burn wood assigned to plank making.
Preferred processed fuel covers the buffer; raw fallback covers current work
only from the remaining stock.

`EconomicResourceUse` retains step, producer, destination and item through a
courier job and its stock access. Managed warehouse withdrawals spend either
that assignment or explicitly admitted free residue. HOT admission pins the
permission before execution; a later applied receipt is accepted even if a new
plan has arrived. COLD transfer spends permission with the ledger change.
Workerless station effects validate the accepted step. Export admission spends
free residue before its existing cargo claim. Newly observed or produced stock
does not acquire free spending permission until economic admission.

## Waits and interruption

Stock acknowledgment wakes station, logistics and source-work preparation.
Material arrival and station transitions invalidate the captured economic
basis. Computation uses the existing bounded owner preparation lanes; it does
not add a global allocation queue or another actor owning inventory.

If a travelling courier loses its assignment before pickup, it abandons that
offer through the normal clearing/release transition. Goods already taken keep
their admitted destination and finish or return through existing custody rules.
Executing station orders remain commitments; unused permissions are replaced
by the next admitted generation. Recovery retains a pending proposal and resends
it idempotently. The changed stock, economy and logistics formats require a
fresh disposable world and owner database; no save migration is provided.

## Temporal boundary and first slice

The configured Temporal pilot accepts both bread and station fuel products
(including planks). Workflow progress distinguishes waiting for resources,
allocation, running work, required replanning and cancellation. Progress signals
cannot advance supply, manufacture or storage stages: their existing physical
completion proofs remain necessary. Cancellation is terminal only when no
accepted physical work or courier continuation remains.

The connected slice is wood → planks → fuel → bread → delivery. Forestry remains
an independent work owner consuming the admitted raw shortfall. Temporal follows
accepted station orders and their upstream material wait; it does not own
resource quantities or choose between competing consumers. Other production
chains retain their existing executors and must respect the same stock gate;
their complete workflow integration is a subsequent slice.

Verification must cover competing withdrawals, late HOT application after
cancellation/recovery, finite fuel conversion, and physical recurring delivery.
Unit checks alone do not establish adequate settlement nutrition or throughput.
