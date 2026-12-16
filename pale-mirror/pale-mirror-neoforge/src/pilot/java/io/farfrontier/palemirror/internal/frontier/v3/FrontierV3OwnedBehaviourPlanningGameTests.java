package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutine;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentBehaviourState.*;

@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3OwnedBehaviourPlanningGameTests {
    @GameTest(batch = "pm-frontier-v3-scene-safety", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20000)
    public static void addressedRouteCompletionAdvancesTheRetainedSafetyCursorAndItsCurrentOwner(GameTestHelper helper) {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:owned-safety-route"), 140);
        var geometry = FrontierWorldState.initial(bootstrap); var home = bootstrap.settlements().getFirst();
        var profile = HumanPopulation.initialProfile(bootstrap, home.residents().getFirst(), 0); var actor = profile.id();
        var origin = new SurfaceAnchor(home.anchor().offset(40, 0, 0));
        var cells = new LinkedHashMap<BlockPosition, NavigationObservation>();
        for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) {
            cells.put(origin.support().offset(x, 0, z), NavigationObservation.known(NavigationCell.SOLID));
            for (int y = 1; y <= 3; y++) cells.put(origin.support().offset(x, y, z), NavigationObservation.known(NavigationCell.AIR));
        }
        var observations = new ArrayList<>(cells.entrySet());
        for (int offset = 0; offset < observations.size(); offset += 128) {
            var portion = new LinkedHashMap<BlockPosition, NavigationObservation>();
            observations.subList(offset, Math.min(offset + 128, observations.size())).forEach(entry -> portion.put(entry.getKey(), entry.getValue()));
            geometry = new NavigationGeometryObserved(geometry.navigationGeometry().revision(), portion).apply(geometry, NavigationGeometryObserved.OWNER);
        }
        var world = geometry;
        var controller = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR, home.id());
        var personOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var authority = ResidentAuthorityState.vacant(personOwner, Map.of(controller, Set.of(ActorActivityKind.SAFETY))).withInitialProfile(profile);
        var acquire = new ResidentAuthorityChange.Acquire(personOwner, new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.SAFETY, new SubjectId("claim:owned-safety"),
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.SAFETY).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        authority = authority.opened(acquire).completed();
        var location = ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
        var facts = new ActorActuationFacts(bootstrap.worldId(), actor, location, Optional.empty(), Optional.of(acquire.successor()), true);
        var threat = new Threat(new CommandId("harm:owned-safety"), new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home.id()),
                1, new ActorBodyId(actor, 1), new CombatTarget(CombatTarget.Kind.PLAYER, UUID.randomUUID(), "minecraft:overworld"),
                origin, Optional.of(origin.offset(1, 0, 0)), 1000, 2000);
        var input = new FrontierV3OwnedBehaviourPlanning.Input(world, controller, authority, facts, Purpose.SAFETY,
                ResidentRoutine.Kind.STROLL, Optional.of(threat), Set.of(), List.of());
        var signals = new java.util.concurrent.atomic.AtomicInteger(); var planning = new FrontierV3OwnedBehaviourPlanning(signals::incrementAndGet);
        var currentAuthority = authority;
        var calculations = new FrontierV3ResidentCalculations(bootstrap.worldId().value(), 1);
        var environment = new FrontierV3ResidentEnvironment(() -> world, ignored -> true, calculations, null);
        var closed = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable close = () -> { if (closed.compareAndSet(false, true)) { planning.clear(); environment.close(); } };
        try { FrontierV3ResidentNavigation.start(environment, signals::incrementAndGet); }
        catch (RuntimeException | Error failure) { close.run(); throw failure; }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        class Observation implements Runnable {
            boolean awaitedRoute; int waitSignals;
            public void run() {
                if (closed.get()) return;
                try {
                    helper.assertTrue(System.nanoTime() < deadline && helper.getTick() < 19999,
                            "route continuation must finish within the real-time hang bound: " + planning.diagnostic());
                    FrontierV3ResidentNavigation.beginTurn(environment, helper.getTick() + 1001);
                    FrontierV3ResidentNavigation.resume(environment);
                    var selected = planning.advance(environment, input, 1001).orElse(null);
                    if (Boolean.TRUE.equals(planning.diagnostic().get("waitingNative")) && !awaitedRoute) {
                        awaitedRoute = true; waitSignals = signals.get();
                    }
                    if (selected == null) { helper.runAfterDelay(1, this); return; }
                    helper.assertTrue(awaitedRoute, "the fixture must reach a real asynchronous route wait");
                    helper.assertTrue(signals.get() > waitSignals, "an actual ready callback must reach the waiting consumer");
                    helper.assertTrue(origin.equals(selected.routeHint().origin()) && !origin.equals(selected.target()), "the same origin advances to a real escape");
                    helper.assertTrue(EvasionDestinations.distance(selected.target(), threat.visibleTarget().orElseThrow()) > 2, "the selected destination is farther from the observed threat");
                    var bodyOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
                    var body = new ActorBodyOwnerState(new ActorBodyState(bodyOwner, location, FencedRecoveryState.empty()), Optional.empty());
                    var job = new Job(Purpose.SAFETY, Optional.empty(), acquire, origin, origin, Phase.SELECTING, 1000, 1000, 1, Optional.empty(), Optional.empty());
                    var state = new ResidentBehaviourState(controller, 1, Set.of(actor), Map.of(actor, job), Map.of(actor, threat), Map.of(), 1);
                    var review = new ResidentBehaviourReview.Input(new ResidentBehaviourReview.Person(currentAuthority, body, Optional.empty(), Optional.empty()),
                            Optional.empty(), Optional.of(selected.target()), false, Optional.empty(), Optional.empty(), Set.of(), 1001,
                            Optional.of(selected.routeHint()), Optional.empty());
                    var advanced = ResidentBehaviourReview.review(state, bootstrap.ruleset().residentLife().routines(), bootstrap.ruleset().evasion(), review).orElseThrow().apply(state);
                    helper.assertTrue(advanced.jobs().get(actor).phase() == Phase.WALKING && advanced.jobs().get(actor).admission().successor().equals(acquire.successor()),
                            "the current owner must accept the completed route under its original execution");
                    helper.assertFalse(world.actorLocations().containsKey(actor), "the fixture cannot create an aggregate resident");
                    close.run(); helper.succeed();
                } catch (RuntimeException | Error failure) { close.run(); throw failure; }
            }
        }
        new Observation().run();
    }
}
