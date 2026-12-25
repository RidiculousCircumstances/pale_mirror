package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.concurrent.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OwnerContinuationTest {
    private record Request(ActorRef<String> reply) { }
    @Test void readinessWaitCompletesOnReplyOrOwnerTermination() throws Exception {
        var system = ActorSystem.create(Behaviors.empty(), "continuation-test");
        try {
            var received = new CompletableFuture<ActorRef<String>>();
            var owner = system.systemActorOf(Behaviors.<Request>receiveMessage(request -> {
                received.complete(request.reply()); return Behaviors.same();
            }), "owner", Props.empty());
            var waiting = FrontierV3OwnerContinuation.<Request,String>request(system, owner, Request::new);
            var reply = received.get(3, TimeUnit.SECONDS);
            assertFalse(waiting.isDone(), "accepted work is not ready merely because its request was delivered");
            reply.tell("ready"); assertEquals("ready", waiting.get(3, TimeUnit.SECONDS));
            var stopped = system.systemActorOf(Behaviors.<Request>receiveMessage(request -> Behaviors.stopped()), "stopped-owner", Props.empty());
            var aborted = FrontierV3OwnerContinuation.<Request,String>request(system, stopped, Request::new);
            assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class, () -> aborted.get(3, TimeUnit.SECONDS)).getCause());
        } finally { system.terminate(); system.getWhenTerminated().toCompletableFuture().get(5, TimeUnit.SECONDS); }
    }
}
