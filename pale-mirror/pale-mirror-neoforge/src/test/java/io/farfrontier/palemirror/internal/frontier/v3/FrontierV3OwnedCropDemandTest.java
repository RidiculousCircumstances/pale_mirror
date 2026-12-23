package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.FieldWorkRules;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OwnedCropDemandTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:independent-crop-demand"), 140, RULES);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind) { return new CanonicalOwnerId(BOOT.worldId(), kind, HOME); }
    private static final ResidentProfile PERSON = HumanPopulation.initialProfile(BOOT, BOOT.settlements().getFirst().residents().getFirst(), 0);
    private static final SettlementActivityState HOUSE = SettlementActivityState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY), List.of(PERSON.id()), RULES.residentLife());
    @Test void currentMealGrantsExcludeTwoRetainedWorkersFromSourceCapacityUntilRelease() {
        var residents = BOOT.settlements().getFirst().residents().stream().limit(3)
                .map(resident -> HumanPopulation.initialProfile(BOOT, resident, 0)).toList();
        var household = SettlementActivityState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY), residents.stream().map(ResidentProfile::id).toList(), RULES.residentLife());
        var grants = new HashMap<SubjectId, ResidentAuthorityState>();
        for (var person : residents.subList(0, 2)) {
            var authority = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person.id());
            var request = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(household.owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0,
                    Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("claim:meal-" + person.id().value().replace(':','-')),
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            grants.put(person.id(), ResidentAuthorityState.vacant(authority, Map.of(household.owner(), Set.of(ActorActivityKind.MEAL)))
                    .withInitialProfile(person).opened(request).completed());
        }
        var blocked = FrontierV3OwnedManufacturing.mealObligations(household, grants);
        assertEquals(Set.of(residents.get(0).id(), residents.get(1).id()), blocked, "authority publications expose an obligation before household projection catches up");
        var base = input(0, 1);
        var facts = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, base.stock(), base.stores(), base.equipment(), household, base.stations(), residents,
                base.clinical(), base.economy(), base.security(), base.field(), base.forest(), base.mining(), 1, Map.of(), base.surveys(), base.shipment(),
                base.mineralOpportunities(), base.window(), Map.of(), List.of(), List.of(), Map.of(), blocked);
        assertEquals(List.of(residents.get(2)), facts.productiveWorkers());
        assertEquals(3, facts.living().size(), "demand still covers all three residents");
        assertEquals("meal", facts.sourceWorkerBasis().get(residents.get(0).id()));
        var released = grants.get(residents.getFirst().id()); var grant = released.current().orElseThrow();
        var release = new ResidentAuthorityChange.Release(released.owner(), new OwnerOperationId(household.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE, 2),
                grant.execution().generation(), grant.execution());
        grants.put(residents.getFirst().id(), released.opened(release)
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, household.owner()))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL,
                        new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, residents.getFirst().id()))).completed());
        assertEquals(Set.of(residents.get(1).id()), FrontierV3OwnedManufacturing.mealObligations(household, grants));
    }
    @Test void economicReceiptWaitsForItsExactStockAllocationThenResumes() {
        var base = input(0, 1);
        var economy = SettlementEconomyState.fresh(base.economy().owner(), ResidentWorkPermissions.none());
        var stock = base.stock();
        assertTrue(FrontierV3OwnedProductionAllocation.allocationPublished(economy, stock));
        var plan = new SettlementProductionPlan(economy.owner(), 1, Set.of(), Set.of(), List.of(), Map.of(),
                List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        var pending = new SettlementEconomyEvent.ProductionPlanned(0, plan).apply(economy);
        var accepted = new SettlementEconomyEvent.ProductionAdmitted(1).apply(pending);
        assertFalse(FrontierV3OwnedProductionAllocation.allocationPublished(accepted, stock),
                "a reconciled economy receipt can arrive before its stock publication");
        var allocated = stock.apply(new ResourceAllocationChanged(stock.owner(),
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        assertFalse(FrontierV3OwnedProductionAllocation.allocationPublished(pending, allocated));
        assertTrue(FrontierV3OwnedProductionAllocation.allocationPublished(accepted, allocated),
                "the ordinary publication makes the retained preparation eligible again");
        var successor = new SettlementProductionPlan(economy.owner(), 2, Set.of(), Set.of(), List.of(), Map.of(),
                List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        var ahead = allocated.apply(new ResourceAllocationChanged(stock.owner(),
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 2), successor));
        assertFalse(FrontierV3OwnedProductionAllocation.allocationPublished(accepted, ahead),
                "a stock publication ahead of the economic receipt also needs reconciliation");
    }
    @Test void partialMiningRequestKeepsItsWholeUnfinishedVisitWithoutExceedingTheSelectedQuota() {
        var site = new SubjectId("site:whole-contact");
        var first = new MiningProductionWitness.Key(site, 1);
        var second = new MiningProductionWitness.Key(site, 2);
        var material = RULES.extraction().source();
        var output = material.coldOutput().getFirst();
        var tool = new SubjectId("item:whole-contact-pick");
        var cut = new MiningProductionWitness.Cut(1, material, tool, 1000, 100, 100, Optional.empty());
        var limits = List.of(new FiniteProductionCapacity.Limit(2, 2));
        var witness = new MiningProductionWitness(owner(CanonicalOwnerId.Kind.EXTRACTION), "test:whole-contact",
                output.itemKind(), output.quantity(), 0, Map.of(PERSON.id().value(), 24000L),
                Map.of(first, cut, second, cut),
                List.of(new MiningProductionWitness.Target(first, List.of(first)),
                        new MiningProductionWitness.Target(second, List.of(second))),
                List.of(new SupplyPlanner.OutputRelease(300, 2)), new FiniteProductionCapacity(Map.of(tool.value(), 2L), limits),
                Optional.empty());
        var selected = SourceProductionRequest.selected(witness, 1);
        long physicalRemaining = witness.prefix(selected.quantity()).size();
        assertEquals(2, physicalRemaining);
        assertTrue(FrontierV3OwnedProductionAllocation.omitsUnfinishedSource(selected, physicalRemaining, List.of()));
        assertFalse(FrontierV3OwnedProductionAllocation.omitsUnfinishedSource(selected, physicalRemaining, List.of(selected)));
        assertFalse(FrontierV3OwnedProductionAllocation.omitsUnfinishedSource(selected, 0, List.of()));
    }

    @Test void recoveredAdmittedCropWaitCannotBeReplacedByAnUncomparedUrgentToolPrefix() {
        var base = input(0, 1); var producer = owner(CanonicalOwnerId.Kind.CULTIVATION);
        var site = new SubjectId("site:recovered-wheat"); var cell = new ResourceFieldLayout.CellId(1);
        var at = new SurfaceAnchor(BOOT.settlements().getFirst().anchor());
        var layout = new ResourceFieldLayout(1, 2, List.of(new ResourceFieldLayout.Cell(cell, at.support().offset(0, 1, 0), at, at)), List.of());
        var declaration = new ResourceSiteDeclaration(site, HOME, new SubjectId("structure:recovered-farm"), ResourceSiteKind.WHEAT_FIELD,
                new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(cell, ResourceFieldCycle.Soil.DIRT)));
        var cycle = ResourceFieldCycle.restore(site, layout, 1, Map.of(cell,
                new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false)));
        var fields = new ResourceSiteState(Map.of(), Map.of(), Map.of()).declare(declaration, cycle);
        cycle = cycle.tilled(cell).planted(cell).advanceGrowth(cell);
        fields = fields.replace(fields.site(site), cycle);
        var operation = new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Operation(
                io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION, site);
        var grant = new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Grant(new SubjectId("land:recovered-field"), operation.kind(), HOME, 1);
        var image = CultivationSurface.empty(cycle).captured(cycle, ResourceFieldPhysicalSurface.chunkOf(layout.cells().getFirst()),
                Map.of(cell, ResourceFieldPhysicalSurface.Condition.of(cycle.cell(cell))));
        var field = new CultivationOwnerState(producer, 1, 1, fields, Map.of(operation, Set.of(grant)), Optional.empty(), 0, 0, Map.of(), Map.of(site, image), 0, Map.of(), Map.of());
        field = io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec.snapshot(field));
        var toolId = new SubjectId("item:recovered-hoe");
        var item = new ExactItemStack(toolId, HOME, "minecraft:stone_hoe", 1, new InventoryCustody.Actor(PERSON.id()), new ItemCondition(131, 0));
        var tool = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, toolId), item, Map.of(producer, Set.of(ActorActivityKind.FIELD_HARVEST)));
        var limits = List.of(new FiniteProductionCapacity.Limit(3, 3));
        var witness = new CultivationProductionWitness(producer, ResourceSiteKind.WHEAT_FIELD, 0, 0, 0, Map.of(site, 1L), 1000,
                Map.of(PERSON.id().value(), 48000L), List.of(new SupplyPlanner.OutputRelease(100, 3)), limits,
                new FiniteProductionCapacity(Map.of(toolId.value(), 100L), limits), limits, List.of());
        var request = SourceProductionRequest.selected(witness, 3);
        var plan = new SettlementProductionPlan(base.economy().owner(), 1, Set.of(), Set.of(witness.item()), List.of(), Map.of(witness.item(), 3L),
                List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(witness.item(), 3L), List.of(), List.of(), List.of(), List.of(request));
        var stock = base.stock().apply(new ResourceAllocationChanged(base.stock().owner(), new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        stock = io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec.snapshot(stock));
        var economy = new SettlementEconomyState(plan.owner(), 1, ResidentWorkPermissions.none(), 0, 0, Optional.empty(), Optional.empty(), Optional.of(plan), 1);
        var pursuit = CultivationProductionRequests.reviewPursuit(request, field, stock, RULES, 1, false).orElseThrow();
        var recovered = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, List.of(), List.of(tool), HOUSE, List.of(), List.of(PERSON),
                base.clinical(), economy, base.security(), Optional.of(field), Optional.empty(), Optional.empty(), 1, Map.of(), Map.of(),
                base.shipment(), List.of(), base.window(), Map.of(), List.of(pursuit));
        var urgent = FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.URGENT;
        assertTrue(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(urgent, recovered),
                "no transient Java choice/allowance survived recovery, but the admitted producer wait did");
        assertEquals(3, recovered.canonicalRemainder().orElseThrow().sources().get(request.use()).batches(),
                "compatible comparison must carry the same unfinished admitted harvest");
        assertTrue(CultivationProductionRequests.admission(stock, field, site, PERSON, item, RULES, List.of(tool)).use().isPresent());
        assertFalse(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.COMPLETE, recovered),
                "normal economic comparison can still replace the canonical programme");
        var lost = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, List.of(), List.of(), HOUSE, List.of(), List.of(PERSON),
                base.clinical(), economy, base.security(), Optional.of(field), Optional.empty(), Optional.empty(), 1, Map.of(), Map.of(),
                base.shipment(), List.of(), base.window(), Map.of(), List.of(pursuit));
        assertTrue(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(urgent, lost), "an absent tool publication is UNKNOWN, not confirmed loss");
        var brokenItem = new ExactItemStack(toolId, HOME, item.itemKind(), 1, item.custody(), new ItemCondition(131, 131));
        var broken = ExactEquipmentState.fresh(tool.owner(), brokenItem, tool.permittedUses());
        var impaired = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, List.of(), List.of(broken), HOUSE, List.of(), List.of(PERSON),
                base.clinical(), economy, base.security(), Optional.of(field), Optional.empty(), Optional.empty(), 1, Map.of(), Map.of(),
                base.shipment(), List.of(), base.window(), Map.of(), List.of(pursuit));
        assertFalse(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(urgent, impaired), "actual lost harvest wear permits urgent repair/replanning");
        assertEquals(3, impaired.canonicalRemainder().orElseThrow().sources().get(request.use()).batches(),
                "lost backing permits replacement without pretending that the harvest was fulfilled");
        var ripe = cycle;
        while (ripe.cell(cell).crop() != ResourceFieldCycle.Crop.MATURE) ripe = ripe.advanceGrowth(cell);
        var mature = new CultivationOwnerState(field.owner(), 2, field.landRevision(), fields.replace(fields.site(site), ripe), field.grants(), Optional.empty(), 0, 0,
                Map.of(), field.surfaces(), field.plantTick(), Map.of(), Map.of());
        var queued = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, List.of(), List.of(tool), HOUSE, List.of(), List.of(PERSON),
                base.clinical(), economy, base.security(), Optional.of(mature), Optional.empty(), Optional.empty(), 1, Map.of(), Map.of(),
                base.shipment(), List.of(), base.window(), Map.of(), List.of());
        assertTrue(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(urgent, queued),
                "recovery before the first producer review cannot erase a real mature crop's admitted source");
        assertTrue(CultivationProductionRequests.admission(stock, mature, site, PERSON, item, RULES, List.of(tool)).use().isPresent());
        var unpublished = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, List.of(), List.of(tool), HOUSE, List.of(), List.of(PERSON),
                base.clinical(), economy, base.security(), Optional.empty(), Optional.empty(), Optional.empty(), 1, Map.of(), Map.of(),
                base.shipment(), List.of(), base.window(), Map.of(), List.of());
        assertTrue(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(urgent, unpublished), "an absent producer image is UNKNOWN, not remaining zero");
        assertTrue(unpublished.canonicalRemainder().isEmpty(), "unknown progress protects urgent work but cannot certify compatible coverage");
        var finished = new CultivationOwnerState(field.owner(), 2, field.landRevision(), field.fields(), field.grants(), Optional.empty(), 0, 0, Map.of(), field.surfaces(),
                field.plantTick(), Map.of(ResourceSiteKind.WHEAT_FIELD, 3L), Map.of(ResourceSiteKind.WHEAT_FIELD, 1L));
        var exhausted = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, List.of(), List.of(tool), HOUSE, List.of(), List.of(PERSON),
                base.clinical(), economy, base.security(), Optional.of(finished), Optional.empty(), Optional.empty(), 1, Map.of(), Map.of(),
                base.shipment(), List.of(), base.window(), Map.of(), List.of(pursuit));
        assertFalse(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(urgent, exhausted), "a late old pursuit cannot revive fulfilled source allowance");
        assertTrue(exhausted.canonicalRemainder().orElseThrow().sources().isEmpty(), "known completion releases the source obligation");
        var renewal = FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.LOCAL_RENEWAL;
        var omitted = new SettlementProductionPlan(plan.owner(), 2, Set.of(), Set.of(), List.of(), Map.of(),
                List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        assertTrue(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, queued, omitted),
                "an unfinished and physically backed source remains admitted until the local comparison completes");
        assertFalse(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, queued, plan),
                "a prefix carrying the compatible source can publish");
        assertTrue(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, lost, omitted),
                "missing equipment facts do not prove loss of source backing");
        assertTrue(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, unpublished, omitted),
                "an absent producer publication does not prove completion");
        assertFalse(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, impaired, omitted),
                "confirmed backing loss permits local repair and replacement");
        int reserve = RULES.tools().require(item.itemKind()).maintenanceReserve();
        int oneHarvest = witness.crop().crop().harvestTool().wear();
        var partialItem = new ExactItemStack(toolId, HOME, item.itemKind(), 1, item.custody(), new ItemCondition(131, 131-reserve-oneHarvest));
        var partialTool = ExactEquipmentState.fresh(tool.owner(), partialItem, tool.permittedUses());
        var partiallyBacked = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, List.of(), List.of(partialTool), HOUSE, List.of(), List.of(PERSON),
                base.clinical(), economy, base.security(), Optional.of(field), Optional.empty(), Optional.empty(), 1, Map.of(), Map.of(),
                base.shipment(), List.of(), base.window(), Map.of(), List.of(pursuit));
        assertEquals(Optional.of(CultivationProductionRequests.SupportChange.TOOL_CAPACITY_LOST),
                CultivationProductionRequests.supportChange(field, stock, RULES, List.of(partialTool)));
        assertTrue(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, partiallyBacked, omitted),
                "a partially backed crop request still has usable wear; a local prefix cannot discard all of it");
        // The broken hoe proves loss of this crop request only. The independent
        // timber request has not yet published its producer state; its exact
        // tool still exists. A local prefix may repair crop work but may not
        // erase the timber obligation on the strength of the lost hoe.
        var timberOwner = owner(CanonicalOwnerId.Kind.FORESTRY);
        var axeId = new SubjectId("item:recovered-axe");
        var axeItem = new ExactItemStack(axeId, HOME, "minecraft:wooden_axe", 1, new InventoryCustody.Actor(PERSON.id()), new ItemCondition(59, 0));
        var axe = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, axeId), axeItem,
                Map.of(timberOwner, Set.of(ActorActivityKind.FORESTRY)));
        var tree = new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeReference(
                new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId(new UUID(0, 1)), 1,
                new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestRegion(0, 0));
        var timber = SourceProductionRequest.selected(new TimberProductionWitness(timberOwner, "source:independent-timber", "minecraft:oak_log",
                0, PERSON.id(), axeId, "minecraft:oak_log", 1000, List.of(new TimberProductionWitness.Visit(tree, 0, 3, 20, 20))), 3);
        var mixedPlan = new SettlementProductionPlan(plan.owner(), 1, Set.of(), Set.of(witness.item(), timber.witness().item()),
                List.of(), Map.of(witness.item(), 3L, timber.witness().item(), 3L), List.of(), new SupplyPlanner.Plan(Map.of()),
                Map.of(witness.item(), 3L, timber.witness().item(), 3L), List.of(), List.of(), List.of(), List.of(request, timber));
        var mixedStock = base.stock().apply(new ResourceAllocationChanged(base.stock().owner(),
                new OwnerOperationId(mixedPlan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), mixedPlan));
        var mixedEconomy = new SettlementEconomyState(plan.owner(), 1, ResidentWorkPermissions.none(), 0, 0, Optional.empty(), Optional.empty(), Optional.of(mixedPlan), 1);
        var mixed = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, mixedStock, List.of(), List.of(broken, axe), HOUSE, List.of(), List.of(PERSON),
                base.clinical(), mixedEconomy, base.security(), Optional.of(field), Optional.empty(), Optional.empty(), 1, Map.of(), Map.of(),
                base.shipment(), List.of(), base.window(), Map.of(), List.of(pursuit));
        var keepsTimber = new SettlementProductionPlan(plan.owner(), 2, Set.of(), Set.of(timber.witness().item()), List.of(), Map.of(timber.witness().item(), 3L),
                List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(timber.witness().item(), 3L), List.of(), List.of(), List.of(), List.of(timber));
        assertTrue(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, mixed, omitted),
                "a lost crop request cannot authorize removal of independent unknown timber work");
        assertTrue(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(urgent, mixed),
                "the urgent prefix has not compared the independent timber obligation");
        assertFalse(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, mixed, keepsTimber),
                "local repair may replace only the request with proven lost backing");
        var unknownAxe = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, mixedStock, List.of(), List.of(broken), HOUSE, List.of(), List.of(PERSON),
                base.clinical(), mixedEconomy, base.security(), Optional.of(field), Optional.empty(), Optional.empty(), 1, Map.of(), Map.of(),
                base.shipment(), List.of(), base.window(), Map.of(), List.of(pursuit));
        assertFalse(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, unknownAxe, keepsTimber),
                "missing facts for an independent producer do not obscure the proven crop tool loss");
        assertFalse(FrontierV3OwnedProductionAllocation.deferReplacement(renewal, exhausted, omitted),
                "completed output is not protected as unfinished source work");
        assertFalse(FrontierV3OwnedProductionAllocation.deferReplacement(
                FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.COMPLETE, queued, omitted),
                "a terminal decision may replace the earlier source");
        var readyBakery = bakery(12, 4, 0, 2); var fresh = readyBakery.stock();
        // The earlier recovery fixture deliberately has a future three-unit
        // promise. Here there is one physically ripe cell, hence one real unit.
        var livePlan = new SettlementProductionPlan(plan.owner(), 1, Set.of(), Set.of(witness.item()), List.of(), Map.of(witness.item(), 1L),
                List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(witness.item(), 1L), List.of(), List.of(), List.of(), List.of(SourceProductionRequest.selected(witness, 1)));
        var stocked = fresh.apply(new ResourceAllocationChanged(fresh.owner(),
                new OwnerOperationId(livePlan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), livePlan));
        var liveEconomy = new SettlementEconomyState(livePlan.owner(), 1, ResidentWorkPermissions.none(), 0, 0,
                Optional.empty(), Optional.empty(), Optional.of(livePlan), 1);
        var ripeSurface = CultivationSurface.empty(ripe).captured(ripe, ResourceFieldPhysicalSurface.chunkOf(layout.cells().getFirst()),
                Map.of(cell, ResourceFieldPhysicalSurface.Condition.of(ripe.cell(cell))));
        var observedMature = new CultivationOwnerState(mature.owner(), 3, mature.landRevision(), mature.fields(), mature.grants(), Optional.empty(),
                0, 0, Map.of(), Map.of(site, ripeSurface), mature.plantTick(), Map.of(), Map.of());
        var combined = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stocked, readyBakery.stores(), List.of(tool), readyBakery.activities(),
                readyBakery.stations(), readyBakery.living(), readyBakery.clinical(), liveEconomy, readyBakery.security(), Optional.of(observedMature),
                Optional.empty(), Optional.empty(), 1, Map.of());
        var pricing = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var local = new FrontierV3OwnedManufacturing.Market(1, 0, List.of(), List.of(), List.of(), 0,
                pricing.switchingSavingsPermille(), pricing.labourValuePerTick(), List.of(), Map.of());
        var published = new java.util.concurrent.atomic.AtomicReference<FrontierV3OwnedManufacturing.Market.DomesticPrefix>();
        var preparation = new ProductionPlanningContinuation(FrontierV3OwnedManufacturing.Market.DomesticPrefix.class,
                value -> published.compareAndSet(null, value));
        Optional<OwnedProductionDemand.Result> finishedCalculation = Optional.empty();
        for (int visit = 0; visit < 512 && published.get() == null && finishedCalculation.isEmpty(); visit++)
            finishedCalculation = preparation.advance(() -> local.calculate(combined, OwnedProductionDemand.Purpose.DOMESTIC));
        var compatible = Objects.requireNonNull(published.get());
        assertEquals(FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.COMPATIBLE, compatible.checkpoint());
        var execution = local.projectExecution(combined, compatible.demand());
        var nextPlan = SettlementProductionPlanning.choose(RULES, liveEconomy, stocked, combined.stores(), combined.equipment(), combined.living(),
                combined.activities(), combined.stations(), List.of(), execution, combined.tick());
        assertTrue(nextPlan.steps().stream().flatMap(step -> step.preparation().stream()).anyMatch(order ->
                order.recipe().equals(BakeryRecipes.BREAD)), "a new bakery batch can be admitted before broad refinement");
        assertTrue(nextPlan.sourceRequests().stream().anyMatch(value -> value.witness() instanceof CultivationProductionWitness && value.quantity() >= 1),
                "admitting current bread cannot erase the unfinished crop tranche");
        var admittedNext = stocked.apply(new ResourceAllocationChanged(stocked.owner(),
                new OwnerOperationId(nextPlan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, nextPlan.sequence()), nextPlan));
        assertEquals(Optional.of(nextPlan), admittedNext.allocations().plan());
    }
    @Test void changedSourceCanRenewWithoutANewStationOrderButCaptureClockAloneCannot() {
        var source = new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeReference(
                new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId(new UUID(0, 1)), 1,
                new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestRegion(0, 0));
        var worker = HumanPopulation.initialProfile(BOOT, BOOT.settlements().getFirst().residents().getFirst(), 0).id();
        var tool = new SubjectId("item:source-axe");
        var first = new TimberProductionWitness(owner(CanonicalOwnerId.Kind.FORESTRY), "source:timber", "minecraft:oak_log", 0, worker, tool, "minecraft:oak_log", 1000,
                List.of(new TimberProductionWitness.Visit(source, 0, 3, 20, 20)));
        var clock = new TimberProductionWitness(first.producer(), first.process(), first.item(), 10, worker, tool, "minecraft:oak_log", 1000,
                List.of(new TimberProductionWitness.Visit(source, 0, 3, 20, 30)));
        var replacement = new TimberProductionWitness(first.producer(), first.process(), first.item(), 10, worker, new SubjectId("item:replacement-axe"), first.workKind(), first.workSpeedPermille(), clock.visits());
        java.util.function.Function<TimberProductionWitness, SettlementProductionPlan> plan = witness -> new SettlementProductionPlan(
                owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY), 1, Set.of(), Set.of(first.item()), List.of(), Map.of(first.item(), 3L),
                List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(first.item(), 3L),
                List.of(), List.of(), List.of(), List.of(SourceProductionRequest.selected(witness, 3)));
        assertNotEquals(plan.apply(first).sourceRequests().getFirst().id(), plan.apply(clock).sourceRequests().getFirst().id());
        assertFalse(FrontierV3OwnedProductionAllocation.addsSupplyWork(plan.apply(clock), Optional.of(plan.apply(first))));
        assertTrue(FrontierV3OwnedProductionAllocation.addsSupplyWork(plan.apply(replacement), Optional.of(plan.apply(first))),
                "a different finite source binding can restore supply without inventing another station order");
    }

    @Test void currentFoodDeficitSurvivesAFullRecipeBufferButReserveOnlyDoesNotPreemptSowing() {
        var origin = SurfaceAnchor.at(0, 63, 0);
        var near = origin.offset(1, 0, 0); var far = origin.offset(8, 0, 0);
        var cells = List.of(new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(1), near.support().offset(0, 1, 0), near, near),
                new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(2), far.support().offset(0, 1, 0), far, far));
        var cycle = ResourceFieldCycle.seeded(new SubjectId("site:dated-food"), new ResourceFieldLayout(1, 3, cells, List.of()), 1);
        for (int stage = 0; stage < 7; stage++) cycle = cycle.advanceGrowthStage();
        cycle = cycle.harvested(cells.getFirst().id());
        var projected = List.of(new FieldWorkRules.Cell(cells.getFirst().id(),
                ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, true, false, false, true),
                new FieldWorkRules.Cell(cells.getLast().id(),
                ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, false, false, false, false));
        var stocked = bakery(30, 2, 0, 25);
        var hungry = at(stocked, RULES.residentLife().dayTicks() * 2L);
        var fed = at(bakery(30, 2, 64, 25), hungry.tick());
        var coverage = new OwnedCropDemand.Dispatch(3, 30, 30, 0, 0, 0, 0);
        try (var rules = new FieldWorkRules()) {
            for (var input : List.of(stocked, hungry, fed)) {
                var advice = FrontierV3OwnedCropDemand.Advice.calculate(input);
                var immediate = advice.immediateMissing().get(ResourceSiteKind.WHEAT_FIELD);
                assertEquals(input == hungry, immediate > 0, "only the actual net current meal shortage is immediate");
                assertTrue(advice.missing().get(ResourceSiteKind.WHEAT_FIELD) > 0, "reserve deficit remains in each case");
                var demand = FieldWorkRules.Demand.from(
                        advice.missing().get(ResourceSiteKind.WHEAT_FIELD), immediate, 0, 100, coverage);
                rules.update(projected, demand, Set.of());
                var chosen = rules.select(cycle, origin).orElseThrow();
                assertEquals(input == hungry ? ResourceFieldCycle.WorkOutcome.HARVESTED : ResourceFieldCycle.WorkOutcome.PLANTED,
                        cycle.expectedWorkOutcome(chosen.cellId()), "a full small buffer must not cancel a separately calculated residual meal deficit");
                rules.update(projected, demand, Set.of(), false);
                assertEquals(ResourceFieldCycle.WorkOutcome.PLANTED, cycle.expectedWorkOutcome(rules.select(cycle, origin).orElseThrow().cellId()),
                        "waiting for crop production admission cannot block the already admitted seedbed renewal");
            }
        }
    }
    @Test void blockedAcceptedBatchRefreshesItsSupplyWithoutAnotherFreeOvenOrRecipeAllowance() {
        var ready = bakery(3, 1, 0, 2);
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(), List.of(), 0,
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of());
        var calculation = new ProductionPlanningContinuation(); Optional<OwnedProductionDemand.Result> selected = Optional.empty();
        for (int visit = 0; visit < 1024 && selected.isEmpty(); visit++) selected = calculation.advance(() -> market.calculateLocalRenewal(ready));
        var decision = selected.orElseThrow();
        var first = SettlementProductionPlanning.choose(RULES, ready.economy(), ready.stock(), ready.stores(), ready.equipment(),
                ready.living(), ready.activities(), ready.stations(), List.of(), decision, 0);
        var order = first.steps().stream().flatMap(step -> step.preparation().stream()).findFirst().orElseThrow();
        var oven = ready.stations().getFirst().prepared(order).apply(ready.stations().getFirst());
        var depleted = bakery(3, 0, 0, 2);
        var source = depleted.stock().resources().accounts().values().iterator().next();
        var grain = source.lotQuantities().keySet().iterator().next();
        var port = oven.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var ledger = depleted.stock().resources().transferToNewAccount(source.id(),
                new CustodyAccount(ContainerResourceAccounts.id(port), port, Map.of(grain, 3), Map.of()));
        var stock = OwnedStockFixtures.fresh(depleted.stock().owner(), ledger, depleted.stock().controllers());
        var blocked = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, ready.stores(), ready.equipment(), ready.activities(),
                List.of(oven), ready.living(), ready.clinical(), ready.economy(), ready.security(), ready.field(), ready.forest(), ready.mining(), 0, Map.of());
        assertFalse(oven.canPrepare(), "the original order still owns the only oven");
        assertTrue(FrontierV3OwnedProductionAllocation.needsLocalRenewal(blocked, decision,
                Map.of("pale_mirror:bread", 10L), false,
                HouseholdFoodDemand.calculate(RULES, blocked.living(), blocked.activities(), stock, 0), Map.of()),
                "missing inputs of accepted work can require a new source choice before its recipe allowance runs out");
        var execution = market.projectExecution(blocked, decision, Map.of());
        var replenishment = SettlementProductionPlanning.choose(RULES, blocked.economy(), stock, blocked.stores(), blocked.equipment(),
                blocked.living(), blocked.activities(), blocked.stations(), List.of(), execution, 0);
        assertTrue(replenishment.shortfalls().getOrDefault("minecraft:coal", 0L) > 0,
                "completion must expose the old batch's missing fuel to the resource owner");
        var programme = ProductionExecutionProgramme.open(blocked.economy().owner(), 1, 100_000, decision);
        var continued = programme.admit(replenishment, ProductionExecutionProgramme.existing(blocked.economy(), blocked.stations())).orElseThrow();
        assertTrue(continued.charges().isEmpty(), "no second recipe order is needed to request this fuel");
        assertEquals(programme.remaining(), continued.remaining());
        assertFalse(first.sameDecision(replenishment), "current supply can change without another station order");
        assertFalse(first.sameSupplyDecision(replenishment));
        var clockOnlySteps = first.steps().stream().map(step -> new SettlementProductionPlan.Step(step.id(), step.producer(), step.recipe(),
                step.phase(), step.input(), step.fuelPort(), step.materials(), step.preparation(), step.fuels(), step.preferredFuel(),
                step.heat() + 1, step.currentHeat() + 1, step.dependencies())).toList();
        var clockOnly = new SettlementProductionPlan(first.owner(), first.sequence() + 1, first.stores(), first.managedItems(), clockOnlySteps,
                first.shortfalls(), first.chain(), first.supply(), first.targets(), first.allocations(), first.consumptions(), first.minimumUrgent(), first.sourceRequests(), first.materialProgramme());
        assertFalse(first.sameDecision(clockOnly));
        assertTrue(first.sameSupplyDecision(clockOnly), "burn-time drift alone must not republish the resource plan after unrelated stock changes");
        assertTrue(FrontierV3OwnedProductionAllocation.addsSupplyWork(replenishment, Optional.empty()),
                "a previously unpublished finite fuel requirement can enable upstream supply work");
        assertFalse(FrontierV3OwnedProductionAllocation.addsSupplyWork(replenishment, Optional.of(first)),
                "the original plan already requested this fuel; reducing its allocation is not new local work");
        assertFalse(FrontierV3OwnedProductionAllocation.addsSupplyWork(replenishment, Optional.of(replenishment)),
                "the same supply witness must not repeatedly supersede an unfinished market search");
        assertEquals(3, stock.resources().totalQuantity(HOME, "minecraft:wheat"));
        var supply = ready.stock().resources();
        var depot = supply.accounts().values().iterator().next();
        var fuel = depot.lotQuantities().keySet().stream().filter(id -> supply.lots().get(id).itemKind().equals("minecraft:coal")).findFirst().orElseThrow();
        var full = supply.transferToNewAccount(depot.id(), new CustodyAccount(ContainerResourceAccounts.id(port), port, Map.of(grain, 3), Map.of()));
        var fuelPort = oven.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        full = full.transferToNewAccount(depot.id(), new CustodyAccount(ContainerResourceAccounts.id(fuelPort), fuelPort, Map.of(fuel, 1), Map.of()));
        var backed = new FrontierV3OwnedManufacturing.Input(BOOT, HOME,
                OwnedStockFixtures.fresh(stock.owner(), full, stock.controllers()), ready.stores(), ready.equipment(), ready.activities(),
                List.of(oven), ready.living(), ready.clinical(), ready.economy(), ready.security(), ready.field(), ready.forest(), ready.mining(), 0, Map.of());
        assertFalse(FrontierV3OwnedProductionAllocation.hasUnbackedWork(backed), "an occupied but fully supplied oven is not a renewal trigger");
    }
    @Test void freshLocalOrdersUseTheNewHarvestWithoutWaitingForTradeEnumeration() {
        var first = bakery(3, 4, 0, 4);
        var replenished = bakery(12, 4, 0, 4);
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        Supplier<List<TradeMarketPricing.Offer>> unavailable = () -> { throw new AssertionError("optional prices are still pending"); };
        var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(unavailable),
                List.of(() -> { throw new AssertionError("optional export search is still pending"); }), first.tick(),
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of());
        var initial = new ProductionPlanningContinuation(); Optional<OwnedProductionDemand.Result> before = Optional.empty();
        for (int visit = 0; visit < 1024 && before.isEmpty(); visit++) before = initial.advance(() -> market.calculateLocalRenewal(first));
        var renewal = new ProductionPlanningContinuation(); Optional<OwnedProductionDemand.Result> after = Optional.empty();
        for (int visit = 0; visit < 1024 && after.isEmpty(); visit++) after = renewal.advance(() -> market.calculateLocalRenewal(replenished));
        var decision = after.orElseThrow();
        long prior = ProductionExecutionProgramme.limits(before.orElseThrow()).getOrDefault("pale_mirror:bread", 0L);
        assertTrue(ProductionExecutionProgramme.limits(decision).getOrDefault("pale_mirror:bread", 0L) > prior,
                "fresh wheat must authorize additional finite work rather than replay the captured prefix");
        assertTrue(decision.sourcingSelections().isEmpty());
        assertTrue(decision.definition().orElseThrow().transport().isEmpty());
        assertEquals(12, replenished.stock().resources().totalQuantity(HOME, "minecraft:wheat"), "planning does not spend the new harvest");
        var projected = market.projectExecution(replenished, decision).demand();
        assertTrue(projected.coverage().isEmpty(), "physical projection carries execution facts, not optimizer diagnostics");
        assertTrue(FrontierV3OwnedProductionAllocation.needsLocalRenewal(replenished, projected,
                        Map.of("pale_mirror:bread", 0L), false,
                        HouseholdFoodDemand.calculate(RULES, replenished.living(), replenished.activities(), replenished.stock(), replenished.tick()), Map.of()),
                "exhausted work can renew again after a projected result has lost its diagnostic coverage");
    }
    @Test void unstartedAllowanceMustRenewWhenItsMaterialBackingIsGone() {
        var ready = bakery(12, 4, 0, 4);
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(), List.of(), 0,
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of());
        var calculation = new ProductionPlanningContinuation(); Optional<OwnedProductionDemand.Result> selected = Optional.empty();
        for (int visit = 0; visit < 1024 && selected.isEmpty(); visit++) selected = calculation.advance(() -> market.calculateLocalRenewal(ready));
        var decision = selected.orElseThrow();
        var remaining = ProductionExecutionProgramme.limits(decision);
        assertTrue(remaining.getOrDefault("pale_mirror:bread", 0L) > 0);
        var depleted = bakery(0, 4, 0, 4);
        assertTrue(depleted.stock().allocations().rawRequirements().isEmpty(), "no station order has yet exposed a supply shortfall");
        var execution = market.projectExecution(depleted, decision, remaining);
        var plan = SettlementProductionPlanning.choose(RULES, depleted.economy(), depleted.stock(), depleted.stores(), depleted.equipment(),
                depleted.living(), depleted.activities(), depleted.stations(), List.of(), execution, depleted.tick());
        assertDoesNotThrow(() -> FrontierV3ProductionCaptureComparison.verify(continuationSnapshot(depleted, market), decision,
                remaining, execution, plan, depleted.tick()));
        assertFalse(execution.unbackedProcesses().isEmpty(), () -> "remaining work lost its cause: " + execution.demand().supply());
        assertTrue(FrontierV3OwnedProductionAllocation.needsLocalRenewal(depleted, decision, remaining, false,
                HouseholdFoodDemand.calculate(RULES, depleted.living(), depleted.activities(), depleted.stock(), depleted.tick()), execution.unbackedProcesses()),
                "a positive unexpired allowance cannot hide the need to renew its inputs");
        assertTrue(market.projectExecution(ready, decision, remaining).unbackedProcesses().isEmpty(), "supported work waits for execution, not another forecast");
        assertTrue(market.projectExecution(depleted, decision, Map.of()).unbackedProcesses().isEmpty(), "spent allowance is not a second input request");
        var covered = bakery(0, 4, 64, 4);
        assertTrue(market.projectExecution(covered, decision, remaining).unbackedProcesses().isEmpty(), "a satisfied need must not restart its old chain");
        assertEquals(0, depleted.stock().resources().totalQuantity(HOME, "minecraft:wheat"), "review cannot fabricate backing");
    }
    @Test void localRenewalPreservesAlreadyCommittedRoadFood() {
        var input = bakery(12, 4, 2, 4);
        var lane = ownTrip(input, "minecraft:coal", 8, 2, 100, 1000);
        var use = lane.requirements().consumption().orElseThrow();
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(), List.of(), input.tick(),
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(use), Map.of());
        var continuation = new ProductionPlanningContinuation(); Optional<OwnedProductionDemand.Result> result = Optional.empty();
        for (int visit = 0; visit < 1024 && result.isEmpty(); visit++) result = continuation.advance(() -> market.calculateLocalRenewal(input));
        var decision = result.orElseThrow();
        assertEquals(List.of(use), decision.consumptions());
        assertEquals(2L, decision.definition().orElseThrow().commitments().inputs().get(FoodCatalog.BREAD));
        assertTrue(decision.coverage().orElseThrow().obligationsCovered());
        assertEquals(2, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }
    @Test void independentCapacityCompletesWhileSpeculativeTradePreparationIsUnavailable() {
        var input = bakery(12, 4, 0, 4);
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        Supplier<List<TradeMarketPricing.Offer>> unavailable = () -> {
            throw new AssertionError("local capacity cannot wait for hypothetical trade routes");
        };
        var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(unavailable),
                List.of(), input.tick(), policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of());
        var publications = new ArrayList<ProductionForecast.FoodCapacity>();
        var continuation = new ProductionPlanningContinuation(ProductionForecast.FoodCapacity.class, publications::add);
        Optional<ProductionForecast> completed = Optional.empty();
        for (int visit = 0; visit < 1024 && completed.isEmpty(); visit++)
            completed = continuation.advance(() -> market.forecast(input));
        var forecast = completed.orElseThrow();
        assertEquals(input.tick() + input.window().ticks(), forecast.validUntilTick());
        assertTrue(forecast.food().capacity().getOrDefault(FoodCatalog.BREAD, 0L) > 0,
                "actual local wheat and heat must publish their attainable food capacity");
        assertEquals(List.of(forecast.foodCapacity()), publications,
                "the early publication and completed forecast must describe the same independent supply");
        assertFalse(forecast.pendingAssessments().contains("PORTFOLIO_OUTLOOK"));
    }
    @Test void currentSupplyCanNegotiateRealFoodBeforeOptionalFutureExportsAreReady() {
        var input = bakery(0, 8, 0, 4); var peer = BOOT.settlements().get(1).id();
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var lane = new TradeMarketPricing.Offer(new SubjectId("trade:current-food"), HOME, peer, peer,
                FoodCatalog.BREAD, 64, new FixedScalar(1),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                100, 0, 100_000).organizationApproved(false);
        Supplier<List<TradeMarketPricing.ProspectiveExport>> unavailable = () -> {
            throw new AssertionError("current supply cannot depend on optional future production exports");
        };
        var futureLane = new TradeMarketPricing.Offer(new SubjectId("trade:optional-produced-coal"), peer, HOME, peer,
                "minecraft:coal", 4, new FixedScalar(1), lane.delivery(), true, 100, 0, 100_000);
        var future = new TradeMarketPricing.ProspectiveExport(futureLane, new FixedScalar(1000), 1000, 90_000, 100);
        Map<FrontierV3OwnedManufacturing.Market.QuoteKey, Supplier<FrontierV3OwnedManufacturing.Market.QuoteCapacity>> checks = Map.of(
                new FrontierV3OwnedManufacturing.Market.QuoteKey(lane.reference(), false), () -> FrontierV3OwnedManufacturing.Market.QuoteCapacity.available(64),
                new FrontierV3OwnedManufacturing.Market.QuoteKey(futureLane.reference(), true), () -> {
                    throw new AssertionError("future source qualification is still pending independently");
                });
        var market = new FrontierV3OwnedManufacturing.Market(1000, 0, List.of(), List.of(() -> List.of(lane)),
                List.of(unavailable), 0, policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of(), List.of(),
                Optional.empty(), Optional.of(new FrontierV3OwnedManufacturing.Market.Publications(List.of(lane), List.of(future), Optional.of(checks))));
        var continuation = new ProductionPlanningContinuation(); Optional<OwnedProductionDemand.Result> completed = Optional.empty();
        for (int visit = 0; visit < 1024 && completed.isEmpty(); visit++) completed = continuation.advance(() -> market.calculateCurrentSupply(input));
        var decision = completed.orElseThrow();
        assertTrue(decision.sourcingSelections().stream().anyMatch(value -> value.offer().equals(lane.reference().value())
                && value.quantity() > 0 && value.departure() == ProcurementSelection.Departure.DEFERRED));
        assertTrue(decision.definition().orElseThrow().transport().isEmpty());
        assertTrue(decision.chain().isEmpty(), "a conditional food wish cannot start imaginary production");
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }
    @Test void aLateFoodDeliveryCanSupplyFutureMealsWithoutClaimingToMeetTheUrgentDeadline() {
        var input = input(0, 123);
        long arrival = input.window().ticks() * 2;
        var sourcing = new SourcingMarket(1000, 0, Map.of(), List.of(
                new SourcingMarket.Offer("trade:long-food-trip", FoodCatalog.BREAD, 64, 1, 1, arrival, 0)));
        var pricing = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var seller = BOOT.settlements().get(1).id();
        var lane = new TradeMarketPricing.Offer(new SubjectId("trade:long-food-trip"), HOME, seller, seller,
                FoodCatalog.BREAD, 64, new FixedScalar(1),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(new FixedScalar(0), 0), false,
                arrival, input.tick(), input.tick() + 1000);
        var market = new FrontierV3OwnedManufacturing.Market(1000, 0, List.of(), List.of(() -> List.of(lane)), List.of(), input.tick(),
                pricing.switchingSavingsPermille(), pricing.labourValuePerTick(), List.of(), Map.of());
        var continuation = new ProductionPlanningContinuation();
        var captured = new java.util.concurrent.atomic.AtomicReference<FrontierV3OwnedManufacturing.Input>();
        Optional<OwnedProductionDemand.Result> completed = Optional.empty();
        for (int slice = 0; slice < 1024 && completed.isEmpty(); slice++) completed = continuation.advance(() -> {
            var adjusted = input.forMarket(sourcing);
            if (captured.get() == null) captured.set(adjusted);
            else assertSame(captured.get(), adjusted, "yielding must reuse the exact prepared input, not retain a new prefix every visit");
            return market.calculate(input);
        });
        var result = completed.orElseThrow();
        assertTrue(continuation.progress().visits() > 1, "exercise replay after an optimizer yield");
        long horizon = input.resultHorizon(result);
        assertEquals(arrival + input.window().ticks(), horizon);
        assertFalse(result.sourcingSelections().isEmpty(), "the portfolio may fund later recurring meals");
        var need = result.supply().require(FoodCatalog.BREAD);
        assertTrue(need.urgentPurchase() > 0);
        assertTrue(need.purchaseCapacityAt(arrival, horizon) > 0, "the old fixed horizon rejected the entire delivery");
        assertEquals(need.purchase() - need.urgentPurchase(), need.purchaseCapacityAt(arrival, horizon),
                "late replenishment does not feed the residents during the earlier shortage");
        assertEquals(123, input.forMarket(sourcing).tick(), "a longer window must not reset the captured date");
        assertEquals(input.forMarket(sourcing), input.forMarket(sourcing).forMarket(sourcing), "resumption must not keep adding another journey");

        var execution = market.projectExecution(input, result).demand();
        assertEquals(horizon, input.resultHorizon(execution), "current execution must retain the accepted capacity/consumption window");
        var forecast = ProductionForecast.read(input.tick(), input.resultHorizon(execution), execution);
        assertEquals(input.tick() + horizon, forecast.validUntilTick());
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD), "a funded projection is not physical food");
    }
    @Test void foreignFoodCanBeHandedOffBeforeOptionalOwnTripTrialsButUnapprovedFoodCannot() {
        var input = bakery(0, 1, 0, 4); var peer = BOOT.settlements().get(1).id();
        var own = ownTrip(input, "minecraft:wheat", 2, 16, 1000, input.window().ticks());
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        for (boolean currentSupply : List.of(false, true)) for (boolean approved : List.of(true, false)) {
            var foreign = new TradeMarketPricing.Offer(new SubjectId("trade:foreign-prefix-food"), HOME, peer, peer,
                    FoodCatalog.BREAD, 64, new FixedScalar(2),
                    new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                    100, 0, 100_000).organizationApproved(approved);
            var conditional = new TradeMarketPricing.Offer(new SubjectId("trade:cheaper-unapproved-prefix-food"), HOME, peer, peer,
                    FoodCatalog.BREAD, 64, new FixedScalar(1),
                    new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                    50, 0, 100_000).organizationApproved(false);
            var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(() -> List.of(foreign, conditional, own)),
                    List.of(), 0, policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of());
            var prefixes = new ArrayList<FrontierV3OwnedManufacturing.Market.DomesticPrefix>();
            var continuation = new ProductionPlanningContinuation(FrontierV3OwnedManufacturing.Market.DomesticPrefix.class, prefixes::add);
            Optional<OwnedProductionDemand.Result> completed = Optional.empty(); boolean early = false;
            for (int visit = 0; visit < 2048 && completed.isEmpty(); visit++) {
                completed = continuation.advance(() -> currentSupply ? market.calculateCurrentSupply(input)
                        : market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC));
                if (!prefixes.isEmpty() && completed.isEmpty()) early = true;
            }
            assertTrue(completed.isPresent());
            if (!approved) {
                assertTrue(prefixes.stream().allMatch(prefix -> prefix.demand().sourcingSelections().isEmpty()),
                        "unapproved food cannot enter early work; independently backed local work may proceed");
                continue;
            }
            assertTrue(early, "an unrelated unfinished own-trip trial must not hide qualified food");
            assertEquals(1, prefixes.size(), "replay must not deliver the same prefix repeatedly");
            var prefix = prefixes.getFirst().demand();
            assertTrue(prefix.sourcingSelections().stream().anyMatch(value -> value.offer().equals(foreign.reference().value())
                    && value.departure() == ProcurementSelection.Departure.READY));
            assertTrue(prefix.sourcingSelections().stream().noneMatch(value -> value.offer().equals(conditional.reference().value())),
                    "a cheaper unapproved alternative cannot hide or duplicate the executable seller lot");
            assertTrue(prefix.coverage().orElseThrow().obligationsCovered());
            assertTrue(prefix.definition().orElseThrow().transport().isEmpty(), "early foreign supply cannot allocate our crew");
            assertTrue(prefix.consumptions().isEmpty(), "the optional own trip cannot acquire rations through the prefix");
            assertTrue(prefix.pendingAssessments().contains("TRANSPORT_ALTERNATIVES"));
            assertEquals("READY", market.selectedGate(market, prefix, true));
            assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
        }
    }
    @Test void alternateDeparturesCannotDoubleOneSellersFiniteFoodLot() {
        var input = bakery(0, 0, 2, 4); var peer = BOOT.settlements().get(1).id();
        var delivery = new TradeMarketPricing.Offer(new SubjectId("trade:one-finite-seller-lot"), HOME, peer, peer,
                FoodCatalog.BREAD, 4, new FixedScalar(1),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false, 100, 0, 100_000);
        var collection = ownTrip(input, FoodCatalog.BREAD, 4, 1, 100, 100, "alternative-collection");
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(() -> List.of(delivery, collection)),
                List.of(), 0, policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of());
        var result = market.calculateCurrentSupply(input);
        assertTrue(result.definition().orElseThrow().transport().isEmpty(),
                "collection cannot improve on free seller delivery by counting their shared stock twice");
        assertTrue(result.sourcingSelections().stream().mapToLong(SourcingMarket.Selection::quantity).sum() <= 4,
                "one finite lot cannot arrive once per organizer");
    }
    @Test void anUneconomicDeliveryRequestCannotHideAnotherFundedUseOfTheSameFreeCarrier() {
        var input = bakery(0, 4, 8, 1); var buyer = BOOT.settlements().get(1).id(); var otherBuyer = BOOT.settlements().get(2).id();
        var free = new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0);
        var food = new TradeMarketPricing.Offer(new SubjectId("trade:a-unprofitable-food"), buyer, HOME, HOME,
                FoodCatalog.BREAD, 4, new FixedScalar(1), free, false, 100, 0, 100_000).organizationApproved(false);
        var fuel = new TradeMarketPricing.Offer(new SubjectId("trade:b-profitable-surplus"), otherBuyer, HOME, HOME,
                "minecraft:coal", 1, new FixedScalar(10_000_000), free, false, 100, 0, 100_000).organizationApproved(false);
        var requests = Map.of(buyer, List.of(new SourcingMarket.Selection(food.reference().value(), food.item(), 4, 4, 100,
                        ProcurementSelection.Departure.DEFERRED, Optional.of(HOME))),
                otherBuyer, List.of(new SourcingMarket.Selection(fuel.reference().value(), fuel.item(), 1, 10_000_000, 100,
                        ProcurementSelection.Departure.DEFERRED, Optional.of(HOME))));
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(100_000_000, 0, List.of(), List.of(() -> List.of(food, fuel)),
                List.of(), 0, policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), requests);
        var result = market.calculateCurrentSupply(input);
        assertEquals(fuel.reference(), result.definition().orElseThrow().transport().orElseThrow().reference(),
                "refusing food below its local value cannot veto a profitable surplus delivery to another buyer");
        assertTrue(result.coverage().orElseThrow().obligationsCovered());
    }
    @Test void essentialFoodRespectsActualCashAndChargesOnlyOurOwnObligations() {
        var peer = BOOT.settlements().get(1).id();
        var scarce = bakery(1, 0, 0, 4);
        var costly = new TradeMarketPricing.Offer(new SubjectId("trade:costly-foreign-loaf"), HOME, peer, peer,
                FoodCatalog.BREAD, 1, new FixedScalar(100_000_000),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                100, 0, 100_000).organizationApproved(true);
        var costlyMarket = market(scarce, costly);
        var essential = runMarket(scarce, costlyMarket);
        assertTrue(essential.sourcingSelections().stream().anyMatch(value -> value.offer().equals(costly.reference().value())),
                "affordable essential food is not refused solely for exceeding the catalogue monetary value");
        var unaffordable = new TradeMarketPricing.Offer(costly.reference(), HOME, peer, peer, FoodCatalog.BREAD, 1,
                new FixedScalar(1_000_000_001L), costly.delivery(), false, 100, 0, 100_000).organizationApproved(true);
        var declined = runMarket(scarce, market(scarce, unaffordable));
        assertTrue(declined.sourcingSelections().isEmpty(), "essential service cannot invent cash or bypass the real invoice");

        var input = bakery(64, 0, 4, 4);
        var fuel = new TradeMarketPricing.Offer(new SubjectId("trade:foreign-fuel"), HOME, peer, peer,
                "minecraft:coal", 16, new FixedScalar(1),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                100, 0, 100_000).organizationApproved(true);
        var before = market(input, fuel);
        var accepted = runMarket(input, before);
        var higher = new TradeMarketPricing.Offer(fuel.reference(), fuel.buyer(), fuel.seller(), fuel.organizer(), fuel.item(), fuel.quantity(),
                new FixedScalar(2), fuel.delivery(), fuel.collection(), fuel.deliveryTicks(), fuel.atTick(), fuel.expires()).organizationApproved(true);
        assertTrue(before.selectedGate(market(input, higher), accepted, true).contains("GOODS_PRICE_CHANGED"),
                "a READY purchase still requires the exact accepted financial terms");
        assertTrue(accepted.sourcingSelections().stream().anyMatch(value -> value.offer().equals(fuel.reference().value())
                && value.departure() == ProcurementSelection.Departure.READY));
        assertTrue(accepted.consumptions().isEmpty(), "the foreign carrier's rations cannot be charged to our workforce");
        assertTrue(accepted.definition().orElseThrow().transport().isEmpty(), "the purchaser cannot allocate the foreign crew");
        assertTrue(accepted.chain().stream().anyMatch(value -> value.product().equals(FoodCatalog.BREAD)), "the imported fuel must enable real production advice");
    }
    @Test void anUnapprovedForeignFuelIntentDoesNotBecomeStockOrExecutableBaking() {
        var input = bakery(64, 0, 4, 4); var peer = BOOT.settlements().get(1).id();
        var fuel = new TradeMarketPricing.Offer(new SubjectId("trade:foreign-unconfirmed-fuel"), HOME, peer, peer,
                "minecraft:coal", 16, new FixedScalar(1),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                100, 0, 100_000).organizationApproved(false);
        var result = runMarket(input, fuel);
        assertTrue(result.sourcingSelections().stream().anyMatch(value -> value.offer().equals(fuel.reference().value())
                && value.departure() == ProcurementSelection.Departure.DEFERRED), "the organizer needs the purchaser's intention to begin its own preparation");
        assertTrue(result.chain().stream().noneMatch(value -> value.product().equals(FoodCatalog.BREAD)), "hypothetical fuel must not start current baking");
        assertEquals(0, input.stock().resources().totalQuantity(HOME, "minecraft:coal"));
        assertTrue(result.definition().orElseThrow().transport().isEmpty());
        var higher = new TradeMarketPricing.Offer(fuel.reference(), fuel.buyer(), fuel.seller(), fuel.organizer(), fuel.item(), fuel.quantity(),
                new FixedScalar(2), fuel.delivery(), fuel.collection(), fuel.deliveryTicks(), fuel.atTick(), fuel.expires()).organizationApproved(false);
        var originalMarket = market(input, fuel); var currentMarket = market(input, higher);
        var refreshed = originalMarket.refreshForeignIntents(HOME, currentMarket, result, true);
        assertEquals("READY", originalMarket.selectedGate(currentMarket, refreshed, true), "requote a nonbinding wish without rejecting independent local work");
        assertEquals(Long.MAX_VALUE, originalMarket.validUntil(refreshed), "an unconfirmed wish cannot expire the household's own production programme");
        assertTrue(refreshed.sourcingSelections().stream().allMatch(value -> value.departure() == ProcurementSelection.Departure.DEFERRED));
        assertTrue(refreshed.chain().stream().noneMatch(value -> value.product().equals(FoodCatalog.BREAD)));

    }
    @Test void repricingWishesSharesOnlyResidualCashAndStillMatchesTheOrganizersRequest() {
        var peer = BOOT.settlements().get(1).id(); var other = BOOT.settlements().get(2).id();
        var physical = new SourcingMarket.Selection("trade:physical", "minecraft:coal", 1, 8, 10, ProcurementSelection.Departure.READY, Optional.of(peer));
        var first = new SourcingMarket.Selection("trade:wish-a", FoodCatalog.BREAD, 4, 4, 10, ProcurementSelection.Departure.DEFERRED, Optional.of(peer));
        var second = new SourcingMarket.Selection("trade:wish-b", FoodCatalog.BREAD, 4, 4, 10, ProcurementSelection.Departure.DEFERRED, Optional.of(other));
        var offers = List.of(peer, other).stream().map(seller -> new TradeMarketPricing.Offer(
                new SubjectId(seller.equals(peer) ? first.offer() : second.offer()), HOME, seller, seller, FoodCatalog.BREAD, 4,
                new FixedScalar(2), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                10, 0, 1000).organizationApproved(false)).toList();
        var selections = List.of(physical, first, second);
        var refreshed = TradeMarketPricing.refreshForeignIntents(HOME, selections, offers, 12, 1);
        assertEquals(physical, refreshed.getFirst(), "physical invoice is not silently renegotiated");
        assertEquals(2, refreshed.size()); assertEquals(2, refreshed.getLast().quantity()); assertEquals(4, refreshed.getLast().cash());
        assertEquals(ProcurementSelection.Departure.DEFERRED, refreshed.getLast().departure());
        assertTrue(TradeMarketPricing.selectedOperation(peer, offers, Map.of(HOME, refreshed), List.of(), 0, 1).isPresent());
        assertEquals(List.of(physical), TradeMarketPricing.refreshForeignIntents(HOME, selections, List.of(), 12, 1),
                "withdrawn wishes disappear without cancelling an unrelated physical purchase");
    }
    @Test void onlyTheChosenBuyersRequestCanRevokeAStockDelivery() {
        var input = bakery(64, 8, 0, 4); var peer = BOOT.settlements().get(1).id();
        var sale = new TradeMarketPricing.Offer(new SubjectId("trade:selected-stock-sale"), peer, HOME, HOME, "minecraft:coal", 1,
                new FixedScalar(50_000_000), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                100, 0, 100_000);
        var wish = new SourcingMarket.Selection(sale.reference().value(), sale.item(), 1, sale.invoice(1), 100,
                ProcurementSelection.Departure.DEFERRED, Optional.of(HOME));
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var before = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(() -> List.of(sale)), List.of(), 0,
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of(peer, List.of(wish)));
        var result = runMarket(input, before);
        assertEquals(sale.reference(), result.definition().orElseThrow().transport().orElseThrow().reference());
        var withdrawn = new FrontierV3OwnedManufacturing.Market(before.cash(), 0, List.of(), before.prices(), List.of(), 0,
                before.switchingSavings(), before.labour(), List.of(), Map.of());
        assertTrue(before.selectedGate(withdrawn, result, true).startsWith("SELECTED_BUYER_INTENT_CHANGED/"));
        assertTrue(withdrawn.canWithdrawTradePreparation(result));
        var local = withdrawn.projectExecution(input, result.withoutTradeAdvice()).demand();
        assertTrue(local.definition().orElseThrow().transport().isEmpty());
        assertTrue(local.definition().orElseThrow().commitments().inputs().isEmpty());
        assertTrue(local.definition().orElseThrow().commitments().absences().isEmpty());
        assertTrue(local.consumptions().isEmpty());
        assertTrue(local.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals(FoodCatalog.BREAD)),
                "withdrawing a buyer cannot veto locally backed bread production");
        var cleanupOnly = withdrawn.projectExecution(input, result.withoutTradeAdvice(), Map.of()).demand();
        assertTrue(cleanupOnly.requests().isEmpty(), "cleanup must not require or authorize another production batch");
        assertTrue(cleanupOnly.definition().orElseThrow().transport().isEmpty());
        var other = BOOT.settlements().get(2).id();
        var unrelated = new FrontierV3OwnedManufacturing.Market(before.cash(), 0, List.of(), before.prices(), List.of(), 0,
                before.switchingSavings(), before.labour(), List.of(), Map.of(peer, List.of(wish), other, List.of(wish)));
        assertEquals("READY", before.selectedGate(unrelated, result, true));
    }
    @Test void withdrawingAnUnstartedCollectionCannotKeepItsUnreceivedFuelOrEraseAcceptedGroupProvisions() {
        var input = bakery(64, 0, 2, 4);
        var original = ownTrip(input, "minecraft:coal", 8, 2, 100, 1000);
        var result = runMarket(input, original);
        assertTrue(result.definition().orElseThrow().transport().isPresent());
        var before = market(input, original);
        assertTrue(before.canWithdrawTradePreparation(result));
        var local = before.projectExecution(input, result.withoutTradeAdvice()).demand();
        assertTrue(local.sourcingSelections().isEmpty());
        assertTrue(local.supply().preferredPurchaseQuantities().isEmpty(), "an unreceived coal purchase cannot back local execution");
        assertTrue(local.consumptions().isEmpty());
        assertTrue(local.definition().orElseThrow().commitments().workerTicks().isEmpty());
        assertEquals(0, input.stock().resources().totalQuantity(HOME, "minecraft:coal"));
        var acceptedGroup = new FrontierV3OwnedManufacturing.Market(before.cash(), 0, List.of(), before.prices(), List.of(), input.tick(),
                before.switchingSavings(), before.labour(), List.of(original.requirements().consumption().orElseThrow()), Map.of());
        assertFalse(acceptedGroup.canWithdrawTradePreparation(result), "the accepted-group handoff precedes TransportJob publication");
    }
    @Test void aNewClockAloneDoesNotWakeAnUnknownForecastButChangedDemandOrStockDoes() {
        var initial = input(0, 0);
        assertEquals(initial.economicBasis(), at(initial, 1).economicBasis());
        assertNotEquals(initial.economicBasis(), at(initial, RULES.residentLife().dayTicks() * 4L).economicBasis());
        assertNotEquals(initial.economicBasis(), input(64, 0).economicBasis());
    }

    @Test void domesticBreadCanExecuteBeforeExportCapacityAndFoodSensitivityAreKnown() {
        var input = suppliedBakery();
        var pricing = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(0, 0, List.of(), List.of(), List.of(), 0,
                pricing.switchingSavingsPermille(), pricing.labourValuePerTick(), List.of(), Map.of());
        var result = market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC);
        assertTrue(result.pendingAssessments().contains("PORTFOLIO_OUTLOOK"));
        assertTrue(result.independentFoodCapacity().isEmpty());
        assertTrue(result.sourceCapacity().isEmpty());
        assertTrue(result.chain().stream().anyMatch(step -> step.product().equals(FoodCatalog.BREAD) && step.batches() > 0));
        assertTrue(result.workplaces().stream().anyMatch(work -> work.station().equals(input.stations().getFirst().station().id()) && work.batches() > 0));
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD), "preparing a plan never produces physical bread");
    }
