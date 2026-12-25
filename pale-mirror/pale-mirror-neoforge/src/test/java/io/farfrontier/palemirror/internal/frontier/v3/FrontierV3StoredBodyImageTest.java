package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorKind;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.SceneMemberPosition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FrontierV3StoredBodyImageTest {
    @Test void loadedCornerSupportIsHistoricalEvidenceOnlyAtItsExactPoseAndNeverHidesChangedHealthOrHands() {
        var entity = storedChunk(9).getList("Entities", Tag.TAG_COMPOUND).getCompound(0);
        double x = 13.244, y = 65, z = 9.815;
        var surface = io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(12, 64, 10);
        var pos = entity.getList("Pos", Tag.TAG_DOUBLE);
        pos.set(0, DoubleTag.valueOf(x)); pos.set(1, DoubleTag.valueOf(y)); pos.set(2, DoubleTag.valueOf(z));
        var historical = FrontierV3BodyObservationSave.encode(new FrontierV3BodyObservation.Observation(
                surface.standingBody(), java.util.Optional.of(surface)), x, y, z);
        entity.put(FrontierV3BodyObservationSave.KEY, historical);
        var original = FrontierV3StoredBodyImage.from(entity).orElseThrow();
        var receipt = new FrontierV3ActorBodyDeparture(receipt(9).identity(), 1,
                new SceneMemberPosition(ACTOR, original.body(), original.health()), original.body(), FixedScalar.whole(20),
                java.util.Optional.empty(), original.offhand(), original.mainhand(), original.attachedStorage(), original.departurePose(), original.pockets());
        var loaded = new FrontierV3BodyObservationSave.LoadedPose(x, y, z, original.body(), original.departurePose().map(value -> value.contact()), historical);
        // Entity.load does not restore mainSupportingBlockPos. Its next save can
        // report the centre column instead of the unchanged corner-support cell.
        var centre = new BodyPosition(13, 65, 9);
        entity.put(FrontierV3BodyObservationSave.KEY, FrontierV3BodyObservationSave.encode(
                new FrontierV3BodyObservation.Observation(centre, java.util.Optional.empty()), x, y, z));
        assertFalse(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(receipt));
        assertTrue(loaded.preserve(entity, x, y, z));
        assertTrue(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(receipt));
        entity.putFloat("Health", 8);
        assertFalse(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(receipt), "historical support cannot hide a current health change");
        entity.putFloat("Health", 9);
        var changedHand = new CompoundTag(); changedHand.putString("id", "minecraft:iron_sword"); changedHand.putInt("count", 1);
        var hands = new ListTag(); hands.add(changedHand); hands.add(new CompoundTag()); entity.put("HandItems", hands);
        assertFalse(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(receipt), "current items are still compared");
        var shifted = entity.copy(); shifted.getList("Pos", Tag.TAG_DOUBLE).set(0, DoubleTag.valueOf(x + .01));
        shifted.put(FrontierV3BodyObservationSave.KEY, FrontierV3BodyObservationSave.encode(
                new FrontierV3BodyObservation.Observation(centre, java.util.Optional.empty()), x + .01, y, z));
        assertFalse(loaded.preserve(shifted, x + .01, y, z), "motion invalidates the loaded historical witness");
        assertFalse(FrontierV3StoredBodyImage.from(shifted).orElseThrow().matches(receipt));
    }
    @Test void savedSubCellContactRetainsNominalBodyAndRejectsShiftedOrIncompleteWitness() {
        var entity = storedChunk(9).getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        var surface = io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(12, 64, 10);
        var contact = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(surface, 12.925, 65, 10.5);
        entity.getList("Pos", net.minecraft.nbt.Tag.TAG_DOUBLE).set(0, DoubleTag.valueOf(contact.x()));
        entity.put(FrontierV3BodyObservationSave.KEY, FrontierV3BodyObservationSave.encode(
                new FrontierV3BodyObservation.Observation(surface.standingBody(), java.util.Optional.of(surface), java.util.Optional.of(contact)),
                contact.x(), contact.feetY(), contact.z()));
        var saved = FrontierV3StoredBodyImage.from(entity).orElseThrow();
        assertEquals(new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(ACTOR, 2), saved.departurePose().orElseThrow().body());
        assertEquals(contact, saved.departurePose().orElseThrow().contact());
        var retained = new FrontierV3ActorBodyDeparture(receipt(9).identity(), 1,
                new SceneMemberPosition(ACTOR, surface.standingBody(), FixedScalar.whole(9)), surface.standingBody(), FixedScalar.whole(20),
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(), saved.departurePose(), saved.pockets());
        assertEquals(retained, FrontierV3ActorBodyDeparture.load(retained.save()));
        assertTrue(saved.matches(retained));
        var encoded = retained.save(); encoded.remove("departurePose");
        assertThrows(IllegalStateException.class, () -> FrontierV3ActorBodyDeparture.load(encoded));
        entity.getList("Pos", net.minecraft.nbt.Tag.TAG_DOUBLE).set(0, DoubleTag.valueOf(12.924));
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty());
        entity.getList("Pos", net.minecraft.nbt.Tag.TAG_DOUBLE).set(0, DoubleTag.valueOf(contact.x()));
        entity.getCompound(FrontierV3BodyObservationSave.KEY).remove("contactY");
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty());
    }
    @Test void cancelledCrossbowChargeDoesNotInvalidateTheSavedBodyAndLoadedOrForeignPatchesStayRejected() {
        var entity = storedChunkWithWheat(4).getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        var hands = entity.getList("HandItems", net.minecraft.nbt.Tag.TAG_COMPOUND);
        var crossbow = new CompoundTag(); crossbow.putString("id", "minecraft:crossbow"); crossbow.putInt("count", 1);
        var components = new CompoundTag(); components.putInt("minecraft:damage", 2);
        var identity = new CompoundTag(); identity.putString(FrontierV3ExactItemPresentation.ITEM_ID_KEY, "item:saved-crossbow");
        components.put("minecraft:custom_data", identity); crossbow.put("components", components);
        hands.set(0, crossbow); hands.set(1, new CompoundTag());
        var unloaded = FrontierV3StoredBodyImage.from(entity).orElseThrow();
        components.put("!minecraft:charged_projectiles", new CompoundTag());
        assertEquals(unloaded, FrontierV3StoredBodyImage.from(entity).orElseThrow(),
                "vanilla treats both default EMPTY and removed charge as unloaded; damage and exact identity remain checked");
        components.putString("!minecraft:charged_projectiles", "invalid");
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty());
        components.put("!minecraft:charged_projectiles", new CompoundTag());
        components.getCompound("!minecraft:charged_projectiles").putInt("unexpected", 1);
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty());
        components.remove("!minecraft:charged_projectiles");
        components.put("minecraft:charged_projectiles", new ListTag());
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty(),
                "a serialized charge is not classified as a removal marker");
        components.remove("minecraft:charged_projectiles");
        components.put("!minecraft:charged_projectiles", new CompoundTag());
        crossbow.putString("id", "minecraft:iron_sword");
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty(),
                "this known empty crossbow encoding does not permit arbitrary item component removals");
    }
    private static final SubjectId ACTOR = new SubjectId("resident:save-proof");
    private static final UUID ID = UUID.fromString("a520b5ba-7c35-36b7-845c-689ed5f4c697");

    private static FrontierV3ActorBodyDeparture receipt(long health) {
        var declaration = new FrontierV3ActorCarrierComposition.Declaration(ACTOR,
                ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, ID,
                FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0L, 2);
        var position = new BodyPosition(12, 65, 10);
        var pose = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(ACTOR, 2),
                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(position.supportingSurface(), 12.5, 65, 10.5));
        return new FrontierV3ActorBodyDeparture(declaration, 1L, new SceneMemberPosition(ACTOR, position, FixedScalar.whole(health)),
                position, FixedScalar.whole(20), java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.empty(), java.util.Optional.of(pose), new FrontierV3ActorPocketEvidence.Pockets(8, java.util.Map.of()));
    }

    private static CompoundTag storedChunk(long health) {
        var body = new CompoundTag(); body.putUUID("UUID", ID); body.putString("id", "minecraft:villager");
        body.putFloat("Health", (float) health);
        var position = new ListTag(); position.add(DoubleTag.valueOf(12.5D)); position.add(DoubleTag.valueOf(65.0D));
        position.add(DoubleTag.valueOf(10.5D)); body.put("Pos", position);
        body.put(FrontierV3BodyObservationSave.KEY, FrontierV3BodyObservationSave.encode(
                new FrontierV3BodyObservation.Observation(new BodyPosition(12, 65, 10),
                        java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(12, 64, 10)),
                        java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(
                                io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(12, 64, 10), 12.5, 65, 10.5))),
                12.5D, 65.0D, 10.5D));
        var owner = new CompoundTag();
        owner.putString(FrontierV3ActorCarrierComposition.ACTOR_KEY, ACTOR.value());
        owner.putString(FrontierV3ActorCarrierComposition.KIND_KEY, "RESIDENT");
        owner.putString(FrontierV3ActorCarrierComposition.OWNER_KEY, "ACTOR_BODY");
        owner.putString(FrontierV3ActorCarrierComposition.REPRESENTATION_KEY, "LIVE_BODY");
        owner.putLong(FrontierV3ActorCarrierComposition.REVISION_KEY, 0);
        owner.putLong(FrontierV3ActorCarrierComposition.EPOCH_KEY, 2);
        owner.putLong(FrontierV3ActorBodyController.RESIDENCE_KEY, 1L);
        body.put("NeoForgeData", owner);
        var slots = new ListTag(); for (int i = 0; i < 8; i++) slots.add(new CompoundTag());
        var indexed = new CompoundTag(); indexed.putInt("format", 1); indexed.put("slots", slots.copy());
        body.put("pmv3_indexed_pockets", indexed);
        var pockets = new CompoundTag(); pockets.putInt("format", 1); pockets.putInt("capacity", 8);
        pockets.put("stacks", slots); body.put("pm_v3_pocket_layout", pockets);
        var bodies = new ListTag(); bodies.add(body);
        var chunk = new CompoundTag(); chunk.putIntArray("Position", new int[]{0, 0}); chunk.put("Entities", bodies);
        return chunk;
    }

    private static CompoundTag storedChunkWithWheat(int quantity) {
        CompoundTag chunk = storedChunk(9);
        CompoundTag body = chunk.getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        var hands = new ListTag();
        hands.add(new CompoundTag());
        var wheat = new CompoundTag(); wheat.putString("id", "minecraft:wheat"); wheat.putInt("count", quantity);
        hands.add(wheat);
        body.put("HandItems", hands);
        return chunk;
    }

    @Test void departingTerrainContactCannotFollowMotionOrInventSupport() {
        var surface = io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(12, 64, 10);
        var observed = new FrontierV3BodyObservation.Observation(surface.standingBody(), java.util.Optional.of(surface));
        var contact = new FrontierV3BodyObservation.DepartingContact(12.5D, 64.9375D, 10.5D, observed);
        assertTrue(contact.matches(12.5D, 64.9375D, 10.5D));
        assertFalse(contact.matches(12.50001D, 64.9375D, 10.5D));
        assertFalse(contact.matches(12.5D, 65.0D, 10.5D));
        assertFalse(contact.matches(12.5D, 64.9375D, 10.50001D));
        assertThrows(IllegalArgumentException.class, () -> new FrontierV3BodyObservation.DepartingContact(
                12.5D, 64.9375D, 10.5D, new FrontierV3BodyObservation.Observation(surface.standingBody(), java.util.Optional.empty())));
    }

    @Test void airborneDepartureRetainsActualPoseWithoutClaimingSupportedCheckpoint() {
        var chunk = storedChunk(9);
        var entity = chunk.getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        var observation = new FrontierV3BodyObservation.Observation(new BodyPosition(12, 65, 10), java.util.Optional.empty());
        assertTrue(observation.supportedBody().isEmpty(), "physical work arrival is still unavailable");
        entity.put(FrontierV3BodyObservationSave.KEY, FrontierV3BodyObservationSave.encode(observation, 12.5D, 65.0D, 10.5D));
        assertEquals(2, entity.getCompound(FrontierV3BodyObservationSave.KEY).getInt("kind"));
        assertEquals(observation.position(), FrontierV3StoredBodyImage.from(entity).orElseThrow().body());
        var base = receipt(9);
        var transit = io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose.transit(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(ACTOR, 2),
                new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(12.5, 65, 10.5));
        var expected = new FrontierV3ActorBodyDeparture(base.identity(), base.residenceGeneration(), base.observed(), base.canonicalBody(), base.canonicalHealth(),
                base.executionAtCapture(), base.offhand(), base.mainhand(), base.attachedStorage(), java.util.Optional.of(transit), base.pockets());
        assertTrue(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(expected),
                "the exact transit receipt proves custody departure without inventing supported arrival");
        assertFalse(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(base), "transit is not the previous supported contact");
        entity.getList("Pos", net.minecraft.nbt.Tag.TAG_DOUBLE).set(1, DoubleTag.valueOf(65.01D));
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty(), "even airborne evidence is exact-pose bound");
    }

    @Test void storedSwimmingImageMatchesItsExactSpatialDepartureReceiptWithoutInventingAShore() {
        var entity = storedChunk(9).getList("Entities", Tag.TAG_COMPOUND).getCompound(0);
        double x = 12.5, y = 62.08888888888889, z = 10.8;
        var position = new BodyPosition(12, 62, 10);
        var list = entity.getList("Pos", Tag.TAG_DOUBLE);
        list.set(0, DoubleTag.valueOf(x)); list.set(1, DoubleTag.valueOf(y)); list.set(2, DoubleTag.valueOf(z));
        entity.put(FrontierV3BodyObservationSave.KEY, FrontierV3BodyObservationSave.encode(
                new FrontierV3BodyObservation.Observation(position, java.util.Optional.empty()), x, y, z));
        var pose = io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose.transit(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(ACTOR, 2),
                new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(x, y, z));
        var receipt = new FrontierV3ActorBodyDeparture(receipt(9).identity(), 1,
                new SceneMemberPosition(ACTOR, position, FixedScalar.whole(9)), position, FixedScalar.whole(20),
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.of(pose), new FrontierV3ActorPocketEvidence.Pockets(8, java.util.Map.of()));
        var image = FrontierV3StoredBodyImage.from(entity).orElseThrow();
        assertEquals(java.util.Optional.of(pose), image.departurePose());
        assertTrue(image.matches(FrontierV3ActorBodyDeparture.load(receipt.save())));
        assertThrows(IllegalStateException.class, () -> image.departurePose().orElseThrow().contact());
        list.set(2, DoubleTag.valueOf(z + .01));
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty(), "a changed pose cannot reuse this departure witness");
    }

    @Test void fractionalSavedFeetRequireTheExactSupportedObservationNotFlooringOrStaleEvidence() {
        var chunk = storedChunk(9);
        var entity = chunk.getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        entity.getList("Pos", net.minecraft.nbt.Tag.TAG_DOUBLE).set(1, DoubleTag.valueOf(64.9375D));
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty(), "stale pose witness rejected");
        var contact = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(
                io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(12, 64, 10), 12.5, 64.9375, 10.5);
        entity.put(FrontierV3BodyObservationSave.KEY, FrontierV3BodyObservationSave.encode(
                new FrontierV3BodyObservation.Observation(new BodyPosition(12, 65, 10), java.util.Optional.of(contact.support()), java.util.Optional.of(contact)),
                12.5D, 64.9375D, 10.5D));
        var base = receipt(9);
        var pose = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(ACTOR, 2), contact);
        var expected = new FrontierV3ActorBodyDeparture(base.identity(), base.residenceGeneration(), base.observed(), base.canonicalBody(), base.canonicalHealth(),
                base.executionAtCapture(), base.offhand(), base.mainhand(), base.attachedStorage(), java.util.Optional.of(pose), base.pockets());
        assertTrue(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(expected));
        assertFalse(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(base), "the integer feet cell cannot replace the exact retained contact");
        entity.remove(FrontierV3BodyObservationSave.KEY);
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty(), "old unclassified save is not inferred");
    }

    @Test void savedWheatHandMustMatchTheUnloadReceiptBeforeRelease() {
        var base = receipt(9);
        var withWheat = new FrontierV3ActorBodyDeparture(base.identity(), base.residenceGeneration(), base.observed(), base.canonicalBody(), base.canonicalHealth(),
                base.executionAtCapture(),
                java.util.Optional.of(new FrontierV3ActorBodyDeparture.HandStack("minecraft:wheat", 4)), java.util.Optional.empty(), base.attachedStorage(), base.departurePose(), base.pockets());
        assertEquals(withWheat, FrontierV3ActorBodyDeparture.load(withWheat.save()));
        var wrong = storedChunkWithWheat(3).getList("Entities", Tag.TAG_COMPOUND).getCompound(0);
        assertFalse(FrontierV3StoredBodyImage.from(wrong).orElseThrow().matches(withWheat));
        var correct = storedChunkWithWheat(4).getList("Entities", Tag.TAG_COMPOUND).getCompound(0);
        assertTrue(FrontierV3StoredBodyImage.from(correct).orElseThrow().matches(withWheat));
        var image = FrontierV3StoredBodyImage.from(correct).orElseThrow();
        assertFalse(image.matches(base), "an exact body receipt with empty hands cannot accept carried wheat");
        var emptyHands = new FrontierV3ActorBodyDeparture(base.identity(), base.residenceGeneration(), base.observed(), image.body(), image.health(),
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(), image.attachedStorage(), image.departurePose(), image.pockets());
        assertFalse(image.matches(emptyHands), "an actor receipt with empty hands requires actually empty hands");
        assertTrue(FrontierV3StoredBodyImage.from(storedChunk(9).getList("Entities", Tag.TAG_COMPOUND).getCompound(0)).orElseThrow().matches(emptyHands));

    }

    @Test void savedBakeryMainHandRequiresExactKindQuantityAndComponentsBeforeRelease() {
        var base = receipt(9);
        var bakery = new FrontierV3ActorBodyDeparture(base.identity(), base.residenceGeneration(), base.observed(), base.canonicalBody(), base.canonicalHealth(),
                base.executionAtCapture(), java.util.Optional.empty(),
                java.util.Optional.of(new FrontierV3ActorBodyDeparture.HandStack("minecraft:bread", 4)), base.attachedStorage(), base.departurePose(), base.pockets());
        assertEquals(bakery, FrontierV3ActorBodyDeparture.load(bakery.save()));
        var chunk = storedChunkWithWheat(4);
        var entity = chunk.getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        var hands = entity.getList("HandItems", net.minecraft.nbt.Tag.TAG_COMPOUND);
        var bread = new CompoundTag(); bread.putString("id", "minecraft:bread"); bread.putInt("count", 4);
        hands.set(0, bread); hands.set(1, new CompoundTag());
        assertTrue(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(bakery));
        bread.putInt("count", 3);
        assertFalse(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(bakery));
        bread.putInt("count", 4); bread.putString("id", "minecraft:wheat");
        assertFalse(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(bakery));
        bread.putString("id", "minecraft:bread"); bread.put("components", new CompoundTag());
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty(), "unsupported components are not an empty hand");
    }

    @Test void savedExactEquipmentRetainsIdentityRatherThanRejectingAllComponentBearingHands() {
        var base = receipt(9); var toolId = new SubjectId("item:starter-pick");
        var held = new FrontierV3ActorBodyDeparture.HandStack("minecraft:stone_pickaxe", 1, java.util.Optional.of(toolId));
        var equipped = new FrontierV3ActorBodyDeparture(base.identity(), base.residenceGeneration(), base.observed(), base.canonicalBody(), base.canonicalHealth(),
                base.executionAtCapture(), java.util.Optional.empty(), java.util.Optional.of(held), base.attachedStorage(), base.departurePose(), base.pockets());
        assertEquals(equipped, FrontierV3ActorBodyDeparture.load(equipped.save()));
        var entity = storedChunkWithWheat(4).getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        var hands = entity.getList("HandItems", net.minecraft.nbt.Tag.TAG_COMPOUND);
        var tool = new CompoundTag(); tool.putString("id", held.itemKind()); tool.putInt("count", 1);
        var data = new CompoundTag(); data.putString(FrontierV3ExactItemPresentation.ITEM_ID_KEY, toolId.value());
        var components = new CompoundTag(); components.put("minecraft:custom_data", data); tool.put("components", components);
        hands.set(0, tool); hands.set(1, new CompoundTag());
        assertTrue(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(equipped));
        data.putString(FrontierV3ExactItemPresentation.ITEM_ID_KEY, "item:other-pick");
        assertFalse(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(equipped));
        data.putString(FrontierV3ExactItemPresentation.ITEM_ID_KEY, toolId.value());
        components.putInt("minecraft:damage", 6);
        var damaged = new FrontierV3ActorBodyDeparture.HandStack(held.itemKind(), 1, held.exactItemId(),
                java.util.Map.of("minecraft:damage", 6));
        var used = new FrontierV3ActorBodyDeparture(base.identity(), base.residenceGeneration(), base.observed(), base.canonicalBody(), base.canonicalHealth(),
                base.executionAtCapture(), java.util.Optional.empty(), java.util.Optional.of(damaged), base.attachedStorage(), base.departurePose(), base.pockets());
        assertEquals(used, FrontierV3ActorBodyDeparture.load(used.save()));
        assertTrue(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(used));
        components.putInt("minecraft:damage", 7);
        assertFalse(FrontierV3StoredBodyImage.from(entity).orElseThrow().matches(used));
        components.putString("minecraft:custom_name", "foreign");
        assertTrue(FrontierV3StoredBodyImage.from(entity).isEmpty());
    }






}
