package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import net.minecraft.world.entity.Mob;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Captured command authority, not a lookup that reauthorizes yesterday's command. */
record FrontierV3ActorActuation(ActorActuationId id, Source source) {
    @FunctionalInterface interface Source { Optional<Read> current(); }
    record Read(ActorActuationFacts authority, FrontierV3ActuationNavigation navigation) {
        Read { Objects.requireNonNull(authority); Objects.requireNonNull(navigation); }
    }
    FrontierV3ActorActuation {
        Objects.requireNonNull(id, "captured actuation identity");
        Objects.requireNonNull(source, "live read-only authority source");
    }

    static Source fromWorld(ActorExecutionId execution, Supplier<Optional<FrontierWorldState>> currentState) {
        return new FrontierV3WorldActuationSource(execution, currentState);
    }

    static FrontierV3ActorActuation capture(FrontierWorldState basis, Mob body, ActorExecutionId execution,
                                           Supplier<Optional<FrontierWorldState>> currentState) {
        var read = new FrontierV3WorldActuationSource(execution, currentState).read(basis).orElseThrow(() -> new IllegalArgumentException("actor has no current physical facts"));
        return capture(read, body, execution, fromWorld(execution, currentState));
    }

    /** Independently owned facts enter the same physical checks as every existing caller. */
    static FrontierV3ActorActuation capture(Read basis, Mob body, ActorExecutionId execution, Source source) {
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElseThrow(
                () -> new IllegalArgumentException("actuation requires the body's complete declaration"));
        var actuation = new FrontierV3ActorActuation(new ActorActuationId(
                new ActorBodyId(declaration.actorId(), declaration.epoch()), execution), source);
        actuation.require(basis, declaration);
        requireEnvelope(basis.authority(), declaration.actorId(), body);
        return actuation;
    }

    /** The already declared body tuple validates identity; activity/scene owner never supplies it. */
    void require(Read state, FrontierV3ActorCarrierComposition.Declaration declaration) {
        require(state.authority(), id, declaration);
    }
    private static void require(ActorActuationFacts state, ActorActuationId id, FrontierV3ActorCarrierComposition.Declaration declaration) {
        state.require(id);
        requireDeclaration(state, id.body(), declaration);
    }
    private static void requireDeclaration(ActorActuationFacts state, ActorBodyId body, FrontierV3ActorCarrierComposition.Declaration declaration) {
        var actor = state.location();
        if (!declaration.actorId().equals(body.actorId())
                || declaration.epoch() != body.physicalEpoch()
                || declaration.kind() != actor.kind()
                || declaration.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY
                || !declaration.entityId().equals(ActorBodyId.entityId(state.world(), body.actorId())))
            throw new IllegalArgumentException("actuation does not address this exact live body incarnation");
    }

    boolean current(Mob body) {
        return source.current().map(read -> current(read.authority(), id, body)).orElse(false);
    }
    /** Inventory and other atomic effects use the same body checks without requiring navigation advice. */
    static boolean current(ActorActuationFacts state, ActorActuationId captured, Mob body) {
        if (body == null || body.isRemoved() || !body.isAlive()) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body);
        if (declaration.isEmpty()) return false;
        try { require(state, captured, declaration.orElseThrow()); }
        catch (IllegalArgumentException stale) { return false; }
        requireEnvelope(state, declaration.orElseThrow().actorId(), body);
        return true;
    }

    /** Pending handoff revokes activity, while its exact body can still stop obsolete native steering. */
    static boolean currentBody(ActorActuationFacts state, ActorBodyId captured, Mob body) {
        if (body == null || body.isRemoved() || !body.isAlive() || !state.actorId().equals(captured.actorId())) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if (declaration == null || !body.getUUID().equals(ActorBodyId.entityId(state.world(), captured.actorId()))) return false;
        try {
            io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.requireRunningBody(state.location(), state.body().orElse(null), captured);
            requireDeclaration(state, captured, declaration);
        } catch (IllegalArgumentException stale) { return false; }
        requireEnvelope(state, captured.actorId(), body); return true;
    }

    /** A retained navigation order is revoked by its owner, not by scheduler age. */
    boolean currentMovement(io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order) {
        var state = source.current();
        if (state.isEmpty()) return false;
        try { state.orElseThrow().authority().require(id); }
        catch (IllegalArgumentException stale) { return false; }
        return state.orElseThrow().navigation().permitsMovement(order);
    }

    /** Registered activity owner validates its own retained goal. The native
     * navigator never interprets a field cursor, production stage or recipe. */
    boolean currentActivityGoal(io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order) {
        var state = source.current();
        if (state.isEmpty()) return false;
        try { state.orElseThrow().authority().require(id); }
        catch (IllegalArgumentException stale) { return false; }
        if (!order.actorId().equals(id.execution().actorId()) || !order.ownerId().equals(id.execution().activityOwnerId())) return false;
        return state.orElseThrow().navigation().permitsActivityGoal(order);
    }

    void movementChangedIfCurrent(Mob body) {
        source.current().filter(read -> current(read.authority(), id, body))
                .ifPresent(read -> read.navigation().movementChanged());
    }
    Optional<FrontierV3ActuationNavigation> navigation() {
        return source.current().map(read -> { read.authority().require(id); return read.navigation(); });
    }

    private static void requireEnvelope(ActorActuationFacts state, io.farfrontier.palemirror.frontier.v3.api.SubjectId actorId, Mob body) {
        var profile = state.location().navigationProfile();
        if(FrontierV3RestingPose.sleepingDimensions(body)){
            var standing=body.getDimensions(net.minecraft.world.entity.Pose.STANDING);
            var sleeping=body.getDimensions(net.minecraft.world.entity.Pose.SLEEPING);
            if(profile.matchesDimensions(standing.width(),standing.height())&&Math.abs(body.getBbWidth()-sleeping.width())<0.001
                    &&Math.abs(body.getBbHeight()-sleeping.height())<0.001)return;
        }
        if (!profile.matchesDimensions(body.getBbWidth(), body.getBbHeight()))
            throw new IllegalStateException("navigation envelope mismatch for " + actorId + ": declared=" + profile
                    + "; observed=" + body.getBbWidth() + "x" + body.getBbHeight());
    }
    Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> navigationProfile() {
        return source.current().map(state -> {
            state.authority().require(id);
            return state.authority().location().navigationProfile();
        });
    }

    boolean current(FrontierV3ActorCarrierComposition.Declaration declaration) {
        var state = source.current();
        if (state.isEmpty()) return false;
        try {
            require(state.orElseThrow(), declaration);
            return true;
        } catch (IllegalArgumentException stale) {
            return false;
        }
    }
}
