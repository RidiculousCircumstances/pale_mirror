package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One small station decision. It does no routing, resident selection, inventory
 * mutation or world scan. Waiting is a retained effect and a peer publication. */
public final class ProductionStationReview {
    /** First attended batch only. Reload/resumption and durable job identity
     * remain the calling owner's responsibility. */
    public static Optional<ProductionStationOwnerState.Changed> attendedStart(ProductionStationOwnerState state,
            ResourceStockState resources, ProductionCatalog recipes, ProductionOperation operation,
            ResidentAuthorityState.Grant grant, long tick) {
        var recipe = recipes.require(operation.recipeId()); recipes.requireEquipment(state.station().equipmentType()).require(recipe);
        if (recipe.processingMode() != ProductionRecipe.ProcessingMode.ATTENDED
                || resources.allocations().plan().filter(plan -> plan.step(state.owner())
                        .filter(step -> step.id().equals(operation.outputId()) && step.recipe().equals(operation.recipeId())).isEmpty()).isPresent())
            return Optional.empty();
        if (resources.allocations().plan().isPresent() && state.supply().filter(order -> order.output().equals(operation.outputId())).isEmpty())
            throw new IllegalArgumentException("station start has no current supply order");
        if (operation.inputCustody().materials().isEmpty() || !operation.inputCustody().materials().orElseThrow().claims().isEmpty() || operation.progress().isPresent() || operation.transformed()
                || !(operation.initiator() instanceof ProductionOperation.SettlementInitiator home) || !home.settlementId().equals(state.home()))
            throw new IllegalArgumentException("station start lacks its declared attended material operation");
        if (operation.inputCustody() instanceof ProductionOperation.RepairInput
                && !ProductionMaintenanceReview.prepared(state, resources, operation))
            return Optional.empty();
        if ((recipe.outcome() instanceof ProductionRecipeOutcome.Repair) != (operation.inputCustody() instanceof ProductionOperation.RepairInput)
                || operation.inputCustody().maintenanceTarget().filter(target -> !target.custody().equals(new InventoryCustody.ContainerSlot(
                    state.station().containerId(), state.station().maintenanceSlot().orElseThrow()))).isPresent())
            throw new IllegalArgumentException("repair target lacks its declared maintenance port");
        var quantities = ProductionStationReview.boundInputs(state, resources, operation)
                .orElseThrow(() -> new IllegalArgumentException("station start lost its finite input"));
        if (state.supply().isPresent()) {
            var order = state.supply().orElseThrow(); order.require(recipes, state.station());
            if (!order.permits(recipe, operation, quantities))
                throw new IllegalArgumentException("station start differs from its retained supplied order");
        }
        recipe.requireTransformation(state.station().capability(), quantities, recipe.product().itemKind(), operation.outputQuantity());
        boolean outputReady = recipe.outcome() instanceof ProductionRecipeOutcome.Fungible
                ? StationOutputCapacity.remaining(resources.resources(), state.station(), state.home(), recipe.product().itemKind()) >= operation.outputQuantity()
                : !resources.resources().accounts().containsKey(ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT)));
        if (!outputReady) throw new IllegalArgumentException("station output has no compatible capacity");
        return Optional.of(state.started(operation, grant, tick));
    }

    /** Both worker admission and station Start bind the exact retained lots.
     * An equal aggregate elsewhere cannot supply this operation. */
    public static Optional<Map<String, Integer>> boundInputs(ProductionStationOwnerState station,
            ResourceStockState stock, ProductionOperation operation) {
        var materials = operation.inputCustody().materials().orElse(null);
        if (materials == null || !materials.claims().isEmpty()) return Optional.empty();
        var spec = station.station();
        var account = stock.resources().accounts().get(materials.accountId());
        if (account == null || !account.custody().equals(spec.custody(ActorContainerItemOrder.StationPort.INPUT))
                || !account.claimQuantities().isEmpty()) return Optional.empty();
        var quantities = new TreeMap<String, Integer>();
        for (var entry : materials.lots().entrySet()) {
            var lot = stock.resources().lots().get(entry.getKey());
            if (lot == null || !lot.economicOwnerId().equals(station.home())
                    || account.lotQuantities().getOrDefault(entry.getKey(), 0) < entry.getValue()) return Optional.empty();
            quantities.merge(lot.itemKind(), entry.getValue(), Math::addExact);
        }
        return Optional.of(Collections.unmodifiableMap(quantities));
    }
    private ProductionStationReview() { }
    public enum Reason {
        IDLE, REVIEW_NOW, ALLOCATION, SUPPLIED_BATCH, OUTPUT_CREATION, OUTPUT_DISPATCH,
        OUTPUT_SPACE, REPAIR_TARGET, REPAIR_RELEASE, EXACT_OUTPUT_DEPARTURE,
        SOURCE, FUEL, ATTENDANCE, CLOCK, EFFECT_RESULT, EFFECT_RELEASE
    }
    /** Produced by the same decision as its state change. Publications request
     * revalidation; they do not by themselves authorize a physical effect. */
    public record Gate(Set<Reason> reasons, OptionalLong deadline) {
        public Gate {
            reasons = Set.copyOf(reasons); Objects.requireNonNull(deadline);
            if (reasons.isEmpty() || deadline.isPresent() && deadline.getAsLong() < 0)
                throw new IllegalArgumentException("station gate lacks its reason or valid clock");
        }
        public static Gate of(Reason reason) { return new Gate(Set.of(reason), OptionalLong.empty()); }
        public String reason() { return "STATION_" + reasons.stream().map(Enum::name).sorted().collect(java.util.stream.Collectors.joining("+")); }
    }
    public record Decision(Optional<ProductionStationOwnerState.Changed> change, Gate gate) {
        public Decision { Objects.requireNonNull(change); Objects.requireNonNull(gate); }
    }
    private static Decision changed(ProductionStationOwnerState.Changed change, Reason reason) {
        return new Decision(Optional.of(change), Gate.of(reason));
    }
    private static Decision waiting(ProductionStationOwnerState state, Reason reason) {
        return update(state, state.machine(), new Gate(Set.of(reason), OptionalLong.empty()));
    }
    private static Decision update(ProductionStationOwnerState state, ProductionStations.Machine machine, Gate gate) {
        boolean ownsWorkClock = state.pending().isEmpty() && machine.operation().filter(operation -> !operation.transformed()).isPresent();
        long next = gate.deadline().orElse(ownsWorkClock ? Long.MAX_VALUE : state.nextReviewTick());
        var change = machine.equals(state.machine()) && next == state.nextReviewTick() ? Optional.<ProductionStationOwnerState.Changed>empty()
                : Optional.of(new ProductionStationOwnerState.Changed(state.revision(), machine, state.worker(), state.pending(), next, state.supply()));
        return new Decision(change, gate);
    }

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
        return decide(state, stock, attendance, installed, recipes, work, tools, tick, target).change();
    }
    public static Decision decide(ProductionStationOwnerState state, ResourceStockState stock,
            Optional<Attendance> attendance, ResourceStockGenesis.Source installed, ProductionCatalog recipes, WorkCatalog work,
            io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools, long tick, Optional<ExactEquipmentState> observedTarget) {
        if (tick < 0 || !stock.owner().world().equals(state.owner().world()) || !stock.owner().subject().equals(state.home())) throw new IllegalArgumentException("foreign station input");
        if (!installed.container().ownerId().equals(state.home()) || !installed.container().productionStation().equals(Optional.of(state.station())))
            throw new IllegalArgumentException("station review has another registered installation");
        var machine = state.machine(); var operation = machine.operation().orElse(null);
        // A queued review may carry an older operation's publication. Only the
        // exact owner of this output can confirm repair settlement or departure.
        var target = observedTarget.filter(value -> operation != null && value.owner().world().equals(state.owner().world())
                && value.owner().subject().equals(operation.outputId()));
        if (state.pending().isPresent()) return pending(state, stock, installed, recipes, work, tick, target, attendance);
        // An automatic machine owns starting its supplied successor, including
        // rollover while the prior compatible output is still being dispatched.
        if (operation == null || operation.transformed()) {
            var start = startAutomatically(state, stock, recipes, work, tick);
            if (start.change().isPresent() || operation == null) return start;
        }
        var recipe = recipes.require(operation.recipeId());
        boolean automatic = recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC;
        if (!automatic && state.worker().isPresent() && !operation.transformed() && attendance.filter(value -> value.authority().owner().subject().equals(state.worker().orElseThrow().execution().actorId())
                && value.authority().owner().world().equals(state.owner().world()) && (!value.authority().alive()
                    || value.authority().lastCompleted().filter(completed -> completed instanceof ResidentAuthorityChange.Release release
                        && release.execution().activityOwnerId().equals(operation.orderId())).isPresent())).isPresent())
            return changed(new ProductionStationOwnerState.Changed(state.revision(), machine.cancel(operation.id()), Optional.empty(), Optional.empty(), Long.MAX_VALUE), Reason.IDLE);
        if (operation.transformed()) {
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual) return waiting(state, Reason.OUTPUT_CREATION);
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Repair) {
                var blockers = EnumSet.noneOf(Reason.class);
                if (target.isEmpty()) blockers.add(Reason.REPAIR_TARGET);
                target.ifPresent(value -> {
                    if (value.maintenance().isPresent()) blockers.add(Reason.REPAIR_RELEASE);
                    if (value.currentItem().filter(item -> item.custody().equals(new InventoryCustody.ContainerSlot(state.station().containerId(), state.station().outputSlot()))).isPresent())
                        blockers.add(Reason.EXACT_OUTPUT_DEPARTURE);
                });
                if (!blockers.isEmpty()) return update(state, machine, new Gate(blockers, OptionalLong.empty()));
            }
            var output = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT));
            var stored = stock.resources().accounts().get(output);
            if (stored != null && (!(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)
                    || stored.lotQuantities().containsKey(operation.outputId()))) return waiting(state, Reason.OUTPUT_DISPATCH);
            return changed(new ProductionStationOwnerState.Changed(state.revision(), machine.release(operation.id()), Optional.empty(), Optional.empty(), Long.MAX_VALUE, state.supply()), Reason.REVIEW_NOW);
        }
        // The stock owner can remove unclaimed material before an effect is admitted.
        // Retire only this untransformed operation; its remaining stock stays with that owner.
        var retainedInput = operation.inputCustody().materials().orElseThrow();
        var storedInput = stock.resources().accounts().get(retainedInput.accountId());
        if (storedInput == null || retainedInput.lots().entrySet().stream()
                .anyMatch(entry -> storedInput.lotQuantities().getOrDefault(entry.getKey(), 0) < entry.getValue()))
            return changed(new ProductionStationOwnerState.Changed(state.revision(), machine.cancel(operation.id()),
                    Optional.empty(), Optional.empty(), Long.MAX_VALUE), Reason.IDLE);
        var present = automatic ? Optional.<ProductionStationClock.Attendance>empty() : attendance.filter(value -> state.worker().isPresent() && value.permits(state)).map(value -> new ProductionStationClock.Attendance(value.speedPermille(), Math.addExact(tick, 20)));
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
        // Completed labour cannot accrue more work or renew presence while it
        // waits for output room / its exact target. Preserve its settled clock.
        progress = operation.progress().filter(WorkProgress::complete).orElse(progress);
        var nextOperation = operation.withAttendance(progress, waitingForFuel || progress.complete() ? Optional.empty() : present);
        if (!operation.equals(nextOperation)) machine = machine.replace(operation, nextOperation);
        if (nextOperation.complete()) {
            var blockers = EnumSet.noneOf(Reason.class);
            if (!usable) blockers.add(Reason.SOURCE);
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Fungible
                    && StationOutputCapacity.remaining(stock.resources(), state.station(), state.home(), recipe.product().itemKind()) < nextOperation.outputQuantity())
                blockers.add(Reason.OUTPUT_SPACE);
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Repair && target.flatMap(ExactEquipmentState::maintenance)
                    .filter(value -> value.completed().samePlan(nextOperation) && value.before().equals(target.orElseThrow().item())).isEmpty())
                blockers.add(Reason.REPAIR_TARGET);
            if (!blockers.isEmpty()) return update(state, machine, new Gate(blockers, OptionalLong.empty()));
            var input = nextOperation.inputCustody().materials().orElseThrow();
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
            return changed(effect(state, stock, source, installed, machine, use, tick), Reason.EFFECT_RESULT);
        }
        if (fuel != null && (automatic || present.isPresent())) {
            var lots = SourceStockDepartureSelection.unclaimedDepartures(stock.resources(), fuelAccount, Map.of(fuel.itemKind(), 1));
            boolean hot = source.phase() == ResourceStockSource.Phase.HOT;
            var slices = hot ? MaterialSourceSelection.select(stock.resources(), fuelAccount.id(), fuel.itemKind(), lots) : List.<MaterialSourceSelection.Slice>of();
            var burn = new ProductionStationFuelBurn(state.station().id(), state.station().containerId(), fuelAccount.id(), machine.revision(),
                    hot ? slices.getFirst().epoch() : 0, fuel.itemKind(), lots, fuel.burnTicks(), slices, tick);
            var use = new StationStockUse.Fuel(state.owner(), state.station(), fuelAccount, burn,
                    machine.operation().filter(value -> !value.transformed()).flatMap(ProductionOperation::intent)
                            .or(() -> state.supply().map(StationSupplyOrder::intent)));
            return changed(effect(state, stock, source, installed, machine.prepareFuel(burn), use, tick), Reason.EFFECT_RESULT);
        }
        var blockers = EnumSet.noneOf(Reason.class);
        if (waitingForFuel) blockers.add(usable ? Reason.FUEL : Reason.SOURCE);
        if (!automatic && present.isEmpty()) blockers.add(Reason.ATTENDANCE);
        if (!blockers.isEmpty()) return update(state, machine, new Gate(blockers, OptionalLong.empty()));
        long next = nextReview(progress, present, poweredUntil, tick);
        return update(state, machine, new Gate(Set.of(Reason.CLOCK), OptionalLong.of(next)));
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
    private static Decision startAutomatically(ProductionStationOwnerState state, ResourceStockState stock, ProductionCatalog recipes, WorkCatalog work, long tick) {
        var order = state.supply().orElse(null);
        if (order == null) return new Decision(Optional.empty(), Gate.of(Reason.IDLE));
        if (!stock.allocations().retains(state.owner(), order.output())) return new Decision(Optional.empty(), Gate.of(Reason.ALLOCATION));
        var recipe = recipes.require(order.recipe());
        if (recipe.processingMode() != ProductionRecipe.ProcessingMode.AUTOMATIC) return new Decision(Optional.empty(), Gate.of(Reason.IDLE));
        order.require(recipes, state.station());
        var input = stock.resources().accounts().get(ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.INPUT)));
        if (input == null || !input.custody().equals(state.station().custody(ActorContainerItemOrder.StationPort.INPUT))
                || !input.claimQuantities().isEmpty()) return new Decision(Optional.empty(), Gate.of(Reason.SUPPLIED_BATCH));
        var batch = StationSupplyPlanning.suppliedBatch(work, recipes, state, stock, 1000, tick);
        if (batch.isEmpty()) return new Decision(Optional.empty(), Gate.of(Reason.SUPPLIED_BATCH));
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
        return changed(state.startedAutomatically(operation, recipes, tick), Reason.REVIEW_NOW);
    }
    private static Decision pending(ProductionStationOwnerState state, ResourceStockState stock, ResourceStockGenesis.Source installed,
            ProductionCatalog recipes, WorkCatalog work, long tick, Optional<ExactEquipmentState> target, Optional<Attendance> attendance) {
        var effect = state.pending().orElseThrow();
        if (effect.hot().isPresent() && effect.adopted()) {
            // The stock owner releases a manufacture only after its tool exists.
            if (awaitsOutput(state.machine())) return waiting(state, Reason.OUTPUT_CREATION);
            var response = new OwnerNativeEffectDependency(stock.owner(), effect.intent(), effect.hot().orElseThrow(), OwnerNativeEffectDependency.Phase.RELEASED);
            var blockers = EnumSet.noneOf(Reason.class);
            if (!ResourceStockNativeResponses.ready(response, stock)) blockers.add(Reason.EFFECT_RELEASE);
            if (effect.use() instanceof StationStockUse.Repair) {
                if (target.isEmpty()) blockers.add(Reason.REPAIR_TARGET);
                else if (target.orElseThrow().maintenance().isPresent()) blockers.add(Reason.REPAIR_RELEASE);
            }
            if (!blockers.isEmpty()) return update(state, state.machine(), new Gate(blockers, OptionalLong.empty()));
            return changed(new ProductionStationOwnerState.Changed(state.revision(), state.machine(), state.worker(), Optional.empty(), tick), Reason.REVIEW_NOW);
        }
        boolean applied;
        if (effect.cold().isPresent()) {
            if (!stock.accepted(effect.cold().orElseThrow())) return waiting(state, Reason.EFFECT_RESULT);
            applied = true;
        } else {
            var response = new OwnerNativeEffectDependency(stock.owner(), effect.intent(), effect.hot().orElseThrow(), OwnerNativeEffectDependency.Phase.TERMINAL);
            var outcome = ResourceStockNativeResponses.observe(response, stock);
            if (!ResourceStockNativeResponses.ready(outcome)) return waiting(state, Reason.EFFECT_RESULT);
            applied = outcome == ResourceStockNativeResponses.Outcome.APPLIED;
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
        return changed(new ProductionStationOwnerState.Changed(state.revision(), machine, state.worker(), effect.hot().isPresent() ? Optional.of(effect.acknowledged()) : Optional.empty(), tick),
                effect.hot().isEmpty() ? Reason.REVIEW_NOW : awaitsOutput(machine) ? Reason.OUTPUT_CREATION : Reason.EFFECT_RELEASE);
    }
    /** A finished individual product whose own owner has not been created yet. */
    public static boolean awaitsOutput(ProductionStations.Machine machine) {
        return machine.outputAdmission().filter(output -> !output.acknowledged()).isPresent();
    }
    private static ProductionStations.Machine ignite(ProductionStationOwnerState state, ProductionStations.Machine machine,
            StationStockUse.Fuel fuel, ProductionCatalog recipes, WorkCatalog work, Optional<Attendance> attendance, long tick) {
        var ignited = machine.ignited(recipes.requireFuel(fuel.burn().itemKind()), tick);
        var operation = ignited.operation().orElseThrow();
        boolean automatic = recipes.require(operation.recipeId()).processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC;
        var present = automatic ? Optional.<ProductionStationClock.Attendance>empty()
                : attendance.filter(value -> state.worker().isPresent() && value.permits(state)).map(value -> new ProductionStationClock.Attendance(value.speedPermille(), Math.addExact(tick, 20)));
        var progress = ProductionStationClock.next(recipes, work, operation, tick, present, ignited.combustion().orElseThrow().endsAtTick());
        return ignited.replace(operation, operation.withAttendance(progress, present));
    }
}
