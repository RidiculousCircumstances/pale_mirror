package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Repair retains the existing item, loan and machine operation. No item birth
 * and no independent clock/material bookkeeping belongs to this continuation. */
public final class ProductionMaintenanceReview {
    private ProductionMaintenanceReview() { }
    /** Bind a repair offer to the current input lots and the existing individual.
     * Neither this offer nor the economic decision appoints a worker. */
    public static HouseholdProductionJob offer(ProductionStationOwnerState selected, StationSupplyOrder order,
            ProductionRecipe recipe, ResidentAuthorityChange.Acquire admission, SubjectId claim, ResourceStockState stock,
            Optional<ExactItemStack> target, SurfaceAnchor at, long tick, java.util.function.Supplier<SurfaceAnchor> exterior) {
        var batch = order.readyBatch(recipe, stock, selected.station(), selected.home()).orElseThrow();
        var lots = new TreeMap<SubjectId, Integer>(); var account = ContainerResourceAccounts.id(selected.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        batch.materials().forEach((kind, count) -> FungibleResourceCustodySupport.selectAtAccount(stock.resources(), account, selected.home(), kind, count).orElseThrow()
                .lotQuantities().forEach((id, quantity) -> lots.merge(id, quantity, Math::addExact)));
        var materials = new ProductionOperation.FungibleInput(account, lots, Map.of());
        var maintenance = Optional.<HouseholdProductionJob.Maintenance>empty();
        if (target.isPresent()) {
            var port = new ShipmentEndpoint.ProductionPort(selected.home(), selected.station(), ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET,
                    exterior.get());
            maintenance = Optional.of(new HouseholdProductionJob.Maintenance(new HouseholdProductionJob.EquipmentDelivery(new CanonicalOwnerId(admission.target().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, target.orElseThrow().id()),
                    port, port, Optional.empty(), Optional.empty()), true));
        }
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:station-" + selected.station().id().value().replace(':', '-') + "-" + order.sequence())),
                selected.station().id(), claim, recipe.id(), target.<ProductionOperation.InputCustody>map(item -> new ProductionOperation.RepairInput(materials, item)).orElse(materials),
                order.output(), Math.multiplyExact(recipe.inputUnitsPerBatch(), batch.batches()), Math.multiplyExact(recipe.product().quantity(), batch.batches()),
                Optional.empty(), false, new ProductionOperation.SettlementInitiator(selected.home()), Optional.empty(), Optional.of(order.intent()));
        return new HouseholdProductionJob(admission, selected.station(), operation, List.of(), new HouseholdProductionJob.StationOutput(order.output()),
                SettlementActivityState.Stage.ADMITTING, 0, HouseholdProductionJob.Phase.WORK, at, Optional.empty(), tick, 1, Optional.empty(), maintenance);
    }

    /** The retained order identifies the repair across allocation revisions.
     * The machine is idle until the tool owner grants the loan. */
    public static boolean prepared(ProductionStationOwnerState station, ResourceStockState stock, ProductionOperation operation) {
        var order = station.supply().orElse(null);
        var target = operation.inputCustody().maintenanceTarget().orElse(null);
        var spec = station.station();
        if (order == null || target == null || station.machine().operation().isPresent() || station.pending().isPresent()
                || !operation.stationId().equals(spec.id()) || !operation.intent().equals(Optional.of(order.intent()))
                || !order.recipe().equals(operation.recipeId()) || !order.output().equals(operation.outputId())
                || !order.matchesMaintenance(target) || !stock.allocations().acceptsPreparation(order)
                || spec.maintenanceSlot().isEmpty() || !target.custody().equals(new InventoryCustody.ContainerSlot(
                        spec.containerId(), spec.maintenanceSlot().orElseThrow()))) return false;
        return ProductionStationReview.boundInputs(station, stock, operation).filter(order.materials()::equals).isPresent();
    }

    /** The household persists the reservation receipt before sending Start.
     * Recovery reuses that receipt and an existing machine operation. */
    public static boolean canStart(HouseholdProductionJob job, ProductionStationOwnerState station, ResourceStockState stock,
            ResidentWorkPermissions permissions) {
        var repair = job.maintenance().orElseThrow();
        var reserve = repair.transport().reservation().orElse(null);
        return reserve != null && reserve.activity().target().equals(job.admission().target())
                && reserve.activity().activity().owner().equals(job.admission().activity().owner())
                && job.stage() == SettlementActivityState.Stage.ACTIVE && job.phase() == HouseholdProductionJob.Phase.WORK
                && repair.delivered() && repair.transport().request().isEmpty()
                && (station.machine().operation().filter(job.operation()::samePlan).isPresent()
                    || permissions.permits(ResidentWorkKind.PRODUCTION, job.admission().target().subject())
                        && prepared(station, stock, job.operation()));
    }

