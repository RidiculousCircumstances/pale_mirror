package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** One native quantity continuation inside the existing resource executor.
 * Endpoint adapters supply current permission and the ordinary native callback;
 * this class owns neither endpoint policy nor another effect/persistence log. */
final class FrontierV3OwnedStockOperation {
    enum Step { WAITING_FACTS,WAITING_NATIVE,WAITING_CANONICAL,AWAITING_CALLBACK,CLOSED,ACKNOWLEDGED,REFUSED,CONFLICT }
    record Attempt(List<FrontierV3MinecraftOperation.Participant> participants,BooleanSupplier permitted,
            FrontierV3NativeEffect effect,BooleanSupplier completed) {
        Attempt {
            participants=List.copyOf(participants);Objects.requireNonNull(permitted);Objects.requireNonNull(effect);Objects.requireNonNull(completed);
        }
    }
    private final FrontierV3SecurityOwners.ResourceHandle resource;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private CompletableFuture<PersistentResourceStock.Receipt> reply;
    private ResourceStockNativeChange sent;
    private ResourceStockNativeChange.Prepared bound;
    FrontierV3OwnedStockOperation(FrontierV3SecurityOwners.ResourceHandle resource,ActorSystem<?> system,Runnable ready) {
        this.resource=Objects.requireNonNull(resource);this.system=Objects.requireNonNull(system);this.ready=Objects.requireNonNull(ready);
    }
    Step advance(ServerLevel level,ResourceStockNativeChange.Prepared request,FrontierV3OperationReceipt.Declaration declaration,Optional<Attempt> attempt) {
        serverThread(level);Objects.requireNonNull(attempt);
        if(!request.target().equals(resource.owner) || !declaration.owner().equals(resource.owner.subject())
                || !declaration.operation().equals(request.intentId().toString()) || !declaration.fingerprint().equals(request.fingerprint()))
            throw new IllegalArgumentException("foreign native resource continuation");
        retain(request);
        var received=receive(level);if(received.isPresent())return received.orElseThrow();
        var state=resource.state().orElse(null);if(state==null || resource.failed())return Step.WAITING_FACTS;
        var effects=state.nativeEffects();long key=request.operation().sequence();
        var closed=effects.closed().get(key);
        if(closed!=null) {
            if(!closed.request().equals(request))throw new IllegalStateException("conflicting closed native resource intention");
            if(checkpointed() && closed instanceof ResourceStockNativeChange.Closed observed)
                FrontierV3OperationLedger.get(level).forgetCheckpoint(observed.observed().nativeTicket());
            return Step.CLOSED;
        }
        var pending=effects.pending().get(key);
        if(pending==null)return key<=effects.admitted()?Step.REFUSED:Step.WAITING_FACTS;
        if(!pending.request().equals(request))throw new IllegalStateException("native resource request changed after admission");
        var observed=pending.observed().orElse(null);
        if(observed!=null && observed.outcome()!=ResourceStockChange.Outcome.AMBIGUOUS)return close(level,observed);
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(declaration).orElse(null);
        if(operation==null) {
            if(attempt.isEmpty())return Step.AWAITING_CALLBACK;
            if(!journal.canPrepare(declaration))return Step.WAITING_NATIVE;
            operation=journal.prepare(declaration);
        }
        if(!valid(request,operation))return Step.CONFLICT;
        // Once registered, recover that exact participant declaration. A fresh
        // callback cannot replace its native lifetimes after unload/restart.
        declaration=operation.declaration();
        if(operation.cancelled()) {
            observe(level,request,operation,ResourceStockChange.Outcome.UNUSED);return Step.WAITING_CANONICAL;
        }
        // Positive saved participant receipts may outlive the async journal tail.
        // Check them before requiring a live corpse/player or considering replay.
        if(FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket())) {
            operation=journal.require(operation.ticket());
            if(operation.applied().equals(operation.declaration().participants())) {
                observe(level,request,operation,ResourceStockChange.Outcome.APPLIED);return Step.WAITING_CANONICAL;
            }
        }
        if(!journal.unattempted(operation.ticket())) {
            if(!checkpointed() && (journal.isDirty() || !journal.durableReady())) {
                journal.persistAsync(level).whenComplete((ignored,error)->ready.run());return Step.WAITING_NATIVE;
            }
            return Step.CONFLICT;
        }
        if(attempt.isEmpty())return Step.AWAITING_CALLBACK;
        var current=attempt.orElseThrow();
        if(!declaration.participants().equals(current.participants().stream().map(FrontierV3MinecraftOperation.Participant::identity)
                .collect(java.util.stream.Collectors.toSet())))return Step.CONFLICT;
        BooleanSupplier permitted=()->resource.state().map(s->Optional.ofNullable(s.nativeEffects().pending().get(key))
                .filter(p->p.request().equals(request) && p.observed().isEmpty()).isPresent()).orElse(false) && current.permitted().getAsBoolean();
        var result=checkpointed()?FrontierV3MinecraftOperation.applyCheckpoint(level,declaration,current.participants(),permitted,current.effect(),current.completed())
                :FrontierV3MinecraftOperation.applyDeferred(level,declaration,current.participants(),permitted,current.effect(),current.completed());
        if(result.pending()) {
            if(!checkpointed())journal.notifyWhenDurable(operation.ticket(),ready);return Step.WAITING_NATIVE;
        }
        var retained=journal.require(operation.ticket());
        if(!valid(request,retained))return Step.CONFLICT;
        if(result.complete()) {
            if(!FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket())) {
                if(!checkpointed())journal.notifyWhenDurable(operation.ticket(),ready);return Step.WAITING_NATIVE;
            }
            observe(level,request,operation,ResourceStockChange.Outcome.APPLIED);
        }
        else if(retained.cancelled())observe(level,request,operation,ResourceStockChange.Outcome.UNUSED);
        else {
            var ambiguous=observation(request,retained,ResourceStockChange.Outcome.AMBIGUOUS);
            if(!pending.observed().equals(Optional.of(ambiguous)))send(level,ambiguous);
            return Step.CONFLICT;
        }
        return Step.WAITING_CANONICAL;
    }
    Step acknowledge(ServerLevel level,ResourceStockNativeChange.Terminal closed) {
        retain(closed.request());
        if(checkpointed() && closed instanceof ResourceStockNativeChange.Closed observed)
            FrontierV3OperationLedger.get(level).forgetCheckpoint(observed.observed().nativeTicket());
        serverThread(level);var command=new ResourceStockNativeChange.Acknowledged(closed,
                new OwnerOperationId(closed.operation().producer(),OwnerOperationId.Kind.RESOURCE_NATIVE_ACKNOWLEDGED,closed.operation().sequence()));
        var received=receive(level);if(received.isPresent())return received.orElseThrow();
        var state=resource.state().orElse(null);if(state==null)return Step.WAITING_FACTS;
        if(!closed.equals(state.nativeEffects().closed().get(closed.request().operation().sequence())))return Step.CONFLICT;
        send(level,command);return Step.WAITING_CANONICAL;
    }
    private Optional<Step> receive(ServerLevel level) {
        if(reply==null)return Optional.empty();
        if(!reply.isDone())return Optional.of(Step.WAITING_CANONICAL);
        var completed=reply;var change=Objects.requireNonNull(sent);reply=null;
        try {
            var receipt=completed.join();
            if(!receipt.state().owner().equals(resource.owner))throw new IllegalStateException("foreign native resource acknowledgement");
            if(change instanceof ResourceStockNativeChange.Acknowledged acknowledged) {
                long key=acknowledged.closed().request().operation().sequence();
                if(receipt.status()==PersistentResourceStock.Status.CURRENT || receipt.state().nativeEffects().admitted()>=key
                        && !receipt.state().nativeEffects().pending().containsKey(key) && !receipt.state().nativeEffects().closed().containsKey(key)) {
                    sent=null;return Optional.of(Step.ACKNOWLEDGED);
                }
                return Optional.of(Step.CONFLICT);
            }
            if(receipt.status()!=PersistentResourceStock.Status.CURRENT)throw new IllegalStateException("resource owner refused its retained native consequence");
            sent=null;return Optional.empty();
        }catch(CompletionException unavailable) {
            send(level,change);return Optional.of(Step.WAITING_CANONICAL);
        }
    }
    private Step close(ServerLevel level,ResourceStockNativeChange.Observed observed) {
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(observed.nativeTicket()).orElse(null);
        if(operation==null) {
            if(checkpointed())return Step.CONFLICT;
            if(!journal.retired(observed.nativeTicket(),observed.operation().sequence())) {
                if(journal.isDirty() || !journal.durableReady()) {
                    journal.persistAsync(level).whenComplete((ignored,error)->ready.run());return Step.WAITING_NATIVE;
                }
                return Step.CONFLICT;
            }
        } else {
            if(!valid(observed.request(),operation) || operation.sequence()!=observed.operation().sequence() || (observed.outcome()==ResourceStockChange.Outcome.UNUSED)!=operation.cancelled())return Step.CONFLICT;
            if(!operation.cancelled() && !FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket()))return Step.WAITING_NATIVE;
            journal.closeOwner(operation.ticket());if(!checkpointed() && journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());
        }
        send(level,new ResourceStockNativeChange.Closed(observed,
                new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED,observed.operation().sequence())));
        return Step.WAITING_CANONICAL;
    }
    private static boolean valid(ResourceStockNativeChange.Prepared request,FrontierV3OperationReceipt operation) {
        return operation.declaration().owner().equals(request.target().subject()) && operation.declaration().operation().equals(request.intentId().toString())
                && operation.declaration().fingerprint().equals(request.fingerprint());
    }
    private void observe(ServerLevel level,ResourceStockNativeChange.Prepared request,FrontierV3OperationReceipt operation,ResourceStockChange.Outcome outcome){send(level,observation(request,operation,outcome));}
    private static ResourceStockNativeChange.Observed observation(ResourceStockNativeChange.Prepared request,FrontierV3OperationReceipt operation,ResourceStockChange.Outcome outcome) {
        var publisher=new CanonicalOwnerId(request.target().world(),CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION,request.target().subject());
        return new ResourceStockNativeChange.Observed(request,new OwnerOperationId(publisher,OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME,operation.sequence()),
                outcome,operation.ticket(),operation.declaration().fingerprint());
    }
    private void send(ServerLevel level,ResourceStockNativeChange change) {
        sent=Objects.requireNonNull(change);
        var prerequisite=checkpointed()?CompletableFuture.<Void>completedFuture(null):FrontierV3OperationLedger.get(level).persistAsync(level);
        reply=prerequisite.thenCompose(ignored->AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(resource.actor,
                response->new PersistentResourceStock.Change(change,response),Duration.ofSeconds(3),system.scheduler())).toCompletableFuture();
        reply.whenComplete((ignored,error)->ready.run());
    }
    private void retain(ResourceStockNativeChange.Prepared request) {
        if(bound==null) {
            if(!request.fingerprint().equals(fingerprint(request.effect())))throw new IllegalArgumentException("native resource effect fingerprint changed");
            bound=request;
        }else if(!bound.equals(request))throw new IllegalArgumentException("native resource continuation cannot change intention");
    }
    private boolean checkpointed(){return bound!=null && FrontierV3OperationLedger.checkpointed(FrontierV3OwnedStockNativeEffects.protocol(bound.effect()));}
    static String fingerprint(ResourceStockNativeEffect effect) {
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ResourceStockCodec.nativeEffect(effect)));}
        catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
    }
    private static void serverThread(ServerLevel level){if(!level.getServer().isSameThread())throw new IllegalStateException("native resource continuation outside server thread");}
}
