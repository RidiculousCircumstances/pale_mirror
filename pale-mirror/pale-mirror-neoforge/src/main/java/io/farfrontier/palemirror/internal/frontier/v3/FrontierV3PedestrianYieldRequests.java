package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/** Bounded HOT courtesy requests, never a body actuator, service permit or canonical activity. */
final class FrontierV3PedestrianYieldRequests {
    private static final int MAX_REQUESTS = 256;
    static final int MAX_CHAIN = 32; // Same bound as simultaneous native courtesy bodies.
    private static final int MAX_RETAINED_TICKS = 100; // Stale-evidence safety bound, not a retry cadence.
    record Blocker(ActorBodyId body, java.util.UUID entity, AABB observedBounds) { }
    record Link(java.util.UUID requester, WeakReference<Mob> source,
                FrontierV3GoalNavigation.ProviderPermission permission, FrontierV3MinecraftGoalNavigation.Demand demand) {
        Link {
            java.util.Objects.requireNonNull(requester); java.util.Objects.requireNonNull(source);
            java.util.Objects.requireNonNull(permission); java.util.Objects.requireNonNull(demand);
        }
        boolean current(ServerLevel level) {
            Mob body = source.get();
            return body != null && body.getUUID().equals(requester) && body.level() == level
                    && body.isAlive() && !body.isRemoved() && permission.current(body)
                    && FrontierV3MinecraftGoalNavigation.hasCommand(body, demand);
        }
    }
    record Request(java.util.UUID requester, WeakReference<Mob> source,
                   FrontierV3GoalNavigation.ProviderPermission permission, FrontierV3MinecraftGoalNavigation.Demand demand, List<Blocker> blockers,
                   List<BlockPosition> passage, long refreshedAt, List<Link> ancestors) {
        Request {
            java.util.Objects.requireNonNull(requester); java.util.Objects.requireNonNull(source);
            java.util.Objects.requireNonNull(permission); java.util.Objects.requireNonNull(demand);
            blockers = List.copyOf(blockers); passage = List.copyOf(passage); ancestors = List.copyOf(ancestors);
            if (blockers.isEmpty() || passage.isEmpty() || passage.size() > FrontierV3PhysicalPathPolicy.MAX_PATH_NODES)
                throw new IllegalArgumentException("courtesy request lacks bounded native obstruction evidence");
            if (!canAppend(ancestors.stream().map(Link::requester).toList(), requester))
                throw new IllegalArgumentException("cyclic or oversized native courtesy chain");
        }
        Link link() { return new Link(requester, source, permission, demand); }
        boolean lineageCurrent(ServerLevel level) { return ancestors.stream().allMatch(link -> link.current(level)); }
        List<Link> continuation() {
            return java.util.stream.Stream.concat(ancestors.stream(), java.util.stream.Stream.of(link())).toList();
        }
        boolean current(ServerLevel level) {
            return link().current(level) && lineageCurrent(level)
                    && level.getGameTime() - refreshedAt <= MAX_RETAINED_TICKS;
        }
    }
    private static final Map<Mob, Request> REQUESTS = new WeakHashMap<>();
    private FrontierV3PedestrianYieldRequests() { }

    static void request(ServerLevel level, Mob requester, FrontierV3GoalNavigation.ProviderPermission permission,
                        FrontierV3PedestrianTraffic.Query evidence, FrontierV3MinecraftGoalNavigation.Demand demand) {
        if (!permission.current(requester)) return;
        prune();
        var parent = FrontierV3PedestrianCourtesy.requestFor(requester);
        var ancestors = parent.map(Request::continuation).orElse(List.of());
        if (!canAppend(ancestors.stream().map(Link::requester).toList(), requester.getUUID())) {
            REQUESTS.remove(requester); return;
        }
        List<Blocker> blockers = evidence.blockers().stream().map(observed -> {
            if (ancestors.stream().anyMatch(link -> link.requester().equals(observed.id()))) return Optional.<Blocker>empty();
            var entity = level.getEntity(observed.id());
            if (!(entity instanceof Mob mob) || !mob.isAlive()) return Optional.<Blocker>empty();
            return FrontierV3ActorCarrierComposition.declaredBy(mob).map(declaration -> new Blocker(
                    new ActorBodyId(declaration.actorId(), declaration.epoch()), observed.id(), observed.bounds()));
        }).flatMap(Optional::stream).toList();
        if (blockers.isEmpty()) { REQUESTS.remove(requester); return; }
        if (!REQUESTS.containsKey(requester) && REQUESTS.size() >= MAX_REQUESTS) return;
        REQUESTS.put(requester, new Request(requester.getUUID(), new WeakReference<>(requester), permission,
                demand, blockers, evidence.passage(), level.getGameTime(), ancestors));
    }

    static boolean canAppend(List<java.util.UUID> ancestors, java.util.UUID requester) {
        return ancestors.size() < MAX_CHAIN && !ancestors.contains(requester)
                && new java.util.HashSet<>(ancestors).size() == ancestors.size();
    }

