package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.internal.frontier.v3.trace.*;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pekko.actor.BootstrapSetup;
import org.apache.pekko.actor.setup.ActorSystemSetup;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.internal.frontier.v3.ownership.CultivationOwnerContinuationTest.*;

/** Accepted crop promises retain their actual shared harvest capacity. */
class CultivationToolSupportTest {
    @Test void creditedHighYieldHarvestKeepsTheCostlySuffixBacked() {
        var f = fixture(); var supply = cropSupply(f); var base = (CultivationProductionWitness) supply.request().witness();
        var curve = List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(3, 1),
                new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(4, 2),
                new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(5, 3));
        var witness = new CultivationProductionWitness(base.producer(), base.crop(), 0, 0, 0, base.layouts(), base.minimumWorkerSpeed(), base.labourCapacity(),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.OutputRelease(10, 3),
                        new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.OutputRelease(20, 4),
                        new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.OutputRelease(30, 5)), curve,
                new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity(base.tools().available(), curve), curve, List.of());
        var request = SourceProductionRequest.selected(witness, 5); var previous = supply.stock().allocations().plan().orElseThrow();
        var plan = new SettlementProductionPlan(previous.owner(), previous.sequence() + 1, previous.stores(), previous.managedItems(), List.of(), Map.of(witness.item(), 5L),
                List.of(), previous.supply(), Map.of(witness.item(), 5L), List.of(), List.of(), List.of(), List.of(request));
        var stock = supply.stock().apply(new ResourceAllocationChanged(supply.stock().owner(),
                new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var original = f.resources().tool();
        var low = original.apply(new ExactEquipmentChange.WorkUsed(original.owner(), new OwnerOperationId(f.fields().owner(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 3),
                f.resources().claim().operation(), new ToolUse(original.item(), 128), f.completion().effect()));
        var credited = new CultivationOwnerState(f.fields().owner(), 3, f.fields().landRevision(), f.fields().fields(), f.fields().grants(), Optional.empty(), 0, 1,
                Map.of(), f.fields().surfaces(), 0, Map.of(ResourceSiteKind.WHEAT_FIELD, 3L), Map.of(ResourceSiteKind.WHEAT_FIELD, 1L));
        var support = new CultivationToolSupport(credited, stock, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), List.of(low));
        assertEquals(2, CultivationProductionRequests.remaining(request, credited, stock)); assertEquals(0, support.deficit());
        assertFalse(support.allows(low.item().id(), ResourceSiteKind.WHEAT_FIELD, ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.WorkOutcome.TILLED, 0),
                "the two remaining one-item harvests need two wear, not the first three-item harvest's one wear");
        assertTrue(support.allows(low.item().id(), ResourceSiteKind.WHEAT_FIELD, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.WorkOutcome.HARVESTED, 1));
        var uncredited = new CultivationOwnerState(credited.owner(), 3, credited.landRevision(), credited.fields(), credited.grants(), Optional.empty(), 0, 1,
                Map.of(), credited.surfaces(), 0, Map.of(), Map.of());
        var threeWear = original.apply(new ExactEquipmentChange.WorkUsed(original.owner(), new OwnerOperationId(f.fields().owner(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 3),
                f.resources().claim().operation(), new ToolUse(original.item(), 127), f.completion().effect()));
        assertTrue(new CultivationToolSupport(uncredited, stock, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), List.of(threeWear))
                .allows(threeWear.item().id(), ResourceSiteKind.WHEAT_FIELD, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.WorkOutcome.HARVESTED, 1),
                "a cheaper-yield cell may precede the quoted high-yield cell when the whole promise remains backed");
        var twoSmall = new CultivationOwnerState(credited.owner(), 3, credited.landRevision(), credited.fields(), credited.grants(), Optional.empty(), 0, 1,
                Map.of(), credited.surfaces(), 0, Map.of(ResourceSiteKind.WHEAT_FIELD, 2L), Map.of(ResourceSiteKind.WHEAT_FIELD, 2L));
        var oneWear = original.apply(new ExactEquipmentChange.WorkUsed(original.owner(), new OwnerOperationId(f.fields().owner(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 3),
                f.resources().claim().operation(), new ToolUse(original.item(), 129), f.completion().effect()));
        var last = new CultivationToolSupport(twoSmall, stock, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), List.of(oneWear));
        assertFalse(last.allows(oneWear.item().id(), ResourceSiteKind.WHEAT_FIELD, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.WorkOutcome.HARVESTED, 1));
        assertTrue(last.allows(oneWear.item().id(), ResourceSiteKind.WHEAT_FIELD, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.WorkOutcome.HARVESTED, 3),
                "the remaining whole harvest still has to cover the promised output");
        var better = new CultivationOwnerState(credited.owner(), 3, credited.landRevision(), credited.fields(), credited.grants(), Optional.empty(), 0, 1,
                Map.of(), credited.surfaces(), 0, Map.of(ResourceSiteKind.WHEAT_FIELD, 4L), Map.of(ResourceSiteKind.WHEAT_FIELD, 1L));
        assertTrue(new CultivationToolSupport(better, stock, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), List.of(low))
                .allows(low.item().id(), ResourceSiteKind.WHEAT_FIELD, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.WorkOutcome.HARVESTED, 1),
                "a better actual harvest can finish the promise without spending the original action budget");
        var reordered = List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(1, 1),
                new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(2, 2),
                new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(5, 3),
                new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(6, 4),
                new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(7, 5));
        var five = new CultivationProductionWitness(base.producer(), base.crop(), 0, 0, 0, base.layouts(), base.minimumWorkerSpeed(), base.labourCapacity(),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.OutputRelease(30, 7)), reordered,
                new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity(base.tools().available(), reordered), reordered, List.of());
        var fivePlan = new SettlementProductionPlan(plan.owner(), plan.sequence() + 1, plan.stores(), plan.managedItems(), List.of(), Map.of(five.item(), 7L),
                List.of(), plan.supply(), Map.of(five.item(), 7L), List.of(), List.of(), List.of(), List.of(SourceProductionRequest.selected(five, 7)));
        var fiveStock = stock.apply(new ResourceAllocationChanged(stock.owner(), new OwnerOperationId(fivePlan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, fivePlan.sequence()), fivePlan));
        var fourWear = original.apply(new ExactEquipmentChange.WorkUsed(original.owner(), new OwnerOperationId(f.fields().owner(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 3),
                f.resources().claim().operation(), new ToolUse(original.item(), 126), f.completion().effect()));
        assertFalse(new CultivationToolSupport(credited, fiveStock, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), List.of(fourWear))
                .allows(fourWear.item().id(), ResourceSiteKind.WHEAT_FIELD, ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.WorkOutcome.TILLED, 0),
                "harvesting the third high-yield cell first leaves four low-yield harvests, not three");
    }
    @Test void optionalTillingCannotSpendPromisedHarvestWearButPlantingAndThatHarvestStillAdvance() {
        var f = fixture(); var first = f.job().work().orElseThrow().cell(); var secondPoint = first.workstation().offset(1, 0, 0);
        var second = new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(2), secondPoint.support().offset(0, 1, 0), secondPoint, secondPoint);
        var layout = new ResourceFieldLayout(1, 3, List.of(first, second), List.of());
        var old = f.fields().fields().declarations().get(f.job().site());
        var declaration = new ResourceSiteDeclaration(old.id(), old.settlementId(), old.facilityId(), old.kind(),
                new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(first.id(), ResourceFieldCycle.Soil.DIRT, second.id(), ResourceFieldCycle.Soil.DIRT)));
        var cycle = ResourceFieldCycle.restore(old.id(), layout, 1, Map.of(
                first.id(), new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false),
                second.id(), new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false)));
        var fields = new ResourceSiteState(Map.of(), Map.of(), Map.of()).declare(declaration, cycle);
        cycle = cycle.tilled(first.id()).planted(first.id()).advanceGrowth(first.id()); fields = fields.replace(fields.site(old.id()), cycle);
        var selected = f.job().transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        var owner = new CultivationOwnerState(f.fields().owner(), 2, f.fields().landRevision(), fields, f.fields().grants(), Optional.empty(), 0, 1,
                Map.of(selected.actor(), selected), Map.of(), 0, Map.of(), Map.of());
        var setup = new Fixture(f.resources(), owner, selected, f.completion(), f.stock()); var supply = cropSupply(setup);
        var effect = f.completion().effect(); var original = f.resources().tool();
        var low = original.apply(new ExactEquipmentChange.WorkUsed(original.owner(), new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 3),
                f.resources().claim().operation(), new ToolUse(original.item(), 129), effect));
        assertEquals(2, low.item().condition().remaining());
        var authority = new ResidentAuthorityState(selected.admission().target(), Optional.empty(), Map.of(owner.owner(), selected.admission().operation().sequence()),
                Map.of(owner.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), selected.admission().successor().generation(), Optional.of(f.resources().grant()),
                List.of(), Optional.empty(), Optional.of(selected.admission()), Optional.of(supply.person()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, owner.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(selected.actor()))));
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        java.util.function.BiFunction<ExactEquipmentState, ResourceFieldWorkTarget, CultivationWorkReview.Input> input = (tool, target) ->
                new CultivationWorkReview.Input(selected.actor(), Optional.of(selected), authority, f.resources().body(), economy, tool, supply.stock(), Optional.empty(),
                    Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.of(target), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 3, Optional.empty(), Optional.empty(),
                    target.cellId().equals(first.id()) ? 1 : 0, List.of(tool));
        assertTrue(CultivationWorkReview.review(owner, rules, input.apply(low, cycle.target(second.id()))).isEmpty(),
                "known replacement demand does not fund spending the last promised harvest wear");
        assertEquals(CultivationJob.Phase.TO_CELL, CultivationWorkReview.review(owner, rules, input.apply(original, cycle.target(second.id())))
                .orElseThrow().next().orElseThrow().phase(), "actual free wear permits independent preparation");
        var tilled = cycle.tilled(second.id());
        var prepared = new CultivationOwnerState.Changed(owner.revision(), fields.replace(fields.site(old.id()), tilled), owner.grants(), Optional.empty(), 0).apply(owner);
        assertEquals(ResourceFieldCycle.WorkOutcome.PLANTED, CultivationWorkReview.review(prepared, rules, input.apply(low, tilled.target(second.id())))
                .orElseThrow().next().orElseThrow().work().orElseThrow().outcome(), "sowing already prepared soil consumes no protected wear");
        var ripe = cycle;
        for (int stage = 1; stage < 7; stage++) ripe = ripe.advanceGrowth(first.id());
        var matured = new CultivationOwnerState.Changed(owner.revision(), fields.replace(fields.site(old.id()), ripe), owner.grants(), Optional.empty(), 0).apply(owner);
        var harvest = CultivationWorkReview.review(matured, rules, input.apply(low, ripe.target(first.id()))).orElseThrow().next().orElseThrow();
        assertEquals(Optional.of(supply.request().use()), harvest.work().orElseThrow().sourceUse());
        var worn = low.apply(new ExactEquipmentChange.WorkUsed(low.owner(), new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 4),
                f.resources().claim().operation(), new ToolUse(low.item(), 1), new OwnedWorkEffect(UUID.randomUUID(), effect.activity(), effect.actor(), effect.source())));
        assertTrue(CultivationProductionRequests.needsRenewal(List.of(supply.request()), supply.stock(), owner, Map.of(supply.request().witness().item(), 1L), rules, List.of(worn)),
                "lost backing must renew a still-positive source allowance");
    }
}
