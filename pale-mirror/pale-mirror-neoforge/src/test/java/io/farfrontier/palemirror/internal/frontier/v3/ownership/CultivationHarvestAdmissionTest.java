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

    @Test void acceptedOldCellsKeepWorkingAcrossExtensionsButNewAndDestructiveLayoutsNeedFreshAuthority() {
        var f = fixture(); var supply = cropSupply(f); var old = f.job();
        var selected = old.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        // Geometry grows between farmer batches. The accepted economic quote
        // survives that interval; the next farmer arrives at the newer layout.
        var seed = f.fields();
        var owner = new CultivationOwnerState(seed.owner(), seed.revision(), seed.landRevision(), seed.fields(), seed.grants(), Optional.empty(), 0, 0,
                Map.of(), seed.surfaces(), seed.plantTick(), seed.produced(), seed.harvests());
        var fields = owner.fields(); var cycle = fields.cycle(old.site()); var oldId = cycle.layout().cells().getFirst().id();
        for (int index = 2; index <= 3; index++) {
            var at = old.returnTo().offset(index, 0, 0); var id = new ResourceFieldLayout.CellId(index);
            var cell = new ResourceFieldLayout.Cell(id, at.support().offset(0, 1, 0), at, at); var ground = Map.of(id, ResourceFieldCycle.Soil.DIRT);
            fields = fields.extend(old.site(), cycle.layout().extend(List.of(cell), index + 1L, ground), ground); cycle = fields.cycle(old.site());
            var sowing = new HashSet<>(cycle.sowing().cells()); sowing.add(id);
            cycle = cycle.withSowing(cycle.sowing().revise(sowing)).tilled(id).planted(id);
            for (int stage = 0; stage < 7; stage++) cycle = cycle.advanceGrowth(id);
            fields = fields.replace(fields.site(old.site()), cycle);
        }
        owner = new CultivationOwnerState.Changed(owner.revision(), fields, owner.grants(), Optional.empty(), 0).apply(owner);
        owner = io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec.snapshot(owner));
        owner = new CultivationOwnerState(owner.owner(), owner.revision(), owner.landRevision(), owner.fields(), owner.grants(), Optional.empty(), 0, 1,
                Map.of(selected.actor(), selected), owner.surfaces(), owner.plantTick(), owner.produced(), owner.harvests());
        var admission = CultivationProductionRequests.admission(supply.stock(), owner, old.site(), supply.person(), f.resources().tool().item(), RULES, List.of(f.resources().tool()));
        assertEquals(Optional.of(supply.request().use()), admission.forCell(oldId).use());
        var diagnostic = CultivationSourceView.describe(supply.request(), owner, supply.stock(), RULES, List.of(f.resources().tool()));
        assertEquals("SELECTED", diagnostic.get("status"));
        assertEquals(1, diagnostic.get("preservedPrefixCount"));
        assertEquals(true, diagnostic.get("scopeReviewRequired"), "reviewing expansion does not refuse the accepted prefix");
        assertTrue(CultivationProductionRequests.supportChange(owner, supply.stock(), RULES, List.of(f.resources().tool())).isEmpty(),
                "a preserved prefix must not cancel the material programme that can still harvest it");
        var oldHarvest = harvest(f, supply, owner, cycle.target(oldId)).orElseThrow().next().orElseThrow();
        assertEquals(CultivationJob.Phase.TO_CELL, oldHarvest.phase());
        assertEquals(Optional.of(supply.request().use()), oldHarvest.work().orElseThrow().sourceUse());
        var newId = new ResourceFieldLayout.CellId(3);
        assertEquals(CultivationProductionRequests.AdmissionReason.CELL_OUTSIDE_QUOTE, admission.forCell(newId).reason());
        assertTrue(harvest(f, supply, owner, cycle.target(newId)).isEmpty(), "owner admission independently refuses an unquoted appended cell");
        var renewed = cropSupply(new Fixture(f.resources(), owner, selected, f.completion(), f.stock()));
        assertEquals(Optional.of(renewed.request().use()), harvest(f, renewed, owner, cycle.target(newId)).orElseThrow().next().orElseThrow().work().orElseThrow().sourceUse());
        var removed = cycle.layout().revise(cycle.layout().revision() + 1, cycle.layout().nextCellId(),
                cycle.layout().cells().stream().filter(cell -> !cell.id().equals(oldId)).toList(), cycle.layout().irrigationSlots());
        var revised = cycle.revised(removed, Set.of(oldId));
        var changed = new CultivationOwnerState(owner.owner(), owner.revision() + 1, owner.landRevision() + 1,
                new ResourceSiteState(owner.fields().declarations(), owner.fields().sites(), Map.of(old.site(), revised)), owner.grants(), Optional.empty(), 0, 1,
                Map.of(), Map.of(), owner.plantTick(), owner.produced(), owner.harvests());
        assertEquals(CultivationProductionRequests.AdmissionReason.FIELD_CHANGED,
                CultivationProductionRequests.admission(supply.stock(), changed, old.site(), supply.person(), f.resources().tool().item(), RULES, List.of(f.resources().tool())).reason());
        assertEquals(Optional.of(CultivationProductionRequests.SupportChange.FIELD_LAYOUT_CHANGED),
                CultivationProductionRequests.supportChange(changed, supply.stock(), RULES, List.of(f.resources().tool())));
    }

    @Test void actualQuotedPlantsWaitForTheirProducerClockButBareOrUnquotedCellsCannotBackAnOldSource() {
        var f = fixture(); var supply = cropSupply(f); var site = f.job().site();
        var original = f.fields().fields().cycle(site); var id = original.layout().cells().getFirst().id();
        var growing = ResourceFieldCycle.restore(site, original.layout(), original.epoch(), Map.of(id,
                new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.GROWING, 1, false, false)));
        var fields = f.fields().fields().replace(f.fields().fields().site(site), growing);
        var seed = f.fields();
        var unknown = new CultivationOwnerState(seed.owner(), seed.revision() + 1, seed.landRevision(), fields, seed.grants(), Optional.empty(),
                0, seed.workSequence(), Map.of(), Map.of(), seed.plantTick(), seed.produced(), seed.harvests());
        assertTrue(CultivationProductionRequests.reviewPursuit(supply.request(), unknown, supply.stock(), RULES, 1, false).isEmpty(),
                "semantic plants without saved preimages cannot promise biological progress");
        var image = CultivationSurface.empty(growing).captured(growing, ResourceFieldPhysicalSurface.chunkOf(growing.layout().cells().getFirst()),
                Map.of(id, ResourceFieldPhysicalSurface.Condition.of(growing.cell(id))));
        var owner = new CultivationOwnerState(seed.owner(), seed.revision() + 1, seed.landRevision(), fields, seed.grants(), Optional.empty(),
                0, seed.workSequence(), Map.of(), Map.of(site, image), seed.plantTick(), seed.produced(), seed.harvests());
        var pursuit = CultivationProductionRequests.reviewPursuit(supply.request(), owner, supply.stock(), RULES, 1, false).orElseThrow();
        var review = (OwnerReviewDependency) pursuit.preparation().orElseThrow().dependency();
        long boundary = CultivationProductionRequests.nextGrowthReviewTick(owner, RULES);
        assertEquals(OptionalLong.of(boundary), review.deadline());
        assertFalse(review.ready(boundary - 1, ignored -> owner.revision()));
        assertTrue(review.ready(boundary, ignored -> owner.revision()), "the actual growth service is due, not a completed harvest");
        assertTrue(review.ready(1, ignored -> owner.revision() + 1), "interference invalidates the captured plants before the timer");
        assertEquals(pursuit, CultivationProductionRequests.reviewPursuit(supply.request(), owner, supply.stock(), RULES, 2, false).orElseThrow(),
                "clock-only captures must not manufacture new source identities");
        var applying = CultivationProductionRequests.reviewPursuit(supply.request(), owner, supply.stock(), RULES, boundary, true).orElseThrow();
        assertInstanceOf(OwnerVersionDependency.class, applying.preparation().orElseThrow().dependency());
        assertNotEquals(pursuit.resultKey(), applying.resultKey(), "an in-flight Grow waits for its real owner publication, not an elapsed timer");
        assertEquals(0, supply.stock().resources().totalQuantity(owner.owner().subject(), supply.request().witness().item()));
        var at = f.job().returnTo().offset(2, 0, 0); var nextId = new ResourceFieldLayout.CellId(original.layout().nextCellId());
        var cell = new ResourceFieldLayout.Cell(nextId, at.support().offset(0, 1, 0), at, at);
        var ground = Map.of(nextId, ResourceFieldCycle.Soil.DIRT);
        var expanded = original.layout().extend(List.of(cell), nextId.value() + 1, ground);
        var after = ResourceFieldCycle.restore(site, expanded, original.epoch(), Map.of(
                id, new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, 0, false, false),
                nextId, new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.GROWING, 1, false, false)));
        var afterImage = CultivationSurface.empty(after).captured(after, ResourceFieldPhysicalSurface.chunkOf(cell),
                Map.of(nextId, ResourceFieldPhysicalSurface.Condition.of(after.cell(nextId))));
        var extendedFields = fields.extend(site, expanded, ground);
        var appended = new CultivationOwnerState(owner.owner(), owner.revision() + 1, owner.landRevision() + 1, extendedFields.replace(extendedFields.site(site), after),
                owner.grants(), Optional.empty(), 0, owner.workSequence(), Map.of(), Map.of(site, afterImage), owner.plantTick(), owner.produced(), owner.harvests());
        assertTrue(CultivationGrowth.canGrowCell(appended, after.target(nextId)), "the appended plant really is eligible, but isn't part of the accepted quote");
        assertFalse(CultivationProductionRequests.hasQuotedCrop(supply.request(), appended, ResourceFieldCycle.Crop.GROWING));
        assertTrue(CultivationProductionRequests.reviewPursuit(supply.request(), appended, supply.stock(), RULES, 1, false).isEmpty(),
                "a growing plant outside the quote and a bare accepted cell cannot retain this request");
        var breaking = growing.preparePlayerBreak(id, new ResourceFieldCycle.PendingPlayerBreak(UUID.randomUUID(), "test:break", ResourceFieldPhysicalSurface.Condition.of(growing.cell(id))));
        var pendingBreak = new CultivationOwnerState.Changed(owner.revision(), fields.replace(fields.site(site), breaking), owner.grants(), Optional.empty(), 0).apply(owner);
        assertTrue(CultivationProductionRequests.reviewPursuit(supply.request(), pendingBreak, supply.stock(), RULES, boundary, false).isEmpty(),
                "an actual clock boundary cannot grow a plant held by a pending player break");
        var free = RULES.residentLife().workTicks();
        var offShift = CultivationProductionRequests.reviewPursuit(supply.request(), f.fields(), supply.stock(), RULES, free, false).orElseThrow();
        assertEquals("WORK_WINDOW", offShift.phase());
        assertEquals(OptionalLong.of(RULES.residentLife().dayTicks()), ((OwnerReviewDependency) offShift.preparation().orElseThrow().dependency()).deadline());
        assertTrue(CultivationProductionRequests.reviewPursuit(supply.request(), f.fields(), supply.stock(), RULES, 1, false).isEmpty(),
                "a mature crop during WORK needs an actual worker/preparation, not a fabricated calendar continuation");
    }

    @Test void retainedFarmerWithNewBetterHoeStartsTheAcceptedHarvestWithoutRewritingItsPromise() {
        var f = fixture(); var supply = cropSupply(f); var grant = f.resources().grant();
        var replacement = replacement(f, "minecraft:iron_hoe");
        var claim = replacement.reservation().orElseThrow();
        var old = f.job();
        var job = new CultivationJob(old.admission(), old.site(), CultivationJob.Phase.SELECT_CELL, claim, old.toolReturn(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), old.returnTo(), Optional.empty(), 2);
        var owner = new CultivationOwnerState.JobChanged(old.actor(), Optional.of(old), Optional.of(job)).apply(f.fields());
        var tools = List.of(f.resources().tool(), replacement);
        assertTrue(CultivationProductionRequests.supportChange(owner, supply.stock(), RULES, tools).isEmpty(),
                "an extra serviceable tool improves opportunity without invalidating the still-backed source");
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

    @Test void anotherCropsMissingFootprintCannotBeReportedAsThisWheatsRefusal() {
        var f = fixture(); var supply = cropSupply(f);
        var base = (CultivationProductionWitness) supply.request().witness();
        var cotton = new CultivationProductionWitness(base.producer(), ResourceSiteKind.COTTON_FIELD,
                base.capturedAtTick(), 0, 0, Map.of(new SubjectId("site:missing-cotton"), 1L),
                base.minimumWorkerSpeed(), base.labourCapacity(), base.releases(), base.labourLimits(), base.tools(), base.harvestWear(), List.of());
        var cottonRequest = SourceProductionRequest.selected(cotton, 1);
        var stock = allocate(supply.stock(), List.of(supply.request(), cottonRequest));
        var wheat = CultivationSourceView.describe(supply.request(), f.fields(), stock, RULES, List.of(f.resources().tool()));
        assertEquals("FIELD_LAYOUT_CHANGED", wheat.get("portfolioReviewReason"));
        assertEquals("SELECTED", wheat.get("status"));
        assertEquals(false, wheat.get("scopeReviewRequired"));
        assertEquals("SOURCE_SCOPE_UNAVAILABLE", CultivationSourceView.describe(cottonRequest, f.fields(), stock,
                RULES, List.of(f.resources().tool())).get("status"));
    }

    @Test void admissionUsesCombinedRateAndActualEquipmentRatherThanWorkerSpeedOrInventedToolIdentity() {
        var f = fixture(); var supply = cropSupply(f); var base = (CultivationProductionWitness) supply.request().witness();
        var witness = new CultivationProductionWitness(base.producer(), base.crop(), base.capturedAtTick(), base.producedBefore(), base.harvestsBefore(),
                base.layouts(), base.minimumWorkerSpeed() + Math.max(1, base.minimumWorkerSpeed() / 4), base.labourCapacity(), base.releases(),
                base.labourLimits(), base.tools(), base.harvestWear(), base.continuations());
        var stock = allocate(supply.stock(), List.of(SourceProductionRequest.selected(witness, 1)));
        var iron = replacement(f, "minecraft:iron_hoe"); var tools = List.of(f.resources().tool(), iron);
        var plain = CultivationProductionRequests.admission(stock, f.fields(), f.job().site(), supply.person(), f.resources().tool().item(), RULES, tools);
        assertEquals(CultivationProductionRequests.AdmissionReason.ADMITTED_WITH_RATE_DRIFT, plain.reason());
        assertTrue(plain.use().isPresent(), "forecast error does not prohibit otherwise backed physical harvesting");
        assertEquals(Optional.of(CultivationProductionRequests.SupportChange.PRODUCTIVE_RATE_CHANGED),
                CultivationProductionRequests.supportChange(f.fields(), stock, RULES, tools, List.of(supply.person())),
                "the existing renewal path must see the real retained crew's slower service");
        assertTrue(CultivationProductionRequests.needsRenewal(List.of(SourceProductionRequest.selected(witness, 1)), stock, f.fields(),
                Map.of(witness.item(), 1L), RULES, tools, List.of(supply.person())));
        var work = RULES.workCatalog().require(witness.item(), WorkOperation.HARVEST);
        var actual = WorkProgress.pending(work.workUnits(), 0).resume(0, plain.actualRate(), 10000);
        var predicted = WorkProgress.pending(work.workUnits(), 0).resume(0, plain.quotedRate(), 10000);
        assertFalse(actual.pause(predicted.activeUntilTick()).complete(), "late work cannot claim output at the old forecast date");
        assertTrue(actual.pause(actual.activeUntilTick()).complete());
        assertTrue(plain.actualRate() < plain.quotedRate());
        var drift = CultivationSourceView.describe(SourceProductionRequest.selected(witness, 1), f.fields(), stock, RULES, tools, List.of(supply.person()));
        assertEquals("PRODUCTIVE_RATE_CHANGED", drift.get("portfolioReviewReason"));
        assertEquals("REVIEW_REQUIRED", drift.get("forecastReadiness"));
        assertEquals("SELECTED", drift.get("status"), "reviewing predicted dates does not revoke the backed harvest");
        var partial = CultivationSourceView.describe(SourceProductionRequest.selected(witness, 1), f.fields(), stock, RULES, tools);
        assertEquals("PERFORMANCE_NOT_CAPTURED", partial.get("forecastReadiness"), "missing worker facts cannot certify the old rate");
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
    private static Optional<CultivationOwnerState.JobChanged> harvest(Fixture f, CropSupply supply, CultivationOwnerState owner, ResourceFieldWorkTarget target) {
        var job = owner.jobs().get(f.job().actor());
        var authority = new ResidentAuthorityState(job.admission().target(), Optional.empty(), Map.of(owner.owner(), job.admission().operation().sequence()),
                Map.of(owner.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), job.admission().successor().generation(), Optional.of(f.resources().grant()),
                List.of(), Optional.empty(), Optional.of(job.admission()), Optional.of(supply.person()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, owner.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        return CultivationWorkReview.review(owner, RULES, new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, f.resources().tool(), supply.stock(),
                Optional.empty(), Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.of(target),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 3, Optional.empty(), Optional.empty(), 1,
                List.of(f.resources().tool())));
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
