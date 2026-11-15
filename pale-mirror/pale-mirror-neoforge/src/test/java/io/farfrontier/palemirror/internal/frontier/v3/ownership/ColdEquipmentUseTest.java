package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import org.apache.pekko.actor.BootstrapSetup;
import org.apache.pekko.actor.setup.ActorSystemSetup;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Real owner continuations plus focused capacity/recovery boundaries; no native game claim. */
class ColdEquipmentUseTest {
    private record Fixture(WorldRegistration world, ExactEquipmentOwnerRecord.Initialized item, ResourceStockGenesis stock,
            ResidentAuthorityState.Grant grant, ActorBodyOwnerState body, ActorColdTravel.Vacancy vacancy, ExactEquipmentChange.Reserve reservation) { }
    private static Fixture fixture() {
        var world = ExactEquipmentOwnerRecoveryTest.registration(); var old = ExactEquipmentOwnerRecoveryTest.fixture(world, "cold-tool").declaration().source();
        var source = new ExactEquipmentGenesis(new ExactItemStack(old.item().id(), old.item().economicOwnerId(), "minecraft:stone_hoe", 1,
                old.item().custody(), new ItemCondition(131, 0)), old.container(), old.surface(), old.warehouse().orElseThrow().custody());
        var controller = new CanonicalOwnerId(world.owner().world(), CanonicalOwnerId.Kind.CULTIVATION, source.item().economicOwnerId());
        var actor = new SubjectId("resident:farmer"); var task = new SubjectId("field-work:one");
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, task, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor()); var initial = source.initial(controller.world());
        var bodyOwner = new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var body = new ActorBodyOwnerState(new ActorBodyState(bodyOwner, ActorLocation.standingOn(source.serviceStation(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty()), Optional.empty());
        var vacancy = new ActorColdTravel.Vacancy(bodyOwner, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var stock = new ResourceStockGenesis(source.item().economicOwnerId(), FungibleResourceLedger.empty(),
                List.of(new ResourceStockGenesis.Source(source.container(), source.surface(), source.custody())));
        return new Fixture(world, new ExactEquipmentOwnerRecord.Initialized(world, source, initial), stock, grant, body, vacancy,
                OwnedFieldEquipmentVisit.reserve(initial, grant, source.container().storage().orElseThrow().endpoint(), 2));
    }
    private static ColdEquipmentUse.Prepared request(Fixture f, ExactEquipmentState item, ResourceStockState stock, ActorContainerItemOrder.Direction direction, long sequence) {
        var source = stock.sources().containers().get(f.item().source().container().id()); int slot = ((InventoryCustody.ContainerSlot) f.item().initial().item().custody()).slot();
        var exact = new ContainerExactImage(stock.owner(), source.container(), direction == ActorContainerItemOrder.Direction.TAKE
                ? Map.of(slot, new ContainerExactImage.Entry(item.owner(), item.item())) : Map.of());
        var publisher = new CanonicalOwnerId(stock.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, stock.owner().subject());
        var capacity = new ColdContainerCapacity(publisher, source, f.item().source().container().compartmentLayout(), exact.slots().keySet());
        return OwnedFieldEquipmentVisit.coldTransfer(item, f.grant(), f.reservation().operation(), new OwnedWorkEffect.ColdResult(f.body(), f.vacancy()), source, exact, capacity,
                f.reservation().source(), slot, direction, sequence);
    }
    private static ExactEquipmentState persist(ExactEquipmentState state, ExactEquipmentChange event) {
        return ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(state.apply(ExactEquipmentCodec.event(ExactEquipmentCodec.event(event)))));
    }
    @Test void sourceFreezeAndRepeatedRepliesCannotDuplicatePickupOrLoseReturnAcrossCodecRecovery() {
        var f = fixture(); var item = persist(f.item().initial(), f.reservation()); var stock = f.stock().initial(f.world().owner().world());
        try (var rules = new ExactEquipmentRules(1)) {
            for (var direction : List.of(ActorContainerItemOrder.Direction.TAKE, ActorContainerItemOrder.Direction.PLACE)) {
                var visit = new CultivationJob(f.grant().request(), new SubjectId("site:field"), direction == ActorContainerItemOrder.Direction.TAKE ? CultivationJob.Phase.TAKE_TOOL : CultivationJob.Phase.RETURN_TOOL,
                        f.reservation(), new CultivationJob.ToolReturn(f.reservation().source(), (InventoryCustody.ContainerSlot) f.item().initial().item().custody()), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        f.body().body().location().supportingSurface(), Optional.empty(), 1);
                assertTrue(OwnedFieldEquipmentVisit.requiresTransfer(visit, item));
                var request = request(f, item, stock, direction, direction == ActorContainerItemOrder.Direction.TAKE ? 3 : 4);
                assertTrue(rules.admits(item, request)); item = persist(item, request); assertTrue(item.nativePending());
                var held = new ResourceStockSourceChange.ColdHeld(request.source().source(), request.source().operation(), request.source());
                stock = stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(held))); stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock));
                assertSame(stock, stock.apply(held)); var source = stock.sources().containers().get(request.source().source().container());
                var lease = source.coldLease().orElseThrow(); var frozenStock = stock;
                var publisher = new CanonicalOwnerId(stock.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, stock.owner().subject());
                assertThrows(IllegalArgumentException.class, () -> frozenStock.apply(new ResourceStockSourceChange.BeginLoad(source,
                        new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, frozenStock.revision() + 1), request.source().exact())));
                item = persist(item, new ColdEquipmentUse.Applied(request, lease)); assertEquals(request.successor(), item.item());
                assertTrue(item.nativePending(), "the body remains pinned until the source lease is actually released");
                assertFalse(ColdEquipmentUse.issuedBeforeFirstBody(item, f.grant().execution().actorId()), "a provisional source lease cannot authorize first-body equipment");
                assertFalse(OwnedFieldEquipmentVisit.requiresTransfer(visit, item));
                stock = stock.apply(new ResourceStockSourceChange.ColdReleased(source,
                        new OwnerOperationId(item.owner(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, request.source().operation().sequence()), lease));
                item = persist(item, new ColdEquipmentUse.Closed(request, true)); assertFalse(item.nativePending());
                assertFalse(OwnedFieldEquipmentVisit.requiresTransfer(visit, item), "completed pickup/return advances the job; it cannot prepare the same visit again");
                assertEquals(direction == ActorContainerItemOrder.Direction.TAKE, ColdEquipmentUse.issuedBeforeFirstBody(item, f.grant().execution().actorId()));
                assertSame(item, item.apply(request)); assertEquals(1, item.item().count());
            }
        }
        assertEquals(f.item().initial().item(), item.item()); assertEquals(2, stock.sources().containers().values().iterator().next().leaseSequence());
    }
    @Test void fullColdWarehouseRefusesToolReturnWithoutChangingItsActorCustody() {
        var f = fixture(); var item = persist(f.item().initial(), f.reservation()); var stock = f.stock().initial(f.world().owner().world());
        var take = request(f, item, stock, ActorContainerItemOrder.Direction.TAKE, 3); item = persist(item, take);
        stock = stock.apply(new ResourceStockSourceChange.ColdHeld(take.source().source(), take.source().operation(), take.source()));
        var held = stock.sources().containers().get(take.source().source().container()); var lease = held.coldLease().orElseThrow();
        item = persist(item, new ColdEquipmentUse.Applied(take, lease)); item = persist(item, new ColdEquipmentUse.Closed(take, true));
        var lot = new SubjectId("lot:full-grain"); var account = new CustodyAccount(new SubjectId("account:full-grain"), new ResourceCustody.Container(held.container()), Map.of(lot, 27 * 64), Map.of());
        var full = new ResourceStockGenesis(f.stock().settlement(), new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, f.stock().settlement(), "minecraft:wheat", 27 * 64, "fixture:stock", List.of())),
                Map.of(), Map.of(account.id(), account), Map.of()), f.stock().sources()).initial(f.world().owner().world());
        var returning = request(f, item, full, ActorContainerItemOrder.Direction.PLACE, 4);
        assertThrows(IllegalArgumentException.class, () -> full.apply(new ResourceStockSourceChange.ColdHeld(returning.source().source(), returning.source().operation(), returning.source())));
        assertEquals(new InventoryCustody.Actor(f.grant().execution().actorId()), item.item().custody());
    }
    private record Lookup(ActorRef<Peers> reply) { }
    private record Peers(ActorRef<PersistentExactEquipment.Command> item, ActorRef<PersistentResourceStock.Command> stock) { }
    private static ActorSystem<Lookup> start(Fixture f, ExactEquipmentRules items, ResourceStockRules stockRules, BlockingQueue<PersistentExactEquipment.Publication> publications, boolean recover) {
        var config = ConfigFactory.parseFile(Path.of(System.getenv("PM_OWNER_JOURNAL_TEST_CONFIG")).toFile())
                .withFallback(PersistentOwnerRuntimeConfig.defaults(ColdEquipmentUseTest.class.getClassLoader())).resolve();
        var policy = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var behavior = Behaviors.<Lookup>setup(context -> {
            var itemSink = context.spawnAnonymous(Behaviors.<PersistentExactEquipment.Publication>receiveMessage(value -> { publications.add(value); return Behaviors.same(); }));
            var stockSink = context.spawnAnonymous(Behaviors.<PersistentResourceStock.Projection>ignore());
            var stock = context.spawnAnonymous(PersistentResourceStock.create(f.world().incarnation(), f.stock(), f.world().owner().world(), stockRules, policy.production(), policy.workCatalog(), stockSink));
            var item = context.spawnAnonymous(recover ? PersistentExactEquipment.recover(PersistentExactEquipment.address(f.world(), f.item().initial().owner()), items, itemSink)
                    : PersistentExactEquipment.create(f.item(), items, itemSink));
            item.tell(new PersistentExactEquipment.BindColdSource(f.stock().initial(f.world().owner().world()).owner(), stock));
            return Behaviors.receiveMessage(lookup -> { lookup.reply().tell(new Peers(item, stock)); return Behaviors.same(); });
        });
        return ActorSystem.create(behavior, "ColdEquipmentSourceContract", ActorSystemSetup.create(BootstrapSetup.create().withClassloader(ColdEquipmentUseTest.class.getClassLoader()).withConfig(config)));
    }
    private static PersistentExactEquipment.Receipt item(ActorSystem<?> system, Peers peers, java.util.function.Function<ActorRef<PersistentExactEquipment.Receipt>, PersistentExactEquipment.Command> command) throws Exception {
        return AskPattern.<PersistentExactEquipment.Command, PersistentExactEquipment.Receipt>ask(peers.item(), command::apply, Duration.ofSeconds(5), system.scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
    }
    private static PersistentResourceStock.Receipt stock(ActorSystem<?> system, Peers peers, java.util.function.Function<ActorRef<PersistentResourceStock.Receipt>, PersistentResourceStock.Command> command) throws Exception {
        return AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(peers.stock(), command::apply, Duration.ofSeconds(5), system.scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
    }
    private static PersistentExactEquipment.ColdProjection publication(BlockingQueue<PersistentExactEquipment.Publication> queue) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < until) { var value = queue.poll(1, TimeUnit.SECONDS); if (value instanceof PersistentExactEquipment.ColdProjection cold) return cold; }
        throw new AssertionError("COLD item did not publish its applied custody for adoption");
    }
    private static void stop(ActorSystem<?> system) throws Exception { system.terminate(); system.getWhenTerminated().toCompletableFuture().get(10, TimeUnit.SECONDS); }
    @Test @Timeout(60) @EnabledIfEnvironmentVariable(named="PM_OWNER_JOURNAL_TEST_CONFIG", matches=".+")
    void realActorsRecoverAHeldLeaseAndFinishBeforeAnyMinecraftTickOrSourceLoad() throws Exception {
        var f = fixture(); var queue = new LinkedBlockingQueue<PersistentExactEquipment.Publication>();
        try (var items = new ExactEquipmentRules(1); var stocks = new ResourceStockRules(1)) {
            var system = start(f, items, stocks, queue, false); ColdEquipmentUse.Prepared request;
            try {
                var peers = AskPattern.<Lookup, Peers>ask(system, Lookup::new, Duration.ofSeconds(5), system.scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
                var reserved = item(system, peers, reply -> new PersistentExactEquipment.Change(f.reservation(), reply)); assertEquals(PersistentExactEquipment.Status.COMPLETED, reserved.status());
                request = request(f, reserved.state(), stock(system, peers, PersistentResourceStock.Read::new).state(), ActorContainerItemOrder.Direction.TAKE, 3);
                var active = request; assertEquals(PersistentExactEquipment.Status.PENDING, item(system, peers, reply -> new PersistentExactEquipment.Change(active, reply)).status());
                var pending = publication(queue); assertTrue(pending.current().state().coldUse().pending().isPresent());
                var frozen = stock(system, peers, PersistentResourceStock.Read::new).state().sources().containers().get(request.source().source().container());
                var physical = new CanonicalOwnerId(f.world().owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, f.stock().settlement());
                assertEquals(PersistentResourceStock.Status.REFUSED, stock(system, peers, reply -> new PersistentResourceStock.BeginSourceLoad(frozen, physical, active.source().exact(), reply)).status());
            } finally { stop(system); }
            queue.clear(); system = start(f, items, stocks, queue, true);
            try {
                var peers = AskPattern.<Lookup, Peers>ask(system, Lookup::new, Duration.ofSeconds(5), system.scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
                var resumed = publication(queue); assertEquals(request, resumed.request());
                resumed.acknowledgement().tell(new PersistentExactEquipment.ColdProjectionAdopted(request, resumed.current().sequence()));
                long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10); boolean completed = false;
                while (System.nanoTime() < until) {
                    var value = queue.poll(1, TimeUnit.SECONDS);
                    if (value instanceof PersistentExactEquipment.Projection projection && projection.state().coldUse().last().filter(done -> done.request().equals(request) && done.applied()).isPresent()) { completed = true; break; }
                }
                assertTrue(completed, "source retirement must complete by actor messages while the source loader is waiting");
                var duplicate = item(system, peers, reply -> new PersistentExactEquipment.Change(request, reply));
                assertEquals(PersistentExactEquipment.Status.COMPLETED, duplicate.status()); assertEquals(request.successor(), duplicate.state().item());
                assertTrue(stock(system, peers, PersistentResourceStock.Read::new).state().sources().containers().get(request.source().source().container()).permitsCold());
            } finally { stop(system); }
        }
    }
}
