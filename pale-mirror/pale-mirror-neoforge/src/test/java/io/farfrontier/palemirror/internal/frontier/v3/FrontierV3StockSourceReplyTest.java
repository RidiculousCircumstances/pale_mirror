package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.junit.jupiter.api.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class FrontierV3StockSourceReplyTest {
    private static ResourceStockState fresh() {
        return new ResourceStockGenesis(new SubjectId("settlement:reply"),FungibleResourceLedger.empty(),List.of())
                .initial(new WorldId("test:stock-reply"));
    }
    @Test void lostAcknowledgementAfterAppliedChangeKeepsTheSameRequestAndCannotDuplicateItsEffect() throws Exception {
        var initial=fresh();var world=initial.owner().world();var home=initial.owner().subject();
        var security=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var actor=new SubjectId("resident:reply");var duty=new SubjectId("guard:reply");
        var acquire=new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world,CanonicalOwnerId.Kind.ACTOR_EXECUTION,actor),
                new OwnerOperationId(security,OwnerOperationId.Kind.ACTIVITY_ACQUIRE,1),0,Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD,duty,ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT,Optional.empty());
        var change=new ResourceStockChange.Borrow(initial.owner(),new OwnerOperationId(security,OwnerOperationId.Kind.RESOURCE_BORROW,1),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.COMBAT,duty),new ResidentAuthorityState.Grant(acquire,acquire.successor()));
        var state=new AtomicReference<>(initial);var deliveries=new AtomicInteger();var timeouts=new AtomicInteger();
        var system=ActorSystem.create(Behaviors.<PersistentResourceStock.Command>receiveMessage(message->{
            var request=(PersistentResourceStock.Change)message;
            if(request.request()!=change)throw new IllegalStateException("retry replaced its original intention");
            state.set(state.get().apply(request.request()));
            if(deliveries.incrementAndGet()>1)request.reply().tell(new PersistentResourceStock.Receipt(PersistentResourceStock.Status.CURRENT,state.get()));
            return Behaviors.same();
        }),"StockLostAcknowledgement");
        try {
            var result=FrontierV3RetainedOwnerAsk.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(system,reply->new PersistentResourceStock.Change(change,reply),system,
                    Runnable::run,()->false,error->timeouts.incrementAndGet(),Duration.ofMillis(25)).get(5,TimeUnit.SECONDS);
            assertTrue(timeouts.get()>0);assertTrue(deliveries.get()>1);
            assertEquals(1,result.state().revision());assertEquals(change,result.state().access().get(change.client()));
        } finally {system.terminate();system.getWhenTerminated().toCompletableFuture().get(5,TimeUnit.SECONDS);}
    }
    @Test void confirmedPeerFailureCannotBeConvertedIntoAnAcknowledgementOrAnEndlessRetry() throws Exception {
        var failed=new AtomicBoolean();var system=ActorSystem.create(Behaviors.<PersistentResourceStock.Command>ignore(),"StockUnavailableReply");
        try {
            var result=FrontierV3RetainedOwnerAsk.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(system,PersistentResourceStock.Read::new,system,Runnable::run,
                    failed::get,error->failed.set(true),Duration.ofMillis(25));
            var error=assertThrows(ExecutionException.class,()->result.get(5,TimeUnit.SECONDS));
            assertInstanceOf(IllegalStateException.class,error.getCause());
        } finally {system.terminate();system.getWhenTerminated().toCompletableFuture().get(5,TimeUnit.SECONDS);}
    }
    @Test void anActualRefusalIsDeliveredWithoutReinterpretingItAsATimeout() throws Exception {
        var initial=fresh();var deliveries=new AtomicInteger();
        var system=ActorSystem.create(Behaviors.<PersistentResourceStock.Command>receiveMessage(message->{
            deliveries.incrementAndGet();((PersistentResourceStock.Read)message).reply().tell(new PersistentResourceStock.Receipt(PersistentResourceStock.Status.REFUSED,initial));
            return Behaviors.same();
        }),"StockRefusedReply");
        try {
            var result=FrontierV3RetainedOwnerAsk.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(system,PersistentResourceStock.Read::new,system,Runnable::run,
                    ()->false,error->{throw new AssertionError("a refusal must not retry");},Duration.ofSeconds(1)).get(5,TimeUnit.SECONDS);
            assertEquals(PersistentResourceStock.Status.REFUSED,result.status());assertEquals(1,deliveries.get());
        } finally {system.terminate();system.getWhenTerminated().toCompletableFuture().get(5,TimeUnit.SECONDS);}
    }
}
