package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.process.SettlementProvisionProcess;

import java.util.LinkedHashMap;
import java.util.Map;

/** Exact owner boundary for a provision batch leaving its source stack before serving begins. */
public final class ProvisionSourceIssueStateSupport {
    private ProvisionSourceIssueStateSupport() { }

    public static boolean owns(PhysicalIntent intent) { return intent.kind() == PhysicalIntentKind.PROVISION_SOURCE_ISSUE; }

    public static SettlementProvision validateIntent(FrontierWorldState state, PhysicalIntent intent) {
        if (!owns(intent)) throw new IllegalArgumentException("not a provision source issue intent");
        SettlementProvision provision = state.humanPopulation().provision(intent.causeSubjectId());
        if (provision.status() != SettlementProvisionStatus.IN_PROGRESS || provision.activeIntentId().filter(intent.id()::equals).isEmpty()) {
            throw new IllegalArgumentException("provision source issue has no current retained allocation");
        }
        SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
        if (allocation.fungible() || !intent.roles().equals(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding
                .provisionSourceIssue(provision.settlementId(), allocation.allocationId(), allocation.itemId(), allocation.batchBearerId()))) {
            throw new IllegalArgumentException("provision source issue names foreign allocation or bearer");
        }
        ExactItemStack source = state.inventory().items().get(allocation.itemId()); SubjectId depot = FrontierWorldState.depotId(provision.settlementId());
        ActorLocation bearer = state.actorLocations().get(allocation.batchBearerId());
        if (source == null || !SettlementProvisionProcess.BREAD.equals(source.itemKind()) || source.count() < allocation.count()
                || !(source.custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(depot)
                || bearer == null || bearer.condition().status() != ActorLifeStatus.ALIVE
                || ReferenceContainerCustody.blocksCanonicalUse(state, depot)) {
            throw new IllegalArgumentException("provision source issue lost exact source or batch bearer");
        }
        return provision;
    }

    public static FrontierWorldState complete(FrontierWorldState state, PhysicalIntent intent, ProvisionSourceIssueObservation receipt,
                                               Map<PhysicalIntentId, PhysicalIntent> nextIntents) {
        SettlementProvision provision = validateIntent(state, intent); SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
        ExactItemStack source = state.inventory().items().get(allocation.itemId());
        if (!receipt.intentId().equals(intent.id()) || !receipt.settlementId().equals(provision.settlementId())
                || !receipt.allocationId().equals(allocation.allocationId()) || !receipt.sourceItemId().equals(source.id())
                || !receipt.issuedItemId().equals(allocation.issuedItemId()) || !receipt.bearerId().equals(allocation.batchBearerId())
                || !receipt.sourceSlot().equals(source.custody()) || receipt.sourceCountBefore() != source.count()
                || receipt.issuedCount() != allocation.count()) {
            throw new IllegalArgumentException("provision source issue receipt diverges from current exact allocation");
        }
        nextIntents = new LinkedHashMap<>(nextIntents);
        nextIntents.put(intent.id(), intent.withStatus(PhysicalIntentStatus.CONFIRMED, java.util.Optional.of(receipt.id())));
        Map<PhysicalObservationId, PhysicalEffectObservation> observations = new LinkedHashMap<>(state.physicalObservations()); observations.put(receipt.id(), receipt);
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .inventory(state.inventory().extractObservedItemToActor(source.id(), allocation.issuedItemId(), allocation.count(), allocation.batchBearerId()))
                .physicalIntents(nextIntents).physicalObservations(observations));
    }

    public static ProvisionSourceIssueObservation requireReceipt(PhysicalEffectObservation evidence) {
        if (evidence instanceof ProvisionSourceIssueObservation receipt) return receipt;
        throw new IllegalArgumentException("provision source issue needs an exact issuance receipt");
    }

    public static void validateReceiptForRecovery(PhysicalIntent intent, ProvisionSourceIssueObservation receipt) {
        if (!owns(intent) || !intent.id().equals(receipt.intentId()) || !intent.roles().equals(
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.provisionSourceIssue(
                        receipt.settlementId(), receipt.allocationId(), receipt.sourceItemId(), receipt.bearerId()))) {
            throw new IllegalArgumentException("provision source issue receipt has foreign exact subjects");
        }
    }
}