    static Optional<HouseholdProductionJob> advance(HouseholdProductionJob job, SettlementProductionReview.Input input) {
        var maintenance = job.maintenance().orElseThrow(); var trip = maintenance.transport();
        var item = input.equipment().filter(value -> value.owner().equals(trip.target())).orElse(null);
        if (item == null || !maintenance.delivered()) return Optional.empty();
        var claim = trip.reservation().orElse(null); var pending = trip.request().orElse(null); long tick = input.tick();
        if (pending instanceof EquipmentMaintenance.Applied applied && item.lastAccepted().equals(Optional.of(pending)))
            return Optional.of(job.repaired(applied.completed(), tick).equipment(trip.progress(trip.reservation(), Optional.empty()), job.phase(), tick));
        boolean owns = claim != null && item.reservation().filter(claim::equals).isPresent()
                && claim.activity().target().equals(job.admission().target())
                && claim.activity().activity().owner().equals(job.admission().activity().owner());
        boolean reserving = pending instanceof ExactEquipmentChange.Reserve;
        boolean rejected = pending != null && (input.equipmentRejected().filter(pending::equals).isPresent() || item.claimLost(pending));
        if (reserving && !owns) {
            // A superseded reply must not release another borrower's item.
            if (rejected || item.acceptedSequences().getOrDefault(pending.operation().producer(), 0L) >= pending.operation().sequence())
                return Optional.of(ProductionEquipmentReview.relinquish(job, input));
            return Optional.empty();
        }
        if (pending instanceof EquipmentMaintenance.Prepared prepared && item.maintenance().equals(Optional.of(prepared))
                || pending instanceof EquipmentMaintenance.Cancelled && item.lastAccepted().equals(Optional.of(pending)))
            return Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.empty()), job.phase(), tick));
        if (pending instanceof ExactEquipmentChange.Release && !owns)
            return Optional.of(job.operation().transformed() ? job.maintenanceReleased(tick) : ProductionEquipmentReview.relinquish(job, input));
        if (!reserving && rejected && !item.nativePending())
            return Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.empty()), job.phase(), tick));
        if (pending != null && !reserving) return Optional.empty();
        var station = input.station().filter(value -> value.station().equals(job.station())).orElse(null);
        if (station == null) return Optional.empty();
        var operation = station.machine().operation().filter(value -> value.samePlan(job.operation())).orElse(null);
        boolean idle = station.machine().operation().isEmpty() && station.pending().isEmpty();
        boolean waiting = idle && job.stage() == SettlementActivityState.Stage.ACTIVE
                && input.economy().permissions().permits(ResidentWorkKind.PRODUCTION, job.admission().target().subject())
                && job.operation().inputCustody().maintenanceTarget().equals(item.currentItem())
                && prepared(station, input.resources(), job.operation());
        boolean cancelled = operation == null && !waiting;
        var fence = item.maintenance().orElse(null);
        if (fence != null && (!owns || !fence.claim().equals(claim))) return Optional.of(ProductionEquipmentReview.relinquish(job, input));
        if (fence != null) {
            ExactEquipmentChange result = operation != null && operation.transformed() ? new EquipmentMaintenance.Applied(fence,
                    next(item, job, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_APPLIED), operation)
                    : input.equipmentAction().filter(EquipmentMaintenance.Cancelled.class::isInstance).filter(value -> ((EquipmentMaintenance.Cancelled) value).request().equals(fence)).orElse(null);
            if (result == null && idle)
                result = new EquipmentMaintenance.Cancelled(fence, next(item, job, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_CANCELLED), station, Optional.empty());
            return result == null ? Optional.empty() : Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.of(result)), job.phase(), tick));
        }
        if (item.nativePending()) return Optional.empty();
        if (claim == null) {
            if (!waiting || item.retired() || item.reservation().isPresent())
                return Optional.of(ProductionEquipmentReview.relinquish(job, input));
            if (!input.authority().alive() || !input.authority().permitsActuation(job.admission().successor())) return Optional.empty();
            var reserve = new ExactEquipmentChange.Reserve(item.owner(), next(item, job, OwnerOperationId.Kind.EQUIPMENT_RESERVE), item.revision(), item.item(), job.admission(), trip.source());
            return Optional.of(job.equipment(trip.progress(Optional.of(reserve), Optional.of(reserve)), job.phase(), tick));
        }
        if (!owns) return Optional.of(ProductionEquipmentReview.relinquish(job, input));
        if (!input.authority().alive() || item.retired() || cancelled || operation != null && operation.transformed()) {
            var release = new ExactEquipmentChange.Release(item.owner(), next(item, job, OwnerOperationId.Kind.EQUIPMENT_RELEASE), claim.operation());
            return Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.of(release)), job.phase(), tick));
        }
        if (reserving) return Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.empty()), job.phase(), tick));
        if (operation == null || !operation.complete()) return Optional.empty();
        var request = input.equipmentAction().filter(EquipmentMaintenance.Prepared.class::isInstance).map(EquipmentMaintenance.Prepared.class::cast)
                .filter(value -> value.current(item) && value.completed().equals(operation) && value.station().equals(job.station())).orElse(null);
        return request == null ? Optional.empty() : Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.of(request)), job.phase(), tick));
    }
    private static OwnerOperationId next(ExactEquipmentState item, HouseholdProductionJob job, OwnerOperationId.Kind kind) {
        var producer = job.admission().operation().producer(); return new OwnerOperationId(producer, kind, item.acceptedSequences().getOrDefault(producer, 0L) + 1);
    }
}
