package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceReport;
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
    private static final Map<MinecraftServer, Capture> CAPTURES = new IdentityHashMap<>();
    private static final class Capture {
        final UUID id = UUID.randomUUID();
        final ActivityTrace.Scope scope;
        final Path directory;
        volatile ActivityTrace.Session session;
        volatile String status = "STARTING";
        volatile CompletableFuture<Void> io;
        long nextSample;
        boolean stopping, stopRequested;
        Capture(ActivityTrace.Scope scope, Path directory) { this.scope = scope; this.directory = directory; }
    }
    private FrontierV3ActivityTrace() { }
    static ActivityTrace.Scope scope(ServerLevel level, SubjectId home) {
        var c = CAPTURES.get(level.getServer());
        return c != null && c.scope.settlement().equals(home) && ActivityTrace.enabled(c.scope) ? c.scope : null;
    }
    public static LiteralArgumentBuilder<CommandSourceStack> branch() {
        return Commands.literal("activity_trace").requires(source -> source.hasPermission(4))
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
    private static int start(CommandSourceStack source, String home, int minutes, int mib) {
        try { begin(source.getServer(), new SubjectId(home), minutes, mib, Map.of()); }
        catch (IllegalArgumentException | IllegalStateException unavailable) { return reply(source, unavailable.getMessage()); }
        return reply(source,"Activity trace STARTING; use activity_trace status");
    }
    static UUID begin(MinecraftServer server, SubjectId id, int minutes, int mib, Map<String, ?> extraMetadata) {
        if(FrontierV3HotRegion.busy(server))throw new IllegalStateException("HOT region still owns its trace; wait for release");
        var prior = CAPTURES.get(server);
        if (prior != null && (!prior.io.isDone() || !prior.stopping && prior.session != null)) throw new IllegalStateException("Activity trace already active/exporting");
        var host = FrontierV3PersistentHosts.get(server);
        if (host == null || host.diagnosticRegistration().isEmpty() || host.diagnosticOwners().isEmpty()) throw new IllegalStateException("Persistent owners not ready");
        if (host.bootstrap().settlements().stream().noneMatch(value -> value.id().equals(id))) throw new IllegalArgumentException("Unknown settlement: " + id.value());
        var registration = host.diagnosticRegistration().orElseThrow();
        var scope = new ActivityTrace.Scope(registration.incarnation(),registration.owner().world(),id);
        var capture = new Capture(scope,server.getServerDirectory().resolve("debug/pale-mirror/activities")); CAPTURES.put(server,capture);
        var metadata = new TreeMap<String,Object>(extraMetadata);
        metadata.putAll(Map.of("bootstrapSha256",registration.bootstrapSha256(),"seed",registration.seed(),"pid",ProcessHandle.current().pid(),
                "evidenceOnly",true,"sampleTicks",100,"retentionMinutes",minutes,"retentionMiB",mib));
        capture.io = task(() -> {
            Files.createDirectories(capture.directory); rotate(capture.directory, Optional.empty());
            var file = capture.directory.resolve("activity-"+UUID.randomUUID()+".jfr");
            capture.session = ActivityTrace.start(scope,file,Duration.ofMinutes(minutes),mib*1024L*1024,metadata);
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
        if (capture == null || capture.session == null) return reply(source,"No ready activity trace");
        if (stop && FrontierV3HotRegion.controls(source.getServer(),capture.id)) {
            FrontierV3HotRegion.stop(source.getServer(),"TRACE_STOP");return reply(source,"HOT region withdrawing; trace continues through native release");
        }
        if (capture.stopping || !capture.io.isDone()) return reply(source,status(source.getServer()));
        scheduleExport(capture,stop);
        return reply(source,stop?"Activity trace stopping/exporting":"Activity trace exporting snapshot; recording continues");
    }
    private static void scheduleExport(Capture capture, boolean stop) {
        if (stop) capture.stopping = true;
        capture.io = task(() -> {
            Path file;
            if (stop) file = capture.session.finish();
            else {
                ActivityTrace.record(capture.scope,null,"capture",ActivityTrace.Kind.CAPTURE,"SNAPSHOT","","",-1,-1,"",Map.of());
                file = capture.session.dump(capture.directory.resolve("activity-"+UUID.randomUUID()+".jfr"));
            }
            ActivityTraceReport.write(file);
            capture.status = (stop ? "SAVED " : "RECORDING; last dump ") + file;
            rotate(capture.directory, stop ? Optional.empty() : Optional.of(capture.session.destination));
        },capture);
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
    private static int reply(CommandSourceStack source, String message) { source.sendSuccess(() -> Component.literal(message),false);return 1; }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var c=CAPTURES.get(event.getServer());if(c==null)return;
        if(c.stopRequested && !c.stopping && c.session!=null && c.io.isDone())scheduleExport(c,true);
        if(c.stopping || c.session==null || event.getServer().getTickCount()<c.nextSample)return;
        c.nextSample=event.getServer().getTickCount()+100;
        try { FrontierV3ActivityTraceSampling.sample(event.getServer(),c.scope); }
        catch (RuntimeException failed) {
            ActivityTrace.record(c.scope,null,"capture",ActivityTrace.Kind.CAPTURE,"SAMPLE_FAILED",failed.getClass().getSimpleName(),"",-1,-1,"",Map.of());
        }
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        var c=CAPTURES.get(event.getServer());if(c==null || c.stopping)return;c.stopping=true;
        var previous=c.io;
        c.io=previous.handle((ignored,failure)->null).thenCompose(ignored -> task(() -> {
            if(c.session!=null){var file=c.session.finish();ActivityTraceReport.write(file);rotate(c.directory,Optional.empty());c.status="SAVED "+file;}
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
            for(var suffix:List.of(".summary.json",".txt",".events.jsonl",".causal.json"))Files.deleteIfExists(Path.of(file+suffix));
        }
    }
}
