package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Machine energy owner. Catalog supplies properties; the existing ledger consumes real stock. */
public final class ProductionStationEnergy {
    private static final ImmutableInputView<java.util.Set<SubjectId>> PENDING_CONTAINERS = new ImmutableInputView<>();
    /** Supply forecast only: stored fuel and admitted deliveries do not authorize recipe execution. */
    public static long unlitFuelTicks(FrontierWorldState state, SubjectId stationId) {
        var record = record(state, stationId);
        // Historical job/receiver declarations outlive a destroyed machine while
        // their owners select a replacement. Retired physical capacity supplies
        // no energy; it must not require the already retired runtime instance.
        // Missing runtime on any non-retired declaration remains an invariant error.
        if (state.inventory().surfaces().get(record.id()).status() == ContainerSurfaceStatus.RETIRED) return 0;
        var station = record.productionStation().orElseThrow();
        if (station.fuelSlot().isEmpty()) return 0;
        var fuelCustody = station.custody(ActorContainerItemOrder.StationPort.FUEL);
        var ledger = state.inventory().fungibleResources();
        var account = FungibleResourceCustodySupport.accountAtContainer(state, record.id(), ContainerSectionId.FUEL);
        long available = 0; // Only unlit items and retained deliveries; active combustion needs an explicit time.
        for (var fuel : state.bootstrap().ruleset().production().fuels()) {
            long stored = account.map(value -> (long) ledger.unclaimedQuantity(value.id(), record.ownerId(), fuel.itemKind())).orElse(0L);
            long incoming = state.shipments().shipments().values().stream().filter(shipment -> !shipment.terminal()
                    && shipment.receiver().custody().equals(fuelCustody) && shipment.itemKind().equals(fuel.itemKind()))
                    .mapToLong(Shipment::quantity).sum();
            available = Math.addExact(available, Math.multiplyExact(fuel.burnTicks(), Math.addExact(stored, incoming)));
        }
        return available;
    }
    public static boolean hasUnlitFuel(FrontierWorldState state, SubjectId stationId) {
        var record = record(state, stationId);
        var account = FungibleResourceCustodySupport.accountAtContainer(state, record.id(), ContainerSectionId.FUEL);
        return account.isPresent() && state.bootstrap().ruleset().production().fuels().stream().anyMatch(fuel ->
                state.inventory().fungibleResources().unclaimedQuantity(account.orElseThrow().id(), record.ownerId(), fuel.itemKind()) > 0);
    }
    /** Retained machine facts only. A future shipment is not yet fuel at the station. */
    public static boolean awaitingFuel(FrontierWorldState state, SubjectId stationId) {
        var machine = state.productionStations().require(stationId); var operation = machine.operation().orElse(null);
        if (operation == null || operation.transformed() || operation.complete()
                || !state.bootstrap().ruleset().production().require(operation.recipeId()).requiresCombustion()
                || machine.pendingFuel().isPresent() || machine.pendingRecipe().isPresent()) return false;
        var progress = operation.progress().orElse(null);
        if (progress == null || progress.running() || machine.burnRemaining(progress.evaluatedAtTick()) > 0) return false;
        return !hasUnlitFuel(state, stationId);
    }
    private record FuelContext(ProductionStations.Machine machine, ContainerRecord record,
            ProductionStationSpec station, CustodyAccount account, boolean hot) { }

    /** Local admissibility only. Economic preference belongs to the selecting owner. */
    private static Optional<FuelContext> fuelContext(FrontierWorldState state, SubjectId stationId, long tick) {
        var machine = state.productionStations().require(stationId);
        var record = record(state, stationId); var station = record.productionStation().orElseThrow();
        if (station.fuelSlot().isEmpty() || machine.operation().isEmpty() || machine.pendingFuel().isPresent() || machine.pendingRecipe().isPresent()
                || ReferenceContainerCustody.blocksCanonicalUse(state, record.id())
                || ContainerPhysicalAuthorityComposition.pending(state, record.id())) return Optional.empty();
        var account = FungibleResourceCustodySupport.accountAtContainer(state, record.id(), ContainerSectionId.FUEL);
        if (account.isEmpty()) return Optional.empty();
        boolean hot = ReferenceContainerCustody.hasLiveCustody(state, record.id());
        if (hot && !ReferenceContainerCustody.hasOperationalCustody(state, record.id())) return Optional.empty();
        var operation = machine.operation().orElseThrow(); var recipe = state.bootstrap().ruleset().production().require(operation.recipeId());
        if (!recipe.requiresCombustion() || operation.transformed() || operation.complete() || machine.burnRemaining(tick) > 0
                || operation.progress().filter(progress -> progress.completedAt(tick) == progress.requiredMilliWork()).isPresent()
                || recipe.processingMode() == ProductionRecipe.ProcessingMode.ATTENDED
                    && operation.attendance().filter(present -> present.permittedUntilTick() > tick).isEmpty()) return Optional.empty();
        return Optional.of(new FuelContext(machine, record, station, account.orElseThrow(), hot));
    }

