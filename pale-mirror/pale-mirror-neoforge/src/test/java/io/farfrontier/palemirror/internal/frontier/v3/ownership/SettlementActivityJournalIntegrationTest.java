package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import org.apache.pekko.actor.BootstrapSetup;
import org.apache.pekko.actor.setup.ActorSystemSetup;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

/** Actual household producer and PostgreSQL replay, including a stop queued during persistence. */
@EnabledIfEnvironmentVariable(named="PM_OWNER_JOURNAL_TEST_CONFIG", matches=".+")
@Timeout(60)
class SettlementActivityJournalIntegrationTest {
    @Test void queuedStopRetainsStarvationAndNutritionTogetherAndOldReviewCannotIntegrateAgain() throws Exception {
        var path = Path.of(System.getenv("PM_OWNER_JOURNAL_TEST_CONFIG"));
        assertTrue(path.isAbsolute() && Files.isRegularFile(path) && Files.size(path) <= 65536);
        var config = ConfigFactory.parseFile(path.toFile()).withFallback(PersistentOwnerRuntimeConfig.defaults(getClass().getClassLoader())).resolve();
        assertEquals("pekko.persistence.r2dbc.journal", config.getString("pekko.persistence.journal.plugin"));
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:household-starvation-journal"), 140);
        var home = bootstrap.settlements().getFirst(); var resident = home.residents().getFirst();
        var actor = resident.id(); var life = bootstrap.ruleset().residentLife(); var incarnation = UUID.randomUUID();
        var owner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home.id());
        var person = new SettlementActivityState.Person(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0),
                new ResidentStarvation(1, 1, 0), Optional.empty(), 0, Optional.empty());
        var seed = new SettlementActivityState(owner, 0, Map.of(actor, person), Optional.empty());
        var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                Map.of(owner, Set.of(ActorActivityKind.MEAL))).withInitialProfile(HumanPopulation.initialProfile(bootstrap, resident, 0));
        var body = new ActorBodyOwnerState(new ActorBodyState(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                ActorLocation.standingOn(new SurfaceAnchor(resident.home()), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var stock = ResourceStockState.fresh(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home.id()), FungibleResourceLedger.empty(),
                Map.of(owner, Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(List.of()));
        var input = new SettlementMealReview.Input(0, person, authority, body, stock, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, life.dayTicks());
        var first = start(config, incarnation, seed, life); SettlementActivityState saved;
        try {
            var pending = AskPattern.<PersistentSettlementActivity.Command, PersistentSettlementActivity.Receipt>ask(first,
                    reply -> new PersistentSettlementActivity.Review(input, reply), Duration.ofSeconds(10), first.scheduler()).toCompletableFuture();
            first.tell(OwnerStop.INSTANCE);
            first.getWhenTerminated().toCompletableFuture().get(15, TimeUnit.SECONDS);
            saved = pending.get(15, TimeUnit.SECONDS).state();
            assertEquals(1, saved.revision());
            assertEquals(new ResidentStarvation(101, 1, 0), saved.people().get(actor).starvation());
            assertEquals(life.dayTicks(), saved.people().get(actor).nutrition().lastEvaluatedTick());
            assertEquals(seed.stock(), saved.stock()); assertEquals(0, saved.people().get(actor).mealsConsumed());
        } finally { stop(first); }
        var recovered = start(config, incarnation, seed, life);
        try {
            var restored = AskPattern.<PersistentSettlementActivity.Command, PersistentSettlementActivity.Receipt>ask(recovered,
                    PersistentSettlementActivity.Read::new, Duration.ofSeconds(10), recovered.scheduler()).toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertEquals(saved, restored.state(), "fresh genesis cannot replace the actual persisted interval and condition");
            var duplicate = AskPattern.<PersistentSettlementActivity.Command, PersistentSettlementActivity.Receipt>ask(recovered,
                    reply -> new PersistentSettlementActivity.Review(input, reply), Duration.ofSeconds(10), recovered.scheduler()).toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertEquals(saved, duplicate.state(), "the same predecessor cannot accrue another day after recovery");
        } finally { stop(recovered); }
    }
    private ActorSystem<PersistentSettlementActivity.Command> start(Config config, UUID incarnation, SettlementActivityState seed, FrontierRuleset.ResidentLife life) {
        var behavior = Behaviors.<PersistentSettlementActivity.Command>setup(context -> {
            // These peers receive no mutation: an idle nutrition threshold borrows no stock or authority.
            var resident = context.spawnAnonymous(Behaviors.<PersistentResidentAuthority.Command>ignore());
            var stock = context.spawnAnonymous(Behaviors.<PersistentResourceStock.Command>ignore());
            var sink = context.spawnAnonymous(Behaviors.<PersistentSettlementActivity.Projection>ignore());
            return PersistentSettlementActivity.create(incarnation, seed, Set.of(), life, Map.of(seed.people().keySet().iterator().next(), resident), stock, Map.of(), sink);
        });
        return ActorSystem.create(behavior, "HouseholdIntervalJournalContract", ActorSystemSetup.create(
                BootstrapSetup.create().withClassloader(getClass().getClassLoader()).withConfig(config)));
    }
    private static void stop(ActorSystem<?> system) throws Exception {
        system.terminate(); system.getWhenTerminated().toCompletableFuture().get(15, TimeUnit.SECONDS);
    }
}
