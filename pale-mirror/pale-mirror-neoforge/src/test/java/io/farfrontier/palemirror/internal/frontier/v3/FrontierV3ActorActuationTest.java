package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentAuthorityCodec;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ActorActuationTest {
    @Test void independentlyOwnedPermissionsFencePendingTransfersAndReplacementBodiesWithoutAWorldImage() {
        var fixture = ownedActor(); var authority = fixture.authority(); var published = fixture.body();
        var physical = published.body().owner(); var actor = physical.subject(); var world = physical.world(); var owner = authority.owner();
        var body = new ActorBodyId(actor, 1); var location = published.body().location(); var binding = published.body().require(body);
        var security = authority.current().orElseThrow().controller(); var combat = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.COMBAT, actor);
        var execution = authority.current().orElseThrow().execution();
        var declaration = new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, ActorBodyId.entityId(world, actor),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, body.physicalEpoch());
        var policy = (FrontierV3ActuationNavigation) java.lang.reflect.Proxy.newProxyInstance(
                FrontierV3ActuationNavigation.class.getClassLoader(), new Class<?>[]{FrontierV3ActuationNavigation.class},
                (proxy, method, arguments) -> { throw new AssertionError("authority fencing must not query navigation: " + method.getName()); });
        var facts = ActorActuationFacts.owned(physical, location, Optional.of(binding), authority);
        var current = new AtomicReference<>(Optional.of(new FrontierV3ActorActuation.Read(facts, policy)));
        var captured = new FrontierV3ActorActuation(new ActorActuationId(body, execution), current::get);
        assertTrue(captured.current(declaration));
        assertFalse(captured.current(declaration.inactiveCarrier()));
        assertFalse(captured.current(new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.BIOFORM,
                declaration.owner(), declaration.entityId(), declaration.representation(), 0, body.physicalEpoch())));
        assertFalse(captured.current(new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.RESIDENT,
                declaration.owner(), UUID.randomUUID(), declaration.representation(), 0, body.physicalEpoch())));
        assertFalse(captured.current(declaration.liveBody(declaration.owner(), 0, body.physicalEpoch() + 1)));
        var interrupt = new ResidentAuthorityChange.Acquire(owner, new OwnerOperationId(combat, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                authority.generation(), Optional.of(execution), new ResidentAuthorityChange.Activity(ActorActivityKind.SAFETY, actor,
                        ActorActivityCapability.Interruption.TERMINAL_ONLY), ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        var pending = authority.opened(interrupt);
        current.set(Optional.of(new FrontierV3ActorActuation.Read(ActorActuationFacts.owned(physical, location, Optional.of(binding), pending), policy)));
        assertFalse(captured.current(declaration), "a running body cannot authorize the old activity while its handoff is pending");
        var successor = pending.checkpointed(new ResidentAuthorityChange.Checkpoint(interrupt, ResidentAuthorityChange.Party.ACTIVITY, security))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(interrupt, ResidentAuthorityChange.Party.PHYSICAL, physical)).completed();
        successor = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(successor));
        var recoveredBody = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(published));
        current.set(Optional.of(new FrontierV3ActorActuation.Read(ActorActuationFacts.owned(physical, recoveredBody.body().location(),
                Optional.of(recoveredBody.body().require(body)), successor), policy)));
        assertFalse(captured.current(declaration), "a deferred command cannot acquire the successor's permission");
        assertTrue(new FrontierV3ActorActuation(new ActorActuationId(body, successor.current().orElseThrow().execution()), current::get).current(declaration));
        var dead = authority.died(new ResidentDeathNotice(owner, physical, 1, body));
        current.set(Optional.of(new FrontierV3ActorActuation.Read(ActorActuationFacts.owned(physical, location, Optional.of(binding), dead), policy)));
        assertFalse(captured.current(declaration), "an activity revocation fences even a delayed physical life projection");
        var deadBody = published.apply(new ActorBodyOwnerEvent(physical, UUID.randomUUID(), published.sequence(),
                new ActorBodyOwnerEvent.Observed(new ActorBodyDied(body, location.body(), location.condition().health(), Optional.empty(),
                        Optional.of(execution), "test:confirmed-death"))), new WorldBounds(-10, -10, 20, 20));
        current.set(Optional.of(new FrontierV3ActorActuation.Read(ActorActuationFacts.owned(physical,
                deadBody.body().location(), Optional.empty(), authority), policy)));
        assertFalse(captured.current(declaration), "physical death fences even a delayed activity projection");
        var unloaded = published.apply(new ActorBodyOwnerEvent(physical, UUID.randomUUID(), published.sequence(),
                new ActorBodyOwnerEvent.Observed(new ActorBodyUnloaded(body, location.body(), location.condition().health(), location.body(),
                        location.condition().health(), Optional.empty(), Optional.empty(), Optional.empty()))), new WorldBounds(-10, -10, 20, 20));
        var successorBody = presentBody(unloaded, 2); var nextBody = new ActorBodyId(actor, 2);
        var nextBinding = successorBody.body().require(nextBody);
        current.set(Optional.of(new FrontierV3ActorActuation.Read(ActorActuationFacts.owned(physical, location, Optional.of(nextBinding), authority), policy)));
        assertFalse(captured.current(declaration), "same activity cannot bless another body incarnation");
        var replacementPermit = new FrontierV3ActorActuation(new ActorActuationId(nextBody, execution), current::get);
        var replacementDeclaration = declaration.liveBody(declaration.owner(), 0, nextBody.physicalEpoch());
        assertTrue(replacementPermit.current(replacementDeclaration));
        var foreignWorld = new CanonicalOwnerId(new WorldId("frontier:foreign-actuator"), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        current.set(Optional.of(new FrontierV3ActorActuation.Read(ActorActuationFacts.owned(physical, location, Optional.empty(), authority), policy)));
        assertFalse(replacementPermit.current(replacementDeclaration), "an absent running binding grants no physical command");
        var active = authority;
        assertThrows(IllegalArgumentException.class, () -> ActorActuationFacts.owned(foreignWorld, location, Optional.of(binding), active));
        current.set(Optional.empty());
        assertFalse(replacementPermit.current(replacementDeclaration), "an unavailable owner cannot be replaced by a retained cached permission");
    }

    @Test void retainedOwnerGoalIsReadAgainWithoutGrantingAnotherActorsOrOwnersMovement() {
        var fixture = ownedActor(); var authority = fixture.authority(); var published = fixture.body();
        var actor = authority.owner().subject(); var execution = authority.current().orElseThrow().execution(); var id = new ActorBodyId(actor, 1);
        var original = new MovementOrder(execution.activityOwnerId(), actor, 1, 1, java.util.List.of(SurfaceAnchor.at(1, 64, 0)),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var replacement = new MovementOrder(execution.activityOwnerId(), actor, 2, 2, java.util.List.of(SurfaceAnchor.at(2, 64, 0)),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var goal = new AtomicReference<>(Optional.of(original));
        var navigation = (FrontierV3ActuationNavigation) java.lang.reflect.Proxy.newProxyInstance(
                FrontierV3ActuationNavigation.class.getClassLoader(), new Class<?>[]{FrontierV3ActuationNavigation.class},
                (proxy, method, arguments) -> {
                    if (!method.getName().equals("permitsActivityGoal")) throw new AssertionError("unexpected navigation read: " + method.getName());
                    return goal.get().filter(arguments[0]::equals).isPresent();
                });
        var facts = ActorActuationFacts.owned(published.body().owner(), published.body().location(), Optional.of(published.body().require(id)), authority);
        var current = new AtomicReference<>(Optional.of(new FrontierV3ActorActuation.Read(facts, navigation)));
        var permit = new FrontierV3ActorActuation(new ActorActuationId(id, execution), current::get);
        assertTrue(permit.currentActivityGoal(original));
        goal.set(Optional.of(replacement)); assertFalse(permit.currentActivityGoal(original)); assertTrue(permit.currentActivityGoal(replacement));
        goal.set(Optional.empty()); assertFalse(permit.currentActivityGoal(original)); assertFalse(permit.currentActivityGoal(replacement));
        for (var foreign : java.util.List.of(new MovementOrder(original.ownerId(), new io.farfrontier.palemirror.frontier.v3.api.SubjectId("resident:foreign"),
                1, 1, original.legalStations(), original.capability(), original.arrivalPolicy()),
                new MovementOrder(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("duty:foreign"), actor, 1, 1,
                        original.legalStations(), original.capability(), original.arrivalPolicy()))) {
            goal.set(Optional.of(foreign)); assertFalse(permit.currentActivityGoal(foreign), "a permissive owner policy cannot cross the captured actor or activity owner");
        }
        goal.set(Optional.of(original));
        var dead = authority.died(new ResidentDeathNotice(authority.owner(), published.body().owner(), 1, id));
        current.set(Optional.of(new FrontierV3ActorActuation.Read(ActorActuationFacts.owned(published.body().owner(), published.body().location(),
                Optional.of(published.body().require(id)), dead), navigation)));
        assertFalse(permit.currentActivityGoal(original));
        current.set(Optional.empty()); assertFalse(permit.currentActivityGoal(original));
    }

    private record OwnedActor(ResidentAuthorityState authority, ActorBodyOwnerState body) { }
    private static OwnedActor ownedActor() {
        var world = new WorldId("frontier:owned-actuator");
        var bootstrap = FrontierBootstrapper.create(world, 71L);
        var profile = HumanPopulation.initialProfile(bootstrap, bootstrap.settlements().getFirst().residents().getFirst(), 0);
        var actor = profile.id();
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var physical = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var initialBody = new ActorBodyOwnerState(new ActorBodyState(physical,
                ActorLocation.standingOn(SurfaceAnchor.at(0, 64, 0), ActorKind.RESIDENT,
                        io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var published = presentBody(initialBody, 1);
        var security = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, profile.settlementId());
        var combat = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.COMBAT, actor);
        var authority = ResidentAuthorityState.vacant(owner, java.util.Map.of(security, java.util.Set.of(ActorActivityKind.GUARD),
                combat, java.util.Set.of(ActorActivityKind.SAFETY)));
        var request = new ResidentAuthorityChange.Acquire(owner, new OwnerOperationId(security, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD,
                        new io.farfrontier.palemirror.frontier.v3.api.SubjectId("duty:owned-test"),
                        ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        authority = authority.withInitialProfile(profile).opened(request).completed();
        return new OwnedActor(authority, published);
    }

    private static ActorBodyOwnerState presentBody(ActorBodyOwnerState state, long epoch) {
        var owner = state.body().owner(); var id = new ActorBodyId(owner.subject(), epoch); var bounds = new WorldBounds(-10, -10, 20, 20);
        state = state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Prepared(id)), bounds);
        var at = state.body().location();
        return state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Observed(
                new ActorBodyPresent(id, at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), bounds);
    }

    @Test void canonicalOrIncompleteBodyMetadataCannotUseUnversionedNavigationBeforeItsFirstCapturedCommand() {
        var empty = new net.minecraft.nbt.CompoundTag();
        assertTrue(FrontierV3GoalNavigation.permitsUnmodeledNavigation(empty, false));
        assertFalse(FrontierV3GoalNavigation.permitsUnmodeledNavigation(empty, true));
        for (var key : java.util.List.of(FrontierV3ActorCarrierComposition.ACTOR_KEY, FrontierV3ActorCarrierComposition.KIND_KEY,
                FrontierV3ActorCarrierComposition.OWNER_KEY, FrontierV3ActorCarrierComposition.REPRESENTATION_KEY,
                FrontierV3ActorCarrierComposition.REVISION_KEY, FrontierV3ActorCarrierComposition.EPOCH_KEY,
                FrontierV3ActorBodyController.RESIDENCE_KEY)) {
            var partial = new net.minecraft.nbt.CompoundTag();
            partial.putBoolean(key, true); // Even an invalid field type cannot fall through to unmodeled motion.
            assertFalse(FrontierV3GoalNavigation.permitsUnmodeledNavigation(partial, false));
        }
    }
    @Test void migratedPhysicalCallersCannotIssueUnversionedNavigationOrBypassTheNavigatorWithStop() throws Exception {
        // Census of every compiled production class, not a list that can omit a new caller.
        for (var method : java.util.List.of("pursue", "pursueLocalFeetTarget", "pursueRetainedEdge", "stop")) {
            var unversioned = FrontierV3ActorCarrierCompositionTest.methodCallBoundaries(FrontierV3GoalNavigation.class,
                    method, descriptor -> !descriptor.contains("FrontierV3ActorActuation;"));
            assertEquals(method.equals("stop") ? java.util.Set.of(FrontierV3ControlledMobMotion.class.getName())
                    : java.util.Set.of(), unversioned, "production unversioned navigation: " + method);
        }
        assertEquals(java.util.Set.of(FrontierV3ControlledMobMotion.class.getName()),
                FrontierV3ActorCarrierCompositionTest.methodCallBoundaries(FrontierV3ControlledMobMotion.class, "stop"),
                "a family cannot stop a native path behind the shared owner");
        for (var method : java.util.List.of("moveToward", "moveWithinWorldBounds", "moveWithinEnvelope",
                "moveWithinSemanticEnvelope", "pursueRetainedCheckpoint", "pursueRetainedSemanticCheckpoint",
                "followContinuously", "tendCurrentCrop", "holdRetainedCheckpoint"))
            assertTrue(FrontierV3ActorCarrierCompositionTest.methodCallBoundaries(FrontierV3ControlledMobMotion.class, method)
                    .isEmpty(), "an active legacy actuator remains reachable: " + method);
        assertEquals(java.util.Set.of(FrontierV3GoalNavigation.class.getName()),
                FrontierV3ActorCarrierCompositionTest.methodCallBoundaries(FrontierV3RouteNavigation.class, "pursue"));
        // Entity-boundary continuation reuses the exact retained provider permission.
        assertEquals(java.util.Set.of(FrontierV3RouteNavigation.class.getName(), FrontierV3MinecraftGoalNavigation.class.getName()),
                FrontierV3ActorCarrierCompositionTest.methodCallBoundaries(FrontierV3MinecraftGoalNavigation.class, "pursue"));
        assertEquals(java.util.Set.of(FrontierV3GoalNavigation.class.getName()),
                FrontierV3ActorCarrierCompositionTest.methodCallBoundaries(FrontierV3MinecraftGoalNavigation.class, "advanceAtEntityBoundary"));
        assertEquals(java.util.Set.of(FrontierV3GoalNavigation.class.getName()),
                FrontierV3ActorCarrierCompositionTest.methodCallBoundaries(FrontierV3MinecraftGoalNavigation.class, "controls"));
        assertEquals(java.util.Set.of(FrontierV3GoalNavigation.class.getName(), FrontierV3RouteNavigation.class.getName(),
                FrontierV3MinecraftGoalNavigation.class.getName()),
                FrontierV3ActorCarrierCompositionTest.methodCallBoundaries(FrontierV3MinecraftGoalNavigation.class, "stop"));
    }

    @Test void physicalProviderCannotMintOrOmitTheNavigatorsCapturedPermission() throws Exception {
        assertTrue(FrontierV3GoalNavigation.ProviderPermission.class.isSealed());
        for (var permission : FrontierV3GoalNavigation.ProviderPermission.class.getPermittedSubclasses()) {
            for (var constructor : permission.getDeclaredConstructors())
                assertTrue(java.lang.reflect.Modifier.isPrivate(constructor.getModifiers()));
            assertEquals(java.util.Set.of(FrontierV3GoalNavigation.class.getName()),
                    FrontierV3ActorCarrierCompositionTest.methodCallBoundaries(permission, "<init>"),
                    "only common navigation can grant physical provider permission");
        }
        assertThrows(NullPointerException.class, () -> FrontierV3RouteNavigation.pursue(null, null, null, null));
        assertThrows(NullPointerException.class, () -> FrontierV3MinecraftGoalNavigation.pursue(
                null, null, null, null, null, null, true));
    }

}
