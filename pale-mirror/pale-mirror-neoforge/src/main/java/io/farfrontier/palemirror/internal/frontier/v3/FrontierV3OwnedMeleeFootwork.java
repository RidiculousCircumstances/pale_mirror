package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.GuardRecruitmentState;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Disposable preparation of the shared technique's standing candidates. No native movement or canonical state. */
final class FrontierV3OwnedMeleeFootwork {
    private record Input(FrontierV3MeleeGuidance.Footwork request, FrontierWorldState geometry, io.farfrontier.palemirror.frontier.v3.api.SubjectId home, MeleeSector sector, List<SurfaceAnchor> reserved) { }
    private static final class Task {
        final Input input;
        volatile FrontierWorldState latestGeometry;
        FrontierWorldState geometry;
        KnownPedestrianRouteKnowledge knowledge;
        PedestrianInteractionStations.Search search;
        CompletableFuture<List<SurfaceAnchor>> future;
        Task(Input input) { this.input = input; geometry = input.geometry(); latestGeometry = geometry; }
        Optional<List<SurfaceAnchor>> advance() {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            var request = input.request();
            if (knowledge == null) {
                knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(geometry, input.home(), List.of())
                        .forProfile(request.order().navigation());
            }
            if (search == null) { search = new PedestrianInteractionStations.Search(knowledge.geometry(), request.origin(), 4, Set.of()); return Optional.empty(); }
            search.rebase(knowledge.geometry());
            return search.advance(128).map(supported -> MeleeFootwork.candidates(input.sector(), request.order(), request.strike().attack(),
                    request.origin(), request.target(), supported, input.geometry().bootstrap().ruleset().melee()).stream()
                    .filter(point -> !input.reserved().contains(point) && knowledge.clearStation(point)).toList());
        }
    }
    private final Runnable ready;
    private Task task;
    FrontierV3OwnedMeleeFootwork(Runnable ready) { this.ready = ready; }
    Optional<SurfaceAnchor> select(FrontierV3ResidentEnvironment environment, FrontierV3MeleeGuidance.Footwork request,
            GuardRecruitmentState home, CombatState mechanics) {
        var reserved = home.appointments().values().stream().map(GuardRecruitmentState.Appointment::duty)
                .filter(duty -> !duty.execution().equals(request.order().execution())).flatMap(duty -> duty.mission().stream())
                .map(io.farfrontier.palemirror.frontier.v3.model.security.GuardMission::station).distinct().sorted(Comparator.comparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::z)).toList();
        var current = new Input(request, environment.geometry(), home.owner().subject(), MeleeTactics.sector(mechanics, request.order(), request.tick(), environment.geometry().bootstrap().ruleset().melee()), reserved);
        if (task != null && !matches(task.input, current)) clear();
        if (task == null) task = new Task(current);
        var selected = task; if (selected.future == null) selected.latestGeometry = current.geometry();
        if (selected.future != null) return selected.future.isDone() ? selected.future.join().stream().findFirst() : Optional.empty();
        environment.<List<SurfaceAnchor>>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT, home.owner().subject()),
                ScheduledExecutionUrgency.COMBAT, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(selected::advance)))
                .ifPresent(future -> { selected.future = future; future.whenComplete((ignored, failure) -> ready.run()); });
        return Optional.empty();
    }
    private static boolean matches(Input old, Input current) {
        var a = old.request(); var b = current.request();
        return a.strike().equals(b.strike()) && a.order().equals(b.order()) && a.origin().equals(b.origin()) && a.target().equals(b.target())
                && old.home().equals(current.home()) && old.sector().equals(current.sector()) && old.reserved().equals(current.reserved())
                && old.geometry().bootstrap() == current.geometry().bootstrap();
    }
    void retain(Optional<MeleeStrike> strike) { if (task != null && strike.filter(task.input.request().strike()::equals).isEmpty()) clear(); }
    void clear() { if (task != null && task.future != null) task.future.cancel(false); task = null; }
}
