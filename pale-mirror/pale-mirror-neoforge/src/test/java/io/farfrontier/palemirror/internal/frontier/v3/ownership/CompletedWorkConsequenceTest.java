package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Completed receipts can arrive after resource handoff; replay must not add wear or cargo twice. */
class CompletedWorkConsequenceTest {
    record Fixture(ExactEquipmentState tool, ExactEquipmentChange.Reserve claim, ResidentAuthorityState.Grant grant,
            ActorBodyOwnerState body, ActorBodyTravel.Vacancy vacancy, ResourceStockState stock, PhysicalCustodyLease sourceCustody) { }
    static Fixture fixture() {
        var world = ExactEquipmentOwnerRecoveryTest.registration(); var seed = ExactEquipmentOwnerRecoveryTest.fixture(world, "work-use").declaration().source();
        var home = seed.item().economicOwnerId(); var farmer = new SubjectId("resident:farmer");
        var controller = new CanonicalOwnerId(world.owner().world(), CanonicalOwnerId.Kind.CULTIVATION, home);
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, farmer),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, new SubjectId("field-work:one"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
        var item = new ExactItemStack(seed.item().id(), home, "minecraft:stone_hoe", 1, seed.item().custody(), new ItemCondition(131, 0));
        var initial = ExactEquipmentState.fresh(new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item, Map.of(controller, Set.of(ActorActivityKind.FIELD_HARVEST)));
        var claim = OwnedFieldEquipmentVisit.reserve(initial, grant, seed.container().storage().orElseThrow().endpoint(), 2);
        // Isolated held-item basis. This is not native pickup evidence.
        var held = initial.apply(claim);
        held = new ExactEquipmentState(held.owner(), item.withCustody(new InventoryCustody.Actor(farmer)), held.revision(), held.permittedUses(), held.acceptedSequences(),
                held.reservation(), held.lastAccepted(), held.transfer(), held.lastSettled(), held.meleeUse(), held.death(), held.rangedUse(), held.groundPickup(), held.playerToss(), held.groundLoss(), held.containerMove(),
                        held.actorDrop(), held.coldUse(), held.lastWork());
        var bodyOwner = new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, farmer);
        var body = new ActorBodyOwnerState(new ActorBodyState(bodyOwner, ActorLocation.standingOn(seed.serviceStation(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var vacancy = new ActorBodyTravel.Vacancy(bodyOwner, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var stock = OwnedStockFixtures.fresh(new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home), FungibleResourceLedger.empty(), Map.of(controller, Set.of(ActorActivityKind.FIELD_HARVEST)));
        return new Fixture(held, claim, grant, body, vacancy, stock, seed.warehouse().orElseThrow().custody());
    }
    private static OwnedWorkEffect cold(Fixture f) { return new OwnedWorkEffect(UUID.randomUUID(), f.grant(), new OwnedWorkEffect.ColdResult(f.body(), f.vacancy()), new OwnedWorkEffect.CanonicalResult(f.grant().controller())); }
    private static ResourceExtractionAccrued extracted(Fixture f, ResourceStockChange.Borrow access, OwnedWorkEffect effect, int output, int total, long sequence) {
        return new ResourceExtractionAccrued(f.stock().owner(), new OwnerOperationId(f.grant().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED, sequence), access, effect,
                new BlockExtraction.Output("minecraft:wheat", output), new ResourceLot(new SubjectId("lot:harvest"), f.stock().owner().subject(), "minecraft:wheat", total, "test:completed-work", List.of()),
                new SubjectId("account:harvest"), new ActorItemSlot.Pocket(0), effect.hotActor().map(value -> new FungiblePhysicalObservation.Stack(
                    new PhysicalStackAddress.ActorPocket(f.grant().execution().actorId(), ActorBodyId.entityId(f.stock().owner().world(), f.grant().execution().actorId()), 0), "minecraft:wheat", total)));
    }
    @Test void nativeSourceReceiptDoesNotMaterializeTheAbsentActorsCargoAndSurvivesRecovery() {
        var f=fixture();var controller=f.grant().controller();
        var effect=new OwnedWorkEffect(UUID.randomUUID(),f.grant(),new OwnedWorkEffect.ColdResult(f.body(),f.vacancy()),
                new OwnedWorkEffect.NativeResult(controller,UUID.randomUUID(),"d".repeat(64),1));
        var borrow=new ResourceStockChange.Borrow(f.stock().owner(),new OwnerOperationId(controller,OwnerOperationId.Kind.RESOURCE_BORROW,1),controller,f.grant());
        var currentUse = new SourceProductionRequest.Use(new SubjectId("source-work:current"), controller, "source:wheat", 0);
        var oldUse = new SourceProductionRequest.Use(new SubjectId("source-work:continued"), controller, "source:previous-wheat-plan", 0);
        var witness = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness("invocation:crop",
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Event("crop", "source:wheat", Optional.empty(), Optional.empty(), "minecraft:wheat", 4, 4, 0, 0, 20)),
                List.of(), List.of(), List.of(), List.of());
        var programme = new ProductionMaterialProgramme(f.stock().owner(), 0, Optional.of("query:crop"), witness,
                Map.of("crop", new ProductionMaterialProgramme.Source(currentUse, Set.of(oldUse))));
        var owner = new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, controller.subject());
        var plan = new SettlementProductionPlan(owner, 1, Set.of(), Set.of("minecraft:wheat"), List.of(), Map.of(), List.of(),
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(), List.of(), List.of(), Optional.of(programme));
        var base = extracted(f,borrow,effect,1,1,1);
        var change = new ResourceExtractionAccrued(base.target(), base.operation(), base.access(), base.effect(), base.output(), base.part(), base.account(), base.slot(), base.observed(), Optional.of(oldUse));
        var stock=f.stock().apply(new ResourceAllocationChanged(f.stock().owner(), new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan)).apply(borrow).apply(change);
        stock=ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock));
        assertEquals(1,stock.resources().totalQuantity(controller.subject(),"minecraft:wheat"));
        assertTrue(stock.resources().bindings().isEmpty(),"a native source receipt cannot create a nonexistent actor inventory");
        assertEquals(effect,stock.extractions().get(controller).effect());
        assertSame(stock,stock.apply(change),"a source/actor split must retain duplicate-effect protection after recovery");
        assertEquals(Map.of("crop", 1L), stock.allocations().materialProgress().fulfilled(), "an explicitly continued old Use fulfills the selected source");
        var nextEffect = new OwnedWorkEffect(UUID.randomUUID(), f.grant(), effect.actor(), effect.source());
        var next = extracted(f, borrow, nextEffect, 2, 3, 2);
        next = new ResourceExtractionAccrued(next.target(), next.operation(), next.access(), next.effect(), next.output(), next.part(), next.account(), next.slot(), next.observed(), Optional.of(oldUse));
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(next)));
        assertEquals(Map.of("crop", 3L), stock.allocations().materialProgress().fulfilled(), "only new extraction is credited, never cumulative cargo again");
        assertSame(stock, stock.apply(next));
        var foreignUse = new SourceProductionRequest.Use(new SubjectId("source-work:unrelated"), controller, "source:wheat", 0);
        var foreignEffect = new OwnedWorkEffect(UUID.randomUUID(), f.grant(), effect.actor(), effect.source());
        var unrelated = extracted(f, borrow, foreignEffect, 1, 4, 3);
        unrelated = new ResourceExtractionAccrued(unrelated.target(), unrelated.operation(), unrelated.access(), unrelated.effect(), unrelated.output(), unrelated.part(), unrelated.account(), unrelated.slot(), unrelated.observed(),
            Optional.of(foreignUse));
        stock = stock.apply(unrelated);
        assertEquals(4, stock.resources().totalQuantity(controller.subject(), "minecraft:wheat"));
        assertEquals(Map.of("crop", 3L), stock.allocations().materialProgress().fulfilled(), "a different old Use cannot fulfill this selected source");
        var wrong=new CanonicalOwnerId(controller.world(),controller.kind(),new SubjectId("settlement:foreign"));
        assertThrows(IllegalArgumentException.class,()->new OwnedWorkEffect(effect.intent(),f.grant(),effect.actor(),
                new OwnedWorkEffect.NativeResult(wrong,UUID.randomUUID(),"e".repeat(64),1)));
    }
    @Test void nativeWorkAdoptsWearAndCargoOnceAndRetainsTheReceiptAfterResourceHandoff() {
        var f = fixture(); var controller = f.grant().controller(); var original = f.grant().request();
        var resume = new ResidentAuthorityChange.Acquire(original.target(), new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_RESUME, 3), 2,
                Optional.empty(), original.activity(), ResidentAuthorityChange.Admission.RESUME, Optional.of(f.grant().execution()));
        var resumed = new ResidentAuthorityState.Grant(resume, resume.successor());
        var effect = new OwnedWorkEffect(UUID.randomUUID(), resumed, new OwnedWorkEffect.NativeActor(new ActorActuationId(new ActorBodyId(f.grant().execution().actorId(), 1), resumed.execution())), new
            OwnedWorkEffect.NativeResult(resumed.controller(), UUID.randomUUID(), "b".repeat(64), 1));
        var work = new ExactEquipmentChange.WorkUsed(f.tool().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 3), f.claim().operation(), new ToolUse(f.tool().item(), 1), effect);
        try (var tools = new ExactEquipmentRules(1); var stocks = new ResourceStockRules(1)) {
            assertTrue(tools.admits(f.tool(), work));
            var used = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(f.tool().apply(ExactEquipmentCodec.event(ExactEquipmentCodec.event(work)))));
            assertEquals(work.use().after(), used.item()); assertSame(used, used.apply(work));
            var repeatedEffect = new ExactEquipmentChange.WorkUsed(work.target(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 4),
                    work.reservation(), new ToolUse(used.item(), 1), effect);
            assertFalse(tools.admits(used, repeatedEffect)); var adoptedTool = used;
            assertThrows(IllegalArgumentException.class, () -> adoptedTool.apply(repeatedEffect));
            var returned = new ExactEquipmentState(used.owner(), used.item().withCustody(f.claim().expectedItem().custody()), used.revision() + 1, used.permittedUses(), used.acceptedSequences(),
                    Optional.empty(), Optional.empty(), used.transfer(), used.lastSettled(), used.meleeUse(), used.death(), used.rangedUse(), used.groundPickup(), used.playerToss(), used.groundLoss(), used.containerMove(), used.actorDrop(),
                            used.coldUse(), used.lastWork());
            returned = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(returned)); assertSame(returned, returned.apply(work), "later custody cannot erase completed work acknowledgement");
            var wrong = new ExactEquipmentChange.WorkUsed(work.target(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 4),
                    new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), work.use(), effect);
            assertFalse(tools.admits(f.tool(), wrong)); assertThrows(IllegalArgumentException.class, () -> f.tool().apply(wrong));
            var borrow = new ResourceStockChange.Borrow(f.stock().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.RESOURCE_BORROW, 1), controller, resumed);
            var stock = f.stock().apply(borrow); var harvest = extracted(f, borrow, effect, 2, 2, 1); assertTrue(stocks.admits(stock, harvest));
            var result = new OwnerWorkResultDependency(effect, Optional.of(work), Optional.of(harvest));
            assertFalse(result.observe(Optional.of(stock), Optional.of(used)).ready(), "wear alone cannot adopt an uncredited harvest");
            stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(harvest)))));
            assertEquals(2, stock.resources().totalQuantity(controller.subject(), "minecraft:wheat")); assertEquals(1, stock.resources().bindings().size());
            long confirmedStock = stock.revision();
            assertFalse(result.observe(Optional.of(stock), Optional.of(f.tool())).ready(), "material credit alone cannot skip this effect's wear");
            var missingTool = result.observe(Optional.of(stock), Optional.empty());
            assertEquals(OwnerWorkResultDependency.Status.PUBLICATION_UNKNOWN, missingTool.tool().status());
            assertFalse(missingTool.ready());
            assertTrue(result.observe(Optional.of(stock), Optional.of(used)).ready(), "the exact tool confirmation resumes at unchanged stock revision");
            assertEquals(confirmedStock, stock.revision());
            var recoveredResult = new OwnerWorkResultDependency(stock.extractions().get(controller).effect(), used.lastWork(), Optional.of(stock.extractions().get(controller)));
            assertEquals(result, recoveredResult); assertEquals(result.resultKey(), recoveredResult.resultKey());
            assertTrue(recoveredResult.observe(Optional.of(stock), Optional.of(returned)).ready(), "later custody cannot erase the completed tool consequence");
            var anotherEffect = new OwnedWorkEffect(UUID.randomUUID(), effect.activity(), effect.actor(), effect.source());
            var anotherWork = new ExactEquipmentChange.WorkUsed(work.target(), work.operation(), work.reservation(), work.use(), anotherEffect);
            var nextResult = new OwnerWorkResultDependency(anotherEffect, Optional.of(anotherWork), Optional.empty());
            assertFalse(nextResult.observe(Optional.of(stock), Optional.of(used)).ready(), "a previous intent cannot satisfy another work effect");
            stock = stock.apply(new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), borrow));
            assertSame(stock, stock.apply(harvest), "lost acknowledgement after release cannot issue another crop lot");
        }
    }
    @Test void hotCargoContinuesColdOnlyAfterItsExactSavedBodyVacancy() {
        var f = fixture(); var controller = f.grant().controller(); var actor = f.grant().execution().actorId();
        var access = new ResourceStockChange.Borrow(f.stock().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.RESOURCE_BORROW, 1), controller, f.grant());
        var hot = new OwnedWorkEffect(UUID.randomUUID(), f.grant(), new OwnedWorkEffect.NativeActor(new ActorActuationId(new ActorBodyId(actor, 1), f.grant().execution())), new OwnedWorkEffect.NativeResult(f.grant().controller(),
            UUID.randomUUID(), "c".repeat(64), 1));
        var stock = f.stock().apply(access).apply(extracted(f, access, hot, 2, 2, 1));
        var wrong = extracted(f, access, cold(f), 1, 3, 2);
        assertThrows(IllegalArgumentException.class, () -> stock.apply(wrong), "never-created vacancy cannot retire an actual HOT cargo binding");
        var binding = ActorBodyId.recoveryBindingId(actor);
        var retired = new FencedRecoveryTombstone(binding, FencedRecoveryAsset.BODY, actor, 0, 1, FencedRecoveryDisposition.RESUME_COLD, "test saved departure");
        var body = new ActorBodyOwnerState(new ActorBodyState(f.body().body().owner(), f.body().body().location(),
                new FencedRecoveryState(Map.of(), Map.of(binding, retired), 0)), Optional.empty());
        var vacancy = new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.FENCED_SAVED, 1, 1, 1);
        var cold = new OwnedWorkEffect(UUID.randomUUID(), f.grant(), new OwnedWorkEffect.ColdResult(body, vacancy), new OwnedWorkEffect.CanonicalResult(f.grant().controller()));
        var next = extracted(f, access, cold, 1, 3, 2);
        var adopted = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(next)));
        assertEquals(3, adopted.resources().totalQuantity(controller.subject(), "minecraft:wheat")); assertTrue(adopted.resources().bindings().isEmpty());
        assertEquals(Optional.of(new ActorItemSlot.Pocket(0)), adopted.resources().accounts().get(next.account()).actorPresentation());
        assertSame(adopted, adopted.apply(next));
    }
    @Test void coldOutputKeepsItsPocketAndRejectsAnOverfilledSuccessorWithoutChangingQuantity() {
        var f = fixture(); var controller = f.grant().controller(); var effect = cold(f);
        var borrow = new ResourceStockChange.Borrow(f.stock().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.RESOURCE_BORROW, 1), controller, f.grant());
        var stock = f.stock().apply(borrow); var first = extracted(f, borrow, effect, 63, 63, 1);
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(first)));
        assertEquals(Optional.of(new ActorItemSlot.Pocket(0)), stock.resources().accounts().get(first.account()).actorPresentation()); assertTrue(stock.resources().bindings().isEmpty());
        var overflow = extracted(f, borrow, cold(f), 2, 64, 2); var retained = stock;
        var repeatedEffect = extracted(f, borrow, effect, 1, 64, 2);
        assertThrows(IllegalArgumentException.class, () -> retained.apply(repeatedEffect), "another sequence cannot credit the same completed work twice");
        assertThrows(IllegalArgumentException.class, () -> retained.apply(overflow));
        assertEquals(63, retained.resources().totalQuantity(controller.subject(), "minecraft:wheat"));
        assertSame(retained, retained.apply(first));
        var moved = new ResourceExtractionAccrued(overflow.target(), overflow.operation(), borrow, overflow.effect(), overflow.output(), overflow.part(), overflow.account(), new ActorItemSlot.Pocket(1), Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> retained.apply(moved), "a new cell cannot remap existing carried cargo");
    }
}
