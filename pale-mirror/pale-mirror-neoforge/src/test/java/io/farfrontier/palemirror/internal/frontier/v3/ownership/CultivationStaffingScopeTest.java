package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.internal.frontier.v3.ownership.CultivationOwnerContinuationTest.*;

class CultivationStaffingScopeTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
    private static FrontierBootstrap bootstrap(Fixture f) { return FrontierBootstrapper.create(f.fields().owner().world(), 140, RULES); }
    private static CultivationWorkload work(Fixture f, CultivationOwnerState owner, ResidentProfile worker,
            Optional<CultivationWorkload.ExecutionScope> scope) {
        var boot = bootstrap(f); var stores = Map.of(ResourceSiteKind.WHEAT_FIELD, List.of(f.job().returnTo().support()));
        var schedule = SettlementDailySchedule.from(RULES.residentLife()); var need = Map.of(ResourceSiteKind.WHEAT_FIELD, 1000L);
        return scope.map(value -> CultivationWorkload.admitted(boot, schedule, owner.fields(), owner.owner().subject(), List.of(worker),
                    need, ResidentWorkPermissions.none(), stores, Map.of(), value))
                .orElseGet(() -> CultivationWorkload.assess(boot, schedule, owner.fields(), owner.owner().subject(), List.of(worker),
                    need, ResidentWorkPermissions.none(), stores, Map.of()));
    }
    @Test void isolatedFieldConflictRetainsItsWorkerAcrossRecoveryWithoutLendingIt() {
        var f = fixture();
        var person = cropSupply(f).person();
        var site = f.fields().fields().site(f.job().site());
        var position = f.fields().fields().cycle(f.job().site()).layout().cells().getFirst().crop();
        var conflict = new ResourceSiteConflictObserved(f.job().site(), position, ResourceSiteDiagnosticProducer.SCENE_CARRIER_FENCE);
        var disposition = ResourceSiteConflictDisposition.recovery(position, conflict.reason(), ResourceSiteConflictIncidents.first(site, conflict));
        var fields = f.fields().fields().replace(site.conflicted(disposition));
        var owner = new CultivationOwnerState.Changed(f.fields().revision(), fields, f.fields().grants(), Optional.empty(), 0).apply(f.fields());
        var recovered = io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec.snapshot(owner));
        for (var state : List.of(owner, recovered)) {
            assertEquals(f.job(), state.jobs().get(person.id()));
            assertEquals(ResourceSitePhase.CONFLICT, state.fields().site(f.job().site()).phase());
            var scope = CultivationProductionRequests.staffingScope(bootstrap(f), state, f.stock(), Map.of());
            assertTrue(scope.activeWorkers().contains(person.id()));
            var yieldable = new HashSet<>(state.jobs().keySet());
            yieldable.removeAll(scope.activeWorkers());
            var target = work(f, state, person, Optional.of(scope)).staffing().targetWorkers();
            var demand = new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE,
                    target, Math.min(target, 1), 1, state.jobs().keySet(), yieldable);
            var competing = new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, 1, 1, 2, Set.of());
            var workers = List.of(new SettlementStaffingPolicy.Worker(person, true, true, !state.jobs().containsKey(person.id()), false));
            var next = SettlementStaffingPolicy.allocate(person.settlementId(), ResidentWorkPermissions.none(), workers, List.of(demand, competing));
            assertEquals(Set.of(person.id()), next.workers(ResidentWorkKind.AGRICULTURE));
            assertTrue(next.workers(ResidentWorkKind.PRODUCTION).isEmpty());
        }
    }
    @Test void farmersAtWorkCountTowardsTheFieldTheyAreClearing() {
        var f = fixture(); var current = f.fields(); var home = current.owner().subject(); var site = f.job().site();
        var following = FrontierRulesets.withCrewsFollowingWork(RULES, "test-following-crews");
        var ready = Map.of(site, current.fields().cycle(site).layout().cells().stream().map(ResourceFieldLayout.Cell::id)
                .collect(java.util.stream.Collectors.toSet()));
        var targets = new HashMap<Boolean, List<Integer>>();
        for (var rules : List.of(RULES, following)) {
            var boot = FrontierBootstrapper.create(current.owner().world(), 140, rules);
            var one = cropSupply(f).person();
            var people = java.util.stream.IntStream.rangeClosed(1, 6).mapToObj(index -> new ResidentProfile(new SubjectId("resident:crew-" + index),
                    one.householdId(), one.settlementId(), one.role(), one.name(), one.birthTick(), one.skills(), one.capabilities(),
                    one.characteristics(), one.combatStyle(), one.combatProfile())).toList();
            for (int active : new int[]{0, 2, 3}) {
                var scope = new CultivationWorkload.ExecutionScope(ready,
                        people.stream().limit(active).map(ResidentProfile::id).collect(java.util.stream.Collectors.toSet()));
                targets.computeIfAbsent(rules == following, ignored -> new ArrayList<>()).add(CultivationWorkload.admitted(boot,
                        SettlementDailySchedule.from(rules.residentLife()), current.fields(), home, people, Map.of(ResourceSiteKind.WHEAT_FIELD, 1000L),
                        ResidentWorkPermissions.none(), Map.of(ResourceSiteKind.WHEAT_FIELD, List.of(f.job().returnTo().support())), Map.of(), scope)
                        .staffing().targetWorkers());
            }
        }
        var grown = targets.get(false); var steady = targets.get(true);
        assertEquals(grown.getFirst() + 2, grown.get(1), "the earlier rules add the crew at work to the crew the field needs");
        assertTrue(steady.getFirst() > 0);
        assertEquals(Math.max(steady.getFirst(), 2), steady.get(1));
        assertEquals(Math.max(steady.getFirst(), 3), steady.get(2), "nobody at work is sent home while the field still holds work");
    }
    @Test void aFarmerWalkingToTheToolIsAlreadyCommitted() {
        var f = fixture(); var following = FrontierRulesets.withCrewsFollowingWork(RULES, "test-following-crews");
        var walking = f.job().transition(CultivationJob.Phase.TO_TOOL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var state = new CultivationOwnerState.JobChanged(walking.actor(), Optional.of(f.job()), Optional.of(walking)).apply(f.fields());
        assertEquals(Set.of(), CultivationProductionRequests.committedWorkers(RULES, state, f.stock()), "earlier rules may turn them back at the store");
        assertEquals(Set.of(walking.actor()), CultivationProductionRequests.committedWorkers(following, state, f.stock()));
        var returning = walking.transition(CultivationJob.Phase.TO_RETURN_TOOL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var done = new CultivationOwnerState.JobChanged(walking.actor(), Optional.of(walking), Optional.of(returning)).apply(state);
        assertEquals(Set.of(), CultivationProductionRequests.committedWorkers(following, done, f.stock()), "bringing the tool back is not field work");
    }
    @Test void unmetFoodDoesNotStaffUnselectedHarvestButPotentialCapacityAndAdmittedSowingSurvive() {
        var f = fixture(); var supply = cropSupply(f);
        var idle = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.empty()).apply(f.fields());
        var scope = CultivationProductionRequests.staffingScope(bootstrap(f), idle, f.stock(), Map.of());
        assertEquals(0, work(f, idle, supply.person(), Optional.of(scope)).staffing().targetWorkers());
        assertTrue(work(f, idle, supply.person(), Optional.empty()).staffing().targetWorkers() > 0);
        assertFalse(work(f, idle, supply.person(), Optional.empty()).potentialWorkers().isEmpty(),
                "no present quota cannot erase the workforce used to forecast future capacity");
        var cycle = idle.fields().cycle(f.job().site()); var cell = cycle.layout().cells().getFirst().id();
        cycle = cycle.worked(cell, ResourceFieldCycle.WorkOutcome.HARVESTED);
        cycle = cycle.withSowing(cycle.sowing().revise(Set.of(cell)));
        var fields = idle.fields().replace(idle.fields().site(f.job().site()), cycle);
        var sowing = new CultivationOwnerState.Changed(idle.revision(), fields, idle.grants(), Optional.empty(), 0).apply(idle);
        var sowingScope = CultivationProductionRequests.staffingScope(bootstrap(f), sowing, f.stock(), Map.of());
        assertEquals(1, work(f, sowing, supply.person(), Optional.of(sowingScope)).staffing().cells());
        cycle = cycle.planted(cell); fields = fields.replace(fields.site(f.job().site()), cycle);
        var growing = new CultivationOwnerState.Changed(sowing.revision(), fields, sowing.grants(), Optional.empty(), 0).apply(sowing);
        var future = work(f, growing, supply.person(), Optional.empty()).equipmentNeeds().getFirst();
        assertEquals(1, future.concurrentUnits());
        assertTrue(future.plannedWear() > ResourceSiteKind.WHEAT_FIELD.crop().harvestTool().wear());
        assertEquals(0, work(f, growing, supply.person(), Optional.of(CultivationProductionRequests.staffingScope(
                bootstrap(f), growing, f.stock(), Map.of()))).staffing().targetWorkers());
    }
    @Test void preparedSowingOpensAWorkerWithoutAnAvailableHoe() {
        var f = fixture(); var person = cropSupply(f).person();
        var idle = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.empty()).apply(f.fields());
        var site = f.job().site(); var cycle = idle.fields().cycle(site); var cell = cycle.layout().cells().getFirst().id();
        cycle = cycle.worked(cell, ResourceFieldCycle.WorkOutcome.HARVESTED);
        cycle = cycle.withSowing(cycle.sowing().revise(Set.of(cell)));
        var fields = idle.fields().replace(idle.fields().site(site), cycle);
        var sowing = new CultivationOwnerState.Changed(idle.revision(), fields, idle.grants(), Optional.empty(), 0).apply(idle);
        assertTrue(FieldWorkDemand.allowed(cycle, cell, false));
        assertEquals(ResourceFieldCycle.WorkOutcome.PLANTED, cycle.expectedWorkOutcome(cell));
        assertTrue(FieldEquipment.requirement(ResourceSiteKind.WHEAT_FIELD, cycle, cell).isEmpty());
        var scope = CultivationProductionRequests.staffingScope(bootstrap(f), sowing, f.stock(), Map.of());
        var desired = work(f, sowing, person, Optional.of(scope)).staffing().targetWorkers();
        assertEquals(1, desired);
        assertEquals(desired, CultivationStart.staffable(sowing, f.stock(), RULES, List.of(), Set.of(), desired, tool -> false));
        assertEquals(0, CultivationStart.staffable(idle, f.stock(), RULES, List.of(), Set.of(), 1, tool -> false), "mature crop requires a tool and an accepted harvest");
        var unplanned = cycle.withSowing(cycle.sowing().revise(Set.of()));
        var withoutIntent = new CultivationOwnerState.Changed(sowing.revision(), fields.replace(fields.site(site), unplanned), sowing.grants(), Optional.empty(), 0).apply(sowing);
        assertTrue(CultivationStart.sowingCells(withoutIntent, site, null, 1).isEmpty());
    }
    @Test void pendingWholeCellUsesQuotaOnceWhileItsRealWorkerRemains() {
        var f = fixture(); var supply = cropSupply(f, 3); var original = f.job().work().orElseThrow();
        var work = new CultivationJob.CellWork(original.intent(), original.target(), original.cell(), original.before(), original.outcome(),
                WorkProgress.pending(200, 0), Optional.empty(), Optional.empty(), Optional.of(supply.request().use()), 3);
        var job = f.job().transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(work), Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var current = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var scope = CultivationProductionRequests.staffingScope(bootstrap(f), current, supply.stock(), Map.of());
        assertTrue(scope.harvestCells().isEmpty()); assertEquals(Set.of(job.actor()), scope.activeWorkers());
        assertEquals(1, work(f, current, supply.person(), Optional.of(scope)).staffing().targetWorkers());
        var idle = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.empty()).apply(current);
        assertEquals(1, CultivationProductionRequests.staffingScope(bootstrap(f), idle, supply.stock(), Map.of())
                .harvestCells().values().stream().mapToInt(Set::size).sum());
    }
    @Test void aSmallTrancheCannotStaffEveryMatureCellOrAuthorizeAnUnquotedExtension() {
        var f = fixture(); var oldSupply = cropSupply(f, 3);
        var idle = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.empty()).apply(f.fields());
        var fields = idle.fields(); var cycle = fields.cycle(f.job().site());
        var original = cycle.layout().cells().getFirst().id();
        for (int index = 2; index <= 3; index++) {
            var at = f.job().returnTo().offset(index, 0, 0); var id = new ResourceFieldLayout.CellId(index);
            var cell = new ResourceFieldLayout.Cell(id, at.support().offset(0, 1, 0), at, at); var ground = Map.of(id, ResourceFieldCycle.Soil.DIRT);
            fields = fields.extend(f.job().site(), cycle.layout().extend(List.of(cell), index + 1L, ground), ground);
            cycle = fields.cycle(f.job().site()); var sowing = new HashSet<>(cycle.sowing().cells()); sowing.add(id);
            cycle = cycle.withSowing(cycle.sowing().revise(sowing)).tilled(id).planted(id);
            for (int stage = 0; stage < 7; stage++) cycle = cycle.advanceGrowth(id);
            fields = fields.replace(fields.site(f.job().site()), cycle);
        }
        var owner = new CultivationOwnerState.Changed(idle.revision(), fields, idle.grants(), Optional.empty(), 0).apply(idle);
        var oldScope = CultivationProductionRequests.staffingScope(bootstrap(f), owner, oldSupply.stock(), Map.of());
        assertEquals(Set.of(original), oldScope.harvestCells().get(f.job().site()));
        int firstYield = FieldAgronomy.yield(bootstrap(f), ResourceSiteKind.WHEAT_FIELD,
                owner.fields().cycle(f.job().site()).layout().cells().getFirst().crop(), Map.of());
        assertTrue(firstYield > 1, "this fixture exercises a remainder below one whole-cell yield");
        for (int quantity : List.of(1, firstYield, firstYield + 1)) {
            var renewed = cropSupply(new Fixture(f.resources(), owner, f.job(), f.completion(), f.stock()), quantity);
            var scope = CultivationProductionRequests.staffingScope(bootstrap(f), owner, renewed.stock(), Map.of());
            int expectedCells = quantity <= firstYield ? 1 : 2;
            assertEquals(expectedCells, scope.harvestCells().values().stream().mapToInt(Set::size).sum(),
                    "a positive remainder permits its final whole cell, not every ripe cell; quota=" + quantity);
            assertEquals(3, work(f, owner, renewed.person(), Optional.empty()).staffing().cells());
            assertEquals(expectedCells, work(f, owner, renewed.person(), Optional.of(scope)).staffing().cells());
        }
    }
    /** The plan had chosen 27 grains with 152 cells ripe and 228 grains lacking, and sent its farmers home. */
    @Test void ripeGrainTheSettlementLacksIsNotHeldBackByTheSelectedTranche() {
        var f = fixture(); var idle = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.empty()).apply(f.fields());
        int yield = FieldAgronomy.yield(bootstrap(f), ResourceSiteKind.WHEAT_FIELD,
                idle.fields().cycle(f.job().site()).layout().cells().getFirst().crop(), Map.of());
        var lacking = cropSupply(f, 1, 3L * yield);
        assertEquals(1, CultivationProductionRequests.remaining(lacking.request(), idle, lacking.stock()), "the programme itself is unchanged");
        long capacity = lacking.request().witness().capacity();
        assertEquals(Math.min(capacity, 3L * yield), CultivationProductionRequests.allowance(lacking.request(), idle, lacking.stock()));
        var enough = cropSupply(f, 1, 0);
        assertEquals(1, CultivationProductionRequests.allowance(enough.request(), idle, enough.stock()));
        var endless = cropSupply(f, 1, Long.MAX_VALUE);
        assertEquals(capacity, CultivationProductionRequests.allowance(endless.request(), idle, endless.stock()), "tools and field still bound it");
    }
    @Test void carriedGrainIsDeliveredWhenHarvestQuotaDisappearsEvenBeforePermissionIsWithdrawn() {
        var f = fixture(); var stock = f.stock().apply(f.completion().output().orElseThrow());
        var job = f.job().transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var scope = CultivationProductionRequests.staffingScope(bootstrap(f), state, stock, Map.of());
        assertEquals(Set.of(job.actor()), scope.activeWorkers());
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY,
                state.owner().subject()), new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        assertEquals(CultivationWorkReview.FieldBoundary.DELIVER, CultivationWorkReview.fieldBoundary(
                RULES, state, job, economy, f.resources().tool(), stock, true, true, 64));
    }
    /** Nine farmers left a ripe field with one to three cells each when their common demand was covered. */
    @Test void aStartedLoadIsFinishedAfterTheDemandIsCovered() {
        var common = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15"); var before = FrontierRulesets.installed("frontier-v3-natural-solo-30-r14");
        var f = fixture(); var stock = f.stock().apply(f.completion().output().orElseThrow());
        var actor = f.job().actor();
        var job = f.job().transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var state = new CultivationOwnerState.JobChanged(actor, Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        int held = stock.resources().accounts().get(job.cargoAccount()).lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        int lot = common.goodsTrade().supplyPlanning().collectionLots().get(ResourceSiteKind.WHEAT_FIELD.resourceKind());
        assertTrue(held > 0 && held < lot);
        assertEquals(lot - held, CultivationProductionRequests.unfinishedLoad(common, state, stock, actor));
        assertEquals(lot - held, CultivationProductionRequests.wanted(common, state, stock, actor, 0));
        assertEquals(200, CultivationProductionRequests.wanted(common, state, stock, actor, 200));
        assertEquals(0, CultivationProductionRequests.wanted(before, state, stock, actor, 0), "earlier rules keep their behaviour");
        assertEquals(0, CultivationProductionRequests.unfinishedLoad(common, state, f.stock(), actor), "empty hands start nothing that nobody needs");
    }
    @Test void withdrawingUnselectedWorkReleasesIdleFieldPermissionAndReturnsTheTool() {
        var f = fixture(); var supply = cropSupply(f); var actor = f.job().actor();
        var job = f.job().transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var current = new CultivationOwnerState.JobChanged(actor, Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var scope = CultivationProductionRequests.staffingScope(bootstrap(f), current, f.stock(), Map.of());
        var target = work(f, current, supply.person(), Optional.of(scope)).staffing().targetWorkers();
        var old = new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(actor)));
        var demand = new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, target, 0, 1, Set.of(actor), Set.of(actor));
        var permissions = SettlementStaffingPolicy.allocate(current.owner().subject(), old,
                List.of(new SettlementStaffingPolicy.Worker(supply.person(), true, true, false, false)), List.of(demand));
        assertFalse(permissions.permits(ResidentWorkKind.AGRICULTURE, actor));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(current.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY,
                current.owner().subject()), permissions);
        assertEquals(CultivationWorkReview.FieldBoundary.RETURN_TOOL, CultivationWorkReview.fieldBoundary(
                RULES, current, job, economy, f.resources().tool(), f.stock(), true, true, 64));
    }
}