@Test void admittedPartialChoiceCanImproveWithoutChargingItsFirstOrderTwice() {
        var input = at(bakery(64, 8, 0, 4), RULES.residentLife().dayTicks());
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(), List.of(),
                input.tick(), policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of());
        var publications = new ArrayList<FrontierV3OwnedManufacturing.Market.DomesticPrefix>();
        var scope = new ProductionPlanningContinuation(FrontierV3OwnedManufacturing.Market.DomesticPrefix.class, publications::add);
        Optional<OwnedProductionDemand.Result> finished = Optional.empty();
        for (int i = 0; i < 512 && publications.isEmpty(); i++)
            finished = scope.advance(() -> market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC));
        var first = publications.getFirst();
        assertTrue(finished.isEmpty(), "ordinary work starts while refinement remains pending");
        var execution = market.projectExecution(input, first.demand());
        var plan = SettlementProductionPlanning.choose(RULES, input.economy(), input.stock(), input.stores(), input.equipment(),
                input.living(), input.activities(), input.stations(), List.of(), execution, input.tick());
        assertTrue(plan.steps().stream().flatMap(step -> step.preparation().stream()).anyMatch(order -> order.recipe().equals(BakeryRecipes.BREAD)));
        var allowance = ProductionExecutionProgramme.open(input.economy().owner(), 1, input.tick() + 96000, first.demand());
        var charged = allowance.admit(plan, ProductionExecutionProgramme.existing(input.economy(), input.stations())).orElseThrow();
        assertFalse(charged.charges().isEmpty());
        var stock = input.stock().apply(new ResourceAllocationChanged(input.stock().owner(),
                new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var economy = new SettlementEconomyEvent.ProductionAdmitted(plan.sequence()).apply(
                new SettlementEconomyEvent.ProductionPlanned(input.economy().productionAdmitted(), plan).apply(input.economy()));
        FrontierV3OwnedManufacturing.Market.DomesticPrefix better = null;
        for (int i = 0; i < 512 && better == null && finished.isEmpty(); i++) {
            finished = scope.advance(() -> market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC));
            better = publications.stream().filter(next -> next.checkpoint() == first.checkpoint() && next.improves(first))
                    .filter(next -> ProductionExecutionProgramme.limits(next.demand()).getOrDefault(BakeryRecipes.BREAD.value(), 0L)
                            > allowance.limits().getOrDefault(BakeryRecipes.BREAD.value(), 0L)).findFirst().orElse(null);
        }
        assertNotNull(better, "an improved witness must arrive before exhausting the original programme");
        var refined = charged.refine(2, input.tick() + 96000, better.demand());
        assertEquals(charged.charges(), refined.charges());
        assertTrue(refined.remaining().get(BakeryRecipes.BREAD.value()) > charged.remaining().get(BakeryRecipes.BREAD.value()));
        var current = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, input.stores(), input.equipment(), input.activities(),
                input.stations(), input.living(), input.clinical(), economy, input.security(), input.field(), input.forest(), input.mining(),
                input.tick() + 1, input.incoming());
        var projected = market.projectExecution(current, better.demand(), refined.remaining());
        var nextPlan = SettlementProductionPlanning.choose(RULES, economy, stock, current.stores(), current.equipment(), current.living(),
                current.activities(), current.stations(), List.of(), projected, current.tick());
        var next = refined.admit(nextPlan, ProductionExecutionProgramme.existing(economy, current.stations())).orElseThrow();
        assertTrue(next.charges().entrySet().containsAll(charged.charges().entrySet()));
        assertTrue(next.remaining().values().stream().allMatch(n -> n >= 0));
        assertEquals(next, next.admit(nextPlan, Set.of()).orElseThrow(), "repeated admission cannot charge the new or original order twice");
        assertFalse(next.current(1, current.tick()), "the old choice generation has no execution authority");
    }

    @Test void acceptedChoiceReconcilesTheSamePhysicalFactsDuringFastAndDelayedPreparation() {
        var current = at(bakery(64, 8, 0, 4), RULES.residentLife().dayTicks());
        var pricing = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(0, 0, List.of(), List.of(), List.of(), current.tick(),
                pricing.switchingSavingsPermille(), pricing.labourValuePerTick(), List.of(), Map.of());
        var accepted = market.calculate(current, OwnedProductionDemand.Purpose.DOMESTIC);
        var blocked = at(bakery(0, 8, 0, 4), current.tick());
        var empty = SettlementProductionPlanning.choose(RULES, blocked.economy(), blocked.stock(), blocked.stores(), blocked.equipment(),
                blocked.living(), blocked.activities(), blocked.stations(), List.of(), market.projectExecution(blocked, accepted), blocked.tick());
        assertTrue(empty.steps().stream().flatMap(step -> step.preparation().stream()).findAny().isEmpty(),
                "the accepted programme initially has no authorized station order");
        var admitted = new SettlementEconomyEvent.ProductionAdmitted(empty.sequence()).apply(
                new SettlementEconomyEvent.ProductionPlanned(blocked.economy().productionAdmitted(), empty).apply(blocked.economy()));
        var readyStock = current.stock().apply(new ResourceAllocationChanged(current.stock().owner(),
                new OwnerOperationId(empty.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, empty.sequence()), empty));
        var ready = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, readyStock, current.stores(), current.equipment(), current.activities(),
                current.stations(), current.living(), current.clinical(), admitted, current.security(), current.field(), current.forest(), current.mining(),
                current.tick() + 1, current.incoming());
        var oldFacts = continuationSnapshot(blocked, market);
        var newFacts = continuationSnapshot(ready, market);
        var owner = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME);
        var origin = new OwnerCalculationDependency("accepted-programme", 1, owner, Optional.empty());
        var advice = new FrontierV3OwnedProductionAllocation.Advice(accepted, ready.tick() + 96000,
                ProductionSourceCatalog.SourceUse.NONE, FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.COMPLETE);
        var programme = ProductionExecutionProgramme.open(admitted.owner(), 1, advice.validUntil(), accepted);
        var outcomes = new ArrayList<SettlementProductionPlan>();
        for (boolean fast : List.of(true, false)) {
            var home = new FrontierV3OwnedProductionAllocation.Home(HOME);
            home.choiceGeneration = 1;
            home.choice = new FrontierV3OwnedProductionAllocation.Choice(advice, oldFacts.basis(), market, programme, origin);
            var pending = new FrontierV3OwnedProductionAllocation.Preparation(newFacts, OwnedProductionDemand.Purpose.DOMESTIC,
                    new ProductionPlanningContinuation(), new FrontierV3CalculationFuture<>(new OwnerCalculationDependency("renewal", 2, owner, Optional.empty())),
                    new java.util.concurrent.atomic.AtomicReference<>(), new java.util.concurrent.atomic.AtomicReference<>(),
                    new java.util.concurrent.atomic.AtomicLong(1), false, false, FrontierV3OwnedProductionAllocation.PreparationScope.DOMESTIC,
                    new FrontierV3PreparationContinuation());
            pending.completion().submitted(pending.future(), "ECONOMIC_DOMESTIC", ready.tick(), () -> {});
            home.preparations.put(OwnedProductionDemand.Purpose.DOMESTIC, pending);
            if (fast) pending.future().complete(new FrontierV3OwnedProductionAllocation.ExecutionCalculated(advice));
            var submitted = new ArrayList<FrontierV3OwnedProductionAllocation.Prepared>();
            assertEquals("PLAN_SUBMITTED", FrontierV3OwnedProductionAllocation.reconcileCurrent(home, newFacts, ready.tick(),
                    ignored -> {}, null, submitted::add));
            var proposed = submitted.getFirst();
            assertSame(programme, home.choice.programme(), "a publication attempt cannot spend the accepted allowance before its receipt");
            var order = proposed.plan().steps().stream().flatMap(step -> step.preparation().stream())
                    .filter(value -> value.recipe().equals(BakeryRecipes.BREAD)).findFirst().orElseThrow();
            var allocated = readyStock.apply(new ResourceAllocationChanged(readyStock.owner(),
                    new OwnerOperationId(proposed.plan().owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, proposed.plan().sequence()), proposed.plan()));
            assertTrue(allocated.allocations().acceptsPreparation(order));
            var staged = ready.stations().getFirst().prepared(order).apply(ready.stations().getFirst());
            assertEquals(order, staged.supply().orElseThrow());
            assertFalse(proposed.choice().programme().charges().isEmpty());
            outcomes.add(proposed.plan());
            pending.retire();
        }
        assertEquals(outcomes.getFirst(), outcomes.getLast(), "optional result readiness must not alter continuation before a successor is adopted");
        var expired = new FrontierV3OwnedProductionAllocation.Home(HOME);
        expired.choiceGeneration = 2;
        expired.choice = new FrontierV3OwnedProductionAllocation.Choice(advice, oldFacts.basis(), market, programme, origin);
        assertEquals("CHOICE_EXPIRED", FrontierV3OwnedProductionAllocation.reconcileCurrent(expired, newFacts, ready.tick(),
                ignored -> {}, null, ignored -> fail("old generation cannot publish")));
    }
    private static FrontierV3OwnedProductionAllocation.Snapshot continuationSnapshot(FrontierV3OwnedManufacturing.Input input,
            FrontierV3OwnedManufacturing.Market market) {
        var blank = Map.of();
        var basis = new FrontierV3OwnedProductionAllocation.Basis(input.stock().resources(), input.stock().access(), input.stock().pending(),
                null, null, null, input.mineralOpportunities(), ProductionSourceCatalog.read(input.field(), input.forest(), input.mining(), input.mineralOpportunities()),
                input.economy().permissions(), 0, blank, 0, Set.of(), input.equipment(), input.living(), List.of(),
                input.stations().stream().map(ProductionStationOwnerState::station).toList(), input.incoming(), blank, List.of(), List.of(), Map.of(),
                HouseholdFoodDemand.calculate(input.rules(), input.living(), input.activities(), input.stock(), input.tick()),
                List.of(), List.of(), Map.of());
        return new FrontierV3OwnedProductionAllocation.Snapshot(input, market, List.of(), basis);
    }
    @Test void backedLocalBreadIsPublishedWhileOptionalTradeComparisonIsStillUnfinished() {
        var input = at(bakery(64, 8, 0, 4), RULES.residentLife().dayTicks());
        var optional = ownTrip(input, "minecraft:coal", 8, 2, 100, 1000);
        var market = market(input, optional);
        var first = new java.util.concurrent.atomic.AtomicReference<FrontierV3OwnedManufacturing.Market.DomesticPrefix>();
        var continuation = new ProductionPlanningContinuation(FrontierV3OwnedManufacturing.Market.DomesticPrefix.class,
                prefix -> first.compareAndSet(null, prefix));
        Optional<OwnedProductionDemand.Result> complete = Optional.empty();
        for (int visit = 0; visit < 512 && first.get() == null && complete.isEmpty(); visit++)
            complete = continuation.advance(() -> market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC));
        var early = Objects.requireNonNull(first.get(), "the local programme must not wait for optional trade comparison");
        assertEquals(FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.URGENT, early.checkpoint());
        var accepted = market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC);
        var canonical = SettlementProductionPlanning.choose(RULES, input.economy(), input.stock(), input.stores(), input.equipment(), input.living(),
                input.activities(), input.stations(), List.of(), accepted, input.tick());
        assertTrue(canonical.materialProgramme().isPresent());
        var admittedStock = input.stock().apply(new ResourceAllocationChanged(input.stock().owner(),
                new OwnerOperationId(canonical.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, canonical.sequence()), canonical));
        var admittedEconomy = new SettlementEconomyState(canonical.owner(), input.economy().revision() + 1, input.economy().permissions(), 0, 0,
                Optional.empty(), Optional.empty(), Optional.of(canonical), canonical.sequence());
        var recovered = new FrontierV3OwnedManufacturing.Input(BOOT, HOME, admittedStock, input.stores(), input.equipment(), input.activities(), input.stations(),
                input.living(), input.clinical(), admittedEconomy, input.security(), input.field(), input.forest(), input.mining(), input.tick(), input.incoming());
        assertTrue(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(early.checkpoint(), recovered),
                "available raw materials do not finish the old bread programme; its transformation must survive loss of the transient choice");
        var afterRecovery = new java.util.concurrent.atomic.AtomicReference<FrontierV3OwnedManufacturing.Market.DomesticPrefix>();
        var recovery = new ProductionPlanningContinuation(FrontierV3OwnedManufacturing.Market.DomesticPrefix.class,
                prefix -> afterRecovery.compareAndSet(null, prefix));
        Optional<OwnedProductionDemand.Result> recoveredDecision = Optional.empty();
        for (int visit = 0; visit < 512 && afterRecovery.get() == null && recoveredDecision.isEmpty(); visit++)
            recoveredDecision = recovery.advance(() -> market.calculate(recovered, OwnedProductionDemand.Purpose.DOMESTIC));
        var compatible = Objects.requireNonNull(afterRecovery.get(), "saved unfinished bread must permit a compatible early decision");
        assertEquals(FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.COMPATIBLE, compatible.checkpoint());
        var preserved = compatible.demand().definition().orElseThrow().commitments().remainder().orElseThrow();
        assertTrue(preserved.covers(recovered.canonicalRemainder().orElseThrow()));
        assertTrue(compatible.demand().chain().stream().anyMatch(step -> step.product().equals(FoodCatalog.BREAD) && step.batches() > 0));
        assertFalse(FrontierV3OwnedProductionAllocation.keepsCanonicalIncumbent(compatible.checkpoint(), recovered),
                "a jointly solved continuation must not wait for optional trade refinement");
        var programme = ProductionExecutionProgramme.open(input.economy().owner(), 1, 100_000, accepted);
        assertTrue(FrontierV3OwnedProductionAllocation.keepsIncumbent(early.checkpoint(), Optional.of(programme), accepted.requests(), 0),
                "a due-only frame cannot cancel the unstarted remainder of an accepted programme");
        assertFalse(FrontierV3OwnedProductionAllocation.keepsIncumbent(early.checkpoint(), Optional.empty(), List.of(), 0),
                "bootstrap must still start backed urgent work early");
        assertFalse(FrontierV3OwnedProductionAllocation.keepsIncumbent(early.checkpoint(), Optional.of(programme), accepted.requests(), 100_000),
                "an expired programme cannot block the new urgent witness");
        var exhausted = new ProductionExecutionProgramme(programme.owner(), 1, 100_000, Map.of("field-capacity:old", 58L), Map.of());
        assertFalse(FrontierV3OwnedProductionAllocation.keepsIncumbent(early.checkpoint(), Optional.of(exhausted), accepted.requests(), 0),
                "unspent virtual source limits do not mean more station orders remain");
        var ready = early.demand();
        assertTrue(complete.isEmpty(), "the prefix crosses the real continuation before the optional calculation finishes");
        assertTrue(ready.chain().stream().anyMatch(step -> step.product().equals(FoodCatalog.BREAD) && step.batches() > 0));
        assertTrue(ready.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals(FoodCatalog.BREAD)));
        assertTrue(ready.sourcingSelections().isEmpty());
        assertTrue(ready.exportOrders().isEmpty());
        assertTrue(ready.consumptions().isEmpty());
        assertTrue(ready.definition().orElseThrow().transport().isEmpty());
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }
    @Test void localRenewalPublishesABackedProgrammeWithoutTheDueOnlyIncumbentFence() {
        var input = at(bakery(64, 8, 0, 4), RULES.residentLife().dayTicks());
        var optional = ownTrip(input, "minecraft:coal", 8, 2, 100, 1000);
        var market = market(input, optional);
        var publications = new ArrayList<FrontierV3OwnedManufacturing.Market.DomesticPrefix>();
        var continuation = new ProductionPlanningContinuation(FrontierV3OwnedManufacturing.Market.DomesticPrefix.class, publications::add);
        Optional<OwnedProductionDemand.Result> completed = Optional.empty();
        for (int visit = 0; visit < 512 && completed.isEmpty(); visit++)
            completed = continuation.advance(() -> market.calculateLocalRenewal(input));
        assertTrue(completed.isPresent());
        assertFalse(publications.isEmpty(), "the local common witness must be delivered through the existing continuation observer");
        assertTrue(publications.stream().allMatch(value -> value.checkpoint() == FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.LOCAL_RENEWAL));
        var published = publications.getFirst().demand();
        assertTrue(published.coverage().orElseThrow().obligationsCovered());
        assertTrue(published.sourcingSelections().isEmpty(), "renewal does not invent consent to an optional journey");
        var incumbent = ProductionExecutionProgramme.open(input.economy().owner(), 1, 100_000, completed.orElseThrow());
        assertFalse(FrontierV3OwnedProductionAllocation.keepsIncumbent(publications.getFirst().checkpoint(), Optional.of(incumbent),
                completed.orElseThrow().requests(), input.tick()), "a completed bounded local programme may renew an unbacked old remainder");
        var execution = market.projectExecution(input, published);
        var plan = SettlementProductionPlanning.choose(RULES, input.economy(), input.stock(), input.stores(), input.equipment(),
                input.living(), input.activities(), input.stations(), List.of(), execution, input.tick());
        assertTrue(plan.steps().stream().anyMatch(step -> step.recipe().equals(BakeryRecipes.BREAD) && step.preparation().isPresent()),
                "the publication must produce an admissible real station order, not only a diagnostic checkpoint");
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }
    @Test void handingOffLocalWorkDoesNotHideLaterConfirmedSupplierFood() {
        var input = at(bakery(3, 1, 0, 4), RULES.residentLife().dayTicks()); var peer = BOOT.settlements().get(1).id();
        var supplier = new TradeMarketPricing.Offer(new SubjectId("trade:confirmed-after-local"), HOME, peer, peer,
                FoodCatalog.BREAD, 64, new FixedScalar(1),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                100, 0, 100_000).organizationApproved(true);
        var market = market(input, supplier);
        var checkpoints = new ArrayList<FrontierV3OwnedManufacturing.Market.DomesticPrefix>();
        var continuation = new ProductionPlanningContinuation(FrontierV3OwnedManufacturing.Market.DomesticPrefix.class,
                checkpoints::add);
        Optional<OwnedProductionDemand.Result> completed = Optional.empty();
        for (int visit = 0; visit < 2048 && completed.isEmpty(); visit++)
            completed = continuation.advance(() -> market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC));
        assertTrue(completed.isPresent());
        assertTrue(checkpoints.getFirst().demand().sourcingSelections().isEmpty());
        assertEquals(2, checkpoints.size(), "replaying nested trials must not republish or regress either stage");
        var refined = checkpoints.getLast();
        assertEquals(FrontierV3OwnedManufacturing.Market.DomesticCheckpoint.SUPPLY, refined.checkpoint());
        var previous = ProductionExecutionProgramme.open(input.economy().owner(), 1, 100_000, checkpoints.getFirst().demand());
        assertFalse(FrontierV3OwnedProductionAllocation.keepsIncumbent(refined.checkpoint(), Optional.of(previous), checkpoints.getFirst().demand().requests(), 0),
                "a common supply comparison may replace the incumbent while optional transport still waits");
        assertTrue(checkpoints.stream().skip(1).anyMatch(checkpoint -> checkpoint.demand().sourcingSelections().stream()
                .anyMatch(selection -> selection.offer().equals(supplier.reference().value())
                        && selection.departure() == ProcurementSelection.Departure.READY)),
                "a ready delivery remains publishable after the first local checkpoint");
        assertTrue(checkpoints.stream().allMatch(checkpoint -> checkpoint.demand().coverage().orElseThrow().obligationsCovered()));
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }
    @Test void provisionalOffersCannotPreemptLocalPreparationButNewReadySupplierFoodCan() {
        var input = bakery(3, 1, 0, 4); var peer = BOOT.settlements().get(1).id();
        var offer = new TradeMarketPricing.Offer(new SubjectId("trade:later-supplier-food"), HOME, peer, peer,
                FoodCatalog.BREAD, 64, new FixedScalar(1),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                100, 0, 100_000).organizationApproved(false);
        var provisional = market(input, offer).currentSupply(HOME).orElseThrow();
        assertFalse(provisional.newlyReadyIncomingFor(HOME, Optional.empty()),
                "a new invitation must not cancel a local future or its unfinished refinement");
        var confirmed = market(input, offer.organizationApproved(true)).currentSupply(HOME).orElseThrow();
        assertTrue(confirmed.newlyReadyIncomingFor(HOME, Optional.of(provisional)),
                "a newly executable supplier delivery must still receive prompt review");
        assertFalse(confirmed.newlyReadyIncomingFor(HOME, Optional.of(confirmed)),
                "repeated supplier publication cannot restart an already confirmed search");
        var laterDeparture = new TradeMarketPricing.Offer(offer.reference(), HOME, peer, peer, offer.item(), offer.quantity(),
                offer.goods(), offer.delivery(), false, 100, 0, 100_000, ProcurementSelection.Departure.DEFERRED).organizationApproved(true);
        var deferred = market(input, laterDeparture).currentSupply(HOME).orElseThrow();
        assertFalse(deferred.newlyReadyIncomingFor(HOME, Optional.empty()), "approval alone does not make an unprepared trip executable");
        assertTrue(market(input, offer).currentSupply(HOME).isPresent(),
                "without a pending local calculation the ordinary discovery path still sees this provisional offer");
    }

    @Test void productionTargetCoversActualMealsThroughoutItsCapacityWindow() {
        var input = suppliedBakery();
        var life = RULES.residentLife(); var food = life.foods().require(FoodCatalog.BREAD);
        var nutrition = HOUSE.people().get(PERSON.id()).nutrition();
        long consumed = 0, tick = 0;
        while (tick < input.window().ticks()) {
            int rate = PERSON.characteristics().effectiveMetabolismPermille(tick);
            tick = nutrition.nextThresholdTick(life, rate);
            if (tick > input.window().ticks()) break;
            nutrition = nutrition.accrueThrough(tick, life, rate);
            int portion = food.portionFor(nutrition.nutritionWanted(life), food.maxPortionItems());
            nutrition = nutrition.consumeNutritionAt(tick, portion * food.nutritionPerItem(), life, rate);
            consumed += portion;
        }
        var nearReserve = HouseholdFoodDemand.calculate(RULES, input.living(), HOUSE, input.stock(), 0);
        assertTrue(consumed > nearReserve.breadTarget(), "the multi-day workload must exceed the short replenishment reserve");
        var pricing = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(0, 0, List.of(), List.of(), List.of(), 0,
                pricing.switchingSavingsPermille(), pricing.labourValuePerTick(), List.of(), Map.of());
        var production = market.calculate(input);
        assertTrue(production.targets().get(FoodCatalog.BREAD) >= consumed + nearReserve.breadSafety(),
                "the horizon must feed its residents and leave the declared protected safety stock");
        long selected = production.chain().stream().filter(step -> step.product().equals(FoodCatalog.BREAD))
                .mapToLong(ProductionChainAllocation.PlannedProcess::batches).sum();
        assertTrue(selected >= consumed, "real available grain and heat must back the selected multi-day bread chain");
    }
    private static FrontierV3OwnedManufacturing.Input suppliedBakery() {
        var base = input(0, 0); var at = new SurfaceAnchor(BOOT.settlements().getFirst().anchor());
        var depot = new SubjectId("container:food-input"); var account = ContainerResourceAccounts.id(new ResourceCustody.Container(depot));
        var grain = new SubjectId("lot:food-grain"); var fuel = new SubjectId("lot:food-fuel");
        var ledger = new FungibleResourceLedger(Map.of(
                grain, new ResourceLot(grain, HOME, "minecraft:wheat", 64, "harvested", List.of()),
                fuel, new ResourceLot(fuel, HOME, "minecraft:coal", 8, "mined", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, new ResourceCustody.Container(depot), Map.of(grain, 64, fuel, 8), Map.of())), Map.of());
        var stock = OwnedStockFixtures.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY), ledger, base.stock().controllers());
        var store = ContainerRecord.storage(depot, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, depot, at, Optional.empty(), at), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var spec = new ProductionStationSpec(new SubjectId("station:food-test"), new SubjectId("facility:food-test"), new SubjectId("container:food-test"),
                ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("food_test"),
                at, new SurfaceAnchor(new BlockPosition(at.x(), at.y(), at.z() + 1)), FacilityFacing.NORTH,
                List.of(0, 1), 2, OptionalInt.of(3), OptionalInt.of(4));
        var registration = new WorldRegistration(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:test")),
                UUID.randomUUID(), 140, "a".repeat(64));
        return new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, List.of(store), List.of(), HOUSE,
                List.of(ProductionStationOwnerState.fresh(registration, HOME, spec)), List.of(PERSON), base.clinical(), base.economy(), base.security(),
                Optional.empty(), Optional.empty(), Optional.empty(), 0, Map.of());
    }
    @Test void readyTripCannotSpendHouseholdBreadForTwoUnusableWheat() {
        var input = at(bakery(0, 8, 16, 8), RULES.residentLife().dayTicks() * 2L);
        var lane = ownTrip(input, "minecraft:wheat", 2, 16, 1000, input.window().ticks());
        var result = runMarket(input, lane);
        assertTrue(result.sourcingSelections().stream().noneMatch(value -> value.offer().equals(lane.reference().value())));
        assertTrue(result.consumptions().isEmpty(), "a rejected trip must not reserve the household's rations");
        assertTrue(result.definition().orElseThrow().transport().isEmpty());
        assertEquals(16, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD), "a forecast must never spend actual food");
    }
    @Test void finiteFuelImportCanWinAndItsCommitmentSurvivesExecutionProjection() {
        var input = bakery(64, 0, 2, 4);
        var originalLane = ownTrip(input, "minecraft:coal", 8, 2, 100, 1000);
        var lane = new TradeMarketPricing.Offer(originalLane.reference(), originalLane.buyer(), originalLane.seller(), originalLane.organizer(),
                originalLane.item(), originalLane.quantity(), new FixedScalar(2), originalLane.delivery(), originalLane.collection(),
                originalLane.deliveryTicks(), originalLane.atTick(), originalLane.expires(), originalLane.departure(),
                originalLane.preparation(), originalLane.requirements(), originalLane.organizerApproved());
        var result = runMarket(input, lane);
        assertTrue(result.sourcingSelections().stream().anyMatch(value -> value.offer().equals(lane.reference().value())), () -> result.coverage() + " coal=" + result.supply().require("minecraft:coal") + " roots=" + result.targets());
        assertEquals(List.of(lane.requirements().consumption().orElseThrow()), result.consumptions());
        var approved = result.definition().orElseThrow().transport().orElseThrow();
        assertEquals(lane.reference(), approved.reference());
        assertEquals(result.sourcingSelections().getFirst().quantity(), approved.quantity(), "approval covers the selected finite lot");
        assertTrue(result.coverage().orElseThrow().obligationsCovered());
        var execution = market(input, lane).projectExecution(input, result).demand();
        var commitments = execution.definition().orElseThrow().commitments();
        assertEquals(2L, commitments.inputs().get(FoodCatalog.BREAD));
        assertTrue(commitments.workerTicks().get(PERSON.id().value()) > 0);
        assertEquals(approved, execution.definition().orElseThrow().transport().orElseThrow());

        var before = market(input, lane);
        var unrelated = new TradeMarketPricing.Offer(new SubjectId("trade:unselected-iron"), lane.buyer(), lane.seller(), lane.organizer(),
                "minecraft:iron_ingot", 10, new FixedScalar(50), lane.delivery(), lane.collection(), lane.deliveryTicks(), 0, lane.expires());
        var checked = new java.util.concurrent.atomic.AtomicInteger();
        var published = new FrontierV3OwnedManufacturing.Market.Publications(List.of(lane, unrelated), List.of(), Optional.of(Map.of(
                new FrontierV3OwnedManufacturing.Market.QuoteKey(lane.reference(), false), () -> { checked.incrementAndGet(); return FrontierV3OwnedManufacturing.Market.QuoteCapacity.available(lane.quantity()); },
                new FrontierV3OwnedManufacturing.Market.QuoteKey(unrelated.reference(), false), () -> { throw new AssertionError("unselected qualification"); })));
        // Native admission must not re-run the lazy stock/crew qualification.
        Supplier<List<TradeMarketPricing.Offer>> forbidden = () -> { throw new AssertionError("qualification on the native drain"); };
        var changed = new FrontierV3OwnedManufacturing.Market(before.cash(), before.receivables(), List.of(999L), List.of(forbidden), List.of(), 1,
                before.switchingSavings(), before.labour(), List.of(), Map.of(), List.of(), Optional.empty(), Optional.of(published));
        assertNotEquals(before.basis(), changed.basis());
        assertEquals("READY", before.selectedGate(changed, result, false), "unselected quote revisions cannot veto the selected food chain");
        assertEquals(0, checked.get(), "native admission only reads published terms");
        assertEquals("READY", before.selectedGate(changed, result, true));
        assertEquals(1, checked.get(), "the worker qualifies only the selected key, once");
        assertFalse(changed.projectExecution(input, result).demand().requests().isEmpty(), "current-stock projection still produces an executable plan");
        var receivable = new FrontierV3OwnedManufacturing.Market(before.cash() - 10, 10, List.of(), List.of(() -> List.of(lane)), List.of(), 0,
                before.switchingSavings(), before.labour(), List.of(), Map.of());
        assertEquals("READY", receivable.selectedGate(changed, result, false), "payment of a receivable into cash cannot revoke a funded selection");

        var renewed = new TradeMarketPricing.Offer(lane.reference(), lane.buyer(), lane.seller(), lane.organizer(), lane.item(), lane.quantity() + 1,
                lane.goods(), lane.delivery(), lane.collection(), lane.deliveryTicks(), 1, lane.expires(), lane.departure(),
                lane.preparation().map(value -> new TradeMarketPricing.Preparation(value.consumption(), value.deadline() - 1)), lane.requirements(), lane.organizerApproved());
        assertEquals("READY", before.selectedGate(market(at(input, 1), renewed), result, true), "a new timestamp and unused capacity do not change the selected lot or absolute deadline");

        var capacity = new java.util.concurrent.atomic.AtomicInteger(approved.quantity());
        var currentCapacity = new FrontierV3OwnedManufacturing.Market.Publications(
                List.of(renewed.lot(approved.quantity()).organizationApproved(true)), List.of(), Optional.of(Map.of(
                new FrontierV3OwnedManufacturing.Market.QuoteKey(lane.reference(), false), () -> FrontierV3OwnedManufacturing.Market.QuoteCapacity.available(capacity.get()))));
        var reduced = new FrontierV3OwnedManufacturing.Market(before.cash(), 0, List.of(), List.of(forbidden), List.of(), 1,
                before.switchingSavings(), before.labour(), List.of(), Map.of(), List.of(), Optional.empty(), Optional.of(currentCapacity));
        assertEquals("READY", market(at(input, 1), renewed).selectedGate(reduced, result, true),
                "losing unused quote capacity cannot revoke the selected lot");
        capacity.decrementAndGet();
        assertTrue(before.selectedGate(reduced, result, true).startsWith("SELECTED_PURCHASE_CHANGED/"),
                "a shortage in the selected lot itself must still reject the proposal");

        var cheaper = new TradeMarketPricing.Offer(lane.reference(), lane.buyer(), lane.seller(), lane.organizer(), lane.item(), lane.quantity(),
                new FixedScalar(lane.goods().raw() - 1), lane.delivery(), lane.collection(), lane.deliveryTicks(), lane.atTick(), lane.expires(),
                lane.departure(), lane.preparation(), lane.requirements(), false);
        assertEquals("READY", before.selectedGate(market(input, cheaper), result, true),
                "a cheaper own collection preserves its funded purchase and transport preparation");
        assertEquals(cheaper.reference(), TradeMarketPricing.selectedOperation(lane.buyer(), List.of(cheaper),
                Map.of(lane.buyer(), result.sourcingSelections()), List.of(), before.labour(), 1).orElseThrow().reference(),
                "the accepted cash ceiling must still start provisioning after the price falls");
        var slower = new TradeMarketPricing.Offer(cheaper.reference(), cheaper.buyer(), cheaper.seller(), cheaper.organizer(), cheaper.item(), cheaper.quantity(),
                cheaper.goods(), cheaper.delivery(), true, cheaper.deliveryTicks() + 1, cheaper.atTick(), cheaper.expires(),
                cheaper.departure(), cheaper.preparation(), cheaper.requirements(), cheaper.organizerApproved());
        assertTrue(before.selectedGate(market(input, slower), result, true).endsWith("JOURNEY_COST_OR_DURATION_CHANGED"),
                "a discount cannot hide changed physical requirements");

        var expensive = new TradeMarketPricing.Offer(lane.reference(), lane.buyer(), lane.seller(), lane.organizer(), lane.item(), lane.quantity(),
                new FixedScalar(lane.goods().raw() + 1), lane.delivery(), lane.collection(), lane.deliveryTicks(), lane.atTick(), lane.expires(),
                lane.departure(), lane.preparation(), lane.requirements(), lane.organizerApproved());
        assertTrue(before.selectedGate(market(input, expensive), result, true).startsWith("SELECTED_PURCHASE_CHANGED/"));
        var unavailablePublication = new FrontierV3OwnedManufacturing.Market.Publications(List.of(lane), List.of(), Optional.of(Map.of(
                new FrontierV3OwnedManufacturing.Market.QuoteKey(lane.reference(), false), () -> FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("TEST_STOCK_UNAVAILABLE"))));
        var unavailable = new FrontierV3OwnedManufacturing.Market(before.cash(), 0, List.of(), List.of(() -> List.of()), List.of(), 1,
                before.switchingSavings(), before.labour(), List.of(), Map.of(), List.of(), Optional.empty(), Optional.of(unavailablePublication));
        assertTrue(before.selectedGate(unavailable, result, true).startsWith("SELECTED_PURCHASE_CHANGED/"), "withdrawn stock/crew qualification must still reject");
        assertTrue(before.selectedGate(unavailable, result, true).endsWith("/TEST_STOCK_UNAVAILABLE"), "the actual qualification cause must survive the market boundary");
        var poor = new FrontierV3OwnedManufacturing.Market(0, 0, List.of(), List.of(() -> List.of(lane)), List.of(), 1,
                before.switchingSavings(), before.labour(), List.of(), Map.of());
        assertEquals("SELECTED_BUDGET_CHANGED", before.selectedGate(poor, result, true));
        var expired = new FrontierV3OwnedManufacturing.Market(before.cash(), 0, List.of(), List.of(() -> List.of(lane)), List.of(), lane.expires(),
                before.switchingSavings(), before.labour(), List.of(), Map.of());
        assertTrue(before.selectedGate(expired, result, true).startsWith("SELECTED_PURCHASE_CHANGED/"));
    }
    @Test void anUnrelatedDistantQuoteCannotEnlargeTheUsefulNearbyTripsProductionProblem() {
        var input = bakery(64, 0, 2, 4);
        var near = ownTrip(input, "minecraft:coal", 8, 2, 100, 1000, "near-fuel");
        var far = ownTrip(input, "minecraft:wheat", 2, 100, input.window().ticks() * 4, input.window().ticks() * 8, "far-unusable-grain");
        var seller = BOOT.settlements().get(1).id();
        var foreign = new TradeMarketPricing.Offer(new SubjectId("trade:far-foreign-sword"), HOME, seller, seller,
                "minecraft:iron_sword", 1, new FixedScalar(100_000_000),
                new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                input.window().ticks() * 12, 0, 100_000);
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        for (boolean secondOwnTrip : List.of(false, true)) {
            var offers = new ArrayList<>(List.of(foreign, near));
            if (secondOwnTrip) offers.add(far);
            var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(() -> offers), List.of(), 0,
                    policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of(), List.of(), Optional.empty(),
                    Optional.of(new FrontierV3OwnedManufacturing.Market.Publications(offers, List.of())));
            var result = runMarket(input, market);
            assertEquals(near.reference(), result.definition().orElseThrow().transport().orElseThrow().reference());
            assertEquals(input.window().ticks() + near.preparationTicks(input.tick()) + 1000, input.resultHorizon(result),
                    "compare this journey with staying home over its own equal window; the unused far quotation cannot add eight days of production");
            assertTrue(result.sourcingSelections().stream().noneMatch(value -> value.offer().equals(far.reference().value())));
        }
    }
    @Test void deferredFuelImportIncludesBakingBeforeTravelInTheCommonPlanningWindow() {
        var input = bakery(256, 4, 0, 4);
        var inquiry = ownTrip(input, "minecraft:coal", 8, 14, 60_000, 120_000);
        // Native inquiries specify delivery by travel + the preparation window.
        // Merely using the preparation window here hides the missing prefix.
        var lane = deferred(inquiry, 60_000 + input.window().ticks());
        var result = runMarket(input, lane);
        assertTrue(result.sourcingSelections().stream().anyMatch(value -> value.offer().equals(lane.reference().value())),
                () -> "locally preparable food must leave time to use the imported fuel: " + result.coverage());
        assertEquals(14L, result.definition().orElseThrow().commitments().inputs().get(FoodCatalog.BREAD));
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD), "forecasting must not create the rations");
        assertTrue(result.coverage().orElseThrow().obligationsCovered());
        assertEquals(List.of(lane.requirements().consumption().orElseThrow()), result.consumptions());
        var execution = market(input, lane).projectExecution(input, result).demand();
        assertEquals(14L, execution.definition().orElseThrow().commitments().inputs().get(FoodCatalog.BREAD));
        assertEquals(lane.reference(), execution.definition().orElseThrow().transport().orElseThrow().reference());
    }
    @Test void deferredFuelCannotBakeItsOwnPredepartureRations() {
        var input = bakery(256, 0, 0, 4);
        var inquiry = ownTrip(input, "minecraft:coal", 8, 14, 60_000, 120_000);
        var lane = deferred(inquiry, 60_000 + input.window().ticks());
        var result = runMarket(input, lane);
        assertTrue(result.consumptions().isEmpty());
        assertTrue(result.definition().orElseThrow().transport().isEmpty(), "future fuel cannot fund the food needed to collect it");
    }
    @Test void jointTripPreservesUrgentMealsAndKeepsTheirDeadlineDuringExecutionProjection() {
        var input = at(bakery(256, 6, 0, 4), RULES.residentLife().dayTicks() * 2L);
        var inquiry = ownTrip(input, "minecraft:coal", 8, 14, 60_000, 120_000);
        var lane = deferred(inquiry, 60_000 + input.window().ticks());
        var market = market(input, lane);
        var result = runMarket(input, market);
        var report = market.publications().orElseThrow().assessments().get(OwnedProductionDemand.Purpose.DOMESTIC);
        var without = (DomesticProductionCoverage) report.get("withoutTripCoverage");
        var candidate = (DomesticProductionCoverage) report.get("candidateCoverage");
        assertNotNull(candidate, () -> report.toString());
        assertTrue(without.urgent().getOrDefault(FoodCatalog.BREAD, 0L) > 0);
        assertEquals(without.horizon(), candidate.horizon());
        assertEquals(DomesticProductionCoverage.ConstraintStatus.FEASIBLE, candidate.constraints());
        assertTrue(candidate.urgent().get(FoodCatalog.BREAD) >= without.urgent().get(FoodCatalog.BREAD));
        assertTrue(result.sourcingSelections().stream().anyMatch(value -> value.offer().equals(lane.reference().value())), () -> report.toString());
        assertTrue(candidate.quantities().get(FoodCatalog.BREAD) > without.quantities().get(FoodCatalog.BREAD));
        var minimum = result.definition().orElseThrow().commitments().minimumUrgent();
        assertFalse(minimum.isEmpty());
        var execution = market.projectExecution(at(input, input.tick() + 100), result).demand();
        assertEquals(minimum, execution.definition().orElseThrow().commitments().minimumUrgent(), "reprojection must not move the deadline forward");
        assertEquals(14L, execution.definition().orElseThrow().commitments().inputs().get(FoodCatalog.BREAD));
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }
    @Test void anInfeasiblePreferredTripDoesNotHideAnotherTripThatCanFeedTheHouseholdAndCrew() {
        var input = at(bakery(256, 3, 0, 8), RULES.residentLife().dayTicks() * 2L);
        var preferred = deferred(ownTrip(input, "minecraft:coal", 8, 14, 60_000, 120_000), 60_000 + input.window().ticks());
        var alternative = deferred(ownTrip(input, "minecraft:coal", 8, 2, 60_000, 120_000, "z-shorter-trip"), 60_000 + input.window().ticks());
        assertTrue(runMarket(input, alternative).definition().orElseThrow().transport().isPresent(), "the alternative must be independently admissible");
        var lanes = List.of(preferred, alternative);
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(() -> lanes), List.of(), input.tick(),
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of(), List.of(), Optional.empty(),
                Optional.of(new FrontierV3OwnedManufacturing.Market.Publications(lanes, List.of())));
        var result = runMarket(input, market);
        assertEquals(alternative.reference(), result.definition().orElseThrow().transport().orElseThrow().reference(),
                "a preliminary price preference cannot exclude an independently feasible departure");
        var coverage = result.coverage().orElseThrow();
        assertEquals(DomesticProductionCoverage.ConstraintStatus.FEASIBLE, coverage.constraints());
        for (var floor : result.definition().orElseThrow().commitments().minimumUrgent())
            assertTrue(coverage.urgent().getOrDefault(floor.item(), 0L) >= floor.quantity());
        assertEquals(List.of(alternative.requirements().consumption().orElseThrow()), result.consumptions());
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }
    @Test void anUnresolvedTripCannotReserveTheHouseholdsUrgentBread() {
        var input = at(bakery(256, 3, 0, 8), RULES.residentLife().dayTicks() * 2L);
        var inquiry = ownTrip(input, "minecraft:coal", 8, 14, 60_000, 120_000);
        var lane = deferred(inquiry, 60_000 + input.window().ticks());
        var market = market(input, lane);
        var result = runMarket(input, market);
        var report = market.publications().orElseThrow().assessments().get(OwnedProductionDemand.Purpose.DOMESTIC);
        var candidate = (DomesticProductionCoverage) report.get("candidateCoverage");
        assertNotNull(candidate, () -> report.toString());
        assertNotEquals(DomesticProductionCoverage.ConstraintStatus.FEASIBLE, candidate.constraints(), () -> report.toString());
        assertFalse(candidate.obligationsCovered(), "unfinished or disproven coverage cannot reserve urgent household food");
        assertTrue(result.consumptions().isEmpty());
        assertTrue(result.definition().orElseThrow().transport().isEmpty());
    }
    @Test void readyLoadCannotBeBackedByBreadThatOnlyAppearsLater() {
        var input = bakery(64, 0, 0, 4);
        var lane = ownTrip(input, "minecraft:coal", 8, 2, 100, 1000);
        var result = runMarket(input, lane);
        assertTrue(result.consumptions().isEmpty(), "READY requires its load now, not after hypothetical baking");
        assertTrue(result.definition().orElseThrow().transport().isEmpty());
    }
    @Test void futureLoadDoesNotFeedCurrentlyHungryCrewAndAbsenceUsesOnlyScheduledWork() {
        var input = bakery(64, 8, 0, 4);
        var lane = ownTrip(input, "minecraft:coal", 8, 2, 100, 24000);
        var use = lane.requirements().consumption().orElseThrow();
        var current = input.activities().people().get(PERSON.id());
        // Advance normal metabolism to an actual hunger instant; no fake meal/receipt.
        long tick = current.nutrition().ticksUntilEmpty(RULES.residentLife(), PERSON.characteristics().effectiveMetabolismPermille(0));
        var hungry = at(input, tick);
        var resources = hungry.commitments(List.of(use), List.of(lane.requirements()), 20000);
        assertEquals(0L, resources.urgentCoverage().getOrDefault(FoodCatalog.BREAD, 0L), "unloaded future food cannot cover hunger now");
        var schedule = SettlementDailySchedule.from(RULES.residentLife());
        assertEquals(schedule.workTicksBetween(tick + 20000, Math.min(24000, hungry.window().ticks() - 20000)),
                resources.workerTicks().get(PERSON.id().value()));
        assertTrue(schedule.workTicksBetween(0, 100_000_000L) < 100_000_000L, "calendar time away is not all domestic work time");
        var active = hungry.commitments(List.of(use), List.of(lane.requirements()), hungry.window().ticks(), true);
        assertEquals(schedule.workTicksBetween(tick, 24000), active.workerTicks().get(PERSON.id().value()),
                "an admitted crew is already busy even while replenishment is outstanding");
    }
    @Test void unusedCrewTimeDoesNotInventAProductionLossForReleasedStock() {
        var input = bakery(0, 8, 2, 4); var peer = BOOT.settlements().get(1).id();
        for (boolean currentSupply : List.of(false, true)) for (long travelWork : List.of(0L, 1L)) {
            var lane = new TradeMarketPricing.Offer(new SubjectId("trade:released-coal"), peer, HOME, HOME, "minecraft:coal", 1,
                    new FixedScalar(1), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, travelWork),
                    false, 100, 0, 100_000).requiring(new TradeMarketPricing.Requirements(Optional.empty(), Map.of(PERSON.id(), 100L)));
            var selection = new SourcingMarket.Selection(lane.reference().value(), lane.item(), 1, lane.invoice(1), lane.deliveryTicks(),
                    ProcurementSelection.Departure.READY, Optional.of(HOME));
            var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
            var market = new FrontierV3OwnedManufacturing.Market(0, 0, List.of(), List.of(() -> List.of(lane)), List.of(), 0,
                    policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of(peer, List.of(selection)), List.of(), Optional.empty(),
                    Optional.of(new FrontierV3OwnedManufacturing.Market.Publications(List.of(lane), List.of())));
            var continuation = new ProductionPlanningContinuation(); Optional<OwnedProductionDemand.Result> completed = Optional.empty();
            for (int visit = 0; visit < 1024 && completed.isEmpty(); visit++)
                completed = continuation.advance(() -> currentSupply ? market.calculateCurrentSupply(input)
                        : market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC));
            var result = completed.orElseThrow();
            assertEquals(0, market.cash(), "the seller needs the proceeds from finite released stock");
            assertTrue(result.definition().orElseThrow().transport().isPresent(), "nominal journey time is not proof of displaced production");
            var facts = market.publications().orElseThrow().assessments().get(OwnedProductionDemand.Purpose.DOMESTIC);
            var difference = (io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPortfolioValue.Difference) facts.get("valueDifference");
            assertTrue(difference.contribution() > 0);
            assertTrue(result.coverage().orElseThrow().horizon() >= input.window().ticks() + 100,
                    "every dispatch compares through return and another replenishment window");
            assertEquals(8, input.stock().resources().totalQuantity(HOME, "minecraft:coal"), "advice never transfers the cargo");
        }
    }
    @Test void releasingBreadCannotHideHouseholdLossOrReplacementCost() {
        var input = bakery(256, 64, 17, 4); var peer = BOOT.settlements().get(1).id();
        var lane = new TradeMarketPricing.Offer(new SubjectId("trade:released-household-bread"), peer, HOME, HOME, FoodCatalog.BREAD, 1,
                new FixedScalar(1), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false, 100, 0, 100_000);
        var selection = new SourcingMarket.Selection(lane.reference().value(), lane.item(), 1, lane.invoice(1), lane.deliveryTicks(),
                ProcurementSelection.Departure.READY, Optional.of(HOME));
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(0, 0, List.of(), List.of(() -> List.of(lane)), List.of(), 0,
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of(peer, List.of(selection)), List.of(), Optional.empty(),
                Optional.of(new FrontierV3OwnedManufacturing.Market.Publications(List.of(lane), List.of())));
        var result = runMarket(input, market);
        var facts = market.publications().orElseThrow().assessments().get(OwnedProductionDemand.Purpose.DOMESTIC);
        assertEquals(true, facts.get("retained"));
        var candidate = (DomesticProductionCoverage) facts.get("candidateCoverage");
        var domestic = (DomesticProductionCoverage) facts.get("withoutTripCoverage");
        assertTrue(candidate.obligationsCovered());
        assertTrue(candidate.quantities().get(FoodCatalog.BREAD) < domestic.quantities().get(FoodCatalog.BREAD)
                || candidate.expenditure().orElseThrow().total() > domestic.expenditure().orElseThrow().total(),
                "the sold loaf must reduce household service or require additional production");
        assertTrue(result.definition().orElseThrow().transport().isEmpty(), "positive sale proceeds cannot make the replacement baking free");
    }
    @Test void sellingCoalCanFinanceGrainButOnlyTheFirstPhysicalStepEntersTheAcceptedPlan() {
        var input = medicallySupplied(bakery(0, 8, 2, 4));
        var peer = BOOT.settlements().get(1).id();
        var crew = new TradeMarketPricing.Requirements(Optional.empty(), Map.of(PERSON.id(), 200L));
        var sale = new TradeMarketPricing.Offer(new SubjectId("trade:exchange-coal"), peer, HOME, HOME, "minecraft:coal", 4,
                new FixedScalar(1000), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), false,
                100, 0, 100_000).requiring(crew);
        var purchase = new TradeMarketPricing.Offer(new SubjectId("trade:exchange-grain"), HOME, peer, HOME, "minecraft:wheat", 64,
                new FixedScalar(10), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), true,
                100, 0, 100_000).requiring(crew);
        var export = new TradeMarketPricing.ProspectiveExport(sale, new FixedScalar(2000), 100_000, input.window().ticks(), 100);
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var market = new FrontierV3OwnedManufacturing.Market(0, 0, List.of(), List.of(() -> List.of(purchase)), List.of(() -> List.of(export)), 0,
                policy.switchingSavingsPermille(), 0, List.of(), Map.of());
        var publications = new ArrayList<ProductionForecast.FoodCapacity>();
        var continuation = new ProductionPlanningContinuation(ProductionForecast.FoodCapacity.class, publications::add); Optional<OwnedProductionDemand.Result> result = Optional.empty();
        for (int visit = 0; visit < 2048 && result.isEmpty(); visit++) result = continuation.advance(() -> market.calculate(input));
        var accepted = result.orElseThrow();
        var cycle = accepted.definition().orElseThrow().exchange().orElseThrow(() -> new AssertionError(accepted.pendingAssessments() + " coverage=" + accepted.coverage() + " demand=" + accepted.supply().demands()));
        assertEquals(sale.reference(), cycle.sale().order().lane().reference());
        assertTrue(cycle.quantity() > 0);
        assertTrue(cycle.purchaseDeparture() >= 200, "the same crew must return before its next departure");
        assertEquals(4L, accepted.definition().orElseThrow().commitments().inputs().get("minecraft:coal"));
        assertTrue(accepted.sourcingSelections().isEmpty(), "future settlement cannot fund a current purchase");
        assertEquals(8, input.stock().resources().totalQuantity(HOME, "minecraft:coal"));
        assertEquals(0, input.stock().resources().totalQuantity(HOME, "minecraft:wheat"));
        var projected = market.projectExecution(input, accepted).demand();
        assertEquals(cycle, projected.definition().orElseThrow().exchange().orElseThrow());
        assertTrue(publications.stream().allMatch(value -> value.supply().capacity().getOrDefault(FoodCatalog.BREAD, 0L) <= 2),
                "a hypothetical future import cannot publish independent food capacity");
    }
    @Test void aRetainedPaidExchangeRequotesItsRemainingPurchaseAgainstActualCash() {
        var input = bakery(0, 4, 2, 4); var peer = BOOT.settlements().get(1).id();
        var goal = new TradeExchangeIntent(peer, "minecraft:coal", 4, peer, "minecraft:wheat", 6,
                0, 200000, 100, 300, Optional.of(new SubjectId("trade:paid-sale")), true, Optional.empty(), 0, 0);
        var lane = new TradeMarketPricing.Offer(new SubjectId("trade:renewed-grain-quote"), HOME, peer, HOME, "minecraft:wheat", 64,
                new FixedScalar(10), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0), true, 100, 0, 100_000);
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        for (long cash : List.of(0L, 60L)) {
            var market = new FrontierV3OwnedManufacturing.Market(cash, 0, List.of(), List.of(() -> List.of(lane)), List.of(), 0,
                    policy.switchingSavingsPermille(), 0, List.of(), Map.of(), List.of(), Optional.of(goal));
            var continuation = new ProductionPlanningContinuation(); Optional<OwnedProductionDemand.Result> result = Optional.empty();
            for (int visit = 0; visit < 2048 && result.isEmpty(); visit++) result = continuation.advance(() -> market.calculate(input));
            long bought = result.orElseThrow().sourcingSelections().stream().filter(value -> value.item().equals(goal.purchaseItem())).mapToLong(value -> value.quantity()).sum();
            if (cash == 0) assertEquals(0, bought, "a completed sale is not a substitute for the current finance balance");
            else assertTrue(bought > 0 && bought <= 6, "the continued goal uses a new quote and a finite funded lot");
        }
    }
    private static OwnedProductionDemand.Result runMarket(FrontierV3OwnedManufacturing.Input input, TradeMarketPricing.Offer lane) {
        return runMarket(input, market(input, lane));
    }
    private static OwnedProductionDemand.Result runMarket(FrontierV3OwnedManufacturing.Input input, FrontierV3OwnedManufacturing.Market market) {
        var continuation = new ProductionPlanningContinuation(); Optional<OwnedProductionDemand.Result> result = Optional.empty();
        for (int visit = 0; visit < 1024 && result.isEmpty(); visit++) result = continuation.advance(() -> market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC));
        return result.orElseThrow();
    }
    private static FrontierV3OwnedManufacturing.Market market(FrontierV3OwnedManufacturing.Input input, TradeMarketPricing.Offer lane) {
        var policy = RULES.goodsTrade().supplyPlanning().sourcing().orElseThrow();
        return new FrontierV3OwnedManufacturing.Market(1_000_000_000L, 0, List.of(), List.of(() -> List.of(lane)), List.of(), input.tick(),
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of(), List.of(), Optional.empty(),
                Optional.of(new FrontierV3OwnedManufacturing.Market.Publications(List.of(lane), List.of())));
    }
    private static TradeMarketPricing.Offer ownTrip(FrontierV3OwnedManufacturing.Input input, String item, int quantity, int rations, long delivery, long away) {
        return ownTrip(input, item, quantity, rations, delivery, away, "finite-resource-test");
    }
    private static TradeMarketPricing.Offer ownTrip(FrontierV3OwnedManufacturing.Input input, String item, int quantity, int rations, long delivery, long away, String identity) {
        var quote = new SubjectId("trade:" + identity);
        var use = new ResourceConsumptionCommitment(new SubjectId("transport:" + identity), quote,
                owner(CanonicalOwnerId.Kind.TRANSPORT), FoodCatalog.BREAD, rations,
                Set.of(new ResourceCustody.Container(input.stores().getFirst().id())), ClaimPurpose.EXPEDITION_SUPPLY);
        return new TradeMarketPricing.Offer(quote, HOME, BOOT.settlements().get(1).id(), HOME, item, quantity,
                new FixedScalar(1), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(new FixedScalar(0), 0), true,
                delivery, input.tick(), input.tick() + 100_000)
                .requiring(new TradeMarketPricing.Requirements(Optional.of(use), Map.of(PERSON.id(), away), Map.of(PERSON.id(), rations), Optional.empty(), 0))
                .preparing(use, input.window().ticks());
    }
    private static TradeMarketPricing.Offer deferred(TradeMarketPricing.Offer inquiry, long requiredBy) {
        return new TradeMarketPricing.Offer(inquiry.reference(), inquiry.buyer(), inquiry.seller(), inquiry.organizer(), inquiry.item(), inquiry.quantity(),
                inquiry.goods(), inquiry.delivery(), inquiry.collection(), inquiry.deliveryTicks(), inquiry.atTick(), inquiry.expires(),
                ProcurementSelection.Departure.DEFERRED, inquiry.preparation(), inquiry.requirements(), false)
                .preparing(inquiry.requirements().consumption().orElseThrow(), requiredBy);
    }
    /** Isolate cash/title planning while backing the independent, unchanged first-aid policy. */
    private static FrontierV3OwnedManufacturing.Input medicallySupplied(FrontierV3OwnedManufacturing.Input input) {
        assertEquals(0, input.stock().allocations().sequence());
        var lot = new ResourceLot(new SubjectId("lot:fixture-first-aid"), HOME, RULES.clinical().bandage(), 1, "fixture", List.of());
        var resources = input.stock().resources().issue(lot, new CustodyAccount(new SubjectId("custody:fixture-first-aid"),
                new ResourceCustody.Actor(input.living().getFirst().id()), Map.of(lot.id(), 1), Map.of(), Optional.of(new ActorItemSlot.Pocket(1))));
        var stock = OwnedStockFixtures.fresh(input.stock().owner(), resources, input.stock().controllers());
        return new FrontierV3OwnedManufacturing.Input(input.bootstrap(), input.home(), stock, input.stores(), input.equipment(),
                input.activities(), input.stations(), input.living(), input.clinical(), input.economy(), input.security(),
                input.field(), input.forest(), input.mining(), input.tick(), input.incoming(), input.surveys(), input.shipment(),
                input.mineralOpportunities(), input.window(), input.sourceBodies(), input.sourcePursuits(), input.materialTransits());
    }
    private static FrontierV3OwnedManufacturing.Input bakery(int wheat, int coal, int bread, int count) {
        var base = suppliedBakery(); var depot = base.stores().getFirst().id(); var account = ContainerResourceAccounts.id(new ResourceCustody.Container(depot));
        var lots = new TreeMap<SubjectId, ResourceLot>(); var held = new TreeMap<SubjectId, Integer>();
        for (var entry : Map.of("minecraft:wheat", wheat, "minecraft:coal", coal, FoodCatalog.BREAD, bread).entrySet()) if (entry.getValue() > 0) {
            var id = new SubjectId("lot:finite-" + entry.getKey().substring(entry.getKey().indexOf(':') + 1));
            lots.put(id, new ResourceLot(id, HOME, entry.getKey(), entry.getValue(), "fixture", List.of())); held.put(id, entry.getValue());
        }
        var resources = new FungibleResourceLedger(lots, Map.of(), Map.of(account,
                new CustodyAccount(account, new ResourceCustody.Container(depot), held, Map.of())), Map.of());
        var stock = OwnedStockFixtures.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY), resources, base.stock().controllers());
        var people = BOOT.settlements().getFirst().residents().stream().limit(count).map(person -> HumanPopulation.initialProfile(BOOT, person, 0)).toList();
        var house = SettlementActivityState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY), people.stream().map(ResidentProfile::id).toList(), RULES.residentLife());
        return new FrontierV3OwnedManufacturing.Input(BOOT, HOME, stock, base.stores(), List.of(), house, base.stations(), people,
                ClinicalOwnerState.fresh(owner(CanonicalOwnerId.Kind.CLINICAL), people.stream().map(ResidentProfile::id).toList()), base.economy(), base.security(),
                Optional.empty(), Optional.empty(), Optional.empty(), 0, Map.of());
    }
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
    @Test void initialAdviceWaitsForTheEconomicDecisionInsteadOfRunningAnotherPortfolioSolver() {
        var advice = new FrontierV3OwnedCropDemand(); var queue = new Queued(); var selected = input(0, 0);
        var fresh = new FrontierV3OwnedManufacturing.Input(selected.bootstrap(), selected.home(), selected.stock(), selected.stores(), selected.equipment(), selected.activities(),
                selected.stations(), selected.living(), selected.clinical(), SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY), ResidentWorkPermissions.none()),
                selected.security(), selected.field(), selected.forest(), selected.mining(), selected.tick(), selected.incoming());
        advice.advance(fresh, queue::schedule, () -> { });
        assertNull(queue.result); assertTrue(advice.current().isEmpty());
        advice.advance(selected, queue::schedule, () -> { }); queue.complete();
        advice.advance(selected, queue::schedule, () -> { });
        assertTrue(advice.current().orElseThrow().missing().get(ResourceSiteKind.WHEAT_FIELD) > 0);
    }
    @Test void cropAdviceUsesTheAcceptedRawNeedEvenWhenALocalRecalculationWouldSelectNone() {
        var before = input(64, 0);
        var selected = new FrontierV3OwnedManufacturing.Input(before.bootstrap(), before.home(), before.stock(), before.stores(), before.equipment(), before.activities(),
                before.stations(), before.living(), before.clinical(), economy(Map.of(ResourceSiteKind.COTTON_FIELD.resourceKind(), 17L)), before.security(),
                before.field(), before.forest(), before.mining(), before.tick(), before.incoming());
        assertEquals(17L, FrontierV3OwnedCropDemand.Advice.calculate(selected).missing().get(ResourceSiteKind.COTTON_FIELD),
                "the consumer must not replace its economic owner's selected shortfall with a private portfolio");
    }
    private static SettlementEconomyState economy(Map<String, Long> shortfalls) {
        var stocks = new TreeMap<String, SupplyPlanner.Stock>();
        RULES.goodsTrade().supplyPlanning().commodities().forEach((kind, policy) ->
                stocks.put(kind, new SupplyPlanner.Stock(0, 0, 0, shortfalls.getOrDefault(kind, 0L), 0, 0, 1, policy)));
        // Capacity process ids are not recipe item keys. Reading the accepted
        // plan must retain this valid source without parsing it as a recipe.
        var cotton = ResourceSiteKind.COTTON_FIELD.resourceKind();
        var source = new SupplyPlanner.Process("field-capacity:" + HOME.value() + "/cotton", cotton, 1, Map.of(), 0, Map.of(), 0,
                1, 1, Math.toIntExact(Math.max(1L, shortfalls.getOrDefault(cotton, 0L))), 0, Map.of());
        var supply = new SupplyPlanner().plan(stocks, List.of(source), List.of());
        var plan = new SettlementProductionPlan(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY), 1, Set.of(), Set.of(), List.of(), shortfalls, List.of(), supply, Map.of(), List.of());
        var initial = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY), ResidentWorkPermissions.none());
        return new SettlementEconomyState(initial.owner(), initial.revision() + 1, initial.permissions(), initial.guardTarget(), initial.offerSequence(),
                initial.pending(), initial.lastSettled(), Optional.of(plan), 1);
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
                economy(Map.of()),
                GuardRecruitmentState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY), RULES), Optional.empty(), Optional.empty(), Optional.empty(), tick, Map.of());
    }
}
