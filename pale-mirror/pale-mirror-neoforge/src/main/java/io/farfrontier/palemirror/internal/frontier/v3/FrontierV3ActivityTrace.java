package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceCapture;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceReport;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityCaptureBudget;
import io.farfrontier.palemirror.internal.frontier.v3.trace.LabourTraceExport;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Operator-selected, passive recording. I/O uses one outstanding virtual-thread task per capture. */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID)
public final class FrontierV3ActivityTrace {
    // A command may arrive after the first owner publication. Diagnostic
    // profiles can retain a bounded prefix from the native activation edge.
    private static final boolean OPENING = Boolean.getBoolean("pale_mirror.frontier_v3.opening_evidence");
    private static final Map<String, Integer> OPENING_COUNTS = new HashMap<>();
    static boolean openingEnabled(String kind) {
        return OPENING && OPENING_COUNTS.getOrDefault(kind, 0) < 8;
    }
    static void opening(String kind, SubjectId settlement, long tick, Map<String, ?> facts) {
        if (!openingEnabled(kind)) return;
        int sequence = OPENING_COUNTS.merge(kind, 1, Integer::sum);
        PaleMirrorMod.LOGGER.info("PMV3_OPENING {}", io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson.JSON.toJson(
                Map.of("kind", kind, "sequence", sequence, "home", settlement.value(), "tick", tick, "facts", facts)));
    }

