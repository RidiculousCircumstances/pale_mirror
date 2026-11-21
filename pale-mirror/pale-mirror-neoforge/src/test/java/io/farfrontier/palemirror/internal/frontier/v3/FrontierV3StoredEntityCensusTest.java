package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class FrontierV3StoredEntityCensusTest {
    private static final UUID BODY = UUID.fromString("b48b4b19-9c19-42ed-a288-cba47103fe39");

    @Test void duplicateInALaterInventoryPageStillPreventsBodyRecovery(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var header=java.nio.ByteBuffer.allocate(8_192);
        for(int slot=0;slot<=80;slot++)header.putInt(slot*4,0x00000201);
        java.nio.file.Files.write(directory.resolve("r.0.0.mca"),header.array());
        var first=new ChunkPos(0,0);var later=new ChunkPos(16,2);
        var reader=new FrontierV3StoredEntityInventoryAccess() {
            public CompletableFuture<Void> frontierV3$synchronizeStoredEntities(){return CompletableFuture.completedFuture(null);}
            public CompletableFuture<Optional<CompoundTag>> frontierV3$readStoredEntityChunk(ChunkPos chunk){
                return frontierV3$readOrderedEntityChunk(chunk);
            }
            public CompletableFuture<Optional<CompoundTag>> frontierV3$readOrderedEntityChunk(ChunkPos chunk){
                if(!chunk.equals(first) && !chunk.equals(later))return CompletableFuture.completedFuture(Optional.empty());
                var data=new CompoundTag();data.putIntArray("Position",new int[]{chunk.x,chunk.z});
                var entity=new CompoundTag();entity.putUUID("UUID",BODY);var entities=new ListTag();entities.add(entity);data.put("Entities",entities);
                return CompletableFuture.completedFuture(Optional.of(data));
            }
        };
        try(var cursor=FrontierV3SavedEntityColumns.open(directory)) {
            var sightings=FrontierV3StoredEntityCensus.scanPages(reader,cursor,Set.of(BODY),new java.util.HashMap<>(),
                    Map.of(),java.util.function.Function.identity(),Runnable::run).get(3,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(Set.of(first,later),sightings.get(BODY));
            assertFalse(new FrontierV3StoredEntityCensus.Result(sightings,0).uniqueAt(BODY,first));
        }
    }

    @Test void namedIdentityPresenceRequiresTheWholeStoredColumnInventory() {
        var chunk = new ChunkPos(-1, 2);
        var data = new CompoundTag(); data.putIntArray("Position", new int[]{chunk.x, chunk.z});
        var entity = new CompoundTag(); entity.putUUID("UUID", BODY);
        var list = new ListTag(); list.add(entity); data.put("Entities", list);
        assertEquals(Set.of(BODY), FrontierV3StoredEntityCensus.select(Optional.of(data), chunk, Set.of(BODY)).targets());
        assertTrue(FrontierV3StoredEntityCensus.select(Optional.empty(), chunk, Set.of(BODY)).targets().isEmpty());
        assertThrows(IllegalStateException.class,
                () -> FrontierV3StoredEntityCensus.select(Optional.of(data), new ChunkPos(0, 2), Set.of(BODY)));
        list.add(entity.copy());
        assertThrows(IllegalStateException.class,
                () -> FrontierV3StoredEntityCensus.select(Optional.of(data), chunk, Set.of(BODY)));
    }

    @Test void uniquenessRequiresExactlyOneExpectedColumn() {
        var expected = new ChunkPos(1, 3); var other = new ChunkPos(2, 3);
        assertTrue(new FrontierV3StoredEntityCensus.Result(Map.of(BODY, Set.of(expected)), 1).uniqueAt(BODY, expected));
        assertFalse(new FrontierV3StoredEntityCensus.Result(Map.of(), 1).uniqueAt(BODY, expected));
        assertFalse(new FrontierV3StoredEntityCensus.Result(Map.of(BODY, Set.of(expected, other)), 1).uniqueAt(BODY, expected));
        assertFalse(new FrontierV3StoredEntityCensus.Result(Map.of(BODY, Set.of(other)), 1).uniqueAt(BODY, expected));
    }

    @Test void loadedNativeInventorySupersedesItsStaleDiskRowButUnknownOrPresentBodiesStayAmbiguous() {
        var old = new ChunkPos(0, 0); var saved = new ChunkPos(1, 0);
        var disk = new FrontierV3StoredEntityCensus.Result(Map.of(BODY, Set.of(old, saved)), 1);
        var current = disk.withLoadedInventory(Map.of(old, Set.of()));
        assertTrue(current.uniqueAt(BODY, saved));
        assertEquals(Map.of(old, Set.of(BODY)), current.loadedAbsences(), "the live premise must survive until proof revalidation");
        assertFalse(disk.withLoadedInventory(Map.of()).uniqueAt(BODY, saved), "unloaded or pending inventories cannot override disk evidence");
        assertFalse(disk.withLoadedInventory(Map.of(old, Set.of(BODY))).uniqueAt(BODY, saved), "a hidden/unindexed retained body is still a duplicate");
        assertTrue(new FrontierV3StoredEntityCensus.Result(Map.of(BODY, Set.of(old)), 1)
                .withLoadedInventory(Map.of(old, Set.of())).sightings().isEmpty(), "live absence alone cannot invent the required saved current body");
    }

    @Test void asynchronousWholeColumnPassRetainsDuplicateIdentityWithoutLoadingChunks() {
        var first = new ChunkPos(0, 0); var second = new ChunkPos(1, 0);
        var reader = new FrontierV3StoredEntityInventoryAccess() {
            @Override public CompletableFuture<Void> frontierV3$synchronizeStoredEntities() {
                return CompletableFuture.completedFuture(null);
            }
            @Override public CompletableFuture<Optional<CompoundTag>> frontierV3$readOrderedEntityChunk(ChunkPos chunk) {
                var data = new CompoundTag(); data.putIntArray("Position", new int[]{chunk.x, chunk.z});
                var body = new CompoundTag(); body.putUUID("UUID", BODY);
                body.putLong("fixtureRetiredEpoch", chunk.equals(first) ? 1 : 2);
                var entities = new ListTag(); entities.add(body); data.put("Entities", entities);
                return CompletableFuture.completedFuture(Optional.of(data));
            }
            @Override public CompletableFuture<Optional<CompoundTag>> frontierV3$readStoredEntityChunk(ChunkPos chunk) {
                return frontierV3$readOrderedEntityChunk(chunk);
            }
        };
        var sightings = FrontierV3StoredEntityCensus.scanBatch(reader, java.util.List.of(first, second),
                Set.of(BODY), 0, new java.util.HashMap<>()).join();
        assertEquals(Set.of(first, second), sightings.get(BODY));
        assertFalse(new FrontierV3StoredEntityCensus.Result(sightings, 0).uniqueAt(BODY, first));
        var current = FrontierV3StoredEntityCensus.scanBatch(reader, java.util.List.of(first, second),
                Set.of(BODY), 0, new java.util.HashMap<>(), Map.of(BODY, row -> row.getLong("fixtureRetiredEpoch") == 1)).join();
        assertEquals(Set.of(second), current.get(BODY), "the caller's positive retirement classification cannot hide the current column");
        var duplicateCurrent = FrontierV3StoredEntityCensus.scanBatch(reader, java.util.List.of(first, second),
                Set.of(BODY), 0, new java.util.HashMap<>(), Map.of(BODY, row -> false)).join();
        assertEquals(Set.of(first, second), duplicateCurrent.get(BODY), "unclassified rows must still prevent uniqueness");
        var later = new ChunkPos(2, 0);
        var afterLoadedSnapshots = FrontierV3StoredEntityCensus.scanBatch(reader, java.util.List.of(first, second, later),
                Set.of(BODY), 0, new java.util.HashMap<>(), Map.of(),
                column -> column.chunk().equals(later) ? column : new FrontierV3StoredEntityCensus.Column(column.chunk(), Set.of()),
                Runnable::run).join();
        assertEquals(Set.of(later), afterLoadedSnapshots.get(BODY), "two superseded disk rows cannot stop the pass before the actual saved body");
    }
}
