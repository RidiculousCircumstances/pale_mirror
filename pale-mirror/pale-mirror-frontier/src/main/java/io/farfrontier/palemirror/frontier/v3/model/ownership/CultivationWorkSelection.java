package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Shared demand projection and resumable owner selection for field departures. */
public final class CultivationWorkSelection {
    private CultivationWorkSelection() { }

    public static long walkingTicksPerEdge(FrontierRuleset rules, ResidentProfile profile) {
        return Math.max(1, (long) Math.ceil(1 / ResidentWalkingPace.read(rules, profile, LocomotionMode.WALK).blocksPerTick()));
    }

    public static OptionalLong sowingApproachTicks(PedestrianRouteResult route, SurfaceAnchor destination, long ticksPerEdge) {
        if (route.status() != PedestrianRouteResult.Status.FOUND || !route.route().getLast().equals(destination)) return OptionalLong.empty();
        return OptionalLong.of(Math.multiplyExact((long) route.route().size() - 1, ticksPerEdge));
    }

    public record Contact(SubjectId actor, SurfaceAnchor origin, SurfaceAnchor station) { }
    public record Advice(Map<ResourceSiteKind, Long> missing, Map<ResourceSiteKind, Long> immediateMissing, Map<ResourceSiteKind, Long> deadlines,
            Map<ResourceSiteKind, OwnedCropDemand.DeliveryBatch> batches, long atTick) {
        public Advice { missing = Map.copyOf(missing); immediateMissing = Map.copyOf(immediateMissing); deadlines = Map.copyOf(deadlines); batches = Map.copyOf(batches); }
        public static Advice calculate(SettlementManufacturing.Input input) {
            var food = HouseholdFoodDemand.calculate(input.rules(), input.living(), input.activities(), input.stock(), input.tick());
            var production = input.economy().production().orElseThrow();
            return new Advice(OwnedCropDemand.read(input.rules(), food, production.shortfalls(), production.supply()),
                    Map.of(ResourceSiteKind.WHEAT_FIELD, food.wheatSafety()),
                    OwnedCropDemand.deadlines(input.rules(), food, production.supply()), OwnedCropDemand.deliveryBatches(input.rules(), production, food), input.tick());
        }
    }
    public record Person(ResidentAuthorityState authority, ActorBodyOwnerState body, ActorActuationFacts facts, boolean hot, Optional<OwnedWorkEffect.ColdResult> cold, long authorityRevision) { }
    public record Tool(ExactEquipmentState state, EquipmentContainerMove.Source storage, EquipmentContainerMove.Storage returning, boolean hot, boolean cold, boolean canonicalNative) { }
    public record Input(FrontierWorldState geometry, CultivationOwnerState field, SettlementEconomyState economy, List<Person> people, List<Tool> tools,
            ResourceStockState stock, List<ExactEquipmentState> equipment, SettlementActivityState household, Advice demand, Set<Contact> rejectedTools, long tick) { }
    public record Result(Optional<CultivationJob> job, OwnerPreparationOrigin origin, OptionalLong sowingApproachTicks) {
        Result(Optional<CultivationJob> job, OwnerPreparationOrigin origin) { this(job, origin, OptionalLong.empty()); }
    }
    protected sealed interface Choice permits ToolChoice, SowingChoice { Person worker(); SubjectId site(); }
    private record ToolChoice(Person worker, SubjectId site, Tool source, ShipmentEndpoint endpoint) implements Choice { }
    private record SowingChoice(Person worker, SubjectId site, List<ResourceFieldLayout.Cell> cells) implements Choice { }
    public record FieldDeparture(SubjectId site, boolean sowing, boolean deferred) { }

    /** Keep demanded equipped work ahead of optional renewal. For crops with
     * no current demand, prove direct sowing routes before borrowing a tool
     * for another cell. Exhaustion still opens every ordinary fallback. */
    public static List<FieldDeparture> fieldDepartures(List<SubjectId> fields, java.util.function.Predicate<SubjectId> demanded) {
        var ordered = new ArrayList<FieldDeparture>();
        fields.stream().filter(demanded).forEach(site -> ordered.add(new FieldDeparture(site, false, false)));
        fields.stream().filter(demanded.negate()).forEach(site -> ordered.add(new FieldDeparture(site, true, false)));
        fields.stream().filter(demanded.negate()).forEach(site -> ordered.add(new FieldDeparture(site, false, true)));
        fields.stream().filter(demanded).forEach(site -> ordered.add(new FieldDeparture(site, true, true)));
        return List.copyOf(ordered);
    }