    private static final Map<MinecraftServer, Capture> CAPTURES = new IdentityHashMap<>();
    private static final class Capture {
        final UUID id = UUID.randomUUID();
        final long startedNanos = System.nanoTime();
        final ActivityTrace.Scope scope;
        final Path directory;
        final Set<SubjectId> settlements;
        ActivityCaptureBudget budget;
        volatile ProductionChoiceCapture choice;
        long startTick, lastTick;
        String stopReason = "OPERATOR_STOP";
        Map<String, Object> metadata = Map.of();
        volatile ActivityTrace.Session session;
        volatile String status = "STARTING";
        volatile CompletableFuture<Void> io;
        long nextSample;
        boolean stopping, stopRequested;
        Capture(ActivityTrace.Scope scope, Path directory, Set<SubjectId> settlements) {
            this.scope = scope; this.directory = directory; this.settlements = Set.copyOf(settlements);
        }
    }
    private FrontierV3ActivityTrace() { }
    static ActivityTrace.Scope scope(ServerLevel level, SubjectId home) {
        var c = CAPTURES.get(level.getServer());
        var scope = c == null ? null : new ActivityTrace.Scope(c.scope.incarnation(), c.scope.world(), home);
        return c != null && c.settlements.contains(home) && ActivityTrace.enabled(scope) ? scope : null;
    }
    static ProductionChoiceCapture choice(ServerLevel level, SubjectId home) {
        var capture = CAPTURES.get(level.getServer());
        return capture != null && !capture.stopping && capture.session != null && capture.settlements.contains(home)
                ? capture.choice : null;
    }
    static void choiceOutcome(ServerLevel level, SubjectId home, String identity, java.util.function.Supplier<Map<String, Object>> outcome) {
        var capture = CAPTURES.get(level.getServer());
        var choice = choice(level, home);
        if (choice != null && choice.observes(identity) && choice.outcome(identity, outcome.get())) {
            capture.stopReason = "FIRST_LOCAL_RENEWAL_OUTCOME";
            capture.stopRequested = true;
        }
    }
    public static LiteralArgumentBuilder<CommandSourceStack> branch() {
        return Commands.literal("activity_trace").requires(source -> source.hasPermission(4))
                .then(boundedBranch(false))
                .then(boundedBranch(true))
                .then(Commands.literal("stop_owned").then(Commands.argument("controller", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .executes(c -> stopOwned(c.getSource(), com.mojang.brigadier.arguments.StringArgumentType.getString(c,"controller")))))
                .then(Commands.literal("info").executes(c -> reply(c.getSource(), info(c.getSource().getServer()))))
                .then(Commands.literal("start").then(Commands.argument("settlement", ResourceLocationArgument.id())
                    .executes(c -> start(c.getSource(), ResourceLocationArgument.getId(c,"settlement").toString(), 120, 64))
                    .then(Commands.argument("minutes", IntegerArgumentType.integer(1,1440))
                        .executes(c -> start(c.getSource(), ResourceLocationArgument.getId(c,"settlement").toString(), IntegerArgumentType.getInteger(c,"minutes"),64))
                        .then(Commands.argument("mib",IntegerArgumentType.integer(1,256))
                            .executes(c -> start(c.getSource(),ResourceLocationArgument.getId(c,"settlement").toString(),IntegerArgumentType.getInteger(c,"minutes"),IntegerArgumentType.getInteger(c,"mib")))))))
                .then(Commands.literal("status").executes(c -> reply(c.getSource(), status(c.getSource().getServer()))))
                .then(Commands.literal("dump").executes(c -> export(c.getSource(),false)))
                .then(Commands.literal("stop").executes(c -> export(c.getSource(),true)));
    }
    private static int stopOwned(CommandSourceStack source, String controller) {
        var capture = CAPTURES.get(source.getServer());
        if (capture == null || capture.budget == null || !capture.id.toString().equals(controller))
            return reply(source, "PM_LABOUR_CAPTURE {\"state\":\"REJECTED\",\"reason\":\"CAPTURE_OWNER_CHANGED\"}");
        return export(source, true);
    }
    private static int start(CommandSourceStack source, String home, int minutes, int mib) {
        try { begin(source.getServer(), new SubjectId(home), minutes, mib, Map.of()); }
        catch (IllegalArgumentException | IllegalStateException unavailable) { return reply(source, unavailable.getMessage()); }
        return reply(source,"Activity trace STARTING; use activity_trace status");
    }
    private static LiteralArgumentBuilder<CommandSourceStack> boundedBranch(boolean choice) {
        var subjects = Commands.argument("subjects", IntegerArgumentType.integer(1,8192)).executes(c -> bounded(c.getSource(),
                ResourceLocationArgument.getId(c,"settlement").toString(), IntegerArgumentType.getInteger(c,"seconds"),
                IntegerArgumentType.getInteger(c,"mib"), IntegerArgumentType.getInteger(c,"events"), IntegerArgumentType.getInteger(c,"subjects"), choice));
        var events = Commands.argument("events", IntegerArgumentType.integer(2,90000)).then(subjects);
        var size = Commands.argument("mib", IntegerArgumentType.integer(1,64)).then(events);
        var duration = Commands.argument("seconds", IntegerArgumentType.integer(1,3600)).then(size);
        return Commands.literal(choice ? "bounded_choice" : "bounded").then(Commands.argument("settlement", ResourceLocationArgument.id()).then(duration));
    }
    private static int bounded(CommandSourceStack source, String home, int seconds, int mib, int events, int subjects, boolean choice) {
        try {
            beginSelected(source.getServer(), new SubjectId(home), Math.ceilDiv(seconds, 60) + 1, mib,
                    Map.of("labourObservatory", 1, "productionChoice", choice), seconds, events, subjects);
            return reply(source, info(source.getServer()));
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            return reply(source, "PM_LABOUR_CAPTURE " + new com.google.gson.Gson().toJson(Map.of("state", "REJECTED", "reason", unavailable.getMessage())));
        }
    }
    static UUID begin(MinecraftServer server, SubjectId id, int minutes, int mib, Map<String, ?> extraMetadata) {
        return beginSelected(server, id, minutes, mib, extraMetadata, 0, Long.MAX_VALUE, 8192);
    }
    private static UUID beginSelected(MinecraftServer server, SubjectId id, int minutes, int mib, Map<String, ?> extraMetadata,
            int seconds, long maxEvents, int maxSubjects) {
        if(FrontierV3HotRegion.busy(server))throw new IllegalStateException("HOT region still owns its trace; wait for release");
        var prior = CAPTURES.get(server);
        if (prior != null && (!prior.io.isDone() || !prior.stopping && prior.session != null)) throw new IllegalStateException("Activity trace already active/exporting");
        var host = FrontierV3PersistentHosts.get(server);
        if (host == null || host.diagnosticRegistration().isEmpty() || host.diagnosticOwners().isEmpty()) throw new IllegalStateException("Persistent owners not ready");
        Set<SubjectId> selected = host.bootstrap().settlements().stream().map(value -> value.id())
                .filter(value -> seconds > 0 && id.value().equals("pale_mirror:all_settlements") || value.equals(id))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (selected.isEmpty()) throw new IllegalArgumentException("Unknown settlement: " + id.value());
        if (Boolean.TRUE.equals(extraMetadata.get("productionChoice")) && selected.size() != 1)
            throw new IllegalArgumentException("A choice capture requires one exact settlement");
        long people = host.residents().values().stream().filter(person -> selected.contains(person.declaration().settlementId())).count();
        if (people > maxSubjects) throw new IllegalArgumentException("Resident detail limit exceeded before capture: " + people);
        var registration = host.diagnosticRegistration().orElseThrow();
        var anchor = selected.stream().min(Comparator.comparing(SubjectId::value)).orElseThrow();
        var scope = new ActivityTrace.Scope(registration.incarnation(),registration.owner().world(),anchor);
        var capture = new Capture(scope,server.getServerDirectory().resolve("debug/pale-mirror/activities"),selected);
        capture.startTick = capture.lastTick = FrontierV3PhysicalWorld.require(server).getGameTime();
        if (seconds > 0) capture.budget = new ActivityCaptureBudget(capture.startedNanos, capture.startTick, seconds, maxEvents, mib * 1024L * 1024);
        CAPTURES.put(server,capture);
        var metadata = new TreeMap<String,Object>(extraMetadata);
        metadata.putAll(Map.of("bootstrapSha256",registration.bootstrapSha256(),"seed",registration.seed(),"pid",ProcessHandle.current().pid(),
                "evidenceOnly",true,"sampleTicks",100,"retentionMinutes",minutes,"retentionMiB",mib));
        metadata.put("processInstance", host.processInstance().toString()); metadata.put("startTick", capture.startTick);
        metadata.put("dayTicks", host.diagnosticRules().residentLife().dayTicks()); metadata.put("workTicks", host.diagnosticRules().residentLife().workTicks());
        metadata.put("selectedSettlements", selected.size()); metadata.put("selectedResidents", people);
        metadata.put("modVersion", net.neoforged.fml.ModList.get().getModContainerById(PaleMirrorMod.MOD_ID).orElseThrow().getModInfo().getVersion().toString());
        capture.metadata = Map.copyOf(metadata);
        capture.io = task(() -> {
            var identity = new Properties();
            try (var input = PaleMirrorMod.class.getResourceAsStream("/META-INF/pale-mirror-runtime-identity.properties")) {
                if (input != null) identity.load(input);
            }
            metadata.put("sourceTree", identity.getProperty("sourceTree", "unavailable"));
            capture.metadata = Map.copyOf(metadata);
            Files.createDirectories(capture.directory); rotate(capture.directory, Optional.empty());
            if (Boolean.TRUE.equals(extraMetadata.get("productionChoice"))) {
                Path choiceDirectory = capture.directory.resolve("choice-" + capture.id);
                Files.createDirectory(choiceDirectory);
                var choiceIdentity = new TreeMap<String, Object>(capture.metadata);
                choiceIdentity.put("world", scope.world().value()); choiceIdentity.put("incarnation", scope.incarnation().toString());
                choiceIdentity.put("controller", capture.id.toString());
                choiceIdentity.put("ruleset", System.getProperty("pale_mirror.frontier_v3.ruleset", "unavailable"));
                capture.choice = new ProductionChoiceCapture(choiceDirectory, Math.min(32L, mib) * 1024 * 1024, choiceIdentity, capture.startedNanos + TimeUnit.SECONDS.toNanos(seconds));
            }
            var file = capture.directory.resolve("activity-" + capture.id + ".jfr");
            capture.session = ActivityTrace.start(scope, selected, file, Duration.ofMinutes(minutes), mib*1024L*1024,maxEvents,metadata);
            capture.status = "RECORDING " + file;
        },capture);
        return capture.id;
    }
    static boolean recording(MinecraftServer server, UUID id) {
        var c=CAPTURES.get(server);return c!=null && c.id.equals(id) && c.session!=null && !c.stopping && ActivityTrace.enabled(c.scope);
    }
    static boolean failed(MinecraftServer server, UUID id) {
        var c=CAPTURES.get(server);return c==null || !c.id.equals(id) || c.io.isCompletedExceptionally();
    }
    static boolean finished(MinecraftServer server, UUID id) {
        var c=CAPTURES.get(server);return c!=null && c.id.equals(id) && (c.stopping || c.session==null) && c.io.isDone();
    }
    static void finish(MinecraftServer server, UUID id) {
        var c=CAPTURES.get(server);if(c!=null && c.id.equals(id))c.stopRequested=true;
    }
    private static int export(CommandSourceStack source, boolean stop) {
        var capture = CAPTURES.get(source.getServer());
        if (capture != null && stop && capture.budget != null && !capture.stopping) {
            capture.budget.stop("OPERATOR_STOP"); capture.stopReason = capture.budget.reason().orElseThrow();
            capture.stopRequested = true;
            if (capture.choice != null) capture.choice.close();
            return reply(source, info(source.getServer()));
        }
        if (capture == null || capture.session == null) return reply(source,"No ready activity trace");
        if (stop && FrontierV3HotRegion.controls(source.getServer(),capture.id)) {
            FrontierV3HotRegion.stop(source.getServer(),"TRACE_STOP");return reply(source,"HOT region withdrawing; trace continues through native release");
        }
        if (capture.stopping || !capture.io.isDone()) return reply(source,status(source.getServer()));
        if (stop) {
            capture.lastTick = FrontierV3PhysicalWorld.require(source.getServer()).getGameTime();
            capture.stopReason = "OPERATOR_STOP";
        }
        scheduleExport(capture,stop);
        return reply(source,stop?"Activity trace stopping/exporting":"Activity trace exporting snapshot; recording continues");
    }
    private static void scheduleExport(Capture capture, boolean stop) {
        if (stop) {
            capture.stopping = true;
            if (capture.choice != null) capture.choice.close();
        }
        capture.io = task(() -> {
            try {
                Path file;
                if (stop) {
                    ActivityTrace.record(capture.scope, null, "labour-control", ActivityTrace.Kind.CAPTURE, "STOP", capture.stopReason,
                            "", capture.lastTick, -1, "DIAGNOSTIC", Map.of("startTick", capture.startTick, "endTick", capture.lastTick));
                    file = capture.session.finish();
                }
                else {
                    ActivityTrace.record(capture.scope,null,"capture",ActivityTrace.Kind.CAPTURE,"SNAPSHOT","","",-1,-1,"",Map.of());
                    file = capture.session.dump(capture.directory.resolve("activity-"+UUID.randomUUID()+".jfr"));
                }
                writeReport(capture, file);
                capture.status = (stop ? "SAVED " : "RECORDING; last dump ") + file;
                rotate(capture.directory, stop ? Optional.empty() : Optional.of(capture.session.destination));
            } finally {
                if (stop && capture.choice != null) capture.choice.finish(capture.stopReason);
            }
        },capture);
    }
    private static void writeReport(Capture capture, Path file) throws java.io.IOException {
        if (capture.budget == null) ActivityTraceReport.write(file);
        else LabourTraceExport.write(file);
    }
    private interface Io { void run() throws Exception; }
    private static CompletableFuture<Void> task(Io work, Capture capture) {
        var done = new CompletableFuture<Void>();
        Thread.ofVirtual().name("pm-activity-trace-export").start(() -> {
            try { work.run(); done.complete(null); }
            catch (Exception failure) {
                capture.status="FAILED: "+failure;done.completeExceptionally(failure);
                PaleMirrorMod.LOGGER.error("PMV3_ACTIVITY_TRACE_FAILED {}",capture.status);
            }
        });
        return done;
    }
    static String status(MinecraftServer server) {
        var c=CAPTURES.get(server); if(c==null)return "No activity trace";
        return c.status + (c.session==null?"":" "+c.session.status()) + (c.io.isDone()?"":" I/O pending");
    }
    private static String info(MinecraftServer server) {
        var c = CAPTURES.get(server); var result = new TreeMap<String,Object>();
        if (c == null) result.put("state", "NONE");
        else {
            result.put("controller", c.id.toString()); result.put("state", c.status);
            result.put("incarnation", c.scope.incarnation().toString()); result.put("world", c.scope.world().value());
            result.put("startTick", c.startTick); result.put("endTick", c.lastTick); result.put("stopReason", c.stopReason);
            result.put("metadata", c.metadata); result.put("bounded", c.budget != null);
            if (c.choice != null) result.put("choice", c.choice.status());
            if (c.session != null) result.put("session", c.session.status());
        }
        return "PM_LABOUR_CAPTURE " + new com.google.gson.Gson().toJson(result);
    }
    private static int reply(CommandSourceStack source, String message) { source.sendSuccess(() -> Component.literal(message),false);return 1; }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var c=CAPTURES.get(event.getServer());if(c==null)return;
        if (c.budget != null && !c.stopping) {
            try {
                long observedTick = FrontierV3PhysicalWorld.require(event.getServer()).getGameTime();
                var state = c.session == null ? Map.<String,Object>of() : c.session.status();
                var reason = c.budget.observe(System.nanoTime(), observedTick, ((Number)state.getOrDefault("events",0L)).longValue(),
                        ((Number)state.getOrDefault("bytes",0L)).longValue());
                var host = FrontierV3PersistentHosts.get(event.getServer());
                if (host == null || host.diagnosticRegistration().filter(value -> value.incarnation().equals(c.scope.incarnation())).isEmpty())
                    reason = Optional.of("IDENTITY_CHANGED");
                if (reason.isPresent()) {
                    c.stopReason = reason.orElseThrow(); c.stopRequested = true;
                    if (c.choice != null) c.choice.close();
                }
                if (!reason.filter("IDENTITY_CHANGED"::equals).isPresent()) c.lastTick = Math.max(c.lastTick, observedTick);
            } catch (RuntimeException unavailable) { c.stopReason = "OBSERVATION_FAILED"; c.stopRequested = true; }
        }
        if(c.stopRequested && !c.stopping && c.session!=null && c.io.isDone())scheduleExport(c,true);
        if(c.stopping || c.session==null || event.getServer().getTickCount()<c.nextSample)return;
        c.nextSample=event.getServer().getTickCount()+100;
        try {
            for (var home : c.settlements) {
                var scope = new ActivityTrace.Scope(c.scope.incarnation(), c.scope.world(), home);
                FrontierV3ActivityTraceSampling.sample(event.getServer(),scope);
                if (c.budget != null) FrontierV3LabourSampling.sample(event.getServer(), scope);
            }
        }
        catch (RuntimeException failed) {
            ActivityTrace.record(c.scope,null,"capture",ActivityTrace.Kind.CAPTURE,"SAMPLE_FAILED",failed.getClass().getSimpleName(),"",-1,-1,"",Map.of());
        }
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        var c=CAPTURES.get(event.getServer());if(c==null || c.stopping)return;c.stopping=true;
        if (c.choice != null) c.choice.close();
        var previous=c.io;
        c.io=previous.handle((ignored,failure)->null).thenCompose(ignored -> task(() -> {
            try {
                if (c.session != null) {
                    c.stopReason = "SERVER_STOP";
                    ActivityTrace.record(c.scope, null, "labour-control", ActivityTrace.Kind.CAPTURE, "STOP", c.stopReason,
                            "", c.lastTick, -1, "DIAGNOSTIC", Map.of("startTick", c.startTick, "endTick", c.lastTick));
                    var file = c.session.finish(); writeReport(c, file);
                    rotate(c.directory, Optional.empty()); c.status = "SAVED " + file;
                }
            } finally {
                if (c.choice != null) c.choice.finish(c.stopReason);
            }
        },c));
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        var c=CAPTURES.remove(event.getServer());if(c==null)return;
        try { c.io.get(10,TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) {Thread.currentThread().interrupt();}
        catch (ExecutionException | TimeoutException failure) { PaleMirrorMod.LOGGER.warn("PMV3_ACTIVITY_TRACE_INCOMPLETE {}",failure.toString()); }
    }
    /** Retain eight exports, excluding JFR's active destination placeholder until recording stops. */
    static void rotate(Path directory, Optional<Path> activeDestination) throws java.io.IOException {
        var active = activeDestination.map(path -> path.toAbsolutePath().normalize());
        List<Path> files;
        try(var stream=Files.list(directory)) {
            files=stream.filter(path->path.getFileName().toString().matches("activity-[0-9a-f-]{36}\\.jfr"))
                    .filter(path->Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))
                    .filter(path->active.filter(path.toAbsolutePath().normalize()::equals).isEmpty())
                    .sorted(Comparator.comparingLong(path->{try{return Files.getLastModifiedTime(path).toMillis();}catch(java.io.IOException ignored){return Long.MAX_VALUE;}})).toList();
        }
        for(int i=0;i<files.size()-8;i++) {
            var file=files.get(i);Files.deleteIfExists(file);
            var choice = directory.resolve(file.getFileName().toString().replace("activity-", "choice-").replace(".jfr", ""));
            if (Files.isDirectory(choice, LinkOption.NOFOLLOW_LINKS)) {
                List<Path> evidence;
                try (var stream = Files.list(choice)) { evidence = stream.limit(261).toList(); }
                if (evidence.size() <= 260 && evidence.stream().allMatch(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        && path.getFileName().toString().matches("[a-z0-9-]+\\.json(?:\\.partial)?"))) {
                    for (var path : evidence) Files.delete(path);
                    Files.delete(choice);
                }
            }
            for(var suffix:List.of(".summary.json",".txt",".events.jsonl",".causal.json"))Files.deleteIfExists(Path.of(file+suffix));
        }
    }
}
