package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSurface;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSurfaceStatus;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSurfaceTransition;
import io.farfrontier.palemirror.frontier.v3.model.ContainerLocation;
import io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryPhase;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.MaterialContainerImage;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalCustodyLease;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalCustodyLeaseStatus;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalCustodyUnresolvedReason;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaCustodyPayloads.CustodyAcquired;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaCustodyPayloads.CustodyCheckpointed;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaCustodyPayloads.CustodyReleased;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaCustodyPayloads.ReplicaDeclared;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaCustodyPayloads.ReplicaConflictObserved;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaCustodyPayloads.ReplicaObserved;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaCustodyPayloads.ReferenceProjectionPrepared;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaCustodyPayloads.ProjectionCustodyConfirmed;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaRecord;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaState;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalStackAddress;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalStackBinding;
import io.farfrontier.palemirror.frontier.v3.model.ReferenceContainerCustody;
import io.farfrontier.palemirror.frontier.v3.model.ReferenceProjectionDeferred;
import io.farfrontier.palemirror.frontier.v3.model.ReplicaCustodyDiagnosticProducer;
import io.farfrontier.palemirror.frontier.v3.model.ResourceCustody;
import io.farfrontier.palemirror.frontier.v3.model.FungibleStackBindingsReleased;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The shared physical replica adapter for fixed stores/stations and mobile storage.
 *
 * <p>Declared location selects the physical provider. Every observation enters the existing
 * replica kernel; slot projection requires a durable before-write fence and retained physical
 * predecessor evidence. Surface phase alone grants no custody. This owner neither force-loads
 * chunks, creates bodies, changes goods title nor awards work progress.</p>
 */
final class FrontierV3ReferenceContainerCustodyExecutor {
    static final String REPLICA_PROVENANCE_KEY = "pale_mirror:reference_container_provenance";
    private static final long ABSENT_CONFIRMATION_TICKS = 2L;
    /** Transient sampling debounce only; all admitted replica evidence remains durable. */
    private static final Map<ServerLevel, Map<SubjectId, Long>> ABSENT_SINCE_TICK = new WeakHashMap<>();
    /**
     * JVM-local observation only.  A reboot starts with no physical witness, so its persisted
     * HOT layout must survive until a naturally ticking source can reconcile it.  Once that
     * exact epoch has been witnessed in this server process, a later ordinary unload must take
     * the normal checkpoint/release path rather than retaining HOT custody indefinitely.
     */
    private static final Map<ServerLevel, Map<SubjectId, Long>> OBSERVED_CUSTODY_EPOCHS = new WeakHashMap<>();
    private static final int MAX_DISCOVERY_PER_TURN = 8;
    private static final Map<ServerLevel, FrontierV3IndexedWorkWindow<SubjectId, PhysicalCustodyLease>> LEASE_WINDOWS = new WeakHashMap<>();
    private static final Map<ServerLevel, FrontierV3IndexedWorkWindow<SubjectId, ContainerSurface>> SURFACE_WINDOWS = new WeakHashMap<>();
    private static final Map<ServerLevel, FrontierV3ContainerServiceWindow> SERVICE_WINDOWS = new WeakHashMap<>();
    private static final Map<ServerLevel, FrontierV3ContainerServiceWindow> DEPARTURE_WINDOWS = new WeakHashMap<>();
    /** One exact next phase from this owner's previous drain turn, never saved authority. */
    private static final Map<ServerLevel, PhysicalCustodyLease> CHECKPOINT_CONTINUATIONS = new WeakHashMap<>();

    private FrontierV3ReferenceContainerCustodyExecutor() { }

    /** A live customer reached the exact provider. This hint confers no resource authority. */
    static void requestLoadedService(ServerLevel level, SubjectId container) {
        SERVICE_WINDOWS.computeIfAbsent(level, ignored -> new FrontierV3ContainerServiceWindow())
                .request(container, level.getGameTime());
    }

    /** Native unload locates relevant owners; it cannot observe a durable release. */
    static void observeChunkDeparture(ServerLevel level, FrontierWorldState state, ChunkPos chunk) {
        for (var id : FrontierV3HandoffIndex.containers(level, state.inventory().surfaces(), chunk)) {
            var lease = referenceDrainLease(state, id);
            if (lease != null && Objects.equals(observedCustodyEpochs(level).get(lease.scopeId()), lease.authorityEpoch()))
                DEPARTURE_WINDOWS.computeIfAbsent(level, ignored -> new FrontierV3ContainerServiceWindow())
                        .request(id, level.getGameTime());
        }
    }

