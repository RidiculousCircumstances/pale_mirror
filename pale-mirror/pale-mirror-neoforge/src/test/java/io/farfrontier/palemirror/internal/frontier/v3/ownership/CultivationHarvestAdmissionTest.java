package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.internal.frontier.v3.ownership.CultivationOwnerContinuationTest.*;

class CultivationHarvestAdmissionTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-clinical-care-r35");

    @Test void retainedFarmerWithNewBetterHoeStartsTheAcceptedHarvestWithoutRewritingItsPromise() {
        var f = fixture(); var supply = cropSupply(f); var grant = f.resources().grant();
        var replacement = replacement(f, "minecraft:iron_hoe");
        var claim = replacement.reservation().orElseThrow();
        var old = f.job();
        var job = new CultivationJob(old.admission(), old.site(), CultivationJob.Phase.SELECT_CELL, claim, old.toolReturn(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), old.returnTo(), Optional.empty(), 2);
        var owner = new CultivationOwnerState.JobChanged(old.actor(), Optional.of(old), Optional.of(job)).apply(f.fields());
        var tools = List.of(f.resources().tool(), replacement);
        assertEquals(Optional.of(CultivationProductionRequests.SupportChange.ACTIVE_CAPACITY_CHANGED),
                CultivationProductionRequests.supportChange(owner, supply.stock(), RULES, tools),
                "a new current tool must renew the forecast before it earns its first source-bound harvest");
        var admission = CultivationProductionRequests.admission(supply.stock(), owner, job.site(), supply.person(), replacement.item(), RULES, tools);
        assertEquals(Optional.of(supply.request().use()), admission.use());
        var authority = new ResidentAuthorityState(job.admission().target(), Optional.empty(), Map.of(owner.owner(), job.admission().operation().sequence()),
                Map.of(owner.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), job.admission().successor().generation(), Optional.of(grant),
                List.of(), Optional.empty(), Optional.of(job.admission()), Optional.of(supply.person()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, owner.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, replacement, supply.stock(),
                Optional.empty(), Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(),
                Optional.of(old.work().orElseThrow().target()), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                false, true, true, 64, 3, Optional.empty(), Optional.empty(), 1, tools);
        var next = CultivationWorkReview.review(owner, RULES, input).orElseThrow().apply(owner).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.TO_CELL, next.phase());
        assertEquals(ResourceFieldCycle.WorkOutcome.HARVESTED, next.work().orElseThrow().outcome());
        assertEquals(Optional.of(supply.request().use()), next.work().orElseThrow().sourceUse());
        assertEquals(claim, next.toolClaim());
        assertFalse(((CultivationProductionWitness) supply.request().witness()).tools().available().containsKey(replacement.item().id().value()),
                "executing with spare wear must not add it to the original forecast pool");
    }

    @Test void admissionUsesCombinedRateAndActualEquipmentRatherThanWorkerSpeedOrInventedToolIdentity() {
        var f = fixture(); var supply = cropSupply(f); var base = (CultivationProductionWitness) supply.request().witness();
        var witness = new CultivationProductionWitness(base.producer(), base.crop(), base.capturedAtTick(), base.producedBefore(), base.harvestsBefore(),
                base.layouts(), base.minimumWorkerSpeed() + Math.max(1, base.minimumWorkerSpeed() / 4), base.labourCapacity(), base.releases(),
                base.labourLimits(), base.tools(), base.harvestWear(), base.continuations());
        var stock = allocate(supply.stock(), List.of(SourceProductionRequest.selected(witness, 1)));
        var iron = replacement(f, "minecraft:iron_hoe"); var tools = List.of(f.resources().tool(), iron);
        var plain = CultivationProductionRequests.admission(stock, f.fields(), f.job().site(), supply.person(), f.resources().tool().item(), RULES, tools);
        assertEquals(CultivationProductionRequests.AdmissionReason.RATE_BELOW_QUOTE, plain.reason());
        assertTrue(plain.actualRate() < plain.quotedRate());
        assertTrue(CultivationProductionRequests.admission(stock, f.fields(), f.job().site(), supply.person(), iron.item(), RULES, tools).use().isPresent(),
                "a worker below the captured worker-only speed can meet the actual forecast with a faster tool");
        assertEquals(CultivationProductionRequests.AdmissionReason.QUOTED_TOOL_FACTS_PENDING,
                CultivationProductionRequests.admission(stock, f.fields(), f.job().site(), supply.person(), iron.item(), RULES, List.of(iron)).reason());
        var phantom = new ExactItemStack(new SubjectId("item:not-published"), iron.item().economicOwnerId(), iron.item().itemKind(), 1,
                iron.item().custody(), iron.item().condition());
        assertEquals(CultivationProductionRequests.AdmissionReason.TOOL_UNAVAILABLE,
                CultivationProductionRequests.admission(stock, f.fields(), f.job().site(), supply.person(), phantom, RULES, tools).reason());
    }

    @Test void shortfallInWheatCannotFundSpendingCottonsLastPromisedToolWear() {
        var f = fixture(); var supply = cropSupply(f); var base = (CultivationProductionWitness) supply.request().witness();
        var idle = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.empty()).apply(f.fields());
        var held = f.resources().tool();
        var low = held.apply(new ExactEquipmentChange.WorkUsed(held.owner(), new OwnerOperationId(idle.owner(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 3),
                f.resources().claim().operation(), new io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse(held.item(), 129), f.completion().effect()));
        var curve = List.of(new FiniteProductionCapacity.Limit(1, 1));
        var wheat = new CultivationProductionWitness(base.producer(), ResourceSiteKind.WHEAT_FIELD, 0, 0, 0, base.layouts(), base.minimumWorkerSpeed(),
                base.labourCapacity(), List.of(new SupplyPlanner.OutputRelease(10, 1)), curve,
                new FiniteProductionCapacity(Map.of("item:lost-wheat-hoe", 1L), curve), curve, List.of());
        var at = f.job().returnTo().offset(4, 0, 0); var cell = new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(1), at.support().offset(0, 1, 0), at, at);
        var cottonId = new SubjectId("site:cotton"); var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var fields = idle.fields().declare(new ResourceSiteDeclaration(cottonId, idle.owner().subject(), new SubjectId("structure:cotton"), ResourceSiteKind.COTTON_FIELD,
                new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(cell.id(), ResourceFieldCycle.Soil.DIRT))), ResourceFieldCycle.restore(cottonId, layout, 1,
                    Map.of(cell.id(), new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false))));
        var grants = new HashMap<>(idle.grants());
        grants.put(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, cottonId),
                Set.of(new SiteUseState.Grant(new SubjectId("land:cotton"), SiteUseState.Kind.CULTIVATION, idle.owner().subject(), 1)));
        var owner = new CultivationOwnerState.Changed(idle.revision(), fields, grants, Optional.empty(), 0).apply(idle);
        var cotton = new CultivationProductionWitness(base.producer(), ResourceSiteKind.COTTON_FIELD, 0, 0, 0, Map.of(cottonId, layout.revision()),
                base.minimumWorkerSpeed(), base.labourCapacity(), List.of(new SupplyPlanner.OutputRelease(10, 1)), curve,
                new FiniteProductionCapacity(Map.of(low.item().id().value(), 1L), curve), curve, List.of());
        var stock = allocate(supply.stock(), List.of(SourceProductionRequest.selected(wheat, 1), SourceProductionRequest.selected(cotton, 1)));
        var support = new CultivationToolSupport(owner, stock, RULES, List.of(low));
        assertEquals(1, support.deficit());
        assertFalse(support.allows(low.item().id(), ResourceSiteKind.WHEAT_FIELD, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.WorkOutcome.HARVESTED, 1),
                "one wheat harvest would merely move the one-unit shortfall onto the healthy cotton promise");
        assertTrue(support.allows(low.item().id(), ResourceSiteKind.COTTON_FIELD, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.WorkOutcome.HARVESTED, 1));
        var spare = replacement(f, "minecraft:iron_hoe");
        assertTrue(new CultivationToolSupport(owner, stock, RULES, List.of(low, spare)).allows(spare.item().id(), ResourceSiteKind.WHEAT_FIELD,
                ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.WorkOutcome.HARVESTED, 1), "real spare wear can finish the impaired branch independently");
    }

    private static ResourceStockState allocate(ResourceStockState stock, List<SourceProductionRequest> requests) {
        var previous = stock.allocations().plan().orElseThrow(); var needs = new HashMap<String, Long>();
        requests.forEach(request -> needs.merge(request.witness().item(), request.quantity(), Long::sum));
        var plan = new SettlementProductionPlan(previous.owner(), previous.sequence() + 1, previous.stores(), needs.keySet(), List.of(), needs,
                List.of(), previous.supply(), needs, List.of(), List.of(), List.of(), requests);
        return stock.apply(new ResourceAllocationChanged(stock.owner(), new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
    }
    private static ExactEquipmentState replacement(Fixture f, String kind) {
        var original = f.resources().claim().expectedItem();
        var item = new ExactItemStack(new SubjectId("item:replacement-" + kind.substring(kind.indexOf(':') + 1)), original.economicOwnerId(), kind, 1,
                original.custody(), RULES.tools().require(kind).pristine());
        var stored = ExactEquipmentState.fresh(new CanonicalOwnerId(f.fields().owner().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item,
                f.resources().tool().permittedUses());
        var held = stored.apply(OwnedFieldEquipmentVisit.reserve(stored, f.resources().grant(), f.resources().claim().source(), 2));
        return new ExactEquipmentState(held.owner(), item.withCustody(new InventoryCustody.Actor(f.job().actor())), held.revision(), held.permittedUses(), held.acceptedSequences(),
                held.reservation(), held.lastAccepted(), held.transfer(), held.lastSettled(), held.meleeUse(), held.death(), held.rangedUse(), held.groundPickup(), held.playerToss(),
                held.groundLoss(), held.containerMove(), held.actorDrop(), held.coldUse(), held.lastWork());
    }
}
