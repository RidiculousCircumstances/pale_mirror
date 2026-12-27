package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Native contact evidence, independent of the activity's canonical outcome. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3SeatContactGameTests {
    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 40)
    public static void savedPassengerAndFinalUnloadKeepTheSamePreDismountObservation(GameTestHelper helper) {
        var fixture = chair(helper, true); var level = helper.getLevel();
        var actor = fixture.actor(); var place = fixture.place(); var seat = (FrontierV3SeatEntity) actor.getVehicle(); var chair = fixture.chair();
        var expected = place.contact().standingBody();
        helper.assertValueEqual(FrontierV3BodyObservation.position(actor), expected, "mounted contact is the chair support");
        helper.assertValueEqual(FrontierV3BodyObservation.capture(actor,
                level.getChunkSource().getChunkNow(chair.getX() >> 4, chair.getZ() >> 4), chair.below()).position(), expected,
                "the terrain-unload path must resolve the same carrier contact despite a lower getOnPos hint");
        var saved = seat.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        var savedActor = saved.getList("Passengers", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        var pose = savedActor.getList("Pos", net.minecraft.nbt.Tag.TAG_DOUBLE);
        helper.assertValueEqual(FrontierV3BodyObservationSave.read(savedActor, pose.getDouble(0), pose.getDouble(1), pose.getDouble(2)),
                Optional.of(expected), "passenger save carries its exact contact before vanilla detaches it");
        // Same order as PersistentEntitySectionManager: serialize tree, remove root, remove passenger.
        seat.setRemoved(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
        helper.assertFalse(actor.isPassenger(), "root removal must exercise vanilla's automatic dismount");
        helper.assertFalse(FrontierV3BodyObservation.position(actor).equals(expected), "the post-dismount pose must differ in this regression");
        actor.setRemoved(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
        helper.assertValueEqual(FrontierV3BodyObservation.captureForDeparture(actor).position(), expected,
                "final unload must agree with the serialized passenger, not the cleanup dismount");
        FrontierV3BodyObservation.forgetDeparture(actor);
        helper.assertFalse(FrontierV3BodyObservation.captureForDeparture(actor).position().equals(expected),
                "forgetting an old lifetime must remove its pre-dismount evidence");
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 100)
    public static void dyingPassengerKeepsItsChairPhysicallyUnavailableUntilVanillaReleasesIt(GameTestHelper helper) {
        var fixture = chair(helper, true); var level = helper.getLevel();
        var visitor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new BlockPos(4, 31, 6));
        var provider = new FrontierV3HandcraftedSeating();
        helper.assertValueEqual(provider.available(level, fixture.place(), visitor), Optional.of(false), "occupied chair excludes another resident");
        fixture.actor().hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
        helper.assertFalse(fixture.actor().isAlive(), "the actual native body must die");
        helper.assertTrue(fixture.actor().isPassenger(), "death does not immediately detach the retained physical passenger");
        helper.assertValueEqual(provider.available(level, fixture.place(), visitor), Optional.of(false), "a dead passenger still excludes a new seat entry");
        helper.succeedWhen(() -> {
            helper.assertFalse(fixture.actor().isPassenger(), "vanilla death completion must release the physical passenger");
            helper.assertValueEqual(provider.available(level, fixture.place(), visitor), Optional.of(true), "physical release makes the intact chair available");
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 200)
    public static void acceptedContactPermissionActuallyEntersExitsAndLeavesNoRepeatedExit(GameTestHelper helper) {
        entersAndLeaves(helper, contact(helper), net.minecraft.world.entity.Mob::isPassenger, actor -> { });
    }
    /** The same contact protocol puts a resident to bed: it lies down, is observed lying, and stands up beside the bed. */
    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 200)
    public static void residentLiesDownInItsBedAndGetsUpBesideIt(GameTestHelper helper) {
        var fixture = bed(helper); var visitor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new BlockPos(4, 31, 4)); var beds = new FrontierV3BedPlace();
        entersAndLeaves(helper, contact(helper, fixture), actor -> {
            helper.assertValueEqual(beds.available(helper.getLevel(), fixture.place(), visitor), Optional.of(!actor.isSleeping()), "one bed holds one sleeper");
            return actor.isSleeping();
        }, actor -> {
            // A resident with a will of its own sinks from where Minecraft laid it onto the mattress within a few ticks.
            var head = fixture.chair(); double mattress = helper.getLevel().getBlockState(head).getCollisionShape(helper.getLevel(), head).max(net.minecraft.core.Direction.Axis.Y);
            helper.assertTrue(actor.getY() > head.getY() + mattress, "a body is laid above the mattress"); actor.setPos(actor.getX(), head.getY() + mattress, actor.getZ());
        });
    }
    private static void entersAndLeaves(GameTestHelper helper, ContactSubject context, java.util.function.Predicate<net.minecraft.world.entity.Mob> inside,
            java.util.function.Consumer<net.minecraft.world.entity.Mob> settling) {
        var fixture = context.fixture(); var level = helper.getLevel();
        var actor = fixture.authority().body().actorId(); var authority = context.authority(); var body = context.body(); var bounds = context.bounds();
        var request = authority.current().orElseThrow().request();
        var attempts = new HashMap<SubjectId, FrontierV3SeatAttempt>();
        var started = new java.util.concurrent.atomic.AtomicBoolean(); long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        helper.onEachTick(() -> {
            if (started.get()) return;
            helper.assertTrue(System.nanoTime() < deadline, "native entity column must become ready for the bounded contact test");
            if (!FrontierV3NativeBodyResidence.admissionReady(level, fixture.place().contact())) return;
            started.set(true); var current = body;
            var use = SeatUse.reserve(request.successor(), fixture.place(), level.getGameTime());
            for (var action : List.of(SeatUse.Action.ENTER, SeatUse.Action.EXIT)) {
                var facts = ActorActuationFacts.owned(current.body().owner(), current.body().location(),
                        Optional.ofNullable(current.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority);
                var prepared = FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, current, Optional.empty(), use, Optional.of(action), attempts).orElseThrow();
                helper.assertTrue(prepared.next().pendingAction().equals(Optional.of(action)), "the actual adapter must produce the requested preparation");
                helper.assertTrue(prepared.accepted(authority, current, Optional.empty(), authority.current().orElseThrow(), use, Optional.of(action), level.getGameTime()), "current body evidence must admit that preparation");
                attempts.put(actor, FrontierV3SeatAttempt.accepted(use, prepared.next(), true, Optional.of(prepared.next())).orElseThrow());
                use = prepared.next();
                helper.assertTrue(FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, current, Optional.empty(), use, Optional.of(action), attempts).isEmpty(),
                        "native invocation cannot itself fabricate the independent body observation");
                helper.assertTrue(inside.test(fixture.actor()) == (action == SeatUse.Action.ENTER), "the actual body must enter and then leave its exact carrier");
                if (action == SeatUse.Action.ENTER) settling.accept(fixture.actor());
                var observed = FrontierV3SupportedBodyCapture.observe(level, fixture.actor()).orElseThrow(); var previous = current.body().location();
                current = changed(current, new ActorBodyOwnerEvent.Observed(new ActorBodyInspected(fixture.authority().body(), ActorBodyInspected.Source.INDEXED_LIVING,
                        previous.body(), previous.condition().health(), observed, previous.condition().health(), Optional.of(request.successor()), Optional.empty(), Optional.empty())), bounds);
                var settledFacts = ActorActuationFacts.owned(current.body().owner(), current.body().location(),
                        Optional.ofNullable(current.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority);
                var settled = FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(settledFacts), authority, current, Optional.empty(), use, Optional.of(action), attempts).orElseThrow();
                helper.assertTrue(settled.next().pendingBody().isEmpty() && settled.accepted(authority, current, Optional.empty(), authority.current().orElseThrow(), use,
                        Optional.of(action), level.getGameTime()), "independent observed completion must settle exactly that pending contact");
                use = settled.next();
            }
            var facts = ActorActuationFacts.owned(current.body().owner(), current.body().location(),
                    Optional.ofNullable(current.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority);
            helper.assertTrue(FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, current, Optional.empty(), use, Optional.empty(), attempts).isEmpty(),
                    "the turn after completed EXIT must neither prepare another EXIT nor remount the body");
            helper.assertFalse(inside.test(fixture.actor()), "the completed physical exit remains current"); helper.succeed();
        });
    }
    /** A diner on its chair is at its meal; the standing contact alone would return every portion uneaten. */
    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 40)
    public static void seatedDinerIsAtItsMealWhileNoStandingContactExists(GameTestHelper helper) {
        var fixture = chair(helper, true); var level = helper.getLevel(); var place = fixture.place();
        var actor = fixture.authority().body().actorId(); var execution = fixture.authority().execution();
        var account = new SubjectId("custody:seat-native-food");
        var eating = new ResidentMeal(actor, place.home(), new ResidentFoodSource.Personal(actor, account, new ActorItemSlot.Pocket(0)), place.approach(),
                new MealDestination.Seat(place.id()), account, new FoodPortion("minecraft:bread", 100, Map.of(new SubjectId("lot:seat-native-food"), 1)),
                execution.activityOwnerId(), Optional.empty(), ResidentMeal.Phase.CONSUME, 0, Optional.empty(), Optional.empty(), Optional.empty(), execution);
        var controller = new CanonicalOwnerId(fixture.world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, place.home());
        var admission = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(fixture.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, execution.activityOwnerId(),
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var seated = SeatUse.reserve(execution, place, 0).changed(SeatUse.Action.ENTER, true, 0);
        var meal = new SettlementActivityState.Meal(admission, eating, Optional.empty(), SettlementActivityState.Stage.ACTIVE, 0,
                place.approach(), place.approach(), Optional.empty(), Optional.of(seated), 1);
        helper.assertFalse(FrontierV3MealContact.standingAt(level, fixture.actor(), eating, meal.station()), "a passenger has no standing contact with its chair");
        helper.assertTrue(FrontierV3MealContact.arrived(level, fixture.actor(), meal), "the mounted diner must be admitted to eat its carried portion");
        fixture.actor().stopRiding();
        helper.assertFalse(FrontierV3MealContact.arrived(level, fixture.actor(), meal), "a diner that left the chair is no longer at the seated meal");
        var clearing = meal.clearing(1).seated(seated.changed(SeatUse.Action.EXIT, true, 1), 1);
        helper.runAfterDelay(1, () -> {
            FrontierV3BodyObservation.refreshGroundContact(level, fixture.actor());
            helper.assertTrue(FrontierV3MealContact.arrived(level, fixture.actor(), clearing), "a diner standing at its return point has finished the meal: " + fixture.actor().position());
            helper.succeed();
        });
    }
    private record ContactSubject(Chair fixture, ResidentAuthorityState authority, ActorBodyOwnerState body, WorldBounds bounds) {}
    private static ContactSubject contact(GameTestHelper helper) { return contact(helper, chair(helper, false)); }
    private static ContactSubject contact(GameTestHelper helper, Chair fixture) {
        var level = helper.getLevel(); var actor = fixture.authority().body().actorId();
        var controller = new CanonicalOwnerId(fixture.world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, fixture.place().home());
        var owner = new CanonicalOwnerId(fixture.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var request = new ResidentAuthorityChange.Acquire(owner, new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, fixture.authority().execution().activityOwnerId(),
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var authority = ResidentAuthorityState.vacant(owner, Map.of(controller, Set.of(ActorActivityKind.MEAL),
                new CanonicalOwnerId(fixture.world(), CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR, fixture.place().home()), Set.of(ActorActivityKind.SAFETY))).opened(request).completed();
        var bounds = new WorldBounds(fixture.chair().getX() - 8, fixture.chair().getZ() - 8, 16, 16);
        var initial = new ActorBodyOwnerState(new ActorBodyState(new CanonicalOwnerId(fixture.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                ActorLocation.standingOn(fixture.place().approach(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        initial = changed(initial, new ActorBodyOwnerEvent.Prepared(fixture.authority().body()), bounds); var at = initial.body().location();
        var body = changed(initial, new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(fixture.authority().body(), at.body(), at.condition().health(),
                at.body(), at.condition().health(), Optional.empty(), Optional.empty())), bounds);
        return new ContactSubject(fixture, authority, body, bounds);
    }
    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 200)
    public static void recoveredPendingEntryCannotRemountTheActualDisplacedPassenger(GameTestHelper helper) {
        var context = contact(helper); var fixture = context.fixture(); var level = helper.getLevel(); var body = context.body();
        var authority = context.authority(); var actor = fixture.authority().body().actorId();
        var attempts = new HashMap<SubjectId, FrontierV3SeatAttempt>(); var started = new java.util.concurrent.atomic.AtomicBoolean();
        helper.onEachTick(() -> {
            if (started.get() || !FrontierV3NativeBodyResidence.admissionReady(level, fixture.place().contact())) return;
            started.set(true);
            var use = SeatUse.reserve(authority.current().orElseThrow().execution(), fixture.place(), level.getGameTime());
            var facts = ActorActuationFacts.owned(body.body().owner(), body.body().location(),
                    Optional.ofNullable(body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority);
            var prepared = FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, body, Optional.empty(), use,
                    Optional.of(SeatUse.Action.ENTER), attempts).orElseThrow();
            attempts.put(actor, FrontierV3SeatAttempt.accepted(use, prepared.next(), true, Optional.of(prepared.next())).orElseThrow());
            use = prepared.next();
            helper.assertTrue(FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, body, Optional.empty(), use,
                    Optional.of(SeatUse.Action.ENTER), attempts).isEmpty(), "entry still awaits independently published body evidence");
            helper.assertTrue(fixture.actor().isPassenger(), "the native ENTER must actually mount before displacement");
            fixture.actor().stopRiding();
            helper.assertFalse(fixture.actor().isPassenger(), "external displacement must detach the actual passenger");
            helper.assertValueEqual(FrontierV3SupportedBodyCapture.observe(level, fixture.actor()), Optional.of(body.body().location().body()),
                    "the displaced body is standing at its original supported approach; pending ENTER is genuinely ambiguous");
            attempts.clear(); // Process-local invocation permission is absent after restart.
            var recovered = FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, body, Optional.empty(), use,
                    Optional.of(SeatUse.Action.ENTER), attempts).orElseThrow();
            helper.assertTrue(recovered.next().pendingBody().isEmpty() && recovered.next().phase() == SeatUse.Phase.RESERVED,
                    "positive standing evidence abandons the recovered intent instead of repeating ENTER");
            helper.assertFalse(fixture.actor().isPassenger(), "recovered intent must not remount the displaced body");
            helper.assertTrue(attempts.isEmpty(), "observation must not create a fresh mutation permission"); helper.succeed();
        });
    }
    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 200)
    public static void grantRevokedBetweenInspectionAndNativeInvocationCannotEnter(GameTestHelper helper) {
        var context = contact(helper); var fixture = context.fixture(); var level = helper.getLevel(); var body = context.body(); var authority = context.authority();
        var actor = fixture.authority().body().actorId(); var attempts = new HashMap<SubjectId, FrontierV3SeatAttempt>();
        var started = new java.util.concurrent.atomic.AtomicBoolean();
        helper.onEachTick(() -> {
            if (started.get() || !FrontierV3NativeBodyResidence.admissionReady(level, fixture.place().contact())) return;
            started.set(true);
            var facts = ActorActuationFacts.owned(body.body().owner(), body.body().location(),
                    Optional.ofNullable(body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority);
            var use = SeatUse.reserve(authority.current().orElseThrow().execution(), fixture.place(), level.getGameTime());
            var prepared = FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, body, Optional.empty(), use,
                    Optional.of(SeatUse.Action.ENTER), attempts).orElseThrow();
            attempts.put(actor, FrontierV3SeatAttempt.accepted(use, prepared.next(), true, Optional.of(prepared.next())).orElseThrow());
            var safety = new CanonicalOwnerId(fixture.world(), CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR, fixture.place().home());
            var admission = authority.current().orElseThrow().request().activity().interruption() == ActorActivityCapability.Interruption.RETAIN_CONTINUATION
                    ? ResidentAuthorityChange.Admission.SUSPEND : ResidentAuthorityChange.Admission.REPLACE;
            var revoked = authority.opened(new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(safety, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                    authority.generation(), authority.current().map(ResidentAuthorityState.Grant::execution), new ResidentAuthorityChange.Activity(ActorActivityKind.SAFETY,
                        new SubjectId("claim:native-seat-safety"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.SAFETY).interruption()), admission, Optional.empty()));
            var current = ActorActuationFacts.owned(body.body().owner(), body.body().location(), facts.body(), revoked);
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            java.util.function.Supplier<Optional<ActorActuationFacts>> source = () -> Optional.of(reads.getAndIncrement() == 0 ? facts : current);
            FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), source, authority, body, Optional.empty(), prepared.next(),
                    Optional.of(SeatUse.Action.ENTER), attempts);
            helper.assertValueEqual(reads.get(), 2, "the actual invocation must re-read the latest published permission");
            helper.assertFalse(fixture.actor().isPassenger(), "the revoked grant must not mount the native body");
            helper.assertValueEqual(attempts.get(actor).outcome(), Optional.of(FrontierV3NativeEffect.Outcome.REFUSED_WITHOUT_EFFECT),
                    "permission was consumed without invoking the native mutation"); helper.succeed();
        });
    }
    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 200)
    public static void removedFurnitureRetiresTheUninvokedContactWithoutRecreatingIt(GameTestHelper helper) {
        var context = contact(helper); var fixture = context.fixture(); var level = helper.getLevel(); var body = context.body(); var authority = context.authority();
        var actor = fixture.authority().body().actorId(); var attempts = new HashMap<SubjectId, FrontierV3SeatAttempt>();
        var started = new java.util.concurrent.atomic.AtomicBoolean();
        helper.onEachTick(() -> {
            if (started.get() || !FrontierV3NativeBodyResidence.admissionReady(level, fixture.place().contact())) return;
            started.set(true);
            var facts = ActorActuationFacts.owned(body.body().owner(), body.body().location(),
                    Optional.ofNullable(body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority);
            var use = SeatUse.reserve(authority.current().orElseThrow().execution(), fixture.place(), level.getGameTime());
            var prepared = FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, body, Optional.empty(), use,
                    Optional.of(SeatUse.Action.ENTER), attempts).orElseThrow();
            attempts.put(actor, FrontierV3SeatAttempt.accepted(use, prepared.next(), true, Optional.of(prepared.next())).orElseThrow());
            level.setBlock(fixture.chair(), Blocks.AIR.defaultBlockState(), 3);
            FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, body, Optional.empty(), prepared.next(),
                    Optional.of(SeatUse.Action.ENTER), attempts);
            var settled = FrontierV3SeatAttempt.progress(level, fixture.world(), fixture.actor(), () -> Optional.of(facts), authority, body, Optional.empty(), prepared.next(),
                    Optional.of(SeatUse.Action.ENTER), attempts).orElseThrow();
            helper.assertTrue(settled.next().pendingBody().isEmpty() && settled.next().phase() == SeatUse.Phase.RESERVED,
                    "the fresh uninvoked contact must settle instead of pinning its owner forever");
            helper.assertFalse(fixture.actor().isPassenger(), "missing furniture cannot acquire a passenger");
            helper.assertTrue(level.getBlockState(fixture.chair()).isAir(), "inspection must not recreate removed furniture"); helper.succeed();
        });
    }
    private static ActorBodyOwnerState changed(ActorBodyOwnerState before, ActorBodyOwnerEvent.Change change, WorldBounds bounds) {
        var event = new ActorBodyOwnerEvent(before.body().owner(), UUID.randomUUID(), before.sequence(), change);
        return ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(before.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(event)), bounds)));
    }

    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 100)
    public static void reloadedResidentLeavesLooseFoodOnTheGround(GameTestHelper helper) {
        var fixture = chair(helper, false); var level = helper.getLevel(); var actor = fixture.actor();
        var saved = new net.minecraft.nbt.CompoundTag(); actor.saveWithoutId(saved); actor.load(saved);
        var stranger = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new BlockPos(8, 31, 8));
        helper.assertTrue(stranger.canPickUpLoot(), "an ordinary villager keeps its Vanilla pickup");
        var wheat = new net.minecraft.world.entity.item.ItemEntity(level, actor.getX(), actor.getY(), actor.getZ(),
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT));
        wheat.setNoPickUpDelay(); wheat.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        helper.assertTrue(level.addFreshEntity(wheat), "loose food must enter the native level");
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(actor.getInventory().isEmpty(), "unrecorded food must never occupy a managed pocket: " + actor.getInventory().getItems());
            helper.assertTrue(wheat.isAlive(), "loose food stays in the world");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-seat-contact", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 100)
    public static void managedResidentNeverTramplesTheBedItStepsDownOnto(GameTestHelper helper) {
        var fixture = chair(helper, false); var level = helper.getLevel();
        var bed = helper.absolutePos(new BlockPos(4, 30, 4)); var farmland = Blocks.FARMLAND.defaultBlockState();
        level.setBlock(bed, farmland, 3);
        farmland.getBlock().fallOn(level, farmland, bed, fixture.actor(), 3.0F);
        helper.assertTrue(level.getBlockState(bed).is(Blocks.FARMLAND), "a managed resident keeps the bed it lands on");
        var stranger = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new BlockPos(8, 31, 8));
        farmland.getBlock().fallOn(level, farmland, bed, stranger, 3.0F);
        helper.assertTrue(level.getBlockState(bed).is(Blocks.DIRT), "an ordinary villager still tramples it");
        helper.succeed();
    }

    private record Chair(net.minecraft.world.entity.npc.Villager actor, SeatPlace place, BlockPos chair, WorldId world, ActorActuationId authority) {}
    /** The chair scene with a bed in its place: head at the chair, foot south of it. */
    private static Chair bed(GameTestHelper helper) {
        var scene = chair(helper, false); var level = helper.getLevel(); var head = scene.chair(); var seat = scene.place();
        var bed = Blocks.RED_BED.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.FACING, net.minecraft.core.Direction.NORTH);
        level.setBlock(head, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(head.south(), bed.setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.FOOT), 2 | 16);
        level.setBlock(head, bed.setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.HEAD), 2 | 16);
        return new Chair(scene.actor(), new SeatPlace(seat.id(), seat.home(), io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat.Kind.BED, "minecraft:red_bed", seat.chair(),
                Optional.empty(), seat.approach(), seat.egress(), FacilityFacing.NORTH), head, scene.world(), scene.authority());
    }
    private static Chair chair(GameTestHelper helper, boolean mounted) {
        var level = helper.getLevel();
        var chair = helper.absolutePos(new BlockPos(6, 31, 6));
        for (int x = 4; x <= 8; x++) for (int z = 4; z <= 8; z++) {
            var floor = helper.absolutePos(new BlockPos(x, 30, z));
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            for (int y = 1; y <= 4; y++) level.setBlock(floor.above(y), Blocks.AIR.defaultBlockState(), 3);
        }
        level.setBlock(chair, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("handcrafted:spruce_chair")).defaultBlockState(), 3);
        var actor = EntityType.VILLAGER.create(level); Objects.requireNonNull(actor);
        var id = new SubjectId("resident:seat-native"); var world = new WorldId("test:seat-native-" + UUID.randomUUID());
        actor.setUUID(ActorBodyId.entityId(world, id)); actor.setNoAi(true);
        actor.setPos(chair.getX() - .5, chair.getY(), chair.getZ() + .5);
        var execution = new ActorExecutionId(id, ActorActivityKind.MEAL, new SubjectId("claim:seat-unload-native"), 1);
        var authority = new ActorActuationId(new ActorBodyId(id, 1), execution);
        var approach = SurfaceAnchor.at(chair.getX()-1, chair.getY()-1, chair.getZ());
        var place = new SeatPlace(new SeatPlace.Id(new SubjectId("structure:seat-unload-native"), "dining"),
                new SubjectId("settlement:1"), io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat.Kind.HANDCRAFTED_CHAIR,
                "handcrafted:spruce_chair", new BlockPosition(chair.getX(), chair.getY(), chair.getZ()),
                Optional.empty(), approach, approach, FacilityFacing.NORTH);
        FrontierV3ActorCarrierComposition.stamp(actor, new FrontierV3ActorCarrierComposition.Declaration(id, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, actor.getUUID(),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 1));
        helper.assertTrue(level.addFreshEntity(actor), "the declared living body must enter the actual native level");
        if (mounted) {
            var seat = FrontierV3SeatEntity.create(level, world, authority, actor.getUUID(), place, 1);
            helper.assertTrue(level.addFreshEntity(seat) && actor.startRiding(seat), "actual managed Handcrafted passenger must mount");
            seat.positionRider(actor);
        }
        return new Chair(actor, place, chair, world, authority);
    }

}