    private static PhysicalCustodyLease referenceDrainLease(FrontierWorldState state, SubjectId id) {
        var lease = state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(id));
        return lease != null && lease.providerId().equals(ReferenceContainerCustody.PROVIDER_ID)
                && (lease.status() == PhysicalCustodyLeaseStatus.ACQUIRED
                    || lease.status() == PhysicalCustodyLeaseStatus.CHECKPOINTED) ? lease : null;
    }

    /**
     * An unloaded reference scope may release only after its fungible layout is no longer the
     * current HOT evidence.  This is intentionally narrower than a generic live-lease check:
     * an epoch mismatch remains fenced and follows the normal release/conflict route.
     */
    static boolean retainsUnobservedRestartFungibleHot(Map<SubjectId, Long> observedEpochs,
                                                       io.farfrontier.palemirror.frontier.v3.model.FungibleResourceLedger resources,
                                                       PhysicalCustodyLease lease) {
        return !Objects.equals(observedEpochs.get(lease.scopeId()), lease.authorityEpoch())
                && resources.bindings().values().stream().anyMatch(binding -> binding.authorityEpoch() == lease.authorityEpoch()
                && resources.accounts().get(binding.accountId()).custody() instanceof ResourceCustody.Container container
                && container.containerId().equals(lease.objectId()));
    }

    static boolean retainsUnobservedRestartFungibleHot(ServerLevel level, FrontierWorldState state, PhysicalCustodyLease lease) {
        return retainsUnobservedRestartFungibleHot(observedCustodyEpochs(level), state.inventory().fungibleResources(), lease);
    }

    static boolean requiresLoadedMutationConfirmation(PhysicalCustodyLease lease, PhysicalReplicaRecord replica,
                                                      String canonicalFingerprint) {
        return lease != null && lease.live() && replica != null
                && replica.state() == PhysicalReplicaState.OBSERVED_CURRENT
                && !replica.fingerprint().equals(canonicalFingerprint);
    }

    private static Map<SubjectId, Long> observedCustodyEpochs(ServerLevel level) {
        return OBSERVED_CUSTODY_EPOCHS.computeIfAbsent(level, ignored -> new HashMap<>());
    }

    /** Restart after closure WAL but before a producer retires its physical witness.
     * Ordinary release alone is not a receipt: require that exact epoch's emitted successor. */
    static boolean confirmedMutationAlreadyClosed(PhysicalCustodyLease lease, PhysicalReplicaRecord replica,
            String canonical, String physical, String provenance) {
        return lease.status() == PhysicalCustodyLeaseStatus.RELEASED && lease.objectId().equals(replica.objectId())
                && lease.providerId().equals(ReferenceContainerCustody.PROVIDER_ID)
                && replica.state() == PhysicalReplicaState.EXPECTED
                && replica.replicaRevision() == lease.expectedReplicaRevision() + 1
                && replica.emittedCanonicalRevision() > lease.expectedCanonicalRevision()
                && replica.fingerprint().equals(canonical) && canonical.equals(physical)
                && replica.provenance().equals(provenance);
    }

    static ContainerSurface selectRoundRobin(List<ContainerSurface> eligible, long tick) {
        if (eligible.isEmpty()) throw new IllegalArgumentException("reference custody has no eligible container");
        return eligible.get((int) Math.floorMod(tick, eligible.size()));
    }

    static boolean initialDeclarationReady(ContainerSurfaceStatus status, net.minecraft.world.Container chest) {
        return status == ContainerSurfaceStatus.ACTIVE && chest != null;
    }

    static boolean readyForReplicaObservation(ContainerSurfaceStatus status) {
        return status == ContainerSurfaceStatus.ACTIVE;
    }

    /** Fixed birth/adoption belongs to its lifecycle owner, not an inventory-observation turn. */
    static boolean readyForReferenceDiscovery(ContainerSurface surface) {
        if (surface.status() == ContainerSurfaceStatus.RETIRED) return false;
        return !surface.fixed() || surface.status() == ContainerSurfaceStatus.ACTIVE
                || surface.status() == ContainerSurfaceStatus.CONFLICT;
    }

    static List<ContainerSurface> eligibleReferenceSurfaces(FrontierWorldState state, List<ContainerSurface> loaded) {
        return loaded.stream().filter(surface -> ReferenceContainerCustody.isReferenceContainer(state, surface.containerId()))
                .filter(FrontierV3ReferenceContainerCustodyExecutor::readyForReferenceDiscovery)
                // Preserve the discovery window's cyclic order. Sorting here would
                // repeatedly put low IDs before the tail when that window wraps.
                // Ordinary released conflicts remain isolated. A retained pending-write
                // conflict may receive matching later evidence under its same exact epoch;
                // round-robin selection prevents that inspection from monopolizing service.
                .filter(surface -> {
                    PhysicalReplicaRecord replica = state.replicaCustody().replicas().get(surface.containerId());
                    if (replica == null || replica.state() != PhysicalReplicaState.CONFLICT) return true;
                    PhysicalCustodyLease lease = state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(surface.containerId()));
                    return ReferenceContainerCustody.hasLiveCustody(state, surface.containerId()) && lease.status() == PhysicalCustodyLeaseStatus.UNRESOLVED
                            && lease.unresolvedReason() == PhysicalCustodyUnresolvedReason.OBSERVATION_MISMATCH;
                }).toList();
    }

    static Observed observed(FrontierWorldState state, SubjectId containerId, ChestBlockEntity chest) {
        return observedContainer(state, containerId, chest == null ? null : FrontierV3PhysicalContainer.observedChest(containerId, chest));
    }

    static Observed observedRetained(FrontierWorldState state, SubjectId containerId, ChestBlockEntity chest) {
        return observedRetainedContainer(state, containerId, chest == null ? null : FrontierV3PhysicalContainer.observedChest(containerId, chest));
    }

    static Observed observedContainer(FrontierWorldState state, SubjectId containerId, FrontierV3PhysicalContainer physical) {
        return observed(state, containerId, physical, false);
    }

    static Observed observedRetainedContainer(FrontierWorldState state, SubjectId containerId, FrontierV3PhysicalContainer physical) {
        return observed(state, containerId, physical, true);
    }

    private static Observed observed(FrontierWorldState state, SubjectId containerId, FrontierV3PhysicalContainer physical,
                                     boolean retainedImage) {
        if (physical == null) return new Observed("sha256:missing-" + containerId.value(), "missing:" + containerId.value());
        if (!physical.containerId().equals(containerId)) throw new IllegalArgumentException("observation has a foreign container address");
        var chest = physical.inventory();
        boolean bulk = true; // Fungible permutations are classified by the declared compartment fingerprint.
        Set<String> ownedKinds = state.inventory().fungibleResources().accounts().values().stream()
                .filter(account -> account.custody() instanceof ResourceCustody.Container location
                        && location.containerId().equals(containerId))
                .flatMap(account -> account.lotQuantities().keySet().stream())
                .map(id -> state.inventory().fungibleResources().lots().get(id).itemKind())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        List<ReferenceContainerCustody.ObservedSlot> slots = new ArrayList<>(chest.getContainerSize());
        var projected = ReferenceContainerCustody.expectedFungibleSlots(state, containerId);
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (stack.isEmpty()) slots.add(ReferenceContainerCustody.ObservedSlot.empty(slot));
            else {
                CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
                String kind = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                ReferenceContainerCustody.ProjectedFungibleSlot fungible = projected.get(slot);
                if (custom == null && (retainedImage || bulk && ownedKinds.contains(kind)
                        && state.inventory().itemAt(containerId, slot).isEmpty()
                        || fungible != null && fungible.itemKind().equals(kind)
                        && fungible.quantity() == stack.getCount())
                        && ItemStack.isSameItemSameComponents(stack, new ItemStack(stack.getItem(), stack.getCount()))) {
                    slots.add(ReferenceContainerCustody.ObservedSlot.fungible(slot, kind, stack.getCount()));
                    continue;
                }
                String itemId = custom == null ? "foreign:" + BuiltInRegistries.ITEM.getKey(stack.getItem())
                        : custom.copyTag().getString(FrontierV3ExactItemPresentation.ITEM_ID_KEY);
                if (itemId.isBlank()) itemId = "foreign:" + BuiltInRegistries.ITEM.getKey(stack.getItem());
                slots.add(new ReferenceContainerCustody.ObservedSlot(slot, itemId, kind, stack.getCount()));
            }
        }
        return new Observed(ReferenceContainerCustody.observedFingerprint(state, containerId, slots), physical.provenance());
    }

    record Observed(String fingerprint, String provenance) { }
}
