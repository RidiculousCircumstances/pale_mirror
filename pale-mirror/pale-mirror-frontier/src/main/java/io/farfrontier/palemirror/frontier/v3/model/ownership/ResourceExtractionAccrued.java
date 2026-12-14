package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import java.util.*;

/** A completed work producer presents output; this stock owner alone creates
 * the bounded carried lot. No field, mine or forestry job belongs here. */
public record ResourceExtractionAccrued(CanonicalOwnerId target, OwnerOperationId operation, ResourceStockChange.Borrow access,
        OwnedWorkEffect effect, BlockExtraction.Output output, ResourceLot part, SubjectId account, ActorItemSlot slot,
        Optional<FungiblePhysicalObservation.Stack> observed, Optional<SourceProductionRequest.Use> sourceUse) implements ResourceStockChange {
    public ResourceExtractionAccrued(CanonicalOwnerId target, OwnerOperationId operation, ResourceStockChange.Borrow access,
            OwnedWorkEffect effect, BlockExtraction.Output output, ResourceLot part, SubjectId account, ActorItemSlot slot,
            Optional<FungiblePhysicalObservation.Stack> observed) {
        this(target, operation, access, effect, output, part, account, slot, observed, Optional.empty());
    }
    public ResourceExtractionAccrued {
        Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(access); Objects.requireNonNull(effect);
        Objects.requireNonNull(output); Objects.requireNonNull(part); Objects.requireNonNull(account); Objects.requireNonNull(slot); Objects.requireNonNull(observed); Objects.requireNonNull(sourceUse);
        if (sourceUse.filter(use -> !use.producer().equals(operation.producer())).isPresent())
            throw new IllegalArgumentException("extraction selected source belongs to another producer");
        if (target.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !target.equals(access.target())
                || operation.kind() != OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED || !operation.producer().equals(access.client())
                || !effect.activity().equals(access.activity()) || !target.world().equals(effect.activity().controller().world())
                || !part.economicOwnerId().equals(target.subject()) || !part.itemKind().equals(output.itemKind()) || part.quantity() > 64
                || slot instanceof ActorItemSlot.AttachedStorage || observed.isPresent() != effect.hotActor().isPresent())
            throw new IllegalArgumentException("extraction consequence lost its admitted stock/worker/output or personal slot");
        observed.ifPresent(stack -> {
            var actuation = effect.hotActor().orElseThrow();
            if (!(stack.address() instanceof PhysicalStackAddress.ActorStack at) || !at.actorId().equals(effect.activity().execution().actorId())
                    || !at.entityId().equals(ActorBodyId.entityId(target.world(), at.actorId()))
                    || !(stack.address() instanceof PhysicalStackAddress.ActorHand hand ? slot.equals(new ActorItemSlot.Hand(hand.hand()))
                        : stack.address() instanceof PhysicalStackAddress.ActorPocket pocket && slot.equals(new ActorItemSlot.Pocket(pocket.slot())))
                    || !actuation.body().actorId().equals(at.actorId()) || !stack.itemKind().equals(output.itemKind()) || stack.quantity() != part.quantity())
                throw new IllegalArgumentException("extraction observation belongs to another body, slot or output");
        });
    }
    public boolean current(ResourceStockState state) {
        var requester = new ResourceStockState.Requester(operation.producer(), operation.kind());
        if (Optional.ofNullable(state.extractions().get(operation.producer())).filter(value -> value.effect().intent().equals(effect.intent())).isPresent()
                || !target.equals(state.owner()) || !access.equals(state.access().get(access.client()))
                || operation.sequence() <= state.operationSequences().getOrDefault(requester, 0L)
                || !state.nativeEffects().available(Set.of(account))
                || state.pending().values().stream().anyMatch(value -> value.request().accounts().contains(account)
                    || value.request().actorId().equals(effect.activity().execution().actorId()))
                || state.sources().containers().values().stream().flatMap(value -> value.coldLease().stream())
                    .anyMatch(value -> value.claim().actor().equals(effect.activity().execution().actorId()))) return false;
        if (effect.hotActor().isPresent()) return true;
        var cold = effect.coldResult().orElseThrow();
        try { ActorCarriedResources.releaseSavedBindings(state.resources(), account, cold.actor(), cold.vacancy()); return true; }
        catch (IllegalArgumentException liveOrForeign) { return false; }
    }
    public FungibleResourceLedger apply(FungibleResourceLedger ledger) {
        var actor = effect.activity().execution().actorId();
        return observed.isPresent() ? ledger.accrueObservedActorExtractionPart(output, part, account, actor,
                effect.hotActor().orElseThrow().body().physicalEpoch(), observed.orElseThrow())
                : ActorCarriedResources.releaseSavedBindings(ledger, account, effect.coldResult().orElseThrow().actor(), effect.coldResult().orElseThrow().vacancy())
                    .accrueColdActorExtractionPart(output, part, account, actor, Optional.of(slot));
    }
}
