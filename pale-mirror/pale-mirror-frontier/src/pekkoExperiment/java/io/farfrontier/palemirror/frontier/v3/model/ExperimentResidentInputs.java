package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.process.ResidentActivityProcess;

import java.nio.file.*;
import java.util.*;

/** Actual retained immutable world and actual activity owner. Five residents
 * per town are sampled; nobody is removed from the world or made HOT. Route
 * requests stay PLANNING, as in the existing isolated trade experiment. */
record ExperimentResidentInputs(FrontierWorldState state, long tick,
                                Map<SubjectId, List<SubjectId>> residents) {
    record Demand(Object version, WorldBounds bounds, SurfaceAnchor start, SurfaceAnchor target,
                  PedestrianRouteExtent extent, PedestrianPlanningService service) { }
    record Answer(List<ProposedEvent> events, Set<Demand> demands) { }
    private static final PedestrianRoutePlanner PENDING = (geometry, from, target) ->
            new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0,
                    "EXPERIMENT_NO_COMPLETED_ROUTE");

    static ExperimentResidentInputs read(Path snapshot) throws Exception {
        var cp = FrontierPersistenceCodec.decodeSnapshot(Files.readAllBytes(snapshot)).checkpoint();
        var state = new FrontierWorldStateCodec().decode(cp.canonicalState());
        var homes = new LinkedHashMap<SubjectId, List<SubjectId>>();
        for (var home : state.bootstrap().settlements().stream().limit(2).toList()) {
            var ids = state.humanPopulation().residents().values().stream()
                    .filter(resident -> resident.settlementId().equals(home.id()))
                    .filter(resident -> ResidentActivityProcess.admission(state,
                            ResidentActivityProcess.review(resident.id(), cp.instant().ticks()))
                            instanceof io.farfrontier.palemirror.frontier.v3.process.ResidentActivityAdmission.Ready)
                    .sorted(Comparator.comparing(ResidentProfile::id)).limit(5).map(ResidentProfile::id).toList();
            if (ids.size() != 5) throw new IllegalArgumentException("requires five actually admitted residents per sampled town");
            homes.put(home.id(), ids);
        }
        if (homes.size() != 2) throw new IllegalArgumentException("requires two actual towns");
        return new ExperimentResidentInputs(state, cp.instant().ticks(), Collections.unmodifiableMap(homes));
    }

    List<Answer> calculate(SubjectId owner) {
        return residents.get(owner).stream().map(actor -> {
            var result = FrontierWorldState.duringUnpublishedTransition(() -> PedestrianRoutePlanning.prepare(PENDING,
                    () -> ResidentActivityProcess.plan(state, ResidentActivityProcess.review(actor, tick), tick)));
            var demands = new HashSet<Demand>();
            result.demands().forEach((request, service) -> demands.add(new Demand(request.version(),
                    request.geometry().bounds(), request.start(), request.target(), request.extent(), service)));
            return new Answer(result.observation().result(), Set.copyOf(demands));
        }).toList();
    }
}
