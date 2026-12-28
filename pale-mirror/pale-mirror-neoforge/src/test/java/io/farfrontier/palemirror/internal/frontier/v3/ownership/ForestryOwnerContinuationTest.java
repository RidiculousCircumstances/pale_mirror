package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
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

/** Component counterexamples for retained forestry work. The held axe and paid
 * labour are isolated initial state, never evidence of native logging. */
class ForestryOwnerContinuationTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
    private record Fixture(ForestryOwnerState state, ForestryJob job, ForestryJob.Completion completion, ExactEquipmentState tool, ResourceStockState stock) { }
    private static final FrontierRuleset CLEARING = FrontierRulesets.withFoliageClearing(RULES, "frontier-v3-clearing-fixture");
    private static final BlockExtraction.Block LEAF = new BlockExtraction.Block("minecraft:oak_leaves", Map.of("distance", "1", "persistent", "false", "waterlogged", "false"));
    private static Fixture fixture() { return fixture(false); }
    private static Fixture fixture(boolean clearing) {
        var rules = clearing ? CLEARING : RULES;
        var registration = ExactEquipmentOwnerRecoveryTest.registration(); var seed = ExactEquipmentOwnerRecoveryTest.fixture(registration, "forestry").declaration().source();
        var home = seed.item().economicOwnerId(); var world = registration.owner().world(); var worker = new SubjectId("resident:forestry");
        var controller = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.FORESTRY, home); var id = new SubjectId("forest-work:fixture-1");
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, worker),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FORESTRY, id, ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
        var stored = new ExactItemStack(new SubjectId("item:forestry-axe"), home, "minecraft:iron_axe", 1, seed.item().custody(), new ItemCondition(250, 0));
        var initial = ExactEquipmentState.fresh(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, stored.id()), stored, Map.of(controller, Set.of(ActorActivityKind.FORESTRY)));
        var claim = new ExactEquipmentChange.Reserve(initial.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 2), 0, stored, acquire, seed.container().storage().orElseThrow().endpoint());
        var held = initial.apply(claim);
        var tool = new ExactEquipmentState(held.owner(), stored.withCustody(new InventoryCustody.Actor(worker)), held.revision(), held.permittedUses(), held.acceptedSequences(), held.reservation(), held.lastAccepted(),
                held.transfer(), held.lastSettled(), held.meleeUse(), held.death(), held.rangedUse(), held.groundPickup(), held.playerToss(), held.groundLoss(), held.containerMove(), held.actorDrop(), held.coldUse(), held.lastWork());
        var stock = OwnedStockFixtures.fresh(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home), FungibleResourceLedger.empty(), Map.of(controller, Set.of(ActorActivityKind.FORESTRY)));
        var loan = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.RESOURCE_BORROW, 1), controller, grant); stock = stock.apply(loan);
        var station = seed.serviceStation(); var origin = station.support().offset(1, 1, 0); var log = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y"));
        var descriptor = new TreeDescriptor(new TreeId(UUID.randomUUID()), 1, "minecraft:oak", "minecraft:oak", origin,
                TreeBlocks.capture(origin, Map.of(origin, log, origin.offset(0, 1, 0), log, origin.offset(0, 2, 0), log)));
        var tree = ForestTree.initial(descriptor); var operation = new SiteUseState.Operation(SiteUseState.Kind.FORESTRY, new SubjectId("area:forestry"));
        var area = new SiteUseState.Area(operation.id(), operation.kind(), new BlockVolume(origin, origin.offset(0, 2, 0)), Set.of(home));
        var surface = ForestrySurface.capture(tree, Optional.empty(), Map.of(0, log, 1, log, 2, log), Set.of()).surface();
        var source = new ForestryOwnerState.Source(tree, operation, area, new SiteUseState.Grant(area.id(), area.kind(), home, 1), Optional.of(surface));
        var bodyOwner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, worker);
        var body = new ActorBodyOwnerState(new ActorBodyState(bodyOwner, ActorLocation.standingOn(station, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var cold = new OwnedWorkEffect.ColdResult(body, new ActorBodyTravel.Vacancy(bodyOwner, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var felling = clearing ? TreeFelling.prepareClearing(tree, grant.execution(), station, id.value(), rules.forestry(), Map.of(origin.offset(0, 3, 0), LEAF))
                : TreeFelling.prepareKnown(tree, grant.execution(), station, id.value(), rules.forestry());
        var work = new ForestryJob.Work(felling, 0,
                WorkProgress.pending(1, 0).resume(0, 1000, 2).pause(1), Optional.empty(), Optional.empty());
        var job = new ForestryJob(acquire, ForestryJob.Phase.WORK, claim, claim.source(), (InventoryCustody.ContainerSlot) stored.custody(), Optional.empty(), Optional.of(work),
                Optional.of(loan), Optional.empty(), station, Optional.empty(), 1, 1);
        var state = new ForestryOwnerState(controller, 1, Map.of(descriptor.id(), source), Optional.empty(), 0, 1, Map.of(worker, job));
        var prepared = OwnedForestryWork.cold(rules, state, job, grant, tool, stock, cold).orElseThrow();
        job = job.transition(ForestryJob.Phase.EFFECT, Optional.empty(), Optional.of(work.prepare(prepared)), job.stock(), Optional.empty(), Optional.empty(), 1);
        state = new ForestryOwnerState(state.owner(), 2, state.sources(), state.pending(), 0, 1, Map.of(worker, job));
        return new Fixture(state, job, OwnedForestryWork.completion(job, prepared, tool, stock, Optional.empty()), tool, stock);
    }
    @Test void clearedFoliageCarriesNothingLeavesEveryLogAndSurvivesASave() {
        var f = fixture(true); var source = f.state().sources().values().iterator().next(); var leaf = f.job().work().orElseThrow().felling().batch().contact();
        assertTrue(f.completion().output().isEmpty());
        var job = f.job().transition(ForestryJob.Phase.EFFECT, Optional.empty(), Optional.of(f.job().work().orElseThrow().finish(f.completion())), f.job().stock(), Optional.empty(), Optional.empty(), 2);
        var state = new ForestryOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.state());
        assertEquals(state, ForestryOwnerCodec.snapshot(ForestryOwnerCodec.snapshot(state)));
        var change = new ForestryOwnerState.ChildApplied(job, 2); var next = ForestryOwnerCodec.event(ForestryOwnerCodec.event(change)).apply(state);
        var tree = next.sources().get(source.tree().declaration().id()).tree();
        assertEquals(3, tree.remaining()); assertTrue(tree.extractionOperations().isEmpty(), "foliage earns no timber credit");
        assertEquals(LEAF, tree.cleared().get(leaf).before());
        assertEquals(next, ForestryOwnerCodec.snapshot(ForestryOwnerCodec.snapshot(next)));
        assertThrows(IllegalArgumentException.class, () -> change.apply(next));
        assertTrue(next.sources().get(tree.declaration().id()).surface().orElseThrow().permitsCold(tree), "the opened trunk can be felled next");
    }
    @Test void changedSourceDuplicateChildAndForeignJobCannotCreateTimberOrRestoreThePrefix() {
        var f = fixture(); var source = f.state().sources().values().iterator().next(); var execution = f.job().work().orElseThrow().execution().orElseThrow();
        int log = source.tree().declaration().logs().indexOf(source.tree().declaration().origin(), execution.extraction().target());
        assertThrows(IllegalArgumentException.class, () -> new ForestryOwnerState.LogObserved(source, log, ForestrySurface.AIR).apply(f.state()));
        assertThrows(IllegalArgumentException.class, () -> new ForestryOwnerState.SourceCaptured(source, surfaceImage(source), Set.of()).apply(f.state()));
        var job = f.job().transition(ForestryJob.Phase.EFFECT, Optional.empty(), Optional.of(f.job().work().orElseThrow().finish(f.completion())), f.job().stock(), Optional.empty(), Optional.empty(), 2);
        var state = new ForestryOwnerState.JobChanged(job.actor(), Optional.of(f.job()), Optional.of(job)).apply(f.state());
        state = ForestryOwnerCodec.snapshot(ForestryOwnerCodec.snapshot(state));
        var change = new ForestryOwnerState.ChildApplied(job, 2); var next = ForestryOwnerCodec.event(ForestryOwnerCodec.event(change)).apply(state);
        assertEquals(2, next.sources().get(source.tree().declaration().id()).tree().remaining());
        assertThrows(IllegalArgumentException.class, () -> change.apply(next));
        assertEquals(0, f.stock().resources().totalQuantity(state.owner().subject(), "minecraft:oak_log"), "source state does not issue resources");
        var previous = ForestryOwnerCodec.snapshot(state); previous[0] = 1;
        assertThrows(RuntimeException.class, () -> ForestryOwnerCodec.snapshot(previous));
        try (var items = new ExactEquipmentRules(1); var stock = new ResourceStockRules(1)) {
            assertTrue(items.admits(f.tool(), f.completion().tool())); assertTrue(stock.admits(f.stock(), f.completion().output().orElseThrow()));
        }
    }
    @Test void changedSavedTreeCannotCrashColdPreparationOrCreateAnotherEffect() {
        var f=fixture();var prior=f.job().work().orElseThrow();
        var work=new ForestryJob.Work(prior.felling(),prior.applied(),prior.progress(),Optional.empty(),Optional.empty());
        var job=f.job().transition(ForestryJob.Phase.WORK,Optional.empty(),Optional.of(work),f.job().stock(),Optional.empty(),Optional.empty(),2);
        var state=new ForestryOwnerState(f.state().owner(),f.state().revision()+1,f.state().sources(),Optional.empty(),0,1,Map.of(job.actor(),job));
        var source=state.sources().values().iterator().next();
        var image=new HashMap<>(surfaceImage(source));image.put(0,ForestrySurface.AIR);
        state=new ForestryOwnerState.SourceCaptured(source,image,Set.of()).apply(state);
        var changed=state.sources().get(source.tree().declaration().id());
        assertTrue(changed.surface().orElseThrow().permitsCold(changed.tree()));
        assertFalse(work.felling().matchesProgress(changed.tree(),work.applied(),RULES.forestry()));
        var cold=prior.execution().orElseThrow().cold().orElseThrow();
        assertTrue(OwnedForestryWork.cold(RULES,state,job,prior.execution().orElseThrow().worker(),f.tool(),f.stock(),cold).isEmpty(),
                "a changed source must reach the ordinary drain review without preparing or crediting a second cut");
        assertEquals(0,f.stock().resources().totalQuantity(state.owner().subject(),"minecraft:oak_log"));
    }
    private static Map<Integer, BlockExtraction.Block> surfaceImage(ForestryOwnerState.Source source) { return source.surface().orElseThrow().saved(); }
    private record Session(ActorSystem<String> system, ActorRef<PersistentForestry.Command> actor,
            LinkedBlockingQueue<PersistentForestry.Projection> publications, BlockingQueue<Boolean> outputs) implements AutoCloseable {
        public void close() throws Exception { system.terminate(); system.getWhenTerminated().toCompletableFuture().get(10, TimeUnit.SECONDS); }
    }
    private Session start(Fixture f, UUID incarnation, AtomicReference<ExactEquipmentState> tool, AtomicReference<ResourceStockState> stock) throws Exception {
        var config = ConfigFactory.parseFile(Path.of(System.getenv("PM_OWNER_JOURNAL_TEST_CONFIG")).toFile()).withFallback(PersistentOwnerRuntimeConfig.defaults(getClass().getClassLoader())).resolve();
        var address = new CompletableFuture<ActorRef<PersistentForestry.Command>>(); var publications = new LinkedBlockingQueue<PersistentForestry.Projection>(); var outputs = new LinkedBlockingQueue<Boolean>();
        var behavior = Behaviors.<String>setup(context -> {
            var item = context.spawnAnonymous(Behaviors.<PersistentExactEquipment.Command>receiveMessage(command -> {
                if (command instanceof PersistentExactEquipment.Change changed) {
                    var next = tool.updateAndGet(value -> value.apply(changed.request())); changed.replyTo().tell(new PersistentExactEquipment.Receipt(PersistentExactEquipment.Status.CURRENT, next));
                }
                return Behaviors.same();
            }));
            var resources = context.spawnAnonymous(Behaviors.<PersistentResourceStock.Command>receiveMessage(command -> {
                if (command instanceof PersistentResourceStock.Change changed) {
                    var next = stock.updateAndGet(value -> value.apply(changed.request()));
                    if (changed.request() instanceof ResourceExtractionAccrued) outputs.add(true);
                    changed.reply().tell(new PersistentResourceStock.Receipt(PersistentResourceStock.Status.CURRENT, next));
                }
                return Behaviors.same();
            }));
            var land = context.spawnAnonymous(Behaviors.<PersistentLandUse.Command>ignore());
            var sink = context.spawnAnonymous(Behaviors.<PersistentForestry.Projection>receiveMessage(value -> { publications.add(value); return Behaviors.same(); }));
            // Deliberately withhold the directory's newer tool/stock publications.
            var peers = new PersistentForestry.Peers(Map.of(), Map.of(f.tool().owner().subject(), new PersistentForestry.ToolPeer(f.tool().owner(), item)), List.of(),
                    List.of(new PersistentExactEquipment.Projection(f.tool().revision(), f.tool())), resources, Optional.of(f.stock()));
            address.complete(context.spawnAnonymous(PersistentForestry.create(incarnation, f.state(), land, RULES, io.farfrontier.palemirror.frontier.v3.model.forestry.HusbandryGround.none(), peers, sink))); return Behaviors.ignore();
        });
        var system = ActorSystem.create(behavior, "OwnedForestContinuation", ActorSystemSetup.create(BootstrapSetup.create().withClassloader(getClass().getClassLoader()).withConfig(config)));
        return new Session(system, address.get(5, TimeUnit.SECONDS), publications, outputs);
    }
    @Test @Timeout(55) @EnabledIfEnvironmentVariable(named = "PM_OWNER_JOURNAL_TEST_CONFIG", matches = ".+")
    void recoveryAndPeerRepliesCannotExposeTheSourceUntilBothResourcePublicationsAreAdopted() throws Exception {
        var f = fixture(); var incarnation = UUID.randomUUID(); var tool = new AtomicReference<>(f.tool()); var stock = new AtomicReference<>(f.stock());
        try (var first = start(f, incarnation, tool, stock)) {
            var completed = AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(first.actor(), reply -> new PersistentForestry.WorkCompleted(f.job(), f.completion(), 2, reply),
                    Duration.ofSeconds(5), first.system().scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
            assertTrue(completed.accepted()); assertNotNull(first.outputs().poll(5, TimeUnit.SECONDS));
            var source = f.state().sources().values().iterator().next(); var column = source.tree().declaration().footprint().iterator().next();
            AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(first.actor(), reply -> new PersistentForestry.BeginLoad(source.tree().reference(), column, reply), Duration.ofSeconds(5), first.system().scheduler());
            var waiting = AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(first.actor(), PersistentForestry.Read::new, Duration.ofSeconds(5), first.system().scheduler())
                    .toCompletableFuture().get(8, TimeUnit.SECONDS);
            assertEquals(ForestryJob.Phase.EFFECT, waiting.state().jobs().get(f.job().actor()).phase());
            assertEquals(3, waiting.state().sources().get(source.tree().declaration().id()).tree().remaining());
        }
        try (var recovered = start(f, incarnation, tool, stock)) {
            assertNotNull(recovered.outputs().poll(5, TimeUnit.SECONDS), "pending delivery resumes from the real journal");
            var source = f.state().sources().values().iterator().next(); var column = source.tree().declaration().footprint().iterator().next();
            var loading = AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(recovered.actor(), reply -> new PersistentForestry.BeginLoad(source.tree().reference(), column, reply),
                    Duration.ofSeconds(5), recovered.system().scheduler()).toCompletableFuture();
            recovered.actor().tell(new PersistentForestry.ToolChanged(new PersistentExactEquipment.Projection(tool.get().revision(), tool.get())));
            var waiting = AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(recovered.actor(), PersistentForestry.Read::new, Duration.ofSeconds(5), recovered.system().scheduler())
                    .toCompletableFuture().get(8, TimeUnit.SECONDS);
            assertEquals(ForestryJob.Phase.EFFECT, waiting.state().jobs().get(f.job().actor()).phase()); assertFalse(loading.isDone());
            recovered.actor().tell(new PersistentForestry.StockChanged(stock.get()));
            var exposed = loading.get(5, TimeUnit.SECONDS);
            assertEquals(2, exposed.state().sources().get(source.tree().declaration().id()).tree().remaining());
            assertEquals(1, stock.get().resources().totalQuantity(f.state().owner().subject(), "minecraft:oak_log"));
            assertEquals(1, tool.get().item().condition().damage(), "recovery cannot charge the same child twice");
        }
    }
}