    private static Optional<ProductionStationFuelBurn> selectedBurn(FrontierWorldState state, FuelContext context,
            ProductionCatalog.Fuel fuel, long tick) {
        var selected = FungibleResourceCustodySupport.selectAtAccount(state.inventory().fungibleResources(), context.account().id(),
                context.record().ownerId(), fuel.itemKind(), 1);
        if (selected.isEmpty() || !FungibleResourceCustodySupport.canReserve(state, selected.orElseThrow())) return Optional.empty();
        List<MaterialSourceSelection.Slice> source = context.hot() ? MaterialSourceSelection.select(state.inventory().fungibleResources(),
                context.account().id(), fuel.itemKind(), selected.orElseThrow().lotQuantities()) : List.of();
        if (context.hot() && (source.size() != 1 || !source.getFirst().address().equals(new PhysicalStackAddress.ContainerSlot(
                new InventoryCustody.ContainerSlot(context.record().id(), context.station().fuelSlot().orElseThrow())))))
            throw new IllegalArgumentException("station fuel is not held at its declared port");
        return Optional.of(new ProductionStationFuelBurn(context.station().id(), context.record().id(), context.account().id(),
                context.machine().revision(), context.hot() ? source.getFirst().epoch() : 0, fuel.itemKind(),
                selected.orElseThrow().lotQuantities(), fuel.burnTicks(), source, tick));
    }

    /** Current negative/time proof, without economic ranking. */
    public static boolean choiceEligible(FrontierWorldState state, SubjectId stationId, long tick) {
        var context = fuelContext(state, stationId, tick).orElse(null);
        return context != null && state.bootstrap().ruleset().production().fuels().stream().anyMatch(fuel -> state.inventory().fungibleResources()
                .unclaimedQuantity(context.account().id(), context.record().ownerId(), fuel.itemKind()) > 0);
    }

    public static Optional<ProductionStationFuelBurn> next(FrontierWorldState state, SubjectId stationId, long tick) {
        var context = fuelContext(state, stationId, tick).orElse(null);
        if (context == null || state.bootstrap().ruleset().production().fuels().stream().noneMatch(fuel -> state.inventory().fungibleResources()
                .unclaimedQuantity(context.account().id(), context.record().ownerId(), fuel.itemKind()) > 0)) return Optional.empty();
        for (var fuel : ProductionFuelSelection.ranked(state, context.record().ownerId(),
                StationFuelDemandComposition.activeBurnTicks(state, context.station(), tick), tick)) {
            var selected = selectedBurn(state, context, fuel, tick);
            if (selected.isPresent()) return selected;
        }
        return Optional.empty();
    }

    /** The owning preparation already chose the fuel kind; create its current
     * exact preimage after that preparation's complete input proof succeeds. */
    public static Optional<ProductionStationFuelBurn> selected(FrontierWorldState state, SubjectId stationId,
            String kind, long tick) {
        var context = fuelContext(state, stationId, tick).orElse(null);
        if (context == null) return Optional.empty();
        var fuel = state.bootstrap().ruleset().production().fuels().stream()
                .filter(value -> value.itemKind().equals(kind)).findFirst().orElseThrow();
        return selectedBurn(state, context, fuel, tick);
    }

