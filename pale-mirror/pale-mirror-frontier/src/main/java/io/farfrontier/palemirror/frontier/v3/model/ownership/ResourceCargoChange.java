package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.FungibleCargoParcel;
import java.util.*;

/** Explicit halves of a cross-stock handoff. Roles have stable wire tags; they
 * are never discovered by matching an untyped owner or a parcel's payload. */
public sealed interface ResourceCargoChange extends ResourceStockChange permits ResourceCargoChange.Admit,
        ResourceCargoChange.Export, ResourceCargoChange.Import, ResourceCargoChange.Acknowledge, ResourceCargoChange.Complete, ResourceCargoChange.Cancel, ResourceCargoChange.Rebind,
        ResourceCargoChange.Retarget, ResourceCargoChange.Abandon, ResourceCargoChange.ReceiveCarried, ResourceCargoChange.Retire {
    enum Role {
        SOURCE(1), DESTINATION(2);
        private final int tag; Role(int tag) { this.tag = tag; } public int tag() { return tag; }
        public static Role require(int tag) { for (var value : values()) if (value.tag == tag) return value; throw new IllegalArgumentException("unknown cargo participant role"); }
    }
    ResourceCargoPermit permit();
    Role role();
    record Admit(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit, Role role, Set<ResourceCargoState.Key> retainedReceipts) implements ResourceCargoChange {
        public Admit(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit, Role role) { this(target, operation, permit, role, Set.of()); }
        public Admit {
            require(target, operation, permit, role, OwnerOperationId.Kind.CARGO_ADMIT); retainedReceipts = Set.copyOf(retainedReceipts);
            if (retainedReceipts.size() > ResourceCargoState.MAX_PARCELS || retainedReceipts.contains(ResourceCargoState.Key.of(permit))
                    || retainedReceipts.stream().anyMatch(key -> !key.consumer().equals(operation.producer())))
                throw new IllegalArgumentException("cargo receipt retention requires exact bounded references from the same consumer");
        }
    }
    record Export(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit) implements ResourceCargoChange {
        public Export { require(target, operation, permit, Role.SOURCE, OwnerOperationId.Kind.CARGO_EXPORT); }
        public Role role() { return Role.SOURCE; }
    }
    record Import(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit, FungibleCargoParcel parcel) implements ResourceCargoChange {
        public Import {
            require(target, operation, permit, Role.DESTINATION, OwnerOperationId.Kind.CARGO_IMPORT); Objects.requireNonNull(parcel);
            if (!parcel.delivery().equals(permit.delivery()) || !parcel.source().equals(permit.source().subject()) || !parcel.recipient().equals(permit.destination().subject())
                    || !parcel.account().id().equals(permit.cargoAccount()) || !parcel.account().custody().equals(permit.carriedCustody())
                    || !parcel.actor().equals(permit.actor()) || parcel.quantity() != permit.claim().quantity()
                    || !parcel.item().equals(permit.claim().itemKind())) throw new IllegalArgumentException("foreign cargo handoff envelope");
        }
        public Role role() { return Role.DESTINATION; }
    }
    record Acknowledge(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit) implements ResourceCargoChange {
        public Acknowledge { require(target, operation, permit, Role.SOURCE, OwnerOperationId.Kind.CARGO_ACKNOWLEDGE); }
        public Role role() { return Role.SOURCE; }
    }
    record Complete(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit) implements ResourceCargoChange {
        public Complete { require(target, operation, permit, Role.DESTINATION, OwnerOperationId.Kind.CARGO_COMPLETE); }
        public Role role() { return Role.DESTINATION; }
    }
    /** Releases imported goods at the exact declared personal compartment;
     * this is never a warehouse-delivery acknowledgement. */
    record ReceiveCarried(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit) implements ResourceCargoChange {
        public ReceiveCarried {
            require(target, operation, permit, Role.DESTINATION, OwnerOperationId.Kind.CARGO_RECEIVE_CARRIED);
            if (!(permit.receipt() instanceof ResourceCargoPermit.Carried)) throw new IllegalArgumentException("carried receipt requires its explicit personal recipient");
        }
        public Role role() { return Role.DESTINATION; }
    }
    /** Consumer acknowledgement of this one terminal receipt. Other deliveries
     * under the same mission retain their own receipts. */
    record Retire(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit, Role role) implements ResourceCargoChange {
        public Retire { require(target, operation, permit, role, OwnerOperationId.Kind.CARGO_RETIRE); }
    }
    record Cancel(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit, Role role) implements ResourceCargoChange {
        public Cancel { require(target, operation, permit, role, OwnerOperationId.Kind.CARGO_CANCEL); }
    }
    record Rebind(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit, Role role, long previousGeneration) implements ResourceCargoChange {
        public Rebind {
            require(target, operation, permit, role, OwnerOperationId.Kind.CARGO_REBIND);
            if (previousGeneration < 1 || permit.carrier().execution().generation() <= previousGeneration)
                throw new IllegalArgumentException("cargo resumption lacks its exact newer execution generation");
        }
    }
    record Retarget(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit, io.farfrontier.palemirror.frontier.v3.model.ShipmentEndpoint previous) implements ResourceCargoChange {
        public Retarget { require(target, operation, permit, Role.DESTINATION, OwnerOperationId.Kind.CARGO_RETARGET); Objects.requireNonNull(previous); }
        public Role role() { return Role.DESTINATION; }
    }
    /** Buyer-owned carrier loss releases the promise, never deletes the item. */
    record Abandon(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit, ResidentDeathNotice death) implements ResourceCargoChange {
        public Abandon {
            require(target, operation, permit, Role.DESTINATION, OwnerOperationId.Kind.CARGO_ABANDON); Objects.requireNonNull(death);
            if (!death.target().world().equals(target.world()) || !death.body().actorId().equals(permit.actor())) throw new IllegalArgumentException("cargo loss has another carrier death");
        }
        public Role role() { return Role.DESTINATION; }
    }
    private static void require(CanonicalOwnerId target, OwnerOperationId operation, ResourceCargoPermit permit, Role role, OwnerOperationId.Kind kind) {
        Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(permit); Objects.requireNonNull(role);
        if (!target.equals(role == Role.SOURCE ? permit.source() : permit.destination()) || !operation.producer().equals(permit.carrier().controller()) || operation.kind() != kind)
            throw new IllegalArgumentException("cargo command changed its declared participant, consumer or operation");
    }
}
