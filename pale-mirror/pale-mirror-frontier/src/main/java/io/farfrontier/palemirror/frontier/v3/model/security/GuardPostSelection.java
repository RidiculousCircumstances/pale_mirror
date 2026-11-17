package io.farfrontier.palemirror.frontier.v3.model.security;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Shared coverage policy over an explicit roster and body. Owns only a disposable search cursor. */
public final class GuardPostSelection {
    public record Attempt(ProtectedTarget target, int sampled, int withinArea, int walkable, int available, int idleContacts, int candidates, int noPath) { }
    public record Result(Optional<GuardMission> mission, int targetCount, int attemptedTargets, List<Attempt> attempts) {
        public Result { Objects.requireNonNull(mission); attempts = List.copyOf(attempts); }
    }
    private final FrontierWorldState state;
    private final GuardDuty duty;
    private final long ordinal;
    private final int offset;
    private KnownPedestrianRouteKnowledge knowledge;
    private final SurfaceAnchor actorOrigin;
    private final Set<SurfaceAnchor> reserved;
    private final List<ServiceAccessBoundary> additionalServices;
    private final ServiceBoundaryComposition.TurnoverPreparation turnover;
    private final ProtectionObligations.Calculation obligations;
    private final Set<TerrainColumn> columns = new HashSet<>();
    private List<ProtectedTarget> targets;
    private int trial, column, height, candidate, firstTarget;
    private List<SurfaceAnchor> surfaces = List.of(), ranked;
    private Comparator<SurfaceAnchor> order;
    private PriorityQueue<SurfaceAnchor> best;
    private boolean checkingTurnover;
    private Result completed;
    private final Deque<Attempt> attempts = new ArrayDeque<>();
    private int sampled, withinArea, walkable, available, idleContacts, noPath;

    public GuardPostSelection(FrontierWorldState state, GuardDuty duty, long ordinal, List<GuardDuty> roster,
            KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor actorOrigin, List<ServiceAccessBoundary> additionalServices) {
        this.state = Objects.requireNonNull(state); this.duty = Objects.requireNonNull(duty); this.ordinal = ordinal;
        this.knowledge = Objects.requireNonNull(knowledge); this.actorOrigin = Objects.requireNonNull(actorOrigin);
        this.additionalServices = List.copyOf(additionalServices);
        var ids = roster.stream().map(GuardDuty::id).toList(); offset = ids.indexOf(duty.id());
        if (ordinal < 0 || offset < 0 || roster.stream().anyMatch(other -> !other.home().equals(duty.home())) || ids.stream().distinct().count() != ids.size())
            throw new IllegalArgumentException("post search needs the exact home roster and visit");
        reserved = roster.stream().filter(other -> !other.id().equals(duty.id())).flatMap(other -> other.mission().stream())
                .map(GuardMission::station).collect(java.util.stream.Collectors.toUnmodifiableSet());
        turnover = new ServiceBoundaryComposition.TurnoverPreparation(state);
        obligations = ProtectionObligations.prepare(state, duty.home());
    }
    public Set<TerrainColumn> columns() { return Set.copyOf(columns); }
    public void rebase(KnownPedestrianRouteKnowledge current) { knowledge = Objects.requireNonNull(current); }
    public ProtectionObligations.Read obligations() { return obligations.result(); }
    public Optional<Result> advance(PreparationSliceBudget budget) {
        if (completed != null) return Optional.of(completed);
        if (targets == null) {
            if (!obligations.advance(budget)) return Optional.empty();
            targets = SecurityCoverage.posts(state.bootstrap().ruleset().security(), obligations.result().targets());
            if (!targets.isEmpty()) firstTarget = SecurityCoverage.nextPostStart(targets, duty.mission().map(GuardMission::post), ordinal, offset);
        }
        while (trial < targets.size()) {
            var target = targets.get(Math.floorMod(firstTarget + trial, targets.size())); var origin = target.observationAnchor();
            if (best == null) {
                order = Comparator.comparingInt(knowledge.geometry()::traversalPenalty)
                        .thenComparingLong((SurfaceAnchor point) -> SecurityCoverage.distance(point, origin))
                        .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y);
                best = new PriorityQueue<>(8, order.reversed());
            }
            while (column < 169 || height < surfaces.size()) {
                if (checkingTurnover) {
                    var station = surfaces.get(height); var region = turnover.advance(station, budget);
                    if (region.isEmpty()) return Optional.empty();
                    if (region.orElseThrow().point().isEmpty()) {
                        idleContacts++;
                        if (best.size() < 8) best.add(station);
                        else if (order.compare(station, best.peek()) < 0) { best.poll(); best.add(station); }
                    }
                    checkingTurnover = false; height++; continue;
                }
                if (!budget.tryAcquire()) return Optional.empty();
                if (height >= surfaces.size()) {
                    int dx = column / 13 - 6, dz = column % 13 - 6;
                    if (Math.max(Math.abs(dx), Math.abs(dz)) < 3) { column++; continue; }
                    var cell = origin.offset(dx, 0, dz); columns.add(new TerrainColumn(cell.x(), cell.z()));
                    surfaces = knowledge.surfacesAt(cell.x(), cell.z()); height = 0; column++; continue;
                }
                var station = surfaces.get(height); sampled++;
                if (!SecurityCoverage.permitsPost(target, station)) { height++; continue; }
                withinArea++;
                if (knowledge.geometry().blocked(station)) { height++; continue; }
                walkable++;
                if (!reserved.contains(station) && !FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(station.support())
                        && additionalServices.stream().noneMatch(service -> service.occupied(station.standingBody()))) {
                    available++; checkingTurnover = true; continue;
                }
                height++;
            }
            if (ranked == null) ranked = best.stream().sorted(order).toList();
            while (candidate < ranked.size()) {
                if (!budget.tryAcquire()) return Optional.empty();
                var station = ranked.get(candidate);
                try {
                    if (!knowledge.clearStation(station)) { candidate++; continue; }
                    knowledge.plannedBetween(actorOrigin, station);
                    observe(target);
                    completed = new Result(Optional.of(new GuardMission(target.kind(), target.id(), station, ordinal, 0, GuardMission.Stage.PATROL)),
                            targets.size(), trial + 1, List.copyOf(attempts));
                    return Optional.of(completed);
                } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    if (unavailable.status() != PedestrianRouteResult.Status.NO_PATH) throw unavailable;
                    noPath++; candidate++;
                }
            }
            observe(target);
            sampled = 0; withinArea = 0; walkable = 0; available = 0; idleContacts = 0; noPath = 0;
            trial++; column = 0; height = 0; candidate = 0; surfaces = List.of(); best = null; ranked = null;
        }
        completed = new Result(Optional.empty(), targets.size(), trial, List.copyOf(attempts)); return Optional.of(completed);
    }
    private void observe(ProtectedTarget target) {
        if (attempts.size() == 16) attempts.removeFirst();
        attempts.addLast(new Attempt(target, sampled, withinArea, walkable, available, idleContacts, best.size(), noPath));
    }
}
