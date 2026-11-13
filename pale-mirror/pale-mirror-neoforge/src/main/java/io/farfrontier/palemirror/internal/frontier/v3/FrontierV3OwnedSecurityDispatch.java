package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatReactionPolicy;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Home-addressed disposable preparation and canonical-clock wakeups. Security alone journals response decisions. */
final class FrontierV3OwnedSecurityDispatch {
    private record Peers(Map<SubjectId, ActorActuationFacts> bodies, Map<SubjectId, ExactEquipmentState> equipment, ResidentWorkPermissions work) { }
    private final FrontierBootstrap bootstrap;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<SubjectId, Review> reviews = new LinkedHashMap<>();
    private final NavigableMap<Long, Set<SubjectId>> deadlines = new TreeMap<>();
    private final Map<SubjectId, Long> scheduled = new HashMap<>();
    FrontierV3OwnedSecurityDispatch(FrontierBootstrap bootstrap, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents,
            FrontierV3SecurityOwners.Bindings bindings, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.residents = residents; this.bindings = bindings; this.system = system; this.ready = ready;
    }
    void advance(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime) {
        long tick = level.getGameTime();
        var budget = new FrontierV3PhysicalTransitionBudget(1_000_000L, System::nanoTime);
        for (int count = 0; count < 64 && !deadlines.isEmpty() && deadlines.firstKey() <= tick && budget.tryStart(); count++) {
            var due = deadlines.firstEntry(); var homes = due.getValue().iterator(); var home = homes.next(); homes.remove();
            if (due.getValue().isEmpty()) deadlines.pollFirstEntry();
            scheduled.remove(home); bindings.responseReady(home);
        }
        for (int count = 0; count < 8 && budget.tryStart(); count++) {
            var id = bindings.pollResponseReady(); if (id == null) return;
            var home = bindings.homes().get(id); if (home == null) continue;
            var review = reviews.computeIfAbsent(id, ignored -> new Review(home));
            try { schedule(id, review.failure == null ? review.advance(runtime, tick) : Long.MAX_VALUE); }
            catch (RuntimeException failure) {
                review.cancelComputation(); review.failure = failure; review.gate = "CONFLICT"; schedule(id, Long.MAX_VALUE);
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error("PMV3_OWNED_SECURITY_DISPATCH_CONFLICT home={}", id, failure);
            }
        }
    }
    private void schedule(SubjectId home, long tick) {
        var old = scheduled.remove(home);
        if (old != null) { var set = deadlines.get(old); set.remove(home); if (set.isEmpty()) deadlines.remove(old); }
        if (tick != Long.MAX_VALUE) { scheduled.put(home, tick); deadlines.computeIfAbsent(tick, ignored -> new LinkedHashSet<>()).add(home); }
    }
    String diagnostic(SubjectId home) { var review = reviews.get(home); return review == null ? "IDLE" : review.gate; }
    private Peers peers(GuardRecruitmentState home) {
        var bodies = new LinkedHashMap<SubjectId, ActorActuationFacts>(); var items = new LinkedHashMap<SubjectId, ExactEquipmentState>();
        var economy = bindings.economies().get(home.owner().subject());
        if (economy == null || economy.failed() || economy.state().isEmpty()) return null;
        for (var appointment : home.appointments().values()) {
            var duty = appointment.duty(); var resident = residents.get(duty.execution().actorId()); var item = bindings.equipment().get(duty.weapon());
            var body = resident == null ? Optional.<ActorActuationFacts>empty() : resident.actuationFacts();
            if (body.isEmpty() || item == null || item.failed() || item.state().isEmpty()) return null;
            bodies.put(duty.execution().actorId(), body.orElseThrow()); items.put(duty.weapon(), item.state().orElseThrow());
        }
        return new Peers(Map.copyOf(bodies), Map.copyOf(items), economy.state().orElseThrow().permissions());
    }
    private final class Review {
        final FrontierV3SecurityOwners.Handle home;
        ProtectionObligations.Calculation coverage;
        ProtectionObligations.Read geometry;
        CompletableFuture<ProtectionObligations.Read> coverageFuture;
        CompletableFuture<SecurityAllocation> computation;
        CompletableFuture<PersistentSettlementSecurity.Receipt> delivery;
        SecurityAllocation.Calculation calculation;
        Map<SubjectId, ActorActuationFacts> observed = Map.of();
        SecurityAllocation selected, cached;
        Map<SubjectId, ActorActuationFacts> cachedBodies = Map.of();
        SecurityState cachedKnowledge;
        long nextAt;
        String gate = "RECOVERING";
        Throwable failure;
        Review(FrontierV3SecurityOwners.Handle home) { this.home = home; }
        private void wake() { bindings.responseReady(home.owner().subject()); ready.run(); }
        long advance(FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime, long tick) {
            if (home.failed() || home.view().isEmpty()) { gate = "WAITING_SECURITY_OWNER"; return tick + bootstrap.ruleset().security().observationInterval(); }
            if (delivery != null) {
                if (!delivery.isDone()) { gate = "WAITING_RESPONSE_ADMISSION"; return Long.MAX_VALUE; }
                try {
                    var reply = delivery.join(); home.published(new PersistentSettlementSecurity.Projection(reply.state().revision(), reply.state()));
                    if (reply.status() != PersistentSettlementSecurity.Status.REFUSED) {
                        cached = selected; cachedBodies = observed; cachedKnowledge = GuardResponseReviewPermission.knowledge(reply.state());
                        nextAt = Math.addExact(tick, bootstrap.ruleset().security().contactRefreshTicks());
                    } else { cached = null; nextAt = tick; }
                } catch (java.util.concurrent.CompletionException unavailable) { gate = "RECONCILING_RESPONSE_DELIVERY"; }
                delivery = null; selected = null;
            }
            var state = home.view().orElseThrow().state(); var knowledge = GuardResponseReviewPermission.knowledge(state);
            if (knowledge.contacts().isEmpty() && knowledge.responses().isEmpty() && knowledge.awareness().harms().isEmpty() && knowledge.awareness().sights().isEmpty()) {
                cancelComputation(); cached = null; gate = "NO_ACTIVE_KNOWLEDGE"; return Long.MAX_VALUE;
            }
            var peers = peers(state);
            if (peers == null) { gate = "WAITING_DISPATCH_PEERS"; return tick + bootstrap.ruleset().security().observationInterval(); }
            var world = runtime.decodedState().orElseThrow();
            if (geometry != null && !geometry.current(world, home.owner().subject())) { geometry = null; coverage = null; cancelComputation(); cached = null; }
            if (geometry == null) {
                if (coverageFuture != null) {
                    if (!coverageFuture.isDone()) { gate = "PREPARING_PROTECTION_AREAS"; return Long.MAX_VALUE; }
                    geometry = coverageFuture.join(); coverageFuture = null;
                    if (!geometry.current(world, home.owner().subject())) { geometry = null; coverage = null; return tick + 1; }
                } else {
                    if (coverage == null) coverage = ProtectionObligations.prepare(world, home.owner().subject());
                    var cursor = coverage;
                    runtime.<ProtectionObligations.Read>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.owner().subject()),
                            ScheduledExecutionUrgency.COMBAT, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() ->
                                cursor.advance(PreparationSliceBudget.bounded(256)) ? Optional.of(cursor.result()) : Optional.empty())))
                            .ifPresent(future -> { coverageFuture = future; future.whenComplete((ignored, failure) -> wake()); });
                    gate = "PREPARING_PROTECTION_AREAS"; return coverageFuture == null ? tick + 1 : Long.MAX_VALUE;
                }
            }
            if (cached != null && tick < nextAt && knowledge.equals(cachedKnowledge)
                    && new GuardResponseReviewPermission(state, cached, cachedBodies, peers.bodies(), peers.equipment(), peers.work(), tick).participantsCurrent()) {
                gate = "RETAINED_RESPONSE_REVIEW"; return nextAt;
            }
            if (computation != null) {
                if (!computation.isDone()) { gate = "PREPARING_RESPONSE_ALLOCATION"; return Long.MAX_VALUE; }
                selected = computation.join(); computation = null; calculation = null;
                // A changed local contact/role is handled by the owner. Ordinary pose changes remain dated observations.
                if (!selected.timeValid(tick) || tick - selected.evaluatedAt() > bootstrap.ruleset().security().contactRefreshTicks()
                        || !selected.inputs().knowledge().equals(knowledge)) { selected = null; return tick + 1; }
                var read = selected;
                delivery = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                        reply -> new PersistentSettlementSecurity.SelectResponses(read, observed, peers.bodies(), peers.equipment(), tick, reply),
                        Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                delivery.whenComplete((ignored, failure) -> wake()); gate = "PUBLISHING_RESPONSE_ALLOCATION"; return Long.MAX_VALUE;
            }
            if (calculation == null) {
                observed = peers.bodies();
                var defenders = state.appointments().values().stream().sorted(Comparator.comparing(value -> value.duty().id()))
                        .filter(value -> peers.bodies().get(value.duty().execution().actorId()).location().condition().status() == ActorLifeStatus.ALIVE)
                        .map(value -> {
                            boolean eligible = GuardResponseReviewPermission.eligible(value, peers.bodies().get(value.duty().execution().actorId()), peers.equipment().get(value.duty().weapon()), peers.work());
                            var awaiting = eligible ? state.security().response(value.duty().id()).filter(response ->
                                    !value.duty().mission().flatMap(GuardMission::response).equals(Optional.of(response.contact().target()))) : Optional.<SecurityState.Response>empty();
                            return new SecurityAllocation.Defender(value.duty(), peers.bodies().get(value.duty().execution().actorId()).location().supportingSurface(), eligible, awaiting);
                        }).toList();
                var areas = geometry.targets().stream().map(value -> new CombatReactionPolicy.Area(value.observationAnchor(), bootstrap.ruleset().security().pursuitMargin())).toList();
                var town = FrontierWorldStateSupport.settlement(bootstrap, home.owner().subject());
                calculation = new SecurityAllocation.Calculation(new SecurityAllocation.Inputs(home.owner().subject(), bootstrap.ruleset().security(),
                        new SurfaceAnchor(town.anchor()), areas, defenders, knowledge, bootstrap.ruleset().labour().entries().containsKey(ResidentWorkKind.GUARD),
                        bootstrap.ruleset().resourceHarvestColdTravelTicksPerEdge()), tick);
            }
            var cursor = calculation;
            runtime.<SecurityAllocation>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.owner().subject()), ScheduledExecutionUrgency.COMBAT,
                    () -> cursor.advance(PreparationSliceBudget.bounded(128)))
                    .ifPresent(future -> { computation = future; future.whenComplete((ignored, failure) -> wake()); });
            gate = "PREPARING_RESPONSE_ALLOCATION"; return computation == null ? tick + 1 : Long.MAX_VALUE;
        }
        void cancelComputation() {
            if (computation != null) computation.cancel(false);
            computation = null; calculation = null;
        }
    }
}
