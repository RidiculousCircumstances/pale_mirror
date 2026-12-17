# Bounded economic planning

Current contract for the CP-SAT removal assignment of 17 December 2026. This
supersedes requirements for solver optimality, relaxed maxima, solver phases and
hints in earlier economic migration documents. Historical analyses remain evidence.

Physical owners are authoritative for stock, reservations, accepted orders,
workers, equipment, cargo, payments and completed effects. A forecast or a new
choice cannot cancel those facts. Release a reservation through its owner;
interrupt an assignment through its existing protocol; deliver or return cargo;
apply each completed operation once. Existing common admission remains mandatory.

There is one production planner. It chooses finite batches and prerequisites by
bounded local trials, including substitution of hypothetical fuel, sources and
service options. It is neither a global optimizer nor a physical executor.
ProductionPortfolioChoice.compare retains the existing order: early service,
essential service, capability, continuity, then common-price net benefit.
No new food preference, production speed or economic balance is introduced.

A batch witness retains source identity, quantity, scope, availability, consumer,
release and material/heat provenance. Supplies cannot be spent twice, borrowed
before their date, moved between private station scopes or invented by a cycle.
Finite tools, worker qualifications/work calendars/absences, station occupancy,
blocked predecessors and actual operation boundaries constrain its feasibility.
The execution owners recheck changed facts before admission and execution.

Forecast quantities are feasible estimates. Requested coverage complete means
that the captured inquiry was satisfied; it does not establish maximum physical
capacity. An absent estimate is unknown, not zero. Counterfactual extra heat is a
source-discovery signal, not proof that fuel alone caused a difference. Optional
forecasts must not delay already supported local execution.

Search terminates at a finite operation and retained-state budget. A partial
checked programme remains usable; exhaustion is reported separately from a
checked local refusal. A continuation retains its cursor and best candidate;
completed results replay without restarting a search on the same captured facts.
Superseded captures are disposable. Physical material programmes and commitments
are not disposable search state.

Trade compares captured stay-home/trip alternatives at the same prices and horizon.
Local comparison need not prove global optimality before choosing or declining a
quote. A checked improvement still needs consent, shared cash, commodity, crew,
transport, loading and protected deadlines. Conditional receipts are not spendable
money. Unknown feasibility has no executable witness. Quote identity, quantity,
preparation exclusivity, tariffs and invoices survive into the normal owner path.

Packaging must exclude OR-Tools Java/JNI and its loader/platform resources.
Independent native navigation and Pekko persistence dependencies remain intact.
