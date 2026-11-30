package io.farfrontier.palemirror.internal.frontier.v3;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Delivery continuation for an immutable, revision-fenced or idempotent owner request. */
final class FrontierV3RetainedOwnerAsk {
    private FrontierV3RetainedOwnerAsk() { }
    /** A lost reply is not refusal. Keep the same immutable request. The
     * caller must choose an owner that deduplicates it or rejects its stale
     * predecessor. Delivery runs on the actor dispatcher so a world stop can
     * resolve the receipt. Native effects still belong to the server thread. */
    static <C, R> CompletableFuture<R> ask(ActorRef<C> actor,
            Function<ActorRef<R>,C> command,ActorSystem<?> system,
            BooleanSupplier unavailable,Consumer<Throwable> waiting,Duration timeout) {
        var result=new CompletableFuture<R>();
        attempt(actor,command,system,unavailable,waiting,timeout,result);
        return result;
    }
    private static <C, R> void attempt(ActorRef<C> actor,
            Function<ActorRef<R>,C> command,ActorSystem<?> system,
            BooleanSupplier unavailable,Consumer<Throwable> waiting,Duration timeout,
            CompletableFuture<R> result) {
        if(result.isDone())return;
        if(unavailable.getAsBoolean() || system.getWhenTerminated().toCompletableFuture().isDone()) {
            result.completeExceptionally(new IllegalStateException("request owner unavailable"));return;
        }
        AskPattern.<C,R>ask(actor,command::apply,timeout,system.scheduler())
                .whenCompleteAsync((receipt,error)->{
                    if(error==null) {result.complete(receipt);return;}
                    Throwable cause=error;
                    while(cause instanceof java.util.concurrent.CompletionException && cause.getCause()!=null)cause=cause.getCause();
                    if(!(cause instanceof TimeoutException)) {result.completeExceptionally(cause);return;}
                    waiting.accept(cause);
                    system.scheduler().scheduleOnce(Duration.ofMillis(50),
                            () -> attempt(actor,command,system,unavailable,waiting,timeout,result),
                            system.executionContext());
                },system.executionContext());
    }
}
