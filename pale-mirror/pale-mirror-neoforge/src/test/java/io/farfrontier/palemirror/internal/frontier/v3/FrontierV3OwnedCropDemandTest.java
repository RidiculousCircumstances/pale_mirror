package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OwnedCropDemandTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:independent-crop-demand"), 140, RULES);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind) { return new CanonicalOwnerId(BOOT.worldId(), kind, HOME); }
    private static final ResidentProfile PERSON = HumanPopulation.initialProfile(BOOT, BOOT.settlements().getFirst().residents().getFirst(), 0);
    private static final SettlementActivityState HOUSE = SettlementActivityState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY), List.of(PERSON.id()), RULES.residentLife());
    private static final class Queued {
        Supplier<Optional<FrontierV3OwnedCropDemand.Advice>> calculation;
        CompletableFuture<FrontierV3OwnedCropDemand.Advice> result;
        Optional<CompletableFuture<FrontierV3OwnedCropDemand.Advice>> schedule(Supplier<Optional<FrontierV3OwnedCropDemand.Advice>> next) {
            assertTrue(result == null || result.isDone(), "one home must not multiply concurrent projections");
            calculation = next; result = new CompletableFuture<>(); return Optional.of(result);
        }
        void complete() { result.complete(calculation.get().orElseThrow()); }
    }
    @Test void changingStockRefreshesDemandWithoutDiscardingEveryInFlightProjection() {
        var advice = new FrontierV3OwnedCropDemand(); var queue = new Queued();
        advice.advance(input(0, 0), queue::schedule, () -> { });
        var first = queue.result;
        advice.advance(input(64, 1), queue::schedule, () -> { });
        assertFalse(first.isCancelled(), "new stock coalesces; it must not continuously cancel useful economic work");
        queue.complete();
        advice.advance(input(64, 2), queue::schedule, () -> { });
        assertTrue(advice.current().orElseThrow().missing().get(ResourceSiteKind.WHEAT_FIELD) > 0,
                "a changed revision must not discard the finished projection and starve publication");
        queue.complete();
        advice.advance(input(64, 3), queue::schedule, () -> { });
        assertEquals(0L, advice.current().orElseThrow().missing().get(ResourceSiteKind.WHEAT_FIELD),
                "the independently refreshed projection must retract the vanished wheat shortfall");
    }
    @Test void unchangedPublicationsStillRefreshMetabolismAtTheDeclaredCadence() {
        var advice = new FrontierV3OwnedCropDemand(); var queue = new Queued(); var initial = input(0, 0);
        advice.advance(initial, queue::schedule, () -> { }); queue.complete();
        advice.advance(initial, queue::schedule, () -> { });
        long before = advice.current().orElseThrow().missing().get(ResourceSiteKind.WHEAT_FIELD);
        long later = RULES.residentLife().dayTicks() * 4L;
        var elapsed = at(initial, later);
        advice.advance(elapsed, queue::schedule, () -> { }); queue.complete();
        advice.advance(elapsed, queue::schedule, () -> { });
        assertTrue(advice.current().orElseThrow().missing().get(ResourceSiteKind.WHEAT_FIELD) > before,
                "unpublished hunger must reach demand even without stock/household messages");
    }
    private static FrontierV3OwnedManufacturing.Input at(FrontierV3OwnedManufacturing.Input input, long tick) {
        return new FrontierV3OwnedManufacturing.Input(input.bootstrap(), input.home(), input.stock(), input.stores(), input.equipment(), input.activities(), input.stations(), input.living(),
                input.clinical(), input.economy(), input.security(), input.field(), input.forest(), input.mining(), tick, input.incoming());
    }
    private static FrontierV3OwnedManufacturing.Input input(int wheat, long tick) {
        var lot = new SubjectId("lot:grain"); var account = new SubjectId("account:grain");
        var ledger = wheat == 0 ? FungibleResourceLedger.empty() : new FungibleResourceLedger(
                Map.of(lot, new ResourceLot(lot, HOME, "minecraft:wheat", wheat, "prepared-input", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, new ResourceCustody.Actor(PERSON.id()), Map.of(lot, wheat), Map.of(), Optional.of(new ActorItemSlot.Pocket(0)))), Map.of());
        var stock = OwnedStockFixtures.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY), ledger,
                Map.of(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY), Set.of(ActorActivityKind.PRODUCTION)));
        return new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, List.of(), List.of(), HOUSE, List.of(), List.of(PERSON),
                ClinicalOwnerState.fresh(owner(CanonicalOwnerId.Kind.CLINICAL), List.of(PERSON.id())),
                SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY), ResidentWorkPermissions.none()),
                GuardRecruitmentState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY), RULES), Optional.empty(), Optional.empty(), Optional.empty(), tick, Map.of());
    }
}
