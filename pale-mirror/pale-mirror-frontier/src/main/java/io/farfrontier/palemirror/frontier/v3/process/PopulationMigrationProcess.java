package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Bounded background relocation for exact people displaced by a real housing-capacity loss.
 *
 * <p>A person advances one immutable corridor waypoint only while no HOT/scene executor owns
 * them. Thus COLD time keeps moving with zero players, while player-demanded bodies never race a
 * canonical position write. A blocked route or destination remains a durable journey state and
 * is reconsidered by the same recurring review.</p>
 */
public final class PopulationMigrationProcess {
    private static final SubjectId OWNER = new SubjectId("system:population");
    private static final int MAX_ACTIVE_JOURNEYS = 24;
    private static final int MAX_JOURNEYS_PER_ORIGIN = 2;
    private static final int MAX_NEW_JOURNEYS_PER_REVIEW = 12;

    private PopulationMigrationProcess() { }

    public static ScheduledAction review(int ordinal, long dueAt) {
        return new ScheduledAction(new ScheduleId("schedule:resident-migration-review-" + ordinal), new SimInstant(dueAt), 0,
                OWNER, "frontier.population.migration.review", 1);
    }

    public static List<ProposedEvent> planReview(FrontierWorldState state, ScheduledAction action) {
        int ordinal = FrontierWorldScheduleSupport.ordinal(action.id().value());
        List<ProposedEvent> events = new ArrayList<>();
        events.add(schedule(review(ordinal + 1, Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().migrationReviewInterval()))));
        FrontierWorldState working = state;
        for (ResidentMigrationJourney journey : orderedJourneys(state, ordinal)) {
            if (journey.status() == ResidentMigrationStatus.BLOCKED && HumanPopulationStateSupport.migrationBlockReason(working, journey) == null) {
                events.add(new ProposedEvent(journey.originSettlementId(), new ResidentMigrationResumed(journey.residentId(), journey.executionId())));
                events.add(schedule(progress(journey, Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().migrationStepInterval()))));
                working = HumanPopulationStateSupport.resumeMigration(working, new ResidentMigrationResumed(journey.residentId(), journey.executionId()));
            }
        }
        int capacity = Math.min(MAX_NEW_JOURNEYS_PER_REVIEW, MAX_ACTIVE_JOURNEYS - working.humanPopulation().migrations().size());
        for (int round = 0, started = 0; started < capacity && round < MAX_JOURNEYS_PER_ORIGIN; round++) {
            boolean admitted = false;
            for (Settlement source : orderedSettlements(working, ordinal)) {
                if (started >= capacity || journeysFrom(working, source.id()) >= MAX_JOURNEYS_PER_ORIGIN) continue;
                Optional<Candidate> candidate = candidate(working, source);
                if (candidate.isEmpty()) continue;
                Candidate value = candidate.orElseThrow();
                events.add(new ProposedEvent(value.origin().id(), new ResidentMigrationStarted(value.journey())));
                events.add(schedule(progress(value.journey(), Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().migrationStepInterval()))));
                working = HumanPopulationStateSupport.startMigration(working, value.journey());
                started++; admitted = true;
            }
            if (!admitted) break;
        }
        return List.copyOf(events);
    }

    public static List<ProposedEvent> planProgress(FrontierWorldState state, ScheduledAction action) {
        ResidentMigrationJourney journey = state.humanPopulation().migration(action.subject());
        if (journey == null || !progress(journey, action.dueAt().ticks()).id().equals(action.id())) return List.of();
        state.actorExecutions().requireCurrent(journey.executionId());
        if (journey.status() == ResidentMigrationStatus.BLOCKED) return List.of();
        ResidentMigrationBlockReason reason = HumanPopulationStateSupport.migrationBlockReason(state, journey);
        if (reason != null) return List.of(new ProposedEvent(journey.originSettlementId(), producer(reason).create(journey.executionId())));
        if (!coldAvailable(state, journey.residentId())) {
            return List.of(schedule(progress(journey, Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().migrationStepInterval()))));
        }
        if (journey.arriving()) return List.of(new ProposedEvent(journey.destinationSettlementId(), new ResidentMigrated(journey.residentId(),
                journey.destinationHouseholdId(), journey.destinationSettlementId(), journey.currentPosition(), journey.executionId())));
        if (journey.spatial().pending()) {
            Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.TraversalRejoin> approach;
            try { approach = ResidentMigrationJourneyKnowledge.approach(state, journey); }
            catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable pending) {
                if (pending.status() == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH)
                    throw pending;
                return List.of(schedule(progress(journey,
                        Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().migrationStepInterval()))));
            }
            if (approach.isEmpty()) return List.of(schedule(progress(journey,
                    Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().migrationStepInterval()))));
            return List.of(new ProposedEvent(journey.originSettlementId(),
                new ResidentMigrationRejoinAdvanced(journey.residentId(), journey.routeRevision(),
                        approach.orElseThrow().nextCursor(ResidentMigrationJourney.MAX_COLD_ADVANCE_BLOCKS), journey.executionId(), approach.orElseThrow())),
                schedule(progress(journey, Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().migrationStepInterval()))));
        }
        return List.of(new ProposedEvent(journey.originSettlementId(), new ResidentMigrationAdvanced(journey.residentId(), journey.nextRouteIndex(), journey.routeRevision(), journey.executionId())),
                schedule(progress(journey, Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().migrationStepInterval()))));
    }

    public static FrontierWorldState reduceHotAdvance(FrontierWorldState state, ResidentTransitAdvanced advanced,
                                                      long atTick) {
        FrontierWorldState advancedState = HumanPopulationStateSupport.advanceMigrationHot(state, advanced);
        ResidentMigrationJourney journey = advancedState.humanPopulation().migration(advanced.residentId());
        if (journey.arriving()) {
            advancedState = advancedState.recordResidentMigration(new ResidentMigrated(journey.residentId(), journey.destinationHouseholdId(),
                    journey.destinationSettlementId(), journey.currentPosition(), journey.executionId()));
        }
        AmbientActorProcess.AmbientGoal goal = AmbientActorProcess.goalFor(advancedState, advanced.residentId(), atTick);
        return AmbientLeaseStateProcess.retarget(advancedState, advanced.residentId(), goal.kind(), BodyPosition.above(new SurfaceAnchor(goal.position())));
    }

    private static ResidentMigrationDiagnosticProducer producer(ResidentMigrationBlockReason reason) {
        return switch (reason) { case QUARANTINE -> ResidentMigrationDiagnosticProducer.QUARANTINE;
            case DESTINATION_HOUSING_LOST -> ResidentMigrationDiagnosticProducer.DESTINATION_HOUSING_LOST;
            case ROUTE_OBSTRUCTED -> ResidentMigrationDiagnosticProducer.ROUTE_OBSTRUCTED; };
    }

    private static Optional<Candidate> candidate(FrontierWorldState state, Settlement source) {
        if (!displaced(state, source) || state.humanPopulation().quarantined(source.id())) return Optional.empty();
        Optional<Settlement> destination = state.bootstrap().settlements().stream().filter(value -> !value.id().equals(source.id()))
                .filter(value -> !state.humanPopulation().quarantined(value.id())).filter(value -> freeBeds(state, value) > 0)
                .filter(value -> corridorPassable(state, source, value)).sorted(Comparator.comparingInt((Settlement value) -> freeBeds(state, value)).reversed()
                        .thenComparing(Settlement::id)).findFirst();
        if (destination.isEmpty()) return Optional.empty();
        Optional<ResidentProfile> resident = state.humanPopulation().residents().values().stream().filter(value -> value.settlementId().equals(source.id()))
                .filter(value -> !state.humanPopulation().migrations().containsKey(value.id()))
                .filter(value -> !state.humanPopulation().meals().containsKey(value.id())
                        && !state.actorMovements().containsKey(value.id()))
                .filter(value -> !FrontierWorldStateSupport.activeEmploymentClaim(state, value.id()))
                .filter(value -> state.actorLocations().get(value.id()).condition().status() == ActorLifeStatus.ALIVE).filter(value -> coldAvailable(state, value.id()))
                .sorted(Comparator.comparing(ResidentProfile::id)).findFirst();
        if (resident.isEmpty()) return Optional.empty();
        Settlement target = destination.orElseThrow(); ResidentProfile person = resident.orElseThrow();
        Household household = state.humanPopulation().households().values().stream().filter(value -> value.settlementId().equals(target.id()))
                .min(Comparator.comparingLong((Household value) -> state.humanPopulation().residents().values().stream().filter(personInHome -> personInHome.householdId().equals(value.id())).count())
                        .thenComparing(Household::id)).orElseThrow();
        int arrivalOrdinal = Math.toIntExact(SettlementFacilityCapability.livingResidents(state, target.id())
                + state.humanPopulation().inboundHousingReservations(target.id())) + state.bootstrap().independentHomeReservations(target.id());
        BlockPosition arrival = FrontierSettlementActorSlots.residentSlot(state.bootstrap().bounds(), state.bootstrap().terrain(), target,
                Math.toIntExact(SettlementFacilityCapability.housingCapacity(state, target.id())), arrivalOrdinal);
        try {
            return Optional.of(new Candidate(source, journey(state, person, source, household, target, arrival)));
        } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
            // Admission owns no resident/bed until the shared planner has a usable route.
            // Pending knowledge and proven obstruction both retain the ordinary review,
            // rather than quarantining the world or manufacturing a journey.
            return Optional.empty();
        }
    }

    private static ResidentMigrationJourney journey(FrontierWorldState state, ResidentProfile resident, Settlement source, Household household,
                                                    Settlement destination, BlockPosition arrival) {
        List<BlockPosition> route = FrontierMigrationCorridor.compile(state, resident.id(), state.actorLocations().get(resident.id()).supportingSurface().support(), source, destination, arrival);
        if (!FrontierRouteNetwork.isPassable(state.bootstrap(), route, state.physicalDeltas())) {
            throw new IllegalArgumentException("migration corridor has a known physical obstruction");
        }
        return new ResidentMigrationJourney(resident.id(), source.id(), household.id(), destination.id(), route, 0,
                ResidentMigrationStatus.EN_ROUTE, Optional.empty(), state.actorExecutions().next(resident.id(),
                        io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.TRANSIT, resident.id()), StationApproachState.initial());
    }

    private static boolean displaced(FrontierWorldState state, Settlement settlement) { return overflow(state, settlement) > 0; }
    private static int overflow(FrontierWorldState state, Settlement settlement) {
        return Math.max(0, SettlementFacilityCapability.livingResidents(state, settlement.id()) - SettlementFacilityCapability.legacyHousingCapacity(state, settlement.id()));
    }
    private static int freeBeds(FrontierWorldState state, Settlement settlement) {
        return Math.max(0, Math.toIntExact(SettlementFacilityCapability.legacyHousingCapacity(state, settlement.id())
                - SettlementFacilityCapability.livingResidents(state, settlement.id()) - state.humanPopulation().inboundHousingReservations(settlement.id())));
    }
    private static boolean corridorPassable(FrontierWorldState state, Settlement source, Settlement destination) {
        List<BlockPosition> route = new ArrayList<>(state.routeTopology().settlementWaypoints(state.bootstrap(), source.id()));
        List<BlockPosition> reverse = new ArrayList<>(state.routeTopology().settlementWaypoints(state.bootstrap(), destination.id()));
        java.util.Collections.reverse(reverse);
        route.addAll(reverse);
        return FrontierRouteNetwork.isPassable(state.bootstrap(), route, state.physicalDeltas());
    }
    static boolean coldAvailable(FrontierWorldState state, SubjectId residentId) {
        return ActorExecutionCoordinator.coldAvailable(state, residentId)
                && !FrontierWorldStateSupport.activePatrolClaim(state, residentId)
                && !FrontierWorldStateSupport.activeEmploymentClaim(state, residentId);
    }
    private static long journeysFrom(FrontierWorldState state, SubjectId settlementId) {
        return state.humanPopulation().migrations().values().stream().filter(journey -> journey.originSettlementId().equals(settlementId)).count();
    }
    private static List<ResidentMigrationJourney> orderedJourneys(FrontierWorldState state, int ordinal) {
        List<ResidentMigrationJourney> journeys = new ArrayList<>(state.humanPopulation().migrations().values());
        journeys.sort(Comparator.comparingInt((ResidentMigrationJourney journey) -> settlementOrder(state, journey.originSettlementId(), ordinal))
                .thenComparing(ResidentMigrationJourney::residentId));
        return List.copyOf(journeys);
    }
    private static List<Settlement> orderedSettlements(FrontierWorldState state, int ordinal) {
        List<Settlement> values = new ArrayList<>(state.bootstrap().settlements());
        values.sort(Comparator.comparingInt((Settlement settlement) -> settlementOrder(state, settlement.id(), ordinal))
                .thenComparing(Settlement::id));
        return List.copyOf(values);
    }
    private static int settlementOrder(FrontierWorldState state, SubjectId settlementId, int ordinal) {
        List<Settlement> settlements = state.bootstrap().settlements(); int index = 0;
        while (index < settlements.size() && !settlements.get(index).id().equals(settlementId)) index++;
        if (index == settlements.size()) throw new IllegalArgumentException("migration references unknown settlement");
        return Math.floorMod(index - Math.floorMod(ordinal, settlements.size()), settlements.size());
    }
    static ScheduledAction progress(ResidentMigrationJourney journey, long dueAt) {
        return new ScheduledAction(new ScheduleId("schedule:resident-migration-progress-"
                + journey.residentId().value().substring("resident:".length()) + "-execution-" + journey.executionId().generation()),
                new SimInstant(dueAt), 0, journey.residentId(), "frontier.population.migration.progress", 1);
    }
    private static ProposedEvent schedule(ScheduledAction action) { return new ProposedEvent(action.subject(), new ScheduleEffect.Created(action)); }
    private record Candidate(Settlement origin, ResidentMigrationJourney journey) { }
}
