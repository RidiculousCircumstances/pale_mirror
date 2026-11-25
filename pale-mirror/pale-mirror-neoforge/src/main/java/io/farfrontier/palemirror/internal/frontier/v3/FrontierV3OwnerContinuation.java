package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.PostStop;
import org.apache.pekko.actor.typed.Props;
import org.apache.pekko.actor.typed.Terminated;
import org.apache.pekko.actor.typed.javadsl.Behaviors;

/** A retained operation's reply is readiness, not a short mailbox RPC. Pekko
 * owns the reply actor and death watch; neither the caller nor a worker waits. */
final class FrontierV3OwnerContinuation {
    private FrontierV3OwnerContinuation() { }
    static <C, R> CompletableFuture<R> request(ActorSystem<?> system, ActorRef<C> owner,
            Function<ActorRef<R>, C> command) {
        var result = new CompletableFuture<R>();
        var reply = system.systemActorOf(Behaviors.<R>setup(context -> {
            context.watch(owner);
            return Behaviors.receive((ctx, response) -> {
                result.complete(response); return Behaviors.stopped();
            }, (ctx, signal) -> {
                if (signal instanceof Terminated || signal instanceof PostStop)
                    result.completeExceptionally(new IllegalStateException("operation owner stopped before readiness"));
                return Behaviors.stopped();
            });
        }), "owner-continuation-" + UUID.randomUUID(), Props.empty());
        owner.tell(command.apply(reply));
        return result;
    }
}
