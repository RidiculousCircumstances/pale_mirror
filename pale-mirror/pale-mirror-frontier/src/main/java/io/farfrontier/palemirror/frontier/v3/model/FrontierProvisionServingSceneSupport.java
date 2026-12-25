package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Exact admission and observation boundary for one already-issued serving batch. */
public final class FrontierProvisionServingSceneSupport {
    private FrontierProvisionServingSceneSupport() { }
    public record Candidate(SettlementProvision provision, SettlementRationAllocation allocation, Map<SubjectId, BlockPosition> memberPositions) { }

    public static List<Candidate> candidates(FrontierWorldState state) {
        return state.humanPopulation().provisions().values().stream().sorted(java.util.Comparator.comparing(SettlementProvision::settlementId))
                .map(value -> candidate(state, value)).flatMap(Optional::stream).toList();
    }
    public static Optional<Candidate> candidate(FrontierWorldState state, SettlementProvision provision) {
        if (provision.status() != SettlementProvisionStatus.IN_PROGRESS || provision.activeIntentId().isEmpty() || provision.servingStation().isEmpty()) return Optional.empty();
        SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
        if (allocation.fungible() || allocation.count() > provision.servingStation().orElseThrow().batchLimit() || hasScene(state, provision.settlementId(), allocation.allocationId())) return Optional.empty();
        PhysicalIntent issue = state.physicalIntents().get(provision.activeIntentId().orElseThrow());
        ExactItemStack issued = state.inventory().items().get(allocation.issuedItemId());
        if (issue == null || issue.status() != PhysicalIntentStatus.CONFIRMED || issued == null || issued.count() != allocation.count()
                || !issued.custody().equals(new InventoryCustody.Actor(allocation.batchBearerId())) || !state.structureConditions().get(provision.servingStation().orElseThrow().facilityId()).equals(StructureCondition.INTACT)) return Optional.empty();
        Map<SubjectId, BlockPosition> positions = new LinkedHashMap<>();
        for (SubjectId recipient : allocation.recipientIds()) {
            ActorLocation actor = state.actorLocations().get(recipient);
            if (actor == null || actor.condition().status() != ActorLifeStatus.ALIVE) return Optional.empty();
            positions.put(recipient, actor.supportingSurface().support());
        }
        return Optional.of(new Candidate(provision, allocation, Map.copyOf(positions)));
    }
    public static SubjectId owner(FrontierWorldState state, ProvisionServingSceneCause cause) {
        SettlementProvision provision = state.humanPopulation().provision(cause.settlementId());
        if (provision.status() == SettlementProvisionStatus.IN_PROGRESS && provision.nextAllocation() < provision.allocations().size()
                && provision.currentOrActiveAllocation().allocationId().equals(cause.allocationId())) return provision.settlementId();
        // The final meal observation advances its sole allocation to SECURE before the same
        // lease can DRAIN.  Retain the canonical settlement owner for that one release turn;
        // do not recreate an allocation or abandon the exact carrier roster at its terminal edge.
        return state.bootstrap().settlements().stream().filter(settlement -> settlement.id().equals(cause.settlementId())).findFirst()
                .map(Settlement::id).orElseThrow(() -> new IllegalArgumentException("completed provision scene has no retained settlement owner"));
    }
    public static SettlementProvision require(FrontierWorldState state, ProvisionServingSceneCause cause) {
        SettlementProvision provision = state.humanPopulation().provision(cause.settlementId());
        if (provision.status() != SettlementProvisionStatus.IN_PROGRESS || provision.nextAllocation() >= provision.allocations().size()
                || !provision.currentOrActiveAllocation().allocationId().equals(cause.allocationId())) throw new IllegalArgumentException("provision scene has no current exact allocation");
        return provision;
    }
    public static void validatePrepared(FrontierWorldState state, SceneLease lease) {
        ProvisionServingSceneCause cause = FrontierSceneBehaviors.provisionServing(lease);
        Candidate candidate = candidate(state, require(state, cause)).orElseThrow(() -> new IllegalArgumentException("provision serving scene is not COLD-ready"));
        Set<SubjectId> members = lease.members().stream().map(SceneMember::actorId).collect(java.util.stream.Collectors.toSet());
        if (!lease.handoffPosition().equals(candidate.provision().servingStation().orElseThrow().position()) || !members.equals(candidate.memberPositions().keySet())
                || !lease.memberPositions().equals(SceneLease.bodiesAboveSupportCells(candidate.memberPositions()))) throw new IllegalArgumentException("provision scene must retain its exact station and recipients");
    }
    public static SettlementProvision validateObservedConsumption(FrontierWorldState state, SubjectId settlementId, SubjectId itemId, int count) {
        SettlementProvision provision = state.humanPopulation().provision(settlementId); SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
        boolean hot = state.sceneLeases().values().stream().filter(lease -> lease.status() == SceneLeaseStatus.HOT).filter(FrontierSceneBehaviors::isProvisionServing)
                .anyMatch(lease -> FrontierSceneBehaviors.provisionServing(lease).settlementId().equals(settlementId)
                        && FrontierSceneBehaviors.provisionServing(lease).allocationId().equals(allocation.allocationId()));
        if (!hot || !allocation.issuedItemId().equals(itemId) || allocation.count() != count) throw new IllegalArgumentException("provision consumption lacks its exact HOT serving observation");
        return provision;
    }
    private static boolean hasScene(FrontierWorldState state, SubjectId settlement, SubjectId allocation) {
        return state.sceneLeases().values().stream().filter(lease -> lease.status() != SceneLeaseStatus.CLOSED).filter(FrontierSceneBehaviors::isProvisionServing)
                .anyMatch(lease -> { ProvisionServingSceneCause cause = FrontierSceneBehaviors.provisionServing(lease); return cause.settlementId().equals(settlement) && cause.allocationId().equals(allocation); });
    }
}
