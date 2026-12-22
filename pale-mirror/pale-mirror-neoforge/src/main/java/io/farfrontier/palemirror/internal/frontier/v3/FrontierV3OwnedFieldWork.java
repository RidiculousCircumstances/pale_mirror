package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.trace.OwnerAdmissionTrace;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Ready adapter for farmer jobs. Route/worker selection runs on existing owner
 * slices; native contact and immutable owner publications stay in this turn. */
final class FrontierV3OwnedFieldWork {
    private record Person(ResidentAuthorityState authority, ActorBodyOwnerState body, ActorActuationFacts facts, boolean hot, Optional<OwnedWorkEffect.ColdResult> cold, long authorityRevision) { }
    private record Tool(ExactEquipmentState state, EquipmentContainerMove.Source storage, EquipmentContainerMove.Storage returning, boolean hot, boolean cold, boolean canonicalNative) { }
    private record Input(FrontierWorldState geometry, CultivationOwnerState field, SettlementEconomyState economy, List<Person> people, List<Tool> tools,
            ResourceStockState stock, List<ExactEquipmentState> equipment, SettlementActivityState household, FrontierV3OwnedCropDemand.Advice demand, Set<FrontierV3RejectedApproach.Contact> rejectedTools, long tick) { }
    private record ObservedCell(SubjectId site, ResourceFieldLayout.Cell cell) { }
    private record RejectedCell(SubjectId actor, ResourceFieldWorkTarget target, SurfaceAnchor origin) { }
    private record Result(Optional<CultivationJob> job, OwnerPreparationOrigin origin, OptionalLong sowingApproachTicks) {
        Result(Optional<CultivationJob> job, OwnerPreparationOrigin origin) { this(job, origin, OptionalLong.empty()); }
    }
    private sealed interface Choice permits ToolChoice, SowingChoice { Person worker(); SubjectId site(); }
    private record ToolChoice(Person worker, SubjectId site, Tool source, ShipmentEndpoint endpoint) implements Choice { }
    private record SowingChoice(Person worker, SubjectId site, List<ResourceFieldLayout.Cell> cells) implements Choice { }
    record FieldDeparture(SubjectId site, boolean sowing, boolean deferred) { }

    /** Keep demanded equipped work ahead of optional renewal. For crops with
     * no current demand, prove direct sowing routes before borrowing a tool
     * for another cell. Exhaustion still opens every ordinary fallback. */
    static List<FieldDeparture> fieldDepartures(List<SubjectId> fields, java.util.function.Predicate<SubjectId> demanded) {
        var ordered = new ArrayList<FieldDeparture>();
        fields.stream().filter(demanded).forEach(site -> ordered.add(new FieldDeparture(site, false, false)));
        fields.stream().filter(demanded.negate()).forEach(site -> ordered.add(new FieldDeparture(site, true, false)));
        fields.stream().filter(demanded.negate()).forEach(site -> ordered.add(new FieldDeparture(site, false, true)));
        fields.stream().filter(demanded).forEach(site -> ordered.add(new FieldDeparture(site, true, true)));
        return List.copyOf(ordered);
    }