    public static class Preparation {
        protected final Input input;
        protected OwnerPreparationOrigin origin;
        protected final List<OwnerAdmissionEvidence> evidence = new java.util.concurrent.CopyOnWriteArrayList<>();
        protected boolean evidenceTruncated;
        private boolean eligible(String reason, CanonicalOwnerId subject, long revision, Map<String, String> facts) {
            if (reason == null) return true;
            var value = new OwnerAdmissionEvidence(subject, revision, reason, facts);
            if (!evidence.contains(value)) {
                long same = evidence.stream().filter(old -> old.reason().equals(reason)
                        && old.facts().getOrDefault("toolReason", "").equals(facts.getOrDefault("toolReason", ""))).count();
                if (evidence.size() < 24 && same < 2) evidence.add(value); else evidenceTruncated = true;
            }
            return eligible(reason);
        }
        protected int eligiblePeople() { return people == null ? -1 : people.size(); }
        protected int fieldCount() { return candidates.size(); }
        List<Person> people;
        private record Pickup(Tool tool, ShipmentEndpoint endpoint) { }
        private record PickupGroup(ShipmentEndpoint endpoint, List<Pickup> alternatives) { }
        private record FieldCandidates(SubjectId site, int ordinal, List<PickupGroup> pickups) { }
        final NavigableMap<Long, FieldCandidates> candidates = new TreeMap<>();
        private record SowingCandidates(SubjectId site, List<ResourceFieldLayout.Cell> cells) { }
        final NavigableMap<Long, SowingCandidates> sowing = new TreeMap<>();
        final Map<ShipmentEndpoint, List<Person>> workersByPickup = new HashMap<>();
        protected long candidateCount, directPriorityEnd, routeOffset;
        protected Map<ResourceSiteKind, Long> cropDemand;
        protected Map<ResourceSiteKind, Long> cropDeadlines;
        protected int person, tool, field;
        protected KnownPedestrianRouteKnowledge knowledge;
        protected volatile FrontierWorldState latestGeometry;
        protected FrontierWorldState geometry;
        protected boolean rejectedRoute;
        private record ToolApproach(SubjectId worker, ShipmentEndpoint endpoint) { }
        private final com.google.common.cache.Cache<ToolApproach, List<SurfaceAnchor>> pickupContacts =
                com.google.common.cache.CacheBuilder.newBuilder().maximumSize(64).build();
        protected PedestrianRouteCandidates<Choice> routes;
        protected String traceGate = "FILTERING";
        protected final Map<String, Long> excluded = new java.util.concurrent.ConcurrentHashMap<>();
        public Map<String, Long> exclusions() { return Map.copyOf(excluded); }
        private boolean eligible(String reason) {
            if (reason == null) return true;
            excluded.merge(reason, 1L, Long::sum); return false;
        }
        private String personReason(Person value) {
            if (!(value.hot() || value.cold().isPresent())) return "WORKER_BODY_UNAVAILABLE";
            if (!value.authority().alive()) return "WORKER_NOT_ALIVE";
            if (!input.economy().permissions().permits(ResidentWorkKind.AGRICULTURE, value.authority().owner().subject())) return "NO_STAFFING_PERMISSION";
            if (value.authority().current().isPresent()) return "WORKER_BUSY";
            if (value.authority().pending().isPresent()) return "AUTHORITY_PENDING";
            if (!value.authority().continuations().isEmpty()) return "WORKER_HAS_CONTINUATION";
            if (input.field().jobs().containsKey(value.authority().owner().subject())) return "WORKER_ALREADY_ASSIGNED";
            if (value.authority().profile().isEmpty()) return "PROFILE_NOT_OBSERVED";
            var readiness = OrdinaryWorkReadiness.admission(input.geometry().bootstrap().ruleset(), input.household(), value.authority().profile().orElseThrow(), input.tick());
            return readiness.permitted() ? null : readiness.reason().name();
        }
        public void bind(OwnerCalculationDependency dependency) {
            origin = new OwnerPreparationOrigin(origin == null ? dependency : origin.selection(), dependency);
        }
        public Preparation(Input input) { this.input = input; geometry = input.geometry(); latestGeometry = geometry; }
        public Optional<Result> advance() {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) {
                geometry = latest; knowledge = null; pickupContacts.invalidateAll();
                if (routes != null) routes.reconsiderDescriptions();
            }
            var home = input.field().owner().subject(); var rules = input.geometry().bootstrap().ruleset();
            if (people == null) {
                cropDemand = input.demand().missing();
                cropDeadlines = input.demand().deadlines();
                people = input.people().stream().filter(value -> eligible(personReason(value), value.authority().owner(), value.authorityRevision(),
                        Map.of("generation", "" + value.authority().generation(), "bodySequence", "" + value.body().sequence(),
                                "hot", "" + value.hot(), "coldVacancy", "" + value.cold().isPresent(), "bodyTravel", "" + value.body().travel().isPresent(), "currentActivity", value.authority().current().map(grant ->
                                    grant.execution().activityKind().name()).orElse("NONE"))))
                        .sorted(Comparator.comparing(value -> value.authority().owner().subject())).toList();
                var ordered = new ArrayList<>(input.field().fields().declarations().keySet().stream().sorted().toList());
                // Every admitted job advances this existing owner sequence. Rotate
                // the next admission so a busy first crop cannot starve a small field.
                if (!ordered.isEmpty()) Collections.rotate(ordered, -Math.floorMod(input.field().workSequence(), ordered.size()));
                // Consumer deadlines survive into raw crop admission. Stable
                // ties keep the existing rotation, without comparing unrelated
                // quantities or a hardcoded crop preference.
                ordered.sort(Comparator.comparing(id -> input.field().fields().declarations().get(id).kind(),
                        OwnedCropDemand.priority(cropDemand, cropDeadlines)));
                collectCandidates(ordered);
                long first = directPriorityEnd > 0 ? directPriorityEnd : candidateCount;
                routes = new PedestrianRouteCandidates<>(first, 4);
                return Optional.empty();
            }
            var result = routes.advance(index -> candidate(routeOffset + index), PreparationSliceBudget.bounded(4));
            if (result.isEmpty()) { traceGate = routes.pendingCount() > 0 ? "ROUTE_PLANNING" : "FILTERING"; return Optional.empty(); }
            if (result.orElseThrow().isEmpty()) {
                if (routeOffset == 0 && directPriorityEnd > 0 && directPriorityEnd < candidateCount) {
                    routeOffset = directPriorityEnd;
                    routes = new PedestrianRouteCandidates<>(candidateCount - routeOffset, 4);
                    return Optional.empty();
                }
                traceGate = "CANDIDATES_EXHAUSTED"; return Optional.of(new Result(Optional.empty(), origin));
            }
            var found = result.orElseThrow().orElseThrow();
            var selected = found.value();
            var worker = selected.worker(); var id = selected.site();
            var destination = found.route().destination().orElseThrow();
            traceGate = "ROUTE_PREPARED";
            var controller = input.field().owner(); var actor = worker.authority().owner().subject();
            var acquire = new ResidentAuthorityChange.Acquire(worker.authority().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE,
                    worker.authority().acceptedSequences().getOrDefault(controller, 0L) + 1), worker.authority().generation(), Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, input.field().jobId(input.field().workSequence() + 1), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
            if (selected instanceof SowingChoice direct) {
                var cell = direct.cells().stream().filter(value -> value.workstation().equals(destination)).findFirst().orElseThrow();
                var work = CultivationWorkReview.sowingWork(input.field(), rules, id, cell.id(), input.tick());
                // A segment alone is not an arrival estimate for the whole
                // sowing trip. Keep the ordinary offer, without a handoff bid.
                var walkingTicks = sowingApproachTicks(found.route(), destination, walkingTicksPerEdge(rules, worker.authority().profile().orElseThrow()));
                return Optional.of(new Result(Optional.of(new CultivationJob(acquire, id, CultivationJob.Phase.ADMITTING, Optional.empty(),
                        Optional.empty(), Optional.of(work), Optional.empty(), Optional.empty(), worker.body().body().location().supportingSurface(),
                        Optional.empty(), input.tick())), origin, walkingTicks));
            }
            var instrumented = (ToolChoice) selected;
            var source = instrumented.source(); var item = source.state(); var endpoint = instrumented.endpoint().withStation(destination);
            var slot = (InventoryCustody.ContainerSlot) item.item().custody();
            var returnEndpoint = source.returning().container().storage().orElseThrow().endpoint();
            var returnSlot = slot.containerId().equals(returnEndpoint.containerId()) ? slot : new InventoryCustody.ContainerSlot(returnEndpoint.containerId(), 0);
            var claim = OwnedFieldEquipmentVisit.reserve(item, grant, endpoint, item.acceptedSequences().getOrDefault(controller, 0L) + 1);
            return Optional.of(new Result(Optional.of(new CultivationJob(acquire, id, CultivationJob.Phase.ADMITTING, claim,
                    new CultivationJob.ToolReturn(returnEndpoint, returnSlot), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    worker.body().body().location().supportingSurface(), Optional.empty(), input.tick())), origin));
        }
        private void collectCandidates(List<SubjectId> fields) {
            if (people.isEmpty()) { eligible("NO_ELIGIBLE_WORKERS"); return; }
            if (fields.isEmpty()) { eligible("NO_DECLARED_FIELDS"); return; }
            if (input.tools().isEmpty()) eligible("NO_OBSERVED_STORED_TOOLS");
            var retained = new HashMap<CanonicalOwnerId, SubjectId>();
            input.field().jobs().values().stream().filter(CultivationJob::retainsToolClaim)
                    .forEach(job -> retained.put(job.toolClaim().target(), job.actor()));
            var bootstrap = input.geometry().bootstrap();
            var pickups = new ArrayList<Pickup>();
            for (var source : input.tools()) {
                var tool = source.state();
                String reason = !(source.hot() || source.cold() || source.canonicalNative()) ? "TOOL_SOURCE_UNAVAILABLE"
                        : tool.retired() ? "TOOL_RETIRED" : tool.nativePending() ? "TOOL_NATIVE_PENDING"
                        : tool.reservation().isPresent() ? "TOOL_RESERVED" : retained.containsKey(tool.owner()) ? "TOOL_RETAINED_BY_ANOTHER_JOB" : null;
                if (!eligible(reason, tool.owner(), tool.revision(), Map.of("item", tool.lastItem().itemKind(), "custody", tool.lastItem().custody().getClass().getSimpleName(),
                        "hot", "" + source.hot(), "cold", "" + source.cold(), "canonicalNative", "" + source.canonicalNative(),
                        "retired", "" + tool.retired(), "nativePending", "" + tool.nativePending(),
                        "reservedBy", tool.reservation().map(value -> value.operation().producer().kind() + "/" + value.operation().producer().subject().value()).orElse("NONE"),
                        "retainedBy", Optional.ofNullable(retained.get(tool.owner())).map(SubjectId::value).orElse("NONE")))) continue;
                EquipmentSourceAccess.pickup(source.storage(), tool.item(), bootstrap)
                        .ifPresentOrElse(endpoint -> pickups.add(new Pickup(source, endpoint)), () -> eligible("TOOL_PICKUP_UNAVAILABLE", tool.owner(), tool.revision(), Map.of("item", tool.lastItem().itemKind())));
            }
            if (pickups.isEmpty()) eligible("NO_AVAILABLE_TOOL_PICKUPS");
            // Identical contacts share route cost, not tool admission. Keep their
            // alternatives until the particular worker's productive rate is known.
            var catalog = bootstrap.ruleset().tools();
            var preferred = Comparator.comparingInt((Pickup pickup) -> catalog.require(pickup.tool().state().item().itemKind()).speedPermille())
                    .thenComparingInt(pickup -> {
                        var item = pickup.tool().state().item();
                        return item.condition().remaining() - catalog.require(item.itemKind()).maintenanceReserve();
                    }).reversed().thenComparing(pickup -> pickup.tool().state().item().id());
            var byCrop = new EnumMap<ResourceSiteKind, List<PickupGroup>>(ResourceSiteKind.class);
            var departures = fieldDepartures(fields, site -> cropDemand.getOrDefault(input.field().fields().declarations().get(site).kind(), 0L) > 0);
            boolean optionalSowing = false;
            for (var departure : departures) {
                var id = departure.site();
                var kind = input.field().fields().declarations().get(id).kind();
                if (departure.deferred() && optionalSowing && directPriorityEnd == 0) directPriorityEnd = candidateCount;
                if (departure.sowing()) {
                    long before = candidateCount;
                    var cells = CultivationStart.sowingCells(input.field(), id, null, Integer.MAX_VALUE);
                    for (int offset = 0; offset < cells.size(); offset += PedestrianRouteRequest.MAX_TARGETS) {
                        var contacts = cells.subList(offset, Math.min(cells.size(), offset + PedestrianRouteRequest.MAX_TARGETS));
                        sowing.put(candidateCount, new SowingCandidates(id, contacts));
                        candidateCount += people.size();
                    }
                    optionalSowing |= !departure.deferred() && candidateCount > before;
                    continue;
                }
                if (!eligible(FieldWorkDemand.available(input.field().fields().cycle(id), cropDemand.getOrDefault(kind, 0L) > 0)
                        ? null : "FIELD_NO_CURRENT_WORK", input.field().owner(), input.field().revision(), Map.of("site", id.value(), "crop", kind.name()))) continue;
                var valid = byCrop.computeIfAbsent(kind, crop -> {
                    var requirements = FieldEquipment.requirements(crop);
                    var byContact = new LinkedHashMap<ShipmentEndpoint, List<Pickup>>();
                    for (var pickup : pickups) {
                        var item = pickup.tool().state(); var checked = requirements.admission(catalog, item.item());
                        var facts = new TreeMap<String, String>(checked.facts()); facts.put("toolReason", checked.reason()); facts.put("crop", crop.name());
                        if (eligible(checked.permitted() ? null : "CROP_TOOL_UNSERVICEABLE", item.owner(), item.revision(), facts))
                            byContact.computeIfAbsent(pickup.endpoint(), ignored -> new ArrayList<>()).add(pickup);
                    }
                    // Boxes may hold many exact tools. For a resident they
                    // share one approach; adoption still claims the actual item.
                    return byContact.entrySet().stream().map(entry -> new PickupGroup(entry.getKey(), entry.getValue().stream()
                            .sorted(preferred).toList())).toList();
                });
                if (!eligible(valid.isEmpty() ? "FIELD_NO_SERVICEABLE_PICKUP" : null)) continue;
                candidates.put(candidateCount, new FieldCandidates(id, candidates.size(), valid));
                candidateCount += (long) people.size() * valid.size();
            }
        }
        private Optional<PedestrianRouteCandidates.Choice<Choice>> candidate(long index) {
            var sowingGroup = sowing.floorEntry(index);
            var toolGroup = candidates.floorEntry(index);
            if (sowingGroup != null && (toolGroup == null || sowingGroup.getKey() > toolGroup.getKey())) {
                var group = sowingGroup; var field = group.getValue();
                var worker = people.get(Math.toIntExact(index - group.getKey()));
                var home = input.field().owner().subject();
                var start = worker.body().body().location().supportingSurface();
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, worker.authority().profile().orElseThrow(), worker.facts(),
                        PedestrianLocalDeparture.interiorPassages(geometry, home, start));
                try {
                    var contacts = field.cells().stream().map(ResourceFieldLayout.Cell::workstation).distinct().filter(knowledge::clearStation).toList();
                    if (contacts.isEmpty()) return Optional.empty();
                    var request = knowledge.localPlaceRequest(home, start, contacts, PedestrianRouteExtent.ACTIVITY_SEGMENT);
                    return Optional.of(new PedestrianRouteCandidates.Choice<>(new SowingChoice(worker, field.site(), field.cells()), request));
                } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    if (unavailable.awaitable()) { traceGate = "NAVIGATION_INPUT_PENDING"; throw unavailable; }
                    eligible("SOWING_ROUTE_UNREACHABLE"); rejectedRoute = true; return Optional.empty();
                }
            }
            // The field and tool predicates are constant for the captured advice.
            // Only usable triples enter the bounded overlap of route requests.
            var group = Objects.requireNonNull(toolGroup);
            long relative = index - group.getKey();
            var pickups = group.getValue().pickups();
            // Give each depot its nearest eligible worker before opening
            // more approaches to the same depot. All pairs remain reachable
            // if short approaches fail; this order grants neither a tool nor a worker.
            person = (int) (relative / pickups.size());
            tool = (int) (relative % pickups.size());
            field = group.getValue().ordinal();
            var id = group.getValue().site();
            var pickup = pickups.get(tool);
            var endpoint = pickup.endpoint();
            var worker = workersByPickup.computeIfAbsent(endpoint, target -> people.stream()
                    .sorted(Comparator.comparingLong(value -> value.facts().location().supportingSurface().manhattanDistance(target.station())))
                    .toList()).get(person);
            var rules = input.geometry().bootstrap().ruleset();
            var checked = new HashSet<Optional<SourceProductionRequest.Use>>();
            var source = pickup.alternatives().stream().filter(value -> {
                var harvest = CultivationProductionRequests.admission(input.stock(), input.field(), id,
                        worker.authority().profile().orElseThrow(), value.tool().state().item(), rules, input.equipment());
                // Lack of harvest allowance still permits useful TILL/SOW work.
                excluded.merge("HARVEST_CHECK_" + harvest.reason().name(), 1L, Long::sum);
                if (!checked.add(harvest.use())) return false;
                var kind = input.field().fields().declarations().get(id).kind();
                return CultivationStart.available(input.field(), input.stock(), id, worker.authority().owner().subject(),
                        cropDemand.getOrDefault(kind, 0L) > 0, harvest);
            }).findFirst().map(Pickup::tool).orElse(null);
            if (source == null) {
                eligible("NO_UNCLAIMED_FIELD_WORK");
                return Optional.empty();
            }
            var home = input.field().owner().subject();
            var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, home, worker.body().body().location().supportingSurface()));
            passages.addAll(ShipmentEndpointComposition.passages(geometry, endpoint));
            knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, worker.authority().profile().orElseThrow(), worker.facts(), passages);
            try {
                var key = new ToolApproach(worker.authority().owner().subject(), endpoint);
                var contacts = pickupContacts.getIfPresent(key);
                if (contacts == null) {
                    contacts = EquipmentSourceAccess.pickupContacts(source.storage(), endpoint)
                            .stream().filter(knowledge::clearStation)
                            .filter(point -> !input.rejectedTools().contains(new Contact(worker.authority().owner().subject(),
                                    worker.body().body().location().supportingSurface(), point))).toList();
                    pickupContacts.put(key, contacts);
                }
                if (contacts.isEmpty()) { eligible("NO_USABLE_PICKUP_CONTACT", source.state().owner(), source.state().revision(),
                        Map.of("worker", worker.authority().owner().subject().value(), "site", id.value())); return Optional.empty(); }
                var request = knowledge.localPlaceRequest(home, worker.body().body().location().supportingSurface(), contacts, PedestrianRouteExtent.ACTIVITY_SEGMENT);
                return Optional.of(new PedestrianRouteCandidates.Choice<>(new ToolChoice(worker, id, source, endpoint), request));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.awaitable()) { traceGate = "NAVIGATION_INPUT_PENDING"; throw unavailable; }
                eligible("PICKUP_ROUTE_UNREACHABLE", worker.authority().owner(), worker.authorityRevision(),
                        Map.of("tool", source.state().owner().subject().value(), "site", id.value())); rejectedRoute = true; return Optional.empty();
            }
        }
    }
}
