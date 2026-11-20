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

/** Disposable search computation; the home security actor retains every mission, sighting and pause. */
final class FrontierV3OwnedGuardSearch {
    record Result(Optional<GuardMission> mission, Optional<KnownPedestrianRouteKnowledge> knowledge,
            Optional<SecurityState.Contact> sighting, long observationRevision, boolean exhausted, String gate,
            Optional<SecurityState.Response> response, long approachTravelTicks) { }
    private enum Purpose { INVESTIGATION, COLD_RESPONSE }
    private record Input(FrontierWorldState geometry, GuardDuty duty, ActorActuationFacts body,
            List<GuardDuty> roster, SecurityState.Response response, SecurityState.Contact sighting, long observationRevision, boolean probe, Purpose purpose) { }
    private static final class Planning {
        final Input input;
        final PedestrianPreparationWaitIndex.Key key;
        KnownPedestrianRouteKnowledge knowledge;
        volatile FrontierWorldState geometry, latestGeometry;
        GuardSearchSelection selection;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<GuardSearchSelection.Result>>> future;
        boolean waiting;
        Planning(Input input) {
            this.input = input; geometry = input.geometry(); latestGeometry = geometry;
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT, input.duty().home()),
                    new CommandId("executor:guard-search/" + io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(input.body().world(), input.duty().execution().actorId())
                            + "/" + input.duty().execution().generation() + "/" + input.duty().revision()));
        }
        Optional<GuardSearchSelection.Result> advance() {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            if (knowledge == null) {
                knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(geometry, input.duty().home(), List.of()).forProfile(input.body().location().navigationProfile());
            }
            if (selection == null) {
                selection = new GuardSearchSelection(geometry, input.duty(), input.response(), input.sighting(), input.roster(), knowledge,
                        input.body().location().supportingSurface(), input.probe());
                return Optional.empty();
            }
            selection.rebase(knowledge);
            try { return selection.advance(PreparationSliceBudget.bounded(128)); }
            catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.status() == PedestrianRouteResult.Status.NO_PATH) throw unavailable;
                return Optional.empty();
            }
        }
    }
    private final Runnable ready;
    private Planning task;
    private Input negative;
    private long retryAfter;
    private GuardSearchSelection.Result observation;
    private long observedRevision;
    private int observedProbe;
    FrontierV3OwnedGuardSearch(Runnable ready) { this.ready = ready; }
    Result advance(FrontierV3ResidentEnvironment environment, GuardRecruitmentState home,
            GuardDuty duty, ActorActuationFacts body, boolean arrived, long tick) {
        var previous = duty.mission().orElseGet(() -> new GuardMission(ProtectedTarget.Kind.SETTLEMENT, duty.home(),
                body.location().supportingSurface(), 0, 0, GuardMission.Stage.PATROL)); var rules = environment.geometry().bootstrap().ruleset().security();
        var assigned = home.security().response(duty.id());
        var target = assigned.map(value -> value.contact().target()).or(previous::response).orElseThrow();
        var mission = previous.response().equals(Optional.of(target)) ? previous : previous.responding(previous.station(), target);
        var contact = Optional.ofNullable(home.security().contact(duty.home(), target));
        boolean retained = assigned.filter(value -> value.contact().home().equals(duty.home())
                && value.contact().target().equals(target)
                && contact.filter(sighting -> value.retains(sighting, tick, rules.investigationTicks())
                    && value.engagement().contains(new SurfaceAnchor(sighting.position()))).isPresent()).isPresent();
        if (!retained) { clear(); return result(home, duty, contact, Optional.of(mission.post().mission()), false, "RETURN_FROM_EXPIRED_SEARCH"); }
        var sighting = contact.orElseThrow();
        if (sighting.current(tick, rules.contactLifetime())) { clear(); return result(home, duty, contact, Optional.empty(), false, "REACQUIRED_CONTACT"); }
        var search = mission.response().equals(Optional.of(sighting.target())) ? mission.search().filter(value -> value.sightingRevision() == sighting.revision()) : Optional.<GuardMission.Search>empty();
        boolean probe = search.isPresent();
        if (probe) {
            var progress = search.orElseThrow();
            if (!arrived) { clear(); return result(home, duty, contact, Optional.empty(), false, "SEARCH_MOVING"); }
            if (progress.pauseUntil() == 0) {
                clear(); return new Result(Optional.of(mission.searching(mission.station(), progress.probe(),
                        Math.addExact(tick, rules.searchPauseTicks()), progress.sightingRevision())), Optional.empty(), contact,
                        home.security().observationRevision(), false, "BEGIN_SEARCH_PAUSE",
                        Optional.of(assigned.orElseThrow().searching(sighting, tick, rules.investigationTicks())), -1);
            }
            if (tick < progress.pauseUntil()) { clear(); return result(home, duty, contact, Optional.empty(), false, "SEARCH_PAUSING"); }
            if (progress.probe() >= rules.searchProbes()) { clear(); return result(home, duty, contact, Optional.of(mission.post().mission()), true, "RETURN_FROM_COMPLETED_SEARCH"); }
        }
        var roster = home.appointments().values().stream().map(GuardRecruitmentState.Appointment::duty).sorted(Comparator.comparing(GuardDuty::id)).toList();
        var current = new Input(environment.geometry(), duty, body, roster, assigned.orElseThrow(), sighting, home.security().observationRevision(), probe, Purpose.INVESTIGATION);
        return prepare(environment, home, current, tick);
    }
    Result advanceResponse(FrontierV3ResidentEnvironment environment, GuardRecruitmentState home,
            GuardDuty duty, ActorActuationFacts body, long tick) {
        var response = home.security().response(duty.id());
        var contact = response.map(value -> home.security().contacts().get(value.contact()));
        var policy = environment.geometry().bootstrap().ruleset().security();
        if (contact.filter(value -> response.orElseThrow().retains(value, tick, policy.investigationTicks())
                && response.orElseThrow().engagement().contains(new SurfaceAnchor(value.position()))).isEmpty()) {
            clear(); return result(home, duty, contact, Optional.empty(), false, "WAITING_ASSIGNED_CONTACT");
        }
        var sighting = contact.orElseThrow();
        if (duty.mission().filter(mission -> mission.stage() == GuardMission.Stage.INTERCEPT
                && mission.response().equals(Optional.of(sighting.target())) && response.orElseThrow().engagement().contains(mission.station())
                && SecurityCoverage.distance(mission.station(), new SurfaceAnchor(sighting.position())) <= GuardResponse.MAX_CONTACT_STATION_DISTANCE).isPresent()) {
            clear(); return result(home, duty, contact, Optional.empty(), false, "COLD_RESPONSE_APPROACH");
        }
        var roster = home.appointments().values().stream().map(GuardRecruitmentState.Appointment::duty).sorted(Comparator.comparing(GuardDuty::id)).toList();
        return prepare(environment, home, new Input(environment.geometry(), duty, body, roster, response.orElseThrow(), sighting,
                home.security().observationRevision(), false, Purpose.COLD_RESPONSE), tick);
    }
    private Result prepare(FrontierV3ResidentEnvironment environment, GuardRecruitmentState home, Input current, long tick) {
        var duty = current.duty(); var contact = Optional.of(current.sighting()); var sighting = current.sighting();
        var mission = duty.mission().orElseGet(() -> new GuardMission(ProtectedTarget.Kind.SETTLEMENT, duty.home(),
                current.body().location().supportingSurface(), 0, 0, GuardMission.Stage.PATROL));
        var search = mission.response().equals(Optional.of(sighting.target())) ? mission.search().filter(value -> value.sightingRevision() == sighting.revision()) : Optional.<GuardMission.Search>empty();
        var rules = environment.geometry().bootstrap().ruleset().security();
        boolean probe = current.probe();
        if (task != null && !matches(task.input, current)) clear();
        if (negative != null && matches(negative, current)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(negative.geometry(), current.geometry()) && tick < retryAfter)
            return result(home, duty, contact, Optional.empty(), false, "NO_REACHABLE_LAST_SEEN_STATION");
        if (task == null) task = new Planning(current);
        var selected = task; if (selected.future == null) selected.latestGeometry = current.geometry();
        if (selected.waiting && !FrontierV3ResidentNavigation.nativeReady(selected.key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(selected.geometry, selected.latestGeometry)) return result(home, duty, contact, Optional.empty(), false, "WAITING_SEARCH_ROUTE");
        selected.waiting = false;
        if (selected.future != null) {
            if (!selected.future.isDone()) return result(home, duty, contact, Optional.empty(), false, "PREPARING_SEARCH");
            var step = selected.future.join(); selected.future = null;
            if (step.observation().result().isEmpty()) {
                selected.waiting = true; FrontierV3ResidentNavigation.awaitNative(selected.key, step, ready);
                return result(home, duty, contact, Optional.empty(), false, "WAITING_SEARCH_ROUTE");
            }
            observation = step.observation().result().orElseThrow(); observedRevision = sighting.revision();
            observedProbe = search.map(progress -> progress.probe() + 1).orElse(0);
            var station = observation.station(); var knowledge = selected.knowledge;
            long travelTicks = Math.multiplyExact(observation.routeEdges(), environment.geometry().bootstrap().ruleset().resourceHarvestColdTravelTicksPerEdge());
            var response = station.map(ignored -> current.response().approaching(sighting, tick, travelTicks, rules.investigationTicks()));
            clear();
            var next = station.map(value -> {
                if (current.purpose() == Purpose.COLD_RESPONSE) {
                    var approach = mission.responding(value, sighting.target());
                    return sighting.current(tick, rules.contactLifetime()) ? approach : approach.searching(value, 0, 0, sighting.revision());
                }
                var bookmark = mission.response().equals(Optional.of(sighting.target())) ? mission : mission.responding(value, sighting.target());
                return bookmark.searching(value, search.map(progress -> progress.probe() + 1).orElse(0), 0, sighting.revision());
            });
            // A negative approach remains a finite investigation and ends at its retained deadline.
            if (next.isEmpty() && probe) next = Optional.of(mission.post().mission());
            else if (next.isEmpty()) { negative = current; retryAfter = Math.addExact(tick, rules.observationInterval()); }
            return new Result(next, Optional.of(knowledge), contact, home.security().observationRevision(), station.isEmpty(),
                    next.isPresent() ? "SELECTING_SEARCH_STATION" : "NO_REACHABLE_LAST_SEEN_STATION", response, travelTicks);
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(selected.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<GuardSearchSelection.Result>>>prepareOwnerSlices(selected.key.owner(), ScheduledExecutionUrgency.COMBAT, () -> {
            var step = PedestrianRoutePlanning.prepare(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(selected::advance)));
            return step.observation().result().isPresent() || !step.observation().requests().isEmpty() ? Optional.of(step) : Optional.empty();
        }).ifPresent(future -> { selected.future = future; future.whenComplete((ignored, error) -> ready.run()); });
        return result(home, duty, contact, Optional.empty(), false, "PREPARING_SEARCH");
    }
    private static Result result(GuardRecruitmentState home, GuardDuty duty, Optional<SecurityState.Contact> contact, Optional<GuardMission> mission, boolean exhausted, String gate) {
        var response = mission.flatMap(GuardMission::response).flatMap(ignored -> home.security().response(duty.id()));
        return new Result(mission, Optional.empty(), contact, home.security().observationRevision(), exhausted, gate, response, -1);
    }
    private static boolean matches(Input old, Input current) {
        // First approach uses the same algorithm before and after freshness expires.
        // Keep its candidate/route continuation; only the admitted mission stage changes.
        return old.probe() == current.probe() && old.duty().equals(current.duty()) && old.observationRevision() == current.observationRevision()
                && old.response().equals(current.response()) && old.sighting().equals(current.sighting())
                && old.body().execution().equals(current.body().execution()) && old.body().body().equals(current.body().body())
                && old.body().location().supportingSurface().equals(current.body().location().supportingSurface())
                && old.body().location().navigationProfile().equals(current.body().location().navigationProfile())
                && old.roster().stream().map(value -> Map.entry(value.id(), value.mission().map(GuardMission::station))).toList()
                    .equals(current.roster().stream().map(value -> Map.entry(value.id(), value.mission().map(GuardMission::station))).toList())
                && old.geometry().bootstrap() == current.geometry().bootstrap();
    }
    String diagnostic() {
        if (observation == null) return "";
        var stats = observation.statistics();
        return ",\"guardSearchSelection\":{\"sightingRevision\":" + observedRevision + ",\"probe\":" + observedProbe
                + ",\"sampled\":" + stats.sampled() + ",\"entrances\":" + stats.entrances() + ",\"withinEnvelope\":" + stats.withinEnvelope()
                + ",\"idleExcluded\":" + stats.idleExcluded() + ",\"candidates\":" + stats.candidates() + ",\"noPath\":" + stats.noPath()
                + ",\"selected\":" + observation.station().isPresent() + "}";
    }
    void clear() {
        if (task != null) {
            if (task.future != null) task.future.cancel(false);
            FrontierV3ResidentNavigation.releaseNative(task.key);
        }
        task = null; negative = null; retryAfter = 0;
    }
}
