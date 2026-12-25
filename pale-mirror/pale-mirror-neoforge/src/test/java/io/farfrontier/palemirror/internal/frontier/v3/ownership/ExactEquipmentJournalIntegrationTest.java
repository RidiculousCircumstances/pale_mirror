package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import org.apache.pekko.actor.BootstrapSetup;
import org.apache.pekko.actor.setup.ActorSystemSetup;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real R2DBC journal discovery and recovery without replaying a bootstrap item catalogue; no game process. */
@EnabledIfEnvironmentVariable(named="PM_OWNER_JOURNAL_TEST_CONFIG",matches=".+")
@Timeout(60)
class ExactEquipmentJournalIntegrationTest {
    private record Lookup(ActorRef<List<ActorRef<PersistentExactEquipment.Command>>> reply) { }
    @Test void pagedDiscoveryRecoversAnUnlistedClaimAndDuplicateCreationCannotEraseIt() throws Exception {
        var path=Path.of(System.getenv("PM_OWNER_JOURNAL_TEST_CONFIG"));assertTrue(path.isAbsolute() && Files.isRegularFile(path) && Files.size(path)<=65536);
        var config=ConfigFactory.parseFile(path.toFile()).withFallback(PersistentOwnerRuntimeConfig.defaults(getClass().getClassLoader())).resolve();
        assertEquals("pekko.persistence.r2dbc.journal",config.getString("pekko.persistence.journal.plugin"));
        var world=ExactEquipmentOwnerRecoveryTest.registration();
        var first=ExactEquipmentOwnerRecoveryTest.fixture(world,"journal-one");var second=ExactEquipmentOwnerRecoveryTest.fixture(world,"journal-two");
        var foreign=ExactEquipmentOwnerRecoveryTest.fixture(ExactEquipmentOwnerRecoveryTest.registration(),"foreign");
        var creations=List.of(first.declaration(),second.declaration(),foreign.declaration());
        ExactEquipmentState saved;List<PersistentExactEquipment.StorageAddress> discovered;
        try(var rules=new ExactEquipmentRules(1)) {
            var initial=start(config,creations,List.of(),rules,new LinkedBlockingQueue<>());
            try {
                var actors=lookup(initial);var reply=ask(initial,actors.getFirst(),out->new PersistentExactEquipment.Change(first.claim(),out));
                assertEquals(PersistentExactEquipment.Status.COMPLETED,reply.status());saved=reply.state();
                // A read sent while the child is still initializing must be retained and answered afterwards.
                ask(initial,actors.get(1),PersistentExactEquipment.Read::new);ask(initial,actors.get(2),PersistentExactEquipment.Read::new);
                var page=PersistentExactEquipment.storedPage(initial,world,Optional.empty(),1).toCompletableFuture().get(10,TimeUnit.SECONDS);
                assertEquals(1,page.size());
                var next=PersistentExactEquipment.storedPage(initial,world,Optional.of(page.getFirst().persistenceId()),1).toCompletableFuture().get(10,TimeUnit.SECONDS);
                assertEquals(1,next.size());
                assertTrue(PersistentExactEquipment.storedPage(initial,world,Optional.of(next.getFirst().persistenceId()),1).toCompletableFuture().get(10,TimeUnit.SECONDS).isEmpty());
                discovered=new ArrayList<>(page);discovered.addAll(next);
                assertEquals(Set.of(PersistentExactEquipment.address(world,first.claim().target()),PersistentExactEquipment.address(world,second.claim().target())),Set.copyOf(discovered));
            }finally{stop(initial);}
            var publications=new LinkedBlockingQueue<PersistentExactEquipment.Recovered>();
            var recovered=start(config,List.of(),discovered,rules,publications);
            try {
                var actors=lookup(recovered);var reads=new HashMap<CanonicalOwnerId,ExactEquipmentState>();
                for(var actor:actors){var read=ask(recovered,actor,PersistentExactEquipment.Read::new);reads.put(read.state().owner(),read.state());}
                assertEquals(saved,reads.get(first.claim().target()),"storage addresses must load the recorded claim without an initial item supplied by the caller");
                var definitions=new HashMap<CanonicalOwnerId,ExactEquipmentOwnerRecord.Initialized>();
                for(int index=0;index<2;index++){var value=publications.poll(10,TimeUnit.SECONDS);assertNotNull(value);definitions.put(value.current().state().owner(),value.declaration());}
                assertEquals(first.declaration(),definitions.get(first.claim().target()));assertEquals(second.declaration(),definitions.get(second.claim().target()));
            }finally{stop(recovered);}
            var duplicate=start(config,List.of(first.declaration()),List.of(),rules,new LinkedBlockingQueue<>());
            try {
                var actor=lookup(duplicate).getFirst();var reply=ask(duplicate,actor,out->new PersistentExactEquipment.Change(first.claim(),out));
                assertEquals(saved,reply.state(),"an identical initialization and redelivered claim cannot replace recovered custody or append another claim");
            }finally{stop(duplicate);}
        }
    }
    private ActorSystem<Lookup> start(Config config,List<ExactEquipmentOwnerRecord.Initialized> initial,List<PersistentExactEquipment.StorageAddress> addresses,
            ExactEquipmentRules rules,BlockingQueue<PersistentExactEquipment.Recovered> publications) {
        var behavior=Behaviors.<Lookup>setup(context->{
            var sink=context.spawnAnonymous(Behaviors.<PersistentExactEquipment.Publication>receiveMessage(value->{
                if(value instanceof PersistentExactEquipment.Recovered recovered)publications.add(recovered);return Behaviors.same();
            }));
            var actors=new ArrayList<ActorRef<PersistentExactEquipment.Command>>();
            initial.forEach(value->actors.add(context.spawnAnonymous(PersistentExactEquipment.create(value,rules,sink))));
            addresses.forEach(value->actors.add(context.spawnAnonymous(PersistentExactEquipment.recover(value,rules,sink))));
            return Behaviors.receiveMessage(value->{value.reply().tell(List.copyOf(actors));return Behaviors.same();});
        });
        return ActorSystem.create(behavior,"ExactEquipmentJournalContract",ActorSystemSetup.create(BootstrapSetup.create().withClassloader(getClass().getClassLoader()).withConfig(config)));
    }
    private static List<ActorRef<PersistentExactEquipment.Command>> lookup(ActorSystem<Lookup> system)throws Exception {
        return AskPattern.<Lookup,List<ActorRef<PersistentExactEquipment.Command>>>ask(system,Lookup::new,Duration.ofSeconds(10),system.scheduler()).toCompletableFuture().get(15,TimeUnit.SECONDS);
    }
    private static PersistentExactEquipment.Receipt ask(ActorSystem<?> system,ActorRef<PersistentExactEquipment.Command> actor,
            java.util.function.Function<ActorRef<PersistentExactEquipment.Receipt>,PersistentExactEquipment.Command> command)throws Exception {
        return AskPattern.<PersistentExactEquipment.Command,PersistentExactEquipment.Receipt>ask(actor,command::apply,Duration.ofSeconds(10),system.scheduler()).toCompletableFuture().get(15,TimeUnit.SECONDS);
    }
    private static void stop(ActorSystem<?> system)throws Exception {system.terminate();system.getWhenTerminated().toCompletableFuture().get(15,TimeUnit.SECONDS);}
}
