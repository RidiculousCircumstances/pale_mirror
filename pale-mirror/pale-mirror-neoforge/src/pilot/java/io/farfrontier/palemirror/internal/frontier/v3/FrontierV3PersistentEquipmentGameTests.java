package io.farfrontier.palemirror.internal.frontier.v3;

import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;

/** Opt-in actual PostgreSQL/native adapter check. Fixture admission and an uncontested storage turn are declared inputs, not gameplay acceptance. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
public final class FrontierV3PersistentEquipmentGameTests {
    @GameTestGenerator public static Collection<TestFunction> generate() {
        if (!System.getProperty(FrontierV3GameTestSlice.PROPERTY, "").equals("persistent-equipment")) return List.of();
        return List.of(test("persistent_equipment_actor_restart", false), test("persistent_equipment_authority_withdrawal", true));
    }
    private static TestFunction test(String name, boolean revoke) {
        return new TestFunction("pm-frontier-v3-persistent-equipment", name, "minecraft:bastion/treasure/big_air_full", 200000, 0, true,
                helper -> { var driver = new Driver(helper, revoke); helper.onEachTick(driver::advance); });
    }
    private record Get(ActorRef<Refs> reply) { }
    private record Refs(ActorRef<PersistentExactEquipment.Command> item, ActorRef<PersistentExactEquipment.Command> physicalInput,
            ActorRef<PersistentResidentAuthority.Command> authority, ActorRef<PersistentBodyOwner.Command> body,
            ActorRef<PersistentSettlementSecurity.Command> security) { }
    private static final class Driver implements FrontierV3OwnedEquipmentExecutor.Source {
        final GameTestHelper helper;
        final UUID incarnation = UUID.randomUUID();
        final WorldId world = new WorldId("test:persistent-equipment-native-" + incarnation);
        final boolean revoke;
        final SubjectId home = new SubjectId("test:equipment-home"), person = new SubjectId("test:equipment-person"), duty = new SubjectId("test:equipment-duty");
        final SubjectId containerId = new SubjectId("test:equipment-container"), itemId = new SubjectId("test:equipment-item");
        final CanonicalOwnerId itemOwner = id(CanonicalOwnerId.Kind.EXACT_CUSTODY, itemId), securityOwner = id(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        final CanonicalOwnerId authorityOwner = id(CanonicalOwnerId.Kind.ACTOR_EXECUTION, person), physicalOwner = id(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, person);
        final ExactEquipmentRules equipmentRules = new ExactEquipmentRules(1);
        final ResidentAuthorityRules authorityRules = new ResidentAuthorityRules(1);
        final GuardRecruitmentRules guardRules = new GuardRecruitmentRules(1);
        final AtomicReference<ExactEquipmentState> itemState = new AtomicReference<>();
        final AtomicReference<ResidentAuthorityState> activityState = new AtomicReference<>();
        final AtomicReference<ActorBodyOwnerState> bodyState = new AtomicReference<>();
        final AtomicReference<GuardRecruitmentState> guardState = new AtomicReference<>();
        final AtomicBoolean held = new AtomicBoolean();
        final BlockPos chestPosition;
        final ShipmentEndpoint source;
        final ExactItemStack initialItem;
        final ActorLocation initialLocation;
        final Villager resident;
        final ChestBlockEntity chest;
        final PhysicalCustodyLease custody;
        final ContainerRecord container;
        final long started = System.nanoTime();
        ActorSystem<Get> system;
        CompletableFuture<Refs> refsReady;
        CompletableFuture<?> operation;
        Refs refs;
        FrontierV3OwnedEquipmentExecutor executor;
        FrontierV3OwnedActorHandoff handoff;
        ExactEquipmentChange.Transfer take, returning, revoked;
        int phase;
        boolean finished, handoffEvidenceVisible = true, checkedHandoffFences;
        Driver(GameTestHelper helper, boolean revoke) {
            this.helper = helper; this.revoke = revoke;
            chestPosition = helper.absolutePos(new BlockPos(6, 31, 6));
            helper.setBlock(new BlockPos(6, 30, 6), Blocks.STONE); helper.setBlock(new BlockPos(5, 30, 6), Blocks.STONE);
            helper.setBlock(new BlockPos(6, 31, 6), Blocks.CHEST); chest = (ChestBlockEntity) helper.getLevel().getBlockEntity(chestPosition);
            var stationPos = helper.absolutePos(new BlockPos(5, 30, 6));
            var station = SurfaceAnchor.at(stationPos.getX(), stationPos.getY(), stationPos.getZ());
            source = new ShipmentEndpoint.Storage(home, containerId, station, Optional.empty(), station);
            container = ContainerRecord.storage(containerId, home, chest.getContainerSize(), StorageBlockKind.CHEST,
                    new ResourceStoragePolicy(source, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
            custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(containerId), containerId, ReferenceContainerCustody.PROVIDER_ID,
                    1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
            initialItem = new ExactItemStack(itemId, home, "minecraft:iron_sword", 1, new InventoryCustody.ContainerSlot(containerId, 0), new ItemCondition(250, 0));
            chest.getPersistentData().putString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY, containerId.value());
            chest.setItem(0, FrontierV3ExactItemPresentation.materializedStack(initialItem));
            initialLocation = ActorLocation.standingOn(station, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
            resident = EntityType.VILLAGER.create(helper.getLevel());
            if (resident == null) throw new IllegalStateException("missing native fixture body");
            resident.setUUID(ActorBodyId.entityId(world, person)); resident.setNoAi(true);
            resident.setPos(station.x() + 0.5, station.y() + 1, station.z() + 0.5);
            FrontierV3ActorCarrierComposition.stamp(resident, new FrontierV3ActorCarrierComposition.Declaration(person, ActorKind.RESIDENT,
                    FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, resident.getUUID(), FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 1));
            helper.getLevel().addFreshEntity(resident); start(!revoke);
        }
        CanonicalOwnerId id(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(world, kind, subject); }
        void start(boolean holdFirstOutcome) {
            var loader = Driver.class.getClassLoader();
            String file = System.getenv("PALE_MIRROR_PERSISTENCE_PROBE_CONFIG");
            if (file == null || file.isBlank()) throw new IllegalStateException("persistent equipment slice requires PALE_MIRROR_PERSISTENCE_PROBE_CONFIG");
            var config = ConfigFactory.parseFile(Path.of(file).toFile()).withFallback(PersistentOwnerRuntimeConfig.defaults(loader)).resolve();
            var setup = org.apache.pekko.actor.setup.ActorSystemSetup.create(org.apache.pekko.actor.BootstrapSetup.create().withClassloader(loader).withConfig(config));
            var root = Behaviors.<Get>setup(context -> {
                var securityRef = new AtomicReference<ActorRef<PersistentSettlementSecurity.Command>>();
                var authoritySink = context.spawnAnonymous(Behaviors.<PersistentResidentAuthority.Projection>receiveMessage(value -> {
                    activityState.set(value.state()); var security = securityRef.get();
                    if (security != null) security.tell(new PersistentSettlementSecurity.ResidentChanged(duty, value));
                    return Behaviors.same();
                }));
                var bodySink = context.spawnAnonymous(Behaviors.<PersistentBodyOwner.Projection>receiveMessage(value -> { bodyState.set(value.state()); return Behaviors.same(); }));
                var itemSink = context.spawnAnonymous(Behaviors.<PersistentExactEquipment.Publication>receiveMessage(publication -> {
                    var value=publication instanceof PersistentExactEquipment.Recovered recovered?recovered.current():(PersistentExactEquipment.Projection)publication;
                    merge(value.state()); var security = securityRef.get();
                    if (security != null) security.tell(new PersistentSettlementSecurity.EquipmentChanged(value));
                    return Behaviors.same();
                }));
                var guardSink = context.spawnAnonymous(Behaviors.<PersistentSettlementSecurity.Projection>receiveMessage(value -> { guardState.set(value.state()); return Behaviors.same(); }));
                var authority = context.spawn(PersistentResidentAuthority.create(incarnation,
                        ResidentAuthorityState.vacant(authorityOwner, Map.of(securityOwner, Set.of(ActorActivityKind.GUARD))), authorityRules, authoritySink), "authority");
                var body = context.spawn(PersistentBodyOwner.create(incarnation, new ActorBodyOwnerState(new ActorBodyState(physicalOwner, initialLocation, FencedRecoveryState.empty()), Optional.empty()),
                        new WorldBounds(source.station().x() - 8, source.station().z() - 8, 24, 24), authority, bodySink), "body");
                var item = context.spawn(PersistentExactEquipment.create(new ExactEquipmentOwnerRecord.Initialized(
                        new WorldRegistration(id(CanonicalOwnerId.Kind.WORLD_REGISTRATION,new SubjectId("world:root")),incarnation,0,"0".repeat(64)),
                        new ExactEquipmentGenesis(initialItem,container,new ContainerSurface(containerId,
                            new BlockPosition(chestPosition.getX(),chestPosition.getY(),chestPosition.getZ()),ContainerSurfaceStatus.ACTIVE),custody),
                        ExactEquipmentState.fresh(itemOwner,initialItem,Map.of(securityOwner,Set.of(ActorActivityKind.GUARD)))),equipmentRules,itemSink), "equipment");
                ActorRef<PersistentExactEquipment.Command> input = holdFirstOutcome ? context.spawn(Behaviors.<PersistentExactEquipment.Command>receiveMessage(command -> {
                    if (command instanceof PersistentExactEquipment.Change change && change.request() instanceof ExactEquipmentChange.Observed) held.set(true);
                    else item.tell(command);
                    return Behaviors.same();
                }), "lost-outcome-ack") : item;
                var policy = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
                var security = context.spawn(PersistentSettlementSecurity.create(incarnation, GuardRecruitmentState.fresh(securityOwner, policy), policy.tools(), guardRules,
                        new PersistentSettlementSecurity.Peers(Map.of(authorityOwner, authority), Map.of(itemOwner, item)),
                        new PersistentSettlementSecurity.PeerSettings(Duration.ofSeconds(3), 2, Duration.ofMillis(50)), guardSink), "security");
                securityRef.set(security);
                var ready = new Refs(item, input, authority, body, security);
                return Behaviors.receiveMessage(get -> { get.reply().tell(ready); return Behaviors.same(); });
            });
            system = ActorSystem.create(root, "EquipmentNative-" + incarnation, setup);
            refsReady = AskPattern.<Get, Refs>ask(system, Get::new, Duration.ofSeconds(5), system.scheduler()).toCompletableFuture();
        }
        void advance() {
            if (finished) return;
            try {
                if (System.nanoTime() - started > Duration.ofSeconds(45).toNanos()) throw new AssertionError("persistent equipment native stall at phase " + phase
                        + " itemTransfer=" + Optional.ofNullable(itemState.get()).flatMap(ExactEquipmentState::transfer).isPresent()
                        + " retirement=" + Optional.ofNullable(guardState.get()).map(state->state.appointments().get(duty)).flatMap(GuardRecruitmentState.Appointment::retirement).map(GuardRecruitmentState.Retirement::phase)
                        + " authorityPending=" + Optional.ofNullable(activityState.get()).flatMap(ResidentAuthorityState::pending));
                if (operation != null && !operation.isDone()) return;
                if (operation != null) { operation.join(); operation = null; }
                switch (phase) {
                    case 0 -> {
                        if (!refsReady.isDone()) return; refs = refsReady.join();
                        var offer = new GuardRecruitmentOffer(securityOwner, new OwnerOperationId(id(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home), OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER, 1),
                                duty, authorityOwner, 0, itemOwner, initialItem, 0, source, CombatMethod.MELEE, 1);
                        operation = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(refs.security(),
                                response -> new PersistentSettlementSecurity.Consider(offer, response), Duration.ofSeconds(5), system.scheduler()).toCompletableFuture(); phase = 1;
                    }
                    case 1 -> {
                        if (guardState.get() == null || guardState.get().appointments().isEmpty() || activityState.get() == null || activityState.get().current().isEmpty()) return;
                        operation = bodyChange(new ActorBodyOwnerEvent(physicalOwner, UUID.randomUUID(), 0, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(person, 1)))); phase = 2;
                    }
                    case 2 -> {
                        var before = bodyState.get(); if (before == null || before.sequence() != 1) return;
                        var observation = FrontierV3BodyObservation.capture(resident);
                        var present = new ActorBodyPresent(new ActorBodyId(person, 1), before.body().location().body(), before.body().location().condition().health(),
                                observation.supportedBody().orElseThrow(), new FixedScalar(Math.round(resident.getHealth() * FixedScalar.SCALE)), Optional.empty(), Optional.empty());
                        operation = bodyChange(new ActorBodyOwnerEvent(physicalOwner, UUID.randomUUID(), 1, new ActorBodyOwnerEvent.Observed(present))); phase = 3;
                    }
                    case 3 -> {
                        if (bodyState.get() == null || bodyState.get().sequence() != 2) return;
                        operation = prepareEquipment(false).thenAccept(receipt -> {
                            take = receipt.state().appointments().get(duty).equipmentTransfer().orElseThrow().request(); revoked = take;
                        });
                        makeExecutor(); phase = revoke ? 15 : 4;
                    }
                    case 4 -> {
                        executor.advance(helper.getLevel());
                        if (!held.get()) return;
                        helper.assertTrue(chest.getItem(0).isEmpty() && FrontierV3ExactItemPresentation.exactMatch(resident.getMainHandItem(), initialItem), "native transfer must actually occur before the injected lost acknowledgement");
                        operation = readItem(); phase = 5;
                    }
                    case 5 -> {
                        helper.assertTrue(itemState.get().transfer().orElseThrow().observed().isEmpty(), "canonical outcome must still be unrecorded at the restart cut");
                        helper.assertValueEqual(itemState.get().item(), initialItem, "durable intent has not invented canonical pickup");
                        system.terminate(); operation = system.getWhenTerminated().toCompletableFuture(); phase = 6;
                    }
                    case 6 -> { start(false); phase = 7; }
                    case 7 -> {
                        if (!refsReady.isDone()) return; refs = refsReady.join(); operation = readItem(); phase = 8;
                    }
                    case 8 -> {
                        helper.assertTrue(itemState.get().transfer().orElseThrow().request().equals(take), "actor recovery must restore exactly the retained transfer");
                        makeExecutor(); phase = 9;
                    }
                    case 9 -> {
                        executor.advance(helper.getLevel()); if (itemState.get().transfer().isPresent() || itemState.get().lastClosedTransfer().filter(done -> done.observed().transfer().equals(take)).isEmpty()) return;
                        if (guardState.get().appointments().get(duty).duty().phase() != GuardDuty.Phase.ON_DUTY) return;
                        helper.assertValueEqual(itemState.get().item().custody(), new InventoryCustody.Actor(person), "the observed native pickup must commit to the independent item owner");
                        helper.assertTrue(FrontierV3ExactItemPresentation.exactMatch(resident.getMainHandItem(), initialItem) && chest.getItem(0).isEmpty(), "recovery cannot perform another pickup");
                        operation = prepareEquipment(true).thenAccept(receipt -> returning = receipt.state().appointments().get(duty).equipmentTransfer().orElseThrow().request()); phase = 10;
                    }
                    case 10 -> { phase = 11; }
                    case 11 -> {
                        executor.advance(helper.getLevel()); if (itemState.get().transfer().isPresent() || itemState.get().lastClosedTransfer().filter(done -> done.observed().transfer().equals(returning)).isEmpty()) return;
                        if (guardState.get().appointments().get(duty).equipmentTransfer().isPresent()) return;
                        var retirement=guardState.get().appointments().get(duty).retirement().orElse(null);
                        if(retirement==null || retirement.phase()!=GuardRecruitmentState.RetirementPhase.CLEARING_SERVICE)return;
                        var boundary=StorageInteractionStations.boundary(new BlockPosition(chestPosition.getX(),chestPosition.getY(),chestPosition.getZ()));
                        var relative=java.util.stream.IntStream.range(0,6).mapToObj(x->new BlockPos(x,30,6)).filter(position->{
                            var absolute=helper.absolutePos(position);
                            return boundary.cleared(SurfaceAnchor.at(absolute.getX(),absolute.getY(),absolute.getZ()).standingBody());
                        }).findFirst().orElseThrow(()->new AssertionError("fixture lacks a supported position outside its actual service boundary"));
                        var destination=helper.absolutePos(relative);helper.setBlock(relative,Blocks.STONE);
                        var station=SurfaceAnchor.at(destination.getX(),destination.getY(),destination.getZ());
                        var order=new MovementOrder(duty,person,1,retirement.activity().operation().sequence(),List.of(station),
                                TraversalCapability.PEDESTRIAN,MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
                        var exit=new GuardRecruitmentState.ServiceExit(boundary,order);
                        operation=AskPattern.<PersistentSettlementSecurity.Command,PersistentSettlementSecurity.Receipt>ask(refs.security(),
                                response->new PersistentSettlementSecurity.PlanServiceExit(new GuardRecruitmentEvent.ServiceExitPlanned(duty,retirement,exit),response),
                                Duration.ofSeconds(5),system.scheduler()).toCompletableFuture();phase=22;
                    }
                    case 22 -> {
                        var retirement=guardState.get().appointments().get(duty).retirement().orElseThrow();
                        if(retirement.exit().isEmpty())return;
                        var station=retirement.exit().orElseThrow().order().legalStations().getFirst();
                        // This adapter fixture supplies supported arrival, not a navigation-success claim.
                        resident.setPos(station.x()+0.5,station.y()+1,station.z()+0.5);
                        var body=bodyState.get();var observation=FrontierV3BodyObservation.capture(resident);
                        var inspected=new ActorBodyInspected(new ActorBodyId(person,1),ActorBodyInspected.Source.INDEXED_LIVING,
                                body.body().location().body(),body.body().location().condition().health(),observation.supportedBody().orElseThrow(),
                                new FixedScalar(Math.round(resident.getHealth()*FixedScalar.SCALE)),Optional.of(activityState.get().current().orElseThrow().execution()),
                                Optional.empty(),Optional.empty());
                        operation=bodyChange(new ActorBodyOwnerEvent(physicalOwner,UUID.randomUUID(),body.sequence(),new ActorBodyOwnerEvent.Observed(inspected)));phase=23;
                    }
                    case 23 -> {
                        var retirement=guardState.get().appointments().get(duty).retirement().orElseThrow();
                        var station=retirement.exit().orElseThrow().order().legalStations().getFirst();
                        if(!bodyState.get().body().location().supportingSurface().equals(station))return;
                        var facts=current().orElseThrow().nativeAccess().orElseThrow().actor();
                        var actuation=new ActorActuationId(new ActorBodyId(person,1),activityState.get().current().orElseThrow().execution());
                        operation=AskPattern.<PersistentSettlementSecurity.Command,PersistentSettlementSecurity.Receipt>ask(refs.security(),
                                response->new PersistentSettlementSecurity.ServiceExitObserved(new GuardRecruitmentEvent.ServiceExitCleared(duty,retirement,actuation.execution(),station),
                                        actuation,facts,response),Duration.ofSeconds(5),system.scheduler()).toCompletableFuture();phase=24;
                    }
                    case 24 -> {
                        var pending=activityState.get().pending();
                        if(pending.isEmpty() || !pending.orElseThrow().activityReady() || pending.orElseThrow().physicalReady())return;
                        helper.assertTrue(itemState.get().reservation().isEmpty(), "loan must release before the activity handoff");
                        helper.assertValueEqual(itemState.get().item(), initialItem, "the complete return restores source custody, count and condition");
                        helper.assertTrue(resident.getMainHandItem().isEmpty() && FrontierV3ExactItemPresentation.exactMatch(chest.getItem(0), initialItem), "actual native source and hand must agree with canonical return");
                        system.terminate(); operation = system.getWhenTerminated().toCompletableFuture(); phase = 12;
                    }
                    case 12 -> { start(false); phase = 13; }
                    case 13 -> { if (!refsReady.isDone()) return; refs = refsReady.join(); operation = readItem(); phase = 14; }
                    case 14 -> {
                        helper.assertValueEqual(itemState.get().item(), initialItem, "second actor recovery must retain completed physical return");
                        helper.assertTrue(itemState.get().transfer().isEmpty() && itemState.get().lastClosedTransfer().orElseThrow().observed().transfer().equals(returning), "native closure survives recovery");
                        var appointment = guardState.get().appointments().get(duty);
                        if (appointment == null || appointment.lastEquipment().flatMap(GuardRecruitmentState.EquipmentCompletion::closed).filter(done -> done.observed().transfer().equals(returning)).isEmpty()) return;
                        makeExecutor(); phase = 21;
                    }
                    case 15 -> {
                        if (itemState.get().transfer().isEmpty()) return;
                        var station = source.station();
                        resident.setPos(station.x() + 2.5, station.y() + 1, station.z() + 0.5);
                        helper.assertValueEqual(executor.advance(helper.getLevel()), FrontierV3OwnedEquipmentExecutor.Step.WAITING_FACTS,
                                "an unfinished physical approach must retain the transfer instead of cancelling and retrying it");
                        helper.assertTrue(FrontierV3OperationLedger.get(helper.getLevel()).find(FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER,
                                itemOwner.subject(), FrontierV3EquipmentTransferOperation.key(revoked)).isEmpty(), "waiting must not allocate a native attempt");
                        helper.assertTrue(itemState.get().transfer().orElseThrow().observed().isEmpty(), "waiting cannot publish a fabricated outcome");
                        resident.setPos(station.x() + 0.5, station.y() + 1, station.z() + 0.5);
                        var grant = activityState.get().current().orElseThrow().execution();
                        var release = new ResidentAuthorityChange.Release(authorityOwner, new OwnerOperationId(securityOwner, OwnerOperationId.Kind.ACTIVITY_RELEASE, 7), grant.generation(), grant);
                        operation = AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(refs.authority(),
                                response -> new PersistentResidentAuthority.Change(release, response), Duration.ofSeconds(5), system.scheduler()).toCompletableFuture();
                        phase = 16;
                    }
                    case 16 -> {
                        if (activityState.get().pending().isEmpty()) return;
                        executor.advance(helper.getLevel()); if (itemState.get().transfer().isPresent()) return;
                        helper.assertValueEqual(itemState.get().lastClosedTransfer().orElseThrow().observed().outcome(), ExactEquipmentChange.Outcome.UNUSED,
                                "withdrawn canonical authority must cancel a positively unused attempt, never perform the pickup");
                        helper.assertValueEqual(itemState.get().item(), initialItem, "cancelled pickup must leave canonical item unchanged");
                        helper.assertTrue(chest.getItem(0).getCount() == 1 && resident.getMainHandItem().isEmpty(), "no physical pickup may occur after permission withdrawal");
                        system.terminate(); operation = system.getWhenTerminated().toCompletableFuture(); phase = 17;
                    }
                    case 17 -> { start(false); phase = 18; }
                    case 18 -> { if (!refsReady.isDone()) return; refs = refsReady.join(); operation = readItem(); phase = 19; }
                    case 19 -> {
                        helper.assertValueEqual(itemState.get().item(), initialItem, "actor recovery retains the exact unused disposition");
                        helper.assertTrue(itemState.get().transfer().isEmpty() && itemState.get().lastClosedTransfer().orElseThrow().observed().transfer().equals(revoked), "cancelled native intent cannot reappear as a pickup after recovery");
                        var appointment = guardState.get().appointments().get(duty);
                        if (appointment == null || appointment.equipmentTransfer().isPresent() || appointment.lastEquipment().isEmpty()) return;
                        helper.assertValueEqual(appointment.duty().phase(), GuardDuty.Phase.EQUIPPING, "unused issue cannot invent an armed patrol");
                        helper.assertValueEqual(appointment.lastEquipment().orElseThrow().closed().orElseThrow().observed().outcome(), ExactEquipmentChange.Outcome.UNUSED, "security retains the actual revoked outcome");
                        System.out.println("OWNED_EQUIPMENT_REVOKED_PASS namespace=" + incarnation + " revision=" + itemState.get().revision() + " security=" + guardState.get().revision());
                        system.terminate(); operation = system.getWhenTerminated().toCompletableFuture(); phase = 20;
                    }
                    case 21 -> {
                        if (!checkedHandoffFences) {
                            handoffEvidenceVisible = false;
                            helper.assertValueEqual(handoff.advance(helper.getLevel()), FrontierV3OwnedActorHandoff.Step.WAITING_FACTS,
                                    "missing owner evidence cannot acknowledge a physical handoff");
                            handoffEvidenceVisible = true;
                            var facts = new FrontierV3OwnedActorHandoff.Access(activityState.get(), bodyState.get()).facts();
                            helper.assertTrue(!FrontierV3ActorActuation.currentBody(facts, new ActorBodyId(person, 2), resident), "another physical epoch cannot quiesce this body");
                            helper.assertTrue(FrontierV3ActorActuation.currentBody(facts, new ActorBodyId(person, 1), resident), "the pending handoff retains its exact body for quiescence");
                            helper.assertTrue(!FrontierV3ActorActuation.current(facts, new ActorActuationId(new ActorBodyId(person, 1), activityState.get().current().orElseThrow().execution()), resident),
                                    "quiescence authority cannot revive the old activity");
                            checkedHandoffFences = true;
                        }
                        handoff.advance(helper.getLevel());
                        if (!guardState.get().appointments().isEmpty() || activityState.get().current().isPresent() || activityState.get().pending().isPresent()) return;
                        helper.assertTrue(itemState.get().reservation().isEmpty() && itemState.get().transfer().isEmpty(), "retired guard cannot retain a loan or native transfer");
                        helper.assertTrue(resident.getMainHandItem().isEmpty() && FrontierV3ExactItemPresentation.exactMatch(chest.getItem(0), initialItem), "retirement cannot manufacture a second return");
                        System.out.println("OWNED_EQUIPMENT_NATIVE_PASS namespace=" + incarnation + " revision=" + itemState.get().revision() + " security=" + guardState.get().revision());
                        system.terminate(); operation = system.getWhenTerminated().toCompletableFuture(); phase = 20;
                    }
                    case 20 -> { finished = true; equipmentRules.close(); authorityRules.close(); guardRules.close(); resident.discard(); helper.succeed(); }
                    default -> throw new IllegalStateException("unknown fixture phase");
                }
            } catch (Throwable failure) {
                finished = true;
                if (system != null) { system.terminate(); system.getWhenTerminated().thenRun(() -> { equipmentRules.close(); authorityRules.close(); guardRules.close(); }); }
                resident.discard();
                failure.printStackTrace(); helper.fail("persistent equipment phase " + phase + ": " + failure);
            }
        }
        void makeExecutor() {
            executor = new FrontierV3OwnedEquipmentExecutor(itemOwner, refs.physicalInput(), system, this,
                    () -> helper.getLevel().getServer().execute(this::advance), Duration.ofSeconds(3));
            handoff = new FrontierV3OwnedActorHandoff(physicalOwner, refs.authority(), system,
                    () -> !handoffEvidenceVisible || bodyState.get() == null || activityState.get() == null ? Optional.empty()
                        : Optional.of(new FrontierV3OwnedActorHandoff.Access(activityState.get(), bodyState.get())),
                    () -> helper.getLevel().getServer().execute(this::advance), Duration.ofSeconds(3));
        }
        CompletableFuture<PersistentSettlementSecurity.Receipt> prepareEquipment(boolean returning) {
            var appointment = guardState.get().appointments().get(duty); var state = itemState.get();
            var visit = new GuardEquipmentVisit(securityOwner, duty, appointment.duty().revision(),
                    returning ? PhysicalIntentKind.EQUIPMENT_RETURN : PhysicalIntentKind.EQUIPMENT_ISSUE, itemOwner, state.item(), state.revision(),
                    appointment.reservation(), new ActorActuationId(new ActorBodyId(person, 1), activityState.get().current().orElseThrow().execution()),
                    source, new InventoryCustody.ContainerSlot(containerId, 0), custody, new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO), 0);
            return AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(refs.security(),
                    response -> new PersistentSettlementSecurity.PrepareEquipment(visit, response), Duration.ofSeconds(5), system.scheduler())
                    .thenApply(receipt -> {
                        if (receipt.status() != PersistentSettlementSecurity.Status.PENDING) throw new AssertionError("security must retain the equipment request: " + receipt);
                        return receipt;
                    }).toCompletableFuture();
        }
        CompletableFuture<PersistentBodyOwner.Receipt> bodyChange(ActorBodyOwnerEvent event) {
            return AskPattern.<PersistentBodyOwner.Command, PersistentBodyOwner.Receipt>ask(refs.body(), response -> new PersistentBodyOwner.Change(event, response),
                    Duration.ofSeconds(5), system.scheduler()).thenApply(receipt -> { if (receipt.status() != PersistentBodyOwner.Status.COMPLETED) throw new AssertionError(receipt); return receipt; }).toCompletableFuture();
        }
        CompletableFuture<PersistentExactEquipment.Receipt> readItem() {
            return AskPattern.<PersistentExactEquipment.Command, PersistentExactEquipment.Receipt>ask(refs.item(), PersistentExactEquipment.Read::new, Duration.ofSeconds(5), system.scheduler())
                    .thenApply(receipt -> { published(receipt); return receipt; }).toCompletableFuture();
        }
        void merge(ExactEquipmentState incoming) { itemState.accumulateAndGet(incoming, (previous, next) -> previous == null || previous.revision() < next.revision() ? next : previous); }
        @Override public void published(PersistentExactEquipment.Receipt receipt) { merge(receipt.state()); }
        @Override public Optional<EquipmentContainerMove.Source> storage(ExactEquipmentChange.TransferRequest request) {
            return Optional.of(new EquipmentContainerMove.Storage(container,
                    new ContainerSurface(containerId,new BlockPosition(chestPosition.getX(),chestPosition.getY(),chestPosition.getZ()),ContainerSurfaceStatus.ACTIVE),
                    custody,EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS));
        }
        @Override public Optional<FrontierV3OwnedEquipmentExecutor.Access> current() {
            var equipment = itemState.get(); if (equipment == null) return Optional.empty();
            var body = bodyState.get(); var activity = activityState.get();
            Optional<FrontierV3OwnedEquipmentExecutor.NativeAccess> nativeAccess = Optional.empty();
            if (body != null && activity != null) {
                var facts = ActorActuationFacts.owned(physicalOwner, body.body().location(), Optional.ofNullable(body.body().recovery().current().get(ActorBodyId.recoveryBindingId(person))), activity);
                var service = new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.GUARD_EQUIPMENT, duty, person, containerId);
                nativeAccess = Optional.of(new FrontierV3OwnedEquipmentExecutor.NativeAccess(facts, container,
                        new ContainerSurface(containerId, new BlockPosition(chestPosition.getX(), chestPosition.getY(), chestPosition.getZ()), ContainerSurfaceStatus.ACTIVE), custody, service, source.station()));
            }
            return Optional.of(new FrontierV3OwnedEquipmentExecutor.Access(equipment, nativeAccess));
        }
    }
}
