package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Consumer-declared finite cargo permission. Stock owns only the reservation,
 * actual custody and handoff; it does not inspect prices or a consumer's jobs. */
public record ResourceCargoPermit(SubjectId delivery, CanonicalOwnerId source, CanonicalOwnerId destination,
        ResidentAuthorityState.Grant carrier, SubjectId sourceAccount, SubjectId cargoAccount,
        ClaimAllocation claim, ShipmentEndpoint pickup, Receipt receipt, Map<SubjectId, SubjectId> splitLots, Optional<SubjectId> attachedContainer) {
    public sealed interface Receipt permits Stored, Carried { }
    public record Stored(ShipmentEndpoint endpoint) implements Receipt { public Stored { Objects.requireNonNull(endpoint); } }
    public record Carried(SubjectId actor, ActorItemSlot.Pocket pocket) implements Receipt {
        public Carried { Objects.requireNonNull(actor); Objects.requireNonNull(pocket); }
    }
    public ResourceCargoPermit(SubjectId delivery, CanonicalOwnerId source, CanonicalOwnerId destination,
            ResidentAuthorityState.Grant carrier, SubjectId sourceAccount, SubjectId cargoAccount, ClaimAllocation claim,
            ShipmentEndpoint pickup, ShipmentEndpoint receiving, Map<SubjectId, SubjectId> splitLots, Optional<SubjectId> attachedContainer) {
        this(delivery, source, destination, carrier, sourceAccount, cargoAccount, claim, pickup, new Stored(receiving), splitLots, attachedContainer);
    }
    public ResourceCargoPermit(SubjectId delivery, CanonicalOwnerId source, CanonicalOwnerId destination,
            ResidentAuthorityState.Grant carrier, SubjectId sourceAccount, SubjectId cargoAccount, ClaimAllocation claim,
            ShipmentEndpoint pickup, ShipmentEndpoint receiving, Map<SubjectId, SubjectId> splitLots) {
        this(delivery, source, destination, carrier, sourceAccount, cargoAccount, claim, pickup, receiving, splitLots, Optional.empty());
    }
    public ResourceCargoPermit {
        Objects.requireNonNull(delivery); Objects.requireNonNull(source); Objects.requireNonNull(destination); Objects.requireNonNull(carrier);
        Objects.requireNonNull(sourceAccount); Objects.requireNonNull(cargoAccount); Objects.requireNonNull(claim);
        Objects.requireNonNull(pickup); Objects.requireNonNull(receipt); splitLots = Map.copyOf(splitLots);
        Objects.requireNonNull(attachedContainer);
        boolean trade = carrier.controller().kind() == CanonicalOwnerId.Kind.TRADE && carrier.controller().subject().equals(destination.subject())
                && carrier.execution().activityKind() == ActorActivityKind.TRADE_TRANSPORT && attachedContainer.isEmpty();
        boolean group = carrier.controller().kind() == CanonicalOwnerId.Kind.TRANSPORT && carrier.execution().activityKind() == ActorActivityKind.GROUP_MEMBER
                && (carrier.controller().subject().equals(source.subject()) || carrier.controller().subject().equals(destination.subject()));
        if (source.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || destination.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY
                || !source.world().equals(destination.world()) || source.equals(destination) || !carrier.controller().world().equals(source.world())
                || !trade && !group
                || !claim.claimantId().equals(carrier.execution().activityOwnerId()) || !claim.economicOwnerId().equals(source.subject())
                || claim.purpose() != ClaimPurpose.GOODS_TRADE || claim.quantity() > 64 || claim.lotQuantities().isEmpty()
                || !(pickup.custody() instanceof ResourceCustody.Container) || !pickup.settlementId().equals(source.subject())
                || receipt instanceof Stored stored && (!(stored.endpoint().custody() instanceof ResourceCustody.Container) || !stored.endpoint().settlementId().equals(destination.subject()))
                || receipt instanceof Carried carried && (!group || !carrier.controller().subject().equals(destination.subject()) || attachedContainer.isPresent()
                    || !carried.actor().equals(carrier.execution().actorId()))
                || !splitLots.keySet().equals(claim.lotQuantities().keySet()) || splitLots.values().stream().distinct().count() != splitLots.size())
            throw new IllegalArgumentException("cargo permission lost its exact source, recipient, consumer or carrier");
    }
    /** Only storage-delivery consumers may ask for a fixed receiving endpoint. */
    public ShipmentEndpoint receiving() {
        if (receipt instanceof Stored stored) return stored.endpoint();
        throw new IllegalStateException("carried receipt has no warehouse endpoint");
    }
    public SubjectId actor() { return carrier.execution().actorId(); }
    public ResourceCustody carriedCustody() { return attachedContainer.<ResourceCustody>map(ResourceCustody.Container::new).orElseGet(() -> new ResourceCustody.Actor(actor())); }
    public ResourceCargoPermit withCarrier(ResidentAuthorityState.Grant next) {
        if (!next.controller().equals(carrier.controller()) || !next.execution().actorId().equals(actor())
                || !next.execution().activityOwnerId().equals(carrier.execution().activityOwnerId()) || next.execution().activityKind() != carrier.execution().activityKind())
            throw new IllegalArgumentException("resumed cargo changed its consumer, actor or activity identity");
        return new ResourceCargoPermit(delivery, source, destination, next, sourceAccount, cargoAccount, claim, pickup, receipt, splitLots, attachedContainer);
    }
    public ResourceCargoPermit withReceiving(ShipmentEndpoint next) {
        if (!(receipt instanceof Stored)) throw new IllegalArgumentException("carried receipt cannot retarget a warehouse");
        return new ResourceCargoPermit(delivery, source, destination, carrier, sourceAccount, cargoAccount, claim, pickup, next, splitLots, attachedContainer);
    }
    public ResourceTitleTransfer title(FungibleResourceLedger ledger) {
        var required = new HashMap<SubjectId, SubjectId>();
        claim.lotQuantities().forEach((id, count) -> {
            var lot = ledger.lots().get(id);
            if (lot == null) throw new IllegalArgumentException("cargo source lot disappeared");
            if (lot.quantity() != count) required.put(id, splitLots.get(id));
        });
        return new ResourceTitleTransfer(cargoAccount, claim.id(), source.subject(), destination.subject(), claim.lotQuantities(), required);
    }
}