    private static final class Preparation {
        final Input input;
        OwnerPreparationOrigin origin;
        FrontierV3CalculationFuture<?> calculation;
        final List<OwnerAdmissionEvidence> evidence = new java.util.concurrent.CopyOnWriteArrayList<>();
        boolean evidenceTruncated;
        void bind(FrontierV3CalculationFuture<?> future) {
            origin = new OwnerPreparationOrigin(origin == null ? future.identity() : origin.selection(), future.identity());
            calculation = future;
            future.trace(traceScope, Map.of("selectionKey", origin.selectionKey(), "fieldRevision", input.field().revision(),
                    "stockRevision", input.stock().revision(), "capturedTick", input.tick(), "scope", "FIELD_WORKER_ADMISSION",
                    "sources", CultivationProductionRequests.read(input.stock(), input.field()).stream().map(value -> value.id().value()).limit(8).toList()));
        }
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
        List<Person> people;
        private record Pickup(Tool tool, ShipmentEndpoint endpoint) { }
        private record PickupGroup(ShipmentEndpoint endpoint, List<Pickup> alternatives) { }
        private record FieldCandidates(SubjectId site, int ordinal, List<PickupGroup> pickups) { }
        final NavigableMap<Long, FieldCandidates> candidates = new TreeMap<>();
        private record SowingCandidates(SubjectId site, List<ResourceFieldLayout.Cell> cells) { }
        final NavigableMap<Long, SowingCandidates> sowing = new TreeMap<>();
        final Map<ShipmentEndpoint, List<Person>> workersByPickup = new HashMap<>();
        long candidateCount, directPriorityEnd, routeOffset;
        Map<ResourceSiteKind, Long> cropDemand;
        Map<ResourceSiteKind, Long> cropDeadlines;
        int person, tool, field;
        KnownPedestrianRouteKnowledge knowledge;
        volatile FrontierWorldState latestGeometry;
        FrontierWorldState geometry;
        boolean rejectedRoute;
        private record ToolApproach(SubjectId worker, ShipmentEndpoint endpoint) { }
        private final com.google.common.cache.Cache<ToolApproach, List<SurfaceAnchor>> pickupContacts =
                com.google.common.cache.CacheBuilder.newBuilder().maximumSize(64).build();
        PedestrianRouteCandidates<Choice> routes;
        volatile ActivityTrace.Scope traceScope;
        String traceGate = "FILTERING";
        final Map<String, Long> excluded = new java.util.concurrent.ConcurrentHashMap<>();
        Map<String, Long> exclusions() { return Map.copyOf(excluded); }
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
        Preparation(Input input) { this.input = input; geometry = input.geometry(); latestGeometry = geometry; }
        Optional<Result> advance() {
            var result = advanceStep();
            if (ActivityTrace.enabled(traceScope)) {
                var facts = new TreeMap<String, Object>();
                facts.put("resultKey", origin.attempt().resultKey()); facts.put("selectionKey", origin.selectionKey());
                facts.put("evidenceTruncated", evidenceTruncated);
                for (var detail : evidence) ActivityTrace.record(traceScope, null, "admission-exclusion", ActivityTrace.Kind.DECISION,
                        "EXCLUDED", detail.reason(), detail.subject().toString() + "/" + detail.reason(), input.tick(), detail.revision(), "",
                        Map.of("resultKey", origin.attempt().resultKey(), "selectionKey", origin.selectionKey(), "subject", detail.subject().toString(),
                                "subjectRevision", detail.revision(), "predicate", detail.reason(), "observed", detail.facts()));
                facts.put("peopleSeen", input.people().size()); facts.put("peopleEligible", people == null ? -1 : people.size());
                facts.put("toolsSeen", input.tools().size()); facts.put("fields", candidates.size());
                facts.put("exclusions", exclusions()); facts.put("allCandidatesExamined", traceGate.equals("CANDIDATES_EXHAUSTED"));
                facts.put("candidateCount", candidateCount); facts.put("directPriorityEnd", directPriorityEnd); facts.put("routeOffset", routeOffset);
                if (routes != null) facts.put("routes", routes.progress());
                facts.put("personCursor", person); facts.put("fieldCursor", field); facts.put("toolCursor", tool);
                facts.put("routePending", knowledge != null); facts.put("rejectedRoute", rejectedRoute);
                facts.put("cropDemand", cropDemand == null ? Map.of() : cropDemand);
                facts.put("cropDeadlines", cropDeadlines == null ? Map.of() : cropDeadlines);
                ActivityTrace.record(traceScope, result.flatMap(Result::job).map(value -> value.admission().successor()).orElse(null),
                        "field-selection", ActivityTrace.Kind.DECISION, result.isEmpty() ? "PREPARING" : result.orElseThrow().job().isEmpty() ? "NO_CANDIDATE" : "OFFERED",
                        traceGate, "selection", input.tick(), input.field().revision(), "", facts);
            }
            return result;
        }
        private Optional<Result> advanceStep() {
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
                            .filter(point -> !input.rejectedTools().contains(new FrontierV3RejectedApproach.Contact(worker.authority().owner().subject(),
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
    private static final class Home {
        private record WorkBoundary(UUID intent, WorkProgress progress) { }
        private record Delivery(PersistentCultivation.Receipt receipt, long sentTick, long sentNanos, long answeredNanos) { }
        final FrontierV3FairTurn<SubjectId> turns = new FrontierV3FairTurn<>();
        final FrontierV3FairTurn<SubjectId> nativeTurns = new FrontierV3FairTurn<>();
        final Set<SubjectId> readyActors = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final Set<SubjectId> readyNativeActors = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final Set<SubjectId> watchedTools = new HashSet<>();
        final Map<SubjectId, Optional<ToolCapacityImage>> toolImages = new HashMap<>();
        final Map<SubjectId, WorkBoundary> dispatchedWork = new HashMap<>();
        final Map<SubjectId, WorkBoundary> tracedDue = new HashMap<>();
        ActivityTrace.Scope traceScope;
        long visitTick, sentTick;
        Map<SubjectId, CultivationJob> previousJobs = Map.of();
        Map<SubjectId, CultivationSurface> previousSurfaces = Map.of();
        List<SourceProductionRequest> observedSourceRequests = List.of();
        Map<ResourceSiteKind, Long> observedProduced = Map.of();
        Map<SubjectId, WorkCapacityImage> observedWorkCapacity = Map.of();
        long selectionInputsRevision;
        void invalidateCapacity(CultivationOwnerState state) {
            selectionInputsRevision++;
            state.jobs().values().stream().filter(job -> CultivationStart.preparing(job) || job.phase() == CultivationJob.Phase.ACKNOWLEDGE).forEach(job -> {
                selections.remove(job.actor()); markReady(job.actor());
            });
        }
        void sync(CultivationOwnerState state, long tick) {
            readyActors.removeIf(actor -> !state.jobs().containsKey(actor));
            readyNativeActors.removeIf(actor -> !state.jobs().containsKey(actor));
            dispatchedWork.keySet().retainAll(state.jobs().keySet());
            tracedDue.keySet().retainAll(state.jobs().keySet());
            for (var job : state.jobs().values()) {
                if (!job.equals(previousJobs.get(job.actor()))) markReady(job.actor());
                // Source custody can become usable without changing the job.
                // Observe the worker's column/cell, not unrelated field biology.
                job.work().ifPresent(work -> {
                    var before = previousSurfaces.get(job.site()); var after = state.surfaces().get(job.site());
                    var column = ResourceFieldPhysicalSurface.chunkOf(work.cell()); var cell = work.target().cellId();
                    if (after != null && (before == null || !Objects.equals(before.columns().get(column), after.columns().get(column))
                            || !Objects.equals(before.savedGenerations().get(cell), after.savedGenerations().get(cell)))) markReady(job.actor());
                });
                var boundary = boundary(job);
                if (boundary != null && boundary.progress().activeUntilTick() <= tick && !boundary.equals(dispatchedWork.get(job.actor()))) {
                    readyActors.add(job.actor());
                    if (traceScope != null && ActivityTrace.enabled(traceScope) && !boundary.equals(tracedDue.get(job.actor()))) {
                        tracedDue.put(job.actor(), boundary);
                        ActivityTrace.record(traceScope, job.admission().successor(), "field-service", ActivityTrace.Kind.DECISION, "DUE", "LABOUR_DEADLINE", boundary.intent().toString(), tick, state.revision(), "",
                                Map.of("deadline", boundary.progress().activeUntilTick(), "replyPending", delivery != null, "replyDone", delivery != null && delivery.isDone(),
                                        "pendingTicks", delivery == null ? 0 : Math.max(0, tick - sentTick), "jobs", state.jobs().size()));
                    }
                }
            }
            previousJobs = state.jobs();
            previousSurfaces = state.surfaces();
        }
        void observeStock(CultivationOwnerState state, ResourceStockState stock) {
            var requests = CultivationProductionRequests.read(stock, state);
            if (!requests.equals(observedSourceRequests)) {
                observedSourceRequests = requests;
                // Admission is a dependency of the retained chooser, including
                // an empty result prepared before the new crop tranche arrived.
                invalidateCapacity(state);
            }
            var workCapacity = new HashMap<SubjectId, WorkCapacityImage>();
            state.jobs().values().forEach(job -> job.work().ifPresent(work -> workCapacity.put(job.actor(), new WorkCapacityImage(job.equipment().map(value -> value.claim().target().subject()),
                    work.outcome(), job.phase() == CultivationJob.Phase.ACKNOWLEDGE,
                    work.execution().flatMap(CultivationJob.Execution::output).map(value -> value.extraction().output().getFirst().quantity()).orElse(work.expectedOutput()),
                    work.execution().flatMap(CultivationJob.Execution::tool).map(CultivationJob.Tool::use)))));
            if (!workCapacity.equals(observedWorkCapacity) || !state.produced().equals(observedProduced)) {
                observedWorkCapacity = Map.copyOf(workCapacity); observedProduced = state.produced(); invalidateCapacity(state);
            }
            if (currentStockRevision != stock.revision()) {
                currentStockRevision = stock.revision();
                state.jobs().values().stream().filter(job -> job.stock().isPresent()).map(CultivationJob::actor).forEach(readyActors::add);
            }
            if (!CultivationWorkReview.stockVisitAvailable(state, stock)) {
                stockVisitOpen = false;
                return;
            }
            long sequence = stock.accessSequences().getOrDefault(state.owner(), 0L);
            if (!stockVisitOpen || availableStockVisit != sequence) {
                // The next eligible farmer may have already completed labour.
                // An unchanged body/cell cannot announce that another visit closed.
                state.jobs().values().stream().filter(CultivationWorkReview::awaitsStockVisit)
                        .map(CultivationJob::actor).forEach(readyActors::add);
                stockVisitOpen = true;
                availableStockVisit = sequence;
            }
        }
        void markReady(SubjectId actor) { readyActors.add(actor); readyNativeActors.add(actor); }
        void wake(SubjectId actor) { markReady(actor); currentReady.run(); ready.run(); }
        static WorkBoundary boundary(CultivationJob job) {
            return job.phase() == CultivationJob.Phase.WORK ? job.work().filter(work -> work.progress().running())
                    .map(work -> new WorkBoundary(work.intent(), work.progress())).orElse(null) : null;
        }
        OwnerAdmissionDecision admission = new OwnerAdmissionDecision(OwnerAdmissionDecision.State.NOT_EVALUATED,
                "WORKER_ADMISSION_NOT_VISITED", Optional.empty(), 0, Map.of());
        List<SourceProductionRequest.Use> admissionSources = List.of();
        long admissionFieldRevision = -1, admissionStockRevision = -1;
        List<AdmissionReview> lastOwnerAdmissions = List.of();
        Optional<OwnerAdmissionDecision> demandGate = Optional.empty();
        Optional<OwnerAdmissionDecision> lastPreparationOutcome = Optional.empty();
        Optional<PedestrianRouteCandidates.Progress> lastPreparationRoutes = Optional.empty();
        OwnerWait deliveryCondition;
        Preparation preparation;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> planning;
        final PedestrianPreparationWaitIndex.Key key;
        final FrontierV3PreparationContinuation admissionContinuation = new FrontierV3PreparationContinuation();
        OwnerVersionDependency admissionBasis;
        AdmissionFailure admissionFailure;
        void retireAdmission() {
            if (preparation != null && preparation.calculation != null) {
                var measured = preparation.calculation;
                lastCalculation = Map.of("resultKey", measured.identity().resultKey(), "selectionKey", preparation.origin.selectionKey(), "service", measured.service());
                measured.traceStage("RETIRED");
            }
            admissionContinuation.clear(); // Retire before cancellation callbacks.
            FrontierV3ResidentNavigation.releaseNative(key);
            if (planning != null) planning.cancel(false);
            planning = null; preparation = null; admissionBasis = null;
        }
        final FrontierV3OwnedCropDemand demand = new FrontierV3OwnedCropDemand();
        final Runnable ready;
        final Runnable currentReady;
        Home(CanonicalOwnerId owner, Runnable ready, Runnable currentReady) {
            this.ready = ready; this.currentReady = currentReady;
            sourceLeases = new FrontierV3NativeSourceLease(owner, ready);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.subject()),
                    new CommandId("executor:field-selection/" + owner.subject().value().replace(':', '/')));
        }
        CompletableFuture<Delivery> delivery;
        List<CultivationWorkReview.Input> reviewInputs = List.of();
        final Map<ActorExecutionId, OwnerPreparationOrigin> reviewOrigins = new HashMap<>();
        OwnerPreparationOrigin offeredOrigin;
        OptionalLong offeredSowingApproach = OptionalLong.empty();
        Map<String, Object> lastCalculation = Map.of();
        Map<ActorExecutionId, OwnerPreparationOrigin> sentOrigins = Map.of();
        List<OwnerAdmissionEvidence> lastAdmissionEvidence = List.of();
        final FrontierV3FieldSelections.Sessions fieldRules = new FrontierV3FieldSelections.Sessions();
        final Map<SubjectId, FrontierV3FieldSelectionAttempt.Part> selections = new HashMap<>();
        final Map<SubjectId, SelectionFailure> selectionFailures = new HashMap<>();
        FrontierV3FieldSelectionAttempt selecting;
        long selectionCohort;
        long currentStockRevision = -1, availableStockVisit = -1;
        boolean stockVisitOpen;
        final FrontierV3NativeSourceLease sourceLeases;
        java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentCultivation.Receipt>, PersistentCultivation.Command> retry;
        FrontierV3OwnedCargo cargo;
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final Map<RejectedCell, FrontierV3RejectedApproach> rejectedCells = new HashMap<>();
        final Map<FrontierV3RejectedApproach.Contact, FrontierV3RejectedApproach> rejectedTools = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedEquipmentExecutor> equipment = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedEquipmentReceiving> returning = new HashMap<>();
        final Map<SubjectId, ResourceStockColdChange.Transfer> coldStock = new HashMap<>();
        final Map<SubjectId, ResourceStockSourceTransfer> sourceStock = new HashMap<>();
        final Map<SubjectId, UUID> coldWork = new HashMap<>();
        final Map<SubjectId, ColdEquipmentUse.Prepared> coldTools = new HashMap<>();
        final Map<SubjectId, ExactEquipmentChange.SourceTransfer> sourceTools = new HashMap<>();
        Optional<UUID> cancelledTicket = Optional.empty(); UUID cancelledIntent;
        List<ObservedCell> observationCells = List.of(); long observationLand = -1; int observationCursor;
        long nextPlan;
        boolean observationTurn = true, resourceContinuationTurn = true;
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<SubjectId, Home> homes = new HashMap<>();
    FrontierV3OwnedFieldWork(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        FieldWorkRules.prepare();
    }
    OptionalLong nextDeadline(FrontierV3SecurityOwners.CultivationHandle owner, long tick) {
        var home = homes.get(owner.owner.subject()); var state = owner.state().orElse(null);
        if (home == null || state == null) return OptionalLong.empty();
        home.sync(state, tick);
        // The reply owns the next wake. Do not poll an already elapsed labour
        // boundary while its exact current review is still being adopted.
        if (home.delivery != null && !home.delivery.isDone()) return OptionalLong.empty();
        // Admission acquires another resident/tool, not the current stock loan.
        if (home.planning != null && home.planning.isDone()) return OptionalLong.of(tick);
        if (!home.readyActors.isEmpty()) return OptionalLong.of(tick);
        long next = home.demand.pending() ? Long.MAX_VALUE : home.demand.nextRefresh();
        if (home.admission.condition().isPresent() && home.admission.condition().orElseThrow().dependency() instanceof OwnerReviewDependency review
                && review.deadline().isPresent()) next = Math.min(next, review.deadline().getAsLong());
        if (home.demand.ready()) next = tick;
        for (var job : state.jobs().values()) {
            var boundary = Home.boundary(job);
            if (boundary != null && !boundary.equals(home.dispatchedWork.get(job.actor()))) next = Math.min(next, boundary.progress().activeUntilTick());
        }
        return next == Long.MAX_VALUE ? OptionalLong.empty() : OptionalLong.of(next);
    }
    OptionalLong nextCurrentDeadline(FrontierV3SecurityOwners.CultivationHandle owner) {
        var home = homes.get(owner.owner.subject()); var state = owner.state().orElse(null);
        if (home == null || state == null || home.delivery != null) return OptionalLong.empty();
        long next = Long.MAX_VALUE;
        for (var job : state.jobs().values()) {
            var boundary = Home.boundary(job);
            if (boundary != null && currentReady(state, home, job) && !boundary.equals(home.dispatchedWork.get(job.actor()))) next = Math.min(next, boundary.progress().activeUntilTick());
        }
        return next == Long.MAX_VALUE ? OptionalLong.empty() : OptionalLong.of(next);
    }
    void adoptCompleted(ServerLevel level, FrontierV3SecurityOwners.CultivationHandle owner) {
        var home = homes.get(owner.owner.subject()); var resources = bindings.resources().get(owner.owner.subject());
        if (home == null || resources == null || resources.state().isEmpty()) return;
        home.visitTick = level.getGameTime(); home.traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
        adoptAdmissionResult(level, owner, home, resources);
        owner.state().ifPresent(state -> adoptSelections(home, state));
        if (home.delivery != null && home.delivery.isDone()) {
            if (home.delivery.isCompletedExceptionally()) {
                send(home, owner, Objects.requireNonNull(home.retry));
            } else {
                var delivered = home.delivery.join(); var result = delivered.receipt();
                if (home.deliveryCondition != null && home.deliveryCondition.dependency() instanceof OwnerReplyDependency reply)
                    ActivityTrace.record(home.traceScope, null, "field-owner-reply", ActivityTrace.Kind.EVENT, "ADOPTED", "ACTUAL_OWNER_RESPONSE",
                            reply.resultKey(), level.getGameTime(), result.state().revision(), "",
                            Map.of("resultKey", reply.resultKey(), "anyChangeAccepted", result.accepted(),
                                    "responseMillis", Math.max(0, delivered.answeredNanos() - delivered.sentNanos()) / 1_000_000L,
                                    "readyBeforeAdoptionMillis", Math.max(0, System.nanoTime() - delivered.answeredNanos()) / 1_000_000L,
                                    "admissionKeys", home.sentOrigins.keySet().stream().map(key -> "field-admission-review:" + key).limit(8).toList()));
                boolean reviewedAdmission = home.reviewInputs.stream().anyMatch(input -> input.expected().isEmpty()
                        && result.admissions().containsKey(input.actor()) && input.offer().filter(offer -> offer.actor().equals(input.actor())).isPresent());
                if (!result.admissions().isEmpty()) home.lastOwnerAdmissions = home.reviewInputs.stream()
                        .filter(input -> input.expected().isEmpty() && result.admissions().containsKey(input.actor())
                                && input.offer().filter(offer -> offer.actor().equals(input.actor())).isPresent())
                        .map(input -> new AdmissionReview(input.actor(), input.offer().orElseThrow().admission().successor(),
                                admitted(result.admissions().get(input.actor()), result.accepted(input.actor())),
                                Optional.ofNullable(home.sentOrigins.get(input.offer().orElseThrow().admission().successor())))).toList();
                for (var input : home.reviewInputs) input.expected().flatMap(CultivationJob::work).ifPresent(work -> {
                    if (input.expected().orElseThrow().phase() == CultivationJob.Phase.WORK && work.progress().activeUntilTick() <= input.tick()) ActivityTrace.record(home.traceScope, input.expected().orElseThrow().admission().successor(),
                            "field-service", ActivityTrace.Kind.DECISION, "ADOPTED", result.accepted(input.actor()) ? "ACCEPTED" : "NO_CHANGE", work.intent().toString(), level.getGameTime(), result.state().revision(), "",
                            Map.of("sentTick", delivered.sentTick(), "inputTick", input.tick(), "responseMillis", Math.max(0, delivered.answeredNanos() - delivered.sentNanos()) / 1_000_000L,
                                    "adoptionMillis", Math.max(0, System.nanoTime() - delivered.answeredNanos()) / 1_000_000L,
                                    "expectedJobCurrent", input.expected().equals(Optional.ofNullable(result.state().jobs().get(input.actor())))));
                });
                ActivityTrace.record(home.traceScope, null, "field-batch", ActivityTrace.Kind.DECISION, "ADOPTED", "BOUNDED_READY_COHORT", owner.owner.subject().value(),
                        level.getGameTime(), result.state().revision(), "", Map.of("inputs", home.reviewInputs.size(), "accepted", result.reviews().values().stream().filter(Boolean::booleanValue).count()));
                for (var input : home.reviewInputs) if (!result.accepted(input.actor()) && input.selection().isPresent()
                        && input.expected().equals(Optional.ofNullable(result.state().jobs().get(input.actor())))) home.markReady(input.actor());
                home.reviewInputs = List.of(); home.reviewOrigins.clear();
                if (reviewedAdmission && home.admission.state() == OwnerAdmissionDecision.State.OFFERED)
                    home.admission = new OwnerAdmissionDecision(OwnerAdmissionDecision.State.NOT_EVALUATED,
                            "NEXT_WORKER_ADMISSION_NOT_REVIEWED", Optional.empty(), level.getGameTime(), Map.of());
                owner.published(new PersistentCultivation.Projection(result.state().revision(), result.state()));
                if (home.cancelledIntent != null && result.state().jobs().values().stream().flatMap(job -> job.work().stream()).noneMatch(work -> work.intent().equals(home.cancelledIntent))) {
                    home.cancelledTicket.ifPresent(ticket -> FrontierV3OwnedFieldEffect.acknowledge(level, ticket)); home.cancelledTicket = Optional.empty(); home.cancelledIntent = null;
                }
                home.delivery = null; home.deliveryCondition = null; home.retry = null; retireColdTools(home, result.state()); retireColdStock(home, result.state(), resources, level.getGameTime());
                retainSourceLeases(level,home,result.state());
                home.coldWork.forEach(owner::completeColdPreparation); home.coldWork.clear();
                // Requeue changed successors and the unserved remainder of a
                // budget-limited cohort. The reviewed NO_CHANGE worker was
                // removed already, so it cannot create an empty-review spin.
                if (result.accepted() || reviewedAdmission || !home.readyActors.isEmpty()) home.ready.run();
            }
        }
    }
    /** Adopt only the already computed answer. No field observation, candidate
     * capture, route search or new submission may precede this continuation. */
    private Optional<CultivationJob> adoptAdmissionResult(ServerLevel level, FrontierV3SecurityOwners.CultivationHandle owner,
            Home home, FrontierV3SecurityOwners.ResourceHandle resources) {
        if (home.planning == null || !home.admissionContinuation.completed(home.planning)) return Optional.empty();
        var economy = bindings.economies().get(owner.owner.subject()); var state = owner.state().orElse(null);
        if (economy == null || economy.state().isEmpty() || state == null) return Optional.empty();
        var schedule = OrdinaryWorkReadiness.workWindow(bootstrap.ruleset().residentLife(), owner.owner, state.revision(), level.getGameTime());
        if (!schedule.permitted()) {
            rememberAdmission(home, owner, resources, schedule);
            home.retireAdmission(); home.nextPlan = level.getGameTime();
            return Optional.empty();
        }
        var offer = Optional.<CultivationJob>empty();
        var outcome = home.admissionContinuation.read(home.planning);
        if (outcome instanceof FrontierV3PreparationContinuation.Result.Failed<PedestrianRoutePlanning.Prepared<Optional<Result>>> failed) {
            home.admissionFailure = new AdmissionFailure(failed.failure(), home.admissionBasis, home.preparation.geometry);
            home.retireAdmission(); // A failed admission cannot abort current worker reviews.
            rememberAdmission(home, owner, resources, new OwnerAdmissionDecision(OwnerAdmissionDecision.State.FAILED,
                    failed.failure().runtimeRestartRequired() ? "PREPARATION_REQUIRES_RESTART" : "PREPARATION_FAILED",
                    Optional.of(failed.failure().condition()), level.getGameTime(), Map.of()));
            home.ready.run();
        } else {
            var step = ((FrontierV3PreparationContinuation.Result.Completed<PedestrianRoutePlanning.Prepared<Optional<Result>>>) outcome).value();
            if (step.observation().result().isEmpty()) {
                var attempt = home.admissionContinuation.consume(home.planning); home.planning = null;
                var waiting = home.preparation.calculation;
                if (waiting != null) waiting.traceStage("INPUT_SUBSCRIPTION");
                boolean blocked = home.admissionContinuation.awaitInputs(attempt, home.key, step, "FIELD_WORKER_NAVIGATION_INPUT", level.getGameTime(), () -> {
                    if (waiting != null) waiting.traceStage("INPUTS_READY"); home.ready.run();
                });
                if (waiting != null) waiting.traceStage(blocked ? "INPUT_WAIT_REGISTERED" : "RESUBMISSION_READY");
            } else {
                var preparedResult = step.observation().result().orElseThrow();
                home.offeredOrigin = preparedResult.origin();
                home.offeredSowingApproach = preparedResult.sowingApproachTicks();
                var preparedOffer = preparedResult.job();
                offer = preparedOffer.filter(job -> economy.state().orElseThrow().permissions().permits(ResidentWorkKind.AGRICULTURE, job.actor()));
                if (offer.isEmpty()) {
                    home.nextPlan = level.getGameTime() + Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval());
                    String reason = preparedOffer.isPresent() ? "OFFER_STAFFING_CHANGED" : "CANDIDATES_EXHAUSTED";
                    var excluded = home.preparation == null ? Map.<String, Long>of() : home.preparation.exclusions();
                    var declined = new OwnerAdmissionDecision(OwnerAdmissionDecision.State.DECLINED,
                            reason, Optional.of(retryWait(home, state, home.nextPlan, reason)), level.getGameTime(), excluded);
                    home.lastPreparationOutcome = Optional.of(declined);
                    home.lastAdmissionEvidence = List.copyOf(home.preparation.evidence);
                    home.lastPreparationRoutes = home.preparation == null || home.preparation.routes == null ? Optional.empty() : Optional.of(home.preparation.routes.progress());
                    rememberAdmission(home, owner, resources, declined);
                    home.retireAdmission(); home.ready.run();
                }
            }
        }
        return offer;
    }

    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3SecurityOwners.CultivationHandle owner, FrontierV3PhysicalTransitionBudget budget) {
        var economy = bindings.economies().get(owner.owner.subject()); var resources = bindings.resources().get(owner.owner.subject());
        var home = homes.computeIfAbsent(owner.owner.subject(), ignored -> {
            Runnable signal = () -> { bindings.economyReady(owner.owner); ready.run(); };
            var created = new Home(owner.owner, signal, () -> { bindings.economicCompletionReady(owner.owner); ready.run(); });
            bindings.onEquipmentContainerChange(owner.owner, container -> owner.state().stream().flatMap(current -> current.jobs().values().stream())
                    .filter(job -> (job.phase() == CultivationJob.Phase.RETURN_TOOL || job.phase() == CultivationJob.Phase.TO_RETURN_TOOL)
                        && job.toolReturn().endpoint().containerId().equals(container))
                    .forEach(job -> created.wake(job.actor())));
            residents.values().stream().filter(person -> person.declaration().settlementId().equals(owner.owner.subject())).forEach(person -> {
                Runnable addressed = () -> created.wake(person.declaration().id());
                person.onAuthorityChange(owner.owner, addressed);
                person.onBodyChange(owner.owner, () -> {
                    if (owner.state().filter(value -> value.jobs().containsKey(person.declaration().id())).isPresent()) addressed.run();
                });
            });
            owner.cellSelections = () -> selectionObservations(created);
            owner.workerPreparation = () -> admissionObservation(created);
            owner.sourcePursuits = () -> sourcePursuits(owner, created);
            return created;
        });
        home.visitTick = level.getGameTime(); home.traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
        if (owner.state().isEmpty() || economy == null || economy.state().isEmpty() || resources == null || resources.state().isEmpty()) {
            rememberAdmission(home, owner, resources, new OwnerAdmissionDecision(OwnerAdmissionDecision.State.NOT_EVALUATED,
                    owner.state().isEmpty() ? "FIELD_STATE_NOT_OBSERVED" : economy == null || economy.state().isEmpty()
                            ? "ECONOMY_STATE_NOT_OBSERVED" : "STOCK_STATE_NOT_OBSERVED", Optional.empty(), level.getGameTime(), Map.of()));
            return;
        }
        // Adopt the reply once before preparing this finite ready cohort.
        // Completion callbacks themselves do not enqueue an ordinary poll.
        adoptCompleted(level, owner);
        boolean replyOnly = home.delivery != null;
        var state = owner.state().orElseThrow();
        home.sync(state, level.getGameTime());
        home.observeStock(state, resources.state().orElseThrow());
        home.returning.entrySet().removeIf(entry -> {
            var job = state.jobs().get(entry.getKey());
            if (job != null && (job.phase() == CultivationJob.Phase.RETURN_TOOL || job.phase() == CultivationJob.Phase.TO_RETURN_TOOL)) return false;
            entry.getValue().clear(); return true;
        });
        refreshDemand(level, environment, owner, home, resources);
        prepareSelections(level, environment, home, state, resources);
        if (home.cargo == null) home.cargo = new FrontierV3OwnedCargo(owner.owner,
                () -> owner.state().map(value -> value.jobs().keySet()).orElse(Set.of()),
                request -> owner.state().flatMap(value -> Optional.ofNullable(value.jobs().get(request.actorId())))
                    .filter(job -> job.phase() == CultivationJob.Phase.DEPOSIT && job.admission().successor().equals(request.access().activity().execution())
                        && job.stock().filter(use -> use.request().equals(request)).isPresent()).isPresent(),
                resources, bindings, residents, system, home.ready, execution -> home.wake(execution.actorId()));
        home.cargo.advance(level);
        if (home.delivery==null) retainSourceLeases(level,home,state);
        if (home.preparation != null) { if (home.planning == null || home.planning.isDone()) home.preparation.latestGeometry = environment.geometry(); home.preparation.traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject()); }
        home.equipment.values().forEach(executor -> executor.retainNativeSources(level));
        var nativeJobs = state.jobs().values().stream().sorted(Comparator.comparing(CultivationJob::actor)).toList();
        for (var job : nativeJobs) {
            job.equipment().ifPresent(value -> watchTool(home, owner, value.claim().target().subject()));
        }
        CultivationProductionRequests.read(resources.state().orElseThrow(), state).forEach(request ->
                ((CultivationProductionWitness) request.witness()).tools().available().keySet().forEach(id -> watchTool(home, owner, new SubjectId(id))));
        var nativeVisited = new HashSet<SubjectId>();
        if (!nativeJobs.isEmpty()) {
            var job = home.nativeTurns.nextReady(nativeJobs, CultivationJob::actor, value -> home.readyNativeActors.contains(value.actor())).orElseThrow();
            advanceNative(level, environment, owner, home, state, job); nativeVisited.add(job.actor());
        }
        if (replyOnly) return; // This actual reply overlays admission only until adopted.
        retireColdTools(home, state); retireColdStock(home, state, resources, level.getGameTime());
        var resourceActor = state.jobs().values().stream().filter(value -> value.stock().isPresent())
                .map(CultivationJob::actor).min(Comparator.naturalOrder());
        // A revoked/pending grant must pause its already running labour so
        // resident authority can finish an urgent interruption (for example,
        // SAFETY). Another worker's external resource wait cannot hide it.
        var interruptActor = state.jobs().values().stream()
                .filter(value -> value.work().filter(cell -> cell.progress().running()).isPresent())
                .filter(value -> Optional.ofNullable(residents.get(value.actor())).flatMap(FrontierV3ResidentOwners.ResidentHandle::authorityView)
                        .filter(view -> !view.state().permitsActuation(value.admission().successor())).isPresent())
                .map(CultivationJob::actor).min(Comparator.naturalOrder());
        boolean workDue = state.jobs().values().stream().anyMatch(job -> {
            var boundary = Home.boundary(job);
            return boundary != null && boundary.progress().activeUntilTick() <= level.getGameTime()
                    && !boundary.equals(home.dispatchedWork.get(job.actor()));
        });
        if (interruptActor.isEmpty()) {
            if (resourceActor.isPresent() && home.resourceContinuationTurn) {
                var holder = state.jobs().get(resourceActor.orElseThrow());
                // This presentation may be a prerequisite of the holder's own
                // native effect. Keep it, rather than suppressing all observe.
                if (holder.work().isPresent() && observeCell(level, home, owner, state,
                        new ObservedCell(holder.site(), holder.work().orElseThrow().cell()))) {
                    home.resourceContinuationTurn = false;
                    return;
                }
            } else if (resourceActor.isEmpty() && !workDue) {
                // Unrelated HOT field refresh shares the same command lane.
                // Alternate it with work instead of draining every observation
                // before the next resident can make progress.
                boolean observeNow = state.jobs().isEmpty() || home.observationTurn;
                home.observationTurn = !home.observationTurn;
                if (observeNow && observe(level, home, owner, state)) return;
            }
        }
        var scheduleAdmission = OrdinaryWorkReadiness.workWindow(bootstrap.ruleset().residentLife(), owner.owner, state.revision(), level.getGameTime());
        boolean admissionOpen = scheduleAdmission.permitted();
        if (!admissionOpen) {
            rememberAdmission(home, owner, resources, scheduleAdmission);
            home.retireAdmission();
            if (home.admissionFailure == null || !home.admissionFailure.fault().runtimeRestartRequired()) home.admissionFailure = null;
            home.nextPlan = level.getGameTime();
        }
        if (home.admissionFailure != null && !home.admissionFailure.fault().runtimeRestartRequired()) {
            var now = admissionVersions(owner, state, economy.state().orElseThrow(), resources.state().orElseThrow());
            var old = home.admissionFailure;
            if (!old.basis().observed().keySet().equals(now.observed().keySet()) || old.basis().changed(id -> now.observed().getOrDefault(id, -1L))
                    || !KnownPedestrianRouteKnowledge.sameGeometryInputs(old.geometry(), environment.geometry())) home.admissionFailure = null;
        }
        var offer = adoptAdmissionResult(level, owner, home, resources);
        // Preparing the next worker uses a separate budget and creates no claim.
        // A busy cohort should still be able to expand while current labour settles.
        var preparationAdmission = preparationAdmission(home, owner, scheduleAdmission, offer.isPresent(), environment.geometry());
        if (!preparationAdmission.permitted()) rememberAdmission(home, owner, resources, preparationAdmission);
        if (preparationAdmission.permitted()) {
            if (home.preparation == null) {
                var people = new ArrayList<Person>();
                var householdState = bindings.activities().get(owner.owner.subject()).state().orElse(null);
                var captureExclusions = new TreeMap<String, Long>();
                var captureEvidence = new ArrayList<OwnerAdmissionEvidence>();
                for (var declaration : FrontierWorldStateSupport.settlement(bootstrap, owner.owner.subject()).residents()) {
                    var person = residents.get(declaration.id());
                    if (person == null || person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()) {
                        String reason = person == null ? "RESIDENT_NOT_OBSERVED" : person.authorityView().isEmpty() ? "AUTHORITY_NOT_OBSERVED"
                                : person.bodyView().isEmpty() ? "BODY_NOT_OBSERVED" : "ACTUATION_FACTS_NOT_OBSERVED";
                        captureExclusions.merge(reason, 1L, Long::sum);
                        if (captureEvidence.size() < 8) captureEvidence.add(new OwnerAdmissionEvidence(
                                new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, declaration.id()), -1, reason, Map.of()));
                        continue;
                    }
                    var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), declaration.id()));
                    var body = person.bodyView().orElseThrow().state();
                    var cold = body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(vacancy -> new OwnedWorkEffect.ColdResult(body, vacancy)) : Optional.<OwnedWorkEffect.ColdResult>empty();
                    people.add(new Person(person.authorityView().orElseThrow().state(), body, person.actuationFacts().orElseThrow(), entity instanceof Villager && entity.isAlive(), cold, person.authorityView().orElseThrow().sequence()));
                }
                var tools = new ArrayList<Tool>();
                for (var item : bindings.homeEquipment(owner.owner.subject())) {
                    var value = item.state().orElse(null);
                    if (value == null) { captureExclusions.merge("TOOL_STATE_NOT_OBSERVED", 1L, Long::sum); continue; }
                    if (!(value.lastItem().custody() instanceof InventoryCustody.ContainerSlot slot)) {
                        captureExclusions.merge("TOOL_NOT_IN_CONTAINER", 1L, Long::sum);
                        if (captureEvidence.stream().filter(value2 -> value2.reason().equals("TOOL_NOT_IN_CONTAINER")).count() < 2)
                            captureEvidence.add(new OwnerAdmissionEvidence(value.owner(), value.revision(), "TOOL_NOT_IN_CONTAINER",
                                    Map.of("item", value.lastItem().itemKind(), "custody", value.lastItem().custody().toString())));
                        continue;
                    }
                    var storage = bindings.equipmentSources().get(slot.containerId());
                    var returning = EquipmentSourceAccess.returning(bindings.equipmentSources(), value.lastItem());
                    if (storage == null || returning.isEmpty()) {
                        captureExclusions.merge(storage == null ? "TOOL_SOURCE_NOT_OBSERVED" : "TOOL_RETURN_UNAVAILABLE", 1L, Long::sum); continue;
                    }
                    tools.add(new Tool(value, storage, returning.orElseThrow(), resources.state().orElseThrow().sources().hot(slot.containerId()),
                            Optional.ofNullable(resources.state().orElseThrow().sources().containers().get(slot.containerId())).filter(ResourceStockSource::permitsCold).isPresent(),
                            Optional.ofNullable(resources.state().orElseThrow().sources().containers().get(slot.containerId()))
                                .filter(source -> source.phase() == ResourceStockSource.Phase.HOT || source.phase() == ResourceStockSource.Phase.LOADING).isPresent()));
                }
                home.rejectedTools.values().removeIf(value -> value.expired(environment.geometry(), level.getGameTime()));
                home.preparation = new Preparation(new Input(environment.geometry(), state, economy.state().orElseThrow(), List.copyOf(people), List.copyOf(tools),
                        resources.state().orElseThrow(), toolFacts(state, resources.state().orElseThrow()), householdState, home.demand.current().orElseThrow(), Set.copyOf(home.rejectedTools.keySet()), level.getGameTime()));
                home.preparation.excluded.putAll(captureExclusions); home.preparation.evidence.addAll(captureEvidence);
                home.admissionBasis = admissionVersions(owner, state, economy.state().orElseThrow(), resources.state().orElseThrow());
            }
            var preparation = home.preparation; preparation.traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(home.key);
            environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareAssignedSlices(home.key.owner(), home.key.command(), ScheduledExecutionUrgency.ORDINARY,
                    future -> {
                        preparation.bind(future);
                        return () -> FrontierV3ResidentNavigation.captureStep(view, reads, () -> ImmutablePlanningScope.within(preparation::advance));
                    })
                    .ifPresentOrElse(future -> {
                        home.planning = future;
                        home.admissionContinuation.submitted(future, "FIELD_WORKER_PREPARATION", level.getGameTime(), home.currentReady);
                        rememberAdmission(home, owner, resources, deferred(home, "PREPARATION_SUBMITTED", home.admissionContinuation.observation().map(FrontierV3PreparationContinuation.Observation::condition)));
                    }, () -> rememberAdmission(home, owner, resources, deferred(home, "EXECUTOR_ADMISSION_DEFERRED",
                            Optional.of(retryWait(home, state, level.getGameTime() + 1, "EXECUTOR_ADMISSION_DEFERRED")))));
        }

        if (state.jobs().isEmpty() && offer.isEmpty()) return;
        // Give the short shared visit a continuation turn, but retain normal
        // worker turns while it awaits external readiness. Native movement and
        // equipment above advance independently. An urgent labour pause wins.
        boolean resourceTurn = resourceActor.isPresent() && home.resourceContinuationTurn;
        var preferredActor = interruptActor.isPresent() ? interruptActor
                : resourceTurn ? resourceActor : Optional.<SubjectId>empty();
        home.resourceContinuationTurn = !resourceTurn;
        var admissionCandidate = offer.map(CultivationJob::actor);
        var actor = preferredActor.orElseGet(() -> {
            // Paid labour whose clock is finished precedes ordinary reviews.
            // Keep the resource-holder and interruption turns above: they can
            // be prerequisites of this very completion. Fair turns still apply
            // among due workers; a submitted boundary cannot busy-poll itself.
            var actors = state.jobs().values().stream().filter(value -> {
                var due = Home.boundary(value);
                return due != null && due.progress().activeUntilTick() <= level.getGameTime() && !due.equals(home.dispatchedWork.get(value.actor()));
            }).map(CultivationJob::actor).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
            if (actors.isEmpty()) {
                if (offer.filter(job -> preferSowingHandoff(level, environment, home, state, resources.state().orElseThrow(),
                        economy.state().orElseThrow(), job)).isPresent()) return admissionCandidate.orElseThrow();
                actors.addAll(state.jobs().keySet()); admissionCandidate.filter(candidate -> !actors.contains(candidate)).ifPresent(actors::add);
            }
            return home.turns.nextReady(actors, java.util.function.Function.identity(), candidate -> home.readyActors.contains(candidate) || admissionCandidate.filter(candidate::equals).isPresent()).orElseThrow();
        });
        // Snapshot a finite cohort. New callbacks cannot enlarge this pass.
        var remaining = state.jobs().values().stream().filter(value -> home.readyActors.contains(value.actor())
                || Home.boundary(value) != null && Home.boundary(value).progress().activeUntilTick() <= level.getGameTime()
                    && !Home.boundary(value).equals(home.dispatchedWork.get(value.actor())))
                .map(CultivationJob::actor).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        admissionCandidate.filter(value -> !remaining.contains(value)).ifPresent(remaining::add);
        if (!remaining.contains(actor)) remaining.add(actor);
        var inputs = new ArrayList<CultivationWorkReview.Input>();
        var tentative = new HashMap<SubjectId, Set<ResourceFieldLayout.CellId>>();
        var selectedActor = actor;
        do {
            remaining.remove(selectedActor);
            var selectedJob = state.jobs().get(selectedActor);
            if (selectedJob != null && nativeVisited.add(selectedActor)) advanceNative(level, environment, owner, home, state, selectedJob);
            prepareWorker(level, environment, owner, home, state, resources, economy, selectedActor, offer, admissionOpen, inputs, tentative);
            if (home.delivery != null || remaining.isEmpty() || !budget.tryStart()) break;
            // The first current worker has priority. A prepared admission can
            // join the same bounded publication when another turn is available.
            selectedActor = admissionCandidate.filter(remaining::contains).orElseGet(() ->
                    home.turns.nextReady(remaining, java.util.function.Function.identity(), home.readyActors::contains).orElseThrow());
        } while (true);
        if (!inputs.isEmpty()) {
            home.reviewInputs = List.copyOf(inputs);
            ActivityTrace.record(home.traceScope, null, "field-batch", ActivityTrace.Kind.DECISION, "PREPARED", "BOUNDED_READY_COHORT", owner.owner.subject().value(),
                    level.getGameTime(), state.revision(), "", Map.of("inputs", home.reviewInputs.size(), "workDue", workDue,
                            "admission", home.reviewInputs.stream().anyMatch(input -> input.expected().isEmpty())));
            var reviews = home.reviewInputs; var origins = Map.copyOf(home.reviewOrigins);
            send(home, owner, reply -> new PersistentCultivation.ReviewWorks(reviews, origins, reply));
        }
    }
    private void advanceNative(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3SecurityOwners.CultivationHandle owner,
            Home home, CultivationOwnerState state, CultivationJob job) {
            home.readyNativeActors.remove(job.actor());
            Runnable addressed = () -> home.wake(job.actor());
            var item = job.equipment().map(value -> bindings.equipment().get(value.claim().target().subject())).orElse(null);
            if (job.equipment().isPresent() && item == null) return;
            if (item != null) {
                Runnable equipmentReady = () -> owner.state().stream().flatMap(current -> current.jobs().values().stream())
                    .filter(current -> current.equipment().filter(value -> value.claim().target().equals(item.owner)).isPresent()).forEach(current -> home.wake(current.actor()));
                home.equipment.computeIfAbsent(item.owner.subject(), ignored -> new FrontierV3OwnedEquipmentExecutor(item.owner, item.actor, system,
                    FrontierV3OwnedEquipmentSources.source(bindings, item, actor -> Optional.ofNullable(residents.get(actor)).flatMap(FrontierV3ResidentOwners.ResidentHandle::actuationFacts),
                        actor -> FrontierV3OwnedEquipmentSources.canonicalActor(residents.get(actor))), equipmentReady, Duration.ofSeconds(3))).advance(level);
            }
            var resident = residents.get(job.actor());
            if (resident != null && resident.authorityView().flatMap(value -> value.state().current()).filter(value -> value.controller().equals(owner.owner) && value.execution().activityOwnerId().equals(job.id())).isPresent())
                home.navigation.computeIfAbsent(job.actor(), ignored -> new FrontierV3OwnedActivityNavigation(resident, state.owner(),
                    new FrontierV3ResidentBodyActivities(() -> bindings), addressed)).advance(level, environment);
    }
    private static boolean requiresExclusiveReply(CultivationJob job) {
        return job != null && (job.phase() == CultivationJob.Phase.EFFECT && job.work().orElseThrow().completed().isEmpty()
                || job.phase() == CultivationJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().source().access() == CultivationJob.Source.Access.NATIVE);
    }
    private static String missingWorkerObservation(FrontierV3ResidentOwners.ResidentHandle person) {
        if (person == null) return "RESIDENT_NOT_OBSERVED";
        if (person.authorityView().isEmpty()) return "AUTHORITY_NOT_OBSERVED";
        if (person.bodyView().isEmpty()) return "BODY_NOT_OBSERVED";
        if (person.actuationFacts().isEmpty()) return "ACTUATION_FACTS_NOT_OBSERVED";
        return null;
    }
    private void prepareWorker(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3SecurityOwners.CultivationHandle owner,
            Home home, CultivationOwnerState state, FrontierV3SecurityOwners.ResourceHandle resources, FrontierV3SecurityOwners.EconomyHandle economy,
            SubjectId actor, Optional<CultivationJob> offer, boolean admissionOpen, List<CultivationWorkReview.Input> inputs,
            Map<SubjectId, Set<ResourceFieldLayout.CellId>> tentative) {
        home.readyActors.remove(actor);
        var job = state.jobs().get(actor); var offered = offer.orElse(null); var retained = job == null ? offered : job;
        var boundary = job == null ? null : Home.boundary(job);
        if (!inputs.isEmpty() && requiresExclusiveReply(job)) {
            home.wake(actor); return; // A direct native consequence keeps its exclusive owner reply.
        }
        var person = residents.get(actor);
        var missing = missingWorkerObservation(person);
        if (missing != null) {
            if (job == null) refuseOffer(home, owner, resources, missing, state);
            return;
        }
        var authority = person.authorityView().orElseThrow().state(); var body = person.bodyView().orElseThrow().state(); var facts = person.actuationFacts().orElseThrow();
        var tool = retained.equipment().map(value -> bindings.equipment().get(value.claim().target().subject())).orElse(null);
        if (retained.equipment().isPresent() && (tool == null || tool.state().isEmpty())) {
            if (job == null) refuseOffer(home, owner, resources, "TOOL_STATE_NOT_OBSERVED", state);
            return;
        }
        if (job == null && !state.fields().declarations().containsKey(retained.site())) {
            refuseOffer(home, owner, resources, "FIELD_REMOVED", state); return;
        }
        if (job == null && authority.profile().isEmpty()) {
            refuseOffer(home, owner, resources, "PROFILE_NOT_OBSERVED", state); return;
        }
        var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor)); var hot = Optional.<ActorActuationId>empty();
        var binding = body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor)); var grant = retained.activeGrant(authority).orElse(null);
        if (entity instanceof Villager nativeBody && grant != null && binding != null) {
            var actuation = new ActorActuationId(new ActorBodyId(actor, binding.authorityEpoch()), grant.execution());
            if (FrontierV3ActorActuation.current(facts, actuation, nativeBody)) hot = Optional.of(actuation);
        }
        var coldActor = hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(vacancy -> new OwnedWorkEffect.ColdResult(body, vacancy)) : Optional.<OwnedWorkEffect.ColdResult>empty();
        var arrival = Optional.<ActorStationArrival>empty();
        if (job != null && job.goal().isPresent() && hot.isPresent() && entity instanceof Villager nativeBody && FrontierV3SemanticMovement.arrived(level, nativeBody, job.goal().orElseThrow()))
            arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), job.goal().orElseThrow()));
        var selection = Optional.<ResourceFieldWorkTarget>empty();
        int waitingCells = 0;
        var demandAdvice = home.demand.current();
        var harvestDemand = demandAdvice.map(value -> value.missing().getOrDefault(state.fields().declarations().get(retained.site()).kind(), 0L) > 0).orElse(false);
        var cropKind = state.fields().declarations().get(retained.site()).kind();
        var consumerBatch = demandAdvice.map(value -> value.batches().get(cropKind)).orElse(new OwnedCropDemand.DeliveryBatch(64, 64));
        boolean atWorkBoundary = job != null && (job.phase() == CultivationJob.Phase.SELECT_CELL || job.phase() == CultivationJob.Phase.SELECT_STORE) && job.stock().isEmpty();
        var currentStock = resources.state().orElseThrow();
        var currentTools = toolFacts(state, currentStock);
        var item = tool == null ? null : tool.state().orElseThrow();
        var harvestAdmission = item == null ? new CultivationProductionRequests.Admission(Optional.empty(), CultivationProductionRequests.AdmissionReason.TOOL_UNAVAILABLE, 0, 0, 0)
                : CultivationProductionRequests.admission(currentStock, state, retained.site(), authority.profile().orElseThrow(), item.item(), bootstrap.ruleset(), currentTools);
        boolean harvestAdmitted = harvestDemand && harvestAdmission.use().isPresent();
        long harvestCellLimit = harvestAdmitted ? harvestAdmission.cellIdLimit() : 0;
        var household = bindings.activities().get(owner.owner.subject()).state().orElse(null);
        var readiness = OrdinaryWorkReadiness.admission(bootstrap.ruleset(), household, authority.profile().orElseThrow(), level.getGameTime());
        boolean ordinary = readiness.permitted();
        if (ordinary && demandAdvice.isEmpty() && job != null && job.toolRequest().isEmpty()
                && (job.phase() == CultivationJob.Phase.TO_TOOL || job.phase() == CultivationJob.Phase.TAKE_TOOL)
                && tool.state().orElseThrow().bodyCustodyReleased(actor)
                && economy.state().orElseThrow().permissions().permits(ResidentWorkKind.AGRICULTURE, actor)) return;
        OwnedCropDemand.Dispatch dispatch = null;
        CultivationWorkReview.FieldBoundary nextBoundary = null;
        if (atWorkBoundary) {
            dispatch = OwnedCropDemand.dispatch(state, currentStock, resources.sources.values().stream().map(ResourceStockGenesis.Source::container).toList(),
                    cropKind, consumerBatch, actor, Set.of(), bindings.logistics().get(state.owner().subject()).state().map(value -> List.copyOf(value.jobs().values())).orElse(List.of()));
            // Missing advice must not retire a worker while the crop could still be needed.
            nextBoundary = CultivationWorkReview.fieldBoundary(bootstrap.ruleset(), state, job, economy.state().orElseThrow(), item,
                    currentStock, ordinary, demandAdvice.isEmpty() || harvestDemand, dispatch.quantity());
        }
        if (nextBoundary == CultivationWorkReview.FieldBoundary.SELECT_CELL && admissionOpen) {
            // Existing effects and transfers settle without this advice. Only
            // starting the next cell waits for the first ordinary demand slice.
            if (demandAdvice.isEmpty()) return;
            var cycle = state.fields().cycle(job.site()); var occupied = state.jobs().values().stream().filter(value -> !value.actor().equals(actor)).flatMap(value -> value.work().stream())
                    .filter(value -> value.target().siteId().equals(job.site())).map(value -> value.target().cellId()).collect(java.util.stream.Collectors.toSet());
            occupied.addAll(tentative.getOrDefault(job.site(), Set.of()));
            var origin = body.body().location().supportingSurface();
            var local = localRenewal(home, state, job, cycle, origin, occupied);
            waitingCells = occupied.size();
            var preparedPart = home.selections.remove(actor);
            var prepared = preparedPart == null ? null : preparedPart.choice();
            if (local.isPresent()) {
                selection = local;
                ActivityTrace.record(home.traceScope, job.admission().successor(), "field-cell-adoption", ActivityTrace.Kind.DECISION,
                        "LOCAL_RENEWAL", "AT_ADMITTED_SEEDBED", job.site().value(), level.getGameTime(), state.revision(), "",
                        Map.of("cell", local.orElseThrow().cellId().value()));
            } else {
                if (prepared == null && home.selecting != null && home.selecting.actors().contains(actor) && !home.selecting.published(actor)) return;
                var rejection = prepared == null ? Optional.of("NOT_PREPARED") : !FrontierV3FieldSelectionAttempt.applies(preparedPart.expected().job(), job)
                        ? Optional.of("JOB_CHANGED") : !preparedPart.expected().adviceCurrent(job, home.selectionInputsRevision)
                        ? Optional.of("SELECTION_INPUTS_CHANGED") : prepared.rejection(cycle, body.body().location().supportingSurface(), harvestAdmitted, harvestCellLimit, occupied);
                if (rejection.isPresent()) {
                    ActivityTrace.record(home.traceScope, job.admission().successor(), "field-cell-adoption", ActivityTrace.Kind.DECISION,
                            "RETRY", rejection.orElseThrow(), job.site().value(), level.getGameTime(), state.revision(), "", Map.of(
                                    "origin", body.body().location().supportingSurface().toString(), "preparedOrigin", prepared == null ? "" : prepared.request().origin().toString(),
                                    "target", prepared == null ? "" : prepared.target().map(Object::toString).orElse("NONE"),
                                    "phase", job.phase().name(), "occupied", occupied.size()));
                    // A preparation is advice, never a reservation. Another worker
                    // can finish/take this cell while the finite cohort is computing.
                    home.wake(actor); return;
                }
                if (ActivityTrace.enabled(home.traceScope)) ActivityTrace.record(home.traceScope, job.admission().successor(),
                        "field-cell-preparation", ActivityTrace.Kind.DECISION, "CHOICE_USED", "CURRENT_COHORT",
                        preparedPart.dependency().resultKey(), level.getGameTime(), state.revision(), "",
                        Map.of("selected", prepared.target().isPresent()));
                selection = prepared.target();
                var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
                if (ActivityTrace.enabled(scope)) {
                    var factsForRules = new TreeMap<String, Object>();
                    factsForRules.put("sowEligible", prepared.sowEligible()); factsForRules.put("harvestEligible", prepared.harvestEligible()); factsForRules.put("occupied", waitingCells);
                    factsForRules.put("matureRemaining", prepared.mature()); factsForRules.put("preferred", prepared.reason()); factsForRules.put("missing", prepared.request().demand().missing());
                    factsForRules.put("immediateMissing", prepared.request().demand().immediateMissing()); factsForRules.put("deadlineTicks", prepared.request().demand().deadlineTicks());
                    factsForRules.put("preparedOffThread", true); factsForRules.put("preparedBeforePreviousClose", preparedPart.expected().job().phase() == CultivationJob.Phase.ACKNOWLEDGE);
                    factsForRules.put("harvestAdmission", harvestAdmission.reason().name()); factsForRules.put("actualRate", harvestAdmission.actualRate());
                    factsForRules.put("quotedRate", harvestAdmission.quotedRate()); factsForRules.put("tool", item == null ? "" : item.item().id().value());
                    factsForRules.put("harvestCellLimit", prepared.request().harvestCellLimit());
                    factsForRules.put("layoutRevision", cycle.layout().revision()); factsForRules.put("layoutCellLimit", cycle.layout().nextCellId());
                    factsForRules.put("harvestSource", harvestAdmission.use().map(use -> use.id().value()).orElse(""));
                    factsForRules.put("origin", prepared.request().origin().support().toString());
                    factsForRules.put("priorJobPhase", preparedPart.expected().job().phase().name());
                    prepared.target().ifPresent(target -> {
                        factsForRules.put("selectedCellId", target.cellId().value());
                        factsForRules.put("selectedWorkstation", cycle.layout().cell(target.cellId()).orElseThrow().workstation().support().toString());
                    });
                    ActivityTrace.record(scope, job.admission().successor(), "field-rules", ActivityTrace.Kind.DECISION, "ELIGIBLE", "INDEPENDENT_CELL_FACTS", job.site().value(),
                            level.getGameTime(), state.revision(), "", factsForRules);
                }
            }
        }
        var action = Optional.<ExactEquipmentChange>empty();
        var navigator = home.navigation.get(actor);
        var returnDestination = Optional.<CultivationJob.ToolReturn>empty();
        if (job != null && grant != null && (job.phase() == CultivationJob.Phase.RETURN_TOOL || job.phase() == CultivationJob.Phase.TO_RETURN_TOOL)
                && job.toolRequest().isEmpty() && !item.nativePending() && item.item().custody().equals(new InventoryCustody.Actor(actor))) {
            var available = FrontierV3OwnedEquipmentTransactions.receiverAvailable(level, bindings, resources, item, job.toolReturn().endpoint(), hot.isPresent());
            ActivityTrace.record(home.traceScope, job.admission().successor(), "field-tool-return", ActivityTrace.Kind.DECISION,
                    available.map(space -> space ? "READY" : "RESELECTING").orElse("WAITING"), "RECEIVER_CAPACITY", job.toolReturn().endpoint().containerId().value(),
                    level.getGameTime(), state.revision(), hot.isPresent() ? "HOT" : "COLD", Map.of("item", item.owner().subject().value()));
            if (FrontierV3OwnedEquipmentReceiving.needsReselection(available,
                    navigator == null ? Optional.empty() : navigator.movementFailure(environment.geometry()))) {
                var receiving = home.returning.computeIfAbsent(actor, ignored -> new FrontierV3OwnedEquipmentReceiving(() -> home.wake(actor)));
                if (navigator != null) navigator.routeRefusal(environment.geometry()).ifPresent(value -> receiving.rejectContact(value, environment.geometry(), level.getGameTime()));
                var replacement = receiving.advanceAvailable(level, environment, bindings, resources, grant, authority.profile().orElseThrow(), facts, item, hot.isPresent(), level.getGameTime());
                returnDestination = replacement.map(endpoint -> new CultivationJob.ToolReturn(endpoint, new InventoryCustody.ContainerSlot(endpoint.containerId(), 0)));
            } else {
                var prior = home.returning.remove(actor); if (prior != null) prior.clear();
            }
        }
        boolean mayTakeTool = job == null || job.phase() != CultivationJob.Phase.TAKE_TOOL
                || ordinary && economy.state().orElseThrow().permissions().permits(ResidentWorkKind.AGRICULTURE, actor)
                && CultivationStart.available(state, currentStock, job.site(), actor, harvestDemand, harvestAdmission);
        if (job != null && mayTakeTool && OwnedFieldEquipmentVisit.requiresTransfer(job, item) && arrival.isPresent() && hot.isPresent()) {
            boolean taking = job.phase() == CultivationJob.Phase.TAKE_TOOL;
            var endpoint = taking ? job.toolClaim().source() : job.toolReturn().endpoint(); var storage = bindings.equipmentSources().get(endpoint.containerId());
            var slot = taking && item.item().custody() instanceof InventoryCustody.ContainerSlot value ? Optional.of(value) : Optional.<InventoryCustody.ContainerSlot>empty();
            if (!taking && storage != null) {
                var position = storage.surface().position(); var physical = FrontierV3FixedContainerProviders.inspect(level, new BlockPos(position.x(), position.y(), position.z()), storage.container()).orElse(null);
                if (physical != null && physical.declared()) for (int index = 0; index < physical.inventory().getContainerSize();
                        index++) if (physical.inventory().getItem(index).isEmpty()) { slot = Optional.of(new InventoryCustody.ContainerSlot(endpoint.containerId(), index)); break; }
            }
            if (storage != null && slot.isPresent()) action = Optional.of(OwnedFieldEquipmentVisit.transfer(item, grant, job.toolClaim().operation(), hot.orElseThrow(), endpoint, slot.orElseThrow(), storage.custody(),
                    new FixedPosition(new FixedScalar(Math.round(entity.getX() * FixedScalar.SCALE)), new FixedScalar(Math.round(entity.getY() * FixedScalar.SCALE)), new FixedScalar(Math.round(entity.getZ() * FixedScalar.SCALE))),
                    taking ? PhysicalIntentKind.EQUIPMENT_ISSUE : PhysicalIntentKind.EQUIPMENT_RETURN, item.acceptedSequences().getOrDefault(owner.owner, 0L) + 1, level.getGameTime()));
        }
        if (job != null && mayTakeTool && OwnedFieldEquipmentVisit.requiresTransfer(job, item)
                && grant != null && coldActor.isPresent()) {
            action = coldTool(job, grant, item, resources, coldActor.orElseThrow()).map(value -> (ExactEquipmentChange) value);
            if (action.isEmpty()) {
                boolean taking = job.phase() == CultivationJob.Phase.TAKE_TOOL;
                var endpoint = taking ? job.toolClaim().source() : job.toolReturn().endpoint();
                var executor = home.equipment.get(item.owner().subject());
                if (executor != null) action = executor.prepareSourceTransfer(level, item, job.toolClaim(), grant,
                        new ResourceStockColdChange.Actor(body, coldActor.orElseThrow().vacancy()), endpoint, taking, ServiceAccessDemand.Kind.FIELD_HARVEST,
                        () -> owner.state().flatMap(current -> Optional.ofNullable(current.jobs().get(actor)))
                            .filter(current -> current.id().equals(job.id()) && current.phase() == job.phase() && current.toolClaim().equals(job.toolClaim())
                                && current.toolRequest().filter(request -> !(request instanceof ExactEquipmentChange.SourceTransfer transfer)
                                    || !transfer.activity().equals(grant) || !transfer.endpoint().equals(endpoint) || !transfer.expectedItem().equals(item.item())).isEmpty())
                            .isPresent()).map(value -> (ExactEquipmentChange) value);
            }
        }
        if (job != null && job.phase() == CultivationJob.Phase.WORK && job.work().filter(value -> value.progress().running() && value.progress().activeUntilTick() > level.getGameTime()).isPresent()
                && hot.filter(value -> value.execution().equals(job.admission().successor())).isPresent() && arrival.isPresent() && entity instanceof Villager nativeBody) {
            var crop = job.work().orElseThrow().cell().crop();
            FrontierV3WorkPresentation.face(nativeBody, new net.minecraft.world.phys.Vec3(crop.x() + .5, crop.y() + .5, crop.z() + .5));
            FrontierV3WorkPresentation.pulse(nativeBody, io.farfrontier.palemirror.internal.network.ResidentWorkGesture.CULTIVATE);
        }
        if (job != null && job.phase() == CultivationJob.Phase.EFFECT && job.work().orElseThrow().completed().isEmpty()) {
            var outcome = FrontierV3OwnedFieldEffect.apply(level, state, job, person, item, resources.state().orElseThrow());
            if (outcome.completed().isPresent()) {
                var completed = outcome.completed().orElseThrow();
                long completedAt = level.getGameTime();
                send(home, owner, reply -> new PersistentCultivation.WorkCompleted(job, completed, completedAt, reply));
            } else if (outcome.unused()) {
                home.cancelledTicket = outcome.ticket(); home.cancelledIntent = job.work().orElseThrow().intent();
                long cancelledAt = level.getGameTime();
                send(home, owner, reply -> new PersistentCultivation.WorkCancelled(job, cancelledAt, reply));
            }
            return;
        }
        if (job != null && job.phase() == CultivationJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().source().access()==CultivationJob.Source.Access.NATIVE) {
            job.work().orElseThrow().completed().orElseThrow().effect().nativeResult().ifPresent(value -> FrontierV3OwnedFieldEffect.acknowledge(level, value.ticket()));
            long acknowledgedAt = level.getGameTime();
            send(home, owner, reply -> new PersistentCultivation.NativeAcknowledged(job, acknowledgedAt, reply));
            return;
        }
        // Preview the same bounded clock as the owner. Finishing a previously
        // earned effect is independent of permission to start more labour.
        var completedPreview = job != null && job.phase() == CultivationJob.Phase.WORK
                ? job.work().orElseThrow().progress().pause(level.getGameTime()) : null;
        boolean completedLabour = completedPreview != null && completedPreview.complete();
        var traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
        // Current attended native work owns readiness demand for its exact
        // source. The engine schedules FULL asynchronously; ticket presence
        // never grants source access or authorizes the effect.
        if ((ordinary || completedLabour) && job != null && OwnedFieldColdWork.retainsNativeSource(state, job,
                Optional.ofNullable(grant).filter(value -> authority.permitsActuation(value.execution())), Optional.of(body))) {
            var work = job.work().orElseThrow(); var soil = work.cell().soil().support(); var crop = work.cell().crop();
            boolean available = home.sourceLeases.request(level, work.intent(), List.of(new BlockPos(soil.x(), soil.y(), soil.z()), new BlockPos(crop.x(), crop.y(), crop.z())), () -> home.wake(actor));
            if (ActivityTrace.enabled(traceScope)) ActivityTrace.record(traceScope, job.admission().successor(), "field-source-executor", ActivityTrace.Kind.DECISION,
                    available ? "AVAILABLE" : "PENDING", "CURRENT_WORK_FOOTPRINT", work.intent().toString(), level.getGameTime(), state.revision(), "NATIVE_SOURCE",
                    Map.of("labourRunning", work.progress().running(), "labourComplete", work.progress().complete(),
                            "sourceResidence", state.surfaces().get(job.site()).columns().get(ResourceFieldPhysicalSurface.chunkOf(work.cell())).residence().name(),
                            "jobPhase", job.phase().name()));
        }
        var effect = Optional.<CultivationJob.Execution>empty();
        // Pure preview only. Input.expected remains the original job; its owner
        // independently accrues the same labour and validates every effect guard.
        if (completedLabour && grant != null) {
            var preview = job.transition(job.phase(), job.toolRequest(), Optional.of(job.work().orElseThrow().labour(completedPreview)),
                    job.stock(), job.delivery(), job.release(), level.getGameTime());
            if (hot.isPresent() && arrival.isPresent() && entity instanceof Villager nativeBody)
                effect = FrontierV3OwnedFieldEffect.prepare(level, bootstrap, state, preview, grant, hot.orElseThrow(), item, resources.state().orElseThrow(), nativeBody, bindings.landSurveys());
            if (coldActor.isPresent()) {
                var source = state.surfaces().get(job.site()); var cycle = state.fields().cycle(job.site());
                if (source != null) effect = OwnedFieldColdWork.prepare(bootstrap, state, preview, grant, item, resources.state().orElseThrow(), coldActor.orElseThrow(),
                        source.permitsCold(cycle, job.work().orElseThrow().target().cellId()) ? CultivationJob.Source.Access.DETACHED : CultivationJob.Source.Access.NATIVE,
                        bindings.landSurveys());
            }
        }
        if(effect.filter(value -> value.source().access()==CultivationJob.Source.Access.NATIVE).isPresent()) {
            var work=job.work().orElseThrow();var soil=work.cell().soil().support();var crop=work.cell().crop();
            if(!home.sourceLeases.acquire(level,work.intent(),List.of(new BlockPos(soil.x(),soil.y(),soil.z()),new BlockPos(crop.x(),crop.y(),crop.z()))))effect=Optional.empty();
        }
        if (ActivityTrace.enabled(traceScope)) {
            var detail = readiness.observe(bootstrap.ruleset(), authority.profile().orElseThrow(), currentStock.resources(),
                    resources.sources.values().stream().map(ResourceStockGenesis.Source::container).toList(), level.getGameTime());
            ActivityTrace.record(traceScope, retained.admission().successor(), "work-eligibility", ActivityTrace.Kind.DECISION,
                    ordinary ? "PERMITTED" : "NOT_PERMITTED", "ACTUAL_REVIEW_INPUT", actor.value(), level.getGameTime(), state.revision(), hot.isPresent() ? "HOT" : coldActor.isPresent() ? "COLD" : "UNOBSERVED",
                    Map.of("window", readiness.member().isPresent() ? readiness.window().name() : "NO_HOUSEHOLD", "hungry", readiness.checked() ? Boolean.toString(detail.hungry()) : "NOT_CHECKED",
                            "foodStockAbsent", detail.hungry() ? Boolean.toString(detail.foodStockAbsent()) : "NOT_CHECKED", "stockRevision", currentStock.revision()));
        }
        var deposit = nextBoundary == CultivationWorkReview.FieldBoundary.DELIVER
                ? home.cargo.destination(level, environment, new FrontierV3OwnedCargo.Job(job.admission(), job.cargoAccount(), List.of(job.returnTo()), true),
                coldActor.isPresent()).order() : Optional.<ActorContainerItemOrder>empty();
        var transfer = job != null && job.phase() == CultivationJob.Phase.DEPOSIT && hot.isPresent() && arrival.isPresent()
                && job.stock().filter(value -> value.request() instanceof ResourceStockChange.Borrow && resources.state().orElseThrow().accepted(value.request())).isPresent()
                    ? home.cargo.step(level, job.delivery().orElseThrow(), hot.orElseThrow(), body.sequence()) : Optional.<ActorItemTransferStep>empty();
        var coldTransfer = Optional.<ResourceStockColdChange.Transfer>empty();
        var sourceTransfer = Optional.<ResourceStockSourceTransfer>empty();
        boolean sourceUnavailable = false;
        if (job != null && job.phase() == CultivationJob.Phase.DEPOSIT && grant != null && coldActor.isPresent() && body.body().location().supportingSurface().equals(job.delivery().orElseThrow().station())
                && job.stock().filter(value -> value.request() instanceof ResourceStockChange.Borrow && resources.state().orElseThrow().accepted(value.request())).isPresent()) {
            var order = job.delivery().orElseThrow(); var source = resources.state().orElseThrow().sources().containers().get(order.containerEndpoint().containerId());
            var access = job.stock().orElseThrow().access();
            if (source != null && !source.permitsCold()) {
                var preparation=home.cargo.sourceTransfer(level,access,order,
                    new ResourceStockColdChange.Actor(body,coldActor.orElseThrow().vacancy()),
                    () -> owner.state().flatMap(current -> Optional.ofNullable(current.jobs().get(actor)))
                        .filter(current -> current.phase() == CultivationJob.Phase.DEPOSIT && current.admission().successor().equals(access.activity().execution())
                            && current.delivery().equals(Optional.of(order)) && current.stock().map(CultivationJob.Stock::access).equals(Optional.of(access))).isPresent());
                sourceTransfer=preparation.request(); sourceUnavailable=preparation.unavailable();
            }
            if (source != null && source.permitsCold()) {
                var capacity = FrontierV3ColdStorageCapacity.capture(bindings, resources, source, order.portion().itemKind());
                if (capacity.isPresent()) coldTransfer = Optional.of(new ResourceStockColdChange.Transfer(resources.owner, new OwnerOperationId(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                        resources.state().orElseThrow().operationSequences().getOrDefault(new ResourceStockState.Requester(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                        job.stock().orElseThrow().access(), new ResourceStockColdChange.Actor(body, coldActor.orElseThrow().vacancy()), order, source, capacity));
            }
        }
        boolean deliveryRouteRejected = job != null && job.phase() == CultivationJob.Phase.TO_STORE && navigator != null
                && navigator.movementFailure(environment.geometry()).filter(status -> status == PedestrianRouteResult.Status.NO_PATH).isPresent();
        if (deliveryRouteRejected) home.cargo.rejectedContact(job.delivery().orElseThrow(), environment.geometry());
        boolean unavailable = sourceUnavailable || deliveryRouteRejected || job != null && job.phase() == CultivationJob.Phase.DEPOSIT && hot.isPresent() && arrival.isPresent()
                && job.stock().filter(value -> value.request() instanceof ResourceStockChange.Borrow && resources.state().orElseThrow().accepted(value.request())).isPresent() && transfer.isEmpty();
        if (sourceUnavailable) home.cargo.rejected(job.delivery().orElseThrow(), level.getGameTime(), bootstrap.ruleset());
        int dispatchBatch = consumerBatch.minimum();
        if (atWorkBoundary) {
            dispatchBatch = dispatch.quantity();
            if (ActivityTrace.enabled(traceScope)) {
                var pocket = currentStock.resources().accounts().get(job.cargoAccount());
                int held = pocket == null ? 0 : currentStock.resources().unclaimedQuantity(pocket.id(), state.owner().subject(), cropKind.resourceKind());
                ActivityTrace.record(traceScope, retained.admission().successor(), "field-dispatch", ActivityTrace.Kind.DECISION,
                        job.phase().name(), "CURRENT_CONSUMER_BUFFER", retained.id().value(), level.getGameTime(), state.revision(), "",
                        Map.of("crop", cropKind.name(), "consumerBatch", consumerBatch.minimum(), "desiredBuffer", dispatch.desiredBuffer(), "committed", dispatch.committed(), "stored", dispatch.stored(), "downstream",
                            dispatch.downstream(), "producerCargo", dispatch.producerCargo(), "dispatchBatch", dispatchBatch,
                            "actorCargo", held, "jobPhase", job.phase().name()));
            }
        }
        var unreachable = Optional.<ResourceFieldWorkTarget>empty();
        if (job != null && job.phase() == CultivationJob.Phase.TO_CELL && navigator != null
                && job.work().filter(work -> work.execution().isEmpty() && work.completed().isEmpty()
                    && !work.progress().running() && work.progress().completedMilliWork() == 0).isPresent()
                && navigator.movementFailure(environment.geometry()).filter(status -> status == PedestrianRouteResult.Status.NO_PATH).isPresent()) {
            var target = job.work().orElseThrow().target();
            var origin = body.body().location().supportingSurface();
            var footprint = KnownPedestrianRouteKnowledge.geometryFootprint(List.of(origin, job.goal().orElseThrow()), 3);
            long until = SettlementDailySchedule.from(bootstrap.ruleset().residentLife()).nextWindowBoundaryAfter(level.getGameTime());
            home.rejectedCells.put(new RejectedCell(actor, target, origin), new FrontierV3RejectedApproach(environment.geometry(), footprint, until));
            unreachable = Optional.of(target);
            ActivityTrace.record(home.traceScope, job.admission().successor(), "field-recovery", ActivityTrace.Kind.DECISION,
                    "RESELECTING_CELL", "CURRENT_ROUTE_NO_PATH", job.id().value(), level.getGameTime(), state.revision(),
                    hot.isPresent() ? "HOT" : "COLD", Map.of("cell", target.cellId().toString(), "origin", origin.toString()));
        }
        int selectedYield = selection.filter(target -> state.fields().cycle(target.siteId()).expectedWorkOutcome(target.cellId()) == ResourceFieldCycle.WorkOutcome.HARVESTED)
                .map(target -> FieldAgronomy.yield(bootstrap, cropKind, state.fields().cycle(target.siteId()).layout().requireCell(target.cellId()).crop(), bindings.landSurveys())).orElse(0);
        var refusal = navigator == null ? Optional.<ActivityRouteRefusal>empty() : navigator.routeRefusal(environment.geometry());
        if (job != null && job.phase() == CultivationJob.Phase.TO_TOOL) refusal.ifPresent(value -> {
            var point = job.goal().orElseThrow();
            var key = new FrontierV3RejectedApproach.Contact(actor, value.origin(), point);
            if (!home.rejectedTools.containsKey(key)) {
                home.rejectedTools.put(key, new FrontierV3RejectedApproach(environment.geometry(),
                        KnownPedestrianRouteKnowledge.geometryFootprint(List.of(value.origin(), point), 3),
                        SettlementDailySchedule.from(bootstrap.ruleset().residentLife()).nextWindowBoundaryAfter(level.getGameTime())));
                home.retireAdmission();
            }
        });
        var input = new CultivationWorkReview.Input(actor, Optional.ofNullable(job), authority, body, economy.state().orElseThrow(), Optional.ofNullable(item), resources.state().orElseThrow(), arrival, coldActor,
                offer, selection, action, effect, deposit, transfer, coldTransfer, sourceTransfer, unavailable, ordinary, harvestDemand,
                dispatchBatch, level.getGameTime(), returnDestination, unreachable, selectedYield, currentTools, refusal);
        coldTransfer.ifPresent(prepared -> { resources.prepareCold(prepared); home.coldStock.put(actor, prepared); });
        sourceTransfer.ifPresent(prepared -> { resources.prepareSourceTransfer(prepared); home.sourceStock.put(actor,prepared); });
        if (effect.filter(value -> value.cold().isPresent()).isPresent()) {
            owner.prepareColdWork(job, effect.orElseThrow()); home.coldWork.put(actor, job.work().orElseThrow().intent());
        }
        if (action.orElse(null) instanceof ExactEquipmentChange.SourceTransfer prepared) {
            tool.prepareSource(prepared); home.sourceTools.put(actor, prepared);
        }
        if (action.orElse(null) instanceof ColdEquipmentUse.Prepared prepared) {
            tool.prepareCold(prepared); home.coldTools.put(actor, prepared);
        }
        inputs.add(input);
        if (job == null && offered != null && offered.actor().equals(actor) && home.offeredOrigin != null)
            home.reviewOrigins.put(offered.admission().successor(), home.offeredOrigin);
        selection.ifPresent(value -> tentative.computeIfAbsent(value.siteId(), ignored -> new HashSet<>()).add(value.cellId()));
        if (job == null && offered != null && offered.equipment().isEmpty()) offered.work().ifPresent(work ->
                tentative.computeIfAbsent(offered.site(), ignored -> new HashSet<>()).add(work.target().cellId()));
        if (job != null && job.phase() == CultivationJob.Phase.WORK && job.work().isPresent() && job.work().orElseThrow().progress().activeUntilTick() <= level.getGameTime())
            ActivityTrace.record(home.traceScope, job.admission().successor(), "field-service", ActivityTrace.Kind.DECISION, "SENT", "REVIEW_WORK", job.work().orElseThrow().intent().toString(), level.getGameTime(), state.revision(), "",
                    Map.of("deadline", job.work().orElseThrow().progress().activeUntilTick(), "effectPrepared", input.effect().isPresent(), "toolPending", item != null && item.nativePending(),
                            "toolReserved", item != null && item.reservation().equals(Optional.of(job.toolClaim())), "bodyTravelling", body.travel().isPresent()));
        // A ready existing worker may take this turn. Keep a completed pure
        // admission result until its own actor is actually submitted or retired.
        if (job == null && offered != null && offered.actor().equals(actor)) {
            home.retireAdmission();
            // Successful admission leaves other economically eligible workers.
            // Only an exhausted/refused search uses the retry backoff.
            home.nextPlan = level.getGameTime();
        }
        // Selection alone is not service: missing peer/body/tool inputs can
        // return above. Consume this exact interval only after its review left.
        if (boundary != null && boundary.progress().activeUntilTick() <= level.getGameTime()) home.dispatchedWork.put(actor, boundary);
    }
    private List<SourceProductionPursuit> sourcePursuits(FrontierV3SecurityOwners.CultivationHandle owner, Home home) {
        var state = owner.state().orElse(null); var resources = bindings.resources().get(owner.owner.subject());
        if (state == null || resources == null || resources.state().isEmpty()) return List.of();
        var requests = CultivationProductionRequests.read(resources.state().orElseThrow(), state);
        var result = new ArrayList<SourceProductionPursuit>();
        for (var request : requests) {
            var selected = ProductionMaterialProgramme.Source.of(request);
            for (var job : state.jobs().values()) {
                boolean productive = switch (job.phase()) {
                    case TO_CELL, WORK, EFFECT, ACKNOWLEDGE -> true;
                    default -> false;
                };
                if (!productive || job.work().isEmpty() || job.work().orElseThrow().completed().isPresent()) continue;
                job.work().orElseThrow().sourceUse().filter(selected::accepts).ifPresent(use -> result.add(new SourceProductionPursuit(request,
                        Optional.of(job.admission().successor()), Optional.of(use), Optional.empty())));
            }
            if (home.preparation != null && CultivationProductionRequests.read(home.preparation.input.stock(), home.preparation.input.field()).contains(request))
                home.admissionContinuation.observation().filter(observed -> !observed.state().equals("FAILED") && !observed.state().equals("CANCELLED"))
                        .ifPresent(observed -> result.add(new SourceProductionPursuit(request, Optional.empty(), Optional.empty(), Optional.of(observed.condition()), observed.state())));
            if (request.witness() instanceof CultivationProductionWitness crop) {
                if (home.selecting != null) for (var actor : home.selecting.actors())
                    sourceCellPursuit(result, request, crop, state, home, home.selecting, home.selecting.expected(actor));
                for (var part : home.selections.values()) sourceCellPursuit(result, request, crop, state, home, part.attempt(), part.expected());
            }
        }
        return result.stream().distinct().toList();
    }
    private static void sourceCellPursuit(List<SourceProductionPursuit> result, SourceProductionRequest request, CultivationProductionWitness crop,
            CultivationOwnerState state, Home home, FrontierV3FieldSelectionAttempt attempt, FrontierV3FieldSelectionAttempt.Expected expected) {
        var current = state.jobs().get(expected.job().actor());
        if (!attempt.sourceRequests.contains(request) || !expected.adviceCurrent(current, home.selectionInputsRevision)
                || !state.fields().declarations().containsKey(expected.job().site())
                || state.fields().declarations().get(expected.job().site()).kind() != crop.crop()) return;
        var phase = attempt.phase(expected.job().actor());
        if (!(phase.equals("QUEUED_OR_COMPUTING") || phase.equals("QUEUED") || phase.equals("RUNNING") || phase.equals("RESULT_READY") || phase.equals("PART_READY"))) return;
        result.add(new SourceProductionPursuit(request, Optional.empty(), Optional.empty(), Optional.of(attempt.condition(expected.job().actor())), phase));
    }

    private record AdmissionFailure(FrontierV3PreparationContinuation.Failure fault, OwnerVersionDependency basis, FrontierWorldState geometry) { }
    record AdmissionReview(SubjectId actor, ActorExecutionId execution, OwnerAdmissionDecision decision, Optional<OwnerPreparationOrigin> origin) { }
    static OwnerAdmissionDecision admitted(OwnerAdmissionDecision admission, boolean accepted) {
        return accepted && admission.permitted() ? new OwnerAdmissionDecision(OwnerAdmissionDecision.State.ACCEPTED,
                "OWNER_ACCEPTED", Optional.empty(), admission.evaluatedAtTick(), admission.exclusions()) : admission;
    }
    private static void refuseOffer(Home home, FrontierV3SecurityOwners.CultivationHandle owner,
            FrontierV3SecurityOwners.ResourceHandle resources, String reason, CultivationOwnerState state) {
        home.nextPlan = home.visitTick + 1;
        var decision = new OwnerAdmissionDecision(OwnerAdmissionDecision.State.DECLINED, reason,
                Optional.of(retryWait(home, state, home.nextPlan, reason)), home.visitTick,
                home.preparation == null ? Map.of() : home.preparation.exclusions());
        home.lastPreparationOutcome = Optional.of(decision);
        rememberAdmission(home, owner, resources, decision);
        home.retireAdmission();
    }
    record AdmissionObservation(String phase, Optional<OwnerWait> condition, String failure, OwnerAdmissionDecision decision,
            long fieldRevision, long stockRevision, List<SourceProductionRequest.Use> sources,
            Optional<OwnerAdmissionDecision> lastPreparation, List<AdmissionReview> lastOwnerReviews, Optional<PedestrianRouteCandidates.Progress> routes, List<OwnerAdmissionEvidence> evidence, Map<String, Object> calculation) {
        AdmissionObservation { sources = List.copyOf(sources); lastOwnerReviews = List.copyOf(lastOwnerReviews); evidence = List.copyOf(evidence); calculation = Map.copyOf(calculation); }
        static AdmissionObservation notObserved() {
            var decision = new OwnerAdmissionDecision(OwnerAdmissionDecision.State.NOT_EVALUATED,
                    "WORKER_ADMISSION_NOT_VISITED", Optional.empty(), 0, Map.of());
            return new AdmissionObservation(decision.reason(), Optional.empty(), "", decision, -1, -1, List.of(), Optional.empty(), List.of(), Optional.empty(), List.of(), Map.of());
        }
    }
    private static OwnerAdmissionDecision deferred(Home home, String reason, Optional<OwnerWait> condition) {
        return new OwnerAdmissionDecision(condition.isPresent() ? OwnerAdmissionDecision.State.WAITING : OwnerAdmissionDecision.State.DEFERRED,
                reason, condition, home.visitTick, home.preparation == null ? Map.of() : home.preparation.exclusions());
    }
    private static OwnerWait retryWait(Home home, CultivationOwnerState state, long atTick, String reason) {
        return new OwnerWait(new OwnerReviewDependency(new OwnerVersionDependency(Map.of(state.owner(), state.revision())), OptionalLong.of(atTick)),
                OwnerWait.ExpectedResult.PUBLICATION_OR_DEADLINE, reason, home.visitTick);
    }
    private static OwnerAdmissionDecision preparationAdmission(Home home, FrontierV3SecurityOwners.CultivationHandle owner,
            OwnerAdmissionDecision schedule, boolean offered, FrontierWorldState geometry) {
        if (!schedule.permitted()) return schedule;
        if (offered) return new OwnerAdmissionDecision(OwnerAdmissionDecision.State.OFFERED, "OFFER_AWAITING_OWNER_REVIEW",
                home.admissionContinuation.observation().map(FrontierV3PreparationContinuation.Observation::condition), home.visitTick,
                home.preparation == null ? Map.of() : home.preparation.exclusions());
        if (home.admissionFailure != null) {
            var fault = home.admissionFailure.fault();
            return new OwnerAdmissionDecision(OwnerAdmissionDecision.State.FAILED, fault.runtimeRestartRequired() ? "PREPARATION_REQUIRES_RESTART" : "PREPARATION_FAILED",
                    Optional.of(fault.condition()), home.visitTick, Map.of());
        }
        if (home.planning != null) return deferred(home, "PREPARATION_PENDING", home.admissionContinuation.observation().map(FrontierV3PreparationContinuation.Observation::condition));
        if (home.demand.current().isEmpty()) return home.demandGate.orElseGet(() -> deferred(home, "DEMAND_NOT_OBSERVED", home.demand.condition(home.visitTick)));
        if (home.admissionContinuation.awaitingInputs() && !home.admissionContinuation.inputsReady()
                && !(home.preparation != null && !KnownPedestrianRouteKnowledge.sameGeometryInputs(home.preparation.geometry, geometry)))
            return deferred(home, "NAVIGATION_INPUT_PENDING", home.admissionContinuation.observation().map(FrontierV3PreparationContinuation.Observation::condition));
        if (home.visitTick < home.nextPlan) return new OwnerAdmissionDecision(OwnerAdmissionDecision.State.WAITING,
                home.lastPreparationOutcome.map(value -> "RETRY_AFTER_" + value.reason()).orElse("ADMISSION_RETRY_DEADLINE"),
                Optional.of(retryWait(home, owner.state().orElseThrow(), home.nextPlan, "ADMISSION_RETRY_DEADLINE")), home.visitTick,
                home.lastPreparationOutcome.map(OwnerAdmissionDecision::exclusions).orElse(Map.of()));
        return OwnerAdmissionDecision.permitted(home.visitTick);
    }
    private static void rememberAdmission(Home home, FrontierV3SecurityOwners.CultivationHandle owner,
            FrontierV3SecurityOwners.ResourceHandle resources, OwnerAdmissionDecision decision) {
        var previous = home.admission;
        if (previous.reason().equals(decision.reason()) && previous.state() == decision.state()
                && previous.condition().isPresent() && decision.condition().isPresent()) {
            var before = previous.condition().orElseThrow(); var after = decision.condition().orElseThrow();
            if (before.dependency().equals(after.dependency()) && before.expectedResult() == after.expectedResult()
                    && before.reason().equals(after.reason()))
                decision = new OwnerAdmissionDecision(decision.state(), decision.reason(), previous.condition(), decision.evaluatedAtTick(), decision.exclusions());
        }
        home.admission = decision;
        home.admissionFieldRevision = owner.state().map(CultivationOwnerState::revision).orElse(-1L);
        home.admissionStockRevision = resources == null ? -1 : resources.state().map(ResourceStockState::revision).orElse(-1L);
        home.admissionSources = resources == null ? List.of() : owner.state().stream().flatMap(state -> resources.state().stream()
                .flatMap(stock -> CultivationProductionRequests.read(stock, state).stream())).map(SourceProductionRequest::use).toList();
        traceAdmission(home, owner, decision);
    }
    private static void traceAdmission(Home home, FrontierV3SecurityOwners.CultivationHandle owner, OwnerAdmissionDecision decision) {
        if (!ActivityTrace.enabled(home.traceScope)) return;
        var facts = new TreeMap<String, Object>(OwnerAdmissionTrace.facts(decision));
        facts.put("decisionAtTick", decision.evaluatedAtTick()); facts.put("fieldRevision", home.admissionFieldRevision);
        facts.put("stockRevision", home.admissionStockRevision); facts.put("exclusions", decision.exclusions());
        facts.put("sources", home.admissionSources.stream().map(value -> value.id().value()).limit(8).toList());
        facts.put("sourcesTruncated", home.admissionSources.size() > 8);
        facts.put("scope", "NEW_WORKER_ADMISSION_NOT_ALL_CURRENT_WORK");
        admissionOrigin(decision.condition(), home.sentOrigins.values(),
                home.preparation == null ? Optional.empty() : Optional.ofNullable(home.preparation.origin)).ifPresent(origin -> {
            facts.putIfAbsent("resultKey", origin.attempt().resultKey());
            facts.put("preparationKey", origin.attempt().resultKey());
            facts.put("selectionKey", origin.selectionKey());
        });
        ActivityTrace.record(home.traceScope, null, "worker-admission", ActivityTrace.Kind.STATE, decision.state().name(), decision.reason(),
                "field:" + owner.owner.subject().value(), home.visitTick, home.admissionFieldRevision, "EXECUTION_DECISION", facts);
    }
    /** A reply belongs to its submitted command, never to a concurrent preparation.
     * Mixed-origin batches keep their per-actor links instead of inventing one parent. */
    static Optional<OwnerPreparationOrigin> admissionOrigin(Optional<OwnerWait> condition,
            Collection<OwnerPreparationOrigin> submitted, Optional<OwnerPreparationOrigin> current) {
        if (condition.filter(wait -> wait.dependency() instanceof OwnerReplyDependency).isEmpty()) return current;
        var distinct = submitted.stream().distinct().limit(2).toList();
        return distinct.size() == 1 ? Optional.of(distinct.getFirst()) : Optional.empty();
    }
    static OwnerAdmissionDecision replyAdmission(OwnerAdmissionDecision gate, CompletableFuture<?> reply, OwnerWait condition, long sentTick) {
        if (reply == null) return gate;
        return new OwnerAdmissionDecision(condition == null ? OwnerAdmissionDecision.State.DEFERRED : OwnerAdmissionDecision.State.WAITING,
                reply.isDone() ? "OWNER_REPLY_READY" : "OWNER_REPLY_PENDING", Optional.ofNullable(condition), sentTick, gate.exclusions());
    }
    private static Optional<AdmissionObservation> admissionObservation(Home home) {
        var observed = home.admissionContinuation.observation();
        var current = replyAdmission(home.admission, home.delivery, home.deliveryCondition, home.sentTick);
        var condition = current.condition();
        // A late ready calculation is not the current gate after schedule,
        // staffing or owner-reply admission has superseded it.
        String phase = observed.filter(value -> condition.filter(wait -> wait.equals(value.condition())).isPresent())
                .map(FrontierV3PreparationContinuation.Observation::state).orElse(current.reason());
        var decision = home.preparation == null ? current : new OwnerAdmissionDecision(current.state(), current.reason(),
                condition, current.evaluatedAtTick(), home.preparation.exclusions());
        return Optional.of(new AdmissionObservation(phase, condition,
                home.admissionFailure == null ? "" : home.admissionFailure.fault().description(), decision,
                home.admissionFieldRevision, home.admissionStockRevision, home.admissionSources, home.lastPreparationOutcome, home.lastOwnerAdmissions,
                home.preparation == null ? home.lastPreparationRoutes : home.preparation.routes == null ? Optional.empty() : Optional.of(home.preparation.routes.progress()),
                home.preparation == null ? home.lastAdmissionEvidence : List.copyOf(home.preparation.evidence),
                home.preparation == null || home.preparation.calculation == null ? home.lastCalculation
                        : Map.of("resultKey", home.preparation.origin.attempt().resultKey(), "selectionKey", home.preparation.origin.selectionKey(),
                                "service", home.preparation.calculation.service())));
    }
    /** Retry evidence for a failed pure calculation only; successful admission
     * still checks its exact actor, tool and cell instead of this whole map. */
    private OwnerVersionDependency admissionVersions(FrontierV3SecurityOwners.CultivationHandle owner, CultivationOwnerState fields,
            SettlementEconomyState economy, ResourceStockState stock) {
        var versions = new HashMap<CanonicalOwnerId, Long>();
        versions.put(owner.owner, fields.revision()); versions.put(economy.owner(), economy.revision()); versions.put(stock.owner(), stock.revision());
        var household = bindings.activities().get(owner.owner.subject());
        if (household != null) household.state().ifPresent(state -> versions.put(state.owner(), state.revision()));
        for (var person : residents.values()) if (person.declaration().settlementId().equals(owner.owner.subject())) {
            versions.put(person.authorityId(), person.authorityView().map(view -> view.sequence()).orElse(-1L));
            versions.put(person.bodyId(), person.bodyView().map(view -> view.sequence()).orElse(-1L));
        }
        for (var tool : bindings.homeEquipment(owner.owner.subject())) versions.put(tool.owner, tool.state().map(ExactEquipmentState::revision).orElse(-1L));
        return new OwnerVersionDependency(versions);
    }
    record SelectionObservation(SubjectId actor, ActorExecutionId execution, OwnerWait condition, String phase, String parentPhase, String failure) { }
    private record SelectionFailure(FrontierV3FieldSelectionAttempt.Expected expected, OwnerWait condition, String phase,
            String description, boolean restartRequired) { }
    private static List<SelectionObservation> selectionObservations(Home home) {
        var result = new ArrayList<SelectionObservation>();
        if (home.selecting != null) for (var actor : home.selecting.actors())
            if (!home.selections.containsKey(actor) && !home.selecting.delivered(actor))
                result.add(new SelectionObservation(actor, home.selecting.expected(actor).job().admission().successor(),
                        home.selecting.condition(actor), home.selecting.phase(actor), home.selecting.parentPhase(), ""));
        home.selections.forEach((actor, part) -> result.add(new SelectionObservation(actor, part.expected().job().admission().successor(),
                part.attempt().condition(actor), "ADVICE_READY", part.attempt().parentPhase(), "")));
        home.selectionFailures.forEach((actor, failure) -> result.add(new SelectionObservation(actor, failure.expected().job().admission().successor(),
                failure.condition(), failure.phase(), failure.phase().equals("MISSING_OUTPUT") ? "RESULT_READY" : failure.phase(), failure.description())));
        return List.copyOf(result);
    }
    private static void adoptSelections(Home home, CultivationOwnerState state) {
        var attempt = home.selecting;
        if (attempt == null) return;
        var completion = attempt.drain();
        for (var part : completion.ready()) {
            var actor = part.actor();
            if (!FrontierV3FieldSelectionAttempt.applies(part.expected().job(), state.jobs().get(actor))) continue;
            if (!part.expected().adviceCurrent(state.jobs().get(actor), home.selectionInputsRevision)) { home.markReady(actor); continue; }
            home.selections.put(actor, part); home.selectionFailures.remove(actor); home.markReady(actor);
            ActivityTrace.record(home.traceScope, part.expected().job().admission().successor(), "field-cell-preparation", ActivityTrace.Kind.DECISION,
                    "PART_READY", "EXACT_CALCULATION_PART", part.dependency().resultKey(), home.visitTick, state.revision(), "",
                    Map.of("cohort", attempt.cohort, "parentResult", part.dependency().calculation().resultKey(), "inputTick", attempt.tick));
        }
        if (!completion.terminal()) return;
        for (var actor : completion.missing()) {
            var expected = attempt.expected(actor);
            if (!FrontierV3FieldSelectionAttempt.applies(expected.job(), state.jobs().get(actor))) continue;
            var failure = completion.failure();
            var phase = failure.map(FrontierV3PreparationContinuation.Failure::state).orElse("MISSING_OUTPUT");
            var description = failure.map(FrontierV3PreparationContinuation.Failure::description).orElse("Completed cohort did not publish its declared child result");
            home.selectionFailures.put(actor, new SelectionFailure(expected, attempt.condition(actor), phase, description,
                    failure.map(FrontierV3PreparationContinuation.Failure::runtimeRestartRequired).orElse(false)));
            ActivityTrace.record(home.traceScope, expected.job().admission().successor(), "field-cell-preparation", ActivityTrace.Kind.DECISION,
                    phase, "EXACT_CALCULATION_PART", attempt.dependency(actor).resultKey(), home.visitTick, state.revision(), "",
                    Map.of("parentResult", attempt.dependency(actor).calculation().resultKey(), "failure", description));
        }
        home.selecting = null;
    }
    /** Continue admitted work from published readiness. No land survey, worker
     * admission, economic forecast or cell search runs in this bounded lane. */
    void resumeCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3SecurityOwners.CultivationHandle owner, FrontierV3PhysicalTransitionBudget budget) {
        var home = homes.get(owner.owner.subject()); var resources = bindings.resources().get(owner.owner.subject());
        var economy = bindings.economies().get(owner.owner.subject()); var state = owner.state().orElse(null);
        if (home == null || state == null || resources == null || resources.state().isEmpty() || economy == null || economy.state().isEmpty() || home.delivery != null) return;
        if (!budget.tryStart()) { bindings.economicCompletionReady(owner.owner); return; }
        home.visitTick = level.getGameTime(); home.sync(state, level.getGameTime());
        home.observeStock(state, resources.state().orElseThrow());
        var offer = adoptAdmissionResult(level, owner, home, resources);
        prepareSelections(level, environment, home, state, resources);
        var pending = state.jobs().values().stream().filter(job -> home.readyActors.contains(job.actor()) && currentReady(state, home, job))
                .map(CultivationJob::actor).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        offer.map(CultivationJob::actor).filter(actor -> !pending.contains(actor)).ifPresent(pending::add);
        var inputs = new ArrayList<CultivationWorkReview.Input>(); var tentative = new HashMap<SubjectId, Set<ResourceFieldLayout.CellId>>();
        boolean workWindow = SettlementDailySchedule.from(bootstrap.ruleset().residentLife()).windowAt(level.getGameTime()) == SettlementDailySchedule.Window.WORK;
        while (!pending.isEmpty() && budget.tryStart()) {
            var actor = home.turns.nextReady(pending, java.util.function.Function.identity(),
                    candidate -> home.readyActors.contains(candidate) || offer.filter(job -> job.actor().equals(candidate)).isPresent()).orElseThrow();
            pending.remove(actor);
            var currentJob = state.jobs().get(actor);
            // The ready lane can run before the ordinary observation turn.
            // Present this worker's accepted biology before preparing its
            // native harvest, using the same exclusive owner command lane.
            if (inputs.isEmpty() && currentJob != null && currentJob.phase() == CultivationJob.Phase.WORK && currentJob.work().isPresent()
                    && observeCell(level, home, owner, state, new ObservedCell(currentJob.site(), currentJob.work().orElseThrow().cell()))) {
                home.wake(actor); return;
            }
            if (currentJob != null) advanceNative(level, environment, owner, home, state, currentJob);
            prepareWorker(level, environment, owner, home, state, resources, economy, actor, offer, workWindow, inputs, tentative);
            if (home.delivery != null) break;
        }
        if (!inputs.isEmpty()) {
            home.reviewInputs = List.copyOf(inputs); var reviews = home.reviewInputs; var origins = Map.copyOf(home.reviewOrigins);
            ActivityTrace.record(home.traceScope, null, "field-batch", ActivityTrace.Kind.DECISION, "PREPARED", "CURRENT_WORK_CONTINUATION", owner.owner.subject().value(),
                    level.getGameTime(), state.revision(), "", Map.of("inputs", reviews.size()));
            send(home, owner, reply -> new PersistentCultivation.ReviewWorks(reviews, origins, reply));
        } else if (!pending.isEmpty()) bindings.economicCompletionReady(owner.owner);
    }
    /** Held output can request dispatch before unrelated next-cell advice is ready. */
    private boolean hasHarvest(CultivationOwnerState state, CultivationJob job) {
        var stock = bindings.resources().get(state.owner().subject()).state().orElse(null);
        var cargo = stock == null ? null : stock.resources().accounts().get(job.cargoAccount());
        return cargo != null && !cargo.lotQuantities().isEmpty();
    }
    private boolean currentReady(CultivationOwnerState state, Home home, CultivationJob job) {
        if (job.stock().isPresent() || job.phase() == CultivationJob.Phase.SELECT_STORE) return true;
        if (job.phase() == CultivationJob.Phase.SELECT_CELL) {
            if (job.work().isPresent()) return true;
            if (hasHarvest(state, job) || home.selections.containsKey(job.actor())) return true;
            var resident = residents.get(job.actor());
            return resident != null && resident.bodyView().flatMap(view -> localRenewal(home, state, job,
                    state.fields().cycle(job.site()), view.state().body().location().supportingSurface(), Set.of()))
                    .filter(target -> state.jobs().values().stream().filter(peer -> !peer.actor().equals(job.actor()))
                            .flatMap(peer -> peer.work().stream()).noneMatch(work -> work.target().siteId().equals(target.siteId())
                                    && work.target().cellId().equals(target.cellId()))).isPresent();
        }
        if (job.phase() == CultivationJob.Phase.EFFECT || job.phase() == CultivationJob.Phase.ACKNOWLEDGE)
            return job.work().flatMap(CultivationJob.CellWork::execution).isPresent();
        if (switch (job.phase()) {
            case TO_TOOL, TAKE_TOOL, TO_STORE, DEPOSIT, TO_RETURN_TOOL, RETURN_TOOL, CLEARING -> true;
            default -> false;
        }) {
            // A body publication wakes the exact job at its service point.
            // Review still proves native contact or cold custody before transfer.
            var resident = residents.get(job.actor());
            return resident != null && resident.bodyView().map(value -> value.state()).filter(body ->
                    body.travel().isEmpty() && (job.phase() == CultivationJob.Phase.CLEARING
                            || job.goal().filter(body.body().location().supportingSurface()::equals).isPresent())).isPresent();
        }
        if (job.work().isEmpty() || job.phase() != CultivationJob.Phase.TO_CELL && job.phase() != CultivationJob.Phase.WORK) return false;
        var surface = state.surfaces().get(job.site());
        return surface != null && (surface.permitsCold(state.fields().cycle(job.site()), job.work().orElseThrow().target().cellId())
                || surface.permitsNative(state.fields().cycle(job.site()), job.work().orElseThrow().target().cellId()));
    }
    /** Requeue only the eligible remainder after this service pass. Internal
     * adoption must not manufacture a second poll behind its in-flight review. */
    void requeueCurrent(FrontierV3SecurityOwners.CultivationHandle owner) {
        var home = homes.get(owner.owner.subject()); var state = owner.state().orElse(null);
        if (home != null && state != null && home.delivery == null && state.jobs().values().stream()
                .anyMatch(job -> home.readyActors.contains(job.actor()) && currentReady(state, home, job)))
            home.currentReady.run();
    }
    private static long walkingTicksPerEdge(FrontierRuleset rules, ResidentProfile profile) {
        return Math.max(1, (long) Math.ceil(1 / ResidentWalkingPace.read(rules, profile, LocomotionMode.WALK).blocksPerTick()));
    }

    static OptionalLong sowingApproachTicks(PedestrianRouteResult route, SurfaceAnchor destination, long ticksPerEdge) {
        if (route.status() != PedestrianRouteResult.Status.FOUND || !route.route().getLast().equals(destination)) return OptionalLong.empty();
        return OptionalLong.of(Math.multiplyExact((long) route.route().size() - 1, ticksPerEdge));
    }

    static boolean worthwhileSowingHandoff(long sowingApproach, long localSow, long otherSow, long harvestApproach) {
        if (sowingApproach < 0 || harvestApproach < 0 || localSow <= 0 || otherSow <= 0) return false;
        long delayedSowing = Math.max(0, Math.addExact(sowingApproach, otherSow) - localSow);
        return sowingApproach <= localSow && delayedSowing <= localSow && harvestApproach <= localSow;
    }

    /** The ordinary direct-sowing search has already found a real route and
     * a prepared seedbed. Only give that offer the first review if it can
     * release an equipped neighbour for another currently reachable harvest. */
    private boolean preferSowingHandoff(ServerLevel level, FrontierV3ResidentEnvironment environment, Home home, CultivationOwnerState state,
            ResourceStockState stock, SettlementEconomyState economy, CultivationJob offer) {
        if (offer.equipment().isPresent() || offer.work().isEmpty() || home.offeredSowingApproach.isEmpty()
                || home.preparation == null || !KnownPedestrianRouteKnowledge.sameGeometryInputs(home.preparation.geometry, environment.geometry())) return false;
        var target = offer.work().orElseThrow().target();
        var cycle = state.fields().cycle(offer.site());
        var kind = state.fields().declarations().get(offer.site()).kind();
        if (!target.current(cycle) || !CultivationStart.sowingAllowed(state, offer.site(), target.cellId())
                || home.demand.current().filter(advice -> advice.missing().getOrDefault(kind, 0L) > 0).isEmpty()) return false;
        var sower = residents.get(offer.actor());
        if (sower == null || sower.authorityView().isEmpty() || sower.bodyView().isEmpty()) return false;
        var authority = sower.authorityView().orElseThrow().state();
        if (!authority.alive() || authority.generation() != offer.admission().expectedGeneration() || authority.current().isPresent()
                || authority.pending().isPresent() || !authority.continuations().isEmpty()
                || authority.profile().isEmpty() || !economy.permissions().permits(ResidentWorkKind.AGRICULTURE, offer.actor())
                || !sower.bodyView().orElseThrow().state().body().location().supportingSurface().equals(offer.returnTo())) return false;
        var rules = bootstrap.ruleset();
        var household = bindings.activities().get(state.owner().subject()).state().orElse(null);
        if (!OrdinaryWorkReadiness.admission(rules, household, authority.profile().orElseThrow(), level.getGameTime()).permitted()) return false;
        var sow = rules.workCatalog().require(kind.resourceKind(), WorkOperation.SOW);
        long work = Math.multiplyExact(sow.workUnits(), 1000L);
        long otherSow = Math.ceilDiv(work, ResidentWorkStatistics.speedPermille(authority.profile().orElseThrow(), sow, rules.workCatalog()));
        var occupied = state.jobs().values().stream().flatMap(job -> job.work().stream()).filter(w -> w.target().siteId().equals(offer.site()))
                .map(w -> w.target().cellId()).collect(java.util.stream.Collectors.toSet());
        for (var job : state.jobs().values()) {
            if (!job.site().equals(offer.site()) || job.phase() != CultivationJob.Phase.SELECT_CELL || job.equipment().isEmpty()
                    || job.work().isPresent() || !home.readyActors.contains(job.actor()) || !economy.permissions().permits(ResidentWorkKind.AGRICULTURE, job.actor())) continue;
            var worker = residents.get(job.actor());
            if (worker == null || worker.bodyView().isEmpty() || worker.authorityView().isEmpty() || worker.actuationFacts().isEmpty()) continue;
            var harvesterAuthority = worker.authorityView().orElseThrow().state();
            if (!harvesterAuthority.alive() || harvesterAuthority.current().filter(grant -> grant.execution().equals(job.admission().successor())).isEmpty()) continue;
            var profile = harvesterAuthority.profile().orElse(null);
            if (profile == null || !OrdinaryWorkReadiness.admission(rules, household, profile, level.getGameTime()).permitted()) continue;
            var origin = worker.bodyView().orElseThrow().state().body().location().supportingSurface();
            if (localRenewal(home, state, job, cycle, origin, occupied).filter(target::equals).isEmpty()) continue;
            long localSow = Math.ceilDiv(work, ResidentWorkStatistics.speedPermille(profile, sow, rules.workCatalog()));
            if (!worthwhileSowingHandoff(home.offeredSowingApproach.orElseThrow(), localSow, otherSow, 0)) continue;
            var toolHandle = bindings.equipment().get(job.toolClaim().target().subject());
            var tool = toolHandle == null ? null : toolHandle.state().orElse(null);
            if (tool == null || tool.retired() || tool.nativePending() || !tool.reservation().equals(Optional.of(job.toolClaim()))
                    || !tool.item().custody().equals(new InventoryCustody.Actor(job.actor()))
                    || StationSupplyPlanning.maintenanceBacked(stock, tool.item().id())) continue;
            var tools = toolFacts(state, stock);
            var admission = CultivationProductionRequests.admission(stock, state, job.site(), profile, tool.item(), rules, tools);
            if (admission.use().isEmpty()) continue;
            var candidates = new HashSet<SurfaceAnchor>();
            for (var cell : cycle.layout().cells()) if (!occupied.contains(cell.id()) && cycle.cell(cell.id()).crop() == ResourceFieldCycle.Crop.MATURE
                    && FieldWorkDemand.allowed(cycle, cell.id(), true) && admission.forCell(cell.id()).use().isPresent()
                    && FieldEquipment.requirement(kind, cycle, cell.id()).filter(requirement -> rules.tools().serviceable(tool.item(), requirement)).isPresent())
                candidates.add(cell.workstation());
            if (candidates.isEmpty()) continue;
            List<SurfaceAnchor> route;
            try {
                var knowledge = PedestrianLocalDeparture.forOwnedResident(environment.geometry(), profile, worker.actuationFacts().orElseThrow(),
                        PedestrianLocalDeparture.interiorPassages(environment.geometry(), state.owner().subject(), origin));
                route = knowledge.localMovementTo(origin, candidates::contains);
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) { continue; }
            if (route.isEmpty()) continue;
            long harvestApproach = Math.multiplyExact((long) route.size() - 1, walkingTicksPerEdge(rules, profile));
            if (!worthwhileSowingHandoff(home.offeredSowingApproach.orElseThrow(), localSow, otherSow, harvestApproach)) continue;
            ActivityTrace.record(home.traceScope, job.admission().successor(), "field-renewal-handoff", ActivityTrace.Kind.DECISION,
                    "PREPARED_SOWER_FIRST", "REACHABLE_RENEWAL_AND_HARVEST", offer.actor().value(), level.getGameTime(), state.revision(), "",
                    Map.of("cell", target.cellId().value(), "sower", offer.actor().value(), "sowingApproach", home.offeredSowingApproach.orElseThrow(),
                            "localSow", localSow, "otherSow", otherSow, "harvestApproach", harvestApproach));
            return true;
        }
        return false;
    }

    private static Optional<ResourceFieldWorkTarget> localRenewal(Home home, CultivationOwnerState state, CultivationJob job,
            ResourceFieldCycle cycle, SurfaceAnchor origin, Set<ResourceFieldLayout.CellId> occupied) {
        return FrontierV3FieldSelections.localRenewal(cycle, origin, occupied)
                .filter(target -> job.equipment().isPresent() || CultivationStart.sowingAllowed(state, job.site(), target.cellId()))
                .filter(target -> !home.rejectedCells.containsKey(new RejectedCell(job.actor(), target, origin)));
    }
    private record WorkCapacityImage(Optional<SubjectId> tool, ResourceFieldCycle.WorkOutcome outcome, boolean acknowledged,
            int output, Optional<io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse> prepared) { }
    private record ToolCapacityImage(String kind, SubjectId home, ItemCondition condition, boolean assignedElsewhere, boolean availableCustody) {
        static Optional<ToolCapacityImage> of(ExactEquipmentState item, CanonicalOwnerId owner, Optional<ResourceStockState> stock) {
            return item.currentItem().map(value -> new ToolCapacityImage(value.itemKind(), value.economicOwnerId(), value.condition(),
                    item.reservation().filter(loan -> !loan.operation().producer().equals(owner)).isPresent(),
                    value.custody() instanceof InventoryCustody.Actor || value.custody() instanceof InventoryCustody.ContainerSlot slot
                            && stock.filter(resources -> resources.sources().containers().containsKey(slot.containerId())).isPresent()));
        }
    }
    private void watchTool(Home home, FrontierV3SecurityOwners.CultivationHandle owner, SubjectId id) {
        var item = bindings.equipment().get(id);
        if (item == null || !home.watchedTools.add(id)) return;
        home.toolImages.put(id, item.state().flatMap(value -> ToolCapacityImage.of(value, owner.owner, bindings.resources().get(owner.owner.subject()).state())));
        item.onChange(owner.owner, () -> {
            var image = item.state().flatMap(value -> ToolCapacityImage.of(value, owner.owner, bindings.resources().get(owner.owner.subject()).state()));
            boolean changed = !image.equals(home.toolImages.put(id, image));
            owner.state().ifPresent(current -> current.jobs().values().forEach(job -> {
                if (job.equipment().filter(value -> value.claim().target().equals(item.owner)).isPresent()) home.wake(job.actor());
            }));
            if (changed) {
                owner.state().ifPresent(home::invalidateCapacity);
                var economy = bindings.economies().get(owner.owner.subject());
                if (economy != null) bindings.economicCompletionReady(economy.owner);
                home.ready.run();
            }
        });
    }
    private List<ExactEquipmentState> toolFacts(CultivationOwnerState owner, ResourceStockState stock) {
        var ids = new HashSet<SubjectId>();
        bindings.homeEquipment(owner.owner().subject()).forEach(item -> ids.add(item.owner.subject()));
        CultivationProductionRequests.read(stock, owner).forEach(request ->
                ((CultivationProductionWitness) request.witness()).tools().available().keySet().forEach(id -> ids.add(new SubjectId(id))));
        owner.jobs().values().forEach(job -> job.equipment().ifPresent(value -> ids.add(value.claim().target().subject())));
        return ids.stream().sorted().map(bindings.equipment()::get).filter(Objects::nonNull).flatMap(item -> item.state().stream()).toList();
    }
    private void prepareSelections(ServerLevel level, FrontierV3ResidentEnvironment environment, Home home,
            CultivationOwnerState state, FrontierV3SecurityOwners.ResourceHandle resources) {
        adoptSelections(home, state);
        home.selectionFailures.entrySet().removeIf(entry -> {
            var job = state.jobs().get(entry.getKey()); var failed = entry.getValue();
            if (job == null || !FrontierV3FieldSelectionAttempt.applies(failed.expected().job(), job)) return true;
            if (failed.restartRequired()) return false;
            var body = residents.get(job.actor());
            boolean changed = body != null && body.bodyView().isPresent() && !failed.expected().current(job,
                    state.fields().cycle(job.site()), body.bodyView().orElseThrow().state().body().location().supportingSurface(), home.selectionInputsRevision);
            if (changed) home.markReady(job.actor());
            return changed;
        });
        var rejected = home.rejectedCells.entrySet().iterator();
        while (rejected.hasNext()) {
            var entry = rejected.next(); var actor = entry.getKey().actor();
            if (!state.jobs().containsKey(actor) || !entry.getKey().target().current(state.fields().cycle(entry.getKey().target().siteId()))
                    || entry.getValue().expired(environment.geometry(), level.getGameTime())) {
                rejected.remove();
                // An empty retained choice may have excluded this exact cell.
                // Reopening its approach must invalidate that advice as well.
                home.selections.remove(actor); home.selectionInputsRevision++;
                if (state.jobs().containsKey(actor)) home.wake(actor);
            }
        }
        home.selections.entrySet().removeIf(entry -> !FrontierV3FieldSelectionAttempt.applies(entry.getValue().expected().job(), state.jobs().get(entry.getKey())));
        if (home.selecting != null || home.demand.current().isEmpty()
                || SettlementDailySchedule.from(bootstrap.ruleset().residentLife()).windowAt(level.getGameTime()) != SettlementDailySchedule.Window.WORK) return;
        var current = new ArrayList<CultivationJob>();
        CultivationJob next = null;
        for (var job : state.jobs().values().stream().sorted(Comparator.comparing(CultivationJob::actor)).toList()) {
            if (home.selections.containsKey(job.actor()) || home.selectionFailures.containsKey(job.actor()) || !home.readyActors.contains(job.actor())) continue;
            if (job.phase() == CultivationJob.Phase.SELECT_CELL && job.stock().isEmpty() && job.work().isEmpty()) current.add(job);
            else if (next == null && job.phase() == CultivationJob.Phase.ACKNOWLEDGE) next = job;
        }
        // Reuse the same bounded selection work. Speculate on a single applied
        // cell while its existing effect closes, without suppressing that wake.
        if (next != null) current.add(next);
        if (current.isEmpty()) return;
        var advice = home.demand.current().orElseThrow(); var stock = resources.state().orElseThrow();
        var containers = resources.sources.values().stream().map(ResourceStockGenesis.Source::container).toList();
        Set<SubjectId> departures = Set.of();
        var deliveries = List.copyOf(bindings.logistics().get(state.owner().subject()).state().map(value -> List.copyOf(value.jobs().values())).orElse(List.of()));
        var requests = new ArrayList<java.util.function.Supplier<FrontierV3FieldSelections.Request>>();
        var expected = new HashMap<SubjectId, FrontierV3FieldSelectionAttempt.Expected>(); long tick = level.getGameTime();
        var tools = toolFacts(state, stock); var surveys = bindings.landSurveys();
        for (var job : current) {
            var person = residents.get(job.actor()); if (person == null || person.bodyView().isEmpty()) continue;
            var origin = person.bodyView().orElseThrow().state().body().location().supportingSurface();
            var cycle = state.fields().cycle(job.site()); var kind = state.fields().declarations().get(job.site()).kind();
            var occupied = state.jobs().values().stream().filter(value -> !value.actor().equals(job.actor())).flatMap(value -> value.work().stream())
                    .filter(value -> value.target().siteId().equals(job.site())).map(value -> value.target().cellId()).collect(java.util.stream.Collectors.toCollection(HashSet::new));
            home.rejectedCells.keySet().stream().filter(value -> value.actor().equals(job.actor()) && value.target().siteId().equals(job.site())
                    && value.origin().equals(origin)).map(value -> value.target().cellId()).forEach(occupied::add);
            if (job.phase() == CultivationJob.Phase.SELECT_CELL && localRenewal(home, state, job, cycle, origin, occupied).isPresent()) {
                home.markReady(job.actor());
                continue;
            }
            var excluded = Set.copyOf(occupied);
            var authority = person.authorityView().map(value -> value.state());
            var equipment = job.equipment().map(value -> bindings.equipment().get(value.claim().target().subject())).flatMap(value -> value.state());
            var harvestAdmission = authority.flatMap(ResidentAuthorityState::profile).flatMap(profile -> equipment.map(item ->
                    CultivationProductionRequests.admission(stock, state, job.site(), profile, item.item(), bootstrap.ruleset(), tools)));
            boolean harvestAdmitted = advice.missing().getOrDefault(kind, 0L) > 0 && harvestAdmission.flatMap(CultivationProductionRequests.Admission::use).isPresent();
            long harvestCellLimit = harvestAdmitted ? harvestAdmission.orElseThrow().cellIdLimit() : 0;
            long lead = bootstrap.ruleset().goodsTrade().supplyPlanning().require(kind == ResourceSiteKind.WHEAT_FIELD ? FoodCatalog.BREAD : kind.resourceKind()).leadTicks();
            requests.add(() -> {
                var support = new CultivationToolSupport(state, stock, bootstrap.ruleset(), tools);
                var unsupported = new HashSet<ResourceFieldLayout.CellId>();
                var decisions = new HashMap<List<Object>, Boolean>();
                if (job.equipment().isEmpty()) {
                    for (var cell : cycle.layout().cells()) if (!CultivationStart.sowingAllowed(state, job.site(), cell.id())) unsupported.add(cell.id());
                } else if (equipment.isPresent()) for (var cell : cycle.layout().cells()) {
                    if (!FieldWorkDemand.allowed(cycle, cell.id(), harvestAdmitted)) continue;
                    var outcome = cycle.expectedWorkOutcome(cell.id());
                    int output = outcome == ResourceFieldCycle.WorkOutcome.HARVESTED ? FieldAgronomy.yield(bootstrap, kind, cell.crop(), surveys) : 0;
                    var soil = cycle.cell(cell.id()).soil();
                    boolean permitted = decisions.computeIfAbsent(List.of(outcome, soil, output), ignored ->
                            support.allows(equipment.orElseThrow().item().id(), kind, soil, outcome, output));
                    if (!permitted) unsupported.add(cell.id());
                }
                var dispatch = OwnedCropDemand.dispatch(state, stock, containers, kind, advice.batches().get(kind), job.actor(), departures, deliveries);
                var demand = FieldWorkRules.Demand.from(advice.missing().get(kind), advice.immediateMissing().getOrDefault(kind, 0L), Math.max(0, advice.deadlines().get(kind) - Math.max(0, tick - advice.atTick())), lead, dispatch);
                return new FrontierV3FieldSelections.Request(job.actor(), cycle, origin, demand, excluded, harvestAdmitted, unsupported, harvestCellLimit);
            });
            expected.put(job.actor(), new FrontierV3FieldSelectionAttempt.Expected(job, cycle, origin, home.selectionInputsRevision));
        }
        if (requests.isEmpty()) return;
        long requestedNanos = System.nanoTime(), cohort = ++home.selectionCohort;
        var traceScope = FrontierV3ActivityTrace.scope(level, state.owner().subject());
        var attempt = new FrontierV3FieldSelectionAttempt(cohort, tick, expected, home.currentReady, home.observedSourceRequests);
        var calculation = new FrontierV3FieldSelections(requests, home.fieldRules, choice -> {
            if (ActivityTrace.enabled(traceScope)) ActivityTrace.record(traceScope, expected.get(choice.request().actor()).job().admission().successor(),
                    "field-cell-preparation", ActivityTrace.Kind.DECISION, "CHOICE_COMPUTED", "CURRENT_COHORT", "cohort:" + cohort,
                    tick, state.revision(), "", Map.of("inputTick", tick, "actors", expected.size(), "unsupportedCells", choice.request().unsupported().size(),
                            "sinceRequestMicros", Math.max(0, System.nanoTime() - requestedNanos) / 1000));
            attempt.computed(choice);
        });
        environment.prepareAssignedSlices(home.key.owner(), new CommandId("field:cell-selection"), ScheduledExecutionUrgency.ORDINARY, calculation::advance).ifPresent(future -> {
            home.selecting = attempt;
            attempt.bind(future);
            expected.forEach((actor, captured) -> { if (captured.job().phase() == CultivationJob.Phase.SELECT_CELL && !hasHarvest(state, captured.job())) home.readyActors.remove(actor); });

        });
    }
    private void refreshDemand(ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3SecurityOwners.CultivationHandle owner, Home home, FrontierV3SecurityOwners.ResourceHandle resources) {
        var household = bindings.activities().get(owner.owner.subject()).state().orElse(null);
        home.demandGate = Optional.empty();
        if (household == null) {
            home.demandGate = Optional.of(new OwnerAdmissionDecision(OwnerAdmissionDecision.State.NOT_EVALUATED,
                    "DEMAND_HOUSEHOLD_NOT_OBSERVED", Optional.empty(), home.visitTick, Map.of())); return;
        }
        var living = new ArrayList<ResidentProfile>();
        for (var actor : household.people().keySet()) {
            var resident = residents.get(actor);
            if (resident == null || resident.authorityView().isEmpty() || resident.bodyView().isEmpty()) {
                home.demandGate = Optional.of(new OwnerAdmissionDecision(OwnerAdmissionDecision.State.NOT_EVALUATED,
                        resident == null ? "DEMAND_RESIDENT_NOT_OBSERVED" : resident.authorityView().isEmpty()
                                ? "DEMAND_AUTHORITY_NOT_OBSERVED" : "DEMAND_BODY_NOT_OBSERVED", Optional.empty(), home.visitTick, Map.of()));
                return; // The demand snapshot must include the complete household.
            }
            var authority = resident.authorityView().orElseThrow().state();
            if (authority.alive() && resident.bodyView().orElseThrow().state().body().location().condition().status() == ActorLifeStatus.ALIVE)
                living.add(authority.profile().orElseThrow());
        }
        var stores = resources.sources.values().stream().map(ResourceStockGenesis.Source::container).toList();
        var stations = bindings.stations().values().stream().filter(value -> value.stock.owner.equals(resources.owner)).flatMap(value -> value.state().stream()).toList();
        var input = FrontierV3OwnedManufacturing.capture(bootstrap, bindings, owner.owner.subject(), resources.state().orElseThrow(), stores, household, stations, living, level.getGameTime(), residents);
        var previous = home.demand.current();
        home.demand.advance(input, slice -> environment.<FrontierV3OwnedCropDemand.Advice>prepareOwnerSlices(home.key.owner(), ScheduledExecutionUrgency.ORDINARY, future -> {
            future.trace(home.traceScope, Map.of("scope", "FIELD_DEMAND", "capturedTick", input.tick())); return slice;
        }), home.ready);
        if (previous.isEmpty() && home.demand.current().isPresent())
            owner.state().orElseThrow().jobs().values().stream().filter(CultivationStart::preparing)
                    .forEach(job -> home.markReady(job.actor()));
        if (ActivityTrace.enabled(home.traceScope) && !home.demand.current().equals(previous)) home.demand.current().ifPresent(advice ->
                ActivityTrace.record(home.traceScope, null, "field-demand", ActivityTrace.Kind.DECISION, "PUBLISHED", "ECONOMIC_PROJECTION_INDEPENDENT_OF_ROUTES",
                        owner.owner.subject().value(), level.getGameTime(), owner.state().orElseThrow().revision(), "",
                        Map.of("resultKey", home.demand.lastIdentity().map(OwnerCalculationDependency::resultKey).orElse(""), "adviceTick", advice.atTick(), "ageTicks", Math.max(0, level.getGameTime() - advice.atTick()),
                                "missing", advice.missing(), "immediateMissing", advice.immediateMissing(), "deadlines", advice.deadlines(), "batches", advice.batches())));
    }
    void releaseNativeSources(ServerLevel level) {
        homes.values().forEach(home -> {home.sourceLeases.retain(level,Set.of()); home.equipment.values().forEach(executor -> executor.releaseNativeSources(level)); if(home.cargo!=null)home.cargo.releaseNativeSources(level);
            home.retireAdmission(); home.admissionFailure = null;
            if (home.selecting != null) { home.selecting.retire(); home.selecting = null; }
            home.fieldRules.close(); home.selections.clear(); home.selectionFailures.clear();});
    }
    private void retainSourceLeases(ServerLevel level, Home home, CultivationOwnerState current) {
        var retained = new HashSet<UUID>();
        for (var job : current.jobs().values()) {
            var resident = residents.get(job.actor());
            var authority = resident == null ? Optional.<ResidentAuthorityState>empty() : resident.authorityView().map(value -> value.state());
            var grant = authority.filter(value -> value.permitsActuation(job.admission().successor())).flatMap(ResidentAuthorityState::current);
            var body = resident == null ? Optional.<ActorBodyOwnerState>empty() : resident.bodyView().map(value -> value.state());
            if (OwnedFieldColdWork.retainsNativeSource(current, job, grant, body)) retained.add(job.work().orElseThrow().intent());
        }
        home.sourceLeases.retain(level, retained);
    }
    private void retireColdStock(Home home, CultivationOwnerState current, FrontierV3SecurityOwners.ResourceHandle stock, long tick) {
        for(var iterator=home.sourceStock.entrySet().iterator();iterator.hasNext();) {
            var entry=iterator.next();var request=entry.getValue();var job=current.jobs().get(entry.getKey());
            if(stock.state().filter(state -> state.accepted(request)).isPresent() || job==null || !job.stock().map(CultivationJob.Stock::request).equals(Optional.of(request))) {
                stock.completeSourceTransfer(request);iterator.remove();
            }
        }
        for (var iterator = home.coldStock.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var request = entry.getValue(); var job = current.jobs().get(entry.getKey());
            if (stock.state().filter(state -> state.accepted(request)).isPresent() || job == null || !job.stock().map(CultivationJob.Stock::request).equals(Optional.of(request))) {
                if (!stock.state().orElseThrow().accepted(request)) home.cargo.rejected(request.order(), tick, bootstrap.ruleset());
                stock.completeCold(request); iterator.remove();
            }
        }
    }
    private void retireColdTools(Home home, CultivationOwnerState current) {
        for (var iterator = home.sourceTools.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var request = entry.getValue(); var job = current.jobs().get(entry.getKey());
            var item = bindings.equipment().get(request.target().subject());
            if (job == null || !job.toolRequest().equals(Optional.of(request)) || item.state().filter(value -> value.transfer().isPresent()
                    || value.transferOutcome(request).isPresent()).isPresent()) {
                item.completeSource(request); iterator.remove();
            }
        }
        for (var iterator = home.coldTools.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var request = entry.getValue(); var job = current.jobs().get(entry.getKey());
            var item = bindings.equipment().get(request.target().subject());
            if (job == null || !job.toolRequest().equals(Optional.of(request)) || item.state().filter(value -> value.coldUse().last().filter(last -> last.request().equals(request)).isPresent()).isPresent()) {
                item.completeCold(request); iterator.remove();
            }
        }
    }
    private Optional<ColdEquipmentUse.Prepared> coldTool(CultivationJob job, ResidentAuthorityState.Grant grant, ExactEquipmentState item,
            FrontierV3SecurityOwners.ResourceHandle resources, OwnedWorkEffect.ColdResult actor) {
        boolean taking = job.phase() == CultivationJob.Phase.TAKE_TOOL;
        var endpoint = taking ? job.toolClaim().source() : job.toolReturn().endpoint();
        if (!actor.actor().body().location().supportingSurface().equals(endpoint.station())) return Optional.empty();
        var stock = resources.state().orElseThrow(); var source = stock.sources().containers().get(endpoint.containerId());
        if (source == null || !source.permitsCold() || bindings.containerEquipment(source.container()).stream().anyMatch(handle -> handle.state().isEmpty() || handle.failed() || handle.state().orElseThrow().nativePending())) return Optional.empty();
        var snapshot = FrontierV3ColdStorageCapacity.captureExact(bindings, resources, source); if (snapshot.isEmpty()) return Optional.empty();
        var capacity = snapshot.orElseThrow().capacity();
        var exact = snapshot.orElseThrow().exact();
        var slots = new ArrayList<Integer>();
        if (taking && item.item().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(source.container())) slots.add(slot.slot());
        else if (!taking) {
            var sections = new HashSet<ContainerSectionId>();
            for (int slot = 0; slot < capacity.layout().capacity(); slot++) if (!exact.slots().containsKey(slot)
                    && sections.add(capacity.layout().sectionAt(slot))) slots.add(slot);
        }
        for (var slot : slots) {
            var request = OwnedFieldEquipmentVisit.coldTransfer(item, grant, job.toolClaim().operation(), actor, source, exact, capacity, endpoint, slot,
                    taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE, item.acceptedSequences().getOrDefault(grant.controller(), 0L) + 1);
            try { request.source().requireCapacity(stock.resources()); return Optional.of(request); } catch (IllegalArgumentException full) { /* Another declared compartment may fit. */ }
        }
        return Optional.empty();
    }
    private boolean observe(ServerLevel level, Home home, FrontierV3SecurityOwners.CultivationHandle owner, CultivationOwnerState state) {
        if (home.observationLand != state.landRevision()) {
            home.observationCells = state.fields().cycles().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .flatMap(entry -> entry.getValue().layout().cells().stream().map(cell -> new ObservedCell(entry.getKey(), cell))).toList();
            home.observationLand = state.landRevision();
        }
        if (home.observationCells.isEmpty()) return false;
        home.observationCursor = Math.floorMod(home.observationCursor, home.observationCells.size());
        return observeCell(level, home, owner, state, home.observationCells.get(home.observationCursor++));
    }
    private boolean observeCell(ServerLevel level, Home home, FrontierV3SecurityOwners.CultivationHandle owner,
            CultivationOwnerState state, ObservedCell selected) {
        var cycle = state.fields().cycle(selected.site()); var before = cycle.cell(selected.cell().id());
        if (before.soil() == ResourceFieldCycle.Soil.UNKNOWN || before.crop() == ResourceFieldCycle.Crop.UNKNOWN || CultivationGrowth.protectedCell(state, cycle.target(selected.cell().id()))) return false;
        var reading = FrontierV3ResourceFieldObservation.read(level, state.fields().declarations().get(selected.site()).kind(), selected.cell(), "owned-field-observation");
        if (reading instanceof FrontierV3ResourceFieldObservation.Unloaded) return false;
        var source = state.surfaces().get(selected.site());
        var saved = source == null ? null : source.saved().get(selected.cell().id());
        var desired = before.soil() == ResourceFieldCycle.Soil.OBSTRUCTED || before.crop() == ResourceFieldCycle.Crop.OBSTRUCTED ? null : ResourceFieldPhysicalSurface.Condition.of(before);
        if (saved != null && desired != null && !desired.equals(saved) && desired.equalsOrGrowsFrom(saved)
                && reading instanceof FrontierV3ResourceFieldObservation.Owned actual && actual.condition().equalsOrGrowsFrom(saved) && desired.equalsOrGrowsFrom(actual.condition())) {
            // Canonical biology can lead the loaded crop. Never import that older
            // age as interference; display only the already accepted age instead.
            if (!source.permitsNative(cycle,selected.cell().id())) return false;
            if (!actual.condition().equals(desired)) {
                var at = new BlockPos(selected.cell().crop().x(), selected.cell().crop().y(), selected.cell().crop().z());
                var replacement = FrontierV3FieldBlocks.crop(state.fields().declarations().get(selected.site()).kind(), desired.growthStage());
                var effect = FrontierV3ManagedBlockWrites.effect(level, List.of(new FrontierV3ManagedBlockWrites.PlannedWrite(at, replacement)), () -> {
                    if (!FrontierV3ResourceFieldObservation.read(level, state.fields().declarations().get(selected.site()).kind(), selected.cell(), "owned-field-growth-recheck").equals(reading)) return false;
                    FrontierV3FieldBlocks.updateLoaded(level, at, replacement); return level.getBlockState(at).equals(replacement);
                });
                if (!effect.preparation().get().ready() || effect.mutation().get() != FrontierV3NativeEffect.Outcome.APPLIED) return false;
            }
            var presented = new CultivationGrowth.Presented(cycle.target(selected.cell().id()), saved, desired);
            send(home, owner, reply -> new PersistentCultivation.GrowthPresented(presented, reply)); return true;
        }
        var after = reading instanceof FrontierV3ResourceFieldObservation.Owned value
                ? new ResourceFieldCycle.CellState(value.condition().soil(), value.condition().crop(), value.condition().growthStage(), before.accounted(), before.yielded(), before.workAccessBlocked())
                : new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.OBSTRUCTED, ResourceFieldCycle.Crop.OBSTRUCTED, 0, before.accounted(), before.yielded(), before.workAccessBlocked());
        if (before.equals(after)) return false;
        var change = new CultivationOwnerState.CellObserved(cycle.target(selected.cell().id()), before, after);
        send(home, owner, reply -> new PersistentCultivation.ObserveCell(change, reply)); return true;
    }
    private void send(Home home, FrontierV3SecurityOwners.CultivationHandle owner,
            java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentCultivation.Receipt>, PersistentCultivation.Command> request) {
        home.retry = request;
        home.sentTick = home.visitTick; long sentTick = home.sentTick, sentNanos = System.nanoTime();
        home.deliveryCondition = null;
        home.delivery = AskPattern.<PersistentCultivation.Command, PersistentCultivation.Receipt>ask(owner.actor, reply -> {
                    var command = request.apply(reply);
                    home.sentOrigins = command instanceof PersistentCultivation.ReviewWorks cohort ? cohort.origins() : Map.of();
                    home.deliveryCondition = new OwnerWait(new OwnerReplyDependency(owner.owner, Optional.empty(), command.getClass().getSimpleName(),
                            reply.path().toSerializationFormat()), OwnerWait.ExpectedResult.OWNER_RESPONSE, "CULTIVATION_OWNER_REPLY", sentTick);
                    return command;
                }, Duration.ofSeconds(3), system.scheduler()).toCompletableFuture()
                .thenApply(receipt -> new Home.Delivery(receipt, sentTick, sentNanos, System.nanoTime()));
        var replyCondition = home.deliveryCondition;
        var replyScope = home.traceScope;
        home.delivery.whenComplete((ignored, failure) -> {
            if (replyCondition != null && replyCondition.dependency() instanceof OwnerReplyDependency replyDependency)
                ActivityTrace.record(replyScope, null, "field-owner-reply", ActivityTrace.Kind.EVENT, failure == null ? "READY" : "FAILED", "ACTUAL_REPLY_FUTURE",
                        replyDependency.resultKey(), -1, -1, "", Map.of("resultKey", replyDependency.resultKey()));
            bindings.economicCompletionReady(owner.owner); ready.run();
        });
        traceAdmission(home, owner, replyAdmission(home.admission, home.delivery, home.deliveryCondition, sentTick));
    }

}
