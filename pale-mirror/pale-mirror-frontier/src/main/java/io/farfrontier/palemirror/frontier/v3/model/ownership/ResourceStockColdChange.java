package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Atomic COLD stock consequences under the same short activity loan.
 * A positively vacant body is not a synthetic HOT incarnation or a native WAL result. */
public sealed interface ResourceStockColdChange extends ResourceStockChange permits ResourceStockColdChange.Transfer, ResourceStockColdChange.Consume {
    ResourceStockChange.Borrow access();
    Actor actor();
    Set<SubjectId> accounts();
    ActorItemSlot slot();
    record Actor(ActorBodyOwnerState state, ActorColdTravel.Vacancy vacancy) {
        public Actor {
            Objects.requireNonNull(state); Objects.requireNonNull(vacancy); vacancy.require(state.body());
            if (state.travel().isPresent()) throw new IllegalArgumentException("COLD resource interaction cannot occur in transit");
        }
        public SubjectId id() { return state.body().owner().subject(); }
    }
    record Transfer(CanonicalOwnerId target, OwnerOperationId operation, ResourceStockChange.Borrow access,
            Actor actor, ActorContainerItemOrder order, ResourceStockSource source, Optional<ColdContainerCapacity> capacity) implements ResourceStockColdChange {
        public Transfer(CanonicalOwnerId target, OwnerOperationId operation, ResourceStockChange.Borrow access, Actor actor, ActorContainerItemOrder order, ResourceStockSource source) {
            this(target, operation, access, actor, order, source, Optional.empty());
        }
        public Transfer {
            Objects.requireNonNull(capacity);
            if (capacity.isPresent() != (order.direction() == ActorContainerItemOrder.Direction.PLACE) || capacity.filter(value -> !value.source().equals(source)).isPresent())
                throw new IllegalArgumentException("COLD deposit requires its current complete container capacity");
            addressed(target, operation, access, actor, OwnerOperationId.Kind.RESOURCE_TRANSFER);
            Objects.requireNonNull(order); Objects.requireNonNull(source);
            ResourceStockTransferScope.require(access, order);
            if (!source.owner().equals(target) || !source.permitsCold() || !source.container().equals(order.containerEndpoint().containerId())
                    || !actor.state().body().location().supportingSurface().equals(order.station()))
                throw new IllegalArgumentException("COLD take lacks its vacant arrived body or detached declared source");
        }
        @Override public ActorItemSlot slot() { return order.actorSlot(); }
        @Override public Set<SubjectId> accounts() {
            var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
            return Set.of(portion.sourceAccountId(), portion.destinationAccountId());
        }
    }
    record Consume(CanonicalOwnerId target, OwnerOperationId operation, ResourceStockChange.Borrow access,
            Actor actor, CustodyAccount expected, Map<SubjectId, Integer> lots) implements ResourceStockColdChange {
        public Consume {
            addressed(target, operation, access, actor, OwnerOperationId.Kind.RESOURCE_CONSUME);
            Objects.requireNonNull(expected); lots = Map.copyOf(lots);
            if (!expected.custody().equals(new ResourceCustody.Actor(actor.id())) || expected.actorPresentation().isEmpty()
                    || !expected.claimQuantities().isEmpty() || lots.isEmpty()
                    || lots.values().stream().mapToLong(Integer::longValue).sum() > 64
                    || lots.entrySet().stream().anyMatch(entry -> entry.getValue() < 1 || entry.getValue() > expected.lotQuantities().getOrDefault(entry.getKey(), 0)))
                throw new IllegalArgumentException("COLD consumption lacks its exact unclaimed personal portion");
        }
        @Override public Set<SubjectId> accounts() { return Set.of(expected.id()); }
        @Override public ActorItemSlot slot() { return expected.actorPresentation().orElseThrow(); }
    }
    private static void addressed(CanonicalOwnerId target, OwnerOperationId operation, ResourceStockChange.Borrow access, Actor actor, OwnerOperationId.Kind kind) {
        Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(access); Objects.requireNonNull(actor);
        if (!target.equals(access.target()) || operation.kind() != kind || !operation.producer().equals(access.client())
                || !access.activity().execution().actorId().equals(actor.id()) || !target.world().equals(actor.state().body().owner().world()))
            throw new IllegalArgumentException("COLD stock consequence lost its exact borrower, actor or resource owner");
    }
    default FungibleResourceLedger apply(FungibleResourceLedger resources, ResourceStockSources sources) {
        var lots = switch (this) {
            case Transfer transfer -> ((ActorContainerItemOrder.Portion.Fungible) transfer.order().portion()).lotQuantities();
            case Consume consume -> consume.lots();
        };
        if (lots.keySet().stream().anyMatch(id -> resources.lots().get(id) == null || !resources.lots().get(id).economicOwnerId().equals(target().subject())))
            throw new IllegalArgumentException("COLD resource use has a foreign economic title");
        return switch (this) {
            case Transfer transfer -> {
                if (!transfer.source().equals(sources.containers().get(transfer.source().container())))
                    throw new IllegalArgumentException("COLD source changed before the stock consequence");
                var portion = (ActorContainerItemOrder.Portion.Fungible) transfer.order().portion();
                var released = releaseActor(resources, transfer.order().direction() == ActorContainerItemOrder.Direction.TAKE
                        ? portion.destinationAccountId() : portion.sourceAccountId(), transfer.actor());
                var next = released.transferActorOrderCold(transfer.order()); transfer.capacity().ifPresent(value -> value.requireFits(next)); yield next;
            }
            case Consume consume -> {
                if (!consume.expected().equals(resources.accounts().get(consume.expected().id())))
                    throw new IllegalArgumentException("COLD carried portion changed before consumption");
                var released = releaseActor(resources, consume.expected().id(), consume.actor());
                yield released.destroy(consume.expected().id(), consume.lots(), Map.of());
            }
        };
    }
    private static FungibleResourceLedger releaseActor(FungibleResourceLedger resources, SubjectId account, Actor actor) {
        var bindings = resources.bindingsAtAccount(account); if (bindings.isEmpty()) return resources;
        var vacancy = actor.vacancy();
        if (vacancy.kind() != ActorColdTravel.Vacancy.Kind.FENCED_SAVED || bindings.stream().anyMatch(binding ->
                binding.authorityEpoch() != vacancy.physicalEpoch() || !(binding.address() instanceof PhysicalStackAddress.ActorStack stack)
                    || !stack.actorId().equals(actor.id()) || !stack.entityId().equals(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(vacancy.owner().world(), actor.id()))))
            throw new IllegalArgumentException("COLD resource mutation cannot release a live or foreign body presentation");
        return resources.releaseBindings(account, vacancy.physicalEpoch());
    }
}
