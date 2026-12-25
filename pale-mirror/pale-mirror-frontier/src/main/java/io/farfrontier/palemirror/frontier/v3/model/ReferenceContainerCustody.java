package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaCustodyPayloads.ReferenceMutationClosed;

/**
 * Pure custody contract shared by fixed stores, declared stations and mobile storage.
 *
 * <p>The original F0.2B depot/store families and explicitly declared production stations share
 * this physical boundary. A surface status is presentation history; only a live lease against
 * the current replica grants physical custody.
 */
public final class ReferenceContainerCustody {
    private record SlotImageQuery(SubjectId container, java.util.Set<Integer> reserved) {
        private SlotImageQuery { reserved = java.util.Set.copyOf(reserved); }
    }
    private static final ImmutableInputView<BoundedValueMemo<SlotImageQuery, Map<Integer, ProjectedFungibleSlot>>> SLOT_IMAGES
            = new ImmutableInputView<>();

    public static final SubjectId PROVIDER_ID = new SubjectId("provider:reference-container-adapter");

    private ReferenceContainerCustody() { }

    /** Confirmed body loss may release an attachment only after every resource owner has
     * disposed its contents. It is not a saved-body departure or a new empty projection. */
    public static boolean retiredEmptyAttachment(FrontierWorldState state, SubjectId containerId) {
        var surface = state.inventory().surfaces().get(containerId);
        if (surface == null || !(surface.location() instanceof ContainerLocation.Mobile mobile)
                || state.actorLocations().get(mobile.actorId()).condition().status() != ActorLifeStatus.DEAD) return false;
        var tombstone = state.fencedRecovery().tombstones().get(
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.recoveryBindingId(mobile.actorId()));
        if (tombstone == null) return false;
        ActorBodyAuthority.requireRetiredDeath(state, new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(mobile.actorId(), tombstone.retiredEpoch()));
        return state.inventory().fungibleResources().accounts().values().stream()
                .filter(account -> account.custody().equals(new ResourceCustody.Container(containerId)))
                .allMatch(account -> account.lotQuantities().isEmpty() && account.claimQuantities().isEmpty())
                && boundFungibleSlots(state, containerId).isEmpty()
                && state.inventory().items().values().stream().noneMatch(item -> item.custody() instanceof InventoryCustody.ContainerSlot slot
                    && slot.containerId().equals(containerId));
    }

    public static boolean isReferenceContainer(FrontierWorldState state, SubjectId containerId) {
        Objects.requireNonNull(state, "world state"); Objects.requireNonNull(containerId, "container id");
        ContainerRecord container = state.inventory().containers().get(containerId);
        return container != null && container.purpose().referenceScope();
    }

    public static String semanticKind(FrontierWorldState state, SubjectId containerId) {
        if (!isReferenceContainer(state, containerId)) throw new IllegalArgumentException("container is not an F0.2B reference scope");
        ContainerRecord container = state.inventory().containers().get(containerId);
        return container.purpose().referenceKind();
    }

    /** The authority scope is the exact container, never its settlement or carrying body. */
    public static SubjectId scopeId(SubjectId containerId) {
        return new SubjectId("custody:" + Objects.requireNonNull(containerId, "container id").value().replace(':', '-'));
    }

    public static String provenance(SubjectId containerId) {
        return "pale-mirror:reference-container:" + Objects.requireNonNull(containerId, "container id").value();
    }

    public static boolean hasLiveCustody(FrontierWorldState state, SubjectId containerId) {
        if (!isReferenceContainer(state, containerId)) return false;
        PhysicalCustodyLease lease = state.replicaCustody().custodyByScope().get(scopeId(containerId));
        return lease != null && lease.live() && lease.objectId().equals(containerId)
                && lease.providerId().equals(PROVIDER_ID);
    }

