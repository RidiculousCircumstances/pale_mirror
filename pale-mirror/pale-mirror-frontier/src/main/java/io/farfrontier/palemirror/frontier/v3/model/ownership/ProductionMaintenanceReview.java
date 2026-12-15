package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Repair retains the existing item, loan and machine operation. No item birth
 * and no independent clock/material bookkeeping belongs to this continuation. */
final class ProductionMaintenanceReview {
    private ProductionMaintenanceReview() { }
    static Optional<HouseholdProductionJob> advance(HouseholdProductionJob job, SettlementProductionReview.Input input) {
        var maintenance = job.maintenance().orElseThrow(); var trip = maintenance.transport();
        var item = input.equipment().filter(value -> value.owner().equals(trip.target())).orElse(null);
        if (item == null || !maintenance.delivered()) return Optional.empty();
        var claim = trip.reservation().orElse(null); var pending = trip.request().orElse(null); long tick = input.tick();
        if (pending instanceof EquipmentMaintenance.Applied applied && item.lastAccepted().equals(Optional.of(pending)))
            return Optional.of(job.repaired(applied.completed(), tick).equipment(trip.progress(trip.reservation(), Optional.empty()), job.phase(), tick));
        if (pending instanceof ExactEquipmentChange.Reserve && item.reservation().equals(Optional.of(claim))
                || pending instanceof EquipmentMaintenance.Prepared prepared && item.maintenance().equals(Optional.of(prepared))
                || pending instanceof EquipmentMaintenance.Cancelled && item.lastAccepted().equals(Optional.of(pending)))
            return Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.empty()), job.phase(), tick));
        if (pending instanceof ExactEquipmentChange.Release && item.reservation().filter(value -> value.operation().equals(claim.operation())).isEmpty())
            return Optional.of(job.operation().transformed() ? job.maintenanceReleased(tick) : ProductionEquipmentReview.relinquish(job, input));
        if (pending != null && input.equipmentRejected().filter(pending::equals).isPresent() && !item.nativePending())
            return Optional.of(job.equipment(trip.progress(pending instanceof ExactEquipmentChange.Reserve ? Optional.empty() : trip.reservation(), Optional.empty()), job.phase(), tick));
        if (pending != null) return Optional.empty();
        var station = input.station().filter(value -> value.station().equals(job.station())).orElse(null);
        if (station == null) return Optional.empty();
        var operation = station.machine().operation().filter(value -> value.samePlan(job.operation())).orElse(null);
        boolean cancelled = station.machine().operation().isEmpty() && station.pending().isEmpty();
        var fence = item.maintenance().orElse(null);
        if (fence != null) {
            ExactEquipmentChange result = operation != null && operation.transformed() ? new EquipmentMaintenance.Applied(fence,
                    next(item, job, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_APPLIED), operation)
                    : input.equipmentAction().filter(EquipmentMaintenance.Cancelled.class::isInstance).filter(value -> ((EquipmentMaintenance.Cancelled) value).request().equals(fence)).orElse(null);
            if (result == null && cancelled)
                result = new EquipmentMaintenance.Cancelled(fence, next(item, job, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_CANCELLED), station, Optional.empty());
            return result == null ? Optional.empty() : Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.of(result)), job.phase(), tick));
        }
        if (item.nativePending()) return Optional.empty();
        if (claim == null) {
            if (cancelled) return Optional.of(ProductionEquipmentReview.relinquish(job, input));
            if (item.retired()) {
                var controller = job.admission().operation().producer(); var execution = job.admission().successor();
                var release = new ResidentAuthorityChange.Release(input.authority().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_RELEASE,
                        input.authority().acceptedSequences().getOrDefault(controller, 0L) + 1), execution.generation(), execution);
                return Optional.of(job.releasing(release, tick));
            }
            if (!input.authority().alive() || !input.authority().permitsActuation(job.admission().successor()) || item.reservation().isPresent()) return Optional.empty();
            var reserve = new ExactEquipmentChange.Reserve(item.owner(), next(item, job, OwnerOperationId.Kind.EQUIPMENT_RESERVE), item.revision(), item.item(), job.admission(), trip.source());
            return Optional.of(job.equipment(trip.progress(Optional.of(reserve), Optional.of(reserve)), job.phase(), tick));
        }
        if (!item.reservation().equals(Optional.of(claim))) return Optional.of(ProductionEquipmentReview.relinquish(job, input));
        if (!input.authority().alive() || item.retired() || cancelled || operation != null && operation.transformed()) {
            var release = new ExactEquipmentChange.Release(item.owner(), next(item, job, OwnerOperationId.Kind.EQUIPMENT_RELEASE), claim.operation());
            return Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.of(release)), job.phase(), tick));
        }
        if (operation == null || !operation.complete()) return Optional.empty();
        var request = input.equipmentAction().filter(EquipmentMaintenance.Prepared.class::isInstance).map(EquipmentMaintenance.Prepared.class::cast)
                .filter(value -> value.current(item) && value.completed().equals(operation) && value.station().equals(job.station())).orElse(null);
        return request == null ? Optional.empty() : Optional.of(job.equipment(trip.progress(trip.reservation(), Optional.of(request)), job.phase(), tick));
    }
    private static OwnerOperationId next(ExactEquipmentState item, HouseholdProductionJob job, OwnerOperationId.Kind kind) {
        var producer = job.admission().operation().producer(); return new OwnerOperationId(producer, kind, item.acceptedSequences().getOrDefault(producer, 0L) + 1);
    }
}
