package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Producer continuation over existing exact-item receipts; this owns no item state. */
final class ProductionEquipmentReview {
    private ProductionEquipmentReview() { }
    static Optional<HouseholdProductionJob> advance(HouseholdProductionJob job, SettlementProductionReview.Input input, boolean arrived) {
        var delivery = job.equipmentTransport();
        var item = input.equipment().filter(value -> value.owner().equals(delivery.target())).orElse(null);
        if (item == null) return Optional.empty();
        var claim = delivery.reservation().orElse(null); var pending = delivery.request().orElse(null); long tick = input.tick();
        if (pending instanceof ExactEquipmentChange.Release && item.reservation().filter(value -> value.operation().equals(claim.operation())).isEmpty()) {
            if (job.maintenance().filter(HouseholdProductionJob.Maintenance::returning).isPresent()
                    && input.authority().permitsActuation(job.admission().successor())) return Optional.of(relinquish(job, input));
            return Optional.of(job.equipment(delivery.progress(Optional.empty(), Optional.empty()), job.phase(), tick).clearing(tick));
        }
        if (pending instanceof ExactEquipmentChange.Reserve && item.reservation().equals(Optional.of(claim)))
            return Optional.of(job.equipment(delivery.progress(Optional.of(claim), Optional.empty()), job.phase(), tick));
        if (pending instanceof ExactEquipmentChange.Transfer transfer && !item.nativePending()) {
            var closed = item.lastClosedTransfer().filter(value -> value.observed().transfer().equals(transfer)).orElse(null);
            if (closed != null) return Optional.of(transferred(job, item, transfer.visit().direction(), closed.observed().outcome() == ExactEquipmentChange.Outcome.APPLIED, tick));
        }
        if (pending instanceof ColdEquipmentUse.Prepared transfer && !item.nativePending()) {
            var closed = item.coldUse().last().filter(value -> value.request().equals(transfer)).orElse(null);
            if (closed != null) return Optional.of(transferred(job, item, transfer.source().direction(), closed.applied(), tick));
        }
        if (pending != null && (input.equipmentRejected().filter(pending::equals).isPresent() || item.claimLost(pending)) && !item.nativePending()) {
            if (pending instanceof ExactEquipmentChange.Reserve)
                return Optional.of(job.equipment(delivery.progress(Optional.empty(), Optional.empty()),
                        job.maintenance().isPresent() ? HouseholdProductionJob.Phase.TO_SOURCE : HouseholdProductionJob.Phase.WORK, tick));
            return Optional.of(job.equipment(delivery.progress(delivery.reservation(), Optional.empty()), job.phase() == HouseholdProductionJob.Phase.TAKE
                    ? HouseholdProductionJob.Phase.TO_SOURCE : job.phase() == HouseholdProductionJob.Phase.PLACE ? HouseholdProductionJob.Phase.TO_DESTINATION : job.phase(), tick));
        }
        if (pending != null) return Optional.empty();
        if (!input.authority().alive()) {
            if (item.nativePending()) return Optional.empty();
            if (claim == null || !item.reservation().equals(Optional.of(claim)))
                return Optional.of(job.equipment(delivery.progress(Optional.empty(), Optional.empty()), job.phase(), tick).clearing(tick));
            if (!item.bodyCustodyReleased(job.admission().target().subject())) return Optional.empty();
            var release = new ExactEquipmentChange.Release(item.owner(), operation(item, job.admission().operation().producer(), OwnerOperationId.Kind.EQUIPMENT_RELEASE), claim.operation());
            return Optional.of(job.equipment(delivery.progress(Optional.of(claim), Optional.of(release)), job.phase(), tick));
        }
        var grant = input.authority().current().filter(value -> value.execution().equals(job.admission().successor())
                && value.controller().equals(job.admission().operation().producer()) && input.authority().permitsActuation(value.execution())).orElse(null);
        if (grant == null) return Optional.empty();
        var receiving = input.equipmentReceiver().filter(endpoint -> endpoint instanceof ShipmentEndpoint.Storage
                && endpoint.settlementId().equals(item.item().economicOwnerId()) && !endpoint.equals(delivery.destination())
                && input.resources().sources().containers().containsKey(endpoint.containerId()));
        if (receiving.isPresent() && claim != null && item.reservation().equals(Optional.of(claim)) && !item.nativePending()
                && item.item().custody().equals(new InventoryCustody.Actor(job.admission().target().subject()))
                && (job.phase() == HouseholdProductionJob.Phase.TO_DESTINATION || job.phase() == HouseholdProductionJob.Phase.PLACE))
            return Optional.of(job.equipment(new HouseholdProductionJob.EquipmentDelivery(delivery.target(), delivery.source(),
                    receiving.orElseThrow(), delivery.reservation(), Optional.empty()), HouseholdProductionJob.Phase.TO_DESTINATION, tick));
        var refusal = SettlementProductionReview.currentRecovery(input, job).orElse(null);
        if (refusal != null && !item.nativePending()) {
            if (job.phase() == HouseholdProductionJob.Phase.TO_SOURCE && item.bodyCustodyReleased(job.admission().target().subject())) {
                if (claim == null) return Optional.of(relinquish(job, input));
                if (!item.reservation().equals(Optional.of(claim))) return Optional.empty();
                var release = new ExactEquipmentChange.Release(item.owner(), operation(item, grant.controller(), OwnerOperationId.Kind.EQUIPMENT_RELEASE), claim.operation());
                return Optional.of(job.equipment(delivery.progress(Optional.of(claim), Optional.of(release)), job.phase(), tick));
            }
            if (claim != null && job.phase() == HouseholdProductionJob.Phase.TO_DESTINATION && item.item().custody().equals(new InventoryCustody.Actor(job.admission().target().subject()))
                    && item.reservation().equals(Optional.of(claim)) && delivery.destination() instanceof ShipmentEndpoint.Storage && refusal.alternative().filter(point -> !point.equals(delivery.destination().station())).isPresent())
                return Optional.of(job.equipment(new HouseholdProductionJob.EquipmentDelivery(delivery.target(), delivery.source(),
                        delivery.destination().withStation(refusal.alternative().orElseThrow()), delivery.reservation(), Optional.empty()), job.phase(), tick));
        }
        if (claim == null) {
            if (job.maintenance().isEmpty() && input.produced().filter(value -> value.owner(delivery.target().world()).equals(delivery.target()) && value.operation().samePlan(job.operation())
                    && value.authority().producer().equals(new CanonicalOwnerId(delivery.target().world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, job.station().id()))).isEmpty()
                    && !(job.operation().transformed() && job.operation().inputCustody() instanceof ProductionOperation.RepairInput)
                    && input.station().filter(value -> value.machine().operation().filter(operation -> operation.transformed()
                        && operation.samePlan(job.operation()) && operation.inputCustody() instanceof ProductionOperation.RepairInput).isPresent()).isEmpty()) return Optional.empty();
            if (item.nativePending()) return Optional.empty();
            if (item.currentItem().filter(value -> value.custody() instanceof InventoryCustody.ContainerSlot slot
                    && slot.containerId().equals(delivery.source().containerId())
                    && (!(delivery.source() instanceof ShipmentEndpoint.ProductionPort port) || slot.slot() == port.spec().slot(port.port()))).isEmpty())
                return Optional.of(relinquish(job, input)); // A consumer already collected this output.
            if (item.reservation().isPresent()) return Optional.of(relinquish(job, input));
            var reserve = new ExactEquipmentChange.Reserve(item.owner(), operation(item, grant.controller(), OwnerOperationId.Kind.EQUIPMENT_RESERVE),
                    item.revision(), item.item(), job.admission(), delivery.source());
            return Optional.of(job.equipment(delivery.progress(Optional.of(reserve), Optional.of(reserve)), HouseholdProductionJob.Phase.TO_SOURCE, tick));
        }
        if (!item.reservation().equals(Optional.of(claim)) || item.nativePending()) return Optional.empty();
        if (job.phase() == HouseholdProductionJob.Phase.PLACE && item.item().custody() instanceof InventoryCustody.ContainerSlot slot
                && slot.containerId().equals(delivery.destination().containerId()))
            return Optional.of(transferred(job, item, ActorContainerItemOrder.Direction.PLACE, true, tick));
        if ((job.phase() == HouseholdProductionJob.Phase.TO_SOURCE || job.phase() == HouseholdProductionJob.Phase.TO_DESTINATION) && arrived)
            return Optional.of(job.active(job.phase() == HouseholdProductionJob.Phase.TO_SOURCE ? HouseholdProductionJob.Phase.TAKE : HouseholdProductionJob.Phase.PLACE, job.trip(), tick));
        if (job.phase() == HouseholdProductionJob.Phase.TAKE || job.phase() == HouseholdProductionJob.Phase.PLACE) {
            boolean taking = job.phase() == HouseholdProductionJob.Phase.TAKE;
            if (!arrived) return Optional.of(job.active(taking ? HouseholdProductionJob.Phase.TO_SOURCE : HouseholdProductionJob.Phase.TO_DESTINATION, job.trip(), tick));
            var endpoint = taking ? delivery.source() : delivery.destination();
            var action = input.equipmentAction().filter(value -> value.target().equals(item.owner())).orElse(null);
            boolean matches = action instanceof ExactEquipmentChange.Transfer transfer && transfer.reservation().equals(claim.operation())
                    && transfer.expectedRevision() == item.revision() && transfer.expectedItem().equals(item.item()) && transfer.endpoint().equals(endpoint)
                    && transfer.visit().direction() == (taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE)
                    && input.actuation().equals(Optional.of(transfer.actuation())) && transfer.actuation().execution().equals(grant.execution())
                    || action instanceof ColdEquipmentUse.Prepared cold && cold.reservation().equals(claim.operation()) && cold.activity().equals(grant)
                        && cold.expectedRevision() == item.revision() && cold.source().item().equals(item.item()) && cold.source().endpoint().equals(endpoint)
                        && cold.source().direction() == (taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE)
                        && input.coldActor().filter(value -> value.state().equals(cold.actor()) && value.vacancy().equals(cold.vacancy())).isPresent();
            if (matches) return Optional.of(job.equipment(delivery.progress(Optional.of(claim), Optional.of(action)), job.phase(), tick));
        }
        return Optional.empty();
    }
    private static OwnerOperationId operation(ExactEquipmentState item, CanonicalOwnerId controller, OwnerOperationId.Kind kind) {
        return new OwnerOperationId(controller, kind, item.acceptedSequences().getOrDefault(controller, 0L) + 1);
    }
    static HouseholdProductionJob relinquish(HouseholdProductionJob job, SettlementProductionReview.Input input) {
        var controller = job.admission().operation().producer(); var execution = job.admission().successor();
        var release = new ResidentAuthorityChange.Release(input.authority().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_RELEASE,
                input.authority().acceptedSequences().getOrDefault(controller, 0L) + 1), execution.generation(), execution);
        var delivery = job.equipmentTransport();
        return job.equipment(delivery.progress(Optional.empty(), Optional.empty()), job.phase(), input.tick()).releasing(release, input.tick());
    }
    private static HouseholdProductionJob transferred(HouseholdProductionJob job, ExactEquipmentState item, ActorContainerItemOrder.Direction direction, boolean applied, long tick) {
        var delivery = job.equipmentTransport();
        if (applied && direction == ActorContainerItemOrder.Direction.PLACE) {
            if (job.maintenance().filter(value -> !value.delivered() && !value.returning()).isPresent())
                return job.equipment(delivery.progress(delivery.reservation(), Optional.empty()), job.phase(), tick).targetDelivered(tick);
            var release = new ExactEquipmentChange.Release(item.owner(), operation(item, job.admission().operation().producer(), OwnerOperationId.Kind.EQUIPMENT_RELEASE), delivery.reservation().orElseThrow().operation());
            return job.equipment(delivery.progress(delivery.reservation(), Optional.of(release)), job.phase(), tick);
        }
        return job.equipment(delivery.progress(delivery.reservation(), Optional.empty()),
                applied || direction == ActorContainerItemOrder.Direction.PLACE ? HouseholdProductionJob.Phase.TO_DESTINATION : HouseholdProductionJob.Phase.TO_SOURCE, tick);
    }
}
