package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CheckpointImage;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSurface;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSurfaceActivationStateSupport;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSurfaceStatus;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSurfaceTransition;
import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.FungibleContainerLayout;
import io.farfrontier.palemirror.frontier.v3.model.FungiblePhysicalObservation;
import io.farfrontier.palemirror.frontier.v3.model.FungibleResourceLedger;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalStackAddress;
import io.farfrontier.palemirror.frontier.v3.model.ResourceCustody;
import io.farfrontier.palemirror.frontier.v3.model.FrontierContainerSocketPlan;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSocketSupport;
import io.farfrontier.palemirror.frontier.v3.model.GrayboxCell;
import io.farfrontier.palemirror.frontier.v3.model.ProductionTransformationStateSupport;
import io.farfrontier.palemirror.frontier.v3.model.ReferenceContainerCustody;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

import java.util.Comparator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Materializes one exact inventory surface at a time in naturally loaded chunks.
 *
 * <p>This executor owns the physical chest lifecycle, while operation executors only use an
 * already {@linkplain ContainerSurfaceStatus#ACTIVE active} container. Once preparation was
 * durably recorded, recovery inspects the owned chest against the canonical slots; it never
 * reconstructs a missing or altered surface.</p>
 */
final class FrontierV3ContainerSurfaceExecutor {
    private static final Map<ServerLevel, FrontierV3PreparationWindow<io.farfrontier.palemirror.frontier.v3.api.SubjectId>> PREPARATION = new java.util.WeakHashMap<>();
    enum SocketReadiness { DEFERRED, READY, CONFLICT }

    /**
     * Read-only loaded-world facts for one exact container socket.  It deliberately exposes no
     * mutable inventory stack and never loads a chunk: operators need to distinguish an absent
     * projection, a foreign socket and a stale owned chest without guessing from CONFLICT.
     */
    record Readiness(String chunk, String freshSocket, String support, String targetBlock, String chest, String slots, String mismatch,
                     boolean ordinaryPlayerNearby, boolean presentationDemand, int eligibleObserverCount, int presentationObserverCount, String supportEvidence) { }

    private FrontierV3ContainerSurfaceExecutor() { }

    static void tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierWorldState state = state(runtime);
        if (state == null) return;
        var candidates = state.inventory().surfaces().values().stream()
                .filter(ContainerSurface::fixed)
                .filter(surface -> surface.status() == ContainerSurfaceStatus.UNMATERIALIZED
                        || surface.status() == ContainerSurfaceStatus.PREPARED)
                .sorted(Comparator.comparing(ContainerSurface::containerId))
                .filter(surface -> FrontierV3LoadedWorld.ready(level, position(surface))
                        && (!ReferenceContainerCustody.isReferenceContainer(state, surface.containerId())
                            || level.shouldTickBlocksAt(position(surface))
                            || FrontierV3PhysicalDemand.presentationRequested(level, position(surface))))
                .map(ContainerSurface::containerId).toList();
        var observers = level.players().stream().filter(player -> !player.isSpectator())
                .map(net.minecraft.server.level.ServerPlayer::blockPosition).toList();
        var selected = PREPARATION.computeIfAbsent(level, ignored -> new FrontierV3PreparationWindow<>())
                .next(candidates, id -> {
                    var target = position(state.inventory().surfaces().get(id));
                    return observers.stream().mapToLong(observer -> (long) observer.distSqr(target)).min().orElse(Long.MAX_VALUE);
                }, 8);
        for (var id : selected) {
            var surface = state.inventory().surfaces().get(id);
            if (!ReferenceContainerCustody.isReferenceContainer(state, id)
                    && ContainerSurfaceActivationStateSupport.blockedByColdProduction(state, id)) continue;
            var support = FrontierContainerSocketPlan.declaredSupport(state, surface).orElse(null);
            var ledger = FrontierV3GrayboxLedger.get(level);
            var readiness = surface.status() == ContainerSurfaceStatus.UNMATERIALIZED
                    ? initialReadiness(level, state, surface, support)
                    : lifecycleSupportReadiness(level, state, surface, support);
            if (readiness == SocketReadiness.DEFERRED) continue;
            executeLifecycle(level, runtime, state, surface);
            break;
        }
        auditOneActiveSurface(level, runtime, state(runtime));
    }

    private static void executeLifecycle(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                         FrontierWorldState state, ContainerSurface surface) {
        // Reference preparation transfers held input and establishes exclusive before-write
        // custody atomically. Other surface families retain their existing admission guard.
        if (!ReferenceContainerCustody.isReferenceContainer(state, surface.containerId())
                && ContainerSurfaceActivationStateSupport.blockedByColdProduction(state, surface.containerId())) return;
        BlockPos target = position(surface);
        if (surface.status() == ContainerSurfaceStatus.UNMATERIALIZED) {
            SocketReadiness readiness = initialReadiness(level, state, surface,
                    FrontierContainerSocketPlan.declaredSupport(state, surface).orElse(null));
            if (readiness == SocketReadiness.DEFERRED) return;
            if (readiness == SocketReadiness.CONFLICT) {
                logSocketConflict(level, state, surface, readiness);
                transition(runtime, surface.containerId(), ContainerSurfaceStatus.CONFLICT);
                return;
            }
            if (ReferenceContainerCustody.isReferenceContainer(state, surface.containerId())) {
                if (!FrontierV3ReferenceContainerCustodyExecutor.prepareInitialProjection(runtime, state, surface.containerId())) return;
                state = state(runtime);
                if (state == null) return;
            } else if (!transition(runtime, surface.containerId(), ContainerSurfaceStatus.PREPARED)) return;
            resumePrepared(level, runtime, surface.containerId());
            return;
        }
        // PREPARED can survive a restart both before and after the physical chest write.  Its
        // support may still be one materializer turn behind, so wait for an absent owned
        // foundation; then either claim an empty socket or inspect the already-owned chest.
        SocketReadiness readiness = lifecycleSupportReadiness(level, state, surface,
                FrontierContainerSocketPlan.declaredSupport(state, surface).orElse(null));
        if (readiness == SocketReadiness.DEFERRED) return;
        if (readiness == SocketReadiness.CONFLICT) {
            logSocketConflict(level, state, surface, readiness);
            reportConflict(runtime, surface.containerId());
            return;
        }
        var physical = FrontierV3PhysicalContainer.loaded(level, state, surface.containerId()).orElse(null);
        if (physical != null) {
            var chest = physical.inventory();
            // PREPARED is durable before the initial slot write.  An owned empty chest is the
            // exact pre-write recovery state; populate it once.  A nonempty mismatch remains
            // player/world evidence and is never overwritten.
            if (chest.isEmpty()) {
                if (!restorePreparedOwnedEmptyChest(chest, state, surface.containerId())) reportConflict(runtime, surface.containerId());
                else activateAndConfirm(level, runtime, surface, physical);
            } else if (!matchesCanonicalSlotsOrPendingProductionOutput(chest, state, surface.containerId())) reportConflict(runtime, surface.containerId());
            else activateAndConfirm(level, runtime, surface, physical);
            return;
        }
        if (level.getBlockState(target).isAir()) {
            var block = FrontierV3FixedContainerProviders.state(state.inventory().containers().get(surface.containerId()));
            if (!FrontierV3ManagedBlockWrites.preparePlannedWrites(level, runtime,
                    List.of(new FrontierV3ManagedBlockWrites.PlannedWrite(target, block)),
                    () -> resumePrepared(level, runtime, surface.containerId()))) return;
        }
        physical = claimFreshFixed(level, target, state, surface);
        if (physical == null || !writeCanonicalSlots(physical.inventory(), state, surface.containerId())) reportConflict(runtime, surface.containerId());
        else activateAndConfirm(level, runtime, surface, physical);
    }

    private static void resumePrepared(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SubjectId id) {
        var current = state(runtime); if (current == null) return;
        var surface = current.inventory().surfaces().get(id);
        if (surface == null || surface.status() != ContainerSurfaceStatus.PREPARED || !FrontierV3LoadedWorld.ready(level, position(surface))) return;
        executeLifecycle(level, runtime, current, surface);
    }

    /** Retire our exact observed write fence before this same loaded chest can disappear. */
    static void activateAndConfirm(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                          ContainerSurface surface, ChestBlockEntity chest) {
        activateAndConfirm((ServerLevel) chest.getLevel(), runtime, surface, FrontierV3PhysicalContainer.observedChest(surface.containerId(), chest));
    }
    private static void activateAndConfirm(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                           ContainerSurface surface, FrontierV3PhysicalContainer physical) {
        if (!transition(runtime, surface.containerId(), ContainerSurfaceStatus.ACTIVE)) return;
        FrontierWorldState current = state(runtime);
        if (current == null || !ReferenceContainerCustody.isReferenceContainer(current, surface.containerId())) return;
        var lease = current.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(surface.containerId()));
        if (lease != null && lease.status() == io.farfrontier.palemirror.frontier.v3.model.PhysicalCustodyLeaseStatus.PREPARING)
            FrontierV3ReferenceContainerCustodyExecutor.reconcilePreparedProjection(level, runtime, current, lease, physical);
    }

    /** Initial installation uses the exact declared provider and existing durable projection. */
    private static FrontierV3PhysicalContainer claimFreshFixed(ServerLevel level, BlockPos target,
                                                              FrontierWorldState state, ContainerSurface surface) {
        var record = state.inventory().containers().get(surface.containerId());
        if (FrontierContainerSocketPlan.authoredInventoryCell(state, record, surface).isPresent()) {
            if (initialReadiness(level, state, surface, FrontierContainerSocketPlan.declaredSupport(state, surface).orElse(null)) != SocketReadiness.READY) return null;
            var existing = FrontierV3PhysicalContainer.inspect(level, state, surface.containerId()).orElse(null);
            if (existing == null || !existing.inventory().isEmpty() || !existing.declaration().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY).isBlank()) return null;
            existing.stampPreparedProjection();
            return existing;
        }
        if (!level.getBlockState(target).isAir() || level.getBlockState(target.below()).isAir()) return null;
        var block = FrontierV3FixedContainerProviders.state(record);
        var support = FrontierContainerSocketPlan.declaredSupport(state, surface).orElseThrow();
        if (!FrontierV3ContainerSocketProvenance.openingWrite(support, () -> level.setBlock(target, block, 3))) return null;
        var physical = FrontierV3PhysicalContainer.inspect(level, state, surface.containerId()).orElse(null);
        if (physical == null || !physical.inventory().isEmpty()
                || !physical.declaration().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY).isBlank()) return null;
        physical.stampPreparedProjection();
        return physical;
    }

    /** Bounded fair drift inspection for retained active surfaces; it does not mutate blocks. */
    private static void auditOneActiveSurface(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                              FrontierWorldState state) {
        var active = state.inventory().surfaces().values().stream()
                .filter(ContainerSurface::fixed)
                .filter(surface -> surface.status() == ContainerSurfaceStatus.ACTIVE)
                .filter(surface -> !ReferenceContainerCustody.isReferenceContainer(state, surface.containerId()))
                .sorted(Comparator.comparing(ContainerSurface::containerId)).toList();
        if (active.isEmpty()) return;
        ContainerSurface surface = active.get((int) Math.floorMod(level.getGameTime(), active.size()));
        if (!FrontierV3LoadedWorld.ready(level, position(surface))) return;
        if (!hasReadySocket(level, FrontierV3GrayboxLedger.get(level), position(surface),
                FrontierContainerSocketPlan.declaredSupport(state, surface).orElse(null))) {
            reportConflict(runtime, surface.containerId());
            return;
        }
        var physical = FrontierV3PhysicalContainer.loaded(level, state, surface.containerId()).orElse(null);
        if (physical == null || !matchesCanonicalSlotsOrPendingProductionOutput(physical.inventory(), state, surface.containerId())) reportConflict(runtime, surface.containerId());
    }

    /** Creates a fresh owned chest only after durable PREPARED state exists. */
    static ChestBlockEntity claimFreshChest(ServerLevel level, BlockPos target, SubjectId containerId) {
        return claimFreshChest(level, target, containerId, null);
    }
    private static ChestBlockEntity claimFreshChest(ServerLevel level, BlockPos target, SubjectId containerId, ContainerSocketSupport support) {
        if (!level.getBlockState(target).isAir() || level.getBlockState(target.below()).isAir()) return null;
        if (!(support == null ? level.setBlock(target, Blocks.CHEST.defaultBlockState(), 3)
                : FrontierV3ContainerSocketProvenance.openingWrite(support, () -> level.setBlock(target, Blocks.CHEST.defaultBlockState(), 3)))) return null;
        if (!(level.getBlockEntity(target) instanceof ChestBlockEntity chest)) return null;
        if (!chest.getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY).isBlank() || !chest.isEmpty()) return null;
        chest.getPersistentData().putString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY, containerId.value());
        chest.getPersistentData().putString(FrontierV3ReferenceContainerCustodyExecutor.REPLICA_PROVENANCE_KEY,
                ReferenceContainerCustody.provenance(containerId));
        chest.setChanged();
        return chest;
    }

    static ChestBlockEntity activeChest(ServerLevel level, BlockPos target, SubjectId containerId) {
        if (!(level.getBlockEntity(target) instanceof ChestBlockEntity chest)) return null;
        return containerId.value().equals(chest.getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY)) ? chest : null;
    }

    static boolean writeCanonicalSlots(net.minecraft.world.Container chest, FrontierWorldState state, SubjectId containerId) {
        if (!chest.isEmpty()) return false;
        Optional<List<ItemStack>> planned = plannedCanonicalSlots(state, containerId, chest.getContainerSize());
        if (planned.isEmpty()) return false;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) chest.setItem(slot, planned.orElseThrow().get(slot));
        chest.setChanged();
        return matchesCanonicalSlots(chest, state, containerId);
    }

    /** The sole safe PREPARED recovery write: an already-owned chest must still be empty. */
    static boolean restorePreparedOwnedEmptyChest(net.minecraft.world.Container chest, FrontierWorldState state, SubjectId containerId) {
        return chest.isEmpty() && writeCanonicalSlots(chest, state, containerId);
    }

    /**
     * Replaces an already-owned exact chest only after the replica adapter has compared the
     * complete old physical snapshot to retained evidence and durably emitted the next one.
     * It is deliberately package-private so no generic surface lifecycle can use it.
     */
    static boolean replaceCanonicalSlots(net.minecraft.world.Container chest, FrontierWorldState state, SubjectId containerId) {
        Optional<List<ItemStack>> planned = plannedCanonicalSlots(state, containerId, chest.getContainerSize());
        if (planned.isEmpty()) return false;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) chest.setItem(slot, planned.orElseThrow().get(slot));
        chest.setChanged();
        return matchesCanonicalSlots(chest, state, containerId);
    }

    static boolean matchesCanonicalSlots(net.minecraft.world.Container chest, FrontierWorldState state, SubjectId containerId) {
        if (state.inventory().containers().get(containerId) == null) return false;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ExactItemStack expected = state.inventory().itemAt(containerId, slot).orElse(null);
            var delegated=FrontierV3ProductionOutputSlots.retained(state,containerId,slot);
            if(delegated.isPresent() && !FrontierV3ProductionOutputSlots.matches(chest.getItem(slot),delegated.orElseThrow()))return false;
            if (expected != null && !FrontierV3ExactItemPresentation.exactMatch(chest.getItem(slot), expected)) return false;
        }
        return matchesFungibleSlots(chest, state, containerId);
    }

    /**
     * A physical transformation has a deliberately tiny crash window: its exact tagged output
     * can be durable in one named owned slot before the corresponding canonical receipt is
     * replayed.  That is not player drift.  Accept only this exact pending output; every other
     * slot (and every approximate/foreign output) remains strict conflict evidence.
     */
    static boolean matchesCanonicalSlotsOrPendingProductionOutput(net.minecraft.world.Container chest, FrontierWorldState state, SubjectId containerId) {
        if (matchesCanonicalSlots(chest, state, containerId)) return true;
        if (state.inventory().containers().get(containerId) == null) return false;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ExactItemStack expected = state.inventory().itemAt(containerId, slot).orElse(null);
            if (expected == null ? chest.getItem(slot).isEmpty()
                    : FrontierV3ExactItemPresentation.exactMatch(chest.getItem(slot), expected)) continue;
            if (!pendingProductionOutputAt(state, containerId, slot, chest.getItem(slot))) return false;
        }
        return true;
    }

    static List<FungiblePhysicalObservation.Stack> observedFungibleSlots(net.minecraft.world.Container chest, FrontierWorldState state, SubjectId containerId) {
        return observedFungibleSlots(chest, state, containerId, java.util.Set.of());
    }
    /** A retained transformation may create an exact output before canonical confirmation. */
    static List<FungiblePhysicalObservation.Stack> observedFungibleSlots(net.minecraft.world.Container chest,
            FrontierWorldState state, SubjectId containerId, java.util.Set<Integer> declaredExactOutputs) {
        List<FungiblePhysicalObservation.Stack> observed = new java.util.ArrayList<>();
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            var delegated=FrontierV3ProductionOutputSlots.retained(state,containerId,slot);
            if(state.inventory().itemAt(containerId,slot).isPresent() || declaredExactOutputs.contains(slot)
                    || delegated.isPresent() && FrontierV3ProductionOutputSlots.matches(chest.getItem(slot),delegated.orElseThrow()))continue;
            ItemStack actual = chest.getItem(slot);
            if (!actual.isEmpty()) observed.add(new FungiblePhysicalObservation.Stack(
                    new PhysicalStackAddress.ContainerSlot(new io.farfrontier.palemirror.frontier.v3.model.InventoryCustody.ContainerSlot(containerId, slot)),
                    BuiltInRegistries.ITEM.getKey(actual.getItem()).toString(), actual.getCount()));
        }
        return List.copyOf(observed);
    }

    /** Fungible layout bytes carry kind/count only; modified item components cannot be erased into that evidence. */
    static boolean hasForeignFungibleComponents(net.minecraft.world.Container chest, FrontierWorldState state, SubjectId containerId) {
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            if(state.inventory().itemAt(containerId,slot).isPresent())continue;
            var delegated=FrontierV3ProductionOutputSlots.retained(state,containerId,slot);
            if(delegated.isPresent() && FrontierV3ProductionOutputSlots.matches(chest.getItem(slot),delegated.orElseThrow()))continue;
            ItemStack actual = chest.getItem(slot);
            if (!actual.isEmpty() && !ItemStack.isSameItemSameComponents(actual,
                    new ItemStack(actual.getItem(), actual.getCount()))) return true;
        }
        return false;
    }

    private static boolean matchesFungibleSlots(net.minecraft.world.Container chest, FrontierWorldState state, SubjectId containerId) {
        if (hasForeignFungibleComponents(chest, state, containerId)) return false;
        FungibleResourceLedger resources = state.inventory().fungibleResources();
        List<io.farfrontier.palemirror.frontier.v3.model.CustodyAccount> accounts = resources.accounts().values().stream()
                .filter(account -> account.custody() instanceof ResourceCustody.Container value && value.containerId().equals(containerId)).toList();
        List<FungiblePhysicalObservation.Stack> observed = observedFungibleSlots(chest, state, containerId);
        if (overlapsHarvestOutputReservation(state, observed)) return false;
        var record = state.inventory().containers().get(containerId);
        try {
            for (var section : record.compartmentLayout().sections().keySet()) {
                var holder = new ResourceCustody.Container(containerId, section);
                var account = io.farfrontier.palemirror.frontier.v3.model.FungibleResourceCustodySupport.accountAtContainer(state, containerId, section);
                var stacks = io.farfrontier.palemirror.frontier.v3.model.ContainerResourceAccounts.observed(state.inventory(), holder, observed);
                if (account.isEmpty()) { if (!stacks.isEmpty()) return false; else continue; }
                long epoch = resources.bindings().values().stream().filter(binding -> binding.accountId().equals(account.orElseThrow().id()))
                        .mapToLong(io.farfrontier.palemirror.frontier.v3.model.PhysicalStackBinding::authorityEpoch).findFirst().orElse(1L);
                FungiblePhysicalObservation.bind(resources, account.orElseThrow().id(), epoch, stacks);
            }
            return true;
        } catch (IllegalArgumentException invalid) { return false; }
    }

    /** Build the complete owned image before touching even one physical slot. */
    static Optional<List<ItemStack>> plannedCanonicalSlots(FrontierWorldState state, SubjectId containerId, int capacity) {
        if(FrontierV3ProductionOutputSlots.retained(state,containerId).isPresent())return Optional.empty(); // This writer cannot rebuild a delegated exact slot.
        if (state.inventory().containers().get(containerId) == null
                || capacity != state.inventory().containers().get(containerId).slotCount()) return Optional.empty();
        List<ItemStack> planned = new ArrayList<>(java.util.Collections.nCopies(capacity, ItemStack.EMPTY));
        for (int slot = 0; slot < capacity; slot++) {
            ExactItemStack item = state.inventory().itemAt(containerId, slot).orElse(null);
            if (item != null) {
                ResourceLocation id = ResourceLocation.tryParse(item.itemKind());
                if (id == null || !BuiltInRegistries.ITEM.containsKey(id)
                        || BuiltInRegistries.ITEM.get(id) == net.minecraft.world.item.Items.AIR
                        || item.count() > BuiltInRegistries.ITEM.get(id).getDefaultMaxStackSize()) return Optional.empty();
                planned.set(slot, FrontierV3ExactItemPresentation.materializedStack(item));
            }
        }
        FungibleResourceLedger resources = state.inventory().fungibleResources();
        List<io.farfrontier.palemirror.frontier.v3.model.CustodyAccount> accounts = resources.accounts().values().stream()
                .filter(account -> account.custody() instanceof ResourceCustody.Container value && value.containerId().equals(containerId)).toList();
        if (accounts.isEmpty()) return Optional.of(List.copyOf(planned));
        // The domain image owns placement for every container, not a second adapter packing algorithm.
        Map<Integer, ReferenceContainerCustody.ProjectedFungibleSlot> projected;
        try { projected = ReferenceContainerCustody.expectedFungibleSlots(state, containerId); }
        catch (FungibleContainerLayout.CapacityUnavailable full) { return Optional.empty(); }
        for (var entry : projected.entrySet()) {
            int slot = entry.getKey(); var expected = entry.getValue();
            ResourceLocation id = ResourceLocation.tryParse(expected.itemKind());
            if (id == null || !BuiltInRegistries.ITEM.containsKey(id)
                    || BuiltInRegistries.ITEM.get(id) == net.minecraft.world.item.Items.AIR
                    || slot < 0 || slot >= capacity || !planned.get(slot).isEmpty()
                    || expected.quantity() > BuiltInRegistries.ITEM.get(id).getDefaultMaxStackSize()) return Optional.empty();
            planned.set(slot, new ItemStack(BuiltInRegistries.ITEM.get(id), expected.quantity()));
        }
        return Optional.of(List.copyOf(planned));
    }

    /** Shared by the complete-image writer and its pure slot-selection regression. */
    static int nextProjectionSlot(FrontierWorldState state, SubjectId containerId, int capacity, int from,
                                  java.util.function.IntPredicate occupied) {
        var reserved = state.reservedContainerSlots(containerId);
        for (int candidate = from; candidate < capacity; candidate++) {
            if (!occupied.test(candidate)
                    && !reserved.contains(candidate)) return candidate;
        }
        return capacity;
    }

    /** A physically occupied promised output slot is drift, never available fungible custody. */
    static boolean overlapsHarvestOutputReservation(FrontierWorldState state, List<FungiblePhysicalObservation.Stack> stacks) {
        return stacks.stream().anyMatch(stack -> stack.address() instanceof PhysicalStackAddress.ContainerSlot address
                && state.harvestOutputReserves(address.slot()));
    }

    private static boolean pendingProductionOutputAt(FrontierWorldState state, SubjectId containerId, int slot, net.minecraft.world.item.ItemStack physical) {
        return state.physicalIntents().values().stream()
                .filter(intent -> intent.kind() == PhysicalIntentKind.PRODUCTION_TRANSFORMATION)
                .filter(intent -> intent.status() == PhysicalIntentStatus.RUNNING || intent.status() == PhysicalIntentStatus.UNKNOWN_AFTER_RESTART)
                .anyMatch(intent -> matchesPendingProductionOutput(state, intent, containerId, slot, physical));
    }

    private static boolean matchesPendingProductionOutput(FrontierWorldState state, PhysicalIntent intent, SubjectId containerId, int slot,
                                                          net.minecraft.world.item.ItemStack physical) {
        try {
            ProductionTransformationStateSupport.Target target = ProductionTransformationStateSupport.target(state, intent);
            return target.slot().containerId().equals(containerId) && target.slot().slot() == slot
                    && FrontierV3ExactItemPresentation.exactMatch(physical, target.output());
        } catch (IllegalArgumentException ignored) {
            // A broken canonical intent never grants a physical exception to the drift audit.
            return false;
        }
    }

    static boolean reportConflict(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SubjectId containerId) {
        return reportConflictResult(runtime, containerId) instanceof CommandResult.Accepted;
    }

    static CommandResult reportConflictResult(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SubjectId containerId) {
        var state = runtime.decodedState().orElse(null);
        var surface = state == null ? null : state.inventory().surfaces().get(containerId);
        if (surface != null && surface.status() != ContainerSurfaceStatus.CONFLICT)
            org.slf4j.LoggerFactory.getLogger(FrontierV3ContainerSurfaceExecutor.class).warn("PMV3_CONTAINER_CONFLICT container={} prior={}; retaining caller evidence", containerId,
                    surface.status(), new IllegalStateException("physical container conflict observation"));
        return transitionResult(runtime, containerId, ContainerSurfaceStatus.CONFLICT);
    }

    static Readiness readiness(ServerLevel level, FrontierWorldState state, SubjectId containerId) {
        ContainerSurface surface = state.inventory().surfaces().get(containerId);
        if (surface == null) return new Readiness("UNKNOWN_CONTAINER", "", "", "", "", "", "", false, false, 0, 0, "");
        if (!surface.fixed()) {
            var physical = FrontierV3PhysicalContainer.inspect(level, state, containerId).orElse(null);
            if (physical == null) return new Readiness("BODY_UNAVAILABLE", "NOT_APPLICABLE_MOBILE", "",
                    "", "", "", "", false, false, 0, 0, "");
            var demand = FrontierV3PhysicalDemand.readiness(level, physical.position());
            return new Readiness("LOADED", "NOT_APPLICABLE_MOBILE", "", "", physical.declared() ? "OWNED" : "UNTAGGED",
                    matchesCanonicalSlots(physical.inventory(), state, containerId) ? "CURRENT" : "MISMATCH", "",
                    demand.ordinaryPlayerNearby(), demand.presentationDemand(), demand.eligibleObserverCount(), demand.presentationObserverCount(), "");
        }
        BlockPos target = position(surface);
        // For the F0.2B reference scopes an evicted-ticking chunk retained in the server's
        // serialization cache is prior replica evidence, not a physical custody candidate.
        // Keep the generic materializer's loaded-socket diagnostic unchanged for every other
        // family while reporting the same eligibility boundary used by the custody adapter.
        if (!FrontierV3LoadedWorld.ready(level, target) || (ReferenceContainerCustody.isReferenceContainer(state, containerId) && !level.shouldTickBlocksAt(target))) {
            return new Readiness("UNLOADED", "", "", "", "", "", "", false, false, 0, 0, "");
        }
        io.farfrontier.palemirror.frontier.v3.model.ContainerSocketSupport support = FrontierContainerSocketPlan.declaredSupport(state, surface).orElse(null);
        SocketReadiness supportStatus = supportReadiness(level, FrontierV3GrayboxLedger.get(level), target, support);
        var physical = FrontierV3PhysicalContainer.inspect(level, state, containerId).orElse(null);
        var owned = physical == null || !physical.declared() ? null : physical.inventory();
        var chest = physical == null ? null : physical.inventory();
        SocketReadiness fresh = socketReadiness(level, FrontierV3GrayboxLedger.get(level), target, support);
        String chestStatus = chest == null ? "NO_CHEST" : owned != null ? "OWNED" : "FOREIGN_OR_UNTAGGED";
        String slots = owned == null ? "UNAVAILABLE" : matchesCanonicalSlots(owned, state, containerId) ? "CURRENT"
                : matchesCanonicalSlotsOrPendingProductionOutput(owned, state, containerId) ? "PENDING_PRODUCTION_OUTPUT" : "MISMATCH";
        String mismatch = owned == null || slots.equals("CURRENT") || slots.equals("PENDING_PRODUCTION_OUTPUT") ? ""
                : firstMismatch(owned, state, containerId);
        FrontierV3PhysicalDemand.Readiness demand = FrontierV3PhysicalDemand.readiness(level, target);
        return new Readiness("LOADED", freshSocketDiagnostic(fresh, owned != null), supportStatus.name(),
                BuiltInRegistries.BLOCK.getKey(level.getBlockState(target).getBlock()).toString(), chestStatus, slots, mismatch,
                demand.ordinaryPlayerNearby(), demand.presentationDemand(), demand.eligibleObserverCount(), demand.presentationObserverCount(), supportEvidence(level, state, target, support));
    }

    /** One bounded, read-only point explanation. A generic DEFERRED must not hide
     * an absent declaration, withdrawn support or an unprojected foundation. */
    private static String supportEvidence(ServerLevel level, FrontierWorldState state, BlockPos target, ContainerSocketSupport support) {
        var p = target.below();
        var delta = state.physicalDeltas().get(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(p.getX(), p.getY(), p.getZ()));
        return "declaration=" + support + ";actual=" + BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock())
                + ";claim=" + FrontierV3GrayboxLedger.get(level).claim(p) + ";delta=" + delta;
    }

    /** A fresh-socket probe is intentionally inapplicable after the exact owned chest exists. */
    static String freshSocketDiagnostic(SocketReadiness fresh, boolean ownedChestPresent) {
        return ownedChestPresent ? "NOT_APPLICABLE_OWNED" : fresh.name();
    }

    private static String firstMismatch(net.minecraft.world.Container chest, FrontierWorldState state, SubjectId containerId) {
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ExactItemStack expected = state.inventory().itemAt(containerId, slot).orElse(null); ItemStack actual = chest.getItem(slot);
            if (expected == null ? actual.isEmpty() : FrontierV3ExactItemPresentation.exactMatch(actual, expected)) continue;
            CustomData data = actual.get(DataComponents.CUSTOM_DATA);
            String actualId = data == null ? "" : data.copyTag().getString(FrontierV3ExactItemPresentation.ITEM_ID_KEY);
            return "slot=" + slot + ";expected=" + (expected == null ? "EMPTY" : expected.id().value() + "/" + expected.itemKind() + "/" + expected.count())
                    + ";actual=" + (actual.isEmpty() ? "EMPTY" : BuiltInRegistries.ITEM.getKey(actual.getItem()) + "/" + actual.getCount() + "/" + actualId);
        }
        return "";
    }

    /**
     * Separates a not-yet-projected owned socket from a player/world obstruction.  Only the
     * latter is terminal conflict evidence; the former must wait without changing canonical
     * container state.
     */
    private static SocketReadiness lifecycleSupportReadiness(ServerLevel level, FrontierWorldState state, ContainerSurface surface, ContainerSocketSupport support) {
        return FrontierContainerSocketPlan.authoredInventoryCell(state, state.inventory().containers().get(surface.containerId()), surface).isPresent()
                ? initialReadiness(level, state, surface, support)
                : supportReadiness(level, FrontierV3GrayboxLedger.get(level), position(surface), support);
    }
    private static SocketReadiness initialReadiness(ServerLevel level, FrontierWorldState state, ContainerSurface surface, ContainerSocketSupport support) {
        var record = state.inventory().containers().get(surface.containerId());
        var cell = FrontierContainerSocketPlan.authoredInventoryCell(state, record, surface);
        if (cell.isEmpty()) return socketReadiness(level, FrontierV3GrayboxLedger.get(level), position(surface), support);
        var target = position(surface);
        var claim = FrontierV3GrayboxLedger.get(level).claim(target);
        if (claim == null) return SocketReadiness.DEFERRED; // Fabric owns creation; storage never places a replacement.
        var expected = cell.orElseThrow();
        if (claim.conflicted() || !claim.owner().equals(expected.ownerId().value())
                || !claim.material().equals(expected.material().wireIdentity())
                || !claim.semanticPart().equals(expected.semanticPart().name())
                || state.physicalDeltas().containsKey(surface.position())) return SocketReadiness.CONFLICT;
        var physical = FrontierV3PhysicalContainer.inspect(level, state, surface.containerId()).orElse(null);
        if (physical == null) return SocketReadiness.CONFLICT;
        var declared = physical.declaration().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY);
        return declared.isBlank() && physical.inventory().isEmpty() || physical.declared()
                ? SocketReadiness.READY : SocketReadiness.CONFLICT;
    }

    static SocketReadiness socketReadiness(ServerLevel level, FrontierV3GrayboxLedger ledger, BlockPos target, GrayboxCell support) {
        // A destroyed/temporarily unavailable canonical facility has no socket to materialize;
        // it is capacity loss, not evidence that the player obstructed a future chest.
        SocketReadiness readiness = supportReadiness(level, ledger, target, support);
        if (readiness != SocketReadiness.READY) return readiness;
        return level.getBlockState(target).isAir() ? SocketReadiness.READY : SocketReadiness.CONFLICT;
    }
    static SocketReadiness socketReadiness(ServerLevel level, FrontierV3GrayboxLedger ledger, BlockPos target,
            io.farfrontier.palemirror.frontier.v3.model.ContainerSocketSupport support) {
        // The geometry owner must settle its opening before the native terrain preimage
        // can be classified as an obstruction. This is common readiness, not quarry policy.
        SocketReadiness readiness = supportReadiness(level, ledger, target, support);
        if (readiness != SocketReadiness.READY) return readiness;
        return level.getBlockState(target).isAir() ? SocketReadiness.READY : SocketReadiness.CONFLICT;
    }
    private static void logSocketConflict(ServerLevel level, FrontierWorldState state, ContainerSurface surface,
                                          SocketReadiness readiness) {
        var target = position(surface);
        var ledger = FrontierV3GrayboxLedger.get(level);
        org.slf4j.LoggerFactory.getLogger(FrontierV3ContainerSurfaceExecutor.class).warn(
                "PMV3_CONTAINER_SOCKET_CONFLICT container={} phase={} position={} readiness={} actual={} support={} openingWitness={} supportWitness={}",
                surface.containerId().value(), surface.status(), surface.position(), readiness,
                FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(target)),
                FrontierContainerSocketPlan.declaredSupport(state, surface).orElse(null),
                ledger.worksite(target), ledger.worksite(target.below()));
    }
    static SocketReadiness supportReadiness(ServerLevel level, FrontierV3GrayboxLedger ledger, BlockPos target,
            io.farfrontier.palemirror.frontier.v3.model.ContainerSocketSupport support) {
        return FrontierV3ContainerSocketProvenance.inspect(level, ledger, target, support);
    }
    private static boolean hasReadySocket(ServerLevel level, FrontierV3GrayboxLedger ledger, BlockPos target,
            io.farfrontier.palemirror.frontier.v3.model.ContainerSocketSupport support) {
        return supportReadiness(level, ledger, target, support) == SocketReadiness.READY;
    }

    /** Checks only the owned foundation, so PREPARED recovery can inspect an already-owned chest. */
    static SocketReadiness supportReadiness(ServerLevel level, FrontierV3GrayboxLedger ledger, BlockPos target, GrayboxCell support) {
        if (support == null) return SocketReadiness.DEFERRED;
        BlockPos supportPosition = target.below();
        FrontierV3GrayboxLedger.Claim claim = ledger.claim(supportPosition);
        if (claim == null && level.getBlockState(supportPosition).isAir()) return SocketReadiness.DEFERRED;
        return matchesReadySocket(level, claim, support, supportPosition) ? SocketReadiness.READY : SocketReadiness.CONFLICT;
    }

    private static boolean hasReadySocket(ServerLevel level, FrontierV3GrayboxLedger ledger, BlockPos target, GrayboxCell support) {
        return support != null && matchesReadySocket(level, ledger.claim(target.below()), support, target.below());
    }

    private static boolean matchesReadySocket(ServerLevel level, FrontierV3GrayboxLedger.Claim claim, GrayboxCell support, BlockPos position) {
        return claim != null && !claim.conflicted() && claim.owner().equals(support.ownerId().value())
                && claim.material().equals(support.material().wireIdentity()) && claim.semanticPart().equals(support.semanticPart().name())
                && level.getBlockState(position).equals(FrontierV3GrayboxExecutor.material(support.material()));
    }

    private static boolean transition(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SubjectId containerId,
                                      ContainerSurfaceStatus status) {
        return transitionResult(runtime, containerId, status) instanceof CommandResult.Accepted;
    }

    private static CommandResult transitionResult(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SubjectId containerId,
                                                   ContainerSurfaceStatus status) {
        io.farfrontier.palemirror.frontier.v3.api.FrontierCanonicalState<?> checkpoint = runtime.canonicalState().orElseThrow(() -> new IllegalStateException("v3 runtime is inactive"));
        CommandId commandId = new CommandId("executor:surface-" + status.name().toLowerCase(java.util.Locale.ROOT)
                + "-" + containerId.value().replace(':', '-'));
        CommandResult result = runtime.submit(new FrontierCommand(1, commandId, checkpoint.worldId(), checkpoint.revision(), checkpoint.instant(),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(commandId),
                new ContainerSurfaceTransition(containerId, status))).orElseThrow(() -> new IllegalStateException("v3 runtime is inactive"));
        return result;
    }

    private static BlockPos position(ContainerSurface surface) {
        return new BlockPos(surface.position().x(), surface.position().y(), surface.position().z());
    }

    private static FrontierWorldState state(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        return runtime.decodedState().orElse(null);
    }
}
