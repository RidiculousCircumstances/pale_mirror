package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.combat.MeleeDecisionAdvice;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** Server-thread inbox/outbox of disposable immutable recommendations.
 * One unfinished batch per declared owner; no native references or durable
 * commands live here. Epoch changes discard this whole object. */
final class FrontierV3CombatDecisions {
    interface Submit {
        Optional<CompletableFuture<List<MeleeDecisionAdvice.Recommendation>>> batch(ScheduledExecutionOwner owner,
                List<Supplier<MeleeDecisionAdvice.Recommendation>> calculations);
    }
    private final Map<ScheduledExecutionOwner,CompletableFuture<List<MeleeDecisionAdvice.Recommendation>>> pending=new LinkedHashMap<>();
    private static final int MAX_READY=FrontierV3PekkoRuntime.REALTIME_BATCH_SIZE*(FrontierV3PekkoRuntime.MAX_WORKERS+1);
    private final Map<ActorExecutionId,MeleeDecisionAdvice.Recommendation> ready=new LinkedHashMap<>();
    private final Map<ScheduledExecutionOwner,List<MeleeDecisionAdvice>> captured=new LinkedHashMap<>();
    private int capturedCount;
    private String gate="NOT_READY";
    String gate(){return gate;}
    List<ActorExecutionId> readyExecutions(){return List.copyOf(ready.keySet());}
    void poll(long tick,long serverTick){
        var iterator=pending.values().iterator();
        while(iterator.hasNext()){
            var future=iterator.next();if(!future.isDone())continue;
            iterator.remove();
            if(future.isCancelled())continue;
            // Worker failure is explicit, never silently converted to a wait/empty plan.
            for(var result:future.join()){
                var key=result.input().order().execution();var prior=ready.get(key);
                if(prior==null || prior.input().serverTick()<=result.input().serverTick())ready.put(key,result);
                while(ready.size()>MAX_READY)ready.remove(ready.keySet().iterator().next());
            }
        }
        ready.values().removeIf(value->value.input().expired(tick,serverTick));
    }
    void capture(MeleeDecisionAdvice input){
        // The native sensing pass itself is bounded to 32. Do not accumulate
        // observations behind an unfinished batch or retain a future input queue.
        if(capturedCount<FrontierV3PekkoRuntime.REALTIME_BATCH_SIZE && !pending.containsKey(input.owner())){
            var batch=captured.computeIfAbsent(input.owner(),ignored->new ArrayList<>());
            batch.add(input);capturedCount++;
        }
    }
    void discard(ActorExecutionId execution){ready.remove(execution);}
    Optional<MeleeDecisionAdvice.Recommendation> recommendation(MeleeDecisionAdvice input){
        var result=ready.remove(input.order().execution());
        if(result==null){gate="NOT_READY";return Optional.empty();}
        var invalid=result.invalidation(input);
        if(invalid.isPresent()){
            gate="STALE_"+invalid.orElseThrow();
            if(invalid.orElseThrow()==MeleeDecisionAdvice.Invalidation.STANCE)
                gate+="_"+result.input().stanceChange(input).orElseThrow();
            return Optional.empty();
        }
        gate="READY";return Optional.of(result);
    }
    void flush(Submit submit){
        try{
            for(var entry:captured.entrySet()){
                var calculations=entry.getValue().stream().<Supplier<MeleeDecisionAdvice.Recommendation>>map(input->input::calculate).toList();
                submit.batch(entry.getKey(),calculations).ifPresent(future->pending.put(entry.getKey(),future));
            }
        }finally{captured.clear();capturedCount=0;}
    }
    void close(){pending.values().forEach(future->future.cancel(false));pending.clear();ready.clear();captured.clear();capturedCount=0;}
}
