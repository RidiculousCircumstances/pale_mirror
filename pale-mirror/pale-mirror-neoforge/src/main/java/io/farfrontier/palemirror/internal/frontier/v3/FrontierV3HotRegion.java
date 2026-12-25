package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.Gson;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Temporary operator demand and native tickets. No task, movement, body or resource authority. */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID)
public final class FrontierV3HotRegion {
    private static final TicketType<UUID> TICKET = TicketType.create("pale_mirror_diagnostic_hot", UUID::compareTo);
    private static final int DISTANCE = 2, MAX_IN_FLIGHT = 4;
    private static final long PREPARE_TIMEOUT = Duration.ofMinutes(2).toNanos(), DRAIN_TIMEOUT = Duration.ofMinutes(1).toNanos();
    private static final Map<MinecraftServer, Region> REGIONS = new IdentityHashMap<>();
    private static final Gson JSON = new Gson();
    private enum Phase { PREPARING, ACTIVE, DRAINING, FINISHING, STOPPED, FAILED }
    private static final class Region {
        final UUID id = UUID.randomUUID();
        final ServerLevel level;
        final ActivityTrace.Scope scope;
        final FrontierV3HotRegionSelection selection;
        final List<ChunkPos> core, full;
        final Set<ChunkPos> held = new LinkedHashSet<>();
        final Set<ChunkPos> pending = new HashSet<>();
        final Map<SubjectId, ActorBodyId> bodies = new HashMap<>();
        final long duration, preparingAt = System.nanoTime();
        UUID trace;
        Phase phase = Phase.PREPARING;
        String reason = "REQUESTED";
        int cursor, ready, drainingBodies;
        List<String> waitingFor = List.of();
        long activeAt, drainingAt;
        boolean failed;
        Region(ServerLevel level, ActivityTrace.Scope scope, FrontierV3HotRegionSelection selection, int seconds) {
            this.level=level;this.scope=scope;this.selection=selection;core=selection.core;full=selection.full;duration=Duration.ofSeconds(seconds).toNanos();
        }
    }
    private FrontierV3HotRegion() { }
    public static LiteralArgumentBuilder<CommandSourceStack> branch() {
        var seconds=Commands.argument("seconds",IntegerArgumentType.integer(1,3600)).executes(c -> {
            try {
                var level=DimensionArgument.getDimension(c,"dimension");
                var bounds=new FrontierV3HotRegionBounds(IntegerArgumentType.getInteger(c,"minX"),IntegerArgumentType.getInteger(c,"minZ"),
                        IntegerArgumentType.getInteger(c,"maxX"),IntegerArgumentType.getInteger(c,"maxZ"));
                start(level,new SubjectId(ResourceLocationArgument.getId(c,"settlement").toString()),new FrontierV3HotRegionSelection(List.of(bounds)),IntegerArgumentType.getInteger(c,"seconds"));
                return reply(c.getSource(),status(c.getSource().getServer()));
            } catch(IllegalArgumentException | IllegalStateException refused) { return reply(c.getSource(),"HOT region refused: "+refused.getMessage()); }
        });
        var areas=Commands.argument("areas",StringArgumentType.greedyString()).executes(c -> {
            try {
                start(DimensionArgument.getDimension(c,"dimension"),new SubjectId(ResourceLocationArgument.getId(c,"settlement").toString()),
                        FrontierV3HotRegionSelection.parse(StringArgumentType.getString(c,"areas")),IntegerArgumentType.getInteger(c,"seconds"));
                return reply(c.getSource(),status(c.getSource().getServer()));
            } catch(IllegalArgumentException | IllegalStateException refused) { return reply(c.getSource(),"HOT region refused: "+refused.getMessage()); }
        });
        return Commands.literal("hot_region").requires(s->s.hasPermission(4))
                .then(Commands.literal("start").then(Commands.argument("settlement",ResourceLocationArgument.id())
                    .then(Commands.argument("dimension",DimensionArgument.dimension())
                        .then(Commands.argument("minX",IntegerArgumentType.integer()).then(Commands.argument("minZ",IntegerArgumentType.integer())
                            .then(Commands.argument("maxX",IntegerArgumentType.integer()).then(Commands.argument("maxZ",IntegerArgumentType.integer()).then(seconds))))))))
                .then(Commands.literal("start_many").then(Commands.argument("settlement",ResourceLocationArgument.id())
                    .then(Commands.argument("dimension",DimensionArgument.dimension())
                        .then(Commands.argument("seconds",IntegerArgumentType.integer(1,3600)).then(areas)))))
                .then(Commands.literal("status").executes(c->reply(c.getSource(),status(c.getSource().getServer()))))
                .then(Commands.literal("stop").executes(c->{stop(c.getSource().getServer(),"OPERATOR_STOP");return reply(c.getSource(),status(c.getSource().getServer()));}));
    }
    static void start(ServerLevel level, SubjectId settlement, FrontierV3HotRegionSelection selection, int seconds) {
        if(!FrontierV3PhysicalWorld.isPhysical(level))throw new IllegalArgumentException("select the Frontier physical dimension");
        if(seconds<1 || seconds>3600)throw new IllegalArgumentException("duration must be1..3600seconds");
        var server=level.getServer();var previous=REGIONS.get(server);
        if(previous!=null && previous.phase!=Phase.STOPPED && previous.phase!=Phase.FAILED)throw new IllegalStateException("HOT region already active/preparing/draining");
        var host=FrontierV3PersistentHosts.get(server);
        if(host==null || host.diagnosticRegistration().isEmpty())throw new IllegalStateException("Persistent owners not ready");
        for(var column:selection.full)if(!level.getWorldBorder().isWithinBounds(new BlockPos(column.getMinBlockX(),0,column.getMinBlockZ()))
                || !level.getWorldBorder().isWithinBounds(new BlockPos(column.getMaxBlockX(),0,column.getMaxBlockZ())))throw new IllegalArgumentException("area/halo leaves world border");
        var registration=host.diagnosticRegistration().orElseThrow();
        var region=new Region(level,new ActivityTrace.Scope(registration.incarnation(),registration.owner().world(),settlement),selection,seconds);
        region.trace=FrontierV3ActivityTrace.begin(server,settlement,120,64,Map.of("hotRegion",region.id.toString(),"dimension",level.dimension().location().toString(),
                "coreBounds",selection.areas.toString(),"coreColumns",region.core.size(),"fullColumns",region.full.size(),"activeSeconds",seconds,"noPlayerRequired",true));
        REGIONS.put(server,region);
    }
    static boolean busy(MinecraftServer server) {
        var r=REGIONS.get(server);return r!=null && r.phase!=Phase.STOPPED && r.phase!=Phase.FAILED;
    }
    static boolean controls(MinecraftServer server, UUID trace) {
        var r=REGIONS.get(server);return r!=null && r.trace.equals(trace) && r.phase!=Phase.STOPPED && r.phase!=Phase.FAILED;
    }
    static boolean activeAt(ServerLevel level, int chunkX, int chunkZ) {
        var r=REGIONS.get(level.getServer());return r!=null && r.level==level && r.phase==Phase.ACTIVE && r.selection.contains(chunkX,chunkZ);
    }
    static boolean requested(ServerLevel level, int chunkX, int chunkZ) {
        var r=REGIONS.get(level.getServer());return r!=null && r.level==level && (r.phase==Phase.PREPARING || r.phase==Phase.ACTIVE) && r.selection.contains(chunkX,chunkZ);
    }
    static boolean hasDemand(ServerLevel level) {
        var r=REGIONS.get(level.getServer());return r!=null && r.level==level && r.phase==Phase.ACTIVE;
    }
    static void forEachRequestedChunk(ServerLevel level, java.util.function.Consumer<ChunkPos> consumer) {
        var r=REGIONS.get(level.getServer());if(r!=null && r.level==level && (r.phase==Phase.PREPARING || r.phase==Phase.ACTIVE))r.core.forEach(consumer);
    }
    static void stop(MinecraftServer server, String reason) {
        var r=REGIONS.get(server);if(r==null || r.phase!=Phase.PREPARING && r.phase!=Phase.ACTIVE)return;
        track(r);r.phase=Phase.DRAINING;r.reason=reason;r.drainingAt=System.nanoTime();
        // Demand is withdrawn first. Vanilla stores/unloads bodies, then their existing owners fence COLD custody.
        release(r);note(r,"DRAINING");
    }
    private static void release(Region r) {
        for(var column:r.held)r.level.getChunkSource().removeRegionTicket(TICKET,column,DISTANCE,r.id,true);
        r.held.clear();r.pending.clear();
    }
    private static void note(Region r, String phase) {
        ActivityTrace.record(r.scope,null,"hot-region",ActivityTrace.Kind.CAPTURE,phase,r.reason,r.id.toString(),r.level.getGameTime(),-1,"DIAGNOSTIC",
                Map.of("heldTickets",r.held.size(),"coreColumns",r.core.size(),"ready",r.ready,"trackedBodies",r.bodies.size(),"remainingBodies",r.drainingBodies));
        PaleMirrorMod.LOGGER.info("PMV3_HOT_REGION id={} phase={} reason={} held={} remainingBodies={}",r.id,phase,r.reason,r.held.size(),r.drainingBodies);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Pre event) {
        var r=REGIONS.get(event.getServer());if(r==null || r.phase==Phase.STOPPED || r.phase==Phase.FAILED)return;
        try {
            long now=System.nanoTime();
            if(r.phase==Phase.PREPARING || r.phase==Phase.ACTIVE) {
                r.level.resetEmptyTime(); // Transient tickets are intentionally absent from ForcedChunksSavedData.
                if(FrontierV3ActivityTrace.failed(event.getServer(),r.trace)){r.failed=true;stop(event.getServer(),"TRACE_FAILED");}
            }
            if(r.phase==Phase.PREPARING) {
                if(now-r.preparingAt>PREPARE_TIMEOUT){r.failed=true;stop(event.getServer(),"PREPARATION_TIMEOUT");return;}
                if(!FrontierV3ActivityTrace.recording(event.getServer(),r.trace))return;
                r.pending.removeIf(column->nativeReady(r.level,column));
                if(r.cursor<r.core.size() && r.pending.size()<MAX_IN_FLIGHT) {
                    var column=r.core.get(r.cursor++);r.held.add(column);r.pending.add(column);
                    r.level.getChunkSource().addRegionTicket(TICKET,column,DISTANCE,r.id,true);
                }
                r.ready=(int)r.core.stream().filter(column->nativeReady(r.level,column)).count();
                if(r.cursor==r.core.size() && r.ready==r.core.size() && r.full.stream().allMatch(column->FrontierV3ServerLifecycle.chunkPresentationReady(r.level,column))) {
                    r.phase=Phase.ACTIVE;r.activeAt=now;note(r,"ACTIVE");
                }
            } else if(r.phase==Phase.ACTIVE) {
                if(event.getServer().getTickCount()%5==0)track(r);
                if(now-r.activeAt>=r.duration)stop(event.getServer(),"EXPIRED");
            } else if(r.phase==Phase.DRAINING) {
                if(now-r.drainingAt<=DRAIN_TIMEOUT){track(r);r.drainingBodies=remaining(r);}
                else {r.failed=true;r.reason="NATIVE_RELEASE_TIMEOUT";}
                if(r.drainingBodies==0 || now-r.drainingAt>DRAIN_TIMEOUT) {
                    if(r.drainingBodies>0){r.failed=true;r.reason="NATIVE_RELEASE_TIMEOUT";}
                    note(r,r.drainingBodies==0?"RELEASE_OBSERVED":"RELEASE_TIMEOUT");FrontierV3ActivityTrace.finish(event.getServer(),r.trace);r.phase=Phase.FINISHING;
                }
            } else if(r.phase==Phase.FINISHING && FrontierV3ActivityTrace.finished(event.getServer(),r.trace)) {
                if(FrontierV3ActivityTrace.failed(event.getServer(),r.trace))r.failed=true;
                r.phase=r.failed?Phase.FAILED:Phase.STOPPED;note(r,r.phase.name());
            }
        } catch(RuntimeException failed) {
            r.failed=true;r.reason="FAILED:"+failed.getClass().getSimpleName();release(r);
            if(r.phase!=Phase.DRAINING)r.drainingAt=System.nanoTime();r.phase=Phase.DRAINING;
            PaleMirrorMod.LOGGER.error("PMV3_HOT_REGION_FAILED id={}",r.id,failed);
        }
    }
    private static boolean nativeReady(ServerLevel level, ChunkPos column) {
        return level.getChunkSource().getChunkNow(column.x,column.z)!=null && level.areEntitiesLoaded(column.toLong())
                && level.getChunkSource().chunkMap.getDistanceManager().inEntityTickingRange(column.toLong());
    }
    private static void track(Region r) {
        for(var area:r.selection.areas) {
            var box=new AABB(((area.minX()>>4)-2)*16,r.level.getMinBuildHeight(),((area.minZ()>>4)-2)*16,
                    ((area.maxX()>>4)+3)*16,r.level.getMaxBuildHeight(),((area.maxZ()>>4)+3)*16);
            for(var body:r.level.getEntitiesOfClass(Mob.class,box))FrontierV3ActorCarrierComposition.declaredBy(body)
                .filter(value->value.owner()==FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY)
                .ifPresent(value->remember(r,new ActorBodyId(value.actorId(),value.epoch())));
        }
        var host=FrontierV3PersistentHosts.get(r.level.getServer());if(host==null)return;
        // Include body preparations not inserted yet; losing demand must cancel them through the common controller.
        for (var actor : host.actors().values()) {
            actor.bodyView().ifPresent(view -> { var body = view.state().body(); var p = body.location().supportingSurface();
                var binding = body.recovery().current().get(ActorBodyId.recoveryBindingId(actor.declaration().id()));
                if (r.selection.includesHalo(p.x() >> 4, p.z() >> 4) && binding != null) remember(r, new ActorBodyId(actor.declaration().id(), binding.authorityEpoch())); });
        }
    }
    private static void remember(Region r, ActorBodyId body) {
        if(!r.bodies.containsKey(body.actorId()) && r.bodies.size()>=4096)throw new IllegalStateException("diagnostic body tracking capacity exceeded");
        r.bodies.put(body.actorId(),body);
    }
    private static int remaining(Region r) {
        var host=FrontierV3PersistentHosts.get(r.level.getServer());if(host==null)return r.bodies.size();
        int count=0;var waiting=new ArrayList<String>();
        for(var entry:r.bodies.entrySet()) {
            var resident=host.actors().get(entry.getKey());var view=resident==null?null:resident.bodyView().orElse(null);
            if(view==null){count++;if(waiting.size()<16)waiting.add(entry.getKey().value()+":OWNER_UNAVAILABLE");continue;}
            var body=view.state();var binding=body.body().recovery().current().get(ActorBodyId.recoveryBindingId(entry.getKey()));
            if(body.body().location().condition().status()!=ActorLifeStatus.ALIVE || binding!=null && binding.authorityEpoch()!=entry.getValue().physicalEpoch())continue;
            var entity=r.level.getEntity(ActorBodyId.entityId(r.scope.world(),entry.getKey()));
            if(entity!=null && r.level.getChunkSource().chunkMap.getDistanceManager().inEntityTickingRange(entity.chunkPosition().toLong())
                    && r.level.players().stream().anyMatch(player->!player.isSpectator() && player.getChunkTrackingView().contains(entity.chunkPosition().x,entity.chunkPosition().z)))continue;
            if(FrontierV3BodyVacancy.read(r.level,body).isEmpty()){count++;if(waiting.size()<16)waiting.add(entry.getKey().value()+":AWAITING_NATIVE_ABSENCE");}
        }
        r.waitingFor=List.copyOf(waiting);return count;
    }
    private static String status(MinecraftServer server) {
        var r=REGIONS.get(server);if(r==null)return "PMV3_HOT_REGION {}";
        var value=new TreeMap<String,Object>();value.put("id",r.id.toString());value.put("phase",r.phase.name());value.put("reason",r.reason);
        value.put("dimension",r.level.dimension().location().toString());value.put("settlement",r.scope.settlement().value());value.put("areas",r.selection.areas);
        value.put("coreColumns",r.core.size());value.put("fullColumns",r.full.size());value.put("heldTickets",r.held.size());value.put("ready",r.ready);
        value.put("remainingBodies",r.drainingBodies);value.put("trackedBodies",r.bodies.size());value.put("waitingFor",r.waitingFor);
        value.put("loadedCore",r.core.stream().filter(column->r.level.getChunkSource().getChunkNow(column.x,column.z)!=null).count());
        value.put("loadedFull",r.full.stream().filter(column->r.level.getChunkSource().getChunkNow(column.x,column.z)!=null).count());
        value.put("tickingCore",r.core.stream().filter(column->r.level.getChunkSource().chunkMap.getDistanceManager().inEntityTickingRange(column.toLong())).count());
        value.put("activeMillis",r.activeAt==0?0:((r.drainingAt==0?System.nanoTime():r.drainingAt)-r.activeAt)/1_000_000);value.put("activeLimitMillis",r.duration/1_000_000);
        value.put("trace",FrontierV3ActivityTrace.status(server));return "PMV3_HOT_REGION "+JSON.toJson(value);
    }
    private static int reply(CommandSourceStack source,String value) {source.sendSuccess(()->Component.literal(value),false);return 1;}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void stopping(ServerStoppingEvent event) {
        var r=REGIONS.get(event.getServer());if(r==null || r.phase==Phase.STOPPED || r.phase==Phase.FAILED)return;r.reason="SERVER_STOP";r.phase=Phase.DRAINING;release(r);note(r,"SERVER_STOP");
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {REGIONS.remove(event.getServer());}
}
