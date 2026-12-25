package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/** Independent owner adapter for the common native courtesy protocol. No task, inventory or position writer. */
final class FrontierV3OwnedCourtesy {
    private record Key(ActorActuationId authority, ActorLocation location, UUID requester, FrontierV3MinecraftGoalNavigation.Demand demand,
                       List<net.minecraft.world.phys.AABB> passage, List<net.minecraft.world.phys.AABB> heldPassage) { }
    private record Selection(ServiceClearanceRoutes clearance, Optional<SurfaceAnchor> destination) { }
    /** Existing local geometry and opportunity cursors; one owner worker advances a bounded portion. */
    private static final class SelectionTask {
        private final java.util.function.Supplier<ServiceClearanceRoutes> geometry;
        private final SurfaceAnchor origin;
        private final Set<SurfaceAnchor> excluded;
        private final java.util.function.Predicate<SurfaceAnchor> available;
        private final java.util.function.Consumer<SurfaceAnchor> considered;
        private ServiceClearanceRoutes clearance;
        private Map<SurfaceAnchor, List<SurfaceAnchor>> local;
        private List<SurfaceAnchor> candidates;
        private int candidate;
        private PedestrianOpportunitySearch farther;
        SelectionTask(java.util.function.Supplier<ServiceClearanceRoutes> geometry, SurfaceAnchor origin,
                Set<SurfaceAnchor> excluded, java.util.function.Predicate<SurfaceAnchor> available,
                java.util.function.Consumer<SurfaceAnchor> considered) {
            this.geometry = geometry; this.origin = origin; this.excluded = excluded; this.available = available; this.considered = considered;
        }
        Optional<Selection> advance() {
            if (clearance == null) { clearance = geometry.get(); return Optional.empty(); }
            try {
                if (local == null) {
                    local = clearance.knowledge().localMovementRoutes(origin);
                    candidates = local.keySet().stream().filter(station -> !station.equals(origin)).sorted(Comparator
                            .comparingLong((SurfaceAnchor station) -> Math.abs((long) station.x() - origin.x()) + Math.abs((long) station.y() - origin.y())
                                + Math.abs((long) station.z() - origin.z())).thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z)).toList();
                }
                var budget = PreparationSliceBudget.bounded(8);
                while (candidate < candidates.size() && budget.tryAcquire()) {
                    var station = candidates.get(candidate++);
                    if (suitable(station) && clearance.allowsLocal(local.get(station))) return Optional.of(new Selection(clearance, Optional.of(station)));
                }
                if (candidate < candidates.size()) return Optional.empty();
                if (farther == null) farther = new PedestrianOpportunitySearch(clearance.knowledge().geometry(), origin, 32, this::suitable, clearance::allowsLocal);
                var slice = farther.advance();
                return slice.status() == PedestrianOpportunitySearch.Status.CONTINUE ? Optional.empty()
                        : Optional.of(new Selection(clearance, slice.result().map(receipt -> receipt.route().getLast())));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) { return Optional.of(new Selection(clearance, Optional.empty())); }
        }
        private boolean suitable(SurfaceAnchor station) {
            considered.accept(station);
            return !station.equals(origin) && !excluded.contains(station) && available.test(station)
                    && clearance.knowledge().clearStation(station) && clearance.transientDestination(station);
        }
    }
    private static final class Search {
        final Key key;
        final FrontierWorldState geometry;
        final FrontierV3ClearanceProbe probes;
        final NegativeInputs inputs;
        final Conditions conditions;
        // Written only by this search's one preparation, read after its future
        // completes. Failure freezes the set before publishing negative evidence.
        final Set<SurfaceAnchor> considered = new HashSet<>();
        final Set<SurfaceAnchor> unavailableTargets = new HashSet<>();
        CompletableFuture<Selection> preparing;
        Selection selected;
        ServiceClearanceRoutes clearance;
        Search(Key key, FrontierWorldState geometry, FrontierV3ClearanceProbe probes, NegativeInputs inputs, Conditions conditions) {
            this.key = key; this.geometry = geometry; this.probes = probes; this.inputs = inputs; this.conditions = conditions;
        }
        void cancel() { if (preparing != null) preparing.cancel(false); }
    }
    record NativeOccupant(UUID entity, net.minecraft.world.phys.AABB bounds) { }
    private record PassageInput(UUID requester, FrontierV3MinecraftGoalNavigation.Demand demand, List<BlockPosition> passage) { }
    private record NegativeInputs(Map<SurfaceAnchor, Set<SubjectId>> claims, Set<SubjectId> demanded, Set<SurfaceAnchor> courtesy,
            List<NativeOccupant> nativeBodies, List<PassageInput> passages) { }
    private record Suppressed(ActorBodyId body, ActorLocation location, FrontierWorldState geometry, NegativeInputs inputs) { }
    /** Physical search conditions omit the request/claim retired by our own re-selection. */
    record PhysicalInputs(Set<SurfaceAnchor> claims, Set<SubjectId> demanded,
            Set<SurfaceAnchor> courtesy, List<NativeOccupant> bodies) {
        PhysicalInputs atContacts(Set<SurfaceAnchor> contacts) {
            return new PhysicalInputs(intersection(claims, contacts), demanded, intersection(courtesy, contacts), bodies);
        }
        private static Set<SurfaceAnchor> intersection(Set<SurfaceAnchor> source, Set<SurfaceAnchor> contacts) {
            return source.stream().filter(contacts::contains).collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
    }
    private record Conditions(ActorActuationId authority, ActorLocation location, FrontierWorldState geometry,
            PhysicalInputs inputs, Set<UUID> ignoredClaims, Set<UUID> hardBodies, Optional<Set<SurfaceAnchor>> contacts,
            Set<SurfaceAnchor> unavailableTargets) {
        Conditions atContacts(Set<SurfaceAnchor> considered) {
            var frozen = Set.copyOf(considered);
            return new Conditions(authority, location, geometry, inputs.atContacts(frozen), ignoredClaims, hardBodies, Optional.of(frozen), unavailableTargets);
        }
        Conditions withUnavailableTargets(Set<SurfaceAnchor> targets) {
            return new Conditions(authority, location, geometry, inputs, ignoredClaims, hardBodies, contacts, Set.copyOf(targets));
        }
    }
    private record Refusal(Key key, Conditions conditions, FrontierV3PedestrianYieldRequests.Request request) { }
    private record Rejections(Conditions conditions, Set<SurfaceAnchor> stations,
            Map<FrontierV3PedestrianYieldRequests.Blocker, Conditions> obstacles) { }
    private record Spatial(ServiceDestinationClaims.Owned claims, Set<SubjectId> demanded) { }
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final FrontierV3ResidentBodies bodies;
    private final FrontierV3ResidentBodyActivities activities;
    private final Runnable ready;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Set<SubjectId> presenceDemand = new HashSet<>();
    private final Map<SubjectId, Suppressed> suppressed = new HashMap<>();
    private final Map<Mob, Search> searches = new WeakHashMap<>();
    private final Map<Mob, Refusal> refusals = new WeakHashMap<>();
    private final Map<Mob, Rejections> rejectedDestinations = new WeakHashMap<>();
    private final Map<Mob, Rejections> checkedRejections = new HashMap<>();
    private FrontierV3ResidentEnvironment environment;
    private Spatial spatial;
    private ServerLevel level;

    FrontierV3OwnedCourtesy(Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, FrontierV3ResidentBodies bodies,
            FrontierV3ResidentBodyActivities activities, FrontierV3SecurityOwners.Bindings bindings, Runnable ready) {
        this.bindings = bindings; this.residents = residents; this.bodies = bodies; this.activities = activities; this.ready = ready;
    }
    void tick(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
        this.level = level; this.environment = environment; spatial = null; checkedRejections.clear();
        FrontierV3PedestrianCourtesy.tick(level, this, budget);
    }
    void presenceDemand(Collection<Mob> admitted, List<FrontierV3PedestrianYieldRequests.Blocker> candidates) {
        var current = new HashSet<SubjectId>(); candidates.forEach(candidate -> current.add(candidate.body().actorId()));
        var selected = new HashSet<SubjectId>();
        for (var body : admitted) FrontierV3ActorCarrierComposition.declaredBy(body).ifPresent(value -> selected.add(value.actorId()));
        var relevant = new HashSet<>(current); relevant.addAll(selected); suppressed.keySet().retainAll(relevant);
        var next = new HashSet<>(presenceDemand); next.retainAll(current); next.addAll(selected);
        next.removeIf(this::suppressed);
        var changed = new HashSet<>(presenceDemand); changed.addAll(selected);
        for (var actor : changed) {
            boolean needed = next.contains(actor);
            // A selected participant repeats current demand through ordinary bounded service.
            // A restarted household must not depend on seeing a new obstruction edge.
            if (!selected.contains(actor) && presenceDemand.contains(actor) == needed) continue;
            var resident = residents.get(actor); if (resident == null) continue;
            var home = bindings.activities().get(resident.declaration().settlementId());
            if (home != null && !home.failed()) home.actor.tell(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementActivity.PresenceDemand(home.owner, actor, needed));
        }
        presenceDemand.clear(); presenceDemand.addAll(next);
    }
    private boolean suppressed(SubjectId actor) {
        var retained = suppressed.get(actor); if (retained == null) return false;
        var resident = residents.get(actor); var facts = resident == null ? null : resident.actuationFacts().orElse(null);
        var origin = retained.location().supportingSurface();
        int radius = FrontierV3PhysicalPathPolicy.MAX_PATH_NODES + retained.location().navigationProfile().footprintRadius() + 2;
        var area = new WorldBounds(origin.x() - radius, origin.z() - radius, radius * 2 + 1, radius * 2 + 1);
        if (facts != null && facts.location().equals(retained.location()) && facts.body().filter(binding -> binding.authorityEpoch() == retained.body().physicalEpoch()).isPresent()
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(retained.geometry(), geometry(), area)
                && retained.inputs().equals(negativeInputs(actor, retained.body(), origin, area))) return true;
        suppressed.remove(actor); return false;
    }
    private NegativeInputs negativeInputs(SubjectId actor, ActorBodyId incarnation, SurfaceAnchor origin, WorldBounds area) {
        var body = level.getEntity(ActorBodyId.entityId(geometry().bootstrap().worldId(), actor));
        var requests = body instanceof Mob mob ? FrontierV3PedestrianYieldRequests.inputsFor(mob, incarnation).stream()
                .map(value -> new PassageInput(value.requester(), value.demand(), value.passage())).toList() : List.<PassageInput>of();
        var box = new net.minecraft.world.phys.AABB(area.minX(), origin.y() - FrontierV3PhysicalPathPolicy.MAX_PATH_NODES, area.minZ(),
                area.maxXExclusive(), origin.y() + FrontierV3PhysicalPathPolicy.MAX_PATH_NODES + 3, area.maxZExclusive());
        var nativeBodies = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box, entity -> entity.isAlive() && !entity.isRemoved()).stream()
                .map(entity -> new NativeOccupant(entity.getUUID(), entity.getBoundingBox())).sorted(Comparator.comparing(NativeOccupant::entity)).toList();
        var courtesy = FrontierV3PedestrianCourtesy.claimedStations(level).stream().filter(station -> area.contains(station.support()))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        var local = spatial().claims().in(area);
        var demanded = new HashSet<>(ServiceBoundaryComposition.pointsOccupiedBy(geometry(), local.keySet())); demanded.retainAll(spatial().demanded());
        return new NegativeInputs(local, Set.copyOf(demanded), courtesy, nativeBodies, requests);
    }
    private WorldBounds area(ActorLocation location) {
        var origin = location.supportingSurface();
        int radius = FrontierV3PhysicalPathPolicy.MAX_PATH_NODES + location.navigationProfile().footprintRadius() + 2;
        return new WorldBounds(origin.x() - radius, origin.z() - radius, radius * 2 + 1, radius * 2 + 1);
    }
    private PhysicalInputs physicalInputs(ActorActuationFacts facts, Set<UUID> ignoredClaims, Set<UUID> hardBodies) {
        var area = area(facts.location());
        var local = spatial().claims().in(area);
        var demanded = new HashSet<>(ServiceBoundaryComposition.pointsOccupiedBy(geometry(), local.keySet())); demanded.retainAll(spatial().demanded());
        var claims = FrontierV3PedestrianCourtesy.claimedStations(level, ignoredClaims).stream()
                .filter(station -> area.contains(station.support())).collect(java.util.stream.Collectors.toUnmodifiableSet());
        // Native feasibility consumes only ancestors and retained refused bodies.
        // Other pedestrians can be asked to yield during motion; their precise
        // sub-cell movement did not participate in this negative search.
        var observedBodies = new HashSet<>(hardBodies);
        // The querying body's precise origin/dimensions are native search inputs
        // too, even while a push leaves its canonical supporting cell unchanged.
        observedBodies.add(ActorBodyId.entityId(geometry().bootstrap().worldId(), facts.actorId()));
        var nativeBodies = observedBodies.stream().map(level::getEntity).filter(Objects::nonNull)
                .filter(entity -> entity.isAlive() && !entity.isRemoved())
                .map(entity -> new NativeOccupant(entity.getUUID(), entity.getBoundingBox()))
                .sorted(Comparator.comparing(NativeOccupant::entity)).toList();
        var occupied = local.entrySet().stream().filter(entry -> entry.getValue().stream().anyMatch(actor -> !actor.equals(facts.actorId())))
                .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toUnmodifiableSet());
        return new PhysicalInputs(occupied, Set.copyOf(demanded), claims, nativeBodies);
    }
    private Conditions conditions(Mob body, FrontierV3ActorActuation authority, Set<UUID> ignoredClaims) {
        return conditions(body, authority, ignoredClaims, Set.of());
    }
    private Conditions conditions(Mob body, FrontierV3ActorActuation authority, Set<UUID> ignoredClaims, Set<UUID> hardBodies) {
        var facts = authority.source().current().orElseThrow().authority();
        return new Conditions(authority.id(), facts.location(), geometry(), physicalInputs(facts, ignoredClaims, hardBodies), ignoredClaims, hardBodies, Optional.empty(), Set.of());
    }
    private boolean current(Mob body, Conditions previous) {
        return conditionDifference(body, previous).isEmpty();
    }
    private String conditionDifference(Mob body, Conditions previous) {
        var resident = residents.get(previous.authority().body().actorId());
        var facts = resident == null ? null : resident.actuationFacts().orElse(null);
        if (facts == null || !FrontierV3ActorActuation.current(facts, previous.authority(), body)) return "AUTHORITY";
        if (!facts.location().equals(previous.location())) return "LOCATION";
        if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(previous.geometry(), geometry(), area(previous.location()))) return "GEOMETRY";
        var inputs = physicalInputs(facts, previous.ignoredClaims(), previous.hardBodies());
        if (previous.contacts().isPresent()) inputs = inputs.atContacts(previous.contacts().orElseThrow());
        if (!previous.inputs().claims().equals(inputs.claims())) return "CLAIMS";
        if (!previous.inputs().demanded().equals(inputs.demanded())) return "SERVICE_DEMAND";
        if (!previous.inputs().courtesy().equals(inputs.courtesy())) return "COURTESY_CLAIMS";
        if (!previous.inputs().bodies().equals(inputs.bodies())) return "HARD_BODIES";
        if (previous.unavailableTargets().stream().anyMatch(station -> FrontierV3SemanticMovement.targetIsNavigable(level, body, station))) return "TARGET_CLEARANCE";
        return "";
    }
    private Rejections rejection(Mob body, FrontierV3ActorActuation authority) {
        if (checkedRejections.containsKey(body)) return checkedRejections.get(body);
        var previous = rejectedDestinations.get(body);
        if (previous != null && previous.conditions().authority().equals(authority.id()) && current(body, previous.conditions())
                && previous.obstacles().entrySet().stream().allMatch(entry -> level.getEntity(entry.getKey().entity()) instanceof Mob child
                        && current(child, entry.getValue()))) {
            checkedRejections.put(body, previous); return previous;
        }
        rejectedDestinations.remove(body); checkedRejections.put(body, null); return null;
    }
    List<FrontierV3PedestrianYieldRequests.Blocker> refusedBodies(Mob body, FrontierV3ActorActuation authority) {
        var current = rejection(body, authority);
        return current == null ? List.of() : current.obstacles().keySet().stream().sorted(Comparator.comparing(FrontierV3PedestrianYieldRequests.Blocker::entity)).toList();
    }
    /** Propagate an exhausted child search to its exact still-blocked parent leg. */
    boolean reconsiderBlocked(Mob body, FrontierV3ActorActuation authority, SurfaceAnchor station) {
        var retained = rejection(body, authority);
        var rejected = retained == null ? Set.<SurfaceAnchor>of() : retained.stations();
        if (rejected.contains(station)) return true;
        var outgoing = FrontierV3PedestrianYieldRequests.outgoing(level, body).orElse(null);
        if (outgoing == null) return false;
        var obstacles = new HashMap<FrontierV3PedestrianYieldRequests.Blocker, Conditions>();
        if (retained != null) obstacles.putAll(retained.obstacles());
        boolean refused = false;
        for (var blocker : outgoing.blockers()) {
            var entity = level.getEntity(blocker.entity());
            if (!(entity instanceof Mob child) || !FrontierV3PedestrianYieldRequests.matches(blocker, child.getUUID(), blocker.body(), child.getBoundingBox())) continue;
            var failure = refusals.get(child);
            if (failure != null && failure.conditions().authority().body().equals(blocker.body())
                    && failure.request().requester().equals(body.getUUID()) && failure.request().demand().equals(outgoing.demand())
                    && failure.request().current(level) && current(child, failure.conditions())) {
                var witnessed = new FrontierV3PedestrianYieldRequests.Blocker(blocker.body(), blocker.entity(), child.getBoundingBox());
                obstacles.put(witnessed, failure.conditions()); refused = true;
            }
        }
        if (!refused) return false;
        var next = new HashSet<>(rejected); next.add(station);
        if (next.size() > FrontierV3ClearanceProbe.MAX_RETAINED_REJECTIONS) next = new HashSet<>(Set.of(station));
        rejectedDestinations.put(body, new Rejections(conditions(body, authority, Set.of(body.getUUID())).atContacts(next), Set.copyOf(next), Map.copyOf(obstacles)));
        checkedRejections.remove(body);
        cancel(body); FrontierV3NativePathPreparations.forget(body, FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE);
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TRAFFIC_YIELD_RECONSIDER actor={} target={} reason=CHILD_NO_CLEARANCE",
                authority.id().body().actorId().value(), station);
        return true;
    }
    FrontierWorldState geometry() { return environment.geometry(); }
    private boolean ready(SubjectId actor) {
        var resident = residents.get(actor);
        return resident != null && bodies.courtesyReady(actor) && resident.authorityView().filter(view -> resident.bodyView().filter(body -> activities.courtesyReady(view.state(), body.state().body())).isPresent()
                && (view.state().current().orElseThrow().execution().activityKind() != ActorActivityKind.PRESENCE || !suppressed(actor))).isPresent();
    }
    boolean canYield(Mob body) {
        return body != null && !body.isPassenger() && !FrontierV3RestingPose.sleepingDimensions(body)
                && FrontierV3ActorCarrierComposition.declaredBy(body).filter(value -> ready(value.actorId())).isPresent();
    }
    Optional<FrontierV3ActorActuation> capture(Mob body) {
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if (declaration == null || !canYield(body)) return Optional.empty();
        var observer = new WeakReference<>(body);
        FrontierV3ActorActuation.Source source = () -> read(declaration.actorId(), observer);
        var current = source.current().orElse(null);
        if (current == null || current.authority().execution().isEmpty()) return Optional.empty();
        try { return Optional.of(FrontierV3ActorActuation.capture(current, body, current.authority().execution().orElseThrow(), source)); }
        catch (IllegalArgumentException unavailable) { return Optional.empty(); }
    }
    private Optional<FrontierV3ActorActuation.Read> read(SubjectId actor, WeakReference<Mob> body) {
        var resident = residents.get(actor);
        return resident == null ? Optional.empty() : resident.actuationFacts().map(facts -> new FrontierV3ActorActuation.Read(facts, new Navigation(actor, body)));
    }
    private Spatial spatial() {
        if (spatial != null) return spatial;
        var positions = new HashMap<SubjectId, SurfaceAnchor>(); var destinations = new HashMap<SubjectId, Set<SurfaceAnchor>>();
        var contacts = new HashSet<SurfaceAnchor>(); var geometry = geometry();
        for (var resident : residents.values()) {
            var body = resident.bodyView().map(view -> view.state().body()).orElse(null);
            var authority = resident.authorityView().map(view -> view.state()).orElse(null);
            if (body == null || authority == null || resident.failed() || body.location().condition().status() != ActorLifeStatus.ALIVE) continue;
            var actor = resident.declaration().id(); positions.put(actor, body.location().supportingSurface());
            activities.goal(authority, body, geometry).ifPresent(goal -> destinations.put(actor, Set.copyOf(goal.order().legalStations())));
            authority.current().filter(grant -> grant.execution().activityKind() != ActorActivityKind.PRESENCE)
                    .ifPresent(ignored -> contacts.add(body.location().supportingSurface()));
        }
        destinations.values().forEach(contacts::addAll);
        var demanded = ServiceBoundaryComposition.pointsOccupiedBy(geometry, contacts);
        spatial = new Spatial(new ServiceDestinationClaims.Owned(positions, destinations), Set.copyOf(demanded)); return spatial;
    }
    /** Pure selection uses immutable owner inputs on the existing CPU lane. Native feasibility resumes the same candidate. */
    Optional<SurfaceAnchor> destination(ServerLevel level, Mob body, FrontierV3ActorActuation authority,
            FrontierV3PedestrianYieldRequests.Request request, Set<SurfaceAnchor> courtesyClaims,
            List<FrontierV3PedestrianYieldRequests.Request> heldPassages) {
        var capturedRead = authority.source().current().orElse(null);
        if (capturedRead == null || !FrontierV3ActorActuation.current(capturedRead.authority(), authority.id(), body)) {
            cancel(body); return Optional.empty();
        }
        var facts = capturedRead.authority();
        var observed = FrontierV3BodyObservation.capture(body).supportedBody().orElse(null);
        if (observed == null || !observed.supportingSurface().equals(facts.location().supportingSurface())) return Optional.empty();
        var requester = request.source().get();
        if (requester == null || !request.current(level)) return Optional.empty();
        var rejectedChoice = rejection(body, authority);
        var failedDestinations = rejectedChoice == null ? Set.<SurfaceAnchor>of() : rejectedChoice.stations();
        var hardBodies = new ArrayList<>(refusedBodies(body, authority).stream().map(FrontierV3PedestrianYieldRequests.Blocker::observedBounds).toList());
        hardBodies.addAll(FrontierV3PedestrianCourtesy.ancestorBounds(level, body, heldPassages));
        var passage = FrontierV3PedestrianTraffic.passageFootprint(requester, request.passage());
        var protectedPassage = heldPassages.stream().map(held -> FrontierV3PedestrianYieldRequests.currentPassage(level, held).orElse(held))
                .map(held -> {
                    var original = held.source().get();
                    return original == null ? null : FrontierV3PedestrianTraffic.passageFootprint(original, held.passage());
                }).filter(Objects::nonNull).reduce((first, next) -> new FrontierV3PedestrianTraffic.PassageFootprint(first.departure(),
                        java.util.stream.Stream.concat(first.nodes().stream(), java.util.stream.Stream.concat(
                                java.util.stream.Stream.of(next.departure()), next.nodes().stream())).toList()));
        var origin = facts.location().supportingSurface();
        var key = new Key(authority.id(), facts.location(), request.requester(), request.demand(), passage.nodes(),
                protectedPassage.map(FrontierV3PedestrianTraffic.PassageFootprint::nodes).orElse(List.of()));
        var ignoredClaims = new HashSet<UUID>(); ignoredClaims.add(body.getUUID());
        var obligations = new ArrayList<>(heldPassages); obligations.add(request);
        FrontierV3PedestrianCourtesy.parents(level, obligations).forEach(link -> ignoredClaims.add(link.requester()));
        var hardBodyIds = new HashSet<>(ignoredClaims); hardBodyIds.remove(body.getUUID());
        refusedBodies(body, authority).forEach(blocker -> hardBodyIds.add(blocker.entity()));
        var refused = refusals.get(body);
        if (refused != null && refused.key().equals(key) && refused.conditions().ignoredClaims().equals(ignoredClaims)
                && refused.conditions().hardBodies().equals(hardBodyIds)
                && current(body, refused.conditions())) {
            refusals.put(body, new Refusal(key, refused.conditions(), request));
            return Optional.empty();
        }
        refusals.remove(body);
        var geometry = geometry(); var search = searches.get(body);
        int radius = FrontierV3PhysicalPathPolicy.MAX_PATH_NODES + facts.location().navigationProfile().footprintRadius() + 2;
        var area = new WorldBounds(origin.x() - radius, origin.z() - radius, radius * 2 + 1, radius * 2 + 1);
        if (search != null && (!search.key.equals(key) || !search.conditions.hardBodies().equals(hardBodyIds))) {
            search.cancel(); searches.remove(body); FrontierV3NativePathPreparations.forget(body, FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE); search = null;
        }
        if (search == null) {
            // Geometry construction belongs to the worker too; the native probe is initialized when it completes.
            search = new Search(key, geometry, null, negativeInputs(facts.actorId(), authority.id().body(), origin, area),
                    conditions(body, authority, Set.copyOf(ignoredClaims), Set.copyOf(hardBodyIds))); searches.put(body, search);
        }
        if (search.preparing != null && search.preparing.isDone()) { search.selected = search.preparing.join(); search.clearance = search.selected.clearance(); search.preparing = null; }
        if (search.selected == null && search.preparing == null) {
            var resident = residents.get(facts.actorId()); var profile = resident.authorityView().orElseThrow().state().profile().orElseThrow();
            var snapshot = spatial(); var exclusions = new HashSet<>(courtesyClaims);
            var rejected = search.probes == null ? Set.<SurfaceAnchor>of() : search.probes.rejections();
            var localBody = body.getBoundingBox().move(body.position().scale(-1));
            var retainedClearance = search.clearance;
            var considered = search.considered;
            var selection = new SelectionTask(() -> retainedClearance != null ? retainedClearance : ServiceClearanceRoutes.fromOwned(geometry, facts,
                    PedestrianLocalDeparture.forOwnedResident(geometry, profile, facts, List.of()), snapshot.demanded()), origin, snapshot.claims().excludedFor(facts.actorId()),
                    station -> !exclusions.contains(station) && !rejected.contains(station) && !failedDestinations.contains(station)
                            && clearsPassages(localBody.move(FrontierV3SemanticMovement.point(station)), passage, protectedPassage), considered::add);
            environment.<Selection>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, profile.settlementId()), ScheduledExecutionUrgency.ORDINARY,
                    selection::advance).ifPresent(future -> { var current = searches.get(body); current.preparing = future; future.whenComplete((ignored, failure) -> ready.run()); });
        }
        if (search.selected == null) throw new FrontierV3ClearanceProbe.Pending("owned-clearance-selection");
        if (search.probes == null) {
            var adopted = new Search(key, search.geometry, new FrontierV3ClearanceProbe(authority.id(), origin, search.selected.clearance().knowledge().geometry()), search.inputs, search.conditions);
            adopted.considered.addAll(search.considered);
            adopted.unavailableTargets.addAll(search.unavailableTargets);
            adopted.selected = search.selected; adopted.clearance = search.clearance; search = adopted; searches.put(body, search);
        }
        var candidate = search.selected.destination();
        if (candidate.isEmpty()) {
            var conditions = search.conditions.atContacts(search.considered).withUnavailableTargets(search.unavailableTargets);
            var changed = conditionDifference(body, conditions);
            if (!changed.isEmpty()) {
                cancel(body);
                throw new FrontierV3ClearanceProbe.Pending("owned-clearance-conditions-changed:" + changed);
            }
            refusals.put(body, new Refusal(key, conditions, request));
            // An exhausted optional sidestep cannot monopolize an otherwise idle worker.
            // Keep local negative evidence, not a presence grant, until its actual inputs change.
            if (authority.id().execution().activityKind() == ActorActivityKind.PRESENCE)
                suppressed.put(facts.actorId(), new Suppressed(authority.id().body(), facts.location(), search.geometry, search.inputs));
            searches.remove(body); return Optional.empty();
        }
        var station = candidate.orElseThrow(); search.probes.nextTurn(level.getGameTime());
        var scope = new FrontierV3NavigationScope.ObservedWorld(geometry.bootstrap().bounds());
        var parkedBody = body.getBoundingBox().move(FrontierV3SemanticMovement.point(level, station, body.getBbWidth()).subtract(body.position()));
        boolean claimed = !clearsPassages(parkedBody, passage, protectedPassage) || courtesyClaims.contains(station) || spatial().claims().excludedFor(facts.actorId()).contains(station);
        // A player or a sub-cell neighbour can occupy an otherwise free endpoint.
        // Retain that exact negative predicate, not town-wide body coordinates.
        boolean navigable = claimed || FrontierV3SemanticMovement.targetIsNavigable(level, body, station);
        if (!navigable) search.unavailableTargets.add(station);
        if (claimed || !navigable || !search.probes.test(station, () -> FrontierV3GoalNavigation.canReachForCourtesy(level, body,
                        FrontierV3GoalNavigation.Goal.station(station, scope), authority, request, hardBodies))) {
            search.probes.reject(station); search.selected = null;
            throw new FrontierV3ClearanceProbe.Pending("owned-clearance-next-candidate");
        }
        searches.remove(body); return candidate;
    }
    /** A repeat sidestep must clear both the immediate leg and the still-held original passage. */
    static boolean clearsPassages(net.minecraft.world.phys.AABB body, FrontierV3PedestrianTraffic.PassageFootprint immediate,
            Optional<FrontierV3PedestrianTraffic.PassageFootprint> held) {
        return !immediate.intersects(body) && held.stream().noneMatch(passage -> passage.intersects(body));
    }
    boolean selectionReady(Mob body) { var search = searches.get(body); return search != null && search.preparing != null && search.preparing.isDone(); }
    void cancel(Mob body) { var search = searches.remove(body); if (search != null) search.cancel(); }
    private final class Navigation implements FrontierV3ActuationNavigation {
        private final SubjectId actor; private final WeakReference<Mob> body;
        Navigation(SubjectId actor, WeakReference<Mob> body) { this.actor = actor; this.body = body; }
        public Optional<SubjectId> assignedSettlement() { return Optional.of(residents.get(actor).declaration().settlementId()); }
        public boolean permitsMovement(MovementOrder order) { return false; }
        public boolean permitsActivityGoal(MovementOrder order) { return false; }
        public PedestrianTraversalPolicy traversal() { return KnownPedestrianPreferences.of(geometry().bootstrap()); }
        public Optional<TravelPace> pace() { return residents.get(actor).authorityView().flatMap(view -> view.state().profile())
                .map(profile -> ResidentWalkingPace.read(geometry().bootstrap().ruleset(), profile, LocomotionMode.WALK)); }
        public boolean permitsCourtesy() { return canYield(body.get()); }
        public void movementChanged() {
            var resident = residents.get(actor); if (resident != null) resident.nativeMovementChanged();
        }
        public void requireWaiting(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, ActorActuationId captured) { throw new IllegalArgumentException("no service waiting authority"); }
        public KnownPedestrianRouteKnowledge waitingKnowledge(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, SurfaceAnchor origin) { throw new IllegalArgumentException("no service waiting authority"); }
        public Optional<KnownPedestrianRouteKnowledge> movementKnowledge(MovementOrder order) { return Optional.empty(); }
        public Optional<KnownPedestrianRouteKnowledge> activityKnowledge(MovementOrder order) { return Optional.empty(); }
    }
}
