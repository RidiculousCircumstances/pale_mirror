package io.farfrontier.palemirror.internal.frontier.v3;

import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.apache.pekko.actor.BootstrapSetup;
import org.apache.pekko.actor.setup.ActorSystemSetup;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Actual body owner and directory delivery; no native excavation or terrain-route claim. */
class FrontierV3MiningSupportAdmissionTest {
    @Test @Timeout(45)
    @EnabledIfEnvironmentVariable(named = "PM_OWNER_JOURNAL_TEST_CONFIG", matches = ".+")
    void aCutCannotOvertakeSentTravelAndACutFirstCannotQueueAConflictingBodyChange() throws Exception {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:mining-support-admission"), 71L);
        var config = ConfigFactory.parseFile(Path.of(System.getenv("PM_OWNER_JOURNAL_TEST_CONFIG")).toFile())
                .withFallback(PersistentOwnerRuntimeConfig.defaults(getClass().getClassLoader())).resolve();
        var holdDirectory = new AtomicBoolean();
        var held = new ArrayBlockingQueue<FrontierV3ResidentOwners.Command>(4096);
        var ready = new ArrayBlockingQueue<Integer>(4096);
        try (var rules = new ResidentAuthorityRules(2)) {
            var directory = Behaviors.intercept(() -> new BehaviorInterceptor<FrontierV3ResidentOwners.Command, FrontierV3ResidentOwners.Command>(FrontierV3ResidentOwners.Command.class) {
                @Override public Behavior<FrontierV3ResidentOwners.Command> aroundReceive(TypedActorContext<FrontierV3ResidentOwners.Command> context,
                        FrontierV3ResidentOwners.Command message, ReceiveTarget<FrontierV3ResidentOwners.Command> target) {
                    if (holdDirectory.get()) {
                        if (!held.offer(message)) throw new IllegalStateException("bounded delayed directory delivery overflow");
                        return Behaviors.same();
                    }
                    return target.apply(context, message);
                }
            }, FrontierV3ResidentOwners.create(UUID.randomUUID(), bootstrap, rules, () -> ready.offer(1)));
            var system = ActorSystem.create(directory, "MiningSupportAdmission", ActorSystemSetup.create(
                    BootstrapSetup.create().withClassloader(getClass().getClassLoader()).withConfig(config)));
            try {
                var actors = AskPattern.<FrontierV3ResidentOwners.Command, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle>>ask(system,
                        FrontierV3ResidentOwners.Open::new, Duration.ofSeconds(15), system.scheduler()).toCompletableFuture().get(18, TimeUnit.SECONDS);
                CompletableFuture.allOf(actors.values().stream().map(FrontierV3ResidentOwners.ResidentHandle::recovered)
                        .toArray(CompletableFuture[]::new)).get(15, TimeUnit.SECONDS);
                var person = actors.values().stream().filter(value -> value.declaration().profile().isPresent())
                        .sorted(Comparator.comparing(value -> value.declaration().id())).findFirst().orElseThrow();
                var controller = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, person.declaration().settlementId());
                var acquire = new ResidentAuthorityChange.Acquire(person.authorityId(),
                        new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                        new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, new SubjectId("test:support-walk"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                        ResidentAuthorityChange.Admission.VACANT, Optional.empty());
                var receipt = AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(person.authority(),
                        reply -> new PersistentResidentAuthority.Change(acquire, reply), Duration.ofSeconds(5), system.scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
                var grant = receipt.state().current().orElseThrow();
                assertEquals(acquire.successor(), grant.execution());
                var initial = person.bodyView().orElseThrow().state();
                var origin = initial.body().location().supportingSurface();
                var route = List.of(origin, origin.offset(1, 0, 0), origin.offset(2, 0, 0));
                var order = new MovementOrder(grant.execution().activityOwnerId(), person.bodyId().subject(), 1, 1,
                        List.of(route.getLast()), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
                var travel = new ActorBodyTravel(grant, new TimedKnownRoute(order, route, 100, 4, grant.execution().generation()),
                        new ActorBodyTravel.Vacancy(person.bodyId(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
                var cuts = new AtomicReference<>(Set.of(route.get(1).support()));
                var confirmation = new FrontierV3OwnedBodyConfirmation(person, system, () -> ready.offer(1), () -> ready.offer(1), bootstrap.bounds(),
                        candidate -> cuts.get().stream().noneMatch(source -> candidate.retainsSupport(source, 100)));
                assertFalse(confirmation.change(new CommandId("test:cut-first"), new ActorBodyOwnerEvent.TravelStarted(travel)));
                assertFalse(confirmation.pending(), "the protected source must reject admission before a body request is sent");
                var unchanged = AskPattern.<PersistentBodyOwner.Command, PersistentBodyOwner.Receipt>ask(person.body(),
                        PersistentBodyOwner.Read::new, Duration.ofSeconds(5), system.scheduler()).toCompletableFuture().get(8, TimeUnit.SECONDS);
                assertEquals(initial, unchanged.state());
                cuts.set(Set.of()); ready.clear(); holdDirectory.set(true);
                assertFalse(confirmation.change(new CommandId("test:travel-first"), new ActorBodyOwnerEvent.TravelStarted(travel)));
                assertTrue(confirmation.pending());
                assertEquals(initial, person.bodyView().orElseThrow().state(), "directory delivery is held, not fabricated as current");
                assertTrue(confirmation.retainsSupport(route.get(1).support(), 100), "sent travel already prevents a competing cut");
                await(() -> confirmation.current().orElseThrow().travel().isPresent(), ready);
                assertEquals(initial, person.bodyView().orElseThrow().state());
                var acknowledged = confirmation.published().orElseThrow();
                assertTrue(acknowledged.retainsSupport(route.get(1).support(), 104), "an acknowledgement ahead of the directory remains authoritative");
                assertTrue(ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(acknowledged)).retainsSupport(route.get(1).support(), 104));
                holdDirectory.set(false);
                for (FrontierV3ResidentOwners.Command message; (message = held.poll()) != null;) system.tell(message);
                await(() -> person.bodyView().orElseThrow().state().equals(acknowledged), ready);
            } finally {
                holdDirectory.set(false); system.terminate();
                system.getWhenTerminated().toCompletableFuture().get(10, TimeUnit.SECONDS);
            }
        }
    }
    private static void await(BooleanSupplier condition, BlockingQueue<Integer> ready) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!condition.getAsBoolean()) {
            long remaining = deadline - System.nanoTime();
            assertTrue(remaining > 0, "exact body continuation did not reach its expected publication");
            ready.poll(remaining, TimeUnit.NANOSECONDS);
        }
    }
}
