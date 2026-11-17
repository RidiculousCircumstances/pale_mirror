package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** A station may change one loaned item's condition. The station retains work
 * and material effects; this marker only fences the exact item's preimage. */
public final class EquipmentMaintenance {
    private EquipmentMaintenance() { }
    public record Prepared(CanonicalOwnerId target, OwnerOperationId operation, long expectedRevision,
            ExactEquipmentChange.Reserve claim, ProductionStationSpec station, ProductionOperation completed, ExactItemStack after) implements ExactEquipmentChange {
        public Prepared {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(claim);
            Objects.requireNonNull(station); Objects.requireNonNull(completed); Objects.requireNonNull(after);
            if (operation.kind() != OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_PREPARE || !operation.producer().equals(claim.operation().producer())
                    || operation.producer().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY || expectedRevision < 1 || !claim.target().equals(target)
                    || !completed.complete() || completed.transformed() || !completed.stationId().equals(station.id())
                    || !(completed.inputCustody() instanceof ProductionOperation.RepairInput input)
                    || !input.target().id().equals(target.subject()) || !completed.outputId().equals(target.subject())
                    || !input.target().custody().equals(new InventoryCustody.ContainerSlot(station.containerId(), station.maintenanceSlot().orElseThrow()))
                    || !input.target().economicOwnerId().equals(operation.producer().subject())
                    || !after.equals(new ExactItemStack(input.target().id(), input.target().economicOwnerId(), input.target().itemKind(), 1,
                        new InventoryCustody.ContainerSlot(station.containerId(), station.outputSlot()), after.condition()))
                    || after.condition().maximumDamage() != input.target().condition().maximumDamage()
                    || after.condition().damage() >= input.target().condition().damage())
                throw new IllegalArgumentException("maintenance lost its exact loan, completed work or same-item result");
        }
        public ExactItemStack before() { return ((ProductionOperation.RepairInput) completed.inputCustody()).target(); }
        public boolean current(ExactEquipmentState state) {
            return target.equals(state.owner()) && expectedRevision == state.revision() && state.currentItem().filter(before()::equals).isPresent() && !state.nativePending()
                    && state.reservation().equals(Optional.of(claim)) && state.acceptedSequences().containsKey(operation.producer())
                    && operation.sequence() > state.acceptedSequences().get(operation.producer())
                    && claim.activity().successor().activityOwnerId().equals(completed.orderId());
        }
    }
    public static boolean currentOutcome(ExactEquipmentState state, ExactEquipmentChange change) {
        var prepared = change instanceof Applied applied ? applied.request() : change instanceof Cancelled cancelled ? cancelled.request() : null;
        return prepared != null && state.maintenance().equals(Optional.of(prepared)) && prepared.before().equals(state.lastItem())
                && change.operation().sequence() > state.acceptedSequences().getOrDefault(change.operation().producer(), Long.MAX_VALUE);
    }
    public record Applied(Prepared request, OwnerOperationId operation, ProductionOperation completed) implements ExactEquipmentChange {
        public Applied {
            Objects.requireNonNull(request); Objects.requireNonNull(operation); Objects.requireNonNull(completed);
            if (operation.kind() != OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_APPLIED || !operation.producer().equals(request.operation().producer())
                    || !completed.complete() || !completed.transformed() || !completed.samePlan(request.completed()))
                throw new IllegalArgumentException("maintenance result lost its transformed station operation");
        }
        @Override public CanonicalOwnerId target() { return request.target(); }
    }
    /** Positive station cancellation or a closed native UNUSED; elapsed time is
     * never permission to remove an exact-item fence. */
    public record Cancelled(Prepared request, OwnerOperationId operation, ProductionStationOwnerState station,
            Optional<ResourceStockNativeChange.Terminal> unused) implements ExactEquipmentChange {
        public Cancelled {
            Objects.requireNonNull(request); Objects.requireNonNull(operation); Objects.requireNonNull(station); Objects.requireNonNull(unused);
            boolean cancelled = station.machine().operation().isEmpty() && station.pending().isEmpty();
            boolean refused = unused.filter(value -> (value instanceof ResourceStockNativeChange.UnusedBeforeNative
                        || value instanceof ResourceStockNativeChange.Closed closed && closed.observed().outcome() == ResourceStockChange.Outcome.UNUSED)
                    && value.request().effect() instanceof StationStockNative effect && effect.use() instanceof StationStockUse.Repair repair
                    && repair.maintenance().equals(request)).isPresent();
            if (operation.kind() != OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_CANCELLED || !operation.producer().equals(request.operation().producer())
                    || !station.owner().world().equals(request.target().world()) || !station.station().equals(request.station()) || !cancelled && !refused)
                throw new IllegalArgumentException("maintenance cancellation lacks an unused or cancelled station consequence");
        }
        @Override public CanonicalOwnerId target() { return request.target(); }
    }
}
