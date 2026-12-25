package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Masters accept supplied station orders in COLD and native hosts. Transport is independently owned. */
public final class StationWorkSelection {
    private StationWorkSelection() { }
    public record Input(FrontierWorldState geometry, CanonicalOwnerId controller, ResidentAuthorityState authority, ActorActuationFacts body,
            ResourceStockState stock, Map<SubjectId, ResourceStockGenesis.Source> sources, List<ProductionStationOwnerState> stations,
            List<ResidentProfile> living, SettlementActivityState household, Set<SubjectId> busyStations, List<LogisticsJob> arrivedSupplies,
            List<StationSupplyPlanning.Delivery> approaching, SettlementManufacturing.Input manufacturing) { }
    public record Step(Optional<HouseholdProductionJob> job) { }
    public record StationOffer(SubjectId station, Optional<StationSupplyOrder> order, Optional<ProductionOperation.Id> parked) { }
    public static List<StationOffer> offers(Input input) {
        return input.stations().stream().filter(value -> value.home().equals(input.controller().subject())
                        && !input.busyStations().contains(value.station().id()) && value.pending().isEmpty()
                        && (value.machine().operation().filter(operation -> !operation.transformed()).isEmpty()
                            || value.parkedOperation(input.geometry().bootstrap().ruleset().production()).isPresent()))
                .filter(value -> StationSupplyPlanning.requiresWorker(input.geometry().bootstrap().ruleset().production(), value))
                .filter(value -> ready(input, value))
                .map(value -> new StationOffer(value.station().id(), value.supply(),
                        value.parkedOperation(input.geometry().bootstrap().ruleset().production()).map(ProductionOperation::id)))
                .sorted(Comparator.comparing(StationOffer::station)).toList();
    }
    public static boolean ready(Input input, ProductionStationOwnerState station) {
        var rules = input.geometry().bootstrap().ruleset();
        var parked = station.parkedOperation(rules.production());
        if (parked.isPresent()) {
            int speed = StationSupplyPlanning.attendanceSpeed(rules, parked.orElseThrow().recipeId(), input.authority().profile().orElseThrow());
            return StationSupplyPlanning.parkedReady(rules, station, input.stock(), speed, input.manufacturing().tick());
        }
        if (station.supply().isEmpty()) return false;
        int speed = StationSupplyPlanning.attendanceSpeed(rules, station.supply().orElseThrow().recipe(), input.authority().profile().orElseThrow());
        return StationSupplyPlanning.approachReadyAt(rules, station, input.stock(), input.manufacturing().equipment(), speed,
                input.manufacturing().tick(), input.arrivedSupplies(), input.approaching()).isPresent();
    }
    public static class Preparation {
        public final Input input; final long tick, sequence; public final SubjectId claim; public List<SubjectId> stations;
        PedestrianRouteCandidates<ProductionStationOwnerState> routes;
        public List<StationOffer> offered;
        public volatile Input latestInput;
        public volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        public int station; public boolean exhausted;
        public Preparation(Input input, long tick) {
            this.input = input; latestInput = input; this.tick = tick; geometry = input.geometry(); latest = geometry;
            sequence = input.authority().acceptedSequences().getOrDefault(input.controller(), 0L) + 1;
            claim = new SubjectId("work:production-" + input.authority().owner().subject().value().replace(':', '-') + "-" + sequence);
            stations = ordered(input);
            routes = new PedestrianRouteCandidates<>(stations.size(), 4); offered = offers(input);
        }
        public Optional<Step> advance() {
            var current = offers(latestInput);
            if (!current.equals(offered)) {
                offered = current;
                var updatedStations = ordered(latestInput);
                if (stations.equals(updatedStations)) {
                    // The route belongs to the workplace, even when its supply
                    // changes. Revisit eligibility without dropping other searches.
                    routes.reconsiderDescriptions();
                } else {
                    stations = updatedStations;
                    routes = new PedestrianRouteCandidates<>(stations.size(), 4);
                }
            }
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) {
                geometry = latest; routes.refreshDescriptions();
            }
            var result = routes.advance(this::candidate, PreparationSliceBudget.bounded(4));
            if (result.isEmpty()) return Optional.empty();
            if (result.orElseThrow().isEmpty()) { exhausted = true; return Optional.of(new Step(Optional.empty())); }
            var selected = result.orElseThrow().orElseThrow().value();
            var rules = geometry.bootstrap().ruleset();
            var parked = selected.parkedOperation(rules.production());
            var workId = parked.map(ProductionOperation::orderId).orElse(claim);
            var admission = new ResidentAuthorityChange.Acquire(input.authority().owner(), new OwnerOperationId(input.controller(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                    input.authority().generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, workId,
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRODUCTION).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            if (parked.isPresent()) {
                var operation = parked.orElseThrow();
                return Optional.of(new Step(Optional.of(new HouseholdProductionJob(admission, selected.station(), operation, List.of(),
                        new HouseholdProductionJob.StationOutput(operation.outputId()), SettlementActivityState.Stage.ADMITTING, 0,
                        HouseholdProductionJob.Phase.WORK, input.body().location().supportingSurface(), Optional.empty(), tick, 1, Optional.empty()))));
            }
            var order = selected.supply().orElseThrow(); var recipe = rules.production().require(order.recipe());
            if (order.maintenance().isEmpty())
                return Optional.of(new Step(Optional.of(HouseholdProductionJob.approaching(admission, selected.station(), order, input.body().location().supportingSurface(), tick))));
            var target = order.maintenance().flatMap(item -> latestInput.manufacturing().equipment().stream().filter(value -> value.owner().subject().equals(item.id())).findFirst()).map(ExactEquipmentState::item);
            var offer = ProductionMaintenanceReview.offer(selected, order, recipe, admission, claim, latestInput.stock(),
                    target, input.body().location().supportingSurface(), tick, () -> {
                        var facility = FrontierWorldStateSupport.settlement(geometry.bootstrap(), selected.home()).structures().stream().filter(value -> value.id().equals(selected.station().facilityId())).findFirst().orElseThrow();
                        return SettlementWorkshopServicePort.forWorkplace(facility, selected.station().workplaceId()).exteriorApproach();
                    });
            return Optional.of(new Step(Optional.of(offer)));
        }
        private List<SubjectId> ordered(Input source) {
            return source.stations().stream().filter(value -> value.home().equals(source.controller().subject()))
                    .sorted(Comparator.comparingLong((ProductionStationOwnerState value) -> value.station().workerStation().manhattanDistance(source.body().location().supportingSurface()))
                        .thenComparing(value -> value.station().id())).map(value -> value.station().id()).toList();
        }
        private Optional<PedestrianRouteCandidates.Choice<ProductionStationOwnerState>> candidate(long index) {
            station = Math.toIntExact(index); var id = stations.get(station);
            if (offered.stream().noneMatch(value -> value.station().equals(id))) return Optional.empty();
            var selected = latestInput.stations().stream().filter(value -> value.station().id().equals(id)).findFirst().orElseThrow();
            if (!ready(latestInput, selected)) return Optional.empty();
            var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, input.controller().subject(), input.body().location().supportingSurface()));
            passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, input.controller().subject(), selected.station().workerStation()));
            knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, input.authority().profile().orElseThrow(), input.body(), passages);
            return Optional.of(new PedestrianRouteCandidates.Choice<>(selected,
                    knowledge.localPlaceRequest(input.controller().subject(), input.body().location().supportingSurface(), List.of(selected.station().workerStation()), PedestrianRouteExtent.ACTIVITY_SEGMENT)));
        }

    }
}
