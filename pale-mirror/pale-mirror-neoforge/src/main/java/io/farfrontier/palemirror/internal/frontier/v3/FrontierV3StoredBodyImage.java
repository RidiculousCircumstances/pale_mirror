package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.ActorKind;
import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import java.util.Optional;
import java.util.UUID;

/** Bounded exact native entity evidence; decoding cannot grant or release body custody. */
record FrontierV3StoredBodyImage(UUID id, String type, String actor, String kind, String owner, String representation,
                 long revision, long epoch, long residenceGeneration,
                 BodyPosition body, FixedScalar health,
                 Optional<FrontierV3ActorBodyDeparture.HandStack> offhand,
                 Optional<FrontierV3ActorBodyDeparture.HandStack> mainhand,
                 Optional<FrontierV3StoredAttachedStorage> attachedStorage,
                 Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> departurePose,
                 FrontierV3ActorPocketEvidence.Pockets pockets) {
    FrontierV3StoredBodyImage(UUID id,String type,String actor,String kind,String owner,String representation,long revision,long epoch,long residence,
            BodyPosition body,FixedScalar health,Optional<FrontierV3ActorBodyDeparture.HandStack> offhand,
            Optional<FrontierV3ActorBodyDeparture.HandStack> mainhand,Optional<FrontierV3StoredAttachedStorage> storage,
            Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> pose) {
        this(id,type,actor,kind,owner,representation,revision,epoch,residence,body,health,offhand,mainhand,storage,pose,FrontierV3ActorPocketEvidence.Pockets.empty());
    }
    FrontierV3StoredBodyImage(UUID id,String type,String actor,String kind,String owner,String representation,long revision,long epoch,long residence,
            BodyPosition body,FixedScalar health,Optional<FrontierV3ActorBodyDeparture.HandStack> offhand,
            Optional<FrontierV3ActorBodyDeparture.HandStack> mainhand,Optional<FrontierV3StoredAttachedStorage> storage) {
        this(id,type,actor,kind,owner,representation,revision,epoch,residence,body,health,offhand,mainhand,storage,Optional.empty());
    }
    FrontierV3StoredBodyImage(UUID id, String type, String actor, String kind, String owner, String representation,
              long revision, long epoch, long residenceGeneration, BodyPosition body, FixedScalar health,
              Optional<FrontierV3ActorBodyDeparture.HandStack> offhand, Optional<FrontierV3ActorBodyDeparture.HandStack> mainhand) {
        this(id, type, actor, kind, owner, representation, revision, epoch, residenceGeneration, body, health, offhand, mainhand, Optional.empty());
    }
    FrontierV3StoredBodyImage(UUID id, String type, String actor, String kind, String owner, String representation,
              long revision, long epoch, long residenceGeneration,
              BodyPosition body, FixedScalar health, Optional<FrontierV3ActorBodyDeparture.HandStack> offhand) {
        this(id, type, actor, kind, owner, representation, revision, epoch, residenceGeneration,
                body, health, offhand, Optional.empty());
    }
    FrontierV3StoredBodyImage(UUID id, String type, String actor, String kind, String owner, String representation,
              long revision, long epoch, long residenceGeneration,
              BodyPosition body, FixedScalar health) {
        this(id, type, actor, kind, owner, representation, revision, epoch, residenceGeneration,
                body, health, Optional.empty(), Optional.empty());
    }

    static Optional<FrontierV3StoredBodyImage> from(CompoundTag entity) {
        if (!entity.hasUUID("UUID") || !entity.contains("id", Tag.TAG_STRING)
                || !entity.contains("NeoForgeData", Tag.TAG_COMPOUND)
                || !entity.contains("Pos", Tag.TAG_LIST) || !entity.contains("Health", Tag.TAG_FLOAT)) return Optional.empty();
        var tag = entity.getCompound("NeoForgeData");
        final FrontierV3ActorCarrierComposition.Owner declaredOwner;
        try { declaredOwner = FrontierV3ActorCarrierComposition.Owner.valueOf(
                tag.getString(FrontierV3ActorCarrierComposition.OWNER_KEY)); }
        catch (IllegalArgumentException missingOrUnknown) { return Optional.empty(); }
        if (!tag.contains(FrontierV3ActorCarrierComposition.REVISION_KEY, Tag.TAG_LONG)
                || !tag.contains(FrontierV3ActorCarrierComposition.EPOCH_KEY, Tag.TAG_LONG)
                || !tag.contains(FrontierV3ActorBodyController.RESIDENCE_KEY, Tag.TAG_LONG)
                || tag.getLong(FrontierV3ActorBodyController.RESIDENCE_KEY) < 1L
                || tag.getLong(FrontierV3ActorCarrierComposition.REVISION_KEY) != 0L
                || tag.getLong(FrontierV3ActorCarrierComposition.EPOCH_KEY) < 1L) return Optional.empty();
        ListTag position = entity.getList("Pos", Tag.TAG_DOUBLE);
        if (position.size() != 3 || !position.equals(entity.get("Pos"))) return Optional.empty();
        String type = entity.getString("id"), actor = tag.getString(FrontierV3ActorCarrierComposition.ACTOR_KEY);
        String kind = tag.getString(FrontierV3ActorCarrierComposition.KIND_KEY);
        String owner = tag.getString(FrontierV3ActorCarrierComposition.OWNER_KEY);
        String representation = tag.getString(FrontierV3ActorCarrierComposition.REPRESENTATION_KEY);
        if (type.length() > 64 || actor.isEmpty() || actor.length() > 128 || kind.length() > 32
                || representation.length() > 32) return Optional.empty();
        double x = position.getDouble(0), y = position.getDouble(1), z = position.getDouble(2);
        float health = entity.getFloat("Health");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(health) || health <= 0.0F) return Optional.empty();
        var observedBody = FrontierV3BodyObservationSave.read(entity, x, y, z);
        if (observedBody.isEmpty()) return Optional.empty();
        Optional<FrontierV3ActorBodyDeparture.HandStack> offhand = Optional.empty();
        Optional<FrontierV3ActorBodyDeparture.HandStack> mainhand = Optional.empty();
        final FrontierV3ActorPocketEvidence.Pockets pockets;
        try {pockets=FrontierV3ActorPocketEvidence.saved(entity);}
        catch(IllegalArgumentException | IllegalStateException invalidInventory){return Optional.empty();}
        if (entity.contains("HandItems", Tag.TAG_LIST)) {
            ListTag hands = entity.getList("HandItems", Tag.TAG_COMPOUND);
            if (hands.size() != 2) return Optional.empty();
            CompoundTag held = hands.getCompound(1);
            CompoundTag main = hands.getCompound(0);
            try {
                mainhand = FrontierV3ActorHandEvidence.saved(main);
                offhand = FrontierV3ActorHandEvidence.saved(held);
            } catch (IllegalArgumentException invalidHand) { return Optional.empty(); }
        }
        return Optional.of(new FrontierV3StoredBodyImage(entity.getUUID("UUID"), type, actor, kind, owner, representation,
                tag.getLong(FrontierV3ActorCarrierComposition.REVISION_KEY),
                tag.getLong(FrontierV3ActorCarrierComposition.EPOCH_KEY),
                tag.getLong(FrontierV3ActorBodyController.RESIDENCE_KEY),
                observedBody.orElseThrow(),
                FrontierV3HealthObservation.survivor(health).orElseThrow(), offhand, mainhand,
                FrontierV3StoredAttachedStorage.fromEntitySave(entity),
                FrontierV3BodyObservationSave.readDepartureContact(entity,x,y,z).map(contact->
                        new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(
                                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new io.farfrontier.palemirror.frontier.v3.api.SubjectId(actor),tag.getLong(FrontierV3ActorCarrierComposition.EPOCH_KEY)),contact)),pockets));
    }

    boolean matches(FrontierV3SceneDeparture receipt) {
        var declaration = receipt.carrier().identity();
        return id.equals(declaration.entityId()) && actor.equals(declaration.actorId().value())
                && kind.equals(declaration.kind().name()) && owner.equals(declaration.owner().name())
                && representation.equals("LIVE_BODY") && revision == declaration.authorityRevision()
                && epoch == declaration.epoch() && residenceGeneration == receipt.residenceGeneration()
                && type.equals(FrontierV3ActorCarrierFactory.entityType(declaration.kind()))
                && body.equals(receipt.observed().body()) && health.equals(receipt.observed().health())
                && (receipt.offhand().isEmpty() || receipt.offhand().equals(offhand))
                && (receipt.mainhand().isEmpty() || receipt.mainhand().equals(mainhand));
    }
    boolean matches(FrontierV3AmbientDeparture receipt) {
        var declaration = receipt.carrier().identity();
        return id.equals(declaration.entityId()) && actor.equals(declaration.actorId().value())
                && kind.equals(declaration.kind().name()) && owner.equals(declaration.owner().name())
                && representation.equals("LIVE_BODY") && revision == declaration.authorityRevision()
                && epoch == declaration.epoch() && residenceGeneration == receipt.residenceGeneration()
                && type.equals(FrontierV3ActorCarrierFactory.entityType(declaration.kind()))
                && body.equals(receipt.observed().body()) && health.equals(receipt.observed().health());
    }
    boolean matches(FrontierV3ActorBodyDeparture receipt) {
        var declaration = receipt.identity();
        return id.equals(declaration.entityId()) && actor.equals(declaration.actorId().value())
                && kind.equals(declaration.kind().name()) && owner.equals(declaration.owner().name())
                && representation.equals("LIVE_BODY") && revision == declaration.authorityRevision()
                && epoch == declaration.epoch() && residenceGeneration == receipt.residenceGeneration()
                && type.equals(FrontierV3ActorCarrierFactory.entityType(declaration.kind()))
                && body.equals(receipt.observed().body()) && health.equals(receipt.observed().health())
                && offhand.equals(receipt.offhand()) && mainhand.equals(receipt.mainhand())
                && attachedStorage.equals(receipt.attachedStorage()) && departurePose.equals(receipt.departurePose())
                && pockets.equals(receipt.pockets());
    }
}
