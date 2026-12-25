package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One actual shared-food allocation; the mission pauses before selecting a
 * contact against stopped bodies. It does not own nutrition or resource amounts. */
public record TransportRest(SubjectId recipient, SubjectId donor, SubjectId sourceAccount, SubjectId personalAccount,
        String food, Map<SubjectId, Integer> lots, Optional<ActorContainerItemOrder> contact) {
    public TransportRest {
        Objects.requireNonNull(recipient); Objects.requireNonNull(donor); Objects.requireNonNull(sourceAccount); Objects.requireNonNull(personalAccount);
        Objects.requireNonNull(food); lots = Map.copyOf(lots); Objects.requireNonNull(contact);
        if (recipient.equals(donor) || sourceAccount.equals(personalAccount) || lots.isEmpty() || lots.size() > 64
                || lots.values().stream().anyMatch(value -> value < 1) || lots.values().stream().mapToLong(Integer::longValue).sum() > 64)
            throw new IllegalArgumentException("shared provision rest lost its actual bounded allocation");
    }
    public TransportRest contact(ActorContainerItemOrder order) { return new TransportRest(recipient, donor, sourceAccount, personalAccount, food, lots, Optional.of(order)); }
    public boolean sameDemand(TransportRest other) { return new TransportRest(recipient, donor, sourceAccount, personalAccount, food, lots, Optional.empty())
            .equals(new TransportRest(other.recipient(), other.donor(), other.sourceAccount(), other.personalAccount(), other.food(), other.lots(), Optional.empty())); }
    public void require(TransportJob job) {
        require(job.id(), job.asset(), job.provisions());
    }
    void require(SubjectId mission, Optional<io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> declaration,
            io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionProvisioning.Plan provisions) {
        var asset = declaration.orElseThrow();
        if (!provisions.members().containsKey(recipient) || !asset.actorId().equals(donor) || !food.equals(provisions.foodKind()))
            throw new IllegalArgumentException("rest lost its declared human recipient, shared compartment or provision kind");
        contact.ifPresent(order -> {
            if (!order.actorId().equals(recipient) || !order.ownerId().equals(mission) || order.direction() != ActorContainerItemOrder.Direction.TAKE
                    || !(order.actorSlot() instanceof ActorItemSlot.Pocket) || !order.containerEndpoint().containerId().equals(asset.containerId())
                    || !order.portion().equals(new ActorContainerItemOrder.Portion.Fungible(sourceAccount, new ResourceCustody.Container(asset.containerId()),
                        personalAccount, new ResourceCustody.Actor(recipient), Optional.empty(), food, lots)))
                throw new IllegalArgumentException("shared provision contact changed its declared allocation");
        });
    }
    public boolean current(ResourceStockState stock, TransportJob job) {
        require(job); var account = stock.resources().accounts().get(sourceAccount);
        return account != null && account.custody().equals(new ResourceCustody.Container(job.asset().orElseThrow().containerId())) && account.claimQuantities().isEmpty()
                && ActorCarriedResources.canAddAccount(stock.resources(), recipient, personalAccount)
                && FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(), new FungibleResourceCustodySupport.LotSelection(sourceAccount, lots))
                && lots.keySet().stream().allMatch(lot -> stock.resources().lots().get(lot).economicOwnerId().equals(stock.owner().subject()) && stock.resources().lots().get(lot).itemKind().equals(food));
    }
}
