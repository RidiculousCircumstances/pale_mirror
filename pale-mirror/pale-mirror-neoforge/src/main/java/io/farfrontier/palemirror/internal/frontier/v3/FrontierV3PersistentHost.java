package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.EconomicLedger;
import io.farfrontier.palemirror.frontier.v3.model.ResidentNutrition;
import io.farfrontier.palemirror.frontier.v3.model.OwnedActorDeclaration;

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
    enum Phase { HASHING_GENESIS, DATABASE_REGISTRATION, RESIDENT_RULES, RESIDENT_OWNERS, SECURITY_OWNERS, REGISTERED, FAILED, STOPPED }
    private sealed interface Command permits Start,Stop,ChildStopped,OpenResidents,OpenSecurity,AdmitEquipment,EquipmentDelivered { }
    private record Stop(CompletableFuture<Void> completed) implements Command { }
    private record ChildStopped(ActorRef<?> child) implements Command { }
    private record Start(WorldRegistration declaration, ActorRef<ActorRef<PersistentWorldRegistration.Command>> reply) implements Command { }
    private record OpenResidents(ResidentAuthorityRules rules, ActorRef<Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle>> reply) implements Command { }
    private record OpenSecurity(FrontierV3SecurityOwners.Rules rules, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents,
            ActorRef<FrontierV3SecurityOwners.Bindings> reply) implements Command { }
    private record AdmitEquipment(ExactEquipmentOwnerRecord.Initialized declaration,CompletableFuture<FrontierV3SecurityOwners.CreationReceipt> reply) implements Command { }
    private record EquipmentDelivered(FrontierV3SecurityOwners.CreationReceipt receipt) implements Command { }
    private record PendingEquipment(ExactEquipmentOwnerRecord.Initialized declaration,Set<CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>> replies) { }
    private final CompletableFuture<FrontierV3SecurityOwners.Rules> securityRules;
    private CompletableFuture<FrontierV3SecurityOwners.Bindings> securityBindings;
    private FrontierV3ResidentSecurity security;
    private FrontierV3ResidentEconomy economy;
    private FrontierV3ResidentBodyActivities bodyActivities;
    private FrontierV3OwnedCourtesy courtesy;
    private final ServerLevel level;
    private final FrontierV3WorldGenesis.Prepared genesis;
    private final ActorSystem<Command> system;
    private final String database;
    private final CompletableFuture<Void> ownersStopped = new CompletableFuture<>();
    private final CompletableFuture<String> digest;
    private final CompletableFuture<ResidentAuthorityRules> residentRules;
    private CompletableFuture<Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle>> residentBindings;
    private Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents = Map.of();
    private Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors = Map.of();
    private FrontierV3ResidentBodies bodies;
    private FrontierV3OwnedResourceObservation stockObservation;
    private FrontierV3ObservedEquipment equipmentIngress;
    private FrontierV3PlayerInformation playerInformation;
    private FrontierV3OwnedStockNative stockNative;
    private FrontierV3OwnedExactPickup exactPickup;
    private FrontierV3OwnedExactToss exactToss;
    private FrontierV3OwnedExactGroundLoss exactLoss;
    private FrontierV3OwnedExactMenuMove exactMenuMove;
    private final FrontierV3InitialSourceContent initialContent;
    private FrontierV3Observatory observatory;
    private final UUID processInstance = UUID.randomUUID();
    UUID processInstance() { return processInstance; }
    private final CompletableFuture<Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle>> ownerAddresses = new CompletableFuture<>();
    private volatile Runnable ready = () -> { };
    private final FrontierV3ReadyTurn nativeReady;
    private long lastNativeAllowance;
    private final FrontierV3PhysicalPass nativePass = new FrontierV3PhysicalPass(System::nanoTime);
    private final FrontierV3PerformanceMetrics metrics = new FrontierV3PerformanceMetrics();
    private FrontierV3ResidentEnvironment environment;
    private FrontierV3ResidentWorldContent content;
    private boolean nativeRunning;
    private record NativeService(String name, Runnable action, Optional<Runnable> continuation) {
        NativeService(String name, Runnable action) { this(name, action, Optional.empty()); }
    }
    private final List<NativeService> nativeServices;
    private final CompletableFuture<FrontierV3OwnedStockSources> stockSourceAddress = new CompletableFuture<>();
    private final CompletableFuture<FrontierV3OwnedFieldSources> fieldSourceAddress = new CompletableFuture<>();
    private final CompletableFuture<FrontierV3OwnedMiningSources> miningSourceAddress = new CompletableFuture<>();
    CompletableFuture<FrontierV3OwnedMiningSources> miningSources() { return miningSourceAddress; }
    private final CompletableFuture<FrontierV3OwnedForestrySources> forestrySourceAddress = new CompletableFuture<>();
    CompletableFuture<FrontierV3OwnedForestrySources> forestrySources() { return forestrySourceAddress; }
    CompletableFuture<FrontierV3OwnedFieldSources> fieldSources() { return fieldSourceAddress; }
    CompletableFuture<FrontierV3OwnedStockSources> stockSources() { return stockSourceAddress; }

    /** Called on the native load executor. Do not infer an empty catalogue
     * before recovery; afterwards use the same live indices as source restore. */
    boolean requiresNativeSourceImage(net.minecraft.world.level.ChunkPos column) {
        if (phase != Phase.REGISTERED || !fieldSourceAddress.isDone() || !forestrySourceAddress.isDone() || !miningSourceAddress.isDone()
                || fieldSourceAddress.isCompletedExceptionally() || forestrySourceAddress.isCompletedExceptionally() || miningSourceAddress.isCompletedExceptionally())
            return true;
        var bindings = securityBindings.join();
        return bindings.fieldColumns().containsKey(new io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout.ChunkColumn(column.x, column.z))
                || bindings.forestColumns().containsKey(new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestRegion(column.x, column.z))
                || bindings.miningColumns().containsKey(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionGeometryIndex.Chunk(column.x, column.z));
    }
    void sourceChunkChanged(net.minecraft.world.level.ChunkPos column) {
        if (initialContent.changed(column)) ready.run();
    }
    private final FrontierV3NativeSourceReadiness sourceReadiness = new FrontierV3NativeSourceReadiness();
    FrontierV3NativeSourceReadiness sourceReadiness() { return sourceReadiness; }
    private static FrontierV3PhysicalTransitionBudget nativeBudget() {
        return new FrontierV3PhysicalTransitionBudget(1_000_000L, System::nanoTime);
    }

    private FrontierV3PhysicalTransitionBudget remainingNativeBudget() {
        long allowance = (long) (io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.RUNTIME_BUDGET_MILLIS.get() * 1_000_000D);
        return FrontierV3PhysicalTransitionBudget.shared(allowance, nativePass::elapsed);
    }

    private Phase phase = Phase.HASHING_GENESIS;
    private FrontierV3WorldNamespace namespace;
    private FrontierV3WorldNamespace.Stamp stamp;
    private CompletableFuture<PersistentWorldRegistration.Receipt> registration;
    private Throwable failure;
    private boolean hostAdmitted;

    FrontierV3PersistentHost(ServerLevel level, FrontierV3WorldGenesis.Prepared genesis) { this(level, genesis, List.of()); }
    FrontierV3PersistentHost(ServerLevel level, FrontierV3WorldGenesis.Prepared genesis, List<ExactEquipmentGenesis> equipment) {
        this(level,genesis,equipment,List.of());
    }
    FrontierV3PersistentHost(ServerLevel level, FrontierV3WorldGenesis.Prepared genesis, List<ExactEquipmentGenesis> equipment,List<ResourceStockGenesis> stock) {
        this(level, genesis, equipment, stock, EconomicLedger.bootstrap(genesis.bootstrap()), Map.of());
    }
    FrontierV3PersistentHost(ServerLevel level, FrontierV3WorldGenesis.Prepared genesis, List<ExactEquipmentGenesis> equipment, List<ResourceStockGenesis> stock,
            EconomicLedger finance, Map<SubjectId, ResidentNutrition> nutrition) {
        FrontierV3LibraryLogging.configure();
        var initialNutrition = Map.copyOf(nutrition);
        var people = genesis.bootstrap().settlements().stream().flatMap(home -> home.residents().stream()).map(person -> person.id()).collect(java.util.stream.Collectors.toSet());
        if (!people.containsAll(initialNutrition.keySet()) || initialNutrition.values().stream().anyMatch(value -> value.lastEvaluatedTick() != 0
                || value.fractionalProgress() != 0 || value.satietyUnits() > genesis.bootstrap().ruleset().residentLife().satietyCapacityUnits()))
            throw new IllegalArgumentException("initial nutrition must name declared people and a bounded fresh stomach");
        var ordinary = EconomicLedger.bootstrap(genesis.bootstrap());
        if (!finance.accounts().keySet().equals(ordinary.accounts().keySet()) || !finance.reservations().isEmpty()
                || finance.accounts().values().stream().anyMatch(account -> account.ownerKind() != ordinary.require(account.ownerId()).ownerKind()
                    || account.status() != ordinary.require(account.ownerId()).status() || !account.creditLimit().equals(ordinary.require(account.ownerId()).creditLimit())))
            throw new IllegalArgumentException("finite initial finance changed declared owners or contains active commitments");
        var declaredEquipment = List.copyOf(equipment);
        var declaredStock=List.copyOf(stock);
        this.level = Objects.requireNonNull(level); this.genesis = Objects.requireNonNull(genesis);
        initialContent = new FrontierV3InitialSourceContent(level, genesis.bootstrap().worldId(), declaredEquipment, declaredStock);
        nativeReady = new FrontierV3ReadyTurn(genesis.bootstrap().worldId().value(),
                task -> level.getServer().tell(new net.minecraft.server.TickTask(level.getServer().getTickCount(), task)), this::tickNative);
        ready = nativeReady::signal;
        nativeServices = List.of(
            new NativeService("bodies", () -> { FrontierV3NativeBodyResidence.restore(level);
                bodies.advance(level, environment, nativeBudget(), 16); },
                Optional.of(() -> bodies.resumeReady(level, environment, nativeBudget()))),
            new NativeService("source-headers", () -> { equipmentIngress.admitSourceHeaders(level, nativeBudget()); exactMenuMove.admitSourceHeaders(level, nativeBudget(), 8); }),
            new NativeService("initial-content", () -> initialContent.advance(level, nativeBudget(), 8)),
            new NativeService("player-inputs", () -> FrontierV3PlayerNativeInputs.tick(level)),
            new NativeService("stock-observation", () -> { equipmentIngress.advance(level, nativeBudget()); stockObservation.advance(level, nativeBudget(), 4); }),
            new NativeService("stock-effects", () -> stockNative.advance(level, nativeBudget(), 8)),
            new NativeService("toss", () -> exactToss.advance(level, nativeBudget(), 8)),
            new NativeService("menu-move", () -> exactMenuMove.advance(level, nativeBudget(), 8)),
            new NativeService("ground-loss", () -> exactLoss.advance(level, nativeBudget(), 8)),
            new NativeService("pickup", () -> exactPickup.advance(level, nativeBudget(), 8)),
            new NativeService("security", () -> { FrontierV3ConfirmedNativeEvent.tickIndependent(level); security.tick(level, environment); }),
            new NativeService("economy/current", () -> economy.resumeActivities(level, environment, remainingNativeBudget()),
                    Optional.of(() -> economy.resumeActivities(level, environment, remainingNativeBudget()))),
            new NativeService("economy", () -> economy.tick(level, environment, remainingNativeBudget()), Optional.of(() -> economy.resumeReady(level, environment, remainingNativeBudget()))),
            new NativeService("courtesy", () -> courtesy.tick(level, environment, nativeBudget())),
            new NativeService("observatory", () -> { if (observatory != null) observatory.tick(level.getGameTime()); }));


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
        var snapshots = config.getConfig("pekko.persistence.r2dbc.snapshot")
                .withFallback(config.getConfig("pekko.persistence.snapshot-store-plugin-fallback"));
        if (snapshots.getBoolean("snapshot-is-optional"))
            throw new IllegalArgumentException("persistent host must load stored snapshots after event retention");
        database = config.getString("pekko.persistence.r2dbc.connection-factory.database");
        var setup = ActorSystemSetup.create(BootstrapSetup.create().withClassloader(loader).withConfig(config));
        var surveyDirectory = level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("frontier-v3").resolve("economic-surveys");
        var root = Behaviors.<Command>setup(context -> {
            var pendingEquipment=new HashMap<CanonicalOwnerId,PendingEquipment>();
            var equipmentReplies=context.messageAdapter(FrontierV3SecurityOwners.CreationReceipt.class,EquipmentDelivered::new);
            return Behaviors.receive(Command.class).onMessage(Stop.class, stop -> stopChildren(context, stop)).onMessage(Start.class, command -> {
            var child = context.spawn(PersistentWorldRegistration.create(command.declaration()), "world-registration");
            context.watch(child); command.reply().tell(child);
            return Behaviors.receive(Command.class).onMessage(Stop.class, stop -> stopChildren(context, stop)).onMessage(Start.class, repeated -> {
                throw new IllegalStateException("persistent host registration started twice");
            }).onMessage(OpenResidents.class, open -> {
                if (context.getChild("residents").isPresent()) throw new IllegalStateException("resident owners opened twice");
                var directory = context.spawn(FrontierV3ResidentOwners.create(command.declaration().incarnation(), genesis.bootstrap(), open.rules(), () -> ready.run()), "residents");
                context.watch(directory); directory.tell(new FrontierV3ResidentOwners.Open(open.reply())); return Behaviors.same();
            }).onMessage(OpenSecurity.class, open -> {
                if (context.getChild("security").isPresent()) throw new IllegalStateException("security owners opened twice");
                var directory = context.spawn(FrontierV3SecurityOwners.create(command.declaration(), genesis.bootstrap(), open.residents(), declaredEquipment, declaredStock, finance, initialNutrition, open.rules(), () -> ready.run(),
                        context.getChild("residents").orElseThrow().unsafeUpcast(), surveyDirectory.resolve(command.declaration().incarnation().toString())), "security");
                context.watch(directory); directory.tell(new FrontierV3SecurityOwners.Open(open.reply())); return Behaviors.same();
            }).onMessage(AdmitEquipment.class,admit->{
                if(!admit.declaration().world().equals(command.declaration()))throw new IllegalArgumentException("equipment creation belongs to another world registration");
                var owner=admit.declaration().initial().owner();var pending=pendingEquipment.get(owner);
                if(pending!=null) {
                    if(!pending.declaration().equals(admit.declaration()))throw new IllegalArgumentException("equipment creation changed while awaiting its owner");
                    pending.replies().add(admit.reply());return Behaviors.same();
                }
                var replies=new HashSet<CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>>();replies.add(admit.reply());
                pendingEquipment.put(owner,new PendingEquipment(admit.declaration(),replies));
                context.getChild("security").orElseThrow().<FrontierV3SecurityOwners.Command>unsafeUpcast().tell(
                        new FrontierV3SecurityOwners.AdmitEquipment(admit.declaration(),equipmentReplies));return Behaviors.same();
            }).onMessage(EquipmentDelivered.class,delivered->{
                var receipt=delivered.receipt();var pending=pendingEquipment.remove(receipt.declaration().initial().owner());
                if(pending==null || !pending.declaration().equals(receipt.declaration()))throw new IllegalStateException("unsolicited or changed equipment owner acknowledgement");
                pending.replies().forEach(reply->reply.complete(receipt));return Behaviors.same();
            }).onSignal(Terminated.class, stopped -> {
                throw new IllegalStateException("persistent world registration or resident routing owner stopped");
            }).build();
        }).build();
        });
        system = ActorSystem.create(root, "PM-WorldHost", setup);
        org.apache.pekko.actor.CoordinatedShutdown.get(system).addTask(
                org.apache.pekko.actor.CoordinatedShutdown.PhaseBeforeServiceUnbind(), "persistent-owners", () -> {
                    system.tell(new Stop(ownersStopped));
                    return ownersStopped.thenApply(ignored -> org.apache.pekko.Done.getInstance());
                });
        // Pure immutable hashing stays off the Minecraft thread. It accesses no level or mutable world state.
        digest = CompletableFuture.supplyAsync(() -> {
            if (declaredEquipment.isEmpty() && declaredStock.isEmpty()) return genesis.bootstrap().canonicalSha256();
            try {
                var hash = java.security.MessageDigest.getInstance("SHA-256");
                hash.update(genesis.bootstrap().canonicalSha256().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                hash.update(io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentGenesisCodec.encode(declaredEquipment));
                hash.update(io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockGenesisCodec.encode(declaredStock));
                return HexFormat.of().formatHex(hash.digest());
            } catch (java.security.NoSuchAlgorithmException missing) { throw new IllegalStateException("SHA-256 unavailable", missing); }
        }, system.executionContext());
        // Library initialization is not a Minecraft-thread operation or a per-resident rule compilation.
        residentRules = genesis.bootstrap().independentlyOwnedResidents().isEmpty() ? CompletableFuture.completedFuture(null)
                : CompletableFuture.supplyAsync(() -> new ResidentAuthorityRules(2), system.executionContext());
        securityRules = CompletableFuture.supplyAsync(FrontierV3SecurityOwners.Rules::create, system.executionContext());
        system.getWhenTerminated().thenCombine(securityRules, (ignored, rules) -> { rules.close(); return null; });
        system.getWhenTerminated().thenCombine(residentRules, (ignored, rules) -> { if (rules != null) rules.close(); return null; });
    }
    Phase phase() { return phase; }
    io.farfrontier.palemirror.frontier.v3.api.WorldId worldId() { return genesis.bootstrap().worldId(); }
    io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap bootstrap() { return genesis.bootstrap(); }
    FrontierV3PerformanceMetrics metrics() { return metrics; }
    Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents() { return residents; }
    Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors() { return actors; }
    FrontierV3ResidentBodies bodies() { return bodies; }
    FrontierV3OwnedStockNative stockNative(){return stockNative;}
    FrontierV3OwnedExactPickup exactPickup(){return exactPickup;}
    FrontierV3OwnedExactToss exactToss(){return exactToss;}
    FrontierV3OwnedExactGroundLoss exactLoss(){return exactLoss;}
    FrontierV3OwnedExactMenuMove exactMenuMove(){return exactMenuMove;}
    FrontierV3ResidentSecurity security() { return security; }
    FrontierV3ResidentEconomy economy() { return economy; }
    Optional<WorldRegistration> diagnosticRegistration() { return stamp == null ? Optional.empty() : Optional.of(stamp.declaration()); }
    Optional<FrontierV3SecurityOwners.Bindings> diagnosticOwners() {
        return securityBindings == null || !securityBindings.isDone() || securityBindings.isCompletedExceptionally() ? Optional.empty()
                : Optional.of(securityBindings.join()).filter(value -> value.catalogueReady().isDone() && !value.catalogueReady().isCompletedExceptionally());
    }
    CompletableFuture<Void> recoveredBodies(Set<SubjectId> actors) {
        return ownerAddresses.thenCompose(addresses -> CompletableFuture.allOf(actors.stream()
                .map(addresses::get).filter(Objects::nonNull).map(FrontierV3ResidentOwners.ResidentHandle::recovered)
                .toArray(CompletableFuture[]::new)));
    }
    CompletableFuture<Void> recoveredBodies(Set<SubjectId> actors, FrontierV3AmbientCarrierLedger nativeHistory) {
        return recoveredBodies(actors).thenRun(() -> {
            for (var actor : actors) {
                var handle = this.actors.get(actor); if (handle == null) continue;
                var body = handle.bodyView().orElseThrow().state().body();
                if (body.recovery().current().isEmpty() && body.recovery().tombstones().isEmpty()
                        && nativeHistory.firstAdmission(actor).filter(permission -> permission.attemptGeneration() > 0).isPresent())
                    throw new IllegalStateException("saved body lost its PostgreSQL owner history: " + actor.value());
            }
        });
    }
    String residentStatus() {
        long recovered = residents.values().stream().filter(person -> !person.failed()
                && person.bodyView().isPresent() && person.authorityView().isPresent()).count();
        long failed = residents.values().stream().filter(FrontierV3ResidentOwners.ResidentHandle::failed).count();
        return "independentResidentOwners=" + residents.size() + " recovered=" + recovered + " failed=" + failed + initialContent.diagnostic(level)
                + (bodies == null ? "" : " " + bodies.diagnostic(level)) + (security == null ? "" : " " + security.diagnostic());
    }
    ActorSystem<?> actorSystem() { return system; }
    void activateNativeWorld() {
        if (environment != null || phase != Phase.REGISTERED) throw new IllegalStateException("resident world activation has no registered host");
        FrontierV3GeneratedTerrainBaseline.require(level, genesis.bootstrap());
        var navigation = FrontierV3NavigationCheckpoint.load(level, worldRegistration(), genesis.bootstrap().bounds());
        content = new FrontierV3ResidentWorldContent(genesis, navigation);
        var calculations = new FrontierV3ResidentCalculations(genesis.bootstrap().worldId().value());
        calculations.onReady(nativeReady::signal);
        bindEnvironment(content::geometry, column -> content.presentationReady(level, column), calculations);
        environment.enableGeographicTravel(level, worldRegistration());
        FrontierV3ResidentNavigation.start(environment, nativeReady::signal);
    }
    boolean blocksNativeCropGrowth(net.minecraft.core.BlockPos position) { return economy != null && economy.fieldSources().blocksNativeGrowth(level, position); }
    boolean presentationReady(net.minecraft.world.level.ChunkPos column) { return content != null && content.presentationReady(level, column); }
    void bindEnvironment(java.util.function.Supplier<io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState> geometry,
            java.util.function.Predicate<net.minecraft.world.level.ChunkPos> visible,
            FrontierV3ResidentCalculations calculations) {
        if (environment != null) throw new IllegalStateException("resident world environment already bound");
        environment = new FrontierV3ResidentEnvironment(geometry, visible, calculations, content);
        nativeReady.signal();
    }
    FrontierV3ResidentEnvironment environment() { return environment; }
    Map<String, Object> geometryObservationDiagnostic() {
        if (content == null) return Map.of("status", "PENDING_WORLD_CONTENT");
        var result = new LinkedHashMap<String, Object>(content.diagnostic());
        if (environment != null) environment.geographicTravel().ifPresent(value -> result.put("geographicTravel", value.diagnostic()));
        return Map.copyOf(result);
    }
    Map<String, Object> stockObservationDiagnostic(SubjectId home) {
        return stockObservation == null ? Map.of("status", "PENDING_STOCK_OBSERVER") : stockObservation.diagnostic(home);
    }
    private Optional<Set<BlockPosition>> protectedSupports() {
        var addresses = diagnosticOwners().orElse(null);
        if (content == null || addresses == null || !addresses.minesRecovered().isDone()
                || addresses.minesRecovered().isCompletedExceptionally()) return Optional.empty();
        var result = new HashSet<BlockPosition>();
        for (var mine : addresses.extractions().values()) {
            var captured = mine.supportView().orElse(null);
            if (captured == null || mine.failed()) return Optional.empty();
            result.addAll(captured.protectedSupports());
            result.addAll(content.unprojectedMiningSupports(captured.state()));
        }
        return Optional.of(Set.copyOf(result));
    }
    private boolean permitsSupports(SubjectId actor, java.util.function.Predicate<BlockPosition> uses) {
        var captured = protectedSupports();
        if (captured.isPresent() && captured.orElseThrow().stream().noneMatch(uses)) return true;
        diagnosticOwners().ifPresent(addresses -> {
            addresses.awaitMiningSupport(actor);
            // Register before rechecking: a publication may have raced the first read.
            if (!captured.equals(protectedSupports())) addresses.nativeBodyReady(actor);
        });
        return false;
    }
    private boolean permitsBodySupports(ActorBodyOwnerState body) {
        long tick = level.getGameTime();
        return permitsSupports(body.body().owner().subject(), source -> body.retainsSupport(source, tick));
    }
    private boolean permitsBodySupport(SubjectId actor, SurfaceAnchor surface) {
        return permitsSupports(actor, surface.support()::equals);
    }
    void signalNativeReady() { nativeReady.signal(); }
    void blockChanged(net.minecraft.core.BlockPos position) {
        if (content != null && environment != null) { content.changed(environment, position); nativeReady.signal(); }
    }

    void tickNative() {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("resident effects outside Minecraft thread");
        if (phase != Phase.REGISTERED || environment == null || bodies == null || nativeRunning || FrontierV3ServerLifecycle.stopping(level.getServer())) return;
        nativeRunning = true;
        try (var turn = FrontierV3HostTiming.beginReadyTurn(metrics)) {
            FrontierV3ResidentNavigation.beginTurn(environment, level.getGameTime());
            // An already prepared safety response must not sit behind world observation.
            io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(() -> {
                nativeStage("urgent-ready", () -> economy.resumeUrgent(level, environment)); return null;
            });
            nativeStage("mining-projection", () -> {
                if (securityBindings != null && securityBindings.isDone()) {
                    var bindings = securityBindings.join();
                    content.projectLand(bindings, environment);
                    content.projectMining(bindings, environment);
                }
            });
            nativeStage("world-observation", () -> content.observe(level, residents.values(), environment));
            nativeStage("player-information", () -> playerInformation.advance(level, nativeBudget()));
            nativeStage("route-delivery", () -> FrontierV3ResidentNavigation.resume(environment));
            if (!nativePass.current(level.getGameTime()) && lastNativeAllowance > 0)
                metrics.completedNativeBudget(lastNativeAllowance, nativePass.elapsed());
            nativePass.begin(level.getGameTime());
            long allowance = (long) (io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.RUNTIME_BUDGET_MILLIS.get() * 1_000_000D);
            lastNativeAllowance = allowance;
            nativeStage("source-readiness", () -> sourceReadiness.advance(column ->
                    level.getChunkSource().getChunkNow(column.x, column.z) != null, remainingNativeBudget()));
            io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(() -> {
                // Route delivery can wake another response. This shares the same per-tick budget.
                nativeStage("urgent-ready", () -> economy.resumeUrgent(level, environment));
                long adoptionAllowance = Math.max(1L, allowance / 4);
                nativePass.completeReady(() -> nativePass.elapsed() < adoptionAllowance,
                        () -> nativeStage("economy/ready-results", () -> economy.resumeReadyResults(level, environment, adoptionAllowance, nativePass::elapsed)));
                nativePass.run(nativeServices.size(), () -> nativePass.elapsed() < allowance, index -> {
                    var service = nativeServices.get(index); nativeStage(service.name(), service.action());
                });
                for (var service : nativeServices) service.continuation().ifPresent(continuation ->
                        nativePass.continueReady(nativeServices.size(), () -> nativePass.elapsed() < allowance,
                                () -> nativeStage(service.name() + "/ready", continuation)));
                return null;
            });
        } catch (RuntimeException error) {
            fail(error); FrontierV3ServerLifecycle.beginStopping(level.getServer());
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error("Frontier resident native turn failed", error);
            level.getServer().halt(false);
        } finally { nativeRunning = false; }
    }
    private void nativeStage(String name, Runnable action) {
        try (var ignored = metrics.begin(io.farfrontier.palemirror.frontier.v3.kernel.FrontierExecutionMetrics.Stage.PHYSICAL,
                "resident-native/" + name, "world")) { action.run(); }
    }
    Map<String, Object> economicReadyDiagnostic() {
        var result = new java.util.TreeMap<String, Object>();
        if (securityBindings != null && securityBindings.isDone() && !securityBindings.isCompletedExceptionally())
            result.putAll(securityBindings.join().economicReadyDiagnostic());
        if (economy != null) {
            result.put("currentQueued", economy.pendingCurrentActivities());
            result.putAll(economy.readinessDiagnostic(level.getGameTime()));
        }
        return Map.copyOf(result);
    }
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
                    var address = stamp; var declaration = address.declaration();
                    var ref = AskPattern.<Command, ActorRef<PersistentWorldRegistration.Command>>ask(system,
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
                    registerResidentAdmissions(); namespace.registered(stamp.declaration()); phase = Phase.RESIDENT_RULES;
                }
                case RESIDENT_RULES -> {
                    if (!residentRules.isDone()) return false;
                    var rules = residentRules.join();
                    if (rules == null) { phase = Phase.REGISTERED; return true; }
                    residentBindings = AskPattern.<Command, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle>>ask(system,
                            reply -> new OpenResidents(rules, reply), Duration.ofSeconds(10), system.scheduler()).toCompletableFuture();
                    phase = Phase.RESIDENT_OWNERS;
                }
                case RESIDENT_OWNERS -> {
                    if (!residentBindings.isDone()) return false;
                    actors = residentBindings.join();
                    if (!actors.keySet().equals(OwnedActorDeclaration.of(genesis.bootstrap()).keySet()))
                        throw new IllegalStateException("actor owner addresses differ from sealed producer declarations");
                    residents = actors.entrySet().stream().filter(entry -> entry.getValue().declaration().profile().isPresent())
                            .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
                    bodyActivities = new FrontierV3ResidentBodyActivities(() -> diagnosticOwners().orElse(null));
                    bodies = new FrontierV3ResidentBodies(genesis.bootstrap(), actors, system, () -> ready.run(),
                            new FrontierV3ResidentDeathResources(actors, () -> diagnosticOwners().orElse(null), ()->stockNative,system),
                            bodyActivities, this::permitsBodySupports, this::permitsBodySupport);
                    ownerAddresses.complete(actors);
                    phase = Phase.SECURITY_OWNERS;
                }
                case SECURITY_OWNERS -> {
                    if (!securityRules.isDone()) return false;
                    if (securityBindings == null) {
                        securityBindings = AskPattern.<Command, FrontierV3SecurityOwners.Bindings>ask(system,
                                response -> new OpenSecurity(securityRules.join(), actors, response), Duration.ofSeconds(10), system.scheduler()).toCompletableFuture();
                        return false;
                    }
                    if (!securityBindings.isDone()) return false;
                    var catalogue = securityBindings.join().catalogueReady();
                    if (!catalogue.isDone()) return false;
                    catalogue.join();
                    var sources = new FrontierV3OwnedStockSources(securityBindings.join(), initialContent, system, () -> ready.run());
                    initialContent.bind(sources); stockSourceAddress.complete(sources);
                    stockObservation = new FrontierV3OwnedResourceObservation(securityBindings.join(),actors,system,() -> ready.run(), id -> initialContent.ready(level, id));
                    equipmentIngress = new FrontierV3ObservedEquipment(genesis.bootstrap(), securityBindings.join(), this::worldRegistration,
                            this::admitEquipment, id -> initialContent.ready(level, id), ready);
                    playerInformation = new FrontierV3PlayerInformation(this);
                    stockNative=new FrontierV3OwnedStockNative(securityBindings.join(),system,()->ready.run());
                    exactPickup=new FrontierV3OwnedExactPickup(securityBindings.join(),system,()->ready.run());
                    exactToss=new FrontierV3OwnedExactToss(securityBindings.join(),system,()->ready.run());
                    exactLoss=new FrontierV3OwnedExactGroundLoss(securityBindings.join(),system,()->ready.run());
                    exactMenuMove=new FrontierV3OwnedExactMenuMove(securityBindings.join(),system,()->ready.run());
                    security = new FrontierV3ResidentSecurity(genesis.bootstrap(), residents, securityBindings.join(), system,
                            level::getGameTime, () -> ready.run());
                    economy = new FrontierV3ResidentEconomy(genesis.bootstrap(), securityBindings.join(), residents, actors, system, () -> ready.run(), this::admitManufactured, metrics);
                    courtesy = new FrontierV3OwnedCourtesy(residents, bodies, bodyActivities, securityBindings.join(), () -> ready.run());
                    var fieldSources = economy.fieldSources();
                    securityBindings.join().fieldsRecovered().whenComplete((ignored, error) -> {
                        if (error == null) fieldSourceAddress.complete(fieldSources); else fieldSourceAddress.completeExceptionally(error);
                    });
                    var forestrySources = economy.forestrySources();
                    securityBindings.join().forestsRecovered().whenComplete((ignored, error) -> {
                        if (error == null) forestrySourceAddress.complete(forestrySources); else forestrySourceAddress.completeExceptionally(error);
                    });
                    var miningSources = economy.miningSources();
                    securityBindings.join().minesRecovered().whenComplete((ignored, error) -> {
                        if (error == null) miningSourceAddress.complete(miningSources); else miningSourceAddress.completeExceptionally(error);
                        securityBindings.join().miningSupportChanged(); ready.run();
                    });
                    phase = Phase.REGISTERED;
                    observatory = FrontierV3Observatory.start(this, level); return true;
                }
                case REGISTERED -> { return true; }
                case FAILED, STOPPED -> { return false; }
            }
            return false;
        } catch (RuntimeException error) {
            failure = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
            phase = Phase.FAILED; ownerAddresses.completeExceptionally(failure); stockSourceAddress.completeExceptionally(failure);
            fieldSourceAddress.completeExceptionally(failure); forestrySourceAddress.completeExceptionally(failure); miningSourceAddress.completeExceptionally(failure); system.terminate(); return false;
        }
    }
    boolean claimRegisteredHost() {
        if (phase != Phase.REGISTERED || hostAdmitted) return false;
        hostAdmitted = true; return true;
    }
    private void registerResidentAdmissions() {
        var bootstrap = genesis.bootstrap();
        if (bootstrap.independentlyOwnedResidents().isEmpty()) return;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, bootstrap.worldId());
        var permissions = OwnedActorDeclaration.of(bootstrap).values().stream().sorted(Comparator.comparing(OwnedActorDeclaration::id)).map(actor ->
                FrontierV3ActorFirstAdmission.neverCreated(new FrontierV3ActorFirstAdmission.Identity(actor.id(), actor.initialLocation().kind(),
                        io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(bootstrap.worldId(), actor.id())))).toList();
        if (stamp.registered()) {
            for (var permission : permissions) {
                var retained = ledger.firstAdmission(permission.identity().actorId()).orElseThrow(
                        () -> new IllegalStateException("acknowledged world lost its resident's native admission history"));
                if (!retained.identity().equals(permission.identity())) throw new IllegalStateException("foreign resident native admission history");
            }
        } else if (!ledger.registerFirstAdmissions(permissions)) {
            // No body may run before the world acknowledgement. Used/conflicting
            // permissions in this prefix cannot be reclassified as a fresh birth.
            throw new IllegalStateException("initial resident permissions contradict physical history");
        }
    }
    void fail(Throwable error) {
        failure = Objects.requireNonNull(error); phase = Phase.FAILED; ownerAddresses.completeExceptionally(error); system.terminate();
    }
    CompletableFuture<FrontierV3SecurityOwners.CreationReceipt> admitManufactured(ProducedEquipmentOrigin source) { return admitEquipment(source); }
    CompletableFuture<FrontierV3SecurityOwners.CreationReceipt> admitEquipment(ExactEquipmentOrigin source) {
        var declared=new ExactEquipmentOwnerRecord.Initialized(worldRegistration(),source,source.initial(genesis.bootstrap().worldId()));
        var reply=new CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>();system.tell(new AdmitEquipment(declared,reply));return reply;
    }
    void outputReady(){ready.run();}
    FrontierV3SecurityOwners.Bindings equipmentBindings(){return diagnosticOwners().orElse(null);}
    FrontierV3PlayerInformation playerInformation() { return playerInformation; }
    io.farfrontier.palemirror.frontier.v3.model.FrontierRuleset diagnosticRules() { return genesis.bootstrap().ruleset(); }
    WorldRegistration worldRegistration(){if(stamp==null || phase!=Phase.REGISTERED)throw new IllegalStateException("world registration is not admitted");return stamp.declaration();}
    UUID incarnation() { if (stamp == null) throw new IllegalStateException("world namespace not ready"); return stamp.declaration().incarnation(); }
    String database() { return database; }
    private static Behavior<Command> stopChildren(ActorContext<Command> context, Stop stop) {
        var remaining = new HashSet<ActorRef<?>>();
        context.getChildren().forEach(remaining::add);
        for (var child : remaining) {
            context.unwatch(child);
            context.watchWith(child, new ChildStopped(child));
        }
        context.getChild("world-registration").ifPresent(child -> child.<PersistentWorldRegistration.Command>unsafeUpcast().tell(OwnerStop.INSTANCE));
        context.getChild("residents").ifPresent(child -> child.<FrontierV3ResidentOwners.Command>unsafeUpcast().tell(new FrontierV3ResidentOwners.Stop()));
        context.getChild("security").ifPresent(child -> child.<FrontierV3SecurityOwners.Command>unsafeUpcast().tell(new FrontierV3SecurityOwners.Stop()));
        if (remaining.isEmpty()) stop.completed().complete(null);
        return Behaviors.receive(Command.class).onMessage(ChildStopped.class, stopped -> {
            remaining.remove(stopped.child());
            if (remaining.isEmpty()) stop.completed().complete(null);
            return Behaviors.same();
        }).onAnyMessage(ignored -> Behaviors.same()).build();
    }
    @Override public void close() {
        var navigationRegistration = phase == Phase.REGISTERED ? worldRegistration() : null;
        if(economy!=null)economy.releaseNativeSources(level);
        if(stockNative!=null)stockNative.releaseNativeSources(level);
        sourceReadiness.clear();
        nativeReady.close(); if (content != null) content.close(); if (environment != null) environment.close();
        phase = Phase.STOPPED; ownerAddresses.completeExceptionally(new IllegalStateException("world host stopped"));
        stockSourceAddress.completeExceptionally(new IllegalStateException("source host stopped"));
        fieldSourceAddress.completeExceptionally(new IllegalStateException("field source host stopped"));
        forestrySourceAddress.completeExceptionally(new IllegalStateException("forest source host stopped"));
        miningSourceAddress.completeExceptionally(new IllegalStateException("mining source host stopped"));
        digest.cancel(false); system.terminate();
        try {
            system.getWhenTerminated().toCompletableFuture().get(30, TimeUnit.SECONDS);
            if (!ownersStopped.isDone()) throw new IllegalStateException("actor system stopped without its owner persistence boundary");
            ownersStopped.join();
            if (navigationRegistration != null && content != null)
                FrontierV3NavigationCheckpoint.save(level, navigationRegistration, content.geometry().navigationGeometry());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); throw new IllegalStateException("persistent owner stop interrupted", interrupted);
        } catch (ExecutionException | TimeoutException failed) {
            throw new IllegalStateException("persistent owners did not finish stopping", failed);
        } finally { if (observatory != null) observatory.close(); }
    }
}
