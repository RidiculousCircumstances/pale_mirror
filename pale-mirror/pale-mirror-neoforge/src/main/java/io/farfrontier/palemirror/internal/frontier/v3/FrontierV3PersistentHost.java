package io.farfrontier.palemirror.internal.frontier.v3;

import com.typesafe.config.ConfigFactory;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.BootstrapSetup;
import org.apache.pekko.actor.setup.ActorSystemSetup;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.pattern.Patterns;

/** Ordinary-world persistent host lifecycle. Native admission cannot precede the exact PG registration and native routing witness. */
final class FrontierV3PersistentHost implements AutoCloseable {
    static final String CONFIG_PROPERTY = "pale_mirror.frontier_v3.persistence.config";
    enum Phase { HASHING_GENESIS, NATIVE_ADDRESS, DATABASE_REGISTRATION, NATIVE_CONFIRMATION, REGISTERED, FAILED, STOPPED }
    private record Start(WorldRegistration declaration, ActorRef<ActorRef<PersistentWorldRegistration.Command>> reply) { }
    private final ServerLevel level;
    private final FrontierV3WorldGenesis.Prepared genesis;
    private final ActorSystem<Start> system;
    private final CompletableFuture<String> digest;
    private Phase phase = Phase.HASHING_GENESIS;
    private FrontierV3WorldNamespace namespace;
    private FrontierV3WorldNamespace.Stamp stamp;
    private CompletableFuture<Long> nativeWrite;
    private CompletableFuture<PersistentWorldRegistration.Receipt> registration;
    private Throwable failure;
    private boolean hostAdmitted;

    FrontierV3PersistentHost(ServerLevel level, FrontierV3WorldGenesis.Prepared genesis) {
        this.level = Objects.requireNonNull(level); this.genesis = Objects.requireNonNull(genesis);
        var path = Path.of(System.getProperty(CONFIG_PROPERTY, "config/pale-mirror-persistence.conf")).toAbsolutePath().normalize();
        try {
            if (!Files.isRegularFile(path) || Files.size(path) > 65536) throw new IllegalStateException("persistent host requires a bounded PostgreSQL config file: " + path);
        } catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
        var loader = FrontierV3PersistentHost.class.getClassLoader();
        var config = ConfigFactory.parseFile(path.toFile()).withFallback(PersistentOwnerRuntimeConfig.defaults(loader)).resolve();
        if (!config.getString("pekko.persistence.journal.plugin").equals("pekko.persistence.r2dbc.journal")
                || !config.getString("pekko.persistence.snapshot-store.plugin").equals("pekko.persistence.r2dbc.snapshot")
                || !config.getString("pekko.persistence.r2dbc.dialect").equals("postgres"))
            throw new IllegalArgumentException("persistent host requires its declared PostgreSQL/R2DBC plugins");
        var setup = ActorSystemSetup.create(BootstrapSetup.create().withClassloader(loader).withConfig(config));
        var root = Behaviors.<Start>receive((context, command) -> {
            var child = context.spawn(PersistentWorldRegistration.create(command.declaration()), "world-registration");
            context.watch(child); command.reply().tell(child);
            return Behaviors.receive(Start.class).onMessage(Start.class, repeated -> {
                throw new IllegalStateException("persistent host registration started twice");
            }).onSignal(Terminated.class, stopped -> {
                throw new IllegalStateException("persistent world registration owner stopped");
            }).build();
        });
        system = ActorSystem.create(root, "PM-WorldHost", setup);
        // Pure immutable hashing stays off the Minecraft thread. It accesses no level or mutable world state.
        digest = CompletableFuture.supplyAsync(genesis.bootstrap()::canonicalSha256, system.executionContext());
    }
    Phase phase() { return phase; }
    Optional<Throwable> failure() { return Optional.ofNullable(failure); }
    boolean advance() {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("host lifecycle outside Minecraft thread");
        try {
            if (phase != Phase.STOPPED && phase != Phase.FAILED && system.getWhenTerminated().toCompletableFuture().isDone())
                throw new IllegalStateException("persistent world host terminated unexpectedly");
            switch (phase) {
                case HASHING_GENESIS -> {
                    if (!digest.isDone()) return false;
                    var owner = new CanonicalOwnerId(genesis.bootstrap().worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:root"));
                    namespace = FrontierV3WorldNamespace.get(level);
                    stamp = namespace.open(level, owner, genesis.bootstrap().seed(), digest.join());
                    nativeWrite = namespace.persistAsync(level); phase = Phase.NATIVE_ADDRESS;
                }
                case NATIVE_ADDRESS -> {
                    if (!nativeWrite.isDone()) return false; nativeWrite.join();
                    var address = stamp; var declaration = address.declaration();
                    var ref = AskPattern.<Start, ActorRef<PersistentWorldRegistration.Command>>ask(system,
                            reply -> new Start(declaration, reply), Duration.ofSeconds(10), system.scheduler());
                    registration = ref.thenCompose(actor -> Patterns.retry(() -> AskPattern.<PersistentWorldRegistration.Command, PersistentWorldRegistration.Receipt>ask(
                            actor, PersistentWorldRegistration.Read::new, Duration.ofSeconds(10), system.scheduler()), 2, Duration.ofMillis(100), system)
                            .thenCompose(current -> {
                                if (current.registration().isPresent()) return CompletableFuture.completedFuture(current);
                                if (address.registered()) return CompletableFuture.failedFuture(new IllegalStateException("PostgreSQL lost a previously acknowledged world registration"));
                                return Patterns.retry(() -> AskPattern.<PersistentWorldRegistration.Command, PersistentWorldRegistration.Receipt>ask(actor,
                                        reply -> new PersistentWorldRegistration.Register(declaration, reply), Duration.ofSeconds(10), system.scheduler()),
                                        2, Duration.ofMillis(100), system);
                            })).toCompletableFuture();
                    phase = Phase.DATABASE_REGISTRATION;
                }
                case DATABASE_REGISTRATION -> {
                    if (!registration.isDone()) return false;
                    var receipt = registration.join();
                    if (receipt.status() != PersistentWorldRegistration.Status.REGISTERED || !receipt.registration().equals(Optional.of(stamp.declaration())))
                        throw new IllegalStateException("PostgreSQL registration conflicts with the exact native world");
                    namespace.registered(stamp.declaration()); nativeWrite = namespace.persistAsync(level); phase = Phase.NATIVE_CONFIRMATION;
                }
                case NATIVE_CONFIRMATION -> {
                    if (!nativeWrite.isDone()) return false; nativeWrite.join(); phase = Phase.REGISTERED; return true;
                }
                case REGISTERED -> { return true; }
                case FAILED, STOPPED -> { return false; }
            }
            return false;
        } catch (RuntimeException error) {
            failure = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
            phase = Phase.FAILED; system.terminate(); return false;
        }
    }
    boolean claimRegisteredHost() {
        if (phase != Phase.REGISTERED || hostAdmitted) return false;
        hostAdmitted = true; return true;
    }
    void fail(Throwable error) { failure = Objects.requireNonNull(error); phase = Phase.FAILED; system.terminate(); }
    UUID incarnation() { if (stamp == null) throw new IllegalStateException("world namespace not ready"); return stamp.declaration().incarnation(); }
    @Override public void close() { phase = Phase.STOPPED; digest.cancel(false); system.terminate(); }
}
