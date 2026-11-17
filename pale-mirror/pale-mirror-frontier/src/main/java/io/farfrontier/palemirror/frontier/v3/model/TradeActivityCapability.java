package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.execution.*;

/** Metadata for the independent trade owner. The retired aggregate must never
 * dispatch this family; its actual checkpoints use the registered owner ports. */
public final class TradeActivityCapability implements ActorActivityCapability {
    public ActorActivityKind kind() { return ActorActivityKind.TRADE_TRANSPORT; }
    public Interruption interruption() { return Interruption.RETAIN_CONTINUATION; }
    private IllegalArgumentException independent() { return new IllegalArgumentException("trade transport requires its independent owner publication"); }
    public void validateReference(FrontierWorldState state, ActorExecutionId execution) { throw independent(); }
    public void validateAmbientRelease(FrontierWorldState state, ActorExecutionId execution) { throw independent(); }
    public ActorActivityBodyCheckpoint bodyCheckpoint() { return request -> { throw independent(); }; }
    public ActorActivityResumption resumptionReference() { return request -> { throw independent(); }; }
    public java.util.Optional<ActorActivityDeath> deathAcknowledgement() { return java.util.Optional.of((state, execution, tick) -> { throw independent(); }); }
    public boolean permitsAmbientMotion(FrontierWorldState state, ActorExecutionId execution, AmbientActorLease lease) { throw independent(); }
    public ActorActivityCheckpoint checkpoint(FrontierWorldState state, ActorExecutionId execution) { throw independent(); }
    public FrontierWorldState pause(FrontierWorldState state, ActorExecutionId execution, long tick) { throw independent(); }
    public FrontierWorldState resume(FrontierWorldState state, ActorExecutionId execution, long tick) { throw independent(); }
    public FrontierWorldState release(FrontierWorldState state, ActorExecutionId execution) { throw independent(); }
}