    /** Only acquired custody admits new work. CHECKPOINTED retains the old
     * physical fence while its owner drains/renews it; it cannot grant another write. */
    public static boolean hasOperationalCustody(FrontierWorldState state, SubjectId containerId) {
        if (!hasLiveCustody(state, containerId)) return false;
        PhysicalCustodyLeaseStatus status = state.replicaCustody().custodyByScope().get(scopeId(containerId)).status();
        return status == PhysicalCustodyLeaseStatus.ACQUIRED;
    }

    public static boolean hasConflict(FrontierWorldState state, SubjectId containerId) {
        if (!isReferenceContainer(state, containerId)) return false;
        PhysicalReplicaRecord replica = state.replicaCustody().replicas().get(containerId);
        return replica != null && replica.state() == PhysicalReplicaState.CONFLICT;
    }

    /**
     * A retained changed/foreign/missing observation is local evidence that this exact
     * container's canonical stock and capacity are unavailable.  It is deliberately not a
     * world, settlement, or hive-wide pause: an unobserved or safely released replica remains
     * eligible for ordinary COLD work.
     */
    public static boolean blocksCanonicalUse(FrontierWorldState state, SubjectId containerId) {
        if (!isReferenceContainer(state, containerId)) return false;
        var surface = state.inventory().surfaces().get(containerId);
        if (surface.location() instanceof ContainerLocation.Mobile mobile
                && state.actorLocations().get(mobile.actorId()).condition().status() != ActorLifeStatus.ALIVE)
            return true; // Cargo disposition, not a free replacement animal, must close this owner.
        return blocksResourceBoundary(state, containerId);
    }
    /** A retired observation may settle an already prepared effect, never start
     * work or project the dead body's inventory. Other conflict fences remain. */
    public static boolean blocksRetiredAttachmentObservation(FrontierWorldState state, SubjectId containerId,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId body) {
        ActorBodyAuthority.requireRetiredDeath(state, body);
        var surface = state.inventory().surfaces().get(containerId);
        if (!isReferenceContainer(state, containerId) || surface == null
                || !surface.location().equals(new ContainerLocation.Mobile(body.actorId())))
            throw new IllegalArgumentException("retired observation names a foreign attached container");
        return blocksResourceBoundary(state, containerId);
    }
    private static boolean blocksResourceBoundary(FrontierWorldState state, SubjectId containerId) {
        var surface = state.inventory().surfaces().get(containerId);
        if (surface.status() == ContainerSurfaceStatus.CONFLICT || surface.status() == ContainerSurfaceStatus.ADOPTING
                || surface.status() == ContainerSurfaceStatus.RETIRED) return true;
        PhysicalCustodyLease lease = state.replicaCustody().custodyByScope().get(scopeId(containerId));
        return hasConflict(state, containerId) || lease != null && lease.objectId().equals(containerId)
                && lease.providerId().equals(PROVIDER_ID) && lease.status() == PhysicalCustodyLeaseStatus.UNRESOLVED;
    }

    /** A body's attached storage declares its own non-replayable projection fence. */
    public static Optional<SubjectId> pendingOwnerForActor(FrontierWorldState state, SubjectId actorId) {
        // The closed producer registry supplies the exact attachment relation in O(1).
        // Body lifecycle must not discover it by scanning every store on every callback.
        var attachment = state.transportFleet().assets().get(actorId);
        if (attachment == null) return Optional.empty();
        var lease = state.replicaCustody().custodyByScope().get(scopeId(attachment.containerId()));
        return lease != null && (lease.status() == PhysicalCustodyLeaseStatus.PREPARING
                || lease.status() == PhysicalCustodyLeaseStatus.UNRESOLVED)
                ? Optional.of(lease.objectId()) : Optional.empty();
    }

