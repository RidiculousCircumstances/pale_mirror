package io.farfrontier.palemirror.internal.frontier.v3;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.economy.HouseholdServiceValuation;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing.Market;
import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing.Market.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ProgrammeReplacementTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:withdraw"), 140);
    private static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id();
    private static final CanonicalOwnerId HOUSE = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final SurfaceAnchor FLOOR = new SurfaceAnchor(new BlockPosition(0, 64, 0));
    private static ProductionStationOwnerState station(String name, ProductionEquipment.Id equipment, ProductionStationSpec.Capability capability) {
        var spec = new ProductionStationSpec(new SubjectId("station:" + name), new SubjectId("facility:" + name), new SubjectId("container:" + name), equipment, capability,
                new ProductionStationSpec.WorkplaceId(name), FLOOR, new SurfaceAnchor(new BlockPosition(0, 64, 1)), FacilityFacing.NORTH, List.of(0, 1), 2,
                capability == ProductionStationSpec.Capability.WOODWORKING ? OptionalInt.empty() : OptionalInt.of(3),
                OptionalInt.of(capability == ProductionStationSpec.Capability.WOODWORKING ? 3 : 4));
        var registration = new WorldRegistration(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:test")), UUID.randomUUID(), 140, "a".repeat(64));
        return ProductionStationOwnerState.fresh(registration, HOME, spec);
    }
    private record BatchStock(ResourceStockState stock, List<ContainerRecord> stores) { }
    private static SettlementEconomyState guardEconomy(int count) {
        return new SettlementEconomyState(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                0, ResidentWorkPermissions.none(), count, 0, Optional.empty(), Optional.empty());
    }
    private static BatchStock batchStock(Map<String, Integer> warehouse) {
        var lots = new TreeMap<SubjectId, ResourceLot>(); var accounts = new TreeMap<SubjectId, CustodyAccount>(); var stores = new ArrayList<ContainerRecord>();
        var store = new SubjectId("container:batch"); var quantities = new TreeMap<SubjectId, Integer>();
        warehouse.forEach((kind, count) -> {
            var id = new SubjectId("lot:batch-" + lots.size()); lots.put(id, new ResourceLot(id, HOME, kind, count, "finite-test-input", List.of())); quantities.put(id, count);
        });
        var account = new SubjectId("custody:batch"); accounts.put(account, new CustodyAccount(account, new ResourceCustody.Container(store), quantities, Map.of()));
        stores.add(ContainerRecord.storage(store, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, store, FLOOR, Optional.empty(), FLOOR), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE)));
        return new BatchStock(OwnedStockFixtures.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))), stores);
    }
    private static final String PLANK = "minecraft:birch_planks", B = FoodCatalog.BREAD;
    @ParameterizedTest
    @CsvSource({"1, false", "1, true", "0, false"})
    void localPublicationKeepsCompatiblePreparation(int coal, boolean delivered) {
        int planks = 2;
        var stock = new TreeMap<String, Integer>(Map.of(PLANK, planks, "minecraft:wheat", 6, "pale_mirror:cloth", 1, "pale_mirror:iron_arrowhead", 4));
        if (coal > 0) stock.put("minecraft:coal", coal);
        var f = batchStock(stock);
        var people = BOOTSTRAP.settlements().getFirst().residents().stream().limit(3).map(r -> HumanPopulation.initialProfile(BOOTSTRAP, r, 0)).toList();
        var act = SettlementActivityState.fresh(HOUSE, people.stream().map(ResidentProfile::id).toList(), RULES.residentLife());
        var wood = station("wood", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var oven = station("oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var forge = station("forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var old = guardEconomy(2);
        var win = new SupplyPlanningWindow(24000);
        var init = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, f.stock(), f.stores(), List.of(), List.of(), act, List.of(wood, forge), people, Map.of("minecraft:arrow", 4L), List.of(), 23999, win));
        var first = SettlementProductionPlanning.choose(RULES, old, f.stock(), f.stores(), List.of(), people, act, List.of(wood, forge), List.of(), init, 23999);
        var order = first.step(wood.owner()).orElseThrow().preparation().orElseThrow();
        var active = wood.prepared(order).apply(wood);
        var baseStock = f.stock();
        if (delivered) {
            var ledger = baseStock.resources();
            var lot = ledger.lots().values().stream().filter(l -> l.itemKind().equals(PLANK)).findFirst().orElseThrow();
            var port = wood.station().custody(ActorContainerItemOrder.StationPort.INPUT);
            var moved = ledger.transferToNewAccount(ledger.accounts().keySet().iterator().next(), new CustodyAccount(ContainerResourceAccounts.id(port), port, Map.of(lot.id(), 2), Map.of()));
            baseStock = OwnedStockFixtures.fresh(STOCK, moved, baseStock.controllers());
        }
        var admitted = baseStock.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(old.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, first.sequence()), first));
        assertTrue(admitted.allocations().acceptsPreparation(order));
        var economy = new SettlementEconomyState(old.owner(), old.revision(), old.permissions(), old.guardTarget(), old.offerSequence(), old.pending(), old.lastSettled(), Optional.of(first), first.sequence());
        var stations = List.of(active, oven, forge);
        var in = new OwnedProductionDemand.Input(RULES, HOME, admitted, f.stores(), List.of(), List.of(), act, stations, people, Map.of("minecraft:arrow", 4L, B, 2L), List.of(), 24000, win);
        var frame = OwnedProductionDemand.prepareComparison(in, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var advice = frame.portfolio().orElseThrow();
        var values = HouseholdServiceValuation.read(RULES, frame.definition().orElseThrow().processes(), frame.coverage().orElseThrow());
        var alt = advice.alternative(0);
        var market = new Market(0, 0, List.of(), List.of(), List.of(), 24000, 1, 0, List.of(), Map.of());
        var publications = new ArrayList<DomesticPrefix>();
        var continuation = new ProductionPlanningContinuation(DomesticPrefix.class, publications::add);
        Optional<ProductionPortfolioChoice.Result> terminal = Optional.empty();
        for (int i = 0; i < 512 && terminal.isEmpty(); i++) {
            terminal = continuation.advance(() -> ProductionPortfolioChoice.optimize(alt, values.unitValues(), choice -> {
                if (!choice.commonWitness()) return;
                var evaluation = choice.alternatives().getFirst();
                market.publishDomesticPrefix(advice.project(evaluation.allocation()), DomesticCheckpoint.LOCAL_RENEWAL,
                        "DOMESTIC_EVENT_REFINEMENT", Optional.of(new DomesticWitness(alt, values.unitValues(), evaluation)));
            }));
        }
        var last = advice.project(terminal.orElseThrow().alternatives().getFirst().allocation());
        var bread = last.chain().stream().filter(step -> step.product().equals(B)).findFirst().orElseThrow();
        assertEquals(2L, bread.batches());
        assertEquals(coal == 0 ? Map.of(PLANK, 2L) : Map.of("minecraft:coal", 1L), bread.fuels());
        assertFalse(publications.isEmpty());
        boolean joint = false;
        for (var prefix : publications) {
            var proposal = prefix.demand();
            var execution = OwnedProductionDemand.projectExecution(in, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var plan = SettlementProductionPlanning.choose(RULES, economy, admitted, f.stores(), List.of(), people, act,
                    stations, List.of(), execution, 24000);
            var programme = ProductionExecutionProgramme.open(economy.owner(), 2, 48000, proposal);
            var charged = programme.admit(plan, ProductionExecutionProgramme.existing(economy, stations)).orElseThrow();
            var result = admitted.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy.owner(),
                    OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
            assertFalse(ProductionExecutionProgramme.needsFreshForecast(last, admitted, stations));
            var withdrawal = active.withdrawUnbacked(result.allocations());
            if (withdrawal.isPresent()) {
                // Force an independent withdrawal even if the live gate would defer it.
                var removed = withdrawal.orElseThrow().apply(active);
                var current = List.of(removed, oven, forge);
                assertEquals(coal == 1, ProductionExecutionProgramme.needsFreshForecast(last, result, current));
                if (prefix == publications.getFirst()) {
                    var recheck = new OwnedProductionDemand.Input(RULES, HOME, result, f.stores(), List.of(), List.of(), act,
                            current, people, Map.of("minecraft:arrow", 4L, B, 2L), List.of(), 24001, win);
                    var accepted = new SettlementEconomyState(old.owner(), old.revision(), old.permissions(), old.guardTarget(),
                            old.offerSequence(), old.pending(), old.lastSettled(), Optional.of(plan), plan.sequence());
                    if (coal == 1) {
                        // A diagnostic projection alone cannot grant another
                        // order. It must still keep the admitted oven's coal.
                        var projection = OwnedProductionDemand.projectExecution(recheck, last, Map.of(),
                                OwnedProductionDemand.TimedSupply.EMPTY, Map.of("pale_mirror:sticks_birch", 1L));
                        assertEquals(Map.of("minecraft:coal", 1L),
                                projection.completionFuels().get(plan.step(oven.owner()).orElseThrow().id()));
                    }
                    var fresh = OwnedProductionDemand.calculate(recheck);
                    var renewed = SettlementProductionPlanning.choose(RULES, accepted, result, f.stores(), List.of(), people, act,
                            current, List.of(), fresh, 24001);
                    assertEquals(coal == 1, renewed.step(wood.owner()).isPresent());
                    assertTrue(ProductionExecutionProgramme.open(old.owner(), 3, 48000, fresh)
                            .admit(renewed, ProductionExecutionProgramme.existing(accepted, current)).isPresent());
                }
            }
            boolean deferred = FrontierV3OwnedProductionAllocation.deferReplacement(prefix.checkpoint(), admitted, stations, plan);
            if (coal == 0) assertFalse(deferred, "the first bread actually requires one of two reserved planks");
            if (!deferred || prefix == publications.getLast()) {
                assertEquals(coal == 0, withdrawal.isPresent());
                if (coal == 1 && !joint && prefix != publications.getLast()) {
                    joint = true;
                    var baking = oven.prepared(plan.step(oven.owner()).orElseThrow().preparation().orElseThrow()).apply(oven);
                    var live = List.of(active, baking, forge);
                    var accepted = new SettlementEconomyState(old.owner(), old.revision(), old.permissions(), old.guardTarget(),
                            old.offerSequence(), old.pending(), old.lastSettled(), Optional.of(plan), plan.sequence());
                    var now = new OwnedProductionDemand.Input(RULES, HOME, result, f.stores(), List.of(), List.of(), act,
                            live, people, Map.of("minecraft:arrow", 4L, B, 2L), List.of(), 24001, win);
                    var refined = charged.refine(3, 48000, last);
                    var finalExecution = OwnedProductionDemand.projectExecution(now, last, Map.of(),
                            OwnedProductionDemand.TimedSupply.EMPTY, refined.remaining());
                    var finalPlan = SettlementProductionPlanning.choose(RULES, accepted, result, f.stores(), List.of(),
                            people, act, live, List.of(), finalExecution, 24001);
                    var finalStock = result.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(old.owner(),
                            OwnerOperationId.Kind.RESOURCE_ALLOCATE, finalPlan.sequence()), finalPlan));
                    assertTrue(finalStock.allocations().retains(wood.owner(), order.output()));
                    assertTrue(active.withdrawUnbacked(finalStock.allocations()).isEmpty());
                    assertEquals(charged.charges(), refined.admit(finalPlan, ProductionExecutionProgramme.existing(accepted, live))
                            .orElseThrow().charges());
                }
            }
        }
        assertEquals(coal == 1, joint);
    }
}
