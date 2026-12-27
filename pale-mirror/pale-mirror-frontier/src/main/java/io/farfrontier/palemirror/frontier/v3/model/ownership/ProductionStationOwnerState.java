package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Installed machine authority. Worker grants are relationships, not copied
 * resident state; quantities remain exclusively in the declared stock owner. */
public record ProductionStationOwnerState(CanonicalOwnerId owner, SubjectId home, ProductionStationSpec station, long revision,
        ProductionStations.Machine machine, Optional<ResidentAuthorityState.Grant> worker, Optional<Effect> pending, long nextReviewTick, Optional<StationSupplyOrder> supply) {
    public record Effect(UUID intent, StationStockUse use, Optional<StationStockCold> cold, Optional<StationStockNative> hot, boolean adopted) {
        public Effect {
            Objects.requireNonNull(intent); Objects.requireNonNull(use); Objects.requireNonNull(cold); Objects.requireNonNull(hot);
            if (cold.isPresent() == hot.isPresent() || cold.filter(value -> !value.use().equals(use)).isPresent() || hot.filter(value -> !value.use().equals(use)).isPresent())
                throw new IllegalArgumentException("station effect lost its exact material consequence or representation");
        }
        public Effect acknowledged() { return new Effect(intent, use, cold, hot, true); }
    }
    public ProductionStationOwnerState(CanonicalOwnerId owner, SubjectId home, ProductionStationSpec station, long revision,
            ProductionStations.Machine machine, Optional<ResidentAuthorityState.Grant> worker, Optional<Effect> pending, long nextReviewTick) {
        this(owner, home, station, revision, machine, worker, pending, nextReviewTick, Optional.empty());
    }
    public record Changed(long expectedRevision, ProductionStations.Machine machine, Optional<ResidentAuthorityState.Grant> worker,
            Optional<Effect> pending, long nextReviewTick, Optional<StationSupplyOrder> supply) {
        public Changed(long expectedRevision, ProductionStations.Machine machine, Optional<ResidentAuthorityState.Grant> worker, Optional<Effect> pending, long nextReviewTick) {
            this(expectedRevision, machine, worker, pending, nextReviewTick, Optional.empty());
        }
        public ProductionStationOwnerState apply(ProductionStationOwnerState state) {
            if (expectedRevision != state.revision()) throw new IllegalArgumentException("stale station transition");
            return new ProductionStationOwnerState(state.owner(), state.home(), state.station(), Math.incrementExact(state.revision()), machine, worker, pending, nextReviewTick, supply);
        }
    }
    public ProductionStationOwnerState {
        Objects.requireNonNull(owner); Objects.requireNonNull(home); Objects.requireNonNull(station); Objects.requireNonNull(machine); Objects.requireNonNull(worker); Objects.requireNonNull(pending); Objects.requireNonNull(supply);
        if (owner.kind() != CanonicalOwnerId.Kind.PRODUCTION_STATION || !owner.subject().equals(station.id()) || !machine.stationId().equals(station.id()) || revision < 0 || nextReviewTick < 0
                || !(machine.outputAuthority() instanceof ProductionOutputAuthority.Independent independent) || !independent.producer().equals(owner)
                || worker.isPresent() && machine.operation().isEmpty()) throw new IllegalArgumentException("station state has a foreign machine, producer or worker relationship");
        supply.ifPresent(value -> {
            if (!value.producer().equals(owner) || value.maintenance().filter(item -> !item.economicOwnerId().equals(home)).isPresent() || pending.isPresent()
                    || machine.operation().filter(operation -> !collecting(machine) || operation.outputId().equals(value.output())).isPresent())
                throw new IllegalArgumentException("station supply overlaps active manufacture");
        });
        worker.ifPresent(value -> {
            if (value.execution().activityKind() != ActorActivityKind.PRODUCTION || value.controller().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                    || !value.controller().world().equals(owner.world()) || !value.controller().subject().equals(home)
                    || !machine.operation().orElseThrow().orderId().equals(value.execution().activityOwnerId()))
                throw new IllegalArgumentException("station attendance belongs to another production job or household");
        });
        pending.ifPresent(value -> {
            if (!value.use().producer().equals(owner) || !value.use().station().equals(station) || machine.operation().isEmpty())
                throw new IllegalArgumentException("station continuation has a foreign material producer");
        });
    }
    public static ProductionStationOwnerState fresh(WorldRegistration registration, SubjectId home, ProductionStationSpec station) {
        var owner = new CanonicalOwnerId(registration.owner().world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, station.id());
        return new ProductionStationOwnerState(owner, home, station, 0, ProductionStations.Machine.installed(station.id())
                .assignOutput(new ProductionOutputAuthority.Independent(registration, owner)), Optional.empty(), Optional.empty(), Long.MAX_VALUE);
    }
    public Changed prepared(StationSupplyOrder order) {
        return prepared(order, Optional.empty());
    }
    /** Releasing the exact completed output commutes with staging its successor.
     * A different manufacture, active work or already staged order never does. */
    public Changed prepared(StationSupplyOrder order, Optional<Changed> basis) {
        boolean sameDispatch = basis.filter(plan -> plan.supply().equals(Optional.of(order)) && order.sequence() == plan.expectedRevision() + 1)
                .filter(plan -> collecting(plan.machine()) && (machine.equals(plan.machine())
                    || machine.equals(plan.machine().release(plan.machine().operation().orElseThrow().id())))).isPresent();
        if (!canPrepareNext() || !order.producer().equals(owner)
                || order.sequence() != revision + 1 && !sameDispatch) throw new IllegalArgumentException("station cannot replace its supply order");
        return new Changed(revision, machine, worker, pending, nextReviewTick, Optional.of(order));
    }
    /** A completed fungible batch occupies OUTPUT only. INPUT may stage one
     * successor while dispatch keeps ownership of the previous output. */
    public boolean canPrepare() {
        return supply.isEmpty() && pending.isEmpty() && (machine.operation().isEmpty() || dispatchOnly(machine));
    }
    /** The same for a finished tool: it lies in OUTPUT until somebody collects it, and the next work can already be supplied.
     * Whether a town plans so far ahead is up to its rules; the next tool is started only when the last one has left. */
    public boolean canPrepareNext() {
        return supply.isEmpty() && pending.isEmpty() && (machine.operation().isEmpty() || collecting(machine));
    }
    /** Finished work lies in OUTPUT and nothing but its collection is left to do. */
    public boolean awaitsCollection() { return pending.isEmpty() && collecting(machine); }
    private static boolean collecting(ProductionStations.Machine machine) {
        return machine.outputAdmission().isEmpty() && machine.operation().filter(ProductionOperation::transformed).isPresent();
    }
    public Optional<Changed> withdrawUnbacked(ResourceAllocationState allocations) {
        return supply.filter(order -> !allocations.retains(owner, order.output()))
                .map(order -> new Changed(revision, machine, worker, pending, nextReviewTick, Optional.empty()));
    }
    private static boolean dispatchOnly(ProductionStations.Machine machine) {
        return machine.outputAdmission().isEmpty() && machine.operation().filter(operation -> operation.transformed()
                && !(operation.inputCustody() instanceof ProductionOperation.RepairInput)).isPresent();
    }
    public Changed started(ProductionOperation operation, ResidentAuthorityState.Grant grant, long tick) {
        return started(operation, Optional.of(grant), tick);
    }
    public Changed startedAutomatically(ProductionOperation operation, ProductionCatalog recipes, long tick) {
        var recipe = recipes.require(operation.recipeId());
        if (recipe.processingMode() != ProductionRecipe.ProcessingMode.AUTOMATIC
                || recipes.automaticPolicies().stream().noneMatch(policy -> policy.recipeId().equals(recipe.id())))
            throw new IllegalArgumentException("automatic operation lacks its declared processing mandate");
        return started(operation, Optional.empty(), tick);
    }
    private Changed started(ProductionOperation operation, Optional<ResidentAuthorityState.Grant> grant, long tick) {
        if (pending.isPresent() || machine.operation().isPresent() && (!dispatchOnly(machine) || supply.isEmpty()
                || !supply.orElseThrow().output().equals(operation.outputId())
                || machine.operation().orElseThrow().id().equals(operation.id())
                || machine.operation().orElseThrow().outputId().equals(operation.outputId())))
            throw new IllegalArgumentException("station already has retained work");
        var available = machine.operation().isPresent() ? machine.release(machine.operation().orElseThrow().id()) : machine;
        return new Changed(revision, available.start(operation), grant, Optional.empty(), tick);
    }
    public boolean canPark(ResidentAuthorityState.Grant grant, ProductionOperation expected) {
        return worker.filter(grant::equals).isPresent() && pending.isEmpty()
                && machine.pendingFuel().isEmpty() && machine.pendingRecipe().isEmpty()
                && machine.operation().filter(value -> value.samePlan(expected) && !value.transformed()
                        && !(value.inputCustody() instanceof ProductionOperation.RepairInput)).isPresent();
    }
    public Changed parked(ResidentAuthorityState.Grant grant, ProductionOperation expected, long tick) {
        if (!canPark(grant, expected)) throw new IllegalArgumentException("station cannot detach this worker");
        var current = machine.operation().orElseThrow();
        var retained = current.progress().map(progress -> machine.suspendAttendance(current,
                progress.pause(Math.max(tick, progress.evaluatedAtTick())))).orElse(machine);
        return new Changed(revision, retained, Optional.empty(), Optional.empty(), tick, supply);
    }
    public Optional<ProductionOperation> parkedOperation(ProductionCatalog recipes) {
        return worker.isEmpty() && pending.isEmpty() && machine.pendingFuel().isEmpty() && machine.pendingRecipe().isEmpty()
                ? machine.operation().filter(value -> !value.transformed() && !value.complete()
                    && !(value.inputCustody() instanceof ProductionOperation.RepairInput)
                    && value.progress().filter(WorkProgress::running).isEmpty()
                    && recipes.require(value.recipeId()).processingMode() == ProductionRecipe.ProcessingMode.ATTENDED)
                : Optional.empty();
    }
    public Changed resumed(ProductionCatalog recipes, ProductionOperation expected, ResidentAuthorityState.Grant grant,
            OptionalLong expectedStationRevision, long tick) {
        var prior = machine.operation().filter(expected::samePlan).orElseThrow(() -> new IllegalArgumentException("different recipe"));
        if (worker.isEmpty() && (parkedOperation(recipes).isEmpty() || expectedStationRevision.orElse(-1) != revision)
                || worker.filter(value -> !value.execution().actorId().equals(grant.execution().actorId())
                    || value.execution().generation() >= grant.execution().generation()).isPresent())
            throw new IllegalArgumentException("station attendance handoff is stale");
        var next = prior.transformed() || prior.progress().isEmpty() ? machine : machine.suspendAttendance(prior,
                prior.progress().orElseThrow().pause(Math.max(tick, prior.progress().orElseThrow().evaluatedAtTick())));
        return new Changed(revision, next, Optional.of(grant), pending, tick, supply);
    }
    public boolean adopted(UUID intent, StationStockUse use) {
        return pending.filter(value -> value.intent().equals(intent) && value.use().equals(use) && value.adopted()).isPresent()
                && (!(use instanceof StationStockUse.Manufacture) || machine.outputAdmission().filter(ProductionOutputAdmission::acknowledged).isPresent());
    }
    /** A paused worker may clear the common machine contact for a delivery.
     * The station owns the clock: household work alone cannot declare it paused. */
    public boolean permitsCourtesy(ResidentAuthorityState.Grant grant, ProductionOperation expected) {
        return worker.filter(grant::equals).isPresent() && pending.isEmpty()
                && machine.pendingFuel().isEmpty() && machine.pendingRecipe().isEmpty()
                && machine.operation().filter(value -> value.id().equals(expected.id()) && value.samePlan(expected)
                    && !value.transformed() && !value.complete()
                    && value.progress().filter(progress -> !progress.running()).isPresent()).isPresent();
    }
}
