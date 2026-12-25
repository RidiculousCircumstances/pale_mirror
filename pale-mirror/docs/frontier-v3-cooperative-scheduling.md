# Cooperative CPU service during independent-owner migration

Status: implementation in progress. This is not evidence of full migration,
production latency, or the 20-settlement acceptance run. Hive migration remains deferred.

## Basis and boundaries

The pack pins Apache Pekko **2.0.0**. Its dispatcher `throughput` counts messages,
not CPU service. A fixed executor bounds threads; an actor mailbox preserves
serialization. Neither supplies application CPU fairness. Blocking operations must
be isolated from computational actors. These constraints follow the
[version-matched dispatcher documentation](https://pekko.apache.org/docs/pekko/2.0/typed/dispatchers.html).
A full nonblocking bounded mailbox discards excess messages into dead letters;
therefore application admission, rather than mailbox overflow, must implement
backpressure ([Pekko mailboxes](https://pekko.apache.org/docs/pekko/2.0/typed/mailboxes.html)).

[EEVDF](https://docs.kernel.org/scheduler/sched-eevdf.html) selects eligible entities
with nonnegative service lag, then the earliest virtual deadline. Sleeping must
not erase excess service. Our cooperative application policy uses those ideas;
it is not the Linux scheduler, has no kernel preemption, and does not claim its
exact sleeper placement, multiprocessor balancing or latency guarantees. No Linux
implementation code is copied.

## Policy implemented by CpuServiceScheduler

A resource has independent weighted class accounts and owner accounts inside
each class. Classes are COMBAT, ORDINARY and BACKGROUND. Initial service weights
are **8:3:1**; requested slices are **0.25/0.75/1.5 ms**. These are explicit initial
configuration choices, not measured optimal settings. Producer declarations,
not message cost or ID spelling, select urgency. `ScheduledExecutionUrgency`
is independent of `ScheduledAdviceService`: a responsive admission reserve is
not a declaration of combat urgency. Peaceful guard post/watch work is ordinary
while retaining its reserve; assigned response, pending strikes, security
allocation, evasion and maneuver preparation explicitly declare combat urgency.
All advisory, route-wait and publication wrappers preserve this field. An expensive combat calculation
keeps its class after yielding.

Virtual runtime advances by actual thread CPU / weight. At each level an account
is eligible when its runtime does not exceed the weighted mean of the ready
accounts. Among eligible accounts, the earliest runtime + requested slice /
weight wins. Weighted means use an offset from the minimum to avoid rounding
below every candidate. Ready order breaks exact ties. A dispatch lease reserves
a requested slice; completion reconciles that reservation to measured CPU,
including failure and cancellation. A lease from another resource or a duplicate
return is rejected. Reservations prevent simultaneous workers spending the same
apparent credit.

Only readiness consumes scheduling capacity. Waiting for routes or WAL is a
retained continuation and external wake, not a worker sleeping on a future.
Before readdressing a suspended route query, the continuation checks both local
terrain and its explicit actor's navigation profile and departure contact. An
unchanged terrain snapshot does not preserve an actor-bound demand scope after
the body moves within its cell. Such a change retires the old cursor before a
fresh scan; a different physical origin retires the unpublished intention.
The route planner still rejects attempts to readdress across demand scopes.
Owner/class history survives CPU yields and new operations. Reappearing accounts
retain service debt and are placed no earlier than the group's monotonic floor:
idle time cannot accumulate unlimited credit. Long-run weighted shares are an
objective for continuously runnable cooperative work, not a hard real-time bound.
One indivisible slow primitive can still overrun a slice.

The scheduler scans **bounded admitted heads**, not all residents/settlements.
Its complexity is linear in this small explicit capacity; accounts are hash
lookups. Retained history is bounded separately. Current runtime directories are
limited to 4096 actor addresses per epoch; this is not an unlimited-cardinality
scheduler. Directory exhaustion is explicit, never silent account eviction that
would reset fairness. Admission fairness before the bounded window is a separate
migration/scale gate: fair service inside a window alone does not prove that all
canonical owners can enter it.

Combat-owner admission reserves two slots for declared COMBAT calculations and
separately two for ordinary/background planning, at most one of each reserve per
owner. This is host backpressure, not additional gameplay authority or workers.
Peaceful post search cannot fill the same home's response slot, and continuous
combat cannot consume the routine reserve. Both classes keep the same owner
address and executor; only one portion of that owner executes at once. A running
portion still must return cooperatively before another class can run. Cancellation
retains its original reservation until actual handler return. Capacity-wait tokens
retain owner, admission service and urgency, never the captured world. This closes
the source-proven pre-admission exclusion between peaceful and urgent combat-owner
work; fairness among all waiting owners and population-scale evidence remain open.

## Execution resources and continuations

Every yielded Pekko owner batch returns to the coordinator. Only that coordinator
selects another batch; a self-message cannot bypass service accounting. One batch
per address is in flight. Existing bounded same-owner immutable memoization is
retained inside a batch. Thread count does not grow with owner count.

Use `prepareAssignedSlices` for independent, immutable preparation of an
already admitted production or transport step. Supply the settlement that owns
the job and a stable command for its cursor. The coordinator charges CPU to the
settlement and runs at most one slice per settlement and command, including
during cancellation. Two Pekko workers serve assigned operations across towns.

Shared cargo handling covers pickup, receiving, delivery and tool return.
Field crews select their next cells in a single settlement cohort. Forestry
workers select their next tree. Station work selects stock portions and the
resident movement adapters prepare the current or following approach. Freight
parties prepare their journey and provisions after admission. New production
chains inherit these shared paths and use the same API for specialized steps.

Keep the cursor and dependency wake in the activity. Yield runnable work with
its cursor intact. On an external wait, release the worker and resubmit upon
readiness. The activity checks its current job and cargo before applying the
result. Forecasts, worker selection and proposed orders use owner preparation.
Shared route searches retain their own scheduler. Inventory debits, physical
interaction and publication stay with their authoritative owners.

Legacy exact preparation, combat planning and short real-time work currently keep
their separate executor bulkheads. Each bulkhead has its own ledger and capacity;
CPU fairness cannot preempt a surviving unbounded legacy handler. Consolidating
cooperative owner workloads and finishing remaining legacy ports are still open.

The Minecraft writer uses a **different scheduler instance** with the same policy.
It arbitrates the bounded completed-advice set and an explicitly declared kernel
admission head. Undeclared preparation is not assigned a guessed business owner.
The selected action still passes exact membership/deadline, admission, local
freshness and WAL checks. An already-admitted owner result can be considered
while a legacy exact calculation is unfinished. Only a checked `Ready`
publication may cancel that pure unpublished calculation; its canonical action
stays due and prepares again from the newly published state. An obsolete result,
a business hold or a completion which still needs exact preparation cannot
replace that calculation. The latter waits on release of the exact slot and is
rebuilt against current inputs. Releasing the slot signals existing capacity
waiters in the same bounded turn. An exhausted new-admission allowance does not
prevent an already-admitted exact calculation from completing. A completed owner
result which cannot fit the remaining action weight likewise cannot hide that
retained completion. The existing detail trace records actual displacement as
`publication.displaced-exact/<scheduled-kind>`; it does not imply WAL publication.

The eight-result bound, writer CPU arbitration, original admission budgets and
one WAL publication boundary remain. This removes the exact calculation as a
barrier to already-prepared checked publication; admitting new preparations and
native environmental work still has remaining legacy host gates. Inline pure
hosts retain existing canonical ready order.

CPU uses ThreadMXBean current-thread accounting. Elapsed latency remains separate;
there is no silent wall-time-as-CPU fallback. Scheduling history is volatile host
state, not persisted economic state or a basis for gameplay resource costs.

PreparationSliceBudget combines a deterministic operation bound with a lexical
host grant. Domain algorithms retain their cursors. A renewed slice allows one
checkpoint even after an expensive prefix; otherwise a prefix could consume every
grant forever. This ensures progress, not a hard upper bound on one primitive.
Guard post/search selection, patrol graph/path/capacity exploration, evasion
search, interaction-station enumeration and maneuver candidates consume this contract. Remaining algorithms require explicit integration; binding a grant
does not magically preempt uncooperative code.

Native mineral prospect exploration groups up to 256 cheap candidate checks in
one shared slice, rather than returning the owner mailbox after every height or
permission probe. CPU exhaustion retains its candidate, direction and distance;
an unresolved route still leaves through the existing external-wait boundary.
This does not bound an indivisible blueprint compilation or migrate the remaining
extraction staffing/publication fallbacks.

Guard post selection also retains the nested service-turnover calculation:
exit neighbours, waiting surfaces and the connected-area walk share the same
grant. Resumption enters the unfinished child before charging its parent again,
so an expensive prefix cannot repeatedly steal the only guaranteed progress
step. Every registered service provider supplies its declared geometry; this
parking query does not resolve a storage resource-transfer contact. Only complete
regions enter the shared geometry cache. Synchronous consumers retain explicit
inline calculation, and declaration/knowledge construction still needs its own
bounded preparation where expensive; this is not a hard bound on all primitives.

## Required acceptance still open

Verify unequal-cost and weighted owners, sustained urgent traffic, sleeper debt,
parallel reservations, cancellation while running, capacity exhaustion and
cross-resource isolation. Verify actual kernel ready-result selection and stale
proof rejection, then live guard equipment/patrol/response/pursuit/return in a new
world. Finally measure queue and ready age, CPU service, coordination overhead,
main-thread overruns, WAL/GC/RAM and end-to-end latency under 20 towns x 5 residents,
including concurrent HOT/COLD/combat and a stalled owner. Report transient
bulkheads and remaining exact-predecessor gates rather than calling the scheduler
a completed migration.

## Evidence scope at this increment

The first policy/guard increment passed 157 affected local checks and static
constraints. Its clean f20288a40 JAR was deployed through the pack scripts into
a new seed140 natural world. An ordinary player deposited equipment; the exact
armed guard then completed both pursuit approaches and terminal threat release
with ten replies. This is bounded open-ground integration evidence, not a
controlled speedup, acceptable latency in every fight, or the final load gate.
The subsequent urgency/reserve separation has its own local checks and must not
borrow that earlier native result as proof of its changed scheduling policy.
