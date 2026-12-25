package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.serialization.JsonOps;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3GeneratedStructuresTest {
    private static final BlockPos POSITION = new BlockPos(1, 65, 2);
    private static final GrayboxCell CELL = new GrayboxCell(new BlockPosition(1, 65, 2),
            new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE, new SubjectId("structure:test")),
            GrayboxMaterial.HALL, GrayboxSemanticPart.WALL);
    @Test void chunkReceiptRoundTripsCompleteSemanticIdentity() {
        var value = new FrontierV3GeneratedStructures("test:initial", "configuration", 42, Map.of(POSITION, CELL));
        var encoded = FrontierV3GeneratedStructures.CODEC.encodeStart(JsonOps.INSTANCE, value).getOrThrow();
        assertEquals(value, FrontierV3GeneratedStructures.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
        encoded.getAsJsonObject().getAsJsonArray("cells").get(0).getAsJsonObject().addProperty("target", 999);
        assertThrows(RuntimeException.class, () -> FrontierV3GeneratedStructures.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
    }
    @Test void lossAndRepairOverlayGeneratedProvenanceWithoutChangingOrRegeneratingIt() {
        var initial = FrontierV3GeneratedStructures.claim(CELL);
        var ledger = FrontierV3GrayboxLedger.inMemory(position -> position.equals(POSITION) ? initial : null);
        assertEquals(initial, ledger.claim(POSITION));
        ledger.defer(POSITION);
        assertTrue(ledger.claim(POSITION).deferred());
        assertEquals(1, ledger.claim(POSITION).revision());
        ledger.repaired(POSITION, initial.owner(), initial.targetTag(), initial.material(), initial.semanticPart());
        assertFalse(ledger.claim(POSITION).deferred());
        assertEquals(2, ledger.claim(POSITION).revision());
        assertFalse(initial.deferred());
        assertThrows(IllegalStateException.class, () -> ledger.retire(POSITION, initial.owner(), initial.targetTag(), initial.material(), initial.semanticPart()));
        assertThrows(IllegalStateException.class, () -> ledger.applied(POSITION, "structure:other", initial.targetTag(), initial.material(), initial.semanticPart()));
    }

    @Test void nativeReceiptKeepsItsWireIdentityAndRejectsIncompleteOrAmbiguousCells() {
        var tag = new CompoundTag(); tag.putString("provider", "test:initial"); tag.putString("configuration", "configuration"); tag.putLong("seed", 42);
        var cell = new CompoundTag(); cell.putLong("position", POSITION.asLong()); cell.putString("owner", CELL.ownerId().value());
        cell.putInt("target", CELL.semanticTarget().kind().wireTag()); cell.putString("material", CELL.material().wireIdentity()); cell.putInt("part", CELL.semanticPart().wireTag());
        var list = new ListTag(); list.add(cell); tag.put("cells", list);
        var parsed = FrontierV3GeneratedStructures.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        assertEquals(Map.of(POSITION, CELL), parsed.cells());
        assertEquals(tag, FrontierV3GeneratedStructures.CODEC.encodeStart(NbtOps.INSTANCE, parsed).getOrThrow());
        var authored = tag.copy();
        authored.getList("cells", Tag.TAG_COMPOUND).getCompound(0).putString("material", "2|minecraft:oak_stairs|minecraft:oak_stairs|facing=west,half=bottom");
        var authoredValue = FrontierV3GeneratedStructures.CODEC.parse(NbtOps.INSTANCE, authored).getOrThrow();
        assertEquals(authored, FrontierV3GeneratedStructures.CODEC.encodeStart(NbtOps.INSTANCE, authoredValue).getOrThrow());
        var incomplete = tag.copy(); incomplete.getList("cells", Tag.TAG_COMPOUND).getCompound(0).remove("position");
        assertTrue(FrontierV3GeneratedStructures.CODEC.parse(NbtOps.INSTANCE, incomplete).error().isPresent(), "a missing position must not silently become origin");
        var duplicate = tag.copy(); duplicate.getList("cells", Tag.TAG_COMPOUND).add(cell.copy());
        assertTrue(FrontierV3GeneratedStructures.CODEC.parse(NbtOps.INSTANCE, duplicate).error().isPresent());
        var wrongType = tag.copy(); wrongType.put("cells", new ListTag());
        wrongType.getList("cells", Tag.TAG_END).add(StringTag.valueOf("lost cell"));
        assertTrue(FrontierV3GeneratedStructures.CODEC.parse(NbtOps.INSTANCE, wrongType).error().isPresent(), "a foreign list type must not silently erase the receipt");
        cell.putString("owner", "structure:changed-input");
        assertEquals(CELL, parsed.cells().get(POSITION), "the decoded receipt retains no mutable input tags");
    }

}
