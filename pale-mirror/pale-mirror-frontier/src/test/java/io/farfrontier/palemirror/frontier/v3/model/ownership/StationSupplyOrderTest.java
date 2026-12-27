package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ProductionStationOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StationSupplyOrderTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:station-supply"), 140);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id(), STORE = new SubjectId("container:fuel");
    private static final ProductionRecipe RECIPE = RULES.production().recipes().stream().filter(value -> value.product().itemKind().equals("minecraft:crossbow") && value.requiresCombustion()
            && value.outcome() instanceof ProductionRecipeOutcome.Individual).findFirst().orElseThrow();
    private static final SurfaceAnchor FLOOR = SurfaceAnchor.at(0, 70, 0);
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(BOOT.worldId(), kind, subject); }
    private static ProductionStationOwnerState station() {
        var spec = new ProductionStationSpec(new SubjectId("station:forge"), new SubjectId("facility:forge"), new SubjectId("container:forge"), ProductionEquipment.FORGE,
                RECIPE.capability(), new ProductionStationSpec.WorkplaceId("forge"), FLOOR, SurfaceAnchor.at(0, 70, 1), FacilityFacing.NORTH, List.of(0, 1), 2, OptionalInt.of(3), OptionalInt.empty());
        var registration = new WorldRegistration(owner(CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:supply")), UUID.randomUUID(), 1, "a".repeat(64));
        var station = ProductionStationOwnerState.fresh(registration, HOME, spec);
        return station.prepared(new StationSupplyOrder(station.owner(), 1, RECIPE.id(), 1, ProductionRecipeInputs.select(RECIPE, kind -> 0L), Optional.empty(), new SubjectId("item:future-crossbow"))).apply(station);
    }
    private static ContainerRecord store() {
        return ContainerRecord.storage(STORE, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(new ShipmentEndpoint.Storage(HOME, STORE, FLOOR, Optional.empty(), FLOOR),
                ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
    }
    private static ResourceStockState stock(ProductionStationOwnerState station, int fuelAtStation) {
        var lots = new TreeMap<SubjectId, ResourceLot>(); var inputLots = new TreeMap<SubjectId, Integer>();
        station.supply().orElseThrow().materials().forEach((kind, quantity) -> {
            var id = new SubjectId("lot:material-" + inputLots.size()); lots.put(id, new ResourceLot(id, HOME, kind, quantity, "finite-test-input", List.of())); inputLots.put(id, quantity);
        });
        var fuel = new SubjectId("lot:planks"); var spare = new SubjectId("lot:spare-planks");
        lots.put(fuel, new ResourceLot(fuel, HOME, "minecraft:oak_planks", fuelAtStation, "finite-test-fuel", List.of()));
        lots.put(spare, new ResourceLot(spare, HOME, "minecraft:oak_planks", 32, "finite-test-fuel", List.of()));
        var input = new CustodyAccount(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT)), station.station().custody(ActorContainerItemOrder.StationPort.INPUT), inputLots, Map.of());
        var fuelAccount = new CustodyAccount(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL)), station.station().custody(ActorContainerItemOrder.StationPort.FUEL), Map.of(fuel,
                fuelAtStation), Map.of());
        var depot = new CustodyAccount(ContainerResourceAccounts.id(new ResourceCustody.Container(STORE)), new ResourceCustody.Container(STORE), Map.of(spare, 32), Map.of());
        var stockOwner = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        return ResourceStockState.fresh(stockOwner, new FungibleResourceLedger(lots, Map.of(), Map.of(input.id(), input, fuelAccount.id(), fuelAccount, depot.id(), depot), Map.of()),
                Map.of(owner(CanonicalOwnerId.Kind.LOGISTICS, HOME), Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.COURIER)),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(stockOwner, STORE), ResourceStockSource.fresh(stockOwner, station.station().containerId()))));
    }
    @Test void standbyFuelNeedsAnArrivedCourierForTheCurrentOrder() {
        var station = station(); var current = station.supply().orElseThrow().output();
        var old = new SubjectId("lot:cancelled-supply");
        var actor = new SubjectId("resident:courier");
        var admit = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(owner(CanonicalOwnerId.Kind.LOGISTICS, HOME), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:courier"),
                    ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var id = admit.successor().activityOwnerId();
        var origin = new ResourceCustody.Container(STORE); var pocket = new ResourceCustody.Actor(actor);
        var port = new ShipmentEndpoint.ProductionPort(HOME, station.station(), ActorContainerItemOrder.StationPort.FUEL, FLOOR);
        var item = "minecraft:birch_log";
        var lots = Map.of(new SubjectId("lot:courier-fuel"), 4); var carried = new SubjectId("custody:courier-carry");
        var take = new ActorContainerItemOrder(id, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(origin), origin, carried, pocket, Optional.empty(), item, lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(STORE), FLOOR, new ActorItemSlot.Pocket(0), 2, 1);
        var place = new ActorContainerItemOrder(id, actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carried, pocket, ContainerResourceAccounts.id(port.custody()), port.custody(), Optional.empty(), item, lots),
                port.receivingPort(), FLOOR, new ActorItemSlot.Pocket(0), 4, 1);
        var trip = new LogisticsJob(admit, station.owner(), new SubjectId("delivery:courier"), new LogisticsJob.Materials(new CargoTrip(take, place)),
                LogisticsJob.Phase.TO_DESTINATION, FLOOR, Optional.empty(), 1).allocated(new EconomicResourceUse(old, station.owner(), port.custody(), item));
        assertEquals(4, SettlementProductionPlanning.incoming(List.of(trip), old, station.owner(), port.custody(), item));
        assertEquals(0, SettlementProductionPlanning.incoming(List.of(trip), current, station.owner(), port.custody(), item));
        var stock = stock(station, 1);
        var carriedLot = new ResourceLot(lots.keySet().iterator().next(), HOME, item, 4, "arrived-fuel", List.of());
        var resources = stock.resources().issue(carriedLot, new CustodyAccount(carried, pocket, lots, Map.of()));
        var atPort = ResourceStockState.fresh(stock.owner(), resources, stock.controllers(), stock.sources());
        var work = RULES.workCatalog().require(RECIPE.product().itemKind(), WorkOperation.PRODUCE).workUnits();
        int speed = Math.toIntExact(Math.ceilDiv(work * 1000L, RULES.production().requireFuel("minecraft:oak_planks").burnTicks() * 3));
        assertFalse(StationSupplyPlanning.ready(RULES, station, atPort, List.of(), speed, 0));
        assertFalse(StationSupplyPlanning.ready(RULES, station, atPort, List.of(), speed, 0, List.of(trip)),
                "an arrived shipment from a cancelled lot cannot supply the successor");
        var assigned = trip.allocated(new EconomicResourceUse(current, station.owner(), port.custody(), item));
        assertTrue(StationSupplyPlanning.ready(RULES, station, atPort, List.of(), speed, 0, List.of(assigned)),
                "an exact load already at the port can unblock ignition with the stored fuel");
    }
    private static LogisticsJob sent(ProductionStationOwnerState station, String item, Optional<DeliveryObligation> obligation) {
        var actor = new SubjectId("resident:courier");
        var admit = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(owner(CanonicalOwnerId.Kind.LOGISTICS, HOME), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:courier"),
                    ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var id = admit.successor().activityOwnerId(); var lots = Map.of(new SubjectId("lot:spare-planks"), 1);
        var origin = new ResourceCustody.Container(STORE); var pocket = new ResourceCustody.Actor(actor); var carried = new SubjectId("custody:courier-carry");
        var port = new ShipmentEndpoint.ProductionPort(HOME, station.station(), ActorContainerItemOrder.StationPort.FUEL, FLOOR);
        var take = new ActorContainerItemOrder(id, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(origin), origin, carried, pocket, Optional.empty(), item, lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(STORE), FLOOR, new ActorItemSlot.Pocket(0), 2, 1);
        var place = new ActorContainerItemOrder(id, actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carried, pocket, ContainerResourceAccounts.id(port.custody()), port.custody(), Optional.empty(), item, lots),
                port.receivingPort(), FLOOR, new ActorItemSlot.Pocket(0), 4, 1);
        var request = new SubjectId("delivery:" + station.station().id().value().replace(':', '-') + "-0-fuel-" + item.replace(':', '-'));
        return new LogisticsJob(admit, station.owner(), request, new LogisticsJob.Materials(new CargoTrip(take, place)),
                LogisticsJob.Phase.TO_SOURCE, FLOOR, Optional.empty(), 1, Optional.empty(), obligation);
    }
    @Test void anotherFuelKindIsRequestedOnlyWhenTheSlotWillDrainForIt() {
        var station = station();
        var purpose = Optional.<DeliveryObligation>empty();
        for (int old : List.of(1, 64 - 1)) {
            var stock = stock(station, old); var spare = new SubjectId("lot:spare-planks");
            var lots = new HashMap<>(stock.resources().lots());
            lots.put(spare, new ResourceLot(spare, HOME, "minecraft:birch_log", 32, "finite-alternative-fuel", List.of()));
            var ledger = new FungibleResourceLedger(lots, stock.resources().claims(), stock.resources().accounts(), stock.resources().bindings());
            var fuel = station.station().custody(ActorContainerItemOrder.StationPort.FUEL);
            long backed = StationSupplyPlanning.heatAtPort(RULES.production(), station, stock, 0);
            long batch = ProductionFuelPolicy.requiredBurnTicks(RULES.workCatalog(), RECIPE, station.machine(), 1, 100, 0, 0);
            // A larger later floor always asks for more heat than the slot holds.
            var asked = StationDeliveryNeeds.read(RULES, station, OwnedStockFixtures.fresh(stock.owner(), ledger, stock.controllers()),
                    List.of(store()), List.of(), FLOOR, 100, 0, backed + 3000, Map.of()).stream()
                    .filter(need -> need.materialDestination().filter(fuel::equals).isPresent()).toList();
            assertEquals(old == 1, batch > backed, "the fixture covers both sides of the current batch");
            assertEquals(batch > backed, !asked.isEmpty(), "a courier refused at the source must not be asked again while the old kind covers the batch");
            // The full slot is asked by nobody, so its courier answers the request of the first case.
            if (!asked.isEmpty()) purpose = asked.getFirst().obligation();
            var sent = List.of(sent(station, "minecraft:birch_log", purpose));
            assertTrue(asked.stream().allMatch(need -> need.acceptsPart(sent.getFirst())), "the courier answers this very request");
            var standing = StationDeliveryNeeds.read(RULES, station, OwnedStockFixtures.fresh(stock.owner(), ledger, stock.controllers()),
                    List.of(store()), List.of(), FLOOR, 100, 0, backed + 3000, Map.of(), asked, sent).stream()
                    .filter(need -> need.materialDestination().filter(fuel::equals).isPresent()).toList();
            assertEquals(asked.isEmpty(), standing.isEmpty(), "a courier on the way does not keep a request its source will refuse");
        }
    }
    @Test void alternativeFuelCanBePreparedBeforeTheOldKindRunsOutButOnlyAnActiveNeedMayWaitForItsSlot() {
        var station = station(); var stock = stock(station, 1); var spare = new SubjectId("lot:spare-planks");
        var lots = new HashMap<>(stock.resources().lots());
        lots.put(spare, new ResourceLot(spare, HOME, "minecraft:birch_log", 32, "finite-alternative-fuel", List.of()));
        var ledger = new FungibleResourceLedger(lots, stock.resources().claims(), stock.resources().accounts(), stock.resources().bindings());
        var alternative = ProductionFuelPolicy.nextDelivery(RULES.production(), RULES.workCatalog(), RECIPE, station.machine(), station.station(), ledger,
                HOME, List.of(store()), 1, 100, 0).orElseThrow();
        assertEquals("minecraft:birch_log", alternative.item()); assertTrue(alternative.quantity() > 0);
        var prior = StationDeliveryNeeds.read(RULES, station, OwnedStockFixtures.fresh(stock.owner(), ledger, stock.controllers()),
                List.of(store()), List.of(), FLOOR, 100, 0);
        var returned = new SubjectId("lot:returned-planks"); var returnedAccount = new SubjectId("custody:returned-planks");
        var replenishedLots = new HashMap<>(ledger.lots());
        replenishedLots.put(returned, new ResourceLot(returned, HOME, "minecraft:oak_planks", 32, "finite-replenished-fuel", List.of()));
        var replenishedAccounts = new HashMap<>(ledger.accounts());
        replenishedAccounts.put(returnedAccount, new CustodyAccount(returnedAccount, new ResourceCustody.Container(STORE), Map.of(returned, 32), Map.of()));
        var replenished = new FungibleResourceLedger(replenishedLots, ledger.claims(), replenishedAccounts, ledger.bindings());
        var continued = StationDeliveryNeeds.read(RULES, station, OwnedStockFixtures.fresh(stock.owner(), replenished, stock.controllers()),
                List.of(store()), List.of(), FLOOR, 100, 0, 0, Map.of(), prior);
        assertEquals(prior, continued, "new compatible fuel does not withdraw the still-available load being prepared");
        replenishedLots.remove(spare);
        replenishedAccounts.remove(ContainerResourceAccounts.id(new ResourceCustody.Container(STORE)));
        var depleted = new FungibleResourceLedger(replenishedLots, ledger.claims(), replenishedAccounts, ledger.bindings());
        var replacement = StationDeliveryNeeds.read(RULES, station, OwnedStockFixtures.fresh(stock.owner(), depleted, stock.controllers()),
                List.of(store()), List.of(), FLOOR, 100, 0, 0, Map.of(), prior);
        assertTrue(replacement.stream().anyMatch(need -> need.payload() instanceof CargoDeliveryNeed.Material material && material.kind().equals("minecraft:oak_planks")),
                "an unavailable former fuel must be replaced by a real source");
        var port = new ShipmentEndpoint.ProductionPort(HOME, station.station(), ActorContainerItemOrder.StationPort.FUEL, FLOOR);
        var actor = new SubjectId("resident:prefetch"); var carried = new ResourceCustody.Actor(actor);
        var place = new ActorContainerItemOrder(new SubjectId("work:prefetch"), actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(new SubjectId("custody:prefetch"), carried, ContainerResourceAccounts.id(port.custody()), port.custody(),
                    Optional.empty(), alternative.item(), Map.of(spare, Math.toIntExact(alternative.quantity()))),
                port.receivingPort(), FLOOR, new ActorItemSlot.Pocket(0), 4, 1);
        var requirement = new StationFuelReceiving.Requirement(StationFuelReceiving.Plan.read(station), ProductionFuelPolicy.requiredBurnTicks(RULES.workCatalog(), RECIPE, station.machine(), 1, 100, 0, 0));
        assertEquals(StationFuelReceiving.Decision.WAIT_FOR_CAPACITY, StationFuelReceiving.decide(station, ledger, place, Optional.of(requirement), RULES.production(), 0));
        assertEquals(StationFuelReceiving.Decision.WAIT_FOR_CAPACITY, StationFuelReceiving.decide(station, ledger, place, Optional.empty(), RULES.production(), 0),
                "a restored active receiver awaits its first requirement publication rather than interpreting missing observation as cancellation");
        var scrap = new StationFuelReceiving.Requirement(requirement.plan(), requirement.requiredHeat(), Long.MAX_VALUE);
        assertEquals(StationFuelReceiving.Decision.WAIT_FOR_CAPACITY, StationFuelReceiving.beforePickup(station, ledger, place, Optional.of(requirement), RULES.production(), 0));
        assertEquals(StationFuelReceiving.Decision.SELECT_STORAGE, StationFuelReceiving.beforePickup(station, ledger, place, Optional.of(scrap), RULES.production(), 0),
                "fuel that cannot begin a batch never leaves the hearth, so nobody waits for it at the store");
        assertEquals(StationFuelReceiving.Decision.WAIT_FOR_CAPACITY, StationFuelReceiving.decide(station, ledger, place, Optional.of(scrap), RULES.production(), 0),
                "a cargo at the hearth completes the batch together with the scrap");
        var accountsAfterTake = new HashMap<>(ledger.accounts());
        var depotAccount = ContainerResourceAccounts.id(new ResourceCustody.Container(STORE));
        var departed = accountsAfterTake.remove(depotAccount); var carry = new SubjectId("custody:all-alternative-fuel");
        accountsAfterTake.put(carry, new CustodyAccount(carry, carried, departed.lotQuantities(), departed.claimQuantities()));
        var afterLastSourceTake = new FungibleResourceLedger(ledger.lots(), ledger.claims(), accountsAfterTake, ledger.bindings());
        assertEquals(StationFuelReceiving.Decision.WAIT_FOR_CAPACITY, StationFuelReceiving.decide(station, afterLastSourceTake, place, Optional.of(requirement), RULES.production(), 0),
                "taking the last warehouse fuel does not withdraw the real producer obligation");
        assertEquals(StationFuelReceiving.Decision.SELECT_STORAGE, StationFuelReceiving.decide(station, ledger, place, Optional.of(new StationFuelReceiving.Requirement(StationFuelReceiving.Plan.read(station), 0)),
            RULES.production(), 0), "withdrawn need retains ordinary fallback");
        var emptyFuel = new HashMap<>(ledger.accounts());
        var fuelAccount = ContainerResourceAccounts.id(port.custody()); var removed = emptyFuel.remove(fuelAccount);
        var withoutOldFuel = new HashMap<>(ledger.lots()); removed.lotQuantities().keySet().forEach(withoutOldFuel::remove);
        assertEquals(StationFuelReceiving.Decision.ORDINARY, StationFuelReceiving.decide(station, new FungibleResourceLedger(withoutOldFuel, ledger.claims(), emptyFuel, ledger.bindings()), place, Optional.of(requirement), RULES.production(), 0),
                "the actual empty port ends waiting rather than retaining an old incompatibility");
        var oldZero = new StationFuelReceiving.Requirement(StationFuelReceiving.Plan.read(station), 0);
        var order = station.supply().orElseThrow();
        var successor = new StationSupplyOrder(station.owner(), station.revision() + 1, order.recipe(), order.batches(), order.materials(), order.maintenance(), new SubjectId("item:new-supplied-order"));
        var nextStation = new ProductionStationOwnerState(station.owner(), HOME, station.station(), station.revision() + 1, station.machine(), Optional.empty(), Optional.empty(),
                Long.MAX_VALUE, Optional.of(successor));
        assertEquals(StationFuelReceiving.Decision.WAIT_FOR_CAPACITY, StationFuelReceiving.decide(nextStation, ledger, place, Optional.of(oldZero), RULES.production(), 0),
                "a completed predecessor's zero is unknown for the new supplied order, not its cancellation");
        assertEquals(StationFuelReceiving.Decision.SELECT_STORAGE, StationFuelReceiving.decide(nextStation, ledger, place,
                Optional.of(new StationFuelReceiving.Requirement(StationFuelReceiving.Plan.read(nextStation), 0)), RULES.production(), 0),
                "only the new order's own zero withdraws its capacity wait");
        var waitingForMaterialAccounts = new HashMap<>(ledger.accounts());
        var materialInput = waitingForMaterialAccounts.remove(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT)));
        var waitingForMaterialLots = new HashMap<>(ledger.lots());
        materialInput.lotQuantities().keySet().forEach(waitingForMaterialLots::remove);
        var waitingForMaterial = new FungibleResourceLedger(waitingForMaterialLots, ledger.claims(), waitingForMaterialAccounts, ledger.bindings());
        assertEquals(StationFuelReceiving.Decision.SELECT_STORAGE,
                StationFuelReceiving.decide(nextStation, waitingForMaterial, place, Optional.empty(), RULES.production(), 0),
                "a courier with incompatible fuel cannot occupy the slot needed to bring the missing material");
        var noWork = new ProductionStationOwnerState(station.owner(), HOME, station.station(), station.revision(), station.machine(), Optional.empty(), Optional.empty(), Long.MAX_VALUE);
        assertEquals(StationFuelReceiving.Decision.SELECT_STORAGE, StationFuelReceiving.decide(noWork, ledger, place, Optional.of(requirement), RULES.production(), 0), "absent manufacture cannot promise eventual consumption");
    }
    @Test void suppliedStationAddsAWorkerWhileAnotherAppointmentIsStillActive() {
        var station = station(); var stock = stock(station, 1);
        var worker = HumanPopulation.initialProfile(BOOT, BOOT.settlements().getFirst().residents().getFirst(), 0);
        assertTrue(StationSupplyPlanning.ready(RULES, station, stock, List.of(), 1000, 0));
        assertEquals(2, StationSupplyPlanning.workerTarget(RULES, List.of(station), stock, List.of(), List.of(worker), Set.of(new SubjectId("station:spinning")), 1, 0),
                "one occupied textile station must not suppress a second worker for a supplied bakery");
        assertEquals(1, StationSupplyPlanning.workerTarget(RULES, List.of(), stock, List.of(), List.of(worker), Set.of(new SubjectId("station:spinning")), 1, 0));
        assertEquals(1, StationSupplyPlanning.workerTarget(RULES, List.of(station), stock, List.of(), List.of(worker), Set.of(station.station().id()), 1, 0),
                "a master approaching the supplied station already occupies that appointment");
        int limit = RULES.labour().entries().get(ResidentWorkKind.PRODUCTION).targetWorkers();
        assertEquals(limit + 1, StationSupplyPlanning.workerTarget(RULES, List.of(station, station), stock, List.of(), List.of(worker), Set.of(), limit, 0),
                "an independently ordered station adds demand beyond the old industry target, counted once");
        assertEquals(limit + 1, StationSupplyPlanning.workerTarget(RULES, List.of(), stock, List.of(), List.of(worker), Set.of(), limit + 1, 0),
                "reassessment retains admitted workers even when new station demand disappears");
        var available = BOOT.settlements().getFirst().residents().stream().limit(limit + 2)
                .map(person -> HumanPopulation.initialProfile(BOOT, person, 0))
                .map(person -> new SettlementStaffingPolicy.Worker(person, true, true, true, false)).toList();
        var demand = new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY,
                limit + 1, limit + 1, 1, Set.of());
        assertEquals(limit + 1, SettlementStaffingPolicy.allocate(HOME, ResidentWorkPermissions.none(), available, List.of(demand))
                .workers(ResidentWorkKind.PRODUCTION).size(), "actual available people can staff the independent station demand");
        assertEquals(1, SettlementStaffingPolicy.allocate(HOME, ResidentWorkPermissions.none(), available.subList(0, 1), List.of(demand))
                .workers(ResidentWorkKind.PRODUCTION).size(), "removing the policy ceiling cannot manufacture extra workers");
    }
    @Test void fuelPreparationSurvivesStartingTheSameSuppliedMachine() {
        var station = station(); var stock = stock(station, 1);
        var before = StationDeliveryNeeds.read(RULES, station, stock, List.of(store()), List.of(), FLOOR, 100, 0);
        var actor = owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, new SubjectId("resident:forge"));
        var house = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
        var acquire = new ResidentAuthorityChange.Acquire(actor, new OwnerOperationId(house, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRODUCTION,
                        new SubjectId("work:forge"), io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = ResidentAuthorityState.vacant(actor, Map.of(house, Set.of(acquire.activity().kind()))).opened(acquire).completed().current().orElseThrow();
        var operation = StationSupplyPlanning.bind(RULES, station, stock, grant.execution().activityOwnerId());
        station = station.started(operation, grant, 0).apply(station);
        var after = StationDeliveryNeeds.read(RULES, station, stock, List.of(store()), List.of(), FLOOR, 100, 0);
        assertEquals(before.stream().map(value -> List.of(value.requester(), value.id(), value.route(), value.payload(), value.priority(),
                        value.timing().map(CargoDeliveryNeed.Timing::milestones))).toList(),
                after.stream().map(value -> List.of(value.requester(), value.id(), value.route(), value.payload(), value.priority(),
                        value.timing().map(CargoDeliveryNeed.Timing::milestones))).toList(),
                "starting manufacture keeps the physical delivery and milestones; its timing basis may advance from first to next phase");
    }
    @Test void aSlowAvailableMasterCreatesTheExtraFuelRequestBeforeAppointment() {
        var initial = HumanPopulation.initialProfile(BOOT, BOOT.settlements().getFirst().residents().getFirst(), 0);
        var slow = initial.withCharacteristics(initial.characteristics().withWorkModifiers(ResidentWorkModifiers.initial().with(
                new ResidentWorkModifiers.Modifier(new SubjectId("modifier:slow"), HumanCapability.INDUSTRY, 100))));
        int speed = StationSupplyPlanning.provisioningSpeed(RULES, RECIPE, List.of(slow)); assertTrue(speed < 1000);
        var station = station(); var stock = stock(station, 1);
        assertTrue(StationSupplyPlanning.ready(RULES, station, stock, List.of(), 1000, 0));
        assertFalse(StationSupplyPlanning.ready(RULES, station, stock, List.of(), speed, 0), "one fuel unit cannot finish a batch at this speed");
        var needs = StationDeliveryNeeds.read(RULES, station, stock, List.of(store()), List.of(), FLOOR, speed, 0);
        var fuel = needs.stream().filter(value -> value.route() instanceof CargoDeliveryNeed.Supply supply && supply.receiving() instanceof ShipmentEndpoint.ProductionPort port
                && port.port() == ActorContainerItemOrder.StationPort.FUEL).findFirst().orElseThrow();
        int extra = ((CargoDeliveryNeed.Material) fuel.payload()).quantity(); assertTrue(extra > 0);
        assertTrue(StationSupplyPlanning.ready(RULES, station, stock(station, 1 + extra), List.of(), speed, 0));
        assertTrue(station.worker().isEmpty(), "supplying a slow master must not reserve that resident as a waiting worker");
    }
    @Test void supplyOrderSurvivesCurrentCheckpointButCannotOverlapAnotherOrReadOldSchema() {
        var station = station(); assertEquals(station, ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(station)));
        assertThrows(IllegalArgumentException.class, () -> station.prepared(station.supply().orElseThrow()));
        var old = ProductionStationOwnerCodec.snapshot(station); old[0] = 2;
        assertThrows(IllegalArgumentException.class, () -> ProductionStationOwnerCodec.snapshot(old));
        var forged = new StationSupplyOrder(owner(CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:foreign")), 1, RECIPE.id(), 1,
                station.supply().orElseThrow().materials(), Optional.empty(), new SubjectId("item:foreign"));
        assertThrows(IllegalArgumentException.class, () -> forged.require(RULES.production(), station.station()));
    }
}
