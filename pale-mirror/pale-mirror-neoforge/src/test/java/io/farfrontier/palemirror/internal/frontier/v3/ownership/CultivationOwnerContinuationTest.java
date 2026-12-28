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

/** Cross-owner completion, not a native farming claim. In particular a direct
 * consumer reply must not substitute for adopted directory/index publication. */
class CultivationOwnerContinuationTest {
    record CropSupply(ResidentProfile person, SourceProductionRequest request, ResourceStockState stock) { }
    static CropSupply cropSupply(Fixture f) {
        return cropSupply(f, 1);
    }
    static CropSupply cropSupply(Fixture f, int quantity) { return cropSupply(f, quantity, quantity); }
    static CropSupply cropSupply(Fixture f, int quantity, long lacking) {
        var owner = f.fields().owner(); var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var boot = FrontierBootstrapper.create(owner.world(), 140, rules);
        var seed = HumanPopulation.initialProfile(boot, boot.settlements().getFirst().residents().getFirst(), 0);
        var person = new ResidentProfile(f.job().actor(), seed.householdId(), owner.subject(), seed.role(), seed.name(), seed.birthTick(),
                seed.skills(), seed.capabilities(), seed.characteristics(), seed.combatStyle(), seed.combatProfile());
        var window = new SupplyPlanningWindow(rules.residentLife().dayTicks() * 4L);
        var capacity = FieldSupplyCapacity.quote(boot, owner.subject(), f.fields().fields(), List.of(person), List.of(f.resources().tool().item()),
                Map.of(ResourceSiteKind.WHEAT_FIELD, List.of(f.job().returnTo().support())), Map.of(), window, Map.of(), OptionalLong.of(0));
        var witnesses = CultivationProductionRequests.witnesses(f.fields(), f.stock(), capacity, 0);
        assertEquals(1, witnesses.size());
        var witness = (CultivationProductionWitness) witnesses.values().iterator().next();
        var request = SourceProductionRequest.selected(witness, quantity);
        var economic = new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, owner.subject());
        var plan = new SettlementProductionPlan(economic, 1, Set.of(), Set.of(witness.item()), List.of(), Map.of(witness.item(), lacking), List.of(),
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(witness.item(), (long) quantity), List.of(), List.of(), List.of(), List.of(request));
        var admitted = f.stock().apply(new ResourceAllocationChanged(f.stock().owner(), new OwnerOperationId(economic, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        admitted = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(admitted));
        return new CropSupply(person, request, admitted);
    }
    @Test void unpreparedHarvestReservesTheWholeCellInsteadOfOneUnitPerFarmer() {
        var f = fixture(); var supply = cropSupply(f, 3); var original = f.job().work().orElseThrow();
        var pending = new CultivationJob.CellWork(original.intent(), original.target(), original.cell(), original.before(), original.outcome(),
                WorkProgress.pending(1, 0), Optional.empty(), Optional.empty(), Optional.of(supply.request().use()), 3);
        var job = f.job().transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(pending), f.job().stock(), Optional.empty(), Optional.empty(), 1);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        state = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(state));
        assertEquals(3, state.jobs().get(job.actor()).work().orElseThrow().expectedOutput());
        assertTrue(CultivationProductionRequests.admission(supply.stock(), state, job.site(), supply.person(), f.resources().tool().item(),
                FrontierRulesets.installed("frontier-v3-clinical-care-r35"), List.of(f.resources().tool())).use().isEmpty(), "three promised units cannot admit three additional whole-cell harvests");
        assertEquals(3, CultivationProductionRequests.remaining(supply.request(), state, supply.stock()), "reserved output is not already produced grain");
    }

    @Test void fullPersonalPocketsDeferHarvestUntilOneIsFreedWithoutConsumingPersonalFood() {
        var f = fixture(); var original = f.job().work().orElseThrow();
        var work = new CultivationJob.CellWork(original.intent(), original.target(), original.cell(), original.before(), original.outcome(),
                original.progress(), Optional.empty(), Optional.empty());
        var job = f.job().transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(work), f.job().stock(), Optional.empty(), Optional.empty(), 2);
        var fields = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var boot = FrontierBootstrapper.create(fields.owner().world(), 140, FrontierRulesets.installed("frontier-v3-clinical-care-r35"));
        var ledger = f.stock().resources();
        for (int slot = 0; slot < 8; slot++) {
            var lot = new ResourceLot(new SubjectId("lot:personal-pocket-" + slot), fields.owner().subject(),
                    slot == 0 ? "minecraft:bread" : "minecraft:cobblestone", 1, "test:personal", List.of());
            ledger = ledger.issue(lot, new CustodyAccount(new SubjectId("custody:personal-pocket-" + slot),
                    new ResourceCustody.Actor(job.actor()), Map.of(lot.id(), 1), Map.of(), Optional.of(new ActorItemSlot.Pocket(slot))));
        }
        var borrow = (ResourceStockChange.Borrow) job.stock().orElseThrow().request();
        var full = ResourceStockState.fresh(f.stock().owner(), ledger, f.stock().controllers(), f.stock().sources()).apply(borrow);
        full = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(full));
        var actor = new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy());
        assertTrue(OwnedFieldColdWork.prepare(boot, fields, job, f.resources().grant(), f.resources().tool(), full, actor,
                CultivationJob.Source.Access.DETACHED).isEmpty());
        var released = ledger.destroy(new SubjectId("custody:personal-pocket-7"), Map.of(new SubjectId("lot:personal-pocket-7"), 1), Map.of());
        var available = ResourceStockState.fresh(f.stock().owner(), released, f.stock().controllers(), f.stock().sources()).apply(borrow);
        var execution = OwnedFieldColdWork.prepare(boot, fields, job, f.resources().grant(), f.resources().tool(), available, actor,
                CultivationJob.Source.Access.DETACHED).orElseThrow();
        assertEquals(new ActorItemSlot.Pocket(7), execution.output().orElseThrow().slot());
        var completion = OwnedFieldColdWork.completion(job, execution, f.resources().tool(), available);
        var credited = available.apply(completion.output().orElseThrow());
        credited = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(credited));
        for (int slot = 0; slot < 7; slot++) {
            var account = new SubjectId("custody:personal-pocket-" + slot);
            assertEquals(full.resources().accounts().get(account), credited.resources().accounts().get(account));
        }
        assertEquals(new ActorItemSlot.Pocket(7), credited.resources().accounts().get(job.cargoAccount()).actorPresentation().orElseThrow());
        assertEquals(credited, credited.apply(completion.output().orElseThrow()));
    }
    @Test void acceptedCropTrancheRetainsItsRealPoolThroughStockRecoveryAndRejectsAnUnpublishedTool() {
        var f = fixture(); var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35"); var supply = cropSupply(f);
        var person = supply.person(); var request = supply.request(); var admitted = supply.stock(); var witness = request.witness();
        assertEquals(List.of(request), admitted.allocations().plan().orElseThrow().sourceRequests());
        var idle = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.empty()).apply(f.fields());
        assertTrue(CultivationProductionRequests.admission(f.stock(), idle, f.job().site(), person, f.resources().tool().item(), rules, List.of(f.resources().tool())).use().isEmpty());
        assertEquals(Optional.of(request.use()), CultivationProductionRequests.admission(admitted, idle, f.job().site(), person, f.resources().tool().item(), rules, List.of(f.resources().tool())).use());
        var item = f.resources().tool().item();
        var foreign = new ExactItemStack(new SubjectId("item:unquoted-hoe"), item.economicOwnerId(), item.itemKind(), item.count(), item.custody(), item.condition());
        assertTrue(CultivationProductionRequests.admission(admitted, idle, f.job().site(), person, foreign, rules, List.of(f.resources().tool())).use().isEmpty());
        var original = f.job().work().orElseThrow();
        var work = new CultivationJob.CellWork(original.intent(), original.target(), original.cell(), original.before(), original.outcome(), original.progress(),
                original.execution(), Optional.of(f.completion()), Optional.of(request.use()));
        var job = f.job().transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(work), f.job().stock(), Optional.empty(), Optional.empty(), 2);
        var pending = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        pending = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(pending));
        assertEquals(Optional.of(request.use()), pending.jobs().get(job.actor()).work().orElseThrow().sourceUse());
        assertTrue(CultivationProductionRequests.admission(admitted, pending, job.site(), person, item, rules, List.of(f.resources().tool())).use().isEmpty(), "the in-flight harvest already occupies the selected tranche");
        var credited = admitted.apply(f.completion().output().orElseThrow());
        assertEquals(0, CultivationProductionRequests.remaining(request, pending, credited));
        var finished = new CultivationOwnerState.CellApplied(job, 2).apply(pending);
        assertEquals(0, CultivationProductionRequests.remaining(request, finished, credited));
        assertTrue(CultivationProductionRequests.needsRenewal(List.of(request), credited, finished, Map.of(witness.item(), 1L), rules, List.of(f.resources().tool())));
    }
    @Test void nativeInterferenceRetiresUnpreparedHarvestAndReleasesItsLoanWithoutCreditingWork() {
        var f = fixture(); var before = f.job().work().orElseThrow(); var cycle = f.fields().fields().cycle(f.job().site());
        var unprepared = new CultivationJob.CellWork(before.intent(), before.target(), before.cell(), before.before(), before.outcome(),
                before.progress(), Optional.empty(), Optional.empty());
        var job = f.job().transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(unprepared), f.job().stock(), Optional.empty(), Optional.empty(), 1);
        var surface = f.fields().surfaces().get(job.site()); var column = ResourceFieldPhysicalSurface.chunkOf(before.cell());
        var nativeSurface = new CultivationSurface(surface.generation(), surface.layoutRevision(), surface.saved(), Set.of(),
                Map.of(column, new CultivationSurface.Column(1, CultivationSurface.Residence.NATIVE)), surface.savedGenerations());
        var working = new CultivationOwnerState(f.fields().owner(), f.fields().revision(), f.fields().landRevision(), f.fields().fields(), f.fields().grants(),
                f.fields().pending(), f.fields().nextReviewTick(), f.fields().workSequence(), Map.of(job.actor(), job), Map.of(job.site(), nativeSurface), 0, f.fields().produced(), f.fields().harvests());
        var missing = new ResourceFieldCycle.CellState(before.before().soil(), ResourceFieldCycle.Crop.ABSENT, 0,
                before.before().accounted(), before.before().yielded(), before.before().workAccessBlocked());
        var observed = new CultivationOwnerState.CellObserved(before.target(), before.before(), missing);
        var current = io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec.event(
                io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec.event(observed)).apply(working);
        var next = current.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.SELECT_CELL, next.phase()); assertTrue(next.work().isEmpty());
        assertEquals(job.toolClaim(), next.toolClaim()); assertEquals(job.stock(), next.stock());
        assertEquals(cycle.harvestedCount(), current.fields().cycle(job.site()).harvestedCount());
        assertEquals(missing, current.fields().cycle(job.site()).cell(before.target().cellId()));
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(current.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .opened(job.admission()).completed();
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(current.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, current.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(next), authority, f.resources().body(), economy, f.resources().tool(), f.stock(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, true, 64, 2, Optional.empty(), Optional.empty());
        var releasing = CultivationWorkReview.review(current, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), input)
                .orElseThrow().apply(current).jobs().get(job.actor());
        var release = assertInstanceOf(ResourceStockChange.Release.class, releasing.stock().orElseThrow().request());
        var released = f.stock().apply(release);
        assertFalse(released.access().containsKey(current.owner()), "the discarded harvest cannot monopolize the resource owner");
        assertEquals(f.stock().resources(), released.resources(), "observing a missing crop issues no harvest");
        assertTrue(releasing.work().isEmpty());
        var protectedState = new CultivationOwnerState(working.owner(), working.revision(), working.landRevision(), working.fields(), working.grants(),
                working.pending(), working.nextReviewTick(), working.workSequence(), Map.of(f.job().actor(), f.job()), working.surfaces(), 0, working.produced(), working.harvests());
        assertThrows(IllegalArgumentException.class, () -> observed.apply(protectedState), "a prepared effect remains protected");
    }
    @Test void unusedNativeAttemptPreservesPaidCellButCannotReuseItsPhysicalIdentity() {
        var f=fixture();var work=f.job().work().orElseThrow();var retry=work.retryUnused();
        assertEquals(work.progress(),retry.progress());assertEquals(work.target(),retry.target());assertEquals(work.before(),retry.before());
        assertNotEquals(work.intent(),retry.intent());assertTrue(retry.execution().isEmpty());assertTrue(retry.completed().isEmpty());
        assertThrows(IllegalArgumentException.class,retry::retryUnused);
        assertThrows(IllegalArgumentException.class,() -> work.finish(f.completion()).retryUnused());
    }
    @Test void absentWorkerNativeHarvestAdoptsPhysicalSourcePostimageWithoutInventingAnActorStack() {
        var f=fixture();var before=f.job().work().orElseThrow();var execution=before.execution().orElseThrow();var source=execution.source();
        var nativeExecution=new CultivationJob.Execution(execution.worker(),execution.actor(),execution.tool(),execution.output(),
                new CultivationJob.Source(source.site(),source.layoutRevision(),source.column(),source.savedGeneration(),CultivationJob.Source.Access.NATIVE));
        var work=new CultivationJob.CellWork(before.intent(),before.target(),before.cell(),before.before(),before.outcome(),before.progress(),Optional.of(nativeExecution),Optional.empty());
        var completion=OwnedFieldColdWork.completion(work,nativeExecution,f.resources().tool(),f.stock(),
                new OwnedWorkEffect.NativeResult(execution.worker().controller(),UUID.randomUUID(),"a".repeat(64),1));
        assertTrue(completion.effect().hotActor().isEmpty());assertTrue(completion.output().orElseThrow().observed().isEmpty());
        var job=f.job().transition(CultivationJob.Phase.EFFECT,Optional.empty(),Optional.of(work.finish(completion)),f.job().stock(),Optional.empty(),Optional.empty(),2);
        var state=new CultivationOwnerState(f.fields().owner(),f.fields().revision(),f.fields().landRevision(),f.fields().fields(),f.fields().grants(),f.fields().pending(),
                f.fields().nextReviewTick(),f.fields().workSequence(),Map.of(job.actor(),job),Map.of(job.site(),new CultivationSurface(1,source.layoutRevision(),
                    f.fields().surfaces().get(job.site()).saved(),Set.of(),Map.of(source.column(),new CultivationSurface.Column(1,CultivationSurface.Residence.NATIVE)),f.fields().surfaces().get(job.site()).savedGenerations())),0,
                        f.fields().produced(), f.fields().harvests());
        var next=new CultivationOwnerState.CellApplied(job,2).apply(state);var cycle=next.fields().cycle(job.site());
        assertEquals(ResourceFieldCycle.Crop.ABSENT,cycle.cell(work.target().cellId()).crop());
        assertEquals(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(work.target().cellId())),next.surfaces().get(job.site()).saved().get(work.target().cellId()));
        assertTrue(next.surfaces().get(job.site()).pending().isEmpty());
    }
    @Test void nativeSourceReservationStartsBeforeEffectAndRetiresByTheCurrentWorkLifecycle() {
        var f = fixture(); var before = f.job().work().orElseThrow();
        var unpaid = new CultivationJob.CellWork(before.intent(), before.target(), before.cell(), before.before(), before.outcome(),
                WorkProgress.pending(200, 0), Optional.empty(), Optional.empty());
        var working = f.job().transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(unpaid), f.job().stock(), Optional.empty(), Optional.empty(), 0);
        var current = nativeField(f.fields(), working);
        assertTrue(OwnedFieldColdWork.retainsNativeSource(current, working, Optional.of(f.resources().grant()), Optional.of(f.resources().body())),
                "attended work must retain its source before there is a prepared effect");
        assertFalse(OwnedFieldColdWork.retainsNativeSource(current, working, Optional.empty(), Optional.of(f.resources().body())),
                "interrupted unprepared work cannot keep a chunk alive");
        var loading = new CultivationOwnerState.SurfaceLoading(working.site(), ResourceFieldPhysicalSurface.chunkOf(unpaid.cell())).apply(current);
        assertTrue(OwnedFieldColdWork.retainsNativeSource(loading, working, Optional.of(f.resources().grant()), Optional.of(f.resources().body())),
                "the operation's own asynchronous native handoff must not retire its pending FULL demand");
        assertFalse(OwnedFieldColdWork.retainsNativeSource(loading, working, Optional.empty(), Optional.of(f.resources().body())));
        var cycle = current.fields().cycle(working.site());
        var arriving = working.phase(CultivationJob.Phase.TO_CELL, 0);
        var unseen = CultivationSurface.empty(cycle);
        var unobserved = new CultivationOwnerState(current.owner(), current.revision(), current.landRevision(), current.fields(), current.grants(),
                current.pending(), current.nextReviewTick(), current.workSequence(), Map.of(arriving.actor(), arriving), Map.of(arriving.site(), unseen), current.plantTick(), current.produced(), current.harvests());
        assertTrue(OwnedFieldColdWork.retainsNativeSource(unobserved, arriving, Optional.of(f.resources().grant()), Optional.of(f.resources().body())),
                "arrival at an unseen field must request its first real observation before WORK can start");
        assertFalse(OwnedFieldColdWork.retainsNativeSource(unobserved, arriving, Optional.empty(), Optional.of(f.resources().body())),
                "a withdrawn assignment cannot demand first exposure");
        assertFalse(unseen.permitsCold(cycle, unpaid.target().cellId()));
        assertFalse(unseen.permitsNative(cycle, unpaid.target().cellId()), "observation demand is not permission to change unseen soil");
        var coldColumns = new HashMap<>(unseen.columns());
        coldColumns.replaceAll((column, value) -> new CultivationSurface.Column(value.generation(), CultivationSurface.Residence.DETACHED));
        var partial = new CultivationSurface(unseen.generation(), unseen.layoutRevision(), Map.of(), Set.of(), coldColumns, Map.of());
        var missingCell = new CultivationOwnerState(unobserved.owner(), unobserved.revision(), unobserved.landRevision(), unobserved.fields(), unobserved.grants(),
                unobserved.pending(), unobserved.nextReviewTick(), unobserved.workSequence(), unobserved.jobs(), Map.of(arriving.site(), partial), unobserved.plantTick(), unobserved.produced(), unobserved.harvests());
        assertTrue(OwnedFieldColdWork.retainsNativeSource(missingCell, arriving, Optional.of(f.resources().grant()), Optional.of(f.resources().body())),
                "a new cell inside a previously detached column still needs its own real preimage");
        assertFalse(partial.permitsCold(cycle, unpaid.target().cellId()));
        var changed = cycle.worked(unpaid.target().cellId(), unpaid.outcome());
        var changedState = new CultivationOwnerState(current.owner(), current.revision(), current.landRevision(),
                current.fields().replace(current.fields().site(working.site()), changed), current.grants(), current.pending(), current.nextReviewTick(),
                current.workSequence(), current.jobs(), current.surfaces(), current.plantTick(), current.produced(), current.harvests());
        assertFalse(OwnedFieldColdWork.retainsNativeSource(changedState, working, Optional.of(f.resources().grant()), Optional.of(f.resources().body())),
                "another plant generation cannot retain the former work's reservation");
        var execution = before.execution().orElseThrow(); var source = execution.source();
        var nativeExecution = new CultivationJob.Execution(execution.worker(), execution.actor(), execution.tool(), execution.output(),
                new CultivationJob.Source(source.site(), source.layoutRevision(), source.column(), source.savedGeneration(), CultivationJob.Source.Access.NATIVE));
        var preparedWork = new CultivationJob.CellWork(before.intent(), before.target(), before.cell(), before.before(), before.outcome(), before.progress(), Optional.of(nativeExecution), Optional.empty());
        var prepared = working.transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(preparedWork), working.stock(), Optional.empty(), Optional.empty(), 1);
        assertTrue(OwnedFieldColdWork.retainsNativeSource(nativeField(f.fields(), prepared), prepared, Optional.empty(), Optional.empty()),
                "a committed native consequence must settle even after the current grant is lost");
        var retired = prepared.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), prepared.stock(), Optional.empty(), Optional.empty(), 2);
        assertFalse(OwnedFieldColdWork.retainsNativeSource(nativeField(f.fields(), retired), retired, Optional.empty(), Optional.empty()));
    }
    private static CultivationOwnerState nativeField(CultivationOwnerState original, CultivationJob job) {
        var surface = original.surfaces().get(job.site()); var work = original.fields().cycle(job.site()).layout().cells().getFirst();
        var column = ResourceFieldPhysicalSurface.chunkOf(work);
        var nativeSurface = new CultivationSurface(surface.generation(), surface.layoutRevision(), surface.saved(), Set.of(),
                Map.of(column, new CultivationSurface.Column(surface.generation(), CultivationSurface.Residence.NATIVE)), surface.savedGenerations());
        return new CultivationOwnerState(original.owner(), original.revision(), original.landRevision(), original.fields(), original.grants(), original.pending(),
                original.nextReviewTick(), original.workSequence(), Map.of(job.actor(), job), Map.of(job.site(), nativeSurface), original.plantTick(), original.produced(), original.harvests());
    }
    record Fixture(CompletedWorkConsequenceTest.Fixture resources, CultivationOwnerState fields,
            CultivationJob job, CultivationJob.Completion completion, ResourceStockState stock) { }
    @Test void anExactRejectedCellVisitReleasesTheTargetWithoutLosingTheFarmerOrHisCargo() {
        var f = fixture(); var original = f.job().work().orElseThrow();
        var work = new CultivationJob.CellWork(original.intent(), original.target(), original.cell(), original.before(), original.outcome(),
                WorkProgress.pending(200, 0), Optional.empty(), Optional.empty());
        var job = f.job().transition(CultivationJob.Phase.TO_CELL, Optional.empty(), Optional.of(work), Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .opened(job.admission()).completed();
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var priorBody = f.resources().body().body();
        var body = new ActorBodyOwnerState(new ActorBodyState(priorBody.owner(), ActorLocation.standingOn(SurfaceAnchor.at(40, 70, 40),
                priorBody.location().kind(), priorBody.location().navigationProfile()), priorBody.recovery()), Optional.empty());
        java.util.function.Function<Optional<ResourceFieldWorkTarget>, CultivationWorkReview.Input> input = rejected ->
                new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, body, economy, f.resources().tool(), f.stock(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), false, true, true, 64, 1, Optional.empty(), rejected);
        assertTrue(CultivationWorkReview.review(state, rules, input.apply(Optional.empty())).isEmpty(), "a pending route cannot reject a cell");
        var target = work.target();
        var stale = new ResourceFieldWorkTarget(target.siteId(), target.layoutRevision(), target.cellId(), target.generation() + 1);
        assertTrue(CultivationWorkReview.review(state, rules, input.apply(Optional.of(stale))).isEmpty(), "a rejection of another crop generation is not current");
        var changed = CultivationWorkReview.review(state, rules, input.apply(Optional.of(target))).orElseThrow().apply(state);
        var next = changed.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.SELECT_CELL, next.phase());
        assertTrue(next.work().isEmpty());
        assertEquals(job.admission(), next.admission());
        assertEquals(job.toolClaim(), next.toolClaim());
        assertEquals(job.cargoAccount(), next.cargoAccount());
        assertEquals(state.fields(), changed.fields(), "a route rejection is not a soil change or a harvest");
    }
    @Test void confirmedArrivalStartsTheWorkClockWithoutAnotherResidentRound() {
        var f = fixture(); var before = f.job().work().orElseThrow();
        var work = new CultivationJob.CellWork(before.intent(), before.target(), before.cell(), before.before(), before.outcome(),
                WorkProgress.pending(200, 0), Optional.empty(), Optional.empty());
        var job = f.job().transition(CultivationJob.Phase.TO_CELL, Optional.empty(), Optional.of(work), Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var access = f.job().stock().orElseThrow().access();
        var stock = f.stock().apply(new ResourceStockChange.Release(f.stock().owner(),
                new OwnerOperationId(f.fields().owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access));
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var boot = FrontierBootstrapper.create(state.owner().world(), 140, rules);
        var sample = HumanPopulation.initialProfile(boot, boot.settlements().getFirst().residents().getFirst(), 0);
        var profile = new ResidentProfile(job.actor(), sample.householdId(), state.owner().subject(), sample.role(), sample.name(), 0,
                sample.skills(), sample.capabilities(), sample.combatStyle(), sample.combatProfile());
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .withInitialProfile(profile).opened(job.admission()).completed();
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, f.resources().tool(), stock, Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 0, Optional.empty(), Optional.of(work.target()));
        var started = CultivationWorkReview.review(state, rules, input).orElseThrow().apply(state).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.WORK, started.phase());
        assertTrue(started.work().orElseThrow().progress().running(), "actual arrival must start paid work without another fair-turn wait");
        assertEquals(0, started.work().orElseThrow().progress().completedAt(0), "arrival cannot manufacture past labour");

        var hot = liveBody(f); var bodyId = new ActorBodyId(job.actor(), 1);
        var execution = authority.current().orElseThrow().execution();
        var actuation = new ActorActuationId(bodyId, execution);
        var witness = new ActorStationArrival(new ActorHotObservation(actuation, hot.sequence()), work.cell().workstation());
        var staleExecution = new ActorExecutionId(execution.actorId(), execution.activityKind(), execution.activityOwnerId(), execution.generation() + 1);
        var arrivals = List.of(Optional.<ActorStationArrival>empty(),
                Optional.of(new ActorStationArrival(new ActorHotObservation(actuation, hot.sequence() - 1), witness.station())),
                Optional.of(new ActorStationArrival(new ActorHotObservation(new ActorActuationId(new ActorBodyId(job.actor(), 2), execution), hot.sequence()), witness.station())),
                Optional.of(new ActorStationArrival(new ActorHotObservation(new ActorActuationId(bodyId, staleExecution), hot.sequence()), witness.station())),
                Optional.of(new ActorStationArrival(witness.observation(), witness.station().offset(1, 0, 0))), Optional.of(witness));
        for (var blocked : List.of(Optional.<ResourceFieldWorkTarget>empty(), Optional.of(work.target()))) {
            for (var arrival : arrivals) {
                var hotInput = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, hot, economy, f.resources().tool(), stock,
                        arrival, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 0, Optional.empty(), blocked);
                var changed = CultivationWorkReview.review(state, rules, hotInput).map(value -> value.apply(state)).orElse(state);
                var current = changed.jobs().get(job.actor());
                if (arrival.equals(Optional.of(witness))) {
                    assertEquals(CultivationJob.Phase.WORK, current.phase());
                    assertTrue(current.work().orElseThrow().progress().running());
                    var recovered = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(changed));
                    var hotClock = recovered.jobs().get(job.actor()).work().orElseThrow().progress();
                    var coldClock = started.work().orElseThrow().progress();
                    assertEquals(coldClock, hotClock, "the same work and arrival tick retain the same HOT/COLD labour interval");
                    assertEquals(coldClock.completedAt(coldClock.activeUntilTick()), hotClock.completedAt(hotClock.activeUntilTick()));
                    assertEquals(0, hotClock.completedAt(0));
                } else {
                    assertNotEquals(CultivationJob.Phase.WORK, current.phase(), "a matching pose without current arrival authority grants no labour");
                    assertFalse(current.work().map(value -> value.progress().running()).orElse(false));
                }
                assertEquals(state.fields(), changed.fields());
                assertEquals(state.produced(), changed.produced()); assertEquals(state.harvests(), changed.harvests());
            }
        }
    }
    @Test void anotherPlantsBiologyContinuesWhileCompletedHarvestAndCargoAwaitTheirOwnerAcknowledgement() {
        var f = fixture(); var original = f.job().work().orElseThrow();
        var job = f.job().transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(original.finish(f.completion())),
                f.job().stock(), Optional.empty(), Optional.empty(), 2);
        var waiting = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var site = new SubjectId("site:independent-plant"); var id = new ResourceFieldLayout.CellId(1);
        var support = SurfaceAnchor.at(job.returnTo().x() + 4, job.returnTo().y(), job.returnTo().z());
        var cell = new ResourceFieldLayout.Cell(id, support.support().offset(0, 1, 0), support, support);
        var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var declaration = new ResourceSiteDeclaration(site, waiting.owner().subject(), new SubjectId("structure:independent-plant"),
                ResourceSiteKind.WHEAT_FIELD, new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(id, ResourceFieldCycle.Soil.DIRT)));
        var bare = ResourceFieldCycle.restore(site, layout, 1, Map.of(id,
                new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false)));
        var fields = waiting.fields().declare(declaration, bare);
        var cycle = bare.tilled(id).planted(id); fields = fields.replace(fields.site(site), cycle);
        var rights = new HashMap<>(waiting.grants());
        rights.put(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, site),
                Set.of(new SiteUseState.Grant(new SubjectId("land:independent-plant"), SiteUseState.Kind.CULTIVATION, waiting.owner().subject(), 1)));
        var surfaces = new HashMap<>(waiting.surfaces());
        surfaces.put(site, new CultivationSurface(1, layout.revision(), Map.of(id, ResourceFieldPhysicalSurface.Condition.of(cycle.cell(id))), Set.of(),
                Map.of(ResourceFieldPhysicalSurface.chunkOf(cell), new CultivationSurface.Column(1, CultivationSurface.Residence.DETACHED)), Map.of(id, cycle.generation(id))));
        waiting = new CultivationOwnerState(waiting.owner(), waiting.revision(), waiting.landRevision(), fields, rights, waiting.pending(), waiting.nextReviewTick(),
                waiting.workSequence(), waiting.jobs(), surfaces, waiting.plantTick(), waiting.produced(), waiting.harvests());
        var stock = f.stock().apply(f.completion().output().orElseThrow());
        var tool = f.resources().tool().apply(f.completion().tool().orElseThrow());
        var cargo = stock.resources().accounts().get(job.cargoAccount());
        assertEquals(Map.of(f.completion().output().orElseThrow().part().id(), 1), cargo.lotQuantities());
        var bootstrap = FrontierBootstrapper.create(waiting.owner().world(), 140, FrontierRulesets.installed("frontier-v3-clinical-care-r35"));
        long boundary = Math.multiplyExact((long) FieldAgronomy.growthPeriods(bootstrap, cell.crop()), bootstrap.ruleset().cadence().resourceGrowthStageInterval());
        var proposal = CultivationGrowth.advance(bootstrap, waiting, boundary).orElseThrow();
        var grown = CultivationOwnerCodec.event(CultivationOwnerCodec.event(proposal)).apply(waiting);
        grown = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(grown));
        assertEquals(1, grown.fields().cycle(site).cell(id).growthStage());
        assertEquals(waiting.jobs(), grown.jobs(), "biology cannot discard the completed effect or its outstanding resource access");
        assertEquals(waiting.fields().cycle(job.site()), grown.fields().cycle(job.site()));
        assertEquals(waiting.produced(), grown.produced()); assertEquals(waiting.harvests(), grown.harvests());
        assertTrue(CultivationGrowth.advance(bootstrap, grown, boundary).isEmpty());
        var recovered = grown; assertThrows(IllegalArgumentException.class, () -> proposal.apply(recovered));
        var recoveredStock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock));
        var recoveredTool = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(tool));
        var drained = new CultivationOwnerState.CellApplied(grown.jobs().get(job.actor()), boundary).apply(grown);
        assertEquals(1, drained.produced(ResourceSiteKind.WHEAT_FIELD)); assertEquals(1, drained.harvests(ResourceSiteKind.WHEAT_FIELD));
        assertEquals(1, drained.fields().cycle(site).cell(id).growthStage());
        assertEquals(cargo, recoveredStock.resources().accounts().get(job.cargoAccount()));
        assertSame(recoveredStock, recoveredStock.apply(f.completion().output().orElseThrow()));
        assertSame(recoveredTool, recoveredTool.apply(f.completion().tool().orElseThrow()));
        assertEquals(tool.item(), recoveredTool.item());
    }
    @Test void retainedNativeHarvestSettlesAfterWorkerDeathBeforeReleasingItsOwners() {
        for (boolean applied : List.of(false, true)) {
            var f = fixture(); var original = f.job().work().orElseThrow(); var prepared = original.execution().orElseThrow();
            var hot = liveBody(f); var bodyId = new ActorBodyId(f.job().actor(), 1);
            var actor = new OwnedWorkEffect.NativeActor(new ActorActuationId(bodyId, prepared.worker().execution()));
            var source = prepared.source();
            var execution = new CultivationJob.Execution(prepared.worker(), actor, prepared.tool(), prepared.output(),
                    new CultivationJob.Source(source.site(), source.layoutRevision(), source.column(), source.savedGeneration(), CultivationJob.Source.Access.NATIVE));
            var work = new CultivationJob.CellWork(original.intent(), original.target(), original.cell(), original.before(), original.outcome(),
                    original.progress(), Optional.of(execution), Optional.empty());
            var job = f.job().transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(work), f.job().stock(), Optional.empty(), Optional.empty(), 2);
            var state = nativeField(f.fields(), job); var at = hot.body().location();
            var fatality = new ActorBodyDied(bodyId, at.body(), at.condition().health(), Optional.of(at.body()), Optional.of(prepared.worker().execution()), "test:late-field-effect");
            var dead = hot.apply(new ActorBodyOwnerEvent(hot.body().owner(), UUID.randomUUID(), hot.sequence(), new ActorBodyOwnerEvent.Observed(fatality)),
                    new WorldBounds(-100, -100, 200, 200));
            dead = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(dead));
            var living = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                    .opened(job.admission()).completed();
            var authority = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(living.died(
                    new ResidentDeathNotice(living.owner(), dead.body().owner(), dead.sequence(), bodyId))));
            var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
            var stock = f.stock(); var tool = f.resources().tool();
            assertTrue(CultivationWorkReview.review(state, rules, inactiveInput(f, job, authority, dead, tool, stock, 3)).isEmpty(),
                    "death cannot discard a prepared native outcome");
            if (applied) {
                var effect = new OwnedWorkEffect(work.intent(), prepared.worker(), actor,
                        new OwnedWorkEffect.NativeResult(state.owner(), UUID.randomUUID(), "a".repeat(64), 1));
                var used = f.completion().tool().orElseThrow(); var output = f.completion().output().orElseThrow();
                var completion = new CultivationJob.Completion(effect,
                        Optional.of(new ExactEquipmentChange.WorkUsed(used.target(), used.operation(), used.reservation(), used.use(), effect)),
                        Optional.of(new ResourceExtractionAccrued(output.target(), output.operation(), output.access(), effect, output.output(), output.part(), output.account(), output.slot(),
                                Optional.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorPocket(job.actor(),
                                        ActorBodyId.entityId(output.target().world(), job.actor()), ((ActorItemSlot.Pocket) output.slot()).index()), output.part().itemKind(), output.part().quantity())))));
                var completed = job.transition(job.phase(), job.toolRequest(), Optional.of(work.finish(completion)), job.stock(), job.delivery(), job.release(), 3);
                state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(completed)).apply(state);
                state = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(state)); job = state.jobs().get(job.actor());
                assertFalse(completion.result().observe(Optional.of(stock), Optional.of(tool)).ready());
                tool = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(tool.apply(completion.tool().orElseThrow())));
                assertFalse(completion.result().observe(Optional.of(stock), Optional.of(tool)).ready(), "wear alone is not material adoption");
                stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(completion.output().orElseThrow())));
                assertTrue(completion.result().observe(Optional.of(stock), Optional.of(tool)).ready());
                assertEquals(tool, tool.apply(completion.tool().orElseThrow())); assertEquals(stock, stock.apply(completion.output().orElseThrow()));
                var credited = new CultivationOwnerState.CellApplied(job, 4);
                state = CultivationOwnerCodec.event(CultivationOwnerCodec.event(credited)).apply(state);
                var adopted = state;
                assertThrows(IllegalArgumentException.class, () -> credited.apply(adopted));
                job = state.jobs().get(job.actor()); assertEquals(CultivationJob.Phase.ACKNOWLEDGE, job.phase());
                assertTrue(CultivationWorkReview.review(state, rules, inactiveInput(f, job, authority, dead, tool, stock, 5)).isEmpty(),
                        "even dead work retains its native acknowledgement");
                var acknowledged = job.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), job.stock(), job.delivery(), Optional.empty(), 5);
                state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(acknowledged)).apply(state); job = acknowledged;
            } else {
                var unused = job.transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(work.retryUnused()), job.stock(), job.delivery(), Optional.empty(), 3);
                state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(unused)).apply(state);
                state = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(state)); job = state.jobs().get(job.actor());
                assertEquals(f.fields().fields(), state.fields()); assertEquals(f.fields().produced(), state.produced());
            }
            var releasing = CultivationWorkReview.review(state, rules, inactiveInput(f, job, authority, dead, tool, stock, 6))
                    .orElseThrow(() -> new AssertionError("dead worker must release its settled resource loan"));
            state = releasing.apply(state); job = state.jobs().get(job.actor());
            var release = assertInstanceOf(ResourceStockChange.Release.class, job.stock().orElseThrow().request()); stock = stock.apply(release);
            state = CultivationWorkReview.settlePeers(state, job, authority, tool, stock, 7).orElseThrow().apply(state); job = state.jobs().get(job.actor());
            assertTrue(CultivationWorkReview.review(state, rules, inactiveInput(f, job, authority, dead, tool, stock, 8)).isEmpty(),
                    "the retained exact tool must finish death disposal before job retirement");
            var physical = dead.body().owner();
            var disposal = new EquipmentDeath.Prepared(tool.owner(), new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_DEATH_PREPARE, 1),
                    tool.revision(), tool.item(), tool.reservation().orElseThrow().operation(), fatality, UUID.randomUUID(), 1, UUID.randomUUID(), 1, fatality.expectedBody());
            tool = tool.apply(disposal);
            var observed = new EquipmentDeath.Observed(disposal, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_DEATH_OUTCOME, 2), UUID.randomUUID(), "b".repeat(64));
            tool = tool.apply(observed);
            assertTrue(CultivationWorkReview.review(state, rules, inactiveInput(f, job, authority, dead, tool, stock, 9)).isEmpty());
            tool = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(tool.apply(new EquipmentDeath.Closed(observed,
                    new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_DEATH_CLOSED, 2)))));
            state = CultivationWorkReview.review(state, rules, inactiveInput(f, job, authority, dead, tool, stock, 10)).orElseThrow().apply(state);
            assertFalse(state.jobs().containsKey(job.actor())); assertTrue(stock.access().isEmpty());
            assertEquals(applied ? 1 : 0, stock.resources().totalQuantity(f.fields().owner().subject(), "minecraft:wheat"));
            assertEquals(f.resources().tool().item().condition().damage() + (applied ? 1 : 0), tool.item().condition().damage());
            assertEquals(applied ? 1 : 0, state.fields().cycle(job.site()).harvestedCount());
            assertEquals(ActorLifeStatus.DEAD, ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(dead)).body().location().condition().status());
        }
    }
    private static ActorBodyOwnerState liveBody(Fixture f) {
        var body = f.resources().body(); var id = new ActorBodyId(f.job().actor(), 1); var bounds = new WorldBounds(-100, -100, 200, 200);
        body = body.apply(new ActorBodyOwnerEvent(body.body().owner(), UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.Prepared(id)), bounds);
        var at = body.body().location();
        return body.apply(new ActorBodyOwnerEvent(body.body().owner(), UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.Observed(
                new ActorBodyPresent(id, at.body(), at.condition().health(), f.job().work().orElseThrow().cell().workstation().standingBody(),
                        at.condition().health(), Optional.empty(), Optional.empty()))), bounds);
    }
    private static CultivationWorkReview.Input inactiveInput(Fixture f, CultivationJob job, ResidentAuthorityState authority, ActorBodyOwnerState body,
            ExactEquipmentState tool, ResourceStockState stock, long tick) {
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(f.fields().owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY,
                f.fields().owner().subject()), ResidentWorkPermissions.none());
        return new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, body, economy, tool, stock, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                false, false, false, 64, tick, Optional.empty(), Optional.empty());
    }
    @Test void aRefusedToolApproachClosesTheExactUnissuedHoeClaim() {
        var f = fixture(); var supply = cropSupply(f, 3);
        var job = f.job().transition(CultivationJob.Phase.TO_TOOL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .withInitialProfile(supply.person()).opened(job.admission()).completed();
        var claim = job.toolClaim(); var stored = ExactEquipmentState.fresh(claim.target(), claim.expectedItem(), f.resources().tool().permittedUses()).apply(claim);
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var target = job.goal().orElseThrow(); var origin = SurfaceAnchor.at(target.x() + 1, target.y(), target.z());
        var body = new ActorBodyOwnerState(new ActorBodyState(f.resources().body().body().owner(),
                ActorLocation.standingOn(origin, ActorKind.RESIDENT, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty()), Optional.empty());
        var refusal = new ActivityRouteRefusal(authority.current().orElseThrow(), job.movementOrder().orElseThrow(), origin,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH);
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, body, economy, Optional.of(stored), supply.stock(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                false, true, true, 64, 3, Optional.empty(), Optional.empty(), 0, List.of(stored), Optional.of(refusal));
        var cancelled = CultivationWorkReview.review(state, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), input).orElseThrow().apply(state).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.RELEASE_TOOL, cancelled.phase());
        var release = assertInstanceOf(ExactEquipmentChange.Release.class, cancelled.toolRequest().orElseThrow());
        assertEquals(claim.operation(), release.reservation());
        assertEquals(claim.expectedItem(), stored.apply(release).item());
    }
    @Test void aHoeClaimLostToAnotherActivityEndsTheVisitInsteadOfWaitingForever() {
        var f = fixture(); var claim = f.job().toolClaim();
        var job = f.job().transition(CultivationJob.Phase.RESERVING_TOOL, Optional.of(claim), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .opened(job.admission()).completed();
        var free = ExactEquipmentState.fresh(claim.target(), claim.expectedItem(), f.resources().tool().permittedUses());
        var other = new ExactEquipmentChange.Reserve(claim.target(), new OwnerOperationId(claim.operation().producer(), claim.operation().kind(),
                claim.operation().sequence() + 1), claim.expectedRevision(), claim.expectedItem(), claim.activity(), claim.source());
        assertTrue(CultivationWorkReview.settlePeers(state, job, authority, free, f.resources().stock(), 3).isEmpty(), "an unanswered claim still waits");
        var lost = CultivationWorkReview.settlePeers(state, job, authority, free.apply(other), f.resources().stock(), 3).orElseThrow().apply(state).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.CLEARING, lost.phase());
        assertTrue(lost.toolRequest().isEmpty());
    }
    @Test void aWithdrawnFieldAssignmentReleasesAnUncollectedHoeWithoutWalkingToIt() {
        cancelledBeforePickup(false, CultivationJob.Phase.TO_TOOL);
    }
    @Test void lostWorkReleasesTheUncollectedHoeEvenWithPermissionAtPickup() {
        cancelledBeforePickup(true, CultivationJob.Phase.TAKE_TOOL);
    }
    private void cancelledBeforePickup(boolean permitted, CultivationJob.Phase phase) {
        var f = fixture();
        var job = f.job().transition(phase, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var grant = f.resources().grant();
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .opened(job.admission()).completed();
        var claim = job.toolClaim();
        var stored = ExactEquipmentState.fresh(claim.target(), claim.expectedItem(), f.resources().tool().permittedUses()).apply(claim);
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                permitted ? new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor())))
                        : ResidentWorkPermissions.none());
        assertTrue(authority.permitsActuation(grant.execution()));
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, stored, f.resources().stock(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 3, Optional.empty(), Optional.empty());
        var cancelled = CultivationWorkReview.review(state, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), input)
                .orElseThrow().apply(state).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.RELEASE_TOOL, cancelled.phase());
        assertTrue(cancelled.goal().isEmpty());
        var release = assertInstanceOf(ExactEquipmentChange.Release.class, cancelled.toolRequest().orElseThrow());
        assertEquals(claim.operation(), release.reservation());
        assertEquals(claim.expectedItem(), stored.apply(release).item());
    }
    @Test void aBlockedToolReturnCanUseAnotherDeclaredStoreWithoutReplacingItsLoan() {
        var f = fixture(); var held = f.resources().tool(); var grant = f.resources().grant();
        var job = f.job().transition(CultivationJob.Phase.RETURN_TOOL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var box = new SubjectId("container:alternate-return"); var point = f.resources().body().body().location().supportingSurface();
        var endpoint = new ShipmentEndpoint.Storage(state.owner().subject(), box, point, Optional.empty(), point);
        var source = new ResourceStockSource(f.stock().owner(), box, 1, ResourceStockSource.Phase.DETACHED, List.of(),
                ContainerExactImage.empty(f.stock().owner(), box), Optional.empty(), 0, Optional.empty());
        var stock = ResourceStockState.fresh(f.stock().owner(), FungibleResourceLedger.empty(), f.stock().controllers(), ResourceStockSources.fresh(List.of(source)));
        var authority = new ResidentAuthorityState(grant.request().target(), Optional.empty(), Map.of(state.owner(), grant.request().operation().sequence()),
                Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), grant.execution().generation(), Optional.of(grant), List.of(), Optional.empty(), Optional.of(grant.request()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()), ResidentWorkPermissions.none());
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, held, stock, Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, false, 64, 3,
                Optional.of(new CultivationJob.ToolReturn(endpoint, new InventoryCustody.ContainerSlot(box, 0))), Optional.empty());
        var redirected = CultivationWorkReview.review(state, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), input).orElseThrow().apply(state).jobs().get(job.actor());
        assertEquals(endpoint, redirected.toolReturn().endpoint());
        assertEquals(endpoint.station(), redirected.goal().orElseThrow());
        assertEquals(job.toolClaim(), redirected.toolClaim(), "a different warehouse does not issue another tool or change its original loan");
        var capacity = new ColdContainerCapacity(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, state.owner().subject()),
                source, ContainerCompartmentLayout.stock(27), Set.of());
        var request = OwnedFieldEquipmentVisit.coldTransfer(held, grant, job.toolClaim().operation(), input.coldActor().orElseThrow(), source,
                source.savedExactImage(), capacity, endpoint, 0, ActorContainerItemOrder.Direction.PLACE, held.acceptedSequences().getOrDefault(state.owner(), 0L) + 1);
        assertTrue(request.current(held));
        var placed = held.apply(request).apply(new ColdEquipmentUse.Applied(request, new ContainerColdLease(request.source(), 1))).apply(new ColdEquipmentUse.Closed(request, true));
        assertEquals(new InventoryCustody.ContainerSlot(box, 0), placed.item().custody());
        assertEquals(held.reservation(), placed.reservation(), "custody completion must still release the retained loan normally");
        assertEquals(new InventoryCustody.Actor(job.actor()), held.item().custody(), "receiving advice must not move the item");
    }
    static Fixture fixture() { return withPreparationCells(0); }
    private static Fixture withPreparationCells(int count) {
        var f = CompletedWorkConsequenceTest.fixture(); var controller = f.grant().controller(); var site = new SubjectId("site:owned-field");
        var cellId = new ResourceFieldLayout.CellId(1); var support = f.body().body().location().supportingSurface();
        var cell = new ResourceFieldLayout.Cell(cellId, support.support().offset(0, 1, 0), support, support);
        var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var declaration = new ResourceSiteDeclaration(site, controller.subject(), new SubjectId("structure:field"), ResourceSiteKind.WHEAT_FIELD,
                new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(cellId, ResourceFieldCycle.Soil.DIRT)));
        var cycle = ResourceFieldCycle.restore(site, layout, 1, Map.of(cellId,
                new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false)));
        var fields = new ResourceSiteState(Map.of(), Map.of(), Map.of()).declare(declaration, cycle);
        cycle = cycle.tilled(cellId).planted(cellId);
        for (int stage = 0; stage < 7; stage++) cycle = cycle.advanceGrowth(cellId);
        fields = fields.replace(fields.site(site), cycle);
        for (int i = 2; i <= count + 1; i++) {
            var at = support.offset(i, 0, 0);
            var key = new ResourceFieldLayout.CellId(i);
            var point = new ResourceFieldLayout.Cell(key, at.support().offset(0, 1, 0), at, at);
            var soil = Map.of(key, ResourceFieldCycle.Soil.DIRT);
            layout = cycle.layout().extend(List.of(point), i + 1L, soil);
            fields = fields.extend(site, layout, soil);
            cycle = fields.cycle(site);
            var sowing = new HashSet<>(cycle.sowing().cells());
            sowing.add(key);
            fields = fields.replace(fields.site(site), cycle.withSowing(cycle.sowing().revise(sowing)));
            cycle = fields.cycle(site);
        }
        var loan = new ResourceStockChange.Borrow(f.stock().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.RESOURCE_BORROW, 1), controller, f.grant());
        var stock = f.stock().apply(loan); var intent = UUID.randomUUID();
        var extraction = FieldHarvestExtraction.prepareKnown(cycle, cellId, intent.toString(), f.grant().execution());
        var account = new SubjectId(f.grant().execution().activityOwnerId().value() + "-crop");
        var part = new ResourceLot(new SubjectId("lot:field-output"), controller.subject(), "minecraft:wheat", 1, "test:field", List.of());
        var effect = new OwnedWorkEffect(intent, f.grant(), new OwnedWorkEffect.ColdResult(f.body(), f.vacancy()), new OwnedWorkEffect.CanonicalResult(f.grant().controller()));
        var tool = new ToolUse(f.tool().item(), 1);
        var work = new CultivationJob.CellWork(intent, cycle.target(cellId), cell, cycle.cell(cellId), ResourceFieldCycle.WorkOutcome.HARVESTED,
                WorkProgress.pending(1, 0).resume(0, 1000, 2).pause(1),
                Optional.of(new CultivationJob.Execution(f.grant(),effect.actor(),Optional.of(new CultivationJob.Tool(f.tool().owner(), f.claim().operation(), tool)),
                    Optional.of(new CultivationJob.Output(loan, part, account, new ActorItemSlot.Pocket(0), extraction)), new CultivationJob.Source(site,layout.revision(),ResourceFieldPhysicalSurface.chunkOf(cell),1,
                        CultivationJob.Source.Access.DETACHED))), Optional.empty());
        var job = new CultivationJob(f.grant().request(), site, CultivationJob.Phase.EFFECT, f.claim(),
                new CultivationJob.ToolReturn(f.claim().source(), (InventoryCustody.ContainerSlot) f.claim().expectedItem().custody()),
                Optional.empty(), Optional.of(work), Optional.of(new CultivationJob.Stock(loan)), Optional.empty(), support, Optional.empty(), 1);
        var grant = new SiteUseState.Grant(new SubjectId("land:field"), SiteUseState.Kind.CULTIVATION, controller.subject(), 1);
        var state = new CultivationOwnerState(controller, 1, 1, fields, Map.of(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, site), Set.of(grant)), Optional.empty(), 0, 1, Map.of(job.actor(), job), Map.of(site,
                new CultivationSurface(1,layout.revision(),Map.of(cellId,ResourceFieldPhysicalSurface.Condition.of(cycle.cell(cellId))),Set.of(),Map.of(ResourceFieldPhysicalSurface.chunkOf(cell),new CultivationSurface.Column(1,
                    CultivationSurface.Residence.DETACHED)),Map.of(cellId,cycle.generation(cellId)))), 0, Map.of(), Map.of());
        var completed = new CultivationJob.Completion(effect, Optional.of(new ExactEquipmentChange.WorkUsed(f.tool().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_WORK_USED, 3),
                f.claim().operation(), tool, effect)), Optional.of(new ResourceExtractionAccrued(stock.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED, 1),
                    loan, effect, extraction.output().getFirst(), part, account, new ActorItemSlot.Pocket(0), Optional.empty())));
        return new Fixture(f, state, job, completed, stock);
    }
    @Test void completingLabourAdoptsPreparedEffectOnceButNeverSkipsTimeOrStockAccess() {
        var f = fixture(); var original = f.job(); var before = original.work().orElseThrow();
        var running = new CultivationJob.CellWork(before.intent(), before.target(), before.cell(), before.before(), before.outcome(),
                WorkProgress.pending(1, 0).resume(0, 1000, 2), Optional.empty(), Optional.empty());
        var job = original.transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(running), original.stock(), Optional.empty(), Optional.empty(), 0);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(original), Optional.of(job)).apply(f.fields());
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var boot = FrontierBootstrapper.create(state.owner().world(), 140, rules);
        var sample = HumanPopulation.initialProfile(boot, boot.settlements().getFirst().residents().getFirst(), 0);
        var profile = new ResidentProfile(job.actor(), sample.householdId(), state.owner().subject(), sample.role(), sample.name(), 0,
                sample.skills(), sample.capabilities(), sample.combatStyle(), sample.combatProfile());
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .withInitialProfile(profile).opened(job.admission()).completed();
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        // A finished preview does not grant labour before its real boundary.
        for (long tick : List.of(0L, 1L)) {
            var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, f.resources().tool(), f.stock(), Optional.empty(),
                    Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(),
                    before.execution(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, tick, Optional.empty(), Optional.empty());
            var change = CultivationWorkReview.review(state, rules, input);
            if (tick == 0) assertTrue(change.isEmpty(), "prepared output cannot complete unfinished labour");
            else {
                var adopted = change.orElseThrow().apply(state); var next = adopted.jobs().get(job.actor());
                assertEquals(CultivationJob.Phase.EFFECT, next.phase()); assertTrue(next.work().orElseThrow().progress().complete());
                assertTrue(next.work().orElseThrow().completed().isPresent(), "the detached consequence is retained without another pause-only review");
                assertEquals(state.fields(), adopted.fields(), "preparation is not a harvested crop");
                assertThrows(IllegalArgumentException.class, () -> change.orElseThrow().apply(adopted));
            }
        }
        // Even a valid output preview cannot replace the owner's stock loan.
        var withoutLoan = job.transition(job.phase(), job.toolRequest(), job.work(), Optional.empty(), job.delivery(), job.release(), 0);
        var noLoanState = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(withoutLoan)).apply(state);
        var noLoan = new CultivationWorkReview.Input(job.actor(), Optional.of(withoutLoan), authority, f.resources().body(), economy, f.resources().tool(), f.stock(), Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(), before.execution(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 1, Optional.empty(), Optional.empty());
        var waiting = CultivationWorkReview.review(noLoanState, rules, noLoan).orElseThrow().apply(noLoanState).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.WORK, waiting.phase()); assertTrue(waiting.work().orElseThrow().progress().complete());
        assertTrue(waiting.work().orElseThrow().execution().isEmpty());
    }
    @Test void closingTheWorkWindowCannotDiscardACompletedHarvestWaitingForItsEffect() {
        var f = fixture(); var original = f.job(); var work = original.work().orElseThrow();
        var pendingEffect = new CultivationJob.CellWork(work.intent(), work.target(), work.cell(), work.before(), work.outcome(),
                WorkProgress.pending(1, 0).resume(0, 1000, 1), Optional.empty(), Optional.empty());
        var job = original.transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(pendingEffect), original.stock(), Optional.empty(), Optional.empty(), 0);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(original), Optional.of(job)).apply(f.fields());
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var boot = FrontierBootstrapper.create(state.owner().world(), 140, rules);
        var sample = HumanPopulation.initialProfile(boot, boot.settlements().getFirst().residents().getFirst(), 0);
        var profile = new ResidentProfile(job.actor(), sample.householdId(), state.owner().subject(), sample.role(), sample.name(), 0,
                sample.skills(), sample.capabilities(), sample.combatStyle(), sample.combatProfile());
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .withInitialProfile(profile).opened(job.admission()).completed();
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        // The labour interval ended at tick1. Later FREE time adds no work,
        // but cannot erase the earned harvest before its prepared effect arrives.
        var waiting = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, f.resources().tool(), f.stock(), Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, true, 64, 3, Optional.empty(), Optional.empty());
        var paused = CultivationWorkReview.review(state, rules, waiting).orElseThrow().apply(state);
        var retained = paused.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.WORK, retained.phase());
        assertEquals(work.intent(), retained.work().orElseThrow().intent());
        assertTrue(retained.work().orElseThrow().progress().complete());
        assertEquals(state.fields(), paused.fields());
        var ready = new CultivationWorkReview.Input(job.actor(), Optional.of(retained), authority, f.resources().body(), economy, f.resources().tool(), f.stock(), Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(), work.execution(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, true, 64, 4, Optional.empty(), Optional.empty());
        var next = CultivationWorkReview.review(paused, rules, ready).orElseThrow().apply(paused).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.EFFECT, next.phase());
        assertEquals(work.intent(), next.work().orElseThrow().intent());
        assertTrue(next.work().orElseThrow().completed().isPresent());
    }
    @Test void partialHarvestReleasesUnusedStockAccessAndResumesTheSameIntentAfterFreeTime() {
        var f = fixture(); var original = f.job(); var work = original.work().orElseThrow();
        var half = new CultivationJob.CellWork(work.intent(), work.target(), work.cell(), work.before(), work.outcome(),
                WorkProgress.pending(2, 0).resume(0, 1000, 1), Optional.empty(), Optional.empty());
        var job = original.transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(half), original.stock(),
                Optional.empty(), Optional.empty(), 0);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(original), Optional.of(job)).apply(f.fields());
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var boot = FrontierBootstrapper.create(state.owner().world(), 140, rules);
        var sample = HumanPopulation.initialProfile(boot, boot.settlements().getFirst().residents().getFirst(), 0);
        var profile = new ResidentProfile(job.actor(), sample.householdId(), state.owner().subject(), sample.role(), sample.name(), 0,
                sample.skills(), sample.capabilities(), sample.combatStyle(), sample.combatProfile());
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .withInitialProfile(profile).opened(job.admission()).completed();
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY,
                state.owner().subject()), new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var cold = Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy()));
        var free = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy,
                f.resources().tool(), f.stock(), Optional.empty(), cold, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, true, 64, 3,
                Optional.empty(), Optional.empty());
        state = CultivationWorkReview.review(state, rules, free).orElseThrow().apply(state);
        var releasing = state.jobs().get(job.actor());
        var release = assertInstanceOf(ResourceStockChange.Release.class, releasing.stock().orElseThrow().request());
        var stock = f.stock().apply(release);
        state = CultivationWorkReview.settlePeers(state, releasing, authority, f.resources().tool(), stock, 3).orElseThrow().apply(state);
        var released = state.jobs().get(job.actor());
        var pause = new CultivationWorkReview.Input(job.actor(), Optional.of(released), authority, f.resources().body(), economy,
                f.resources().tool(), stock, Optional.empty(), cold, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, true, 64, 3,
                Optional.empty(), Optional.empty());
        state = CultivationWorkReview.review(state, rules, pause).orElseThrow().apply(state);
        state = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(state));
        var retained = state.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.WORK, retained.phase());
        assertEquals(work.intent(), retained.work().orElseThrow().intent());
        assertEquals(work.target(), retained.work().orElseThrow().target());
        assertEquals(1000, retained.work().orElseThrow().progress().completedMilliWork());
        assertFalse(retained.work().orElseThrow().progress().running());
        assertTrue(retained.stock().isEmpty()); assertTrue(stock.access().isEmpty());
        assertEquals(f.fields().fields(), state.fields(), "neither FREE time nor checkpointing harvests a crop");
        var nextShift = new CultivationWorkReview.Input(job.actor(), Optional.of(retained), authority, f.resources().body(), economy,
                f.resources().tool(), stock, Optional.empty(), cold, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 24000,
                Optional.empty(), Optional.empty());
        var resumed = CultivationWorkReview.review(state, rules, nextShift).orElseThrow().apply(state).jobs().get(job.actor());
        assertEquals(work.intent(), resumed.work().orElseThrow().intent());
        assertEquals(1000, resumed.work().orElseThrow().progress().completedMilliWork());
        assertTrue(resumed.work().orElseThrow().progress().running());
        assertTrue(resumed.work().orElseThrow().execution().isEmpty(), "resumption starts only unpaid labour, not a harvest effect");
    }
    @Test void oneOccupiedHarvestCannotSendAnotherWorkerForASeparateTool() {
        var f = fixture();
        var input = admission(f, f.fields(), new SubjectId("resident:another-farmer"), spareTool(f, "unused", 2));
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        assertFalse(CultivationWorkReview.admission(f.fields(), rules, input).permitted());
        assertTrue(CultivationWorkReview.review(f.fields(), rules, input).isEmpty());
    }

    @Test void staffingCountsAClaimedHoeOnlyOnceAndKeepsTheWorkerWithCargo() {
        var f = withPreparationCells(2);
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var first = spareTool(f, "available", 2);
        var second = spareTool(f, "unreachable", 3);
        var active = Set.of(f.job().actor());
        var offer = admission(f, f.fields(), new SubjectId("resident:earlier-farmer"), first);
        var booked = CultivationWorkReview.review(f.fields(), rules, offer).orElseThrow().apply(f.fields());
        assertEquals(1, CultivationStart.staffable(f.fields(), f.stock(), rules, List.of(first), active, 3, tool -> false));
        assertEquals(2, CultivationStart.staffable(booked, f.stock(), rules, List.of(first, second), active, 3, tool -> tool == first));
        assertEquals(3, CultivationStart.staffable(booked, f.stock(), rules, List.of(first, second), active, 3, tool -> true));
    }

    @Test void sowingWithoutEquipmentRetainsCellAndCompletedLabourAcrossRecovery() {
        var f = fixture(); var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var harvested = f.job().transition(CultivationJob.Phase.EFFECT, Optional.empty(),
                Optional.of(f.job().work().orElseThrow().finish(f.completion())), f.job().stock(), Optional.empty(), Optional.empty(), 2);
        var state = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.of(harvested)).apply(f.fields());
        state = new CultivationOwnerState.CellApplied(harvested, 2).apply(state);
        state = new CultivationOwnerState.JobChanged(harvested.actor(), Optional.of(state.jobs().get(harvested.actor())), Optional.empty()).apply(state);
        var site = harvested.site(); var cell = harvested.work().orElseThrow().target().cellId();
        var cycle = state.fields().cycle(site); cycle = cycle.withSowing(cycle.sowing().revise(Set.of(cell)));
        state = new CultivationOwnerState.Changed(state.revision(), state.fields().replace(state.fields().site(site), cycle), state.grants(), Optional.empty(), 0).apply(state);
        var person = cropSupply(f).person(); var owner = state.owner();
        var authority = ResidentAuthorityState.vacant(f.job().admission().target(), Map.of(owner, Set.of(ActorActivityKind.FIELD_HARVEST))).withInitialProfile(person);
        var acquire = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                authority.generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST,
                    state.jobId(state.workSequence() + 1), ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var sow = CultivationWorkReview.sowingWork(state, rules, site, cell, 3);
        var job = new CultivationJob(acquire, site, CultivationJob.Phase.ADMITTING, Optional.empty(), Optional.empty(), Optional.of(sow), Optional.empty(), Optional.empty(),
                f.job().returnTo(), Optional.empty(), 3);
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, owner.subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var actor = new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy());
        var stock = f.resources().stock();
        var admitted = bareReview(job, Optional.empty(), authority, economy, stock, actor, Optional.of(job), Optional.empty(), 3);
        state = CultivationWorkReview.review(state, rules, admitted).orElseThrow().apply(state);
        state = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(state));
        assertEquals(job, state.jobs().get(job.actor()));
        assertTrue(CultivationStart.sowingCells(state, site, new SubjectId("resident:other-sower"), 1).isEmpty());
        assertFalse(OwnedFieldEquipmentVisit.requiresTransfer(job, null));
        authority = authority.opened(acquire).completed();
        state = CultivationWorkReview.review(state, rules, bareReview(job, Optional.of(job), authority, economy, stock, actor, Optional.empty(), Optional.empty(), 4)).orElseThrow().apply(state);
        job = state.jobs().get(job.actor()); assertEquals(CultivationJob.Phase.TO_CELL, job.phase());
        state = CultivationWorkReview.review(state, rules, bareReview(job, Optional.of(job), authority, economy, stock, actor, Optional.empty(), Optional.empty(), 5)).orElseThrow().apply(state);
        job = state.jobs().get(job.actor()); assertEquals(CultivationJob.Phase.WORK, job.phase());
        var progress = job.work().orElseThrow().progress(); long tick = progress.activeUntilTick();
        var preview = job.transition(job.phase(), Optional.empty(), Optional.of(job.work().orElseThrow().labour(progress.pause(tick))), Optional.empty(), Optional.empty(), Optional.empty(), tick);
        var boot = FrontierBootstrapper.create(owner.world(), 140, rules);
        var effect = OwnedFieldColdWork.prepare(boot, state, preview, authority.current().orElseThrow(), null, stock, actor, CultivationJob.Source.Access.DETACHED).orElseThrow();
        assertTrue(effect.tool().isEmpty()); assertTrue(effect.output().isEmpty());
        state = CultivationWorkReview.review(state, rules, bareReview(job, Optional.of(job), authority, economy, stock, actor, Optional.empty(), Optional.of(effect), tick)).orElseThrow().apply(state);
        state = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(state));
        job = state.jobs().get(job.actor()); assertEquals(CultivationJob.Phase.EFFECT, job.phase());
        var change = new CultivationOwnerState.CellApplied(job, tick);
        var planted = change.apply(state);
        assertEquals(ResourceFieldCycle.Crop.GROWING, planted.fields().cycle(site).cell(cell).crop());
        assertEquals(state.produced(), planted.produced()); assertEquals(state.harvests(), planted.harvests());
        assertThrows(IllegalArgumentException.class, () -> change.apply(planted));
        assertTrue(planted.jobs().get(job.actor()).equipment().isEmpty());
    }

    @Test void aGrowingHarvestWaveKeepsFutureEquipmentDemandWithoutCreatingCurrentWork() {
        var f = fixture(); var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var state = f.fields(); var site = f.job().site(); var fields = state.fields(); var cycle = fields.cycle(site);
        var additions = new ArrayList<ResourceFieldLayout.Cell>(); var grounds = new HashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.Soil>();
        for (int i = 2; i <= 401; i++) {
            var id = new ResourceFieldLayout.CellId(i); var at = f.job().returnTo().offset(i, 0, 0);
            additions.add(new ResourceFieldLayout.Cell(id, at.support().offset(0, 1, 0), at, at)); grounds.put(id, ResourceFieldCycle.Soil.DIRT);
        }
        fields = fields.extend(site, cycle.layout().extend(additions, 402, grounds), grounds); cycle = fields.cycle(site);
        cycle = cycle.withSowing(cycle.sowing().revise(cycle.layout().cells().stream().map(ResourceFieldLayout.Cell::id).collect(java.util.stream.Collectors.toSet())));
        var first = cycle.layout().cells().getFirst().id();
        cycle = cycle.worked(first, ResourceFieldCycle.WorkOutcome.HARVESTED);
        for (var cell : cycle.layout().cells()) {
            if (cycle.cell(cell.id()).soil().untilled()) cycle = cycle.tilled(cell.id());
            cycle = cycle.planted(cell.id());
        }
        fields = fields.replace(fields.site(site), cycle);
        var boot = FrontierBootstrapper.create(state.owner().world(), 140, rules);
        var seed = HumanPopulation.initialProfile(boot, boot.settlements().getFirst().residents().getFirst(), 0);
        var workers = new ArrayList<ResidentProfile>();
        for (int i = 0; i < 8; i++) workers.add(new ResidentProfile(new SubjectId("resident:future-" + i), seed.householdId(), state.owner().subject(), seed.role(), seed.name(), 0,
                seed.skills(), seed.capabilities(), seed.characteristics(), seed.combatStyle(), seed.combatProfile()));
        var workload = CultivationWorkload.assess(boot, SettlementDailySchedule.from(rules.residentLife()), fields, state.owner().subject(), workers,
                Map.of(ResourceSiteKind.WHEAT_FIELD, 1000L), ResidentWorkPermissions.none(), Map.of(ResourceSiteKind.WHEAT_FIELD, List.of(f.job().returnTo().support())), Map.of());
        assertEquals(0, workload.staffing().targetWorkers());
        assertTrue(workload.equipmentNeeds().getFirst().concurrentUnits() >= 4);
    }

    private static CultivationWorkReview.Input bareReview(CultivationJob job, Optional<CultivationJob> expected,
            ResidentAuthorityState authority, SettlementEconomyState economy, ResourceStockState stock, OwnedWorkEffect.ColdResult actor,
            Optional<CultivationJob> offer, Optional<CultivationJob.Execution> effect, long tick) {
        return new CultivationWorkReview.Input(job.actor(), expected, authority, actor.actor(), economy, Optional.empty(), stock, Optional.empty(),
                Optional.of(actor), offer, Optional.empty(), Optional.empty(), effect, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                false, true, false, 64, tick, Optional.empty(), Optional.empty(), 0, List.of());
    }

    @Test void twoSeparateLoansCannotBothUseTheLastFreePreparationCell() {
        var f = withPreparationCells(1);
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var first = admission(f, f.fields(), new SubjectId("resident:earlier-farmer"), spareTool(f, "first", 2));
        var booked = CultivationWorkReview.review(f.fields(), rules, first).orElseThrow().apply(f.fields());
        booked = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(booked));
        var second = admission(f, booked, new SubjectId("resident:later-farmer"), spareTool(f, "second", 3));
        assertFalse(CultivationWorkReview.admission(booked, rules, second).permitted());
        var previous = booked.jobs().get(first.actor());
        var released = new CultivationOwnerState.JobChanged(first.actor(), Optional.of(previous),
                Optional.of(previous.phase(CultivationJob.Phase.CLEARING, 4))).apply(booked);
        assertTrue(CultivationWorkReview.admission(released, rules, second).permitted());
    }

    @Test void anotherWorkersStockLoanDoesNotBlockAdmissionButUnissuedToolClaimsStayExclusive() {
        var f = withPreparationCells(2); var original = f.resources().claim().expectedItem();
        var second = new ExactItemStack(new SubjectId("item:second-hoe"), original.economicOwnerId(), original.itemKind(), 1,
                new InventoryCustody.ContainerSlot(f.resources().claim().source().containerId(), 1), original.condition());
        var tool = ExactEquipmentState.fresh(new CanonicalOwnerId(f.fields().owner().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, second.id()),
                second, f.resources().tool().permittedUses());
        var incoming = admission(f, f.fields(), new SubjectId("resident:second-farmer"), tool);
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var accepted = CultivationWorkReview.review(f.fields(), rules, incoming).orElseThrow().apply(f.fields());
        assertEquals(2, accepted.jobs().size());
        assertTrue(accepted.jobs().get(incoming.actor()).stock().isEmpty());
        assertEquals(f.job().stock(), accepted.jobs().get(f.job().actor()).stock(), "new staffing cannot replace the running worker's stock loan");
        var competing = admission(f, accepted, new SubjectId("resident:third-farmer"), tool);
        assertTrue(CultivationWorkReview.review(accepted, rules, competing).isEmpty(),
                "an admitted job owns its tool intention before the independent equipment reservation arrives");
        var prior = accepted.jobs().get(incoming.actor());
        var cleared = new CultivationOwnerState.JobChanged(prior.actor(), Optional.of(prior),
                Optional.of(prior.phase(CultivationJob.Phase.CLEARING, 3))).apply(accepted);
        assertTrue(CultivationWorkReview.review(cleared, rules, competing).isPresent(), "a closing job cannot keep already released equipment unavailable");
    }
    @Test void aFieldCohortKeepsIndependentProgressWhenAnotherAdmissionIsOvertaken() {
        var f = withPreparationCells(2); var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var tool = spareTool(f, "batch-hoe", 2);
        var valid = admission(f, f.fields(), new SubjectId("resident:valid-farmer"), tool);
        var afterValid = CultivationWorkReview.review(f.fields(), rules, valid).orElseThrow().apply(f.fields());
        // Its job sequence belongs to a different predecessor. This input must
        // neither be persisted nor abort the other worker's valid admission.
        var overtaken = admission(f, afterValid, new SubjectId("resident:overtaken-farmer"), tool);
        var decisions = CultivationWorkReview.batch(f.fields(), rules, List.of(overtaken, valid));
        assertEquals(List.of(CultivationWorkReview.Disposition.OVERTAKEN, CultivationWorkReview.Disposition.ACCEPTED),
                decisions.stream().map(CultivationWorkReview.Decision::disposition).toList());
        var result = f.fields();
        for (var decision : decisions) if (decision.change().isPresent()) result = decision.change().orElseThrow().apply(result);
        assertEquals(afterValid, result);
        assertEquals(f.job().stock(), result.jobs().get(f.job().actor()).stock());
    }
    @Test void aFieldCohortSharesUpdatedToolClaimsWithoutBlockingAnIndependentWorker() {
        var f = withPreparationCells(2); var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var shared = spareTool(f, "shared-hoe", 2); var other = spareTool(f, "independent-hoe", 3);
        var first = admission(f, f.fields(), new SubjectId("resident:first-farmer"), shared);
        var afterFirst = CultivationWorkReview.review(f.fields(), rules, first).orElseThrow().apply(f.fields());
        var conflicting = admission(f, afterFirst, new SubjectId("resident:conflicting-farmer"), shared);
        var independent = admission(f, afterFirst, new SubjectId("resident:independent-farmer"), other);
        var decisions = CultivationWorkReview.batch(f.fields(), rules, List.of(first, conflicting, independent));
        assertEquals(List.of(CultivationWorkReview.Disposition.ACCEPTED, CultivationWorkReview.Disposition.NO_CHANGE,
                CultivationWorkReview.Disposition.ACCEPTED), decisions.stream().map(CultivationWorkReview.Decision::disposition).toList());
        assertEquals("TOOL_RETAINED_BY_ANOTHER_JOB", decisions.get(1).admission().orElseThrow().reason());
        assertFalse(decisions.get(1).admission().orElseThrow().permitted());
        assertTrue(decisions.get(0).admission().orElseThrow().permitted());
        assertTrue(decisions.get(2).admission().orElseThrow().permitted());
        var result = f.fields();
        for (var decision : decisions) if (decision.change().isPresent()) result = decision.change().orElseThrow().apply(result);
        assertEquals(Set.of(f.job().actor(), first.actor(), independent.actor()), result.jobs().keySet());
        assertEquals(f.job().stock(), result.jobs().get(f.job().actor()).stock(), "a batch cannot replace the current stock borrower");
        assertThrows(IllegalArgumentException.class, () -> CultivationWorkReview.batch(f.fields(), rules, List.of(first, first)), "one worker cannot advance twice on the same prepared body");
    }
    @Test void aConfirmedStockReleaseContinuesWithoutAnotherBodyPollButAnUnconfirmedOneRetainsItsBarrier() {
        var f = fixture(); var access = f.job().stock().orElseThrow().access();
        var release = new ResourceStockChange.Release(f.stock().owner(),
                new OwnerOperationId(f.fields().owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access);
        var job = f.job().transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(),
                Optional.of(new CultivationJob.Stock(release)), Optional.empty(), Optional.empty(), 3);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)));
        assertTrue(CultivationWorkReview.settlePeers(state, job, authority, f.resources().tool(), f.stock(), 3).isEmpty());
        var released = f.stock().apply(release);
        var next = CultivationWorkReview.settlePeers(state, job, authority, f.resources().tool(), released, 3).orElseThrow().apply(state);
        assertTrue(next.jobs().get(job.actor()).stock().isEmpty());
        assertEquals(CultivationJob.Phase.SELECT_CELL, next.jobs().get(job.actor()).phase());
        assertEquals(state.fields(), next.fields(), "a resource receipt cannot sow, harvest or manufacture labour");
        assertTrue(CultivationWorkReview.settlePeers(next, job, authority, f.resources().tool(), released, 3).isEmpty(),
                "a repeated predecessor cannot clear a later worker state");
    }
    @Test void anOldEmptyToolSnapshotCannotCompleteReleaseButItsExactConfirmationIgnoresWithdrawnAuthority() {
        var f = fixture(); var owner = f.fields().owner(); var held = f.resources().tool();
        var beforeReserve = ExactEquipmentState.fresh(held.owner(), f.resources().claim().expectedItem(), held.permittedUses());
        var reserved = beforeReserve.apply(f.resources().claim());
        var release = new ExactEquipmentChange.Release(held.owner(),
                new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RELEASE, reserved.acceptedSequences().get(owner) + 1), f.resources().claim().operation());
        var job = f.job().transition(CultivationJob.Phase.RELEASE_TOOL, Optional.of(release), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 3);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(owner, Set.of(ActorActivityKind.FIELD_HARVEST)));
        assertTrue(authority.current().isEmpty());
        assertTrue(CultivationWorkReview.settlePeers(state, job, authority, beforeReserve, f.stock(), 3).isEmpty(),
                "absence of a reservation before issue is not release confirmation");
        assertTrue(CultivationWorkReview.settlePeers(state, job, authority, reserved, f.stock(), 3).isEmpty());
        var returned = reserved.apply(release);
        var cleared = CultivationWorkReview.settlePeers(state, job, authority, returned, f.stock(), 3).orElseThrow().apply(state);
        var next = cleared.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.CLEARING, next.phase());
        assertTrue(next.toolRequest().isEmpty());
        assertTrue(next.goal().isEmpty(), "closing already returned equipment does not create a route");
        authority = authority.opened(job.admission()).completed();
        var body = f.resources().body();
        var away = new SurfaceAnchor(job.returnTo().support().offset(1, 0, 0));
        var atDepot = new ActorBodyOwnerState(new ActorBodyState(body.body().owner(),
                ActorLocation.standingOn(away, ActorKind.RESIDENT, body.body().location().navigationProfile()), FencedRecoveryState.empty()), Optional.empty());
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, owner.subject()),
                new ResidentWorkPermissions(Map.of()));
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(next), authority, atDepot, economy, returned, f.stock(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 4, Optional.empty(), Optional.empty());
        var released = CultivationWorkReview.review(cleared, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), input).orElseThrow().apply(cleared).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.RELEASING, released.phase());
        assertEquals(job.admission().successor(), released.release().orElseThrow().execution());
    }
    private static ExactEquipmentState spareTool(Fixture f, String id, int slot) {
        var original = f.resources().claim().expectedItem();
        var item = new ExactItemStack(new SubjectId("item:" + id), original.economicOwnerId(), original.itemKind(), 1,
                new InventoryCustody.ContainerSlot(f.resources().claim().source().containerId(), slot), original.condition());
        return ExactEquipmentState.fresh(new CanonicalOwnerId(f.fields().owner().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()),
                item, f.resources().tool().permittedUses());
    }
    private static CultivationWorkReview.Input admission(Fixture f, CultivationOwnerState state, SubjectId actor, ExactEquipmentState tool) {
        var controller = f.fields().owner();
        var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                Map.of(controller, Set.of(ActorActivityKind.FIELD_HARVEST)));
        // These tests isolate concurrent worker/tool claims, with a real
        // admitted crop tranche and the quoted tool metadata already present.
        var supply = cropSupply(f, 3); var profile = supply.person();
        authority = authority.withInitialProfile(new ResidentProfile(actor, profile.householdId(), controller.subject(), profile.role(),
                profile.name(), profile.birthTick(), profile.skills(), profile.capabilities(), profile.characteristics(), profile.combatStyle(), profile.combatProfile()));
        var body = new ActorBodyOwnerState(new ActorBodyState(new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                f.resources().body().body().location(), FencedRecoveryState.empty()), Optional.empty());
        var acquire = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                authority.generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST,
                    state.jobId(state.workSequence() + 1), ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var claim = OwnedFieldEquipmentVisit.reserve(tool, new ResidentAuthorityState.Grant(acquire, acquire.successor()), f.resources().claim().source(), 1);
        var offered = new CultivationJob(acquire, f.job().site(), CultivationJob.Phase.ADMITTING, claim,
                new CultivationJob.ToolReturn(claim.source(), (InventoryCustody.ContainerSlot) tool.item().custody()), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                body.body().location().supportingSurface(), Optional.empty(), 2);
        var basis = supply.stock();
        var sources = ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(basis.owner(), claim.source().containerId())));
        var stock = new ResourceStockState(basis.owner(), basis.revision(), basis.resources(), sources, basis.controllers(), basis.access(),
                basis.accessSequences(), basis.operationSequences(), basis.pending(), basis.closed(), basis.unattempted(), basis.cold(),
                basis.stationUses(), basis.nativeEffects(), basis.extractions(), basis.cargo(), basis.mobile(), basis.allocations());
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, controller.subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(actor))));
        return new CultivationWorkReview.Input(actor, Optional.empty(), authority, body, economy, tool, stock, Optional.empty(), Optional.empty(), Optional.of(offered),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 3, Optional.empty(), Optional.empty(), 0, List.of(tool, f.resources().tool()));
    }
    @Test void admittedVisitRequestsItsToolWithoutExternalCoordination() {
        var f = fixture(); var prior = f.job();
        var job = prior.transition(CultivationJob.Phase.ADMITTING, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(prior), Optional.of(job)).apply(f.fields());
        var authority = new ResidentAuthorityState(job.admission().target(), Optional.empty(), Map.of(state.owner(), job.admission().operation().sequence()),
                Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), job.admission().successor().generation(), Optional.of(f.resources().grant()), List.of(), Optional.empty(), Optional.of(job.admission()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, f.resources().tool(), f.stock(), Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 3, Optional.empty(), Optional.empty());
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var equipped = CultivationWorkReview.review(state, rules, input).orElseThrow().next().orElseThrow();
        assertEquals(CultivationJob.Phase.RESERVING_TOOL, equipped.phase());
        assertEquals(Optional.of(job.toolClaim()), equipped.toolRequest());
    }
    @Test void retainedWorkExcludesInterferenceAndOldCompletionCannotHarvestAnotherPlant() {
        var f = fixture(); var work = f.job().work().orElseThrow(); var before = work.before();
        var lost = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, 0, false, false);
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.CellObserved(work.target(), before, lost).apply(f.fields()));
        var completed = f.job().transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(work.finish(f.completion())), f.job().stock(), Optional.empty(), Optional.empty(), 2);
        var state = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.of(completed)).apply(f.fields());
        state = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(state));
        var creditedStock = f.stock().apply(f.completion().output().orElseThrow());
        long quantity = f.completion().output().orElseThrow().output().quantity();
        assertEquals(0, CultivationProductionRequests.output(state, f.stock(), ResourceSiteKind.WHEAT_FIELD));
        assertEquals(quantity, CultivationProductionRequests.output(state, creditedStock, ResourceSiteKind.WHEAT_FIELD), "stock-confirmed child is visible before field publication");
        assertEquals(1, CultivationProductionRequests.harvests(state, creditedStock, ResourceSiteKind.WHEAT_FIELD));
        assertEquals(ResourceFieldCycle.Crop.ABSENT, CultivationProductionRequests.forecastFields(state, creditedStock).cycle(f.job().site()).cell(work.target().cellId()).crop(),
                "a confirmed pending harvest cannot also remain forecast as mature crop");
        var applied = new CultivationOwnerState.CellApplied(completed, 2);
        var next = CultivationOwnerCodec.event(CultivationOwnerCodec.event(applied)).apply(state);
        assertEquals(CultivationJob.Phase.ACKNOWLEDGE, next.jobs().get(f.job().actor()).phase());
        assertEquals(ResourceFieldCycle.Crop.ABSENT, next.fields().cycle(f.job().site()).cell(work.target().cellId()).crop());
        assertThrows(IllegalArgumentException.class, () -> applied.apply(next), "a repeated receipt cannot affect the next cell generation");
        assertNotEquals(work.target().generation(), next.fields().cycle(f.job().site()).generation(work.target().cellId()));
        assertEquals(quantity, next.produced(ResourceSiteKind.WHEAT_FIELD));
        assertEquals(1, next.harvests(ResourceSiteKind.WHEAT_FIELD));
        assertEquals(quantity, CultivationProductionRequests.output(next, creditedStock, ResourceSiteKind.WHEAT_FIELD), "field publication replaces pending credit without doubling output");
        var restored = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(next));
        assertEquals(1, restored.harvests(ResourceSiteKind.WHEAT_FIELD));
        assertEquals(quantity, CultivationProductionRequests.output(restored, f.stock(), ResourceSiteKind.WHEAT_FIELD), "progress does not require a remaining lot or current child receipt");
        var changed = new CultivationOwnerState.Changed(restored.revision(), restored.fields(), restored.grants(), restored.pending(), 30).apply(restored);
        assertEquals(quantity, changed.produced(ResourceSiteKind.WHEAT_FIELD), "land review preserves confirmed crop production");
    }
    /** Adds one cell beside the only worker, through the ordinary request, answer and recovery. */
    private static CultivationOwnerState expanded(CultivationOwnerState state, SubjectId site) {
        var base = state.fields(); var layout = base.cycle(site).layout();
        var key = new ResourceFieldLayout.CellId(layout.nextCellId());
        var at = layout.cells().getFirst().soil().offset((int) key.value(), 0, 0); var soil = Map.of(key, ResourceFieldCycle.Soil.DIRT);
        var next = layout.extend(List.of(new ResourceFieldLayout.Cell(key, at.support().offset(0, 1, 0), at, at)), key.value() + 1, soil);
        var proposed = base.extend(site, next, soil);
        var operation = new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, site); var area = new SubjectId("land:expansion");
        var request = new LandUseOwnerState.Admit(state.owner().subject(), Map.of(operation, Set.of(area)));
        var center = at.support();
        var land = request.apply(new LandUseOwnerState(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")),
                new SiteUseState(0, Map.of(area, new SiteUseState.Area(area, SiteUseState.Kind.CULTIVATION,
                        new io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume(center.offset(-20, -4, -20), center.offset(20, 20, 20)), Set.of(state.owner().subject()))), Map.of())));
        var pending = CultivationOwnerCodec.event(CultivationOwnerCodec.event(state.propose(base, proposed, request, 100))).apply(state);
        pending = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(pending));
        assertEquals(state.jobs(), pending.jobs());
        var grown = CultivationOwnerCodec.event(CultivationOwnerCodec.event(pending.landAnswered(true, land))).apply(pending);
        grown = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(grown));
        assertEquals(state.jobs(), grown.jobs(), "a worker keeps his exact cell while the field grows around him");
        assertEquals(layout.cells().size() + 1, grown.fields().cycle(site).layout().cells().size());
        assertEquals(ResourceFieldCycle.Crop.ABSENT, grown.fields().cycle(site).cell(key).crop(), "new land brings no plant");
        return grown;
    }
    @Test void aFieldGrowingAroundAPreparedHarvestYieldsThatPlantExactlyOnce() {
        var f = fixture(); var work = f.job().work().orElseThrow(); var site = f.job().site(); var cell = work.target().cellId();
        long quantity = f.completion().output().orElseThrow().output().quantity();
        var state = expanded(f.fields(), site);
        var lost = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, 0, false, false);
        var exposed = state;
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.CellObserved(
                exposed.fields().cycle(site).target(cell), work.before(), lost).apply(exposed), "a prepared harvest still protects its plant");
        var completed = f.job().transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(work.finish(f.completion())), f.job().stock(), Optional.empty(), Optional.empty(), 2);
        state = new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.of(completed)).apply(state);
        // The field may grow again after the physical cut but before its own acknowledgement.
        state = expanded(state, site);
        var applied = new CultivationOwnerState.CellApplied(completed, 2);
        var harvested = CultivationOwnerCodec.event(CultivationOwnerCodec.event(applied)).apply(state);
        assertEquals(quantity, harvested.produced(ResourceSiteKind.WHEAT_FIELD)); assertEquals(1, harvested.harvests(ResourceSiteKind.WHEAT_FIELD));
        assertEquals(ResourceFieldCycle.Crop.ABSENT, harvested.fields().cycle(site).cell(cell).crop());
        assertThrows(IllegalArgumentException.class, () -> applied.apply(harvested), "one plant cannot be credited twice");
        var after = expanded(harvested, site);
        assertThrows(IllegalArgumentException.class, () -> applied.apply(after), "another expansion cannot revive an old harvest");
        assertFalse(work.target().current(after.fields().cycle(site)), "the harvested plant generation is over in every later layout");
        assertEquals(quantity, after.produced(ResourceSiteKind.WHEAT_FIELD)); assertEquals(1, after.harvests(ResourceSiteKind.WHEAT_FIELD));
    }
    @Test void interferenceSeenAfterAnExpansionStillRetiresTheOlderUnpreparedVisit() {
        var f = fixture(); var before = f.job().work().orElseThrow(); var site = f.job().site();
        var walking = new CultivationJob.CellWork(before.intent(), before.target(), before.cell(), before.before(), before.outcome(),
                WorkProgress.pending(1, 0), Optional.empty(), Optional.empty());
        var job = f.job().transition(CultivationJob.Phase.TO_CELL, Optional.empty(), Optional.of(walking), f.job().stock(), Optional.empty(), Optional.empty(), 1);
        var state = expanded(nativeField(f.fields(), job), site);
        var target = state.fields().cycle(site).target(before.target().cellId());
        assertNotEquals(target, before.target()); assertTrue(before.target().current(state.fields().cycle(site)));
        var lost = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, 0, false, false);
        var next = new CultivationOwnerState.CellObserved(target, before.before(), lost).apply(state);
        assertEquals(CultivationJob.Phase.SELECT_CELL, next.jobs().get(job.actor()).phase());
        assertTrue(next.jobs().get(job.actor()).work().isEmpty()); assertEquals(0, next.harvests(ResourceSiteKind.WHEAT_FIELD));
    }
    @Test void completedHotConsequenceDrainsDuringFreezeWithoutBecomingForeignDrift() {
        var f = fixture(); var work = f.job().work().orElseThrow(); var grant = work.execution().orElseThrow().worker();
        var hot = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(f.job().actor(), 1), grant.execution());
        var execution = work.execution().orElseThrow();
        var prepared = new CultivationJob.Execution(grant,new OwnedWorkEffect.NativeActor(hot),execution.tool(),execution.output(),
                new CultivationJob.Source(execution.source().site(),execution.source().layoutRevision(),execution.source().column(),execution.source().savedGeneration(),CultivationJob.Source.Access.NATIVE));
        var effect = new OwnedWorkEffect(work.intent(), grant, new OwnedWorkEffect.NativeActor(hot), new OwnedWorkEffect.NativeResult(grant.controller(), UUID.randomUUID(), "a".repeat(64), 1));
        var tool = f.completion().tool().orElseThrow(); var output = f.completion().output().orElseThrow();
        var completion = new CultivationJob.Completion(effect, Optional.of(new ExactEquipmentChange.WorkUsed(tool.target(), tool.operation(), tool.reservation(), tool.use(), effect)),
                Optional.of(new ResourceExtractionAccrued(output.target(), output.operation(), output.access(), effect, output.output(), output.part(), output.account(), output.slot(),
                    Optional.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorPocket(f.job().actor(),
                        io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(output.target().world(), f.job().actor()), ((ActorItemSlot.Pocket) output.slot()).index()), output.part().itemKind(), output.part().quantity())))));
        var completedWork = new CultivationJob.CellWork(work.intent(), work.target(), work.cell(), work.before(), work.outcome(), work.progress(), Optional.of(prepared), Optional.of(completion));
        var completed = f.job().transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(completedWork), f.job().stock(), Optional.empty(), Optional.empty(), 2);
        var initial = new CultivationOwnerState(f.fields().owner(), f.fields().revision(), f.fields().landRevision(), f.fields().fields(), f.fields().grants(), f.fields().pending(),
                f.fields().nextReviewTick(), f.fields().workSequence(), Map.of(completed.actor(), completed), f.fields().surfaces(), 0, f.fields().produced(), f.fields().harvests());
        var column = ResourceFieldPhysicalSurface.chunkOf(work.cell()); var loading = new CultivationOwnerState.SurfaceLoading(completed.site(), column).apply(initial);
        var frozen = loading.surfaces().get(completed.site());
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.SurfacePresented(completed.site(), frozen, column, Map.of(work.target().cellId(), ResourceFieldPhysicalSurface.Condition.of(work.before())),
                Set.of()).apply(loading));
        var adopted = new CultivationOwnerState.CellApplied(completed, 2).apply(loading);
        var surface = adopted.surfaces().get(completed.site()); var after = ResourceFieldPhysicalSurface.Condition.of(adopted.fields().cycle(completed.site()).cell(work.target().cellId()));
        assertEquals(after, surface.saved().get(work.target().cellId()), "completed native postimage updates the predecessor before loader comparison");
        var exposed = new CultivationOwnerState.SurfacePresented(completed.site(), surface, column, Map.of(work.target().cellId(), after), Set.of()).apply(adopted);
        assertTrue(exposed.surfaces().get(completed.site()).loading().isEmpty());
    }
    @Test void vanishedCropDemandReturnsServiceableToolInsteadOfHarvestingAnotherMatureCell() {
        var f = fixture(); var prior = f.job(); var supply = cropSupply(f);
        var selected = prior.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        var state = new CultivationOwnerState.JobChanged(prior.actor(), Optional.of(prior), Optional.of(selected)).apply(f.fields());
        var authority = new ResidentAuthorityState(prior.admission().target(), Optional.empty(), Map.of(state.owner(), prior.admission().operation().sequence()),
                Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), prior.admission().successor().generation(), Optional.of(f.resources().grant()), List.of(), Optional.empty(), Optional.of(prior.admission()),
                    Optional.of(supply.person()));
        var permittedEconomy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(prior.actor()))));
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        for (boolean demand : List.of(false, true)) for (boolean permitted : List.of(true, false)) {
            var economy = permitted ? permittedEconomy : SettlementEconomyState.fresh(permittedEconomy.owner(), ResidentWorkPermissions.none());
            var input = new CultivationWorkReview.Input(prior.actor(), Optional.of(selected), authority, f.resources().body(), economy, f.resources().tool(), supply.stock(), Optional.empty(),
                    Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.of(prior.work().orElseThrow().target()),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, demand, 64, 3, Optional.empty(), Optional.empty(), 1);
            var next = CultivationWorkReview.review(state, rules, input).orElseThrow().apply(state).jobs().get(prior.actor());
            assertEquals(demand && permitted ? CultivationJob.Phase.TO_CELL : CultivationJob.Phase.TO_RETURN_TOOL, next.phase());
                assertEquals(demand && permitted, next.work().isPresent());
            assertEquals(f.resources().tool().reservation(), input.tool().reservation(), "withdrawing a future offer cannot release physical tool custody");
            assertEquals(f.fields().fields(), state.fields(), "selecting work cannot manufacture a harvest");
        }
    }
    @Test void aConsumerBatchLeavesTheFieldBeforeThePocketFillsEvenWhileMoreSowingIsAdmitted() {
        var f = fixture(); var work = f.job().work().orElseThrow();
        var completed = f.job().transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(work.finish(f.completion())), f.job().stock(), Optional.empty(), Optional.empty(), 2);
        var applied = new CultivationOwnerState.CellApplied(completed, 2).apply(new CultivationOwnerState.JobChanged(f.job().actor(), Optional.of(f.job()), Optional.of(completed)).apply(f.fields()));
        var acknowledged = applied.jobs().get(completed.actor());
        var job = acknowledged.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 3);
        var fields = applied.fields().planSowing(job.site(), Set.of(work.target().cellId()));
        var state = new CultivationOwnerState(applied.owner(), applied.revision(), applied.landRevision(), fields, applied.grants(), applied.pending(), applied.nextReviewTick(), applied.workSequence(), Map.of(job.actor(), job),
            applied.surfaces(), applied.plantTick(), applied.produced(), applied.harvests());
        assertTrue(fields.cycle(job.site()).hasAvailableWork(), "the consumer, not exhaustion of field work, triggers this trip");
        var stock = f.stock().apply(f.completion().output().orElseThrow()); var cargo = stock.resources().accounts().get(job.cargoAccount());
        var destination = new ResourceCustody.Container(job.toolReturn().endpoint().containerId());
        var order = new ActorContainerItemOrder(job.id(), job.actor(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination), destination, Optional.empty(), "minecraft:wheat", cargo.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(destination.containerId()), job.toolReturn().endpoint().station(), cargo.actorPresentation().orElseThrow(), 1, 1);
        var authority = new ResidentAuthorityState(job.admission().target(), Optional.empty(), Map.of(state.owner(), job.admission().operation().sequence()),
                Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), job.admission().successor().generation(), Optional.of(f.resources().grant()), List.of(), Optional.empty(), Optional.of(job.admission()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var warehouseId = new SubjectId("container:dispatch-buffer");
        var warehouseAt = job.toolReturn().endpoint().station();
        var warehouse = ContainerRecord.storage(warehouseId, state.owner().subject(), 27, StorageBlockKind.BARREL,
                new ResourceStoragePolicy(new ShipmentEndpoint.Storage(state.owner().subject(), warehouseId, warehouseAt, Optional.empty(), warehouseAt),
                        ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        // Repeated current stock images, rather than a first-delivery flag.
        record BufferCase(int stored, int target, boolean leaving, int consumerInput) {
            BufferCase(int stored, int target, boolean leaving) { this(stored, target, leaving, 0); }
        }
        for (var sample : List.of(new BufferCase(2, 3, true), new BufferCase(3, 3, false), new BufferCase(0, 3, false),
                new BufferCase(2, 12, true), new BufferCase(3, 12, false), new BufferCase(11, 12, false), new BufferCase(12, 12, false),
                new BufferCase(127, 128, false), new BufferCase(128, 128, false),
                new BufferCase(2, 12, false, 32), new BufferCase(2, 12, true, 0))) {
            int buffer = sample.stored();
            var ledger = stock.resources();
            if (buffer > 0) {
                var lot = new ResourceLot(new SubjectId("lot:dispatch-buffer"), state.owner().subject(), "minecraft:wheat", buffer, "test:finite-buffer", List.of());
                var custody = new ResourceCustody.Container(warehouseId);
                ledger = ledger.issue(lot, new CustodyAccount(ContainerResourceAccounts.id(custody), custody, Map.of(lot.id(), buffer), Map.of()));
            }
            var sources = new ArrayList<>(stock.sources().containers().values()); sources.add(ResourceStockSource.fresh(stock.owner(), warehouseId));
            var containers = new ArrayList<ContainerRecord>(); containers.add(warehouse);
            if (sample.consumerInput() > 0) {
                var spec = new ProductionStationSpec(new SubjectId("station:dispatch-oven"), new SubjectId("facility:dispatch-oven"),
                        new SubjectId("container:dispatch-oven"), ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING,
                        new ProductionStationSpec.WorkplaceId("work"), warehouseAt, warehouseAt.offset(0, 0, 1), FacilityFacing.NORTH, 0, 1, 2);
                containers.add(new ContainerRecord(spec.containerId(), state.owner().subject(), 3, ContainerPurpose.PRODUCTION_STATION, Optional.of(spec), Optional.empty()));
                sources.add(ResourceStockSource.fresh(stock.owner(), spec.containerId()));
                var inputCustody = spec.custody(ActorContainerItemOrder.StationPort.INPUT);
                var lot = new ResourceLot(new SubjectId("lot:already-at-oven"), state.owner().subject(), "minecraft:wheat", sample.consumerInput(), "harvest", List.of());
                ledger = ledger.issue(lot, new CustodyAccount(ContainerResourceAccounts.id(inputCustody), inputCustody, Map.of(lot.id(), lot.quantity()), Map.of()));
            }
            var currentStock = ResourceStockState.fresh(stock.owner(), ledger, stock.controllers(), ResourceStockSources.fresh(sources));
            var dispatch = OwnedCropDemand.dispatch(state, currentStock, containers, fields.declarations().get(job.site()).kind(), new OwnedCropDemand.DeliveryBatch(3, sample.target()), job.actor());
            int threshold = dispatch.quantity();
            var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, f.resources().tool().apply(f.completion().tool().orElseThrow()), currentStock, Optional.empty(),
                    Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.of(fields.cycle(job.site()).target(work.target().cellId())),
                    Optional.empty(), Optional.empty(), Optional.of(order), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, threshold, 4, Optional.empty(), Optional.empty());
            var next = CultivationWorkReview.review(state, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), input).orElseThrow().apply(state).jobs().get(job.actor());
            var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
                assertEquals(sample.leaving() ? CultivationJob.Phase.TO_STORE : CultivationJob.Phase.TO_CELL, next.phase());
            assertEquals(sample.leaving() ? Optional.of(order) : Optional.empty(), next.delivery());
            assertEquals(1, stock.resources().accounts().get(job.cargoAccount()).lotQuantities().values().stream().mapToInt(Integer::intValue).sum(), "travel advice is not a resource transfer");
        }
    }
    @Test void earnedNextCellWorkCanUnloadEarlierHarvestWithoutLosingItsCursorOrWorkingDuringFreeTime() {
        var f = fixture(); var prior = f.job().work().orElseThrow();
        var cycle = f.fields().fields().cycle(f.job().site()).worked(prior.target().cellId(), ResourceFieldCycle.WorkOutcome.HARVESTED);
        var partial = new CultivationJob.CellWork(UUID.randomUUID(), cycle.target(prior.target().cellId()), prior.cell(),
                cycle.cell(prior.target().cellId()), ResourceFieldCycle.WorkOutcome.PLANTED,
                WorkProgress.pending(2, 2).resume(2, 1000, 3), Optional.empty(), Optional.empty());
        var job = f.job().transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(partial), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        var fields = f.fields().fields().replace(f.fields().fields().site(job.site()), cycle);
        var surface = f.fields().surfaces().get(job.site()).changed(cycle, partial.target().cellId(), false);
        var state = new CultivationOwnerState(f.fields().owner(), 2, f.fields().landRevision(), fields, f.fields().grants(), Optional.empty(), 0, 1,
                Map.of(job.actor(), job), Map.of(job.site(), surface), 0, f.fields().produced(), f.fields().harvests());
        var stock = f.stock().apply(f.completion().output().orElseThrow()); var access = f.job().stock().orElseThrow().access();
        stock = stock.apply(new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, 2), access));
        var authority = new ResidentAuthorityState(job.admission().target(), Optional.empty(), Map.of(state.owner(), job.admission().operation().sequence()),
                Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), job.admission().successor().generation(), Optional.of(f.resources().grant()), List.of(), Optional.empty(), Optional.of(job.admission()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var tool = f.resources().tool().apply(f.completion().tool().orElseThrow()); var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, tool, stock, Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, true, 64, 4, Optional.empty(), Optional.empty());
        state = CultivationWorkReview.review(state, rules, input).orElseThrow().apply(state);
        state = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(state));
        var waiting = state.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.SELECT_STORE, waiting.phase(), "a partially earned cell must not hold harvested grain overnight");
        assertEquals(partial.intent(), waiting.work().orElseThrow().intent());
        assertEquals(1000, waiting.work().orElseThrow().progress().completedMilliWork());
        assertFalse(waiting.work().orElseThrow().progress().running());
        var cargo = stock.resources().accounts().get(job.cargoAccount()); var destination = new ResourceCustody.Container(job.toolReturn().endpoint().containerId());
        var order = new ActorContainerItemOrder(job.id(), job.actor(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination), destination, Optional.empty(), "minecraft:wheat", cargo.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(destination.containerId()), job.toolReturn().endpoint().station(), cargo.actorPresentation().orElseThrow(), 1, 1);
        var delivery = new CultivationWorkReview.Input(job.actor(), Optional.of(waiting), authority, f.resources().body(), economy, tool, stock, Optional.empty(), input.coldActor(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(order), Optional.empty(), Optional.empty(), Optional.empty(), false, false, true, 64, 5, Optional.empty(), Optional.empty());
        state = CultivationWorkReview.review(state, rules, delivery).orElseThrow().apply(state);
        var departing = state.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.TO_STORE, departing.phase());
        assertEquals(waiting.work(), departing.work(), "choosing a receiver must preserve earned work");
        var blocked = new CultivationWorkReview.Input(job.actor(), Optional.of(departing), authority, f.resources().body(), economy, tool, stock, Optional.empty(), input.coldActor(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true, false, true, 64, 6, Optional.empty(), Optional.empty());
        state = CultivationWorkReview.review(state, rules, blocked).orElseThrow().apply(state);
        assertEquals(CultivationJob.Phase.SELECT_STORE, state.jobs().get(job.actor()).phase());
        assertEquals(waiting.work(), state.jobs().get(job.actor()).work());
        // At the existing transfer's empty-cargo boundary, the saved cell must
        // wait for WORK and then resume, rather than select another cell.
        var unloaded = departing.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), departing.work(), Optional.empty(), Optional.empty(), Optional.empty(), 7);
        assertEquals(CultivationWorkReview.FieldBoundary.WAIT_NEXT_SHIFT, CultivationWorkReview.fieldBoundary(rules, state, unloaded,
                economy, tool, f.resources().stock(), false, true, 64));
        assertEquals(CultivationWorkReview.FieldBoundary.RESUME_CELL, CultivationWorkReview.fieldBoundary(rules, state, unloaded,
                economy, tool, f.resources().stock(), true, true, 64));
        assertEquals(1000, unloaded.work().orElseThrow().progress().completedAt(24000), "waiting and hauling add no field labour");
        var before = cycle.cell(partial.target().cellId());
        var drift = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0,
                before.accounted(), before.yielded(), before.workAccessBlocked());
        state = CultivationOwnerState.SurfaceCaptured.from(state, job.site(), ResourceFieldPhysicalSurface.chunkOf(partial.cell()),
                Map.of(partial.target().cellId(), drift)).apply(state);
        state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(state.jobs().get(job.actor())), Optional.of(unloaded)).apply(state);
        state = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(state));
        var resume = new CultivationWorkReview.Input(job.actor(), Optional.of(unloaded), authority, f.resources().body(), economy, tool,
                f.resources().stock(), Optional.empty(), input.coldActor(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 24000, Optional.empty(), Optional.empty());
        var reselecting = CultivationWorkReview.review(state, rules, resume).orElseThrow().apply(state).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.SELECT_CELL, reselecting.phase());
        assertTrue(reselecting.work().isEmpty(), "an invalidated retained cell must release selection without waiting for nonexistent advice");
        assertEquals(unloaded.toolClaim(), reselecting.toolClaim());
    }
    @Test void aClosingFieldVisitDrainsItsLastCropAfterStaffingHasBeenWithdrawn() {
        var f = fixture();
        var job = f.job().transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), 3);
        var state = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.fields());
        var stock = f.stock().apply(f.completion().output().orElseThrow());
        var cargo = stock.resources().accounts().get(job.cargoAccount());
        var destination = new ResourceCustody.Container(job.toolReturn().endpoint().containerId());
        var order = new ActorContainerItemOrder(job.id(), job.actor(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination),
                        destination, Optional.empty(), "minecraft:wheat", cargo.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(destination.containerId()), job.toolReturn().endpoint().station(),
                cargo.actorPresentation().orElseThrow(), 1, 1);
        var authority = new ResidentAuthorityState(job.admission().target(), Optional.empty(), Map.of(state.owner(), job.admission().operation().sequence()),
                Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), job.admission().successor().generation(),
                Optional.of(f.resources().grant()), List.of(), Optional.empty(), Optional.of(job.admission()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                ResidentWorkPermissions.none());
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy,
                f.resources().tool().apply(f.completion().tool().orElseThrow()), stock, Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of(order), Optional.empty(), Optional.empty(), Optional.empty(),
                false, false, false, 64, 4, Optional.empty(), Optional.empty());
        var next = CultivationWorkReview.review(state, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), input).orElseThrow().next().orElseThrow();
        assertEquals(CultivationJob.Phase.TO_STORE, next.phase());
        assertEquals(Optional.of(order), next.delivery());
        assertEquals(cargo.lotQuantities(), stock.resources().accounts().get(job.cargoAccount()).lotQuantities());
    }

    @Test void interruptedNextCellDepositsPartialHarvestBeforeReturningItsTool() {
        var f = fixture(); var prior = f.job().work().orElseThrow(); var cycle = f.fields().fields().cycle(f.job().site()).worked(prior.target().cellId(), ResourceFieldCycle.WorkOutcome.HARVESTED);
        var next = new CultivationJob.CellWork(UUID.randomUUID(), cycle.target(prior.target().cellId()), prior.cell(), cycle.cell(prior.target().cellId()), ResourceFieldCycle.WorkOutcome.PLANTED,
                WorkProgress.pending(1, 2), Optional.empty(), Optional.empty());
        var job = f.job().transition(CultivationJob.Phase.TO_CELL, Optional.empty(), Optional.of(next), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        var fields = f.fields().fields().replace(f.fields().fields().site(job.site()), cycle); var surface = f.fields().surfaces().get(job.site()).changed(cycle, next.target().cellId(), false);
        var state = new CultivationOwnerState(f.fields().owner(), 2, f.fields().landRevision(), fields, f.fields().grants(), Optional.empty(), 0, 1, Map.of(job.actor(), job), Map.of(job.site(), surface), 0, f.fields().produced(),
            f.fields().harvests());
        var stock = f.stock().apply(f.completion().output().orElseThrow()); var access = f.job().stock().orElseThrow().access();
        stock = stock.apply(new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access));
        var authority = new ResidentAuthorityState(job.admission().target(), Optional.empty(), Map.of(state.owner(), job.admission().operation().sequence()),
                Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)), job.admission().successor().generation(), Optional.of(f.resources().grant()), List.of(), Optional.empty(), Optional.of(job.admission()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))));
        var tool = f.resources().tool().apply(f.completion().tool().orElseThrow()); var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, tool, stock, Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), false,
                        false, true, 64, 3, Optional.empty(), Optional.empty());
        var cleared = CultivationWorkReview.review(state, rules, input).orElseThrow().apply(state); var retained = cleared.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.SELECT_CELL, retained.phase()); assertEquals(1, stock.resources().accounts().get(job.cargoAccount()).lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
        var cargo = stock.resources().accounts().get(job.cargoAccount()); var destination = new ResourceCustody.Container(job.toolReturn().endpoint().containerId());
        var order = new ActorContainerItemOrder(job.id(), job.actor(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination), destination, Optional.empty(), "minecraft:wheat", cargo.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(destination.containerId()), job.toolReturn().endpoint().station(), cargo.actorPresentation().orElseThrow(), 1, 1);
        var waitingRecipient = new CultivationWorkReview.Input(job.actor(), Optional.of(retained), authority, f.resources().body(), economy, tool, stock, Optional.empty(), input.coldActor(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, true, 64, 4, Optional.empty(), Optional.empty());
        cleared = CultivationWorkReview.review(cleared, rules, waitingRecipient).orElseThrow().apply(cleared);
        cleared = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(cleared));
        retained = cleared.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.SELECT_STORE, retained.phase());
        var changedDemand = new CultivationWorkReview.Input(job.actor(), Optional.of(retained), authority, f.resources().body(), economy, tool, stock, Optional.empty(), input.coldActor(),
                Optional.empty(), Optional.of(next.target()), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 4, Optional.empty(), Optional.empty());
        assertTrue(CultivationWorkReview.review(cleared, rules, changedDemand).isEmpty(), "new work advice cannot revoke an already chosen harvest dispatch while its receiver is pending");
        var delivery = new CultivationWorkReview.Input(job.actor(), Optional.of(retained), authority, f.resources().body(), economy, tool, stock, Optional.empty(), input.coldActor(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(order), Optional.empty(), Optional.empty(), Optional.empty(), false, false, true, 64, 4, Optional.empty(), Optional.empty());
        var departing = CultivationWorkReview.review(cleared, rules, delivery).orElseThrow().apply(cleared);
        assertEquals(CultivationJob.Phase.TO_STORE, departing.jobs().get(job.actor()).phase());
        assertEquals(order, departing.jobs().get(job.actor()).delivery().orElseThrow()); assertEquals(Optional.of(f.resources().claim()), tool.reservation());
        var withdrawn = SettlementEconomyState.fresh(economy.owner(), ResidentWorkPermissions.none());
        var yield = new CultivationWorkReview.Input(job.actor(), Optional.of(retained), authority, f.resources().body(), withdrawn, tool, stock, Optional.empty(), input.coldActor(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(order), Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 4, Optional.empty(), Optional.empty());
        var yielding = CultivationWorkReview.review(cleared, rules, yield).orElseThrow().apply(cleared).jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.TO_STORE, yielding.phase(), "an ordinary-work offer withdrawal must deliver even a partial pocket before returning tools");
        assertEquals(order, yielding.delivery().orElseThrow());
        var travelling = departing.jobs().get(job.actor());
        var pendingRoute = new CultivationWorkReview.Input(job.actor(), Optional.of(travelling), authority, f.resources().body(), withdrawn, tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, true, true, 64, 5, Optional.empty(), Optional.empty());
        assertTrue(CultivationWorkReview.review(departing, rules, pendingRoute).isEmpty(), "pending movement retains the same delivery");
        var refusedRoute = new CultivationWorkReview.Input(job.actor(), Optional.of(travelling), authority, f.resources().body(), withdrawn, tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), true, true, true, 64, 5, Optional.empty(), Optional.empty());
        var retry = CultivationWorkReview.review(departing, rules, refusedRoute).orElseThrow().apply(departing);
        var reselecting = retry.jobs().get(job.actor());
        assertEquals(CultivationJob.Phase.SELECT_STORE, reselecting.phase());
        assertTrue(reselecting.delivery().isEmpty());
        assertEquals(travelling.cargoAccount(), reselecting.cargoAccount());
        assertEquals(Optional.of(f.resources().claim()), tool.reservation());
        assertEquals(cargo, stock.resources().accounts().get(reselecting.cargoAccount()), "route refusal cannot lose or duplicate the harvest");
        assertTrue(CultivationWorkReview.review(retry, rules, refusedRoute).isEmpty(), "a late refusal cannot reset the successor");
    }
    @Test void unusedSourceToolReturnClearsTheSuspendedFarmersRequestWithoutDepositingHisHoe() {
        var f = fixture(); var grant = f.resources().grant(); var tool = f.resources().tool(); var controller = grant.controller();
        var source = ResourceStockSource.fresh(f.stock().owner(), f.resources().claim().source().containerId());
        var publisher = new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, controller.subject());
        source = source.begin(new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, 1), List.of(), ContainerExactImage.empty(source.owner(), source.container()));
        source = source.loaded(source.loading().orElseThrow());
        var endpoint = f.resources().claim().source();
        var visit = new EquipmentVisit(ActorContainerItemOrder.Direction.PLACE, new EquipmentServiceRequest(
                new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.FIELD_HARVEST, f.job().id(), f.job().actor(), endpoint.containerId()), 1),
                new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO));
        var request = new ExactEquipmentChange.SourceTransfer(tool.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_TRANSFER, 3),
                f.resources().claim().operation(), tool.revision(), tool.item(), grant, new ResourceStockColdChange.Actor(f.resources().body(), f.resources().vacancy()),
                visit, endpoint, f.job().toolReturn().slot(), f.resources().sourceCustody(), source);
        var job = f.job().transition(CultivationJob.Phase.RETURN_TOOL, Optional.of(request), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 1);
        var state = new CultivationOwnerState(controller, f.fields().revision(), f.fields().landRevision(), f.fields().fields(), f.fields().grants(), f.fields().pending(),
                f.fields().nextReviewTick(), f.fields().workSequence(), Map.of(job.actor(), job), f.fields().surfaces(), f.fields().plantTick(), f.fields().produced(), f.fields().harvests());
        var unused = tool.apply(request).apply(new ExactEquipmentChange.Unattempted(request, f.resources().body().body().owner()));
        var household = new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, controller.subject());
        var authority = ResidentAuthorityState.vacant(grant.request().target(), Map.of(controller, Set.of(ActorActivityKind.FIELD_HARVEST), household, Set.of(ActorActivityKind.MEAL)))
                .opened(grant.request()).completed();
        var meal = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(household, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), authority.generation(),
                Optional.of(grant.execution()), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:interrupt"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        authority = authority.opened(meal);
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, controller.subject()), ResidentWorkPermissions.none());
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy, unused, f.stock(), Optional.empty(),
                Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, true, 64, 2, Optional.empty(), Optional.empty());
        var next = CultivationWorkReview.review(state, FrontierRulesets.installed("frontier-v3-clinical-care-r35"), input).orElseThrow().apply(state).jobs().get(job.actor());
        assertTrue(next.toolRequest().isEmpty(), "the field checkpoint must not wait for a request whose native attempt never began");
        assertEquals(CultivationJob.Phase.TO_RETURN_TOOL, next.phase());
        assertEquals(tool.item(), unused.item(), "the retained job will return its held hoe after the interruption, without inventing a deposit");
    }
    @Test void suspendedFarmerCannotPrepareAnotherDomainsToolOrWorkAction() {
        var f = fixture(); var field = f.resources().grant(); var controller = field.controller();
        var owner = new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, controller.subject());
        var meal = new ResidentAuthorityChange.Acquire(field.request().target(), new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), field.execution().generation(), Optional.of(field.execution()),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:one"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        var before = new ResidentAuthorityState(field.request().target(), Optional.empty(), Map.of(controller, field.request().operation().sequence(), owner, 0L),
                Map.of(controller, Set.of(ActorActivityKind.FIELD_HARVEST), owner, Set.of(ActorActivityKind.MEAL)), field.execution().generation(), Optional.of(field), List.of(), Optional.empty(), Optional.of(field.request()));
        assertEquals(Optional.of(field), f.job().activeGrant(before));
        var yielding = new ResidentAuthorityState(before.owner(), before.death(), before.acceptedSequences(), before.permittedActivities(), before.generation(), before.current(), before.continuations(),
                Optional.of(ResidentAuthorityState.Pending.opened(meal)), before.lastCompleted());
        assertTrue(f.job().activeGrant(yielding).isEmpty(), "a pending handoff already forbids new native/COLD preparations");
        var eating = new ResidentAuthorityState(before.owner(), before.death(), Map.of(controller, 1L, owner, 1L), before.permittedActivities(), meal.successor().generation(),
                Optional.of(new ResidentAuthorityState.Grant(meal, meal.successor())), List.of(field), Optional.empty(), Optional.of(meal));
        assertTrue(f.job().activeGrant(eating).isEmpty(), "a retained field job cannot borrow the meal grant which currently controls its actor");
    }
    @Test @Timeout(35) @EnabledIfEnvironmentVariable(named = "PM_OWNER_JOURNAL_TEST_CONFIG", matches = ".+")
    void consumerRepliesDoNotReleaseTheFieldBeforeBothDirectoryPublications(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
        var f = fixture(); var tools = new AtomicReference<>(f.resources().tool()); var stock = new AtomicReference<>(f.stock());
        var incarnation=UUID.randomUUID();
        var scope=new ActivityTrace.Scope(incarnation,f.fields().owner().world(),f.fields().owner().subject());
        var recording=directory.resolve("field.jfr");
        var trace=ActivityTrace.start(scope,recording,Duration.ofMinutes(1),1024*1024,Map.of("fixture",true));
        var toolReceived = new ArrayBlockingQueue<ExactEquipmentState>(1); var stockReceived = new ArrayBlockingQueue<ResourceStockState>(1);
        var publications = new LinkedBlockingQueue<PersistentCultivation.Projection>(); var address = new CompletableFuture<ActorRef<PersistentCultivation.Command>>();
        var config = ConfigFactory.parseFile(Path.of(System.getenv("PM_OWNER_JOURNAL_TEST_CONFIG")).toFile())
                .withFallback(PersistentOwnerRuntimeConfig.defaults(getClass().getClassLoader())).resolve();
        var behavior = Behaviors.<String>setup(context -> {
            var item = context.spawnAnonymous(Behaviors.<PersistentExactEquipment.Command>receiveMessage(command -> {
                if (command instanceof PersistentExactEquipment.Change changed) {
                    var next = tools.updateAndGet(value -> value.apply(changed.request())); toolReceived.offer(next);
                    changed.replyTo().tell(new PersistentExactEquipment.Receipt(PersistentExactEquipment.Status.CURRENT, next));
                }
                return Behaviors.same();
            }));
            var resources = context.spawnAnonymous(Behaviors.<PersistentResourceStock.Command>receiveMessage(command -> {
                if (command instanceof PersistentResourceStock.Change changed) {
                    var next = stock.updateAndGet(value -> value.apply(changed.request()));
                    if (changed.request() instanceof ResourceExtractionAccrued) stockReceived.offer(next);
                    changed.reply().tell(new PersistentResourceStock.Receipt(PersistentResourceStock.Status.CURRENT, next));
                }
                return Behaviors.same();
            }));
            var land = context.spawnAnonymous(Behaviors.<PersistentLandUse.Command>ignore());
            var sink = context.spawnAnonymous(Behaviors.<PersistentCultivation.Projection>receiveMessage(value -> { publications.add(value); return Behaviors.same(); }));
            var peers = new PersistentCultivation.Peers(Map.of(), Map.of(f.resources().tool().owner().subject(), new PersistentCultivation.ToolPeer(f.resources().tool().owner(), item)), List.of(),
                    List.of(new PersistentExactEquipment.Projection(f.resources().tool().revision(), f.resources().tool())), resources, Optional.of(f.stock()));
            address.complete(context.spawnAnonymous(PersistentCultivation.create(incarnation, f.fields(), land,
                    FrontierBootstrapper.create(f.fields().owner().world(), 140L, FrontierRulesets.installed("frontier-v3-clinical-care-r35")), peers, sink)));
            return Behaviors.ignore();
        });
        var system = ActorSystem.create(behavior, "OwnedFieldContinuation", ActorSystemSetup.create(BootstrapSetup.create().withClassloader(getClass().getClassLoader()).withConfig(config)));
        try {
            var actor = address.get(5, TimeUnit.SECONDS);
            var accepted = AskPattern.<PersistentCultivation.Command, PersistentCultivation.Receipt>ask(actor,
                    reply -> new PersistentCultivation.WorkCompleted(f.job(), f.completion(), 2, reply), Duration.ofSeconds(5), system.scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
            assertTrue(accepted.accepted()); assertNotNull(toolReceived.poll(5, TimeUnit.SECONDS)); assertNotNull(stockReceived.poll(5, TimeUnit.SECONDS));
            var loading = AskPattern.<PersistentCultivation.Command, PersistentCultivation.Receipt>ask(actor,
                    reply -> new PersistentCultivation.BeginSurfaceLoad(f.job().site(), ResourceFieldPhysicalSurface.chunkOf(f.job().work().orElseThrow().cell()), reply), Duration.ofSeconds(5), system.scheduler()).toCompletableFuture();
            actor.tell(new PersistentCultivation.ToolChanged(new PersistentExactEquipment.Projection(tools.get().revision(), tools.get())));
            var waiting = AskPattern.<PersistentCultivation.Command, PersistentCultivation.Receipt>ask(actor, PersistentCultivation.Read::new, Duration.ofSeconds(5), system.scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
            assertEquals(CultivationJob.Phase.EFFECT, waiting.state().jobs().get(f.job().actor()).phase(), "even successful asks cannot publish a native body against stale resource indexes");
            var pendingReport=ActivityTraceReport.write(trace.dump(directory.resolve("pending.jfr")));
            assertFalse(pendingReport.getAsJsonObject("confirmedEvents").has("field-effect:HARVESTED:OWNER_APPLIED"), "peer replies are not an applied field consequence");
            assertFalse(loading.isDone(), "chunk exposure must wait for root-adopted COLD consequences, not just successful peer asks");
            var completion = waiting.state().jobs().get(f.job().actor()).work().orElseThrow().completed().orElseThrow();
            assertEquals(completion.tool(), tools.get().lastWork());
            assertTrue(stock.get().accepted(completion.output().orElseThrow()));
            actor.tell(new PersistentCultivation.StockChanged(stock.get()));
            PersistentCultivation.Projection done;
            do { done = publications.poll(5, TimeUnit.SECONDS); assertNotNull(done); } while (done.state().jobs().get(f.job().actor()).phase() != CultivationJob.Phase.ACKNOWLEDGE);
            var frozen = loading.get(5, TimeUnit.SECONDS); var current = frozen.state();
            var column = ResourceFieldPhysicalSurface.chunkOf(f.job().work().orElseThrow().cell()); var surface = current.surfaces().get(f.job().site());
            assertFalse(surface.cold()); assertTrue(surface.loading().contains(column));
            var condition = ResourceFieldPhysicalSurface.Condition.of(current.fields().cycle(f.job().site()).cell(f.job().work().orElseThrow().target().cellId()));
            var exposed = AskPattern.<PersistentCultivation.Command, PersistentCultivation.Receipt>ask(actor, reply -> new PersistentCultivation.SurfacePresented(
                    new CultivationOwnerState.SurfacePresented(f.job().site(), surface, column, Map.of(f.job().work().orElseThrow().target().cellId(), condition), Set.of()), reply), Duration.ofSeconds(5),
                            system.scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
            assertTrue(exposed.accepted()); assertTrue(exposed.state().surfaces().get(f.job().site()).pending().isEmpty());
            assertEquals(1, stock.get().resources().totalQuantity(f.fields().owner().subject(), "minecraft:wheat"));
            assertEquals(f.completion().tool().orElseThrow().use().after(), tools.get().item());
        } finally { system.terminate(); system.getWhenTerminated().toCompletableFuture().get(10, TimeUnit.SECONDS); trace.finish(); }
        var report=ActivityTraceReport.write(recording);
        assertTrue(report.get("completeCapture").getAsBoolean());
        assertEquals(1,report.getAsJsonObject("confirmedEvents").get("field-effect:HARVESTED:OWNER_APPLIED").getAsInt());
    }
}
