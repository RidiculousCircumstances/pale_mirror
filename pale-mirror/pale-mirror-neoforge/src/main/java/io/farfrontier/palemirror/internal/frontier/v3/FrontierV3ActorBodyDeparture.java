package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerEvent;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.util.Objects;
import java.util.Optional;

/** Exact physical unload evidence. Neither a scene identity nor an activity owns the body. */
record FrontierV3ActorBodyDeparture(FrontierV3ActorCarrierComposition.Declaration identity, long residenceGeneration,
        SceneMemberPosition observed, BodyPosition canonicalBody, FixedScalar canonicalHealth,
        Optional<ActorExecutionId> executionAtCapture,
        Optional<FrontierV3ActorBodyDeparture.HandStack> offhand,
        Optional<FrontierV3ActorBodyDeparture.HandStack> mainhand, Optional<FrontierV3StoredAttachedStorage> attachedStorage,
        Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> departurePose,
        FrontierV3ActorPocketEvidence.Pockets pockets) {
    FrontierV3ActorBodyDeparture(FrontierV3ActorCarrierComposition.Declaration identity,long residenceGeneration,
            SceneMemberPosition observed,BodyPosition canonicalBody,FixedScalar canonicalHealth,Optional<ActorExecutionId> execution,
            Optional<HandStack> offhand,Optional<HandStack> mainhand,Optional<FrontierV3StoredAttachedStorage> storage,
            Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> pose) {
        this(identity,residenceGeneration,observed,canonicalBody,canonicalHealth,execution,offhand,mainhand,storage,pose,FrontierV3ActorPocketEvidence.Pockets.empty());
    }
    FrontierV3ActorBodyDeparture(FrontierV3ActorCarrierComposition.Declaration identity,long residenceGeneration,
            SceneMemberPosition observed,BodyPosition canonicalBody,FixedScalar canonicalHealth,Optional<ActorExecutionId> execution,
            Optional<HandStack> offhand,Optional<HandStack> mainhand,Optional<FrontierV3StoredAttachedStorage> storage) {
        this(identity,residenceGeneration,observed,canonicalBody,canonicalHealth,execution,offhand,mainhand,storage,Optional.empty());
    }
    FrontierV3ActorBodyDeparture(FrontierV3ActorCarrierComposition.Declaration identity, long residenceGeneration,
            SceneMemberPosition observed, BodyPosition canonicalBody, FixedScalar canonicalHealth, Optional<ActorExecutionId> execution,
            Optional<HandStack> offhand, Optional<HandStack> mainhand) {
        this(identity, residenceGeneration, observed, canonicalBody, canonicalHealth, execution, offhand, mainhand, Optional.empty());
    }
    record HandStack(String itemKind, int quantity, Optional<SubjectId> exactItemId, java.util.Map<String, Integer> components,
            Optional<CanonicalOwnerId> exactOwner) {
        HandStack(String itemKind,int quantity,Optional<SubjectId> exactItemId,java.util.Map<String,Integer> components) {this(itemKind,quantity,exactItemId,components,Optional.empty());}
        HandStack(String itemKind, int quantity, Optional<SubjectId> exactItemId) { this(itemKind, quantity, exactItemId, java.util.Map.of()); }
        HandStack(String itemKind, int quantity) { this(itemKind, quantity, Optional.empty()); }
        HandStack {
            Objects.requireNonNull(exactItemId);Objects.requireNonNull(exactOwner);
            if(exactOwner.filter(owner->owner.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY || exactItemId.filter(owner.subject()::equals).isEmpty()).isPresent())
                throw new IllegalArgumentException("hand evidence has a foreign exact owner");
            components = FrontierV3HandComponents.validate(components);
            if (itemKind == null || !itemKind.matches("[a-z][a-z0-9_-]{0,31}:[a-z0-9][a-z0-9_./-]{0,127}")
                    || quantity < 1 || quantity > 64) throw new IllegalArgumentException("invalid saved actor hand");
        }
        void writeIdentity(CompoundTag tag) {
            exactItemId.ifPresent(id -> tag.putString("exactItemId", id.value()));
            FrontierV3HandComponents.write(tag, components);
            exactOwner.ifPresent(owner->tag.put("exactOwner",FrontierV3OwnedExactAddress.write(owner)));
        }
        static Optional<CanonicalOwnerId> readOwner(CompoundTag tag) {
            if(!tag.contains("exactOwner"))return Optional.empty();
            if(!tag.contains("exactOwner",Tag.TAG_COMPOUND))throw new IllegalArgumentException("invalid saved exact hand owner");
            return Optional.of(FrontierV3OwnedExactAddress.read(tag.getCompound("exactOwner"),readIdentity(tag).orElseThrow(()->new IllegalArgumentException("owned hand has no exact identity"))));
        }
        static Optional<SubjectId> readIdentity(CompoundTag tag) {
            if (!tag.contains("exactItemId")) return Optional.empty();
            if (!tag.contains("exactItemId", Tag.TAG_STRING)) throw new IllegalStateException("invalid exact hand identity");
            return Optional.of(new SubjectId(tag.getString("exactItemId")));
        }
    }
    FrontierV3ActorBodyDeparture {
        Objects.requireNonNull(identity); Objects.requireNonNull(observed);
        Objects.requireNonNull(canonicalBody); Objects.requireNonNull(canonicalHealth);
        Objects.requireNonNull(executionAtCapture); Objects.requireNonNull(offhand); Objects.requireNonNull(mainhand);
        Objects.requireNonNull(attachedStorage);
        Objects.requireNonNull(departurePose);Objects.requireNonNull(pockets);
        departurePose.ifPresent(pose->pose.requireActor(new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(identity.actorId(),identity.epoch()),observed.body(),true));
        if (identity.representation() != FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER
                || residenceGeneration < 1L || !identity.actorId().equals(observed.actorId())
                || canonicalHealth.compareTo(FixedScalar.ZERO) <= 0
                || observed.health().compareTo(FixedScalar.ZERO) <= 0
                || executionAtCapture.filter(id -> !id.actorId().equals(identity.actorId())).isPresent())
            throw new IllegalArgumentException("invalid actor body departure");
    }

    static Optional<ActorExecutionId> execution(FrontierWorldState state, SubjectId actor) {
        var retained = state.actorExecutions().actors().get(actor);
        return retained == null ? Optional.empty() : retained.current();
    }

    boolean current(FrontierWorldState state) {
        var actor = state.actorLocations().get(identity.actorId());
        return actor != null && actor.condition().status() == ActorLifeStatus.ALIVE
                && current(ActorBodyAuthority.ownedState(state, identity.actorId()));
    }

    boolean current(ActorBodyState state) {
        var actor = state.location();
        return (actor.body().equals(canonicalBody) && actor.condition().health().equals(canonicalHealth)
                    || actor.body().equals(observed.body()) && actor.condition().health().equals(observed.health()))
                && FrontierV3ActorBodyRecognition.declaration(state, identity.liveBody(identity.owner(), 0L, identity.epoch()));
    }

    /** One inspection may finish after unload captured its published baseline.
     * Its durable receipt proves that exact intervening transition; arbitrary
     * movement, COLD travel and another body/execution cannot rebase this witness.
     */
    boolean current(ActorBodyOwnerState owner) {
        var state = owner.body();
        if (current(state)) return true;
        var accepted = owner.lastAccepted().orElse(null);
        if (accepted == null
                || !(accepted.change() instanceof ActorBodyOwnerEvent.Observed change)
                || !(change.observation() instanceof ActorBodyInspected inspection)) return false;
        return inspection.source() == ActorBodyInspected.Source.INDEXED_LIVING
                && inspection.body().equals(new ActorBodyId(identity.actorId(), identity.epoch()))
                && inspection.expectedBody().equals(canonicalBody) && inspection.expectedHealth().equals(canonicalHealth)
                && inspection.expectedExecution().equals(executionAtCapture)
                && inspection.observedBody().equals(state.location().body())
                && inspection.observedHealth().equals(state.location().condition().health())
                && inspection.observedDeparturePose().equals(state.location().departurePose())
                && FrontierV3ActorBodyRecognition.declaration(state, identity.liveBody(identity.owner(), 0L, identity.epoch()));
    }

    /** Activity may have changed while the exact native save was completing. Keep the captured context. */
    io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyUnloaded unload(ActorBodyOwnerState owner) {
        if(!current(owner))throw new IllegalArgumentException("departure lost its exact physical body publication");
        var state=owner.body();
        return new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyUnloaded(new ActorBodyId(identity.actorId(),identity.epoch()),
                state.location().body(),state.location().condition().health(),observed.body(),observed.health(),executionAtCapture,state.location().departurePose(),departurePose);
    }

    /** A dependent saved inventory may drain after body retirement, never after reincarnation. */
    boolean retainedForDependentCheckpoint(FrontierWorldState state) {
        if (current(state)) return true;
        var actor = state.actorLocations().get(identity.actorId());
        return actor != null && actor.kind() == identity.kind()
                && identity.entityId().equals(SceneLease.deterministicEntityId(state.bootstrap().worldId(), identity.actorId()))
                && ActorBodyAuthority.retainsRetiredDeparture(state,
                    new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(identity.actorId(), identity.epoch()));
    }

    boolean matches(FrontierV3SceneDeparture receipt) {
        return residenceGeneration == receipt.residenceGeneration()
                && identity.equals(receipt.carrier().identity()) && observed.equals(receipt.observed())
                && canonicalHealth.equals(receipt.canonicalHealthAtCapture())
                && offhand.equals(receipt.offhand()) && mainhand.equals(receipt.mainhand());
    }

    boolean matches(FrontierV3AmbientDeparture receipt) {
        return residenceGeneration == receipt.residenceGeneration()
                && identity.equals(receipt.carrier().identity()) && observed.equals(receipt.observed())
                && canonicalBody.equals(receipt.canonicalBodyAtCapture())
                && canonicalHealth.equals(receipt.canonicalHealthAtCapture());
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.put("identity", FrontierV3ActorAdoption.saveDeclaration(identity));
        tag.putLong("residenceGeneration", residenceGeneration);
        position(tag, "observed", observed.body()); position(tag, "canonical", canonicalBody);
        tag.putLong("health", observed.health().raw()); tag.putLong("canonicalHealth", canonicalHealth.raw());
        tag.putBoolean("hasExecution", executionAtCapture.isPresent());
        executionAtCapture.ifPresent(id -> {
            var execution = new CompoundTag(); execution.putString("actor", id.actorId().value());
            execution.putString("kind", id.activityKind().name()); execution.putString("owner", id.activityOwnerId().value());
            execution.putLong("generation", id.generation()); tag.put("execution", execution);
        });
        hand(tag, "offhand", offhand); hand(tag, "mainhand", mainhand);
        attachedStorage.ifPresent(storage -> tag.put("attachedStorage", storage.save()));
        tag.putByteArray("departurePose",io.farfrontier.palemirror.frontier.v3.persistence.ActorDeparturePoseCodec.encode(departurePose));
        tag.put("pockets",pockets.save());
        return tag;
    }

    static FrontierV3ActorBodyDeparture load(CompoundTag tag) {
        if (!tag.contains("identity", Tag.TAG_COMPOUND) || !tag.contains("residenceGeneration", Tag.TAG_LONG)
                || !tag.contains("health", Tag.TAG_LONG)
                || !tag.contains("canonicalHealth", Tag.TAG_LONG) || !tag.contains("hasExecution", Tag.TAG_BYTE)
                || !tag.contains("departurePose",Tag.TAG_BYTE_ARRAY) || !tag.contains("pockets",Tag.TAG_COMPOUND))
            throw new IllegalStateException("incomplete actor body departure");
        var identity = FrontierV3ActorAdoption.loadDeclaration(tag.getCompound("identity"));
        Optional<ActorExecutionId> execution = Optional.empty();
        if (tag.getBoolean("hasExecution")) {
            if (!tag.contains("execution", Tag.TAG_COMPOUND)) throw new IllegalStateException("missing captured execution");
            var value = tag.getCompound("execution");
            if (!value.contains("actor", Tag.TAG_STRING) || !value.contains("kind", Tag.TAG_STRING)
                    || !value.contains("owner", Tag.TAG_STRING) || !value.contains("generation", Tag.TAG_LONG))
                throw new IllegalStateException("incomplete captured execution");
            execution = Optional.of(new ActorExecutionId(new SubjectId(value.getString("actor")),
                    ActorActivityKind.valueOf(value.getString("kind")), new SubjectId(value.getString("owner")),
                    value.getLong("generation")));
        } else if (tag.contains("execution")) throw new IllegalStateException("unexpected captured execution");
        return new FrontierV3ActorBodyDeparture(identity, tag.getLong("residenceGeneration"),
                new SceneMemberPosition(identity.actorId(), position(tag, "observed"), new FixedScalar(tag.getLong("health"))),
                position(tag, "canonical"), new FixedScalar(tag.getLong("canonicalHealth")), execution,
                hand(tag, "offhand"), hand(tag, "mainhand"), tag.contains("attachedStorage", Tag.TAG_COMPOUND)
                    ? Optional.of(FrontierV3StoredAttachedStorage.load(tag.getCompound("attachedStorage"))) : Optional.empty(),
                io.farfrontier.palemirror.frontier.v3.persistence.ActorDeparturePoseCodec.decode(tag.getByteArray("departurePose")),
                FrontierV3ActorPocketEvidence.Pockets.load(tag.getCompound("pockets")));
    }

    private static void position(CompoundTag tag, String key, BodyPosition position) {
        tag.putInt(key + "X", position.x()); tag.putInt(key + "Y", position.y()); tag.putInt(key + "Z", position.z());
    }
    private static BodyPosition position(CompoundTag tag, String key) {
        if (!tag.contains(key + "X", Tag.TAG_INT) || !tag.contains(key + "Y", Tag.TAG_INT)
                || !tag.contains(key + "Z", Tag.TAG_INT)) throw new IllegalStateException("incomplete captured body position");
        return new BodyPosition(tag.getInt(key + "X"), tag.getInt(key + "Y"), tag.getInt(key + "Z"));
    }
    static void hand(CompoundTag tag, String key, Optional<FrontierV3ActorBodyDeparture.HandStack> hand) {
        tag.putBoolean(key + "Present", hand.isPresent());
        hand.ifPresent(stack -> {
            var value = new CompoundTag(); value.putString("item", stack.itemKind()); value.putInt("count", stack.quantity());
            stack.writeIdentity(value);
            tag.put(key, value);
        });
    }
    static Optional<FrontierV3ActorBodyDeparture.HandStack> hand(CompoundTag tag, String key) {
        if (!tag.contains(key + "Present", Tag.TAG_BYTE)) throw new IllegalStateException("missing hand evidence declaration");
        if (!tag.getBoolean(key + "Present")) {
            if (tag.contains(key)) throw new IllegalStateException("unexpected hand evidence");
            return Optional.empty();
        }
        if (!tag.contains(key, Tag.TAG_COMPOUND)) throw new IllegalStateException("missing hand evidence");
        var value = tag.getCompound(key);
        if (!value.contains("item", Tag.TAG_STRING) || !value.contains("count", Tag.TAG_INT))
            throw new IllegalStateException("incomplete hand evidence");
        return Optional.of(new FrontierV3ActorBodyDeparture.HandStack(value.getString("item"), value.getInt("count"), HandStack.readIdentity(value), FrontierV3HandComponents.read(value), HandStack.readOwner(value)));
    }
}
