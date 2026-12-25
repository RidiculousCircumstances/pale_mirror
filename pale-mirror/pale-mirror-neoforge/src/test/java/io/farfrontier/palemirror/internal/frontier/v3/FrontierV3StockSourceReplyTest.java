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
    @Test void forwardedRefusalAtUnchangedOwnerRevisionWakesOnlyItsExactRequestBeforeOrAfterRegistration() {
        for (boolean responseFirst : List.of(false, true)) {
            var resources = fresh(); var client = new CanonicalOwnerId(resources.owner().world(), CanonicalOwnerId.Kind.LOGISTICS, resources.owner().subject());
            var actor = new SubjectId("resident:courier-reply");
            var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(client.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                    new OwnerOperationId(client, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:courier-reply"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
            var request = new ResourceStockChange.Borrow(resources.owner(), new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_BORROW, 1), client, grant);
            var later = new ResourceStockChange.Borrow(resources.owner(), new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_BORROW, 2), client, grant);
            var state = LogisticsOwnerState.fresh(client, Set.of(actor));
            var handle = new FrontierV3SecurityOwners.LogisticsHandle(client, null);
            var ready = new FrontierV3ActivityContinuations();
            handle.onPublication(client, () -> ready.published(client));
            handle.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection(0, state, Optional.empty(), Set.of()));
            if (responseFirst) handle.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection(0, state, Optional.of(request), Set.of()));
            var condition = new OwnerWait(new OwnerStockRequestDependency(request, client), ResourceStockResponses.expectedResult(request), "STOCK_RESPONSE", 0);
            assertEquals(responseFirst, ready.await(acquire.successor(), condition,
                    () -> ResourceStockResponses.ready(resources, request, handle.refusedStock())));
            if (!responseFirst) {
                handle.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection(0, state, Optional.of(later), Set.of()));
                assertFalse(ready.hasReady(), "a different request's refusal is not this result");
                handle.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection(0, state, Optional.of(request), Set.of()));
            }
            assertTrue(ready.consume(acquire.successor()), "the real forwarding publication must wake the parked courier without a stock revision");
            assertEquals(0, handle.state().orElseThrow().revision()); assertEquals(0, resources.revision());
            var next = new OwnerWait(new OwnerStockRequestDependency(later, client), ResourceStockResponses.expectedResult(later), "STOCK_RESPONSE", 1);
            assertFalse(ready.await(acquire.successor(), next, () -> ResourceStockResponses.ready(resources, later, handle.refusedStock())));
            handle.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection(0, state, Optional.of(request), Set.of()));
            assertFalse(ready.hasReady(), "the old refused request cannot revive or complete its replacement");
            handle.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection(0, state, Optional.of(later), Set.of()));
            assertTrue(ready.consume(acquire.successor()));
        }
    }
    @Test void realStockPublicationResumesItsExactOperationBeforeOrAfterWaitRegistrationWithoutDuplicateNotifications() {
        for (boolean responseFirst : List.of(false, true)) {
            var seed = new ResourceStockGenesis(new SubjectId("settlement:reply"), FungibleResourceLedger.empty(), List.of());
            var initial = seed.initial(new WorldId("test:stock-reply")); var home = initial.owner().subject();
            var client = new CanonicalOwnerId(initial.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
            var actor = new SubjectId("resident:reply"); var duty = new SubjectId("guard:reply");
            var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(initial.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                    new OwnerOperationId(client, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, duty, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var change = new ResourceStockChange.Borrow(initial.owner(), new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_BORROW, 1),
                    new CanonicalOwnerId(initial.owner().world(), CanonicalOwnerId.Kind.COMBAT, duty), new ResidentAuthorityState.Grant(acquire, acquire.successor()));
            var handle = new FrontierV3SecurityOwners.ResourceHandle(seed, initial.owner(), null);
            var ready = new FrontierV3ActivityContinuations(); var notifications = new AtomicInteger();
            handle.onPublication(client, () -> { notifications.incrementAndGet(); ready.published(initial.owner()); });
            java.util.function.Consumer<ResourceStockState> publish = state -> handle.published(new PersistentResourceStock.Projection(state.revision(),
                    new PersistentResourceStock.Indexed(state, List.of(), Map.of(), Map.of(), Set.of(), Set.of(), Map.of(),
                        new PersistentResourceStock.SupplyView(Map.of(), Set.of()), List.of()), Set.of(client)));
            publish.accept(initial);
            var accepted = initial.apply(change);
            if (responseFirst) publish.accept(accepted);
            ready.await(acquire.successor(), new OwnerWait(new OwnerOperationDependency(initial.owner(), change.operation()), ResourceStockResponses.expectedResult(change), "STOCK_RESPONSE", 0),
                    () -> handle.state().filter(state -> ResourceStockResponses.ready(state, change, Optional.empty())).isPresent());
            if (!responseFirst) { assertFalse(ready.hasReady()); publish.accept(accepted); }
            assertEquals(Optional.of(acquire.successor()), ready.next(ready.eligible(ignored -> acquire.successor(), Optional.empty())));
            assertFalse(ready.hasReady());
            publish.accept(accepted);
            assertEquals(2, notifications.get(), "a routed duplicate of the already published image must not feed back into execution");
        }
    }

    private static ResourceStockState fresh() {
        return new ResourceStockGenesis(new SubjectId("settlement:reply"),FungibleResourceLedger.empty(),List.of())
                .initial(new WorldId("test:stock-reply"));
    }
    @Test void lostAcknowledgementRetainsTheSameRequestWithoutPumpingTheCallingThread() throws Exception {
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
                    ()->false,error->timeouts.incrementAndGet(),Duration.ofMillis(25)).get(5,TimeUnit.SECONDS);
            assertTrue(timeouts.get()>0);assertTrue(deliveries.get()>1);
            assertEquals(1,result.state().revision());assertEquals(change,result.state().access().get(change.client()));
        } finally {system.terminate();system.getWhenTerminated().toCompletableFuture().get(5,TimeUnit.SECONDS);}
    }
    @Test void confirmedPeerFailureCannotBeConvertedIntoAnAcknowledgementOrAnEndlessRetry() throws Exception {
        var failed=new AtomicBoolean();var system=ActorSystem.create(Behaviors.<PersistentResourceStock.Command>ignore(),"StockUnavailableReply");
        try {
            var result=FrontierV3RetainedOwnerAsk.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(system,PersistentResourceStock.Read::new,system,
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
            var result=FrontierV3RetainedOwnerAsk.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(system,PersistentResourceStock.Read::new,system,
                    ()->false,error->{throw new AssertionError("a refusal must not retry");},Duration.ofSeconds(1)).get(5,TimeUnit.SECONDS);
            assertEquals(PersistentResourceStock.Status.REFUSED,result.status());assertEquals(1,deliveries.get());
        } finally {system.terminate();system.getWhenTerminated().toCompletableFuture().get(5,TimeUnit.SECONDS);}
    }
}
