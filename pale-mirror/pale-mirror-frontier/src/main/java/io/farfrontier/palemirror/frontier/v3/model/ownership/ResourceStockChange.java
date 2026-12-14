package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.*;

/** Addressed stock access and witnessed effects. The ledger remains the only quantity/lineage authority. */
public sealed interface ResourceStockChange permits ResourceStockChange.Borrow, ResourceStockChange.Release,
        ResourceStockChange.Prepared, ResourceStockChange.Unattempted, ResourceStockChange.Observed, ResourceStockChange.Closed, ResourceStockChange.LayoutObserved,
        ResourceStockOperatorWithdrawal, ResourceStockNativeChange, ResourceStockSourceChange, ResourceStockColdChange, StationStockCold, ResourceExtractionAccrued, ResourceCargoChange, ResourceAllocationChanged {
    CanonicalOwnerId target();
    OwnerOperationId operation();

    record LayoutObserved(CanonicalOwnerId target,OwnerOperationId operation,ResourceStockLayout layout) implements ResourceStockChange {
        public LayoutObserved {
            addressed(target,operation);Objects.requireNonNull(layout);
            if(!operation.producer().equals(target) || operation.kind()!=OwnerOperationId.Kind.RESOURCE_LAYOUT_OBSERVED || !layout.source().world().equals(target.world())
                    || layout.source() instanceof ResourceStockLayout.Container container && !container.stock().equals(target))
                throw new IllegalArgumentException("resource owner observation lost its declared current source");
        }
    }

    /** A role owner authorizes this exact client/execution; it does not reserve any physical stock yet. */
    record Borrow(CanonicalOwnerId target, OwnerOperationId operation, CanonicalOwnerId client,
            ResidentAuthorityState.Grant activity, java.util.Optional<EconomicResourceUse> economicUse,
            java.util.Optional<ResourceConsumptionCommitment.Slice> consumption, Optional<DeliveryObligation> obligation) implements ResourceStockChange {
        public Borrow(CanonicalOwnerId target, OwnerOperationId operation, CanonicalOwnerId client, ResidentAuthorityState.Grant activity,
                Optional<EconomicResourceUse> economicUse, Optional<ResourceConsumptionCommitment.Slice> consumption) {
            this(target, operation, client, activity, economicUse, consumption, Optional.empty());
        }
        public Borrow forObligation(Optional<DeliveryObligation> value) {
            if (obligation.isPresent() && !obligation.equals(value)) throw new IllegalArgumentException("cannot relabel retained stock access");
            return new Borrow(target, operation, client, activity, economicUse, consumption, value);
        }
        public Borrow(CanonicalOwnerId target, OwnerOperationId operation, CanonicalOwnerId client,
                ResidentAuthorityState.Grant activity, java.util.Optional<EconomicResourceUse> economicUse) {
            this(target, operation, client, activity, economicUse, java.util.Optional.empty());
        }
        public Borrow(CanonicalOwnerId target, OwnerOperationId operation, CanonicalOwnerId client, ResidentAuthorityState.Grant activity) {
            this(target, operation, client, activity, java.util.Optional.empty());
        }
        public Borrow {
            Objects.requireNonNull(obligation);
            if (obligation.filter(value -> !value.consumer().owner().world().equals(target.world())).isPresent())
                throw new IllegalArgumentException("foreign consuming intent");
            economicUse = Objects.requireNonNull(economicUse); consumption = Objects.requireNonNull(consumption);
            if (consumption.filter(value -> !value.use().consumer().equals(client)
                    || !value.use().id().equals(activity.execution().activityOwnerId())).isPresent())
                throw new IllegalArgumentException("consumer loan names another admitted activity");
            if (economicUse.filter(use -> !use.producer().world().equals(target.world())).isPresent())
                throw new IllegalArgumentException("economic use belongs to another world");
            addressed(target, operation); Objects.requireNonNull(client); Objects.requireNonNull(activity);
            if (operation.kind() != OwnerOperationId.Kind.RESOURCE_BORROW || !operation.producer().equals(activity.controller())
                    || !operation.producer().subject().equals(target.subject()) && operation.producer().kind() != CanonicalOwnerId.Kind.TRADE
                        && operation.producer().kind() != CanonicalOwnerId.Kind.TRANSPORT || !target.world().equals(client.world())
                    || !target.world().equals(activity.request().target().world())
                    || client.kind() != CanonicalOwnerId.Kind.COMBAT && client.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                        && client.kind() != CanonicalOwnerId.Kind.CULTIVATION && client.kind() != CanonicalOwnerId.Kind.FORESTRY && client.kind() != CanonicalOwnerId.Kind.EXTRACTION && client.kind() !=
                                CanonicalOwnerId.Kind.CLINICAL && client.kind() != CanonicalOwnerId.Kind.LOGISTICS && client.kind() != CanonicalOwnerId.Kind.TRADE && client.kind() != CanonicalOwnerId.Kind.TRANSPORT)
                throw new IllegalArgumentException("resource access lost its declared role controller, client or admitted execution");
            if(client.kind()==CanonicalOwnerId.Kind.COMBAT && (!client.subject().equals(activity.execution().activityOwnerId())
                        || activity.controller().kind()!=CanonicalOwnerId.Kind.SETTLEMENT_SECURITY
                        || activity.execution().activityKind()!=io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.GUARD)
                    || (client.kind()==CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY || client.kind()==CanonicalOwnerId.Kind.CULTIVATION || client.kind()==CanonicalOwnerId.Kind.FORESTRY
                        || client.kind()==CanonicalOwnerId.Kind.EXTRACTION || client.kind()==CanonicalOwnerId.Kind.CLINICAL || client.kind()==CanonicalOwnerId.Kind.LOGISTICS || client.kind()==CanonicalOwnerId.Kind.TRADE
                            || client.kind()==CanonicalOwnerId.Kind.TRANSPORT)
                                && !client.equals(activity.controller()))
                throw new IllegalArgumentException("resource client does not name its declared execution/controller");
        }
    }
    record Release(CanonicalOwnerId target, OwnerOperationId operation, Borrow access) implements ResourceStockChange {
        public Release {
            addressed(target, operation); Objects.requireNonNull(access);
            if (!target.equals(access.target()) || operation.kind() != OwnerOperationId.Kind.RESOURCE_RELEASE
                    || !operation.producer().equals(access.operation().producer()) || operation.sequence() <= access.operation().sequence())
                throw new IllegalArgumentException("resource release lost its exact earlier access");
        }
    }

    sealed interface Prepared extends ResourceStockChange permits Transfer, Consume, ResourceStockSourceTransfer {
        Borrow access();
        default SubjectId actorId() { return access().activity().execution().actorId(); }
        default CanonicalOwnerId physicalPublisher() {
            return this instanceof ResourceStockSourceTransfer
                    ? new CanonicalOwnerId(target().world(),CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION,target().subject())
                    : new CanonicalOwnerId(target().world(),CanonicalOwnerId.Kind.PHYSICAL_EXECUTION,actorId());
        }
        default Optional<ActorActuationId> hotActuation() {
            return switch(this) {
                case Transfer transfer -> Optional.of(transfer.actuation());
                case Consume consume -> Optional.of(consume.actuation());
                case ResourceStockSourceTransfer ignored -> Optional.empty();
            };
        }
        Set<SubjectId> accounts();
    }
    record Transfer(CanonicalOwnerId target, OwnerOperationId operation, Borrow access, ActorActuationId actuation,
            ActorResourceItemOrder order, ActorItemTransferStep step, Optional<ResourceStockMobileAccess> mobile) implements Prepared {
        public Transfer(CanonicalOwnerId target, OwnerOperationId operation, Borrow access, ActorActuationId actuation, ActorResourceItemOrder order, ActorItemTransferStep step) {
            this(target, operation, access, actuation, order, step, Optional.empty());
        }
        public Transfer {
            preparing(target, operation, access, actuation); Objects.requireNonNull(order); Objects.requireNonNull(step);
            if (operation.kind() != OwnerOperationId.Kind.RESOURCE_TRANSFER || !step.observation().actuation().equals(actuation)
                    || !operation.producer().equals(access.activity().controller())
                    || !order.actorId().equals(actuation.body().actorId()) || !order.ownerId().equals(actuation.execution().activityOwnerId())
                    || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible))
                throw new IllegalArgumentException("resource transfer lost its exact actor/order/preimage");
            ResourceStockTransferScope.require(access, order); Objects.requireNonNull(mobile);
            if (mobile.isPresent()) {
                if (!(order instanceof ActorContainerItemOrder container) || !container.containerEndpoint().containerId().equals(mobile.orElseThrow().source().custody().containerId()))
                    throw new IllegalArgumentException("mobile transfer uses another declared compartment");
                mobile.orElseThrow().require(access, container, step);
            }
        }
        @Override public Set<SubjectId> accounts() {
            var portion=(ActorContainerItemOrder.Portion.Fungible)order.portion();
            return Set.of(portion.sourceAccountId(),portion.destinationAccountId());
        }
    }
    /** One ordinary carried stack portion: food and ammunition share this conservation boundary. */
    record Consume(CanonicalOwnerId target, OwnerOperationId operation, Borrow access, ActorActuationId actuation,
            PhysicalStackBinding binding, Map<SubjectId,Integer> lots) implements Prepared {
        public Consume {
            preparing(target, operation, access, actuation); Objects.requireNonNull(binding); lots=Map.copyOf(lots);
            if (operation.kind() != OwnerOperationId.Kind.RESOURCE_CONSUME || lots.isEmpty() || binding.quantity()>64
                    || !operation.producer().equals(access.client())
                    || !binding.claimQuantities().isEmpty() || binding.authorityEpoch()!=actuation.body().physicalEpoch()
                    || !(binding.address() instanceof PhysicalStackAddress.ActorStack address) || !address.actorId().equals(actuation.body().actorId())
                    || !address.entityId().equals(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(target.world(),actuation.body().actorId()))
                    || lots.entrySet().stream().anyMatch(entry->entry.getValue()<1 || entry.getValue()>binding.lotQuantities().getOrDefault(entry.getKey(),0)))
                throw new IllegalArgumentException("resource consumption lost its current unclaimed carried portion");
        }
        @Override public Set<SubjectId> accounts() { return Set.of(binding.accountId()); }
        public List<FungiblePhysicalObservation.Stack> remaining() {
            int rest=binding.quantity()-lots.values().stream().mapToInt(Integer::intValue).sum();
            return rest==0?List.of():List.of(new FungiblePhysicalObservation.Stack(binding.address(),binding.itemKind(),rest));
        }
    }
    /** Positive absence of an attempted native operation, reported by its sole physical executor. */
    record Unattempted(Prepared request, CanonicalOwnerId publisher) implements ResourceStockChange {
        public Unattempted {
            Objects.requireNonNull(request); Objects.requireNonNull(publisher);
            if (!publisher.equals(request.physicalPublisher())) throw new IllegalArgumentException("unused interaction has another physical publisher");
        }
        @Override public CanonicalOwnerId target() { return request.target(); }
        @Override public OwnerOperationId operation() { return request.operation(); }
    }
    enum Outcome { APPLIED, UNUSED, AMBIGUOUS }
    record Observed(Prepared request, OwnerOperationId operation, Outcome outcome,
            List<FungiblePhysicalObservation.Stack> source, List<FungiblePhysicalObservation.Stack> destination,
            UUID nativeTicket, String nativeFingerprint) implements ResourceStockChange {
        public Observed {
            Objects.requireNonNull(request); Objects.requireNonNull(operation); Objects.requireNonNull(outcome);
            source=List.copyOf(source); destination=List.copyOf(destination);
            Objects.requireNonNull(nativeTicket); Objects.requireNonNull(nativeFingerprint);
            if (operation.kind()!=OwnerOperationId.Kind.RESOURCE_OUTCOME || !operation.producer().equals(request.physicalPublisher())
                    || !nativeFingerprint.matches("[a-f0-9]{64}") || source.size()>27 || destination.size()>27
                    || outcome!=Outcome.APPLIED && (!source.isEmpty() || !destination.isEmpty()))
                throw new IllegalArgumentException("resource outcome lost its exact native publisher, preimage or bounded postimages");
        }
        @Override public CanonicalOwnerId target() { return request.target(); }
    }
    record Closed(Observed observed, OwnerOperationId operation) implements ResourceStockChange {
        public Closed {
            Objects.requireNonNull(observed); Objects.requireNonNull(operation);
            if (observed.outcome()==Outcome.AMBIGUOUS || operation.kind()!=OwnerOperationId.Kind.RESOURCE_CLOSED
                    || !operation.producer().equals(observed.operation().producer()) || operation.sequence()!=observed.operation().sequence())
                throw new IllegalArgumentException("resource closure lacks its exact resolved physical receipt");
        }
        @Override public CanonicalOwnerId target() { return observed.target(); }
    }
    private static void addressed(CanonicalOwnerId target,OwnerOperationId operation) {
        Objects.requireNonNull(target); Objects.requireNonNull(operation);
        if (target.kind()!=CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !target.world().equals(operation.producer().world()))
            throw new IllegalArgumentException("resource command lacks its declared local stock owner");
    }
    private static void preparing(CanonicalOwnerId target,OwnerOperationId operation,Borrow access,ActorActuationId actuation) {
        addressed(target,operation); Objects.requireNonNull(access); Objects.requireNonNull(actuation);
        if (!target.equals(access.target()) || !actuation.execution().equals(access.activity().execution()))
            throw new IllegalArgumentException("resource preparation lost its exact admitted borrower/execution");
    }
}
