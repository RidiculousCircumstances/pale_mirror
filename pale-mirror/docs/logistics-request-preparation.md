# Request-owned pedestrian delivery preparation

Each settlement's logistics adapter retains one preparation per delivery request
and declared navigation profile. The key includes the requester, delivery ID,
route and material kind or exact item; a changing remaining quantity is not a
new route. Different settlements retain independent preparations.

The request enumerates actual source accounts and permitted receiving endpoints,
then prepares the cargo leg using the existing bounded route candidate selector.
Its scope contains endpoint passages and the actual navigation profile. It does
not contain a particular courier's departure pose, authority, pocket or claim.
Source contact and receiving contact alternatives are explored cooperatively;
a pending route does not turn into a negative result or pin the first courier.

Once a cargo leg is ready, the same preparation matches currently available
permitted workers by their actual approach to the pickup. This phase uses each
worker's real departure permissions and body. Changing the worker pool replaces
only approach selection; a missing worker is not a failed cargo leg. If all
available workers conclusively cannot reach a pickup, transfer alternatives
continue. New geometry revalidates the cargo leg before a match is accepted.

Only a match constructs the existing activity request and material/equipment
manifest. The completed-result lane rechecks the current worker, remaining
request and actual source. Resident authority, stock and logistics owners retain
their existing admission, exclusive custody and physical-effect checks. A
prepared path is neither stock nor an appointment.

After an actual admission, current logistics jobs reduce the uncovered request.
A residual quantity can use the shared preparation with another worker; completed
or withdrawn requests and removed profiles release their route subscriptions.
No planning cursor is moved from one resident to another. An owner reply or route
completion resumes the existing Pekko preparation lane; no new executor or queue
is introduced. Request preparation and running trips both receive service.

This changes volatile calculation state only. Save formats, recipe costs,
nutrition, resource production and trade consent are unchanged. The sustained
regional food balance and completed trade require connected runtime evidence;
focused route-selection checks alone do not establish them.

## Search CPU and memory admission

The shared route executor bounds CPU slots separately from retained search memory.
Eight worker slots can service bounded local probes while existing regional searches
are suspended. A total of sixteen heavy reservations covers running, saved and
canceled-but-still-returning worker slices: the former eight-active/eight-saved
worst case. Memory minima use the existing service classes, with the remaining
reservations shared. An ordinary flood cannot borrow the memory needed by a new
reaction or admitted movement. This is a bound on search state, not a new pool.

A worker reserves a heavy permit before shared-field, corridor or region allocation.
Without a permit it can finish the bounded initial local phase. If that phase is
inconclusive, it yields as `PLANNING_HEAVY_CAPACITY`, retaining its exact cursor,
dependencies and arrival age. It releases the CPU slot immediately, even before a
full work quantum; the unresolved route remains an ordinary wait, never `NO_PATH`.
The existing fairness index skips these parked cursors until memory is available.
At the total cursor bound (128), new demands wait before allocation; eligible
retained work continues. Cursor inventory also protects the service minima, so
a flood of ordinary parked probes cannot block a new reaction from even starting.
An urgency promotion updates the live reservation lane without replacing its cursor. Neither limit evicts a still-needed partial calculation.
Canceled in-flight slices retain their worker slot and heavy reservation until
actual completion is polled. Geometry changes and abandoned subscriptions still
use ordinary invalidation/cancellation; capacity is not an invalidation.

Passive diagnostics distinguish actual heavy graphs, reserved graph capacity,
promotion waits, retained cursors and capacity evictions. Meal diagnostics include
both source-approach and pickup-to-dining wait dependencies. These observations
are evidence of calculation progress, not proof that nutrition or trade succeeded.

## Warm route reuse before repeated cell probes

With an existing heavy reservation, a request can connect to a previously proven
corridor before repeating its two optimistic cell searches. Both endpoint graphs
must already be complete and contain the actual request and corridor endpoints
in the same respective components. Macro reuse similarly requires warm endpoints
and actual source membership. Cold or unrelated hints retain the cheap local
path first. A selected hint is still validated cooperatively against its complete
dependencies; rejection preserves the ordinary local/regional fallback. Cache
publication cannot repeatedly replace an already adopted hint.

Exact subscriber diagnostics resolve retained same-demand calculations even when
the subscriber's historical immutable view has no current cache entry. They expose
saved progress and capacity waiting without starting or advancing a query.

## Completion-first worker refill

The asynchronous pump polls completed workers and refunds their unused work before
one bounded admission pass. Publishing several completed results does not run a
nested admission pass for each result. The pass respects the existing owner CPU
deadline and builds one linear reservation inventory, counting active, saved and
retired-but-in-flight cursors. Admission and submission update its lane counts;
moving a cursor between active and saved state changes no reservation total.
Live membership uses the exact request-to-task index instead of a scan for every
retained task. This reduces owner bookkeeping without changing urgency quotas,
worker grants, memory limits or the per-tick budget. Native diagnostics expose
the current remaining algorithm allowance and owner nanoseconds separately.

## Stable permission scopes and continued description

Journey, settlement and field-departure permission keys retain the complete
facility declarations and reach as sets. Their order and repeated entries have
no permission meaning and must not fork route demand identities as stock-account
iteration changes. Different reach, layout, endpoint, profile and observed
geometry remain separate dependencies.

Meal source and dining cursors re-describe their pending candidate window when
geometry changes, preserving stable candidate indices. Setup-only CPU yields
continue in the same prepared future against its frozen geometry basis; they
do not complete an external wait or restart the meal. Existing budget checks
bound work; no successful path or meal is fabricated.

## CPU service while graph memory is occupied

A saved graph holding scarce memory must receive CPU instead of joining the end
of an unbounded stream of new preliminary probes after every quantum. Within
an unchanged service class, admission prefers retained regional graphs while
preserving an initial local-probe opportunity. Returned, served excess probes
can yield their CPU slots to those graphs. A singleton class slot still rotates
after a real grant; neither category permanently owns it. In-flight work and
existing class minima remain protected, and queue order is retained within the
selected category.

A second index of possible initial-local requests exposes a late local probe
behind older unallocated direct-regional requests, without scanning the deferred
queue. Actual retained classification uses the published search phase; a fresh
regional request is not a local probe merely because it has allocated no graph.

A consumed host CPU grant is a legitimate yield even when a certified-plane or
other coarse algorithm reports few work units. Worker completion reports that
the existing `PreparationSliceBudget` grant has ended; it creates no new lease.
The previous algorithm-work quantum remains the unbound/synchronous criterion.
This is preparation arbitration, not a global latency guarantee or evidence of
sufficient food production.
