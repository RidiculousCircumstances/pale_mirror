package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3EntityPermanentStorageAccessor;
import io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3ServerEntityManagerAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Bounded no-load census of all saved entity columns for named UUIDs. Evidence only. */
final class FrontierV3StoredEntityCensus {
    private static final int MAX_TARGETS = 256, BATCH = 64;
    private FrontierV3StoredEntityCensus() { }

    static CompletableFuture<Result> scan(ServerLevel level, Set<UUID> targets) {
        return scan(level, targets, Map.of());
    }

    /** An owner may exclude only rows it positively identifies as retired.
     * The caller retains/rechecks that immutable owner publication with the proof. */
    static CompletableFuture<Result> scan(ServerLevel level, Set<UUID> targets,
            Map<UUID, java.util.function.Predicate<CompoundTag>> retired) {
        Objects.requireNonNull(level); Objects.requireNonNull(targets);
        if (!FrontierV3PhysicalWorld.isPhysical(level) || targets.isEmpty() || targets.size() > MAX_TARGETS)
            throw new IllegalArgumentException("invalid bounded entity census");
        var storage = ((FrontierV3EntityPermanentStorageAccessor)
                ((FrontierV3ServerEntityManagerAccessor) level).frontierV3$getEntityManager()).frontierV3$getPermanentStorage();
        if (!(storage instanceof FrontierV3StoredEntityInventoryAccess access))
            throw new IllegalStateException("entity storage does not expose no-load reads");
        var before = FrontierV3EntityWriteEpochs.globalStamp(level);
        if (before.isEmpty() || FrontierV3DepartureReturnReadFence.anyReadPending(level))
            return CompletableFuture.failedFuture(new IllegalStateException("entity census has concurrent IO"));
        Path directory = DimensionType.getStorageFolder(level.dimension(),
                level.getServer().getWorldPath(LevelResource.ROOT)).resolve("entities");
        Set<UUID> selected = Set.copyOf(targets);
        var exclusions = Map.copyOf(retired);
        var loadedAbsences = new HashMap<ChunkPos, Set<UUID>>();
        if (!selected.containsAll(exclusions.keySet())) throw new IllegalArgumentException("retired row policy names an unselected entity");
        return access.frontierV3$synchronizeStoredEntities()
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                    try { return FrontierV3SavedEntityColumns.open(directory); }
                    catch (IOException failure) { throw new UncheckedIOException(failure); }
                }, net.minecraft.Util.ioPool()))
                .thenCompose(cursor -> scanPages(access, cursor, selected, new HashMap<>(), exclusions, column -> {
                    if (column.targets().isEmpty() || !level.areEntitiesLoaded(column.chunk().toLong())) return column;
                    var rows = new HashMap<UUID, Set<ChunkPos>>(); column.targets().forEach(id -> rows.put(id, Set.of(column.chunk())));
                    var current = new Result(rows, before.orElseThrow()).withLoadedInventory(
                            Map.of(column.chunk(), loadedTargets(level, column.chunk(), column.targets())));
                    loadedAbsences.putAll(current.loadedAbsences());
                    return new Column(column.chunk(), current.sightings().keySet());
                }, level.getServer()).whenComplete((result,failure)->{
                    try { cursor.close(); }
                    catch(IOException closeFailure) {
                        if(failure!=null)failure.addSuppressed(closeFailure);
                        else throw new UncheckedIOException(closeFailure);
                    }
                }))
                .thenApplyAsync(sightings -> new Result(sightings, before.orElseThrow(), loadedAbsences), level.getServer());
    }

    static CompletableFuture<Map<UUID, Set<ChunkPos>>> scanPages(FrontierV3StoredEntityInventoryAccess access,
            FrontierV3SavedEntityColumns.Cursor cursor, Set<UUID> targets, Map<UUID, Set<ChunkPos>> sightings,
            Map<UUID, java.util.function.Predicate<CompoundTag>> retired,
            java.util.function.Function<Column, Column> qualify, java.util.concurrent.Executor owner) {
        return CompletableFuture.supplyAsync(()->{
            try { return cursor.next(BATCH); }
            catch(IOException failure) { throw new UncheckedIOException(failure); }
        },net.minecraft.Util.ioPool()).thenCompose(columns->{
            if(columns.isEmpty())return CompletableFuture.completedFuture(Map.copyOf(sightings));
            return scanBatch(access,columns,targets,0,sightings,retired,qualify,owner).thenCompose(found->{
                if(found.values().stream().anyMatch(positions->positions.size()>1))
                    return CompletableFuture.completedFuture(found);
                return scanPages(access,cursor,targets,sightings,retired,qualify,owner);
            });
        });
    }

    static CompletableFuture<Map<UUID, Set<ChunkPos>>> scanBatch(FrontierV3StoredEntityInventoryAccess access,
            List<ChunkPos> columns, Set<UUID> targets, int offset, Map<UUID, Set<ChunkPos>> sightings) {
        return scanBatch(access, columns, targets, offset, sightings, Map.of());
    }

    static CompletableFuture<Map<UUID, Set<ChunkPos>>> scanBatch(FrontierV3StoredEntityInventoryAccess access,
            List<ChunkPos> columns, Set<UUID> targets, int offset, Map<UUID, Set<ChunkPos>> sightings,
            Map<UUID, java.util.function.Predicate<CompoundTag>> retired) {
        return scanBatch(access, columns, targets, offset, sightings, retired, java.util.function.Function.identity(), Runnable::run);
    }

    static CompletableFuture<Map<UUID, Set<ChunkPos>>> scanBatch(FrontierV3StoredEntityInventoryAccess access,
            List<ChunkPos> columns, Set<UUID> targets, int offset, Map<UUID, Set<ChunkPos>> sightings,
            Map<UUID, java.util.function.Predicate<CompoundTag>> retired,
            java.util.function.Function<Column, Column> qualify, java.util.concurrent.Executor owner) {
        if (offset == columns.size()) return CompletableFuture.completedFuture(Map.copyOf(sightings));
        int end = Math.min(columns.size(), offset + BATCH);
        var reads = new ArrayList<CompletableFuture<Column>>(end - offset);
        for (int index = offset; index < end; index++) {
            ChunkPos chunk = columns.get(index);
            reads.add(access.frontierV3$readOrderedEntityChunk(chunk)
                    .thenApplyAsync(raw -> select(raw, chunk, targets, retired), net.minecraft.Util.backgroundExecutor()));
        }
        return CompletableFuture.allOf(reads.toArray(CompletableFuture[]::new)).thenComposeAsync(ignored -> {
            for (var read : reads) {
                var column = qualify.apply(read.join());
                for (var id : column.targets()) {
                    var current = sightings.computeIfAbsent(id, unused -> new HashSet<>());
                    if (current.size() < 2) current.add(column.chunk());
                }
            }
            if (sightings.values().stream().anyMatch(positions -> positions.size() > 1))
                return CompletableFuture.completedFuture(Map.copyOf(sightings));
            return scanBatch(access, columns, targets, end, sightings, retired, qualify, owner);
        }, owner);
    }

    static Column select(Optional<CompoundTag> raw, ChunkPos chunk, Set<UUID> targets) {
        return select(raw, chunk, targets, Map.of());
    }

    static Column select(Optional<CompoundTag> raw, ChunkPos chunk, Set<UUID> targets,
            Map<UUID, java.util.function.Predicate<CompoundTag>> retired) {
        var data = raw.orElse(null);
        if (!FrontierV3StoredEntityInventory.matchesStoredChunk(data, chunk))
            throw new IllegalStateException("misplaced stored entity column in identity census");
        var entities = FrontierV3StoredEntityInventory.serializedEntities(data)
                .orElseThrow(() -> new IllegalStateException("invalid stored entity column in identity census"));
        var present = new HashSet<UUID>();
        for (var id : targets) {
            var row = entities.get(id); var policy = retired.get(id);
            if (row != null && (policy == null || !policy.test(row))) present.add(id);
        }
        return new Column(chunk, Set.copyOf(present));
    }

    record Column(ChunkPos chunk, Set<UUID> targets) {
        Column { targets = Set.copyOf(targets); }
    }

    /** Fully loaded native sections, including hidden/unindexed bodies, supersede
     * their older disk snapshots. Never consult an unloaded or pending column. */
    private static Set<UUID> loadedTargets(ServerLevel level, ChunkPos column, Set<UUID> targets) {
        var manager = ((FrontierV3ServerEntityManagerAccessor) level).frontierV3$getEntityManager();
        var sections = ((FrontierV3EntityPermanentStorageAccessor) manager).frontierV3$getSectionStorage();
        return sections.getExistingSectionsInChunk(column.toLong()).flatMap(section -> section.getEntities())
                .filter(entity -> !entity.isRemoved()).map(net.minecraft.world.entity.Entity::getUUID)
                .filter(targets::contains).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    record Result(Map<UUID, Set<ChunkPos>> sightings, long writeEpoch, Map<ChunkPos, Set<UUID>> loadedAbsences) {
        Result(Map<UUID, Set<ChunkPos>> sightings, long writeEpoch) { this(sightings, writeEpoch, Map.of()); }
        Result {
            var copy = new HashMap<UUID, Set<ChunkPos>>();
            sightings.forEach((id, chunks) -> copy.put(id, Set.copyOf(chunks)));
            sightings = Map.copyOf(copy);
            var absent = new HashMap<ChunkPos, Set<UUID>>();
            loadedAbsences.forEach((column, ids) -> absent.put(column, Set.copyOf(ids)));
            loadedAbsences = Map.copyOf(absent);
        }

        Result withLoadedInventory(Map<ChunkPos, Set<UUID>> loaded) {
            var current = new HashMap<UUID, Set<ChunkPos>>(); var absent = new HashMap<ChunkPos, Set<UUID>>();
            sightings.forEach((id, columns) -> {
                var retained = new HashSet<>(columns);
                for (var column : columns) if (loaded.containsKey(column) && !loaded.get(column).contains(id)) {
                    retained.remove(column); absent.computeIfAbsent(column, ignored -> new HashSet<>()).add(id);
                }
                if (!retained.isEmpty()) current.put(id, retained);
            });
            return new Result(current, writeEpoch, absent);
        }

        boolean uniqueAt(UUID entity, ChunkPos expected) {
            return sightings.getOrDefault(entity, Set.of()).equals(Set.of(expected));
        }

        boolean stillCurrent(ServerLevel level) {
            var current = FrontierV3EntityWriteEpochs.globalStamp(level);
            return current.isPresent() && current.orElseThrow() == writeEpoch
                    && !FrontierV3DepartureReturnReadFence.anyReadPending(level)
                    && loadedAbsences.entrySet().stream().allMatch(entry -> level.areEntitiesLoaded(entry.getKey().toLong())
                        && loadedTargets(level, entry.getKey(), entry.getValue()).isEmpty());
        }
    }
}