    /** Releases a checkpointed scope together with its unstarted exact production actuators. */
    public static FrontierWorldState release(FrontierWorldState state, PhysicalReplicaCustodyPayloads.CustodyReleased transition) {
        var lease = state.replicaCustody().custodyByScope().get(transition.scopeId());
        if (lease != null) requireUnchangedRelease(state, lease.objectId());
        var custody = state.replicaCustody().release(transition.scopeId(), transition.expectedEpoch(),
                transition.expectedCanonicalRevision(), transition.expectedReplicaRevision());
        if (lease == null) throw new IllegalArgumentException("container release has no current custody");
        if (!boundFungibleSlots(state, lease.objectId()).isEmpty()) {
            throw new IllegalArgumentException("container release must first close its bound resource layout");
        }
        var released = ProductionTransformationStateSupport.releasePreparedForContainer(state, lease.objectId());
        return released.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(custody));
    }

    /** An ordinary release cannot stand in for a confirmed physical mutation. */
    public static void requireUnchangedRelease(FrontierWorldState state, SubjectId containerId) {
        var replica = state.replicaCustody().replicas().get(containerId);
        if (replica == null || !replica.fingerprint().equals(canonicalFingerprint(state, containerId))) {
            throw new IllegalArgumentException("container release requires confirmation of its changed physical image: " + containerId);
        }
    }

    /**
     * Reduces one complete reference transition after an already-confirmed physical mutation.
     * The retained pre-mutation observation fences checkpoint/release; the successor fingerprint
     * is checked against canonical inventory. Shared resource layout and unstarted production
     * actuators are closed in the same transaction before the EXPECTED boundary is published.
     */
    public static FrontierWorldState closeConfirmedMutation(FrontierWorldState state, ReferenceMutationClosed transition) {
        Objects.requireNonNull(state, "reference mutation state"); Objects.requireNonNull(transition, "reference mutation transition");
        SubjectId containerId = transition.objectId();
        if (!isReferenceContainer(state, containerId) || !scopeId(containerId).equals(transition.scopeId())
                || !provenance(containerId).equals(transition.provenance())
                || !canonicalFingerprint(state, containerId).equals(transition.fingerprint())) {
            throw new IllegalArgumentException("reference mutation transition does not match its exact canonical successor");
        }
        PhysicalCustodyLease lease = state.replicaCustody().custodyByScope().get(transition.scopeId());
        if (lease == null || !lease.live() || !lease.objectId().equals(containerId) || !lease.providerId().equals(PROVIDER_ID)
                || lease.authorityEpoch() != transition.expectedEpoch()) {
            throw new IllegalArgumentException("reference mutation transition has no exact live custody");
        }
        List<PhysicalStackBinding> bindings = boundFungibleSlots(state, containerId);
        var accountIds = boundFungibleAccountIds(state, containerId);
        if (!accountIds.equals(transition.releasedFungibleAccountIds())
                || bindings.stream().anyMatch(binding -> binding.authorityEpoch() != lease.authorityEpoch())) {
            throw new IllegalArgumentException("reference mutation fungible disposition does not match custody epoch");
        }
        PhysicalReplicaCustodyState custody = state.replicaCustody();
        if (lease.status() == PhysicalCustodyLeaseStatus.ACQUIRED) {
            custody = custody.checkpoint(transition.scopeId(), transition.expectedEpoch(), transition.expectedCanonicalRevision(), transition.expectedReplicaRevision());
        } else if (lease.status() != PhysicalCustodyLeaseStatus.CHECKPOINTED) {
            throw new IllegalArgumentException("reference mutation custody cannot close from its current lifecycle state");
        }
        PhysicalReplicaCustodyState closed = custody
                .release(transition.scopeId(), transition.expectedEpoch(), transition.expectedCanonicalRevision(), transition.expectedReplicaRevision())
                .emit(containerId, transition.expectedCanonicalRevision(), transition.expectedReplicaRevision(), transition.emittedCanonicalRevision(),
                        transition.fingerprint(), transition.provenance());
        FrontierWorldState released = state;
        for (var id : accountIds.stream().sorted().toList()) released = ProductionResourceCustody.release(released, id, transition.expectedEpoch());
        released = ProductionTransformationStateSupport.releasePreparedForContainer(released, containerId);
        return released.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(closed));
    }

    /** Complete physical observation preserves the HOT layout and owner. No rediscovery or reprojection. */
    public static FrontierWorldState observeMutation(FrontierWorldState state, ReferenceMutationObserved observed) {
        var id = observed.containerId();
        var lease = state.replicaCustody().custodyByScope().get(scopeId(id));
        if (!isReferenceContainer(state, id) || lease == null || !lease.providerId().equals(PROVIDER_ID)
                || !lease.objectId().equals(id) || !canonicalFingerprint(state, id).equals(observed.fingerprint())
                || boundFungibleSlots(state, id).stream().anyMatch(b -> b.authorityEpoch() != observed.authorityEpoch()))
            throw new IllegalArgumentException("observed mutation differs from its owned canonical successor");
        var custody = state.replicaCustody().observeMutation(scopeId(id), observed.authorityEpoch(),
                observed.expectedCanonicalRevision(), observed.expectedReplicaRevision(), observed.successorRevision(),
                observed.fingerprint(), provenance(id));
        return state.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(custody));
    }

    /** Family-owned construction of the complete legal successor disposition. */
    public static ReferenceMutationClosed confirmedMutationTransition(FrontierWorldState state, SubjectId containerId,
                                                                       long emittedCanonicalRevision) {
        Objects.requireNonNull(state, "reference mutation state"); Objects.requireNonNull(containerId, "reference mutation container");
        PhysicalCustodyLease lease = state.replicaCustody().custodyByScope().get(scopeId(containerId));
        if (lease == null) throw new IllegalArgumentException("reference mutation has no current custody");
        List<PhysicalStackBinding> bindings = boundFungibleSlots(state, containerId);
        if (bindings.stream().anyMatch(binding -> binding.authorityEpoch() != lease.authorityEpoch())) {
            throw new IllegalArgumentException("reference mutation has an epoch-mismatched fungible layout");
        }
        return new ReferenceMutationClosed(containerId, lease.scopeId(), lease.authorityEpoch(), lease.expectedCanonicalRevision(),
                lease.expectedReplicaRevision(), emittedCanonicalRevision, canonicalFingerprint(state, containerId), provenance(containerId), boundFungibleAccountIds(state, containerId));
    }

    static List<PhysicalStackBinding> boundFungibleSlots(FrontierWorldState state, SubjectId containerId) {
        return state.inventory().fungibleResources().bindings().values().stream()
                .filter(binding -> state.inventory().fungibleResources().accounts().get(binding.accountId()).custody() instanceof ResourceCustody.Container custody
                        && custody.containerId().equals(containerId)).toList();
    }

    /** Complete resource layout of one declared physical container, across every compartment. */
    public static java.util.Set<SubjectId> boundFungibleAccountIds(FrontierWorldState state, SubjectId containerId) {
        return boundFungibleSlots(state, containerId).stream().map(PhysicalStackBinding::accountId)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** Canonical stock image; depot/store fungibles are independent of Vanilla slot placement. */
    public static String canonicalFingerprint(FrontierWorldState state, SubjectId containerId) {
        ContainerRecord container = state.inventory().containers().get(Objects.requireNonNull(containerId, "container id"));
        if (container == null) throw new IllegalArgumentException("unknown reference container");
        java.util.ArrayList<MaterialContainerImage.Slot> image = new java.util.ArrayList<>(container.slotCount());
        Map<Integer, ProjectedFungibleSlot> projected = expectedFungibleSlots(state, containerId);
        for (int slot = 0; slot < container.slotCount(); slot++) {
            if(container.independentSlots().containsKey(slot)){image.add(MaterialContainerImage.Slot.empty(slot));continue;}
            ExactItemStack item = state.inventory().itemAt(containerId, slot).orElse(null);
            if (item != null) image.add(MaterialContainerImage.Slot.exact(slot, item.id().value(), item.itemKind(), item.count()));
            else {
                ProjectedFungibleSlot fungible = projected.get(slot);
                image.add(fungible == null ? MaterialContainerImage.Slot.empty(slot)
                        : MaterialContainerImage.Slot.fungible(slot, fungible.itemKind(), fungible.quantity()));
            }
        }
        return MaterialContainerImage.fingerprint(semanticKind(state, containerId), containerId.value(), state.inventory().containers().get(containerId).compartmentLayout(), image);
    }

    /** Same semantic grammar as {@link #canonicalFingerprint}; the adapter supplies observed stock. */
    public static String observedFingerprint(FrontierWorldState state, SubjectId containerId, java.util.List<ObservedSlot> slots) {
        ContainerRecord container = state.inventory().containers().get(Objects.requireNonNull(containerId, "container id"));
        if (container == null || slots.size() != container.slotCount()) throw new IllegalArgumentException("observed reference slots are incomplete");
        java.util.ArrayList<MaterialContainerImage.Slot> image = new java.util.ArrayList<>(slots.size());
        for (int slot = 0; slot < container.slotCount(); slot++) {
            ObservedSlot observed = slots.get(slot);
            if (observed.slot() != slot) throw new IllegalArgumentException("observed reference slots are unordered");
            if(container.independentSlots().containsKey(slot)){image.add(MaterialContainerImage.Slot.empty(slot));continue;}
            if (observed.empty()) image.add(MaterialContainerImage.Slot.empty(slot));
            else if (observed.fungible()) image.add(MaterialContainerImage.Slot.fungible(slot, observed.itemKind(), observed.count()));
            else image.add(MaterialContainerImage.Slot.exact(slot, observed.itemId(), observed.itemKind(), observed.count()));
        }
        return MaterialContainerImage.fingerprint(semanticKind(state, containerId), containerId.value(), state.inventory().containers().get(containerId).compartmentLayout(), image);
    }

    /** Production stations declare fixed recipe ports; reference depot/store stock is bulk. */
    public static MaterialContainerImage.Layout layout(FrontierWorldState state, SubjectId containerId) {
        if (!isReferenceContainer(state, containerId)) throw new IllegalArgumentException("unknown reference material container");
        ContainerRecord container = state.inventory().containers().get(containerId);
        return container.productionStation().isPresent()
                ? MaterialContainerImage.Layout.FIXED_PORTS : MaterialContainerImage.Layout.BULK;
    }

    /**
     * The one fungible-slot grammar shared by initial COLD materialization and the reference
     * firewall.  Before a HOT observation binds a physical stack, the deterministic projected
     * slot is already canonical; once binding exists, only that exact transient address counts.
     */
    public static Optional<ProjectedFungibleSlot> expectedFungibleSlot(FrontierWorldState state, SubjectId containerId, int slot) {
        ContainerRecord container = state.inventory().containers().get(Objects.requireNonNull(containerId, "container id"));
        if (container == null || slot < 0 || slot >= container.slotCount())
            throw new IllegalArgumentException("fungible reference slot is invalid");
        return Optional.ofNullable(expectedFungibleSlots(state, containerId).get(slot));
    }

    /** One immutable image per container observation, not one full layout compilation per slot. */
    public static Map<Integer, ProjectedFungibleSlot> expectedFungibleSlots(FrontierWorldState state, SubjectId containerId) {
        return expectedFungibleSlots(state.inventory(), state.bootstrap().ruleset().production(),
                Objects.requireNonNull(containerId), state.reservedContainerSlots(containerId));
    }

    private static Map<Integer, ProjectedFungibleSlot> expectedFungibleSlots(ExactInventory inventory, ProductionCatalog catalog, SubjectId containerId,
                                                                              java.util.Set<Integer> reservedSlots) {
        var images = SLOT_IMAGES.get(List.of(inventory, catalog), () -> new BoundedValueMemo<>(128));
        return images.get(new SlotImageQuery(containerId, reservedSlots),
                () -> compileFungibleSlots(inventory, catalog, containerId, reservedSlots));
    }

    private static Map<Integer, ProjectedFungibleSlot> compileFungibleSlots(ExactInventory inventory, ProductionCatalog catalog,
            SubjectId containerId, java.util.Set<Integer> reservedSlots) {
        ContainerRecord container = inventory.containers().get(containerId);
        if (container == null) throw new IllegalArgumentException("reference container is not declared");
        Map<Integer, ProjectedFungibleSlot> slots = new LinkedHashMap<>();
        List<PhysicalStackBinding> bindings = inventory.fungibleResources().bindings().values().stream()
                .filter(candidate -> candidate.address() instanceof PhysicalStackAddress.ContainerSlot address
                        && address.slot().containerId().equals(containerId)).toList();
        var bound = bindings.stream().collect(java.util.stream.Collectors.groupingBy(PhysicalStackBinding::accountId));
        var unavailable = new java.util.HashSet<Integer>(container.independentSlots().keySet());
        for (int slot = 0; slot < container.slotCount(); slot++)
            if (inventory.itemAt(containerId, slot).isPresent()) unavailable.add(slot);
        for (var account : FungibleResourceReadIndex.containerAccounts(inventory.fungibleResources(), containerId)) {
            if (bound.containsKey(account.id())) {
                for (var binding : bound.get(account.id())) {
                    var address = (PhysicalStackAddress.ContainerSlot) binding.address();
                    if(container.independentSlots().containsKey(address.slot().slot()))throw new IllegalArgumentException("fungible binding overlaps delegated capacity");
                    slots.put(address.slot().slot(), new ProjectedFungibleSlot(binding.itemKind(), binding.quantity()));
                }
                continue;
            }
            var holder = (ResourceCustody.Container) account.custody();
            var allowed = container.compartmentLayout().slots(holder.section());
            var excluded = new java.util.HashSet<>(unavailable);
            for (int slot = 0; slot < container.slotCount(); slot++) if (!allowed.contains(slot)) excluded.add(slot);
            Map<String, Integer> quantities = new LinkedHashMap<>();
            account.lotQuantities().forEach((id, quantity) -> quantities.merge(
                    inventory.fungibleResources().lots().get(id).itemKind(), quantity, Math::addExact));
            container.fungibleLayout().project(quantities, container.slotCount(), excluded, reservedSlots)
                    .forEach((slot, stack) -> slots.put(slot, new ProjectedFungibleSlot(stack.itemKind(), stack.quantity())));
        }
        return Map.copyOf(slots);
    }

    public record ProjectedFungibleSlot(String itemKind, int quantity) {
        public ProjectedFungibleSlot {
            if (itemKind == null || itemKind.isBlank() || quantity < 1 || quantity > 64) throw new IllegalArgumentException("projected fungible slot is invalid");
        }
    }

    public record ObservedSlot(int slot, String itemId, String itemKind, int count, boolean fungible) {
        public ObservedSlot {
            if (slot < 0 || count < 0) throw new IllegalArgumentException("observed slot is invalid");
            itemId = Objects.requireNonNull(itemId, "observed item id"); itemKind = Objects.requireNonNull(itemKind, "observed item kind");
            if ((count == 0) != (itemId.isEmpty() && itemKind.isEmpty() && !fungible)
                    || (count > 0 && (itemKind.isBlank() || (!fungible && itemId.isBlank()) || (fungible && !itemId.isEmpty())))) {
                throw new IllegalArgumentException("observed slot identity is invalid");
            }
        }
        public ObservedSlot(int slot, String itemId, String itemKind, int count) { this(slot, itemId, itemKind, count, false); }
        public static ObservedSlot empty(int slot) { return new ObservedSlot(slot, "", "", 0, false); }
        public static ObservedSlot fungible(int slot, String itemKind, int count) { return new ObservedSlot(slot, "", itemKind, count, true); }
        public boolean empty() { return count == 0; }
    }

}