    /** The participant's own activity decides whether it can yield under its own exact permission. */
    static Optional<Request> forBody(ServerLevel level, Mob body, ActorBodyId identity,
                                     java.util.function.Predicate<Mob> canYield) {
        return forBody(level, body, identity, canYield, ignored -> true);
    }
    static Optional<Request> forBody(ServerLevel level, Mob body, ActorBodyId identity,
            java.util.function.Predicate<Mob> canYield, java.util.function.Predicate<Request> usable) {
        prune();
        var own = outgoing(level, body).orElse(null);
        return REQUESTS.values().stream().filter(request -> request.current(level))
                .filter(request -> request.ancestors().stream().noneMatch(link -> link.requester().equals(body.getUUID())))
                .filter(request -> request.blockers().stream().anyMatch(blocker ->
                        matches(blocker, body.getUUID(), identity, body.getBoundingBox())))
                .filter(request -> winsReciprocal(root(request), request.requester(),
                        own == null ? body.getUUID() : root(own), body.getUUID(),
                        reciprocal(own, request.requester()) && canYield.test(request.source().get())))
                .filter(usable)
                .min(java.util.Comparator.comparing(FrontierV3PedestrianYieldRequests::root).thenComparing(Request::requester));
    }
    static java.util.UUID root(Request request) {
        return request.ancestors().isEmpty() ? request.requester() : request.ancestors().getFirst().requester();
    }

    /** A delegated clearance retains its root's priority. Same-root siblings
     * still elect one participant, without asking an ancestor to yield. */
    static boolean winsReciprocal(java.util.UUID requesterRoot, java.util.UUID requester,
            java.util.UUID blockerRoot, java.util.UUID blocker, boolean reciprocal) {
        int roots = requesterRoot.compareTo(blockerRoot);
        return !reciprocal || roots < 0 || roots == 0 && requester.compareTo(blocker) < 0;
    }

    private static boolean reciprocal(Request own, java.util.UUID requester) {
        return own != null && own.blockers().stream().anyMatch(blocker -> blocker.entity().equals(requester));
    }

    /** Detached negative-search inputs only. Never re-enters permission checks or authorizes a yield. */
    static List<Request> inputsFor(Mob body, ActorBodyId identity) {
        return REQUESTS.values().stream().filter(request -> request.blockers().stream().anyMatch(blocker ->
                matches(blocker, body.getUUID(), identity, body.getBoundingBox()))).sorted(java.util.Comparator.comparing(Request::requester)).toList();
    }

    static List<Blocker> candidates(ServerLevel level) {
        prune();
        return REQUESTS.values().stream().filter(request -> request.current(level))
                .flatMap(request -> request.blockers().stream()).distinct()
                .sorted(java.util.Comparator.comparing(Blocker::entity)).toList();
    }

    static boolean matches(Blocker blocker, java.util.UUID entity, ActorBodyId identity, AABB currentBounds) {
        return blocker.entity().equals(entity) && blocker.body().equals(identity)
                && blocker.observedBounds().intersects(currentBounds);
    }

    static void clear(Mob requester) { REQUESTS.remove(requester); }

    static Optional<Request> outgoing(ServerLevel level, Mob requester) {
        return Optional.ofNullable(REQUESTS.get(requester)).filter(request -> request.current(level));
    }

    static List<ActorBodyId> observedBlockers(Mob requester) {
        var request = REQUESTS.get(requester);
        return request != null && requester.level() instanceof ServerLevel level && request.current(level)
                ? request.blockers().stream().map(Blocker::body).toList() : List.of();
    }

    /** Fresh native obstruction evidence for the same exact command, after a yielding body moved aside. */
    static Optional<Request> currentPassage(ServerLevel level, Request held) {
        var body = held.source().get();
        var current = body == null ? null : REQUESTS.get(body);
        return current != null && held.permission().current(body) && current.current(level)
                && current.requester().equals(held.requester()) && held.demand().sameCommand(current.demand().stations(), current.demand().scope(), current.demand().order())
                ? Optional.of(current) : Optional.empty();
    }

    static String explanation(ServerLevel level, FrontierV3PedestrianTraffic.Query evidence) {
        return evidence.blockers().stream().map(observed -> {
            var entity = level.getEntity(observed.id());
            return entity instanceof Mob mob ? FrontierV3ActorCarrierComposition.declaredBy(mob)
                    .map(declaration -> declaration.actorId().value() + "@" + declaration.epoch())
                    .orElse("foreign:" + observed.id()) : "foreign:" + observed.id();
        }).toList() + ";passage=" + evidence.passage();
    }

    private static void prune() {
        REQUESTS.entrySet().removeIf(entry -> !(entry.getKey().level() instanceof ServerLevel level)
                || !entry.getValue().current(level));
    }
}