    /** Recheck the declared exact fuel, not the economic search which nominated it.
     * Clock, operation, custody, account, available portion, physical slot/epoch and
     * catalog duration must still match before any reservation or consumption. */
    private static boolean accepts(FrontierWorldState state, ProductionStationFuelBurn burn, long tick) {
        if (tick != burn.requestedAtTick()) return false;
        var context = fuelContext(state, burn.stationId(), tick).orElse(null);
        if (context == null) return false;
        var fuel = state.bootstrap().ruleset().production().fuels().stream()
                .filter(value -> value.itemKind().equals(burn.itemKind())).findFirst().orElse(null);
        return fuel != null && selectedBurn(state, context, fuel, tick).equals(Optional.of(burn));
    }
    public static ContainerRecord record(FrontierWorldState state, SubjectId stationId) {
        return ProductionStationDirectory.require(state.inventory(), stationId);
    }
    public static boolean pendingForContainer(FrontierWorldState state, SubjectId container) {
        return PENDING_CONTAINERS.get(List.of(state.productionStations().machines()), () -> {
            var containers = new HashSet<SubjectId>();
            state.productionStations().machines().values().forEach(machine ->
                    machine.pendingFuel().ifPresent(burn -> containers.add(burn.containerId())));
            return Set.copyOf(containers);
        }).contains(container);
    }
    public static FrontierWorldState apply(FrontierWorldState state, SubjectId subject, ProductionStationFuelChanged event) {
        var burn = event.burn(); var machine = state.productionStations().require(subject);
        if (!subject.equals(burn.stationId()) || machine.revision() != burn.machineRevision()
                || !record(state, subject).id().equals(burn.containerId()))
            throw new IllegalArgumentException("station fuel event has a foreign instance/revision");
        if (event.stage() == ProductionStationFuelChanged.Stage.HOT_PREPARED) {
            if (!accepts(state, burn, event.atTick())) throw new IllegalArgumentException("station fuel prepare has stale stock evidence");
            return state.withChanges(FrontierWorldStateUpdate.begin().productionStations(state.productionStations().with(machine.prepareFuel(burn))));
        }
        var ledger = state.inventory().fungibleResources();
        if (event.stage() == ProductionStationFuelChanged.Stage.COLD_CONSUMED) {
            if (!accepts(state, burn, event.atTick())) throw new IllegalArgumentException("station cold fuel use lacks exclusive current stock");
            ledger = ledger.destroy(burn.accountId(), burn.lots(), Map.of());
        } else {
            if (!machine.pendingFuel().equals(Optional.of(burn)) || !ReferenceContainerCustody.hasLiveCustody(state, burn.containerId())
                    || ReferenceContainerCustody.blocksCanonicalUse(state, burn.containerId()))
                throw new IllegalArgumentException("station fuel receipt lost its exact prepared physical boundary");
            var expected = ledger.bindings().values().stream().filter(binding -> binding.accountId().equals(burn.accountId())).map(binding -> {
                if (binding.authorityEpoch() != burn.authorityEpoch()) throw new IllegalArgumentException("station fuel has a stale physical epoch");
                int quantity = binding.quantity() - (binding.address().equals(burn.source().getFirst().address()) ? 1 : 0);
                return quantity == 0 ? Optional.<FungiblePhysicalObservation.Stack>empty() : Optional.of(
                        new FungiblePhysicalObservation.Stack(binding.address(), binding.itemKind(), quantity));
            }).flatMap(Optional::stream).toList();
            if (event.remaining().size() != expected.size() || !new HashSet<>(event.remaining()).equals(new HashSet<>(expected)))
                throw new IllegalArgumentException("station fuel observation changed unrelated inventory or lacks its exact decrement");
            ledger = ledger.consumeUnclaimedObserved(burn.accountId(), burn.authorityEpoch(), burn.lots(), event.remaining());
        }
        var fuelled = machine.ignited(state.bootstrap().ruleset().production().requireFuel(burn.itemKind()), event.atTick());
        var operation = fuelled.operation().orElseThrow();
        var progress = ProductionStationClock.next(state.bootstrap().ruleset().production(), state.bootstrap().ruleset().workCatalog(),
                operation, event.atTick(), operation.attendance(), fuelled.combustion().orElseThrow().endsAtTick());
        fuelled = fuelled.replace(operation, operation.withProgress(progress));
        return state.withChanges(FrontierWorldStateUpdate.begin().inventory(state.inventory().withFungibleResources(ledger))
                .productionStations(state.productionStations().with(fuelled)));
    }
    private ProductionStationEnergy() { }
}
