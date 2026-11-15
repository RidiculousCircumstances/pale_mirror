package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Material conservation and interrupted attendance; no synthetic native result
 * is used as game evidence. */
class ProductionStationOwnerTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final WorldId WORLD = new WorldId("test:owned-bakery");
    private static final SubjectId HOME = new SubjectId("settlement:bakery"), ACTOR = new SubjectId("resident:baker"), WHEAT = new SubjectId("lot:wheat"), COAL = new SubjectId("lot:coal");
    private static final CanonicalOwnerId HOUSE = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private record Fixture(ProductionStationOwnerState station, ResourceStockGenesis.Source installed, ResourceStockState stock, ProductionStationReview.Attendance attendance) { }
    private static Fixture fixture() {
        var workerStation = new SurfaceAnchor(new BlockPosition(0, 64, 0)); var socket = new SurfaceAnchor(new BlockPosition(0, 64, 1));
        var spec = new ProductionStationSpec(new SubjectId("station:bakery"), new SubjectId("facility:bakery"), new SubjectId("container:bakery"), ProductionEquipment.BENCH,
                ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("bakery"), workerStation, socket, FacilityFacing.NORTH, 0, 1, 2);
        var registration = new WorldRegistration(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:bakery")), UUID.randomUUID(), 1, "a".repeat(64));
        var station = ProductionStationOwnerState.fresh(registration, HOME, spec);
        var authorityOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR);
        var request = new ResidentAuthorityChange.Acquire(authorityOwner, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("work:bread"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRODUCTION).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var authority = ResidentAuthorityState.vacant(authorityOwner, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))).opened(request).completed();
        var input = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT)), spec.custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(WHEAT, 6), Map.of());
        var fuel = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.FUEL)), spec.custody(ActorContainerItemOrder.StationPort.FUEL), Map.of(COAL, 2), Map.of());
        var ledger = new FungibleResourceLedger(Map.of(WHEAT, new ResourceLot(WHEAT, HOME, "minecraft:wheat", 6, "earned", List.of()),
                COAL, new ResourceLot(COAL, HOME, "minecraft:coal", 2, "earned", List.of())), Map.of(), Map.of(input.id(), input, fuel.id(), fuel), Map.of());
        var stockOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var stock = ResourceStockState.fresh(stockOwner, ledger, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(stockOwner, spec.containerId()))));
        var recipe = RULES.production().recipes().stream().filter(value -> value.capability() == ProductionStationSpec.Capability.BAKING && value.product().itemKind().equals(FoodCatalog.BREAD)).findFirst().orElseThrow();
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:bread")), spec.id(), request.successor().activityOwnerId(), recipe.id(),
                new ProductionOperation.FungibleInput(input.id(), Map.of(WHEAT, 3), Map.of()), new SubjectId("lot:bread"), 3, recipe.outputForInput(3), Optional.empty(), false,
                new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
        station = station.started(operation, authority.current().orElseThrow(), 0).apply(station);
        var installed = new ResourceStockGenesis.Source(new ContainerRecord(spec.containerId(), HOME, spec.inventorySize(), ContainerPurpose.PRODUCTION_STATION, Optional.of(spec)),
                new ContainerSurface(spec.containerId(), socket.support().offset(0, 1, 0), ContainerSurfaceStatus.ACTIVE),
                new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(spec.containerId()), spec.containerId(), ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        var bodyOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var body = new ActorBodyOwnerState(new ActorBodyState(bodyOwner, ActorLocation.standingOn(workerStation, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        return new Fixture(station, installed, stock, new ProductionStationReview.Attendance(authority, body, true, 1000));
    }
    private static ProductionStationOwnerState review(Fixture f, ProductionStationOwnerState state, ResourceStockState stock, long tick, boolean present) {
        var change = ProductionStationReview.review(state, stock, present ? Optional.of(f.attendance()) : Optional.empty(), f.installed(), RULES.production(), RULES.workCatalog(), tick);
        if (change.isEmpty()) return state;
        var decoded = ProductionStationOwnerCodec.event(ProductionStationOwnerCodec.event(change.orElseThrow()));
        return ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(decoded.apply(state)));
    }
    @Test void interruptedBakingSpendsRealFuelCreditsOnlyAttendedWorkAndCreatesOutputOnceAcrossRecovery() {
        var f = fixture(); var state = review(f, f.station(), f.stock(), 0, true);
        var fuel = state.pending().orElseThrow().cold().orElseThrow(); assertInstanceOf(StationStockUse.Fuel.class, fuel.use());
        var publisher = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var loading = f.stock().apply(new ResourceStockSourceChange.BeginLoad(fuel.source(),
                new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, f.stock().revision() + 1), ContainerExactImage.empty(f.stock().owner(), fuel.source().container())));
        assertThrows(IllegalArgumentException.class, () -> loading.apply(fuel), "source loading cannot race a pending COLD station debit");
        var stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(f.stock().apply(ResourceStockCodec.event(ResourceStockCodec.event(fuel)))));
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:coal")); assertEquals(0, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        state = review(f, state, stock, 1, true); assertTrue(state.pending().isEmpty());
        state = review(f, state, stock, 2, true); state = review(f, state, stock, 22, false);
        long work = state.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork(); assertEquals(20_000, work);
        state = review(f, state, stock, 200, false); assertEquals(work, state.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork());
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:coal"));
        for (long tick = 201; state.pending().isEmpty() && tick < 2000; tick += 20) state = review(f, state, stock, tick, true);
        var recipe = state.pending().orElseThrow().cold().orElseThrow(); assertInstanceOf(StationStockUse.Recipe.class, recipe.use());
        recipe.use().validate(RULES.production(), RULES.workCatalog(), stock.resources());
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(recipe)))));
        assertEquals(3, stock.resources().totalQuantity(HOME, "minecraft:wheat")); assertEquals(1, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD)); assertSame(stock, stock.apply(recipe));
        state = review(f, state, stock, 2000, true); assertTrue(state.machine().operation().orElseThrow().transformed()); assertTrue(state.pending().isEmpty());
        assertSame(state, review(f, state, stock, 2100, true), "occupied output waits for real collection, never creates another product");
    }
    @Test void nativeRecipeKeepsUnconsumedInputAndRequiresItsCompleteActualPortBeforeImage() {
        var f = fixture(); var operation = f.station().machine().operation().orElseThrow();
        var recipe = RULES.production().require(operation.recipeId());
        long required = RULES.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits();
        operation = operation.withProgress(WorkProgress.pending(required, 0).resume(0, 1000, required).pause(required));
        var input = f.stock().resources().accounts().get(((ProductionOperation.FungibleInput) operation.inputCustody()).accountId());
        var output = new ResourceLot(operation.outputId(), HOME, FoodCatalog.BREAD, recipe.outputForInput(3), "recipe:" + recipe.id().value(), List.of(WHEAT));
        var use = new StationStockUse.Recipe(f.station().owner(), f.station().station(), input, operation, output);
        var address = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(f.station().station().containerId(), 0));
        var binding = new PhysicalStackBinding(new SubjectId("binding:input"), input.id(), address, 1, "minecraft:wheat", Map.of(WHEAT, 6), Map.of());
        var bound = f.stock().resources().rebind(input.id(), 1, List.of(binding));
        var effect = new StationStockNative(use, new ResourceStockLayout.Container(f.stock().owner(), (ResourceCustody.Container) input.custody(), f.installed().custody()), List.of(binding));
        use.validate(RULES.production(), RULES.workCatalog(), bound);
        assertEquals(Set.of(new FungiblePhysicalObservation.Stack(address, "minecraft:wheat", 3), new FungiblePhysicalObservation.Stack(
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(f.station().station().containerId(), 1)), FoodCatalog.BREAD, 1)), Set.copyOf(effect.after()));
        var hot = io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(f.stock().owner(), bound, f.stock().controllers());
        var prepared = hot.prepareNative(UUID.randomUUID(), effect, "a".repeat(64), hot.nativeEffects().admitted());
        assertEquals(prepared, ResourceStockCodec.event(ResourceStockCodec.event(prepared)), "complete station use survives stock event recovery");
        hot = hot.apply(prepared);
        var physicalOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var observed = new ResourceStockNativeChange.Observed(prepared, new OwnerOperationId(physicalOwner, OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME, prepared.operation().sequence()),
                ResourceStockChange.Outcome.APPLIED, UUID.randomUUID(), prepared.fingerprint());
        var closed = new ResourceStockNativeChange.Closed(observed, new OwnerOperationId(physicalOwner, OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED, prepared.operation().sequence()));
        hot = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(hot.apply(observed).apply(closed)));
        var pendingMachine = new ProductionStationOwnerState(f.station().owner(), HOME, f.station().station(), f.station().revision(),
                f.station().machine().replace(f.station().machine().operation().orElseThrow(), operation), f.station().worker(),
                Optional.of(new ProductionStationOwnerState.Effect(prepared.intentId(), use, Optional.empty(), Optional.of(effect), false)), required);
        assertFalse(pendingMachine.adopted(prepared.intentId(), use));
        var adopted = review(f, pendingMachine, hot, required, false);
        assertTrue(adopted.adopted(prepared.intentId(), use)); assertTrue(adopted.machine().operation().orElseThrow().transformed());
        assertEquals(closed, hot.nativeEffects().closed().get(prepared.operation().sequence()), "consumer adoption precedes resource receipt release");
        var retainedImage = effect.after();
        var next = effect.apply(f.stock().owner(), bound);
        assertEquals(retainedImage, effect.after(), "an APPLIED stock publication cannot rebuild the physical result from consumed inputs");
        assertEquals(3, next.totalQuantity(HOME, "minecraft:wheat")); assertEquals(1, next.totalQuantity(HOME, FoodCatalog.BREAD));
        assertThrows(IllegalArgumentException.class, () -> effect.apply(f.stock().owner(), next));
        assertThrows(IllegalArgumentException.class, () -> effect.requirePreimage(f.stock().owner(), f.stock().resources()));
        assertThrows(IllegalArgumentException.class, () -> new StationStockNative(use, effect.authority(), List.of(
                new PhysicalStackBinding(binding.id(), binding.accountId(), binding.address(), 2, binding.itemKind(), binding.lotQuantities(), Map.of()))));
    }
    @Test void displacementBeforeOrDuringAProductionLoanRestoresItsRouteAndReleasesAccessAcrossRecovery() {
        var f = fixture(); var spec = f.station().station(); var operation = f.station().machine().operation().orElseThrow();
        var grant = f.station().worker().orElseThrow(); var depot = new SubjectId("container:producer-depot"); var depotAccount = ContainerResourceAccounts.id(new ResourceCustody.Container(depot));
        var input = (ProductionOperation.FungibleInput) operation.inputCustody(); var pocket = new SubjectId("custody:producer-carried"); var outputPocket = new SubjectId("custody:producer-output");
        var contact = new SurfaceAnchor(new BlockPosition(-4, 64, 0)); var slot = new ActorItemSlot.Pocket(0);
        var take = new ActorContainerItemOrder(grant.execution().activityOwnerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(depotAccount, new ResourceCustody.Container(depot), pocket, new ResourceCustody.Actor(ACTOR), Optional.empty(), "minecraft:wheat", Map.of(WHEAT, 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot), contact, slot, 2, 1);
        var place = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(pocket, new ResourceCustody.Actor(ACTOR), input.accountId(), spec.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), "minecraft:wheat", Map.of(WHEAT, 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.INPUT), spec.workerStation(), slot, 4, 1);
        var output = spec.custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var collect = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(output), output, outputPocket, new ResourceCustody.Actor(ACTOR), Optional.empty(), FoodCatalog.BREAD, Map.of(operation.outputId(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.OUTPUT), spec.workerStation(), slot, 12, 1);
        var deliver = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(outputPocket, new ResourceCustody.Actor(ACTOR), depotAccount, new ResourceCustody.Container(depot), Optional.empty(), FoodCatalog.BREAD, Map.of(operation.outputId(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot), contact, slot, 14, 1);
        var initial = f.stock().resources().transferToNewAccount(input.accountId(), new CustodyAccount(depotAccount, new ResourceCustody.Container(depot), Map.of(WHEAT, 3), Map.of()));
        var permissions = new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR)));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), permissions);
        for (var phase : List.of(HouseholdProductionJob.Phase.TAKE, HouseholdProductionJob.Phase.PLACE)) {
            var ledger = phase == HouseholdProductionJob.Phase.TAKE ? initial : initial.transferActorOrderCold(take);
            var stock = ResourceStockState.fresh(f.stock().owner(), ledger, f.stock().controllers(),
                    ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(f.stock().owner(), spec.containerId()), ResourceStockSource.fresh(f.stock().owner(), depot))));
            var job = new HouseholdProductionJob(grant.request(), spec, operation, List.of(new HouseholdProductionJob.Trip(take, place)), new HouseholdProductionJob.Trip(collect, deliver),
                    SettlementActivityState.Stage.ACTIVE, 0, phase, contact, Optional.empty(), 0);
            var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), Optional.empty(), 0, Optional.of(job));
            var home = new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.empty());
            var away = new SurfaceAnchor(job.target().support().offset(2, 0, 0)); var physical = f.attendance().body().body().owner();
            var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(away, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            var cold = new ResourceStockColdChange.Actor(body, new ActorColdTravel.Vacancy(physical, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var parameters = new SettlementProductionReview.Input(person, f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                    Optional.empty(), Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), false, 1);
            var moved = SettlementProductionReview.review(home, parameters).orElseThrow().apply(home);
            assertEquals(phase == HouseholdProductionJob.Phase.TAKE ? HouseholdProductionJob.Phase.TO_SOURCE : HouseholdProductionJob.Phase.TO_DESTINATION,
                    moved.people().get(ACTOR).production().orElseThrow().phase());
            var loan = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.RESOURCE_BORROW, 1), HOUSE, grant);
            stock = stock.apply(loan); home = new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.of(new SettlementActivityState.StockUse(ACTOR, loan)));
            parameters = new SettlementProductionReview.Input(person, f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                    Optional.empty(), Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), false, 1);
            var change = SettlementProductionReview.review(home, parameters).orElseThrow();
            var recovered = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(SettlementActivityCodec.event(SettlementActivityCodec.event(change)).apply(home)));
            var release = assertInstanceOf(ResourceStockChange.Release.class, recovered.stock().orElseThrow().request());
            var released = stock.apply(release); assertFalse(released.access().containsKey(HOUSE)); assertEquals(ledger, released.resources());
            assertEquals(moved.people().get(ACTOR).production(), recovered.people().get(ACTOR).production());
        }
    }

}
