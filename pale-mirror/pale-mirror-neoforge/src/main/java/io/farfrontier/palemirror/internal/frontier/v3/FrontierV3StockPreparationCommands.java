package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Explicit operator setup, separate from read-only inspection and ordinary economic decisions. */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID)
public final class FrontierV3StockPreparationCommands {
    private static final Map<MinecraftServer, CompletableFuture<String>> REQUESTS = new IdentityHashMap<>();
    private FrontierV3StockPreparationCommands() { }
    public static LiteralArgumentBuilder<CommandSourceStack> branch() {
        return Commands.literal("prepare_stock").requires(source -> source.hasPermission(4))
                .then(Commands.literal("status").executes(context -> reply(context.getSource(), status(context.getSource().getServer()))))
                .then(Commands.literal("withdraw").then(Commands.argument("settlement", ResourceLocationArgument.id())
                    .then(Commands.argument("container", ResourceLocationArgument.id())
                    .then(Commands.argument("item", ResourceLocationArgument.id())
                    .then(Commands.argument("count", IntegerArgumentType.integer(1,4096))
                        .executes(context -> withdraw(context.getSource(),
                            new SubjectId(ResourceLocationArgument.getId(context,"settlement").toString()),
                            new SubjectId(ResourceLocationArgument.getId(context,"container").toString()),
                            ResourceLocationArgument.getId(context,"item").toString(),IntegerArgumentType.getInteger(context,"count"))))))));
    }
    private static int withdraw(CommandSourceStack source,SubjectId home,SubjectId container,String item,int count) {
        var server=source.getServer();var previous=REQUESTS.get(server);
        if(previous!=null&&!previous.isDone())return reply(source,"PENDING previous stock preparation; use prepare_stock status");
        var host=FrontierV3PersistentHosts.get(server);
        if(host==null||host.phase()!=FrontierV3PersistentHost.Phase.REGISTERED)return reply(source,"REFUSED owners not ready");
        var handle=host.diagnosticOwners().map(b->b.resources().get(home)).orElse(null);
        var state=handle==null?null:handle.state().orElse(null);
        if(state==null||handle.failed()||!handle.sources.containsKey(container))return reply(source,"REFUSED unknown stock/container");
        var physical=state.sources().containers().get(container);
        if(physical==null||!physical.permitsCold())return reply(source,"REFUSED source must be detached and idle; phase="+(physical==null?"UNKNOWN":physical.phase()));
        var accounts=state.resources().accounts().values().stream().filter(a->a.custody() instanceof ResourceCustody.Container c
                && c.containerId().equals(container)&&a.claimQuantities().isEmpty()).sorted(Comparator.comparing(CustodyAccount::id)).toList();
        for(var account:accounts) {
            var lots=new LinkedHashMap<SubjectId,Integer>();int remaining=count;
            for(var id:account.lotQuantities().keySet().stream().sorted().toList()) {
                var lot=state.resources().lots().get(id);
                if(lot==null||!lot.itemKind().equals(item)||!lot.economicOwnerId().equals(home))continue;
                int take=Math.min(remaining,account.lotQuantities().get(id));lots.put(id,take);remaining-=take;if(remaining==0)break;
            }
            if(remaining!=0)continue;
            if(lots.size()>64)return reply(source,"REFUSED withdrawal exceeds the existing 64-lot event bound");
            var request=new ResourceStockOperatorWithdrawal(state.owner(),new OwnerOperationId(state.owner(),OwnerOperationId.Kind.RESOURCE_CONSUME,state.revision()+1),
                    state.revision(),physical,account,lots);
            if(!request.current(state))return reply(source,"REFUSED stock has an active effect");
            var operation=request.operation().toString();
            var future=AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(handle.actor,
                    answer->new PersistentResourceStock.Change(request,answer),Duration.ofSeconds(10),host.actorSystem().scheduler())
                    .handle((result,error)->error!=null?"UNKNOWN "+operation+"; inspect stock before any retry: "+error.getClass().getSimpleName()
                        : result.status()==PersistentResourceStock.Status.CURRENT?"APPLIED quantity="+count+" item="+item+" container="+container.value()+" revision="+result.state().revision()+" operation="+operation
                        : "REFUSED stock changed before application; quantity unchanged by this request").toCompletableFuture();
            REQUESTS.put(server,future);
            future.thenAccept(result->PaleMirrorMod.LOGGER.info("PMV3_OPERATOR_STOCK {}",result));
            return reply(source,"PENDING "+operation+"; use prepare_stock status");
        }
        return reply(source,"REFUSED insufficient unclaimed quantity in one source account");
    }
    private static String status(MinecraftServer server) {
        var result=REQUESTS.get(server);return result==null?"No stock preparation":result.getNow("PENDING");
    }
    private static int reply(CommandSourceStack source,String message) {source.sendSuccess(()->Component.literal(message),false);return 1;}
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {REQUESTS.remove(event.getServer());}
}
