package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One small station decision. It does no routing, resident selection, inventory
 * mutation or world scan. Waiting is a retained effect and a peer publication. */
public final class ProductionStationReview {
    private ProductionStationReview() { }
    public record Attendance(ResidentAuthorityState authority, ActorBodyOwnerState body, boolean arrived, int speedPermille) {
        public Attendance { Objects.requireNonNull(authority); Objects.requireNonNull(body); if (speedPermille < 1 || speedPermille > 100000) throw new IllegalArgumentException("work speed"); }
        boolean permits(ProductionStationOwnerState state) {
            var grant = state.worker().orElseThrow();
            return authority.owner().subject().equals(grant.execution().actorId()) && authority.owner().world().equals(state.owner().world())
                    && authority.permitsActuation(grant.execution()) && body.body().owner().world().equals(state.owner().world()) && body.body().owner().subject().equals(grant.execution().actorId()) && body.travel().isEmpty()
                    && body.body().location().supportingSurface().equals(state.station().workerStation()) && arrived;
        }
    }
    public static Optional<ProductionStationOwnerState.Changed> review(ProductionStationOwnerState state, ResourceStockState stock,
            Optional<Attendance> attendance, ResourceStockGenesis.Source installed, ProductionCatalog recipes, WorkCatalog work, io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools, long tick) {
        return review(state, stock, attendance, installed, recipes, work, tools, tick, Optional.empty());
    }
    public static Optional<ProductionStationOwnerState.Changed> review(ProductionStationOwnerState state, ResourceStockState stock,
            Optional<Attendance> attendance, ResourceStockGenesis.Source installed, ProductionCatalog recipes, WorkCatalog work,
            io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools, long tick, Optional<ExactEquipmentState> target) {
        if (tick < 0 || !stock.owner().world().equals(state.owner().world()) || !stock.owner().subject().equals(state.home())) throw new IllegalArgumentException("foreign station input");
        if (!installed.container().ownerId().equals(state.home()) || !installed.container().productionStation().equals(Optional.of(state.station())))
            throw new IllegalArgumentException("station review has another registered installation");
        if (state.pending().isPresent()) return pending(state, stock, installed, recipes, work, tick, target, attendance);
        var machine = state.machine(); var operation = machine.operation().orElse(null);
        // An automatic machine owns starting its supplied successor, including
        // rollover while the prior compatible output is still being dispatched.
        if (operation == null || operation.transformed()) {
            var start = startAutomatically(state, stock, recipes, work, tick);
            if (start.isPresent()) return start;
        }
        if (operation == null) return Optional.empty();
        var recipe = recipes.require(operation.recipeId());
        boolean automatic = recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC;
        if (!automatic && !operation.transformed() && attendance.filter(value -> value.authority().owner().subject().equals(state.worker().orElseThrow().execution().actorId())
                && value.authority().owner().world().equals(state.owner().world()) && (!value.authority().alive()
                    || value.authority().lastCompleted().filter(completed -> completed instanceof ResidentAuthorityChange.Release release
                        && release.execution().activityOwnerId().equals(operation.orderId())).isPresent())).isPresent())
            return Optional.of(new ProductionStationOwnerState.Changed(state.revision(), machine.cancel(operation.id()), Optional.empty(), Optional.empty(), Long.MAX_VALUE));
        if (operation.transformed()) {
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual) return Optional.empty();
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Repair && (target.isEmpty() || target.filter(value -> value.maintenance().isPresent()
                    || value.currentItem().filter(item -> item.custody().equals(new InventoryCustody.ContainerSlot(state.station().containerId(), state.station().outputSlot()))).isPresent()).isPresent()))
                return Optional.empty();
            var output = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT));
            var stored = stock.resources().accounts().get(output);
            if (stored != null && (!(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)
                    || stored.lotQuantities().containsKey(operation.outputId()))) return Optional.empty();
            return Optional.of(new ProductionStationOwnerState.Changed(state.revision(), machine.release(operation.id()), Optional.empty(), Optional.empty(), Long.MAX_VALUE, state.supply()));
        }
        var present = automatic ? Optional.<ProductionStationClock.Attendance>empty() : attendance.filter(value -> value.permits(state)).map(value -> new ProductionStationClock.Attendance(value.speedPermille(), Math.addExact(tick, 20)));
        long poweredUntil = recipe.requiresCombustion() ? machine.combustion().filter(value -> value.burningAt(tick)).map(FuelCombustion::endsAtTick).orElse(tick) : Long.MAX_VALUE;
        var progress = ProductionStationClock.next(recipes, work, operation, tick, present, poweredUntil);
        var source = stock.sources().containers().get(state.station().containerId());
        boolean usable = source != null && (source.permitsCold() || source.phase() == ResourceStockSource.Phase.HOT);
        boolean needsHeat = !progress.complete() && recipe.requiresCombustion() && machine.burnRemaining(tick) == 0;
        var fuelAccount = needsHeat && usable
                ? stock.resources().accounts().get(ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.FUEL)))
                : null;
        var fuel = fuelAccount == null || !fuelAccount.claimQuantities().isEmpty() ? null : recipes.fuels().stream()
                .sorted(Comparator.comparing(ProductionCatalog.Fuel::itemKind)).filter(value -> fuelAccount.lotQuantities().keySet().stream()
                        .anyMatch(id -> stock.resources().lots().get(id).itemKind().equals(value.itemKind()))).findFirst().orElse(null);
        boolean waitingForFuel = needsHeat && fuel == null;
        if (waitingForFuel) {
            // A cold oven with no usable fuel needs a stock publication.
            // Pause once, with no labour or attendance renewal to persist.
            progress = operation.progress().filter(clock -> !clock.running()).orElse(progress);
        }
        var nextOperation = operation.withAttendance(progress, waitingForFuel ? Optional.empty() : present);
        if (!operation.equals(nextOperation)) machine = machine.replace(operation, nextOperation);
        if (usable && nextOperation.complete()
                && (!(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)
                    || StationOutputCapacity.remaining(stock.resources(), state.station(), state.home(), recipe.product().itemKind()) >= nextOperation.outputQuantity())) {
            var input = nextOperation.inputCustody().materials().orElseThrow();
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Repair && target.flatMap(ExactEquipmentState::maintenance)
                    .filter(value -> value.completed().samePlan(nextOperation) && value.before().equals(target.orElseThrow().item())).isEmpty())
                return Optional.of(new ProductionStationOwnerState.Changed(state.revision(), machine, state.worker(), Optional.empty(), Math.addExact(tick, 20)));
            var expected = stock.resources().accounts().get(input.accountId());
            if (expected == null) throw new IllegalArgumentException("completed machine lost its exact input account");
            StationStockUse use = switch (recipe.outcome()) {
                case ProductionRecipeOutcome.Fungible ignored -> new StationStockUse.Recipe(state.owner(), state.station(), expected, nextOperation,
                        new ResourceLot(nextOperation.outputId(), state.home(), recipe.product().itemKind(), nextOperation.outputQuantity(),
                            "recipe:" + recipe.id().value(), input.lots().keySet().stream().sorted().toList()));
                case ProductionRecipeOutcome.Individual ignored -> new StationStockUse.Manufacture(state.owner(), state.station(), expected, nextOperation,
                        ProductionIndividualResult.resolve(recipe, tools, nextOperation.outputId(), state.home(),
                            new InventoryCustody.ContainerSlot(state.station().containerId(), state.station().outputSlot()), Optional.empty()));
                case ProductionRecipeOutcome.Repair ignored -> new StationStockUse.Repair(state.owner(), state.station(), expected, nextOperation,
                        target.orElseThrow().maintenance().orElseThrow());
            };
            use.validate(recipes, work, stock.resources());
            return Optional.of(effect(state, stock, source, installed, machine, use, tick));
        }
        if (fuel != null && (automatic || present.isPresent())) {
            var lots = SourceStockDepartureSelection.unclaimedDepartures(stock.resources(), fuelAccount, Map.of(fuel.itemKind(), 1));
            boolean hot = source.phase() == ResourceStockSource.Phase.HOT;
            var slices = hot ? MaterialSourceSelection.select(stock.resources(), fuelAccount.id(), fuel.itemKind(), lots) : List.<MaterialSourceSelection.Slice>of();
            var burn = new ProductionStationFuelBurn(state.station().id(), state.station().containerId(), fuelAccount.id(), machine.revision(),
                    hot ? slices.getFirst().epoch() : 0, fuel.itemKind(), lots, fuel.burnTicks(), slices, tick);
            var use = new StationStockUse.Fuel(state.owner(), state.station(), fuelAccount, burn);
            return Optional.of(effect(state, stock, source, installed, machine.prepareFuel(burn), use, tick));
        }
        long next = waitingForFuel ? Long.MAX_VALUE : nextReview(progress, present, poweredUntil, tick);
        if (machine.equals(state.machine()) && next == state.nextReviewTick()) return Optional.empty();
        return Optional.of(new ProductionStationOwnerState.Changed(state.revision(), machine, state.worker(), Optional.empty(), next));
    }
    /** Renew a sampled presence lease before it expires. Completion and fuel
     * exhaustion retain their exact deadlines; an absent worker earns no work. */
    private static long nextReview(WorkProgress progress, Optional<ProductionStationClock.Attendance> attendance,
            long poweredUntil, long tick) {
        if (!progress.running()) return Math.addExact(tick, 20);
        long end = progress.activeUntilTick();
        long finish = Math.addExact(tick, Math.ceilDiv(progress.requiredMilliWork() - progress.completedMilliWork(), progress.ratePermille()));
        if (attendance.filter(value -> value.permittedUntilTick() == end).isPresent() && end < finish && end < poweredUntil)
            return Math.addExact(tick, Math.max(1, (end - tick) / 2));
        return end;
    }
    private static ProductionStationOwnerState.Changed effect(ProductionStationOwnerState state, ResourceStockState stock, ResourceStockSource source,
            ResourceStockGenesis.Source installed, ProductionStations.Machine machine, StationStockUse use, long tick) {
        var cold = Optional.<StationStockCold>empty(); var hot = Optional.<StationStockNative>empty();
        if (source.permitsCold()) cold = Optional.of(new StationStockCold(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_STATION_USE,
                Math.incrementExact(state.revision())), use, source));
        else {
            var bindings = use.accounts().stream().flatMap(account -> stock.resources().bindingsAtAccount(account).stream())
                    .sorted(Comparator.comparing(PhysicalStackBinding::id)).toList();
            if (bindings.isEmpty()) throw new IllegalArgumentException("HOT station lacks its actual complete source bindings");
            var authority = installed.custody();
            hot = Optional.of(new StationStockNative(use, new ResourceStockLayout.Container(stock.owner(), (ResourceCustody.Container) use.expected().custody(), authority), bindings));
        }
        return new ProductionStationOwnerState.Changed(state.revision(), machine, state.worker(),
                Optional.of(new ProductionStationOwnerState.Effect(UUID.nameUUIDFromBytes((state.owner().world().value() + "|" + state.owner().kind().wireTag() + "|"
                        + state.owner().subject().value() + "|" + Math.incrementExact(state.revision())).getBytes(java.nio.charset.StandardCharsets.UTF_8)), use, cold, hot, false)), tick);
    }
    private static Optional<ProductionStationOwnerState.Changed> startAutomatically(ProductionStationOwnerState state, ResourceStockState stock, ProductionCatalog recipes, WorkCatalog work, long tick) {
        var order = state.supply().orElse(null);
        if (order == null || !stock.allocations().retains(state.owner(), order.output())) return Optional.empty();
        var recipe = recipes.require(order.recipe());
        if (recipe.processingMode() != ProductionRecipe.ProcessingMode.AUTOMATIC) return Optional.empty();
        order.require(recipes, state.station());
        var input = stock.resources().accounts().get(ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.INPUT)));
        if (input == null || !input.custody().equals(state.station().custody(ActorContainerItemOrder.StationPort.INPUT))
                || !input.claimQuantities().isEmpty()) return Optional.empty();
        var batch = StationSupplyPlanning.suppliedBatch(work, recipes, state, stock, 1000, tick);
        if (batch.isEmpty()) return Optional.empty();
        var operation = StationSupplyPlanning.bind(recipes, state, stock, new io.farfrontier.palemirror.frontier.v3.api.SubjectId(
                "production:station-" + state.station().id().value().replace(':', '-') + "-" + order.sequence()), batch.orElseThrow());
        var quantities = new TreeMap<String, Integer>();
        operation.inputCustody().materials().orElseThrow().lots().forEach((id, count) -> {
            var lot = stock.resources().lots().get(id);
            if (lot == null || !lot.economicOwnerId().equals(state.home()) || input.lotQuantities().getOrDefault(id, 0) < count)
                throw new IllegalArgumentException("automatic station lost its finite input");
            quantities.merge(lot.itemKind(), count, Math::addExact);
        });
        if (!order.permits(recipe, operation, quantities)) throw new IllegalArgumentException("automatic station differs from its supplied order");
        recipe.requireTransformation(state.station().capability(), quantities, recipe.product().itemKind(), operation.outputQuantity());
        return Optional.of(state.startedAutomatically(operation, recipes, tick));
    }
    private static Optional<ProductionStationOwnerState.Changed> pending(ProductionStationOwnerState state, ResourceStockState stock, ResourceStockGenesis.Source installed,
            ProductionCatalog recipes, WorkCatalog work, long tick, Optional<ExactEquipmentState> target, Optional<Attendance> attendance) {
        var effect = state.pending().orElseThrow();
        if (effect.hot().isPresent() && effect.adopted()) {
            if (stock.nativeEffects().intention(effect.intent()).isPresent()
                    || effect.use() instanceof StationStockUse.Repair && target.flatMap(ExactEquipmentState::maintenance).isPresent()) return Optional.empty();
            return Optional.of(new ProductionStationOwnerState.Changed(state.revision(), state.machine(), state.worker(), Optional.empty(), tick));
        }
        boolean applied;
        if (effect.cold().isPresent()) {
            if (!stock.accepted(effect.cold().orElseThrow())) return Optional.empty();
            applied = true;
        } else {
            var intention = stock.nativeEffects().intention(effect.intent()).orElse(null); if (intention == null) return Optional.empty();
            if (!intention.effect().equals(effect.hot().orElseThrow())) throw new IllegalArgumentException("station native intention changed under its retained identity");
            var terminal = stock.nativeEffects().closed().get(intention.operation().sequence()); if (terminal == null) return Optional.empty();
            applied = terminal instanceof ResourceStockNativeChange.Closed closed && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED;
        }
        var machine = state.machine();
        if (applied) machine = switch (effect.use()) {
            case StationStockUse.Fuel fuel -> ignite(state, machine, fuel, recipes, work, attendance, tick);
            case StationStockUse.Recipe ignored -> machine.completeRecipe(machine.operation().orElseThrow());
            case StationStockUse.Repair ignored -> machine.completeRecipe(machine.operation().orElseThrow());
            case StationStockUse.Manufacture manufacture -> {
                var completed = machine.completeRecipe(machine.operation().orElseThrow());
                yield completed.retainOutput(new StationEquipmentOrigin((ProductionOutputAuthority.Independent) machine.outputAuthority(),
                        completed.operation().orElseThrow(), manufacture, installed.container(), installed.surface(),
                        effect.hot().map(value -> value.authority().authority())));
            }
        };
        else if (effect.use() instanceof StationStockUse.Fuel) machine = new ProductionStations.Machine(machine.stationId(), machine.combustion(), machine.operation(),
                Math.incrementExact(machine.revision()), Optional.empty(), Optional.empty(), machine.outputAuthority(), machine.outputAdmission());
        return Optional.of(new ProductionStationOwnerState.Changed(state.revision(), machine, state.worker(), effect.hot().isPresent() ? Optional.of(effect.acknowledged()) : Optional.empty(), tick));
    }
    private static ProductionStations.Machine ignite(ProductionStationOwnerState state, ProductionStations.Machine machine,
            StationStockUse.Fuel fuel, ProductionCatalog recipes, WorkCatalog work, Optional<Attendance> attendance, long tick) {
        var ignited = machine.ignited(recipes.requireFuel(fuel.burn().itemKind()), tick);
        var operation = ignited.operation().orElseThrow();
        boolean automatic = recipes.require(operation.recipeId()).processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC;
        var present = automatic ? Optional.<ProductionStationClock.Attendance>empty()
                : attendance.filter(value -> value.permits(state)).map(value -> new ProductionStationClock.Attendance(value.speedPermille(), Math.addExact(tick, 20)));
        var progress = ProductionStationClock.next(recipes, work, operation, tick, present, ignited.combustion().orElseThrow().endsAtTick());
        return ignited.replace(operation, operation.withAttendance(progress, present));
    }
}
