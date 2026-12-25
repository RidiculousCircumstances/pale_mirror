package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentBehaviourState;
import java.time.Duration;
import java.util.*;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Operator-selected destination for a prepared walk. Does not grant
 * an activity, fabricate a route, change needs or move a body. Once admitted the
 * existing persistent personal owner owns the job, including after restart. */
@EventBusSubscriber(modid=PaleMirrorMod.MOD_ID)
final class FrontierV3WalkPreparation {
    private static final int MAX_REQUESTS=16;
    private static final Map<MinecraftServer,Map<SubjectId,Request>> REQUESTS=new IdentityHashMap<>();
    private static final Map<MinecraftServer,Map<SubjectId,Runnable>> WAKEUPS=new IdentityHashMap<>();
    private static final class Request {
        final SurfaceAnchor target;
        final long expires=System.nanoTime()+Duration.ofMinutes(5).toNanos();
        String phase="REQUESTED";
        boolean admitted;
        Request(SurfaceAnchor target){this.target=target;}
    }
    private FrontierV3WalkPreparation() { }
    static LiteralArgumentBuilder<CommandSourceStack> branch(){
        return Commands.literal("prepare_walk").requires(source->source.hasPermission(4))
                .then(Commands.literal("status").then(Commands.argument("actor",ResourceLocationArgument.id())
                        .executes(c->reply(c.getSource(),status(c.getSource().getServer(),actor(c))))))
                .then(Commands.literal("request").then(Commands.argument("actor",ResourceLocationArgument.id())
                    .then(Commands.argument("x",IntegerArgumentType.integer()).then(Commands.argument("supportY",IntegerArgumentType.integer(-64,319))
                        .then(Commands.argument("z",IntegerArgumentType.integer()).executes(c->{
                            var source=c.getSource();var server=source.getServer();var id=actor(c);
                            var host=FrontierV3PersistentHosts.get(server);
                            if(host==null||!host.residents().containsKey(id))return reply(source,"REFUSED unknown resident or owners unavailable");
                            var target=SurfaceAnchor.at(IntegerArgumentType.getInteger(c,"x"),IntegerArgumentType.getInteger(c,"supportY"),IntegerArgumentType.getInteger(c,"z"));
                            if(!FrontierV3PhysicalWorld.require(server).getWorldBorder().isWithinBounds(new BlockPos(target.x(),target.y(),target.z())))
                                return reply(source,"REFUSED destination outside physical world");
                            var requests=REQUESTS.computeIfAbsent(server,key->new LinkedHashMap<>());
                            requests.entrySet().removeIf(entry->System.nanoTime()>=entry.getValue().expires);
                            var previous=requests.get(id);
                            if(previous!=null&&previous.admitted&&previous.phase.equals("JOB_ENDED"))requests.remove(id);
                            if(requests.containsKey(id))return reply(source,"REFUSED request already retained; inspect prepare_walk status");
                            if(requests.size()>=MAX_REQUESTS)return reply(source,"REFUSED too many retained walk requests");
                            requests.put(id,new Request(target));
                            WAKEUPS.getOrDefault(server,Map.of()).getOrDefault(id,()->{}).run();
                            PaleMirrorMod.LOGGER.info("PMV3_OPERATOR_WALK_REQUEST actor={} target={} policy=FREE_BODY_OPERATOR_WALK budgetTicks={}",id.value(),target,ResidentBehaviourState.Purpose.OPERATOR_WALK_BUDGET_TICKS);
                            return reply(source,status(server,id));
                        }))))));
    }
    private static SubjectId actor(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context){
        return new SubjectId(ResourceLocationArgument.getId(context,"actor").toString());
    }
    static void observe(MinecraftServer server,SubjectId actor,ResidentBehaviourState.Job job,boolean ordinaryNeed,Runnable wake){
        WAKEUPS.computeIfAbsent(server,key->new HashMap<>()).putIfAbsent(actor,wake);
        var request=REQUESTS.getOrDefault(server,Map.of()).get(actor);if(request==null)return;
        if(job!=null&&job.purpose()==ResidentBehaviourState.Purpose.OPERATOR_WALK&&job.target().equals(request.target)){
            request.admitted=true;request.phase=job.phase().name();
        }else if(request.admitted)request.phase="JOB_ENDED";
        else if(System.nanoTime()>=request.expires)request.phase="EXPIRED";
        else request.phase=ordinaryNeed?"WAITING_WORK_OR_FOOD":"WAITING_NORMAL_ADMISSION";
    }
    static Optional<SurfaceAnchor> preferred(MinecraftServer server,SubjectId actor){
        var request=REQUESTS.getOrDefault(server,Map.of()).get(actor);
        return request==null||request.admitted||System.nanoTime()>=request.expires?Optional.empty():Optional.of(request.target);
    }
    private static String status(MinecraftServer server,SubjectId actor){
        var request=REQUESTS.getOrDefault(server,Map.of()).get(actor);
        return request==null?"No prepared walk":new com.google.gson.Gson().toJson(Map.of("actor",actor.value(),"target",request.target,
                "phase",System.nanoTime()>=request.expires&&!request.admitted?"EXPIRED":request.phase,"admitted",request.admitted));
    }
    private static int reply(CommandSourceStack source,String message){source.sendSuccess(()->net.minecraft.network.chat.Component.literal(message),false);return 1;}
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){REQUESTS.remove(event.getServer());WAKEUPS.remove(event.getServer());}
}
