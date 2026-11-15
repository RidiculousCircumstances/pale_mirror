package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** A paused baker borrows the common source/route planner for one fuel trip.
 * The installed machine retains all paid work while the same worker delivers. */
final class FrontierV3OwnedFuelPlanning {
    record Input(FrontierWorldState geometry, CanonicalOwnerId controller, ResidentAuthorityState authority, ActorActuationFacts body,
            PersistentResourceStock.Indexed stock, Map<SubjectId,ResourceStockGenesis.Source> sources,
            HouseholdProductionJob job, ProductionStationOwnerState station) { }
    private final FrontierV3OwnedSupplyPlanning supply;
    private final Runnable ready;
    private Input basis;
    private CompletableFuture<Optional<FuelRequirement>> fuel;
    private long retryAfter;
    FrontierV3OwnedFuelPlanning(Runnable ready) { this.ready = ready; supply = new FrontierV3OwnedSupplyPlanning(ready); }
    Optional<HouseholdProductionJob.Trip> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (basis != null && (!basis.job().equals(input.job()) || !basis.authority().equals(input.authority())
                || !basis.body().equals(input.body()) || !basis.stock().supply().equals(input.stock().supply())
                || !basis.sources().equals(input.sources()) || !KnownPedestrianRouteKnowledge.sameGeometryInputs(basis.geometry(), input.geometry()))) clear();
        if (!eligible(input, tick)) { clear(); return Optional.empty(); }
        if (basis == null) { if (tick < retryAfter) return Optional.empty(); basis = input; }
        if (fuel == null) {
            var captured = basis;
            environment.<Optional<FuelRequirement>>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.controller().subject()),
                    ScheduledExecutionUrgency.ORDINARY, () -> {
                        var rules = captured.geometry().bootstrap().ruleset(); var recipe = rules.production().require(captured.job().operation().recipeId());
                        int speed = ResidentWorkStatistics.speedPermille(captured.authority().profile().orElseThrow(),
                                rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE), rules.workCatalog());
                        return Optional.of(ProductionFuelPolicy.nextDelivery(rules.production(), rules.workCatalog(), recipe, captured.station().machine(),
                                captured.job().station(), captured.stock().state().resources(), captured.controller().subject(), captured.sources().values().stream()
                                        .filter(value -> value.surface().status() == ContainerSurfaceStatus.ACTIVE).map(ResourceStockGenesis.Source::container).toList(), speed, tick));
                    }).ifPresent(value -> { fuel = value; value.whenComplete((ignored, error) -> ready.run()); });
            return Optional.empty();
        }
        if (!fuel.isDone()) return Optional.empty();
        var need = fuel.join();
        if (need.isEmpty()) { clear(); retryAfter = tick + 40; return Optional.empty(); }
        var job = input.job(); var execution = job.admission().successor();
        var pocket = new SubjectId("custody:bread-refuel-" + execution.actorId().value().replace(':', '-') + "-" + execution.generation() + "-" + job.transitionSequence());
        var captured = basis;
        var selected = supply.advance(environment, new FrontierV3OwnedSupplyPlanning.Input(basis.geometry(), input.controller().subject(), execution,
                300, job.transitionSequence(), pocket, need.orElseThrow().item(), basis.body(), input.stock(), input.sources(), () -> knowledge(captured),
                Math.toIntExact(need.orElseThrow().quantity()), 1, Set.of(), Optional.of(job.station().workerStation())), tick);
        if (selected.selected().isEmpty()) return Optional.empty();
        var take = selected.selected().orElseThrow().order();
        clear();
        var portion = (ActorContainerItemOrder.Portion.Fungible) take.portion(); var destination = job.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        var place = new ActorContainerItemOrder(take.ownerId(), take.actorId(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(portion.destinationAccountId(), portion.destinationCustody(), ContainerResourceAccounts.id(destination), destination,
                        Optional.empty(), portion.itemKind(), portion.lotQuantities()), new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(job.station(), ActorContainerItemOrder.StationPort.FUEL),
                job.station().workerStation(), take.actorSlot(), 302, job.transitionSequence());
        return Optional.of(new HouseholdProductionJob.Trip(take, place));
    }
    private static boolean eligible(Input input, long tick) {
        var job = input.job(); var machine = input.station().machine();
        return job.stage() == SettlementActivityState.Stage.ACTIVE && job.phase() == HouseholdProductionJob.Phase.WORK
                && input.authority().permitsActuation(job.admission().successor()) && machine.burnRemaining(tick) == 0 && input.station().pending().isEmpty()
                && machine.operation().filter(value -> value.id().equals(job.operation().id()) && !value.transformed() && !value.complete()).isPresent();
    }
    private static KnownPedestrianRouteKnowledge knowledge(Input input) {
        var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(input.geometry(), input.controller().subject(), input.body().location().supportingSurface()));
        passages.addAll(PedestrianLocalDeparture.interiorPassages(input.geometry(), input.controller().subject(), input.job().station().workerStation()));
        input.sources().values().stream().filter(value -> value.container().storage().isPresent()).forEach(value ->
                passages.addAll(ShipmentEndpointComposition.passages(input.geometry(), value.container().storage().orElseThrow().endpoint())));
        return PedestrianLocalDeparture.forOwnedResident(input.geometry(), input.authority().profile().orElseThrow(), input.body(), passages);
    }
    void clear() { if (fuel != null) fuel.cancel(false); fuel = null; basis = null; supply.clear(); }
}
