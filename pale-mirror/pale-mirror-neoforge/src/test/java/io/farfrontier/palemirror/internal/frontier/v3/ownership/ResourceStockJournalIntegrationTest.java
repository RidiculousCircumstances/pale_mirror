package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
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

/** Explicit disposable PostgreSQL input; no Minecraft/client or in-memory journal substitute. */
@EnabledIfEnvironmentVariable(named="PM_OWNER_JOURNAL_TEST_CONFIG", matches=".+")
@Timeout(60)
class ResourceStockJournalIntegrationTest {
    @Test void stopQueuedImmediatelyAfterChangeRetainsTheActualPluginEventAcrossProcessHostRecovery() throws Exception {
        var path=Path.of(System.getenv("PM_OWNER_JOURNAL_TEST_CONFIG"));
        assertTrue(path.isAbsolute() && Files.isRegularFile(path) && Files.size(path)<=65536);
        var loader=getClass().getClassLoader();
        var config=ConfigFactory.parseFile(path.toFile()).withFallback(PersistentOwnerRuntimeConfig.defaults(loader)).resolve();
        assertEquals("pekko.persistence.r2dbc.journal",config.getString("pekko.persistence.journal.plugin"));
        assertEquals("pekko.persistence.r2dbc.snapshot",config.getString("pekko.persistence.snapshot-store.plugin"));
        assertEquals("postgres",config.getString("pekko.persistence.r2dbc.dialect"));
        var incarnation=UUID.randomUUID(); var world=new WorldId("test:stock-journal"); var home=new SubjectId("settlement:journal");
        var genesis=new ResourceStockGenesis(home,FungibleResourceLedger.empty(),List.of());
        var owner=genesis.initial(world).owner(); var security=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var actor=new SubjectId("resident:journal"); var duty=new SubjectId("guard:journal");
        var acquire=new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world,CanonicalOwnerId.Kind.ACTOR_EXECUTION,actor),
                new OwnerOperationId(security,OwnerOperationId.Kind.ACTIVITY_ACQUIRE,1),0,Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD,duty,ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT,Optional.empty());
        var borrow=new ResourceStockChange.Borrow(owner,new OwnerOperationId(security,OwnerOperationId.Kind.RESOURCE_BORROW,1),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.COMBAT,duty),new ResidentAuthorityState.Grant(acquire,acquire.successor()));
        try(var rules=new ResourceStockRules(1)) {
            var first=start(config,incarnation,genesis,world,rules);
            ResourceStockState saved;
            try {
                var pending=AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(first,
                        reply->new PersistentResourceStock.Change(borrow,reply),Duration.ofSeconds(10),first.scheduler()).toCompletableFuture();
                // Do not wait for persistence before asking the owner to stop.
                // A forced context.stop/system termination could lose this queued write.
                first.tell(OwnerStop.INSTANCE);
                first.getWhenTerminated().toCompletableFuture().get(15,TimeUnit.SECONDS);
                var receipt=pending.get(15,TimeUnit.SECONDS);
                assertEquals(PersistentResourceStock.Status.CURRENT,receipt.status());saved=receipt.state();
                assertEquals(1,saved.revision()); assertEquals(borrow,saved.access().get(borrow.client()));
            } finally { stop(first); }
            var recovered=start(config,incarnation,genesis,world,rules);
            try {
                var receipt=AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(recovered,
                        PersistentResourceStock.Read::new,Duration.ofSeconds(10),recovered.scheduler()).toCompletableFuture().get(15,TimeUnit.SECONDS);
                assertEquals(saved,receipt.state(),"fresh genesis cannot stand in for actual plugin replay");
                var duplicate=AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(recovered,
                        reply->new PersistentResourceStock.Change(borrow,reply),Duration.ofSeconds(10),recovered.scheduler()).toCompletableFuture().get(15,TimeUnit.SECONDS);
                assertEquals(saved,duplicate.state(),"replayed request cannot append a second grant");
            } finally { stop(recovered); }
        }
    }
    private ActorSystem<PersistentResourceStock.Command> start(Config config,UUID incarnation,ResourceStockGenesis genesis,WorldId world,ResourceStockRules rules) {
        var behavior=Behaviors.<PersistentResourceStock.Command>setup(context->PersistentResourceStock.create(incarnation,genesis,world,rules,FrontierRulesets.production().production(),FrontierRulesets.production().workCatalog(),
                context.spawn(Behaviors.<PersistentResourceStock.Projection>ignore(),"publications")));
        var setup=ActorSystemSetup.create(BootstrapSetup.create().withClassloader(getClass().getClassLoader()).withConfig(config));
        return ActorSystem.create(behavior,"StockJournalContract",setup);
    }
    private static void stop(ActorSystem<?> system) throws Exception { system.terminate();system.getWhenTerminated().toCompletableFuture().get(15,TimeUnit.SECONDS); }
}
