package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.GuardRecruitmentState;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Disposable coverage continuation. The security actor alone persists missions and watch clocks. */
final class FrontierV3OwnedGuardPatrol {
    record Result(Optional<GuardMission> mission, Optional<KnownPedestrianRouteKnowledge> knowledge, Optional<ProtectedTarget> target, String gate) { }
    private record Roster(io.farfrontier.palemirror.frontier.v3.api.SubjectId id, Optional<SurfaceAnchor> station) { }
    private record Input(FrontierWorldState geometry, GuardDuty duty, ActorActuationFacts body,
            List<GuardDuty> roster, List<ServiceAccessBoundary> services, long ordinal) {
        List<Roster> reservations() { return roster.stream().map(value -> new Roster(value.id(), value.mission().map(GuardMission::station))).toList(); }
    }
    private record Selected(GuardPostSelection.Result result, KnownPedestrianRouteKnowledge knowledge, ProtectionObligations.Read obligations) { }
    private static final class Planning {
        final Input input;
        final PedestrianPreparationWaitIndex.Key key;
        KnownPedestrianRouteKnowledge knowledge;
        volatile FrontierWorldState geometry, latestGeometry;
        GuardPostSelection selection;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Selected>>> future;
        boolean waiting;
        Planning(Input input) {
            this.input = input; geometry = input.geometry(); latestGeometry = geometry;
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.duty().home()),
                    new CommandId("executor:guard-post/"
                            + io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(input.body().world(), input.duty().execution().actorId())
                            + "/" + input.duty().execution().generation() + "/" + input.duty().revision()));
        }
        Optional<Selected> advance() {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            if (knowledge == null) {
                knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(geometry, input.duty().home(), List.of()).forProfile(input.body().location().navigationProfile());
            }
            if (selection == null) {
                selection = new GuardPostSelection(geometry, input.duty(), input.ordinal(), input.roster(), knowledge,
                        input.body().location().supportingSurface(), input.services());
                return Optional.empty();
            }
            selection.rebase(knowledge);
            try { return selection.advance(PreparationSliceBudget.bounded(128)).map(value -> new Selected(value, knowledge, selection.obligations())); }
            catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.status() == PedestrianRouteResult.Status.NO_PATH) throw unavailable;
                return Optional.empty(); // Existing native wait index owns the precise pending route.
            }
        }
    }
    private record Observation(io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution, GuardPostSelection.Result result) { }
    private Observation observation;
    private final Runnable ready;
    private Planning task;
    private Input negative;
    private long retryAfter;
    FrontierV3OwnedGuardPatrol(Runnable ready) { this.ready = ready; }
    Result advance(FrontierV3ResidentEnvironment environment, GuardRecruitmentState home,
            GuardDuty duty, ActorActuationFacts body, boolean arrived, boolean blocked, List<ServiceAccessBoundary> services, long tick) {
        var mission = duty.mission().orElse(null); var rules = environment.geometry().bootstrap().ruleset().security();
        if (mission != null && !blocked && !mission.target().equals(duty.home())) {
            if (!arrived) { clear(); return idle("PATROL_MOVING"); }
            if (mission.watchUntil() == 0) { clear(); return new Result(Optional.of(mission.watching(Math.addExact(tick, rules.watchTicks()))), Optional.empty(), Optional.empty(), "BEGIN_WATCH"); }
            if (tick < mission.watchUntil()) { clear(); return idle("WATCHING"); }
        }
        if (!GuardRelief.onWatch(duty, environment.geometry().bootstrap().ruleset().residentLife(), tick)) { clear(); return idle("OFF_WATCH"); }
        long ordinal = mission == null ? 0 : Math.incrementExact(mission.visitOrdinal());
        var roster = home.appointments().values().stream().map(GuardRecruitmentState.Appointment::duty).sorted(Comparator.comparing(GuardDuty::id)).toList();
        var current = new Input(environment.geometry(), duty, body, roster, List.copyOf(services), ordinal);
        if (task != null && !matches(task.input, current)) clear();
        if (negative != null && matches(negative, current)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(negative.geometry(), current.geometry()) && tick < retryAfter) return idle("NO_REACHABLE_POST");
        if (task == null) task = new Planning(current);
        var selected = task; if (selected.future == null || selected.future.isDone()) selected.latestGeometry = current.geometry();
        if (selected.waiting && !FrontierV3ResidentNavigation.nativeReady(selected.key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(selected.geometry, selected.latestGeometry)) return idle("WAITING_POST_ROUTE");
        selected.waiting = false;
        if (selected.future != null) {
            if (!selected.future.isDone()) return idle("PREPARING_POST");
            var step = selected.future.join(); selected.future = null;
            if (step.observation().result().isEmpty()) {
                selected.waiting = FrontierV3ResidentNavigation.awaitNative(selected.key, step, ready); return idle("WAITING_POST_ROUTE");
            }
            var result = step.observation().result().orElseThrow();
            if (!result.obligations().current(current.geometry(), duty.home())) { clear(); return idle("REFRESHING_POST_OBLIGATIONS"); }
            observation = new Observation(duty.execution(), result.result());
            var next = result.result().mission(); var knowledge = result.knowledge();
            var target = next.flatMap(missionValue -> result.obligations().targets().stream()
                    .filter(value -> value.kind() == missionValue.targetKind() && value.id().equals(missionValue.target())).findFirst());
            clear();
            if (next.isEmpty()) { negative = current; retryAfter = Math.addExact(tick, rules.watchTicks()); }
            return new Result(next, Optional.of(knowledge), target, next.isPresent() ? "SELECTING_POST" : "NO_REACHABLE_POST");
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(selected.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Selected>>>prepareOwnerSlices(selected.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            var step = PedestrianRoutePlanning.prepare(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(selected::advance)));
            return PedestrianRoutePlanning.completedStep(step);
        }).ifPresent(future -> { selected.future = future; future.whenComplete((ignored, error) -> ready.run()); });
        return idle("PREPARING_POST");
    }
    String diagnostic(GuardDuty duty) {
        if (observation == null || !observation.execution().equals(duty.execution())) return "";
        var result = observation.result(); var value = new com.google.gson.JsonObject();
        value.addProperty("targetCount", result.targetCount()); value.addProperty("attemptedTargets", result.attemptedTargets());
        var attempts = new com.google.gson.JsonArray();
        for (var attempt : result.attempts()) {
            var row = new com.google.gson.JsonObject(); row.addProperty("target", attempt.target().id().value());
            row.addProperty("kind", attempt.target().kind().name()); row.addProperty("supportY", attempt.target().observationAnchor().y());
            row.addProperty("sampled", attempt.sampled()); row.addProperty("withinArea", attempt.withinArea());
            row.addProperty("walkable", attempt.walkable()); row.addProperty("available", attempt.available());
            row.addProperty("idleContacts", attempt.idleContacts()); row.addProperty("candidates", attempt.candidates()); row.addProperty("noPath", attempt.noPath());
            attempts.add(row);
        }
        value.add("attempts", attempts); return ",\"guardPostSearch\":" + value;
    }
    private static boolean matches(Input old, Input current) {
        return old.duty().equals(current.duty()) && old.body().execution().equals(current.body().execution())
                && old.body().executionAdmitted() == current.body().executionAdmitted() && old.body().body().equals(current.body().body())
                && old.body().location().supportingSurface().equals(current.body().location().supportingSurface())
                && old.body().location().navigationProfile().equals(current.body().location().navigationProfile())
                && old.reservations().equals(current.reservations()) && old.services().equals(current.services())
                && old.geometry().bootstrap() == current.geometry().bootstrap();
    }
    private static Result idle(String gate) { return new Result(Optional.empty(), Optional.empty(), Optional.empty(), gate); }
    void clear() {
        if (task != null) {
            if (task.future != null) task.future.cancel(false);
            FrontierV3ResidentNavigation.releaseNative(task.key);
        }
        task = null; negative = null; retryAfter = 0;
    }
}
