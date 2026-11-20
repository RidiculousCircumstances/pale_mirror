package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.junit.jupiter.api.Assertions.*;

/** R177: native source invalidation can drain an admission before it ever
 * reserves or takes the shovel. No fabricated return transfer may pin its body. */
class AbandonedMiningToolReturnTest {
    private static final WorldId WORLD = new WorldId("test:unborrowed-mining-tool");
    private static final SubjectId HOME = new SubjectId("settlement:mine"), ACTOR = new SubjectId("resident:miner");
    private static final SurfaceAnchor AT = SurfaceAnchor.at(0, 64, 0);
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-twelve-r42");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(WORLD, kind, id); }
    private static final class Fixture {
        final CanonicalOwnerId mine = owner(CanonicalOwnerId.Kind.EXTRACTION, HOME);
        final ResidentAuthorityChange.Acquire acquire = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(mine, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.EXTRACTION, new SubjectId("mining-work:abandoned"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        final ResidentAuthorityState authority;
        final ActorBodyOwnerState body;
        final ExactEquipmentState tool;
        final ExactEquipmentChange.Reserve claim;
        final ShipmentEndpoint endpoint = new ShipmentEndpoint.Depot(HOME, new SubjectId("building:depot"), new SubjectId("container:depot"), AT);
        Fixture() {
            var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
            var authority = ResidentAuthorityState.vacant(acquire.target(), Map.of(mine, Set.of(ActorActivityKind.EXTRACTION))).opened(acquire);
            for (var party : ResidentAuthorityChange.Party.values()) authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(acquire, party,
                    party == ResidentAuthorityChange.Party.PHYSICAL ? physical : mine));
            this.authority = authority.completed();
            body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(AT, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                    FencedRecoveryState.empty()), Optional.empty());
            var item = new ExactItemStack(new SubjectId("item:shovel"), HOME, "minecraft:iron_shovel", 1,
                    new InventoryCustody.ContainerSlot(endpoint.containerId(), 0), new ItemCondition(250, 0));
            tool = ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item, Map.of(mine, Set.of(ActorActivityKind.EXTRACTION)));
            claim = new ExactEquipmentChange.Reserve(tool.owner(), new OwnerOperationId(mine, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item, acquire, endpoint);
        }
        Optional<ExtractionOwnerState.JobChanged> review(MiningJob.Phase phase, ExactEquipmentState current, Optional<ExactEquipmentChange> pending) {
            var job = new MiningJob(acquire, phase, claim, endpoint, new InventoryCustody.ContainerSlot(endpoint.containerId(), 0), pending,
                    Optional.empty(), Optional.empty(), Optional.empty(), AT, Optional.empty(), 1, 0);
            var state = new ExtractionOwnerState(mine, 0, Map.of(), Optional.empty(), 0, 1, Map.of(ACTOR, job));
            var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(), Map.of()));
            var stock = ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), FungibleResourceLedger.empty(),
                    Map.of(mine, Set.of(ActorActivityKind.EXTRACTION)), ResourceStockSources.fresh(List.of()));
            return MiningWorkReview.review(state, RULES, new MiningWorkReview.Input(ACTOR, Optional.of(job), authority, body, economy, current, stock,
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, 10));
        }
    }
    @ParameterizedTest @EnumSource(value = MiningJob.Phase.class, names = {"TO_RETURN_TOOL", "RETURN_TOOL"})
    void neverBorrowedToolCannotPinTheWorkerAtStorage(MiningJob.Phase phase) {
        var f = new Fixture();
        var next = f.review(phase, f.tool, Optional.empty()).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.CLEARING, next.phase());
        assertTrue(next.toolRequest().isEmpty(), "cleanup cannot invent a transfer or release a nonexistent loan");
        assertTrue(f.tool.reservation().isEmpty());
        assertInstanceOf(InventoryCustody.ContainerSlot.class, f.tool.item().custody());
    }
    @Test void anOwnedLoanStillRequiresNormalRelease() {
        var f = new Fixture(); var reserved = f.tool.apply(f.claim);
        assertTrue(f.review(MiningJob.Phase.TO_RETURN_TOOL, reserved, Optional.empty()).isEmpty());
        var next = f.review(MiningJob.Phase.RETURN_TOOL, reserved, Optional.empty()).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.RELEASE_TOOL, next.phase());
        assertInstanceOf(ExactEquipmentChange.Release.class, next.toolRequest().orElseThrow());
    }
    @Test void aSubmittedReservationCannotBeMistakenForNeverBorrowed() {
        var f = new Fixture();
        assertTrue(f.review(MiningJob.Phase.RETURN_TOOL, f.tool, Optional.of(f.claim)).isEmpty());
    }
    @Test void missingReservationDoesNotDiscardAnItemStillInTheHand() {
        var f = new Fixture();
        var held = ExactEquipmentState.fresh(f.tool.owner(), f.tool.item().withCustody(new InventoryCustody.Actor(ACTOR)), Map.of(f.mine, Set.of(ActorActivityKind.EXTRACTION)));
        assertTrue(f.review(MiningJob.Phase.RETURN_TOOL, held, Optional.empty()).isEmpty());
    }
}
