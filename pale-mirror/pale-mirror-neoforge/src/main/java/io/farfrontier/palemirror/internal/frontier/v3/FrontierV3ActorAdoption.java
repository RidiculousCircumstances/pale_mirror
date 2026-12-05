package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorKind;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Objects;

/**
 * Recovery evidence for an inactive-carrier to live-body transfer awaiting entity
 * persistence. Neither endpoint is permission to recreate a body: reconciliation
 * still needs the actual physical evidence. This receipt owns no actor state.
 */
record FrontierV3ActorAdoption(FrontierV3AmbientCarrierLedger.Carrier predecessor,
                             FrontierV3ActorOwnerBinding admittedBinding,
                             java.util.Optional<FrontierV3ActorBodyDeparture> predecessorDeparture,
                             boolean predecessorSaved) {
    private static final int FORMAT = 4;

    FrontierV3ActorAdoption(FrontierV3AmbientCarrierLedger.Carrier predecessor,
                           FrontierV3ActorOwnerBinding admittedBinding) {
        this(predecessor, admittedBinding, java.util.Optional.empty(), false);
    }

    FrontierV3ActorAdoption {
        Objects.requireNonNull(predecessor, "predecessor");
        Objects.requireNonNull(admittedBinding, "admitted binding");
        Objects.requireNonNull(predecessorDeparture, "predecessor departure");
        if (predecessorSaved && predecessorDeparture.isEmpty()
                || predecessorDeparture.filter(value -> !value.identity().equals(predecessor.identity())).isPresent())
            throw new IllegalArgumentException("adoption undo has foreign saved custody");
        var admitted = admittedBinding.declaration();
        var old = predecessor.identity();
        if (!old.actorId().equals(admitted.actorId()) || !old.entityId().equals(admitted.entityId())
                || old.kind() != admitted.kind()
                || admitted.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY
                || admitted.epoch() <= old.epoch()) {
            throw new IllegalArgumentException("invalid actor adoption endpoints");
        }
    }

    /** Exact generation comparison, not an acknowledgement that a save occurred. */
    boolean matches(FrontierV3ActorOwnerBinding observed) {
        return admittedBinding.equals(observed);
    }

    FrontierV3ActorCarrierComposition.Declaration admitted() { return admittedBinding.declaration(); }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("format", FORMAT);
        // Keep the declaration's authority revision independent of the two owner
        // clocks. Never reconstruct its owner/revision from the recipient tuple.
        tag.put("predecessor", saveDeclaration(predecessor.identity()));
        tag.putLong("physicalRevision", predecessor.physicalRevision());
        tag.putLong("ambientRevision", predecessor.ambientRevision());
        tag.put("admitted", admittedBinding.save());
        tag.putBoolean("predecessorDeparturePresent", predecessorDeparture.isPresent());
        predecessorDeparture.ifPresent(value -> tag.put("predecessorDeparture", value.save()));
        tag.putBoolean("predecessorSaved", predecessorSaved);
        return tag;
    }

    static FrontierV3ActorAdoption load(CompoundTag tag) {
        if (!tag.contains("format", Tag.TAG_INT) || tag.getInt("format") != FORMAT
                || !tag.contains("predecessor", Tag.TAG_COMPOUND) || !tag.contains("admitted", Tag.TAG_COMPOUND)
                || !tag.contains("predecessorDeparturePresent", Tag.TAG_BYTE)
                || !tag.contains("predecessorSaved", Tag.TAG_BYTE)
                || tag.getBoolean("predecessorDeparturePresent") != tag.contains("predecessorDeparture", Tag.TAG_COMPOUND)
                || !tag.contains("physicalRevision", Tag.TAG_LONG) || !tag.contains("ambientRevision", Tag.TAG_LONG)) {
            throw new IllegalStateException("incomplete or incompatible actor adoption");
        }
        try {
            return new FrontierV3ActorAdoption(new FrontierV3AmbientCarrierLedger.Carrier(
                    loadDeclaration(tag.getCompound("predecessor")), tag.getLong("physicalRevision"),
                    tag.getLong("ambientRevision")), FrontierV3ActorOwnerBinding.load(tag.getCompound("admitted")),
                    tag.getBoolean("predecessorDeparturePresent")
                        ? java.util.Optional.of(FrontierV3ActorBodyDeparture.load(tag.getCompound("predecessorDeparture")))
                        : java.util.Optional.empty(), tag.getBoolean("predecessorSaved"));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("invalid actor adoption", invalid);
        }
    }

    static CompoundTag saveDeclaration(FrontierV3ActorCarrierComposition.Declaration declaration) {
        var tag = new CompoundTag();
        tag.putString("actor", declaration.actorId().value());
        tag.putUUID("uuid", declaration.entityId());
        tag.putString("kind", declaration.kind().name());
        tag.putString("owner", declaration.owner().name());
        tag.putString("representation", declaration.representation().name());
        tag.putLong("revision", declaration.authorityRevision());
        tag.putLong("epoch", declaration.epoch());
        return tag;
    }

    static FrontierV3ActorCarrierComposition.Declaration loadDeclaration(CompoundTag tag) {
        if (!tag.contains("actor", Tag.TAG_STRING) || !tag.hasUUID("uuid")
                || !tag.contains("kind", Tag.TAG_STRING) || !tag.contains("owner", Tag.TAG_STRING)
                || !tag.contains("representation", Tag.TAG_STRING) || !tag.contains("revision", Tag.TAG_LONG)
                || !tag.contains("epoch", Tag.TAG_LONG)) {
            throw new IllegalStateException("incomplete actor adoption declaration");
        }
        return new FrontierV3ActorCarrierComposition.Declaration(new SubjectId(tag.getString("actor")),
                ActorKind.valueOf(tag.getString("kind")),
                FrontierV3ActorCarrierComposition.Owner.valueOf(tag.getString("owner")), tag.getUUID("uuid"),
                FrontierV3ActorCarrierComposition.Representation.valueOf(tag.getString("representation")),
                tag.getLong("revision"), tag.getLong("epoch"));
    }
}
