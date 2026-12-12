package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.ChunkPos;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.ActorRef;

/** Native source handoff within the existing source-content stage. No quantity authority. */
final class FrontierV3OwnedStockSources {
    record Declaration(CanonicalOwnerId stock, ResourceStockGenesis.Source source) {
        Declaration {
            if (stock.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !source.container().ownerId().equals(stock.subject()))
                throw new IllegalArgumentException("source read declaration names another stock owner");
        }
        ChunkPos chunk() { var at = source.surface().position(); return new ChunkPos(at.x() >> 4, at.z() >> 4); }
    }
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final class Channel {
        final FrontierV3SecurityOwners.ResourceHandle stock;
        final ResourceStockGenesis.Source declaration;
        CompletableFuture<PersistentResourceStock.Receipt> pending;
        CompletableFuture<FrontierV3StoredTerrainInspection.Snapshot> reading;
        ResourceStockSource readSource;
        ResourceStockState acknowledged;
        long projectedGeneration = -1;
        String reportedProblem;
        Channel(FrontierV3SecurityOwners.ResourceHandle stock, ResourceStockGenesis.Source declaration) { this.stock = stock; this.declaration = declaration; }
        ResourceStockState state() {
            var published = stock.state().orElse(null);
            if (published != null && acknowledged != null && published.revision() >= acknowledged.revision()) acknowledged = null;
            return acknowledged != null ? acknowledged : published;
        }
        ResourceStockSource source() { return Optional.ofNullable(state()).map(value -> value.sources().containers().get(declaration.container().id())).orElse(null); }
        void acknowledged(PersistentResourceStock.Receipt receipt) {
            if (acknowledged == null || receipt.state().revision() > acknowledged.revision()) acknowledged = receipt.state();
        }
    }
    private final Map<SubjectId, Channel> channels = new HashMap<>();
    private final FrontierV3SecurityOwners.Bindings owners;
    private final FrontierV3InitialSourceContent initial;
    private final ActorSystem<?> system;
    private final Runnable ready;
    FrontierV3OwnedStockSources(FrontierV3SecurityOwners.Bindings owners, FrontierV3InitialSourceContent initial, ActorSystem<?> system, Runnable ready) {
        this.owners = owners; this.initial = initial; this.system = system; this.ready = ready;
        for (var plan : initial.declarations()) plan.stockOwner().ifPresent(owner -> {
            var stock = Objects.requireNonNull(owners.resources().get(owner.subject()));
            var source = Objects.requireNonNull(stock.sources.get(plan.container().id()));
            if (!stock.owner.equals(owner) || !source.container().equals(plan.container()) || !source.surface().equals(plan.surface()))
                throw new IllegalArgumentException("source presenter lost its exact declared endpoint");
            if (channels.putIfAbsent(plan.container().id(), new Channel(stock, source)) != null) throw new IllegalArgumentException("duplicate source presenter");
        });
    }
    /** Read-only lifecycle evidence; never loads a column or resumes an operation. */
    Map<String,Object> diagnostic(ServerLevel level, SubjectId container) {
        var channel=channels.get(container); if(channel==null)return Map.of();
        var result=new LinkedHashMap<String,Object>();var source=channel.source();
        result.put("channelPhase",source==null?"RECOVERING":source.phase().name());
        result.put("publishedRevision",channel.stock.state().map(ResourceStockState::revision).orElse(-1L));
        result.put("acknowledgedRevision",channel.acknowledged==null?-1L:channel.acknowledged.revision());
        result.put("ownerReply",channel.pending==null?"ABSENT":channel.pending.isCompletedExceptionally()?"FAILED":channel.pending.isDone()?"READY":"WAITING");
        result.put("storedRead",channel.reading==null?"ABSENT":channel.reading.isCompletedExceptionally()?"FAILED":channel.reading.isDone()?"READY":"WAITING");
        var at=channel.declaration.surface().position();var column=new ChunkPos(at.x()>>4,at.z()>>4);
        result.put("nativeFullColumn",FrontierV3LoadedWorld.readyAtBlockColumn(level,at.x(),at.z()));
        result.put("columnUnloaded",FrontierV3StoredTerrainInspection.unloaded(level,column));
        result.put("coldReadable",FrontierV3StoredTerrainInspection.coldReadable(level,column));
        var ownership=(io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3UnloadingTerrainAccessor)level.getChunkSource().chunkMap;
        var holder=ownership.frontierV3$getUpdatingChunk(column.toLong());
        result.put("updatingHolder",holder!=null);
        result.put("nativeHasChunk",level.getChunkSource().hasChunk(column.x,column.z));
        result.put("pendingUnload",ownership.frontierV3$getPendingUnloads().containsKey(column.toLong()));
        if(holder!=null){
            result.put("ticketLevel",holder.getTicketLevel());
            result.put("queueLevel",holder.getQueueLevel());
            result.put("latestStatus",String.valueOf(holder.getLatestStatus()));
            result.put("fullFutureDone",holder.getFullChunkFuture().isDone());
        }
        result.put("lastProblem",channel.reportedProblem==null?"NONE":channel.reportedProblem);
        result.put("projectedGeneration",channel.projectedGeneration);
        if(channel.reading!=null&&channel.reading.isDone()&&!channel.reading.isCompletedExceptionally())result.put("storedReadCurrent",channel.reading.join().current(level));
        return Map.copyOf(result);
    }
    boolean ready(CanonicalOwnerId owner, SubjectId container) {
        var channel = require(owner, container); var source = channel.source();
        return source != null && source.phase() == ResourceStockSource.Phase.HOT;
    }
    private Channel require(CanonicalOwnerId owner, SubjectId container) {
        var channel = Objects.requireNonNull(channels.get(container), "undeclared stock source");
        if (!channel.stock.owner.equals(owner)) throw new IllegalArgumentException("source presenter has another stock owner");
        return channel;
    }
    private CompletableFuture<PersistentResourceStock.Receipt> change(Channel channel, ResourceStockChange request) {
        var future = request(channel,reply -> new PersistentResourceStock.Change(request,reply));
        future.whenComplete((ignored, error) -> ready(channel)); return future;
    }
    private CompletableFuture<PersistentResourceStock.Receipt> begin(Channel channel, ResourceStockSource source) {
        var publisher = new CanonicalOwnerId(source.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, source.owner().subject());
        var exact=FrontierV3StockSourceProjection.currentExact(source.owner(),source.container(),owners);
        var future = request(channel,reply -> new PersistentResourceStock.BeginSourceLoad(source,publisher,exact,reply));
        future.whenComplete((ignored, error) -> ready(channel)); return future;
    }
    private void ready(Channel channel) { initial.ready(channel.declaration.container().id()); ready.run(); }
    private CompletableFuture<PersistentResourceStock.Receipt> request(Channel channel,
            Function<ActorRef<PersistentResourceStock.Receipt>,PersistentResourceStock.Command> command) {
        return FrontierV3RetainedOwnerAsk.ask(channel.stock.actor,command,system,channel.stock::failed,
                error -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn(
                        "PMV3_STOCK_SOURCE_REPLY_WAIT owner={} container={} retaining=true",
                        channel.stock.owner, channel.declaration.container().id()), TIMEOUT);
    }
    private static OwnerOperationId outcome(ResourceStockSource source, OwnerOperationId.Kind kind) {
        return new OwnerOperationId(source.loading().orElseThrow().operation().producer(), kind, source.generation());
    }
    private void conflict(Channel channel, ResourceStockSource source, ResourceStockSourceChange.Problem problem) {
        report(channel, "load:" + source.generation() + ":" + problem);
        channel.pending = change(channel, new ResourceStockSourceChange.Conflict(source, outcome(source, OwnerOperationId.Kind.RESOURCE_SOURCE_CONFLICT), problem));
    }
    private static void report(Channel channel, String problem) {
        if (problem.equals(channel.reportedProblem)) return;
        channel.reportedProblem = problem;
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_STOCK_SOURCE_WAIT owner={} container={} problem={}", channel.stock.owner,
                channel.declaration.container().id(), problem);
    }
    void advance(ServerLevel level, FrontierV3InitialSourceContent.Source plan) {
        var channel = require(plan.stockOwner().orElseThrow(), plan.container().id());
        if (channel.pending != null) {
            if (!channel.pending.isDone()) return;
            channel.acknowledged(channel.pending.join()); channel.pending = null;
        }
        var source = channel.source(); if (source == null || source.phase() == ResourceStockSource.Phase.CONFLICT) return;
        var at = plan.surface().position(); var position = new BlockPos(at.x(), at.y(), at.z()); var column = new ChunkPos(position);
        var physical = FrontierV3FixedContainerProviders.inspect(level, position, plan.container()).filter(FrontierV3PhysicalContainer::declared).orElse(null);
        if (physical != null) {
            channel.reading = null; channel.readSource = null;
            // Complete a retained native equipment admission before classifying the
            // returning source image. The header stage never manufactures its stack.
            if (FrontierV3ObservedEquipment.registrationPending(owners, physical.inventory())) return;
            if (source.phase() == ResourceStockSource.Phase.HOT) return;
            if (source.phase() != ResourceStockSource.Phase.LOADING) { channel.pending = begin(channel, source); return; }
            if (channel.projectedGeneration != source.generation()) {
                // Only the first endowment can be created in an already exposed,
                // empty initial container. A returning source must pass readChunk.
                boolean virgin = source.loading().orElseThrow().predecessor() == ResourceStockSource.Phase.NEVER_WRITTEN
                        && FrontierV3InitialSourceLedger.get(level).find(plan.container().id(), plan.fingerprint()).isEmpty();
                if (!virgin) { conflict(channel, source, ResourceStockSourceChange.Problem.FOREIGN_IMAGE); return; }
                try {
                    FrontierV3StockSourceProjection.apply(plan, channel.state(), source, physical.inventory(), owners);
                    initialized(level, plan); channel.projectedGeneration = source.generation();
                } catch (IllegalArgumentException rejected) { conflict(channel, source, ResourceStockSourceChange.Problem.FOREIGN_IMAGE); return; }
            }
            try {
                var layouts = layouts(channel, physical.inventory());
                physical.inventory().setChanged(); // Loaded raw projections participate in native autosave too.
                channel.pending = change(channel, new ResourceStockSourceChange.Loaded(source, outcome(source, OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED), layouts));
            } catch (IllegalArgumentException rejected) { conflict(channel, source, ResourceStockSourceChange.Problem.FOREIGN_IMAGE); }
            return;
        }
        if (FrontierV3LoadedWorld.ready(level, position)) {
            if (source.phase() != ResourceStockSource.Phase.LOADING) channel.pending = begin(channel, source);
            else conflict(channel, source, ResourceStockSourceChange.Problem.MISSING_SOURCE);
            return;
        }
        if (source.phase() != ResourceStockSource.Phase.HOT && source.phase() != ResourceStockSource.Phase.LOADING) return;
        if (!FrontierV3StoredTerrainInspection.coldReadable(level, column)) {
            // A native unload event precedes the end of its save. Retain this
            // address for a later bounded native turn, without self-waking a busy loop.
            initial.ready(plan.container().id()); return;
        }
        if (channel.reading == null || !source.equals(channel.readSource)) {
            channel.readSource = source; channel.reading = FrontierV3StoredTerrainInspection.inspect(level, column);
            channel.reading.whenComplete((ignored, error) -> ready(channel)); return;
        }
        if (!channel.reading.isDone()) return;
        var saved = channel.reading.join(); channel.reading = null;
        if (!saved.current(level)) { report(channel, "saved-read-invalidated-before-continuation"); ready(channel); return; }
        if (source.phase() == ResourceStockSource.Phase.LOADING) {
            completeUnexposedLoad(level, channel, plan, source, saved); return;
        }
        var observed = saved.data().flatMap(raw -> FrontierV3StoredContainerObservation.read(plan.container(), plan.surface().position(), raw, level.registryAccess())).orElse(null);
        if (observed == null) { report(channel, "saved-provider-missing"); return; }
        try {
            var layouts = layouts(channel, observed.inventory());
            if (!saved.current(level) || !source.equals(channel.source())) return;
            for (var layout : layouts) if (!FungiblePhysicalObservation.matchesCurrentLayout(channel.state().resources(), layout.expected().id(),
                    layout.source().epoch(), layout.observed())) {
                channel.pending = change(channel, new ResourceStockChange.LayoutObserved(channel.stock.owner,
                        new OwnerOperationId(channel.stock.owner, OwnerOperationId.Kind.RESOURCE_LAYOUT_OBSERVED, channel.state().revision() + 1), layout));
                return;
            }
            var exact = FrontierV3StockSourceProjection.currentExact(source.owner(), source.container(), owners);
            if (!FrontierV3StockSourceProjection.matchesExact(observed.inventory(), exact)
                    || owners.containerEquipment(source.container()).stream().anyMatch(item -> item.state().orElseThrow().nativePending())) {
                report(channel, "saved-exact-image-not-current"); return;
            }
            var witnessed = layouts.stream().flatMap(layout -> layout.bindingsBefore().stream()).sorted(Comparator.comparing(PhysicalStackBinding::id)).toList();
            var publisher = new CanonicalOwnerId(source.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, source.owner().subject());
            channel.pending = change(channel, new ResourceStockSourceChange.Detached(source,
                    new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_DETACHED, channel.state().revision() + 1), witnessed, exact));
            channel.reportedProblem = null;
        } catch (IllegalArgumentException rejected) { report(channel, "saved-image:" + rejected.getMessage()); }
    }
    private void completeUnexposedLoad(ServerLevel level, Channel channel, FrontierV3InitialSourceContent.Source plan,
            ResourceStockSource source, FrontierV3StoredTerrainInspection.Snapshot saved) {
        try {
            var raw = saved.data();
            var decoded = raw.flatMap(image -> FrontierV3StoredContainerObservation.decode(plan.container(), plan.surface().position(), image, level.registryAccess())).orElse(null);
            ResourceStockSourceChange change;
            if (decoded == null) {
                if (raw.isPresent() || source.loading().orElseThrow().predecessor() != ResourceStockSource.Phase.NEVER_WRITTEN) {
                    report(channel, "unexposed-load:missing-saved-provider"); return;
                }
                change = new ResourceStockSourceChange.LoadCancelled(source, outcome(source, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD_CANCELLED));
            } else {
                var physical = decoded.physical();
                // A first read may have stamped only its private deserialization
                // image. Never adopt another owner's declaration on disk.
                boolean virgin = source.loading().orElseThrow().predecessor() == ResourceStockSource.Phase.NEVER_WRITTEN;
                if (!physical.declared() && !(virgin && physical.declaration().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY).isBlank())) {
                    report(channel, "unexposed-load:foreign-saved-provider"); return;
                }
                if (FrontierV3ObservedEquipment.registrationPending(owners, physical.inventory())
                        || owners.containerEquipment(source.container()).stream().anyMatch(item -> item.state().orElseThrow().nativePending())) return;
                if (FrontierV3StockSourceProjection.matchesPredecessor(plan, source, physical.inventory())) {
                    change = new ResourceStockSourceChange.LoadCancelled(source, outcome(source, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD_CANCELLED));
                } else {
                    if (!physical.declared()) { report(channel, "unexposed-load:unowned-current-image"); return; }
                    var exact = FrontierV3StockSourceProjection.currentExact(source.owner(), source.container(), owners);
                    if (!FrontierV3StockSourceProjection.matchesExact(physical.inventory(), exact)) {
                        report(channel, "unexposed-load:exact-image-not-current"); return;
                    }
                    change = new ResourceStockSourceChange.Stored(source, outcome(source, OwnerOperationId.Kind.RESOURCE_SOURCE_STORED),
                            layouts(channel, physical.inventory()), exact);
                }
            }
            if (!saved.current(level) || !source.equals(channel.source())) return;
            channel.pending = change(channel, change); channel.reportedProblem = null;
        } catch (IllegalArgumentException rejected) { report(channel, "unexposed-load:" + rejected.getMessage()); }
    }
    private List<ResourceStockLayout> layouts(Channel channel, Container inventory) {
        var state = channel.state(); var declaration = channel.declaration; var plain = FrontierV3StockSourceProjection.plainImage(inventory, declaration.container().id());
        var unassigned = new HashSet<>(plain.keySet()); var layouts = new ArrayList<ResourceStockLayout>();
        for (var account : state.resources().accounts().values()) {
            if (!(account.custody() instanceof ResourceCustody.Container custody) || !custody.containerId().equals(declaration.container().id())) continue;
            var slots = declaration.container().compartmentLayout().slots(custody.section());
            var observed = plain.entrySet().stream().filter(entry -> slots.contains(entry.getKey())).map(Map.Entry::getValue).toList();
            var layout = new ResourceStockLayout(account, state.resources().bindingsAtAccount(account.id()),
                    new ResourceStockLayout.Container(state.owner(), custody, declaration.custody()), observed);
            layout.bindings(state.resources()); // Validate complete quantities before emitting any receipt.
            layouts.add(layout); unassigned.removeAll(slots);
        }
        if (!unassigned.isEmpty()) throw new IllegalArgumentException("source has unaccounted plain inventory");
        return List.copyOf(layouts);
    }
    private static void initialized(ServerLevel level, FrontierV3InitialSourceContent.Source plan) {
        if (!FrontierV3InitialSourceLedger.get(level).initialize(plan.container().id(), plan.fingerprint(), () -> true))
            throw new IllegalArgumentException("initial source already has a conflict");
    }
    CompletableFuture<CompoundTag> restore(ServerLevel level, Declaration declaration, CompoundTag raw) {
        var channel = require(declaration.stock(), declaration.source().container().id());
        if (!channel.declaration.equals(declaration.source())) throw new IllegalArgumentException("source read changed its declared endpoint");
        // An unloaded observation may already have submitted cancellation or
        // detachment. Do not reuse its old LOADING generation for this new
        // chunk read while that owner command still has an unknown outcome.
        var pending = channel.pending;
        if (pending != null) return pending.thenComposeAsync(receipt -> {
            channel.acknowledged(receipt);
            if (channel.pending == pending) channel.pending = null;
            return restore(level, declaration, raw);
        }, FrontierV3StoredTerrainInspection.loadExecutor(level));
        var source = channel.source();
        if (source == null) {
            // Opening the address directory does not mean this independent
            // stock owner has finished replay. Read is handled after recovery.
            return request(channel,PersistentResourceStock.Read::new).thenComposeAsync(receipt -> {
                        channel.acknowledged(receipt); return restore(level, declaration, raw);
                    }, FrontierV3StoredTerrainInspection.loadExecutor(level));
        }
        if (source.phase() == ResourceStockSource.Phase.CONFLICT || source.phase() == ResourceStockSource.Phase.HOT) return CompletableFuture.completedFuture(raw);
        var freezing = freeze(level, channel);
        var prepared = freezing.thenApplyAsync(receipt -> {
            channel.acknowledged(receipt);
            if (channel.source().phase() == ResourceStockSource.Phase.HOT || channel.source().phase() == ResourceStockSource.Phase.CONFLICT) return raw;
            if (receipt.status() != PersistentResourceStock.Status.CURRENT || channel.source().phase() != ResourceStockSource.Phase.LOADING)
                throw new IllegalStateException("source load could not freeze its exact presentation");
            var frozen = channel.source(); var plan = initial.require(frozen.container());
            if (raw == null) {
                // A virgin column may still need ordinary terrain/content
                // construction. It has no saved predecessor to restore. The
                // existing first live initialization will project current stock.
                if (frozen.loading().orElseThrow().predecessor() != ResourceStockSource.Phase.NEVER_WRITTEN)
                    conflict(channel, frozen, ResourceStockSourceChange.Problem.MISSING_SOURCE);
                return null;
            }
            var decoded = FrontierV3StoredContainerObservation.decode(plan.container(), plan.surface().position(), raw, level.registryAccess()).orElse(null);
            if (decoded == null) { conflict(channel, frozen, ResourceStockSourceChange.Problem.MISSING_SOURCE); return raw; }
            try {
                if (!decoded.physical().declared() && frozen.loading().orElseThrow().predecessor() == ResourceStockSource.Phase.NEVER_WRITTEN)
                    decoded.physical().stampPreparedProjection();
                if (!decoded.physical().declared()) throw new IllegalArgumentException("returning source has another native declaration");
                FrontierV3StockSourceProjection.apply(plan, channel.state(), frozen, decoded.physical().inventory(), owners);
                replace(raw, decoded.entity().saveWithFullMetadata(level.registryAccess()));
                initialized(level, plan); channel.projectedGeneration = frozen.generation();
                return raw;
            } catch (IllegalArgumentException rejected) { conflict(channel, frozen, ResourceStockSourceChange.Problem.FOREIGN_IMAGE); return raw; }
        }, FrontierV3StoredTerrainInspection.loadExecutor(level));
        return prepared.thenComposeAsync(image -> {
            var loading = channel.source();
            if (image == null || loading.phase() != ResourceStockSource.Phase.LOADING
                    || channel.projectedGeneration != loading.generation()) return CompletableFuture.completedFuture(image);
            // This inventory is private to the FULL admission. A native getter
            // would wait for the very publication this receipt must precede.
            var plan = initial.require(loading.container());
            var physical = FrontierV3StoredContainerObservation.decode(plan.container(), plan.surface().position(), image, level.registryAccess())
                    .orElseThrow(() -> new IllegalStateException("private source admission lost its provider")).physical();
            var request = new ResourceStockSourceChange.Loaded(loading, outcome(loading, OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED), layouts(channel, physical.inventory()));
            return change(channel, request).thenApplyAsync(receipt -> {
                channel.acknowledged(receipt);
                if (receipt.status() != PersistentResourceStock.Status.CURRENT) throw new IllegalStateException("private source load acknowledgement rejected");
                return image;
            }, FrontierV3StoredTerrainInspection.loadExecutor(level));
        }, FrontierV3StoredTerrainInspection.loadExecutor(level));
    }
    private CompletableFuture<PersistentResourceStock.Receipt> freeze(ServerLevel level, Channel channel) {
        var source = channel.source();
        if (source == null || channel.stock.failed()) return CompletableFuture.failedFuture(new IllegalStateException("source owner unavailable"));
        if (source.phase() == ResourceStockSource.Phase.LOADING || source.phase() == ResourceStockSource.Phase.HOT || source.phase() == ResourceStockSource.Phase.CONFLICT)
            return CompletableFuture.completedFuture(new PersistentResourceStock.Receipt(PersistentResourceStock.Status.CURRENT, channel.state()));
        return begin(channel, source).thenComposeAsync(receipt -> {
            channel.acknowledged(receipt);
            if (receipt.status() == PersistentResourceStock.Status.CURRENT) return CompletableFuture.completedFuture(receipt);
            var resumed = new CompletableFuture<PersistentResourceStock.Receipt>();
            system.scheduler().scheduleOnce(Duration.ofMillis(50), () -> FrontierV3StoredTerrainInspection.loadExecutor(level).execute(() ->
                    freeze(level, channel).whenComplete((value, error) -> { if (error == null) resumed.complete(value); else resumed.completeExceptionally(error); })), system.executionContext());
            return resumed;
        }, FrontierV3StoredTerrainInspection.loadExecutor(level));
    }
    private static void replace(CompoundTag chunk, CompoundTag after) {
        var entries = chunk.getList("block_entities", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            var current = entries.getCompound(i);
            if (current.getInt("x") == after.getInt("x") && current.getInt("y") == after.getInt("y") && current.getInt("z") == after.getInt("z")) {
                entries.set(i, after); return;
            }
        }
        throw new IllegalArgumentException("source read lost its selected block entity");
    }
}
