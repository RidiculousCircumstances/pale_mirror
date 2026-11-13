package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import java.util.*;

/** Local immutable supply facts. Selection grants a goal, never a physical take. */
public record GuardSupplyPermission(GuardRecruitmentState home,GuardRecruitmentEvent.SupplySelected selected,
        ResourceStockState stock,ExactEquipmentState weapon,ActorActuationFacts body,
        Map<SubjectId,ResourceStockGenesis.Source> sources,int maximumLoad) {
    public GuardSupplyPermission {
        Objects.requireNonNull(home);Objects.requireNonNull(selected);Objects.requireNonNull(stock);Objects.requireNonNull(weapon);Objects.requireNonNull(body);
        sources=Map.copyOf(sources);if(maximumLoad<1 || maximumLoad>64)throw new IllegalArgumentException("invalid guard supply load policy");
    }
    public GuardRecruitmentState.Appointment appointment(){return home.appointments().get(selected.duty());}
    public ActorContainerItemOrder.Portion.Fungible portion(){return (ActorContainerItemOrder.Portion.Fungible)selected.supply().order().portion();}
    public boolean sourceDeclared() {
        var source=sources.get(selected.endpoint().containerId());
        return source!=null && ResourceStorageSelection.permitsWithdrawal(source.container(),home.owner().subject(),Set.of(ResourceStorageRole.WAREHOUSE,ResourceStorageRole.LOCAL_BUFFER))
                && source.container().storage().orElseThrow().endpoint().withStation(selected.endpoint().station()).equals(selected.endpoint());
    }
    public boolean ownedStockAvailable() {
        var portion=portion();var ledger=stock.resources();
        var source=ledger.accounts().get(portion.sourceAccountId());
        if(!portion.itemKind().equals("minecraft:arrow") || portion.claimId().isPresent() || portion.quantity()>maximumLoad
                || source==null || !source.custody().equals(portion.sourceCustody()) || !portion.sourceCustody().equals(selected.endpoint().custody())
                || !portion.destinationCustody().equals(new ResourceCustody.Actor(body.actorId())))return false;
        return portion.lotQuantities().keySet().stream().allMatch(id->{var lot=ledger.lots().get(id);return lot!=null && lot.economicOwnerId().equals(home.owner().subject()) && lot.itemKind().equals(portion.itemKind());})
                && FungibleResourceCustodySupport.canUseUnclaimed(ledger,new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(),portion.lotQuantities()));
    }
    public boolean emptyPocketAndNeed() {
        var ledger=stock.resources();var actor=body.actorId();var slot=selected.supply().order().actorSlot();
        if(!(slot instanceof ActorItemSlot.Pocket) || !ActorCarriedResources.canAddAccount(ledger,actor,portion().destinationAccountId()))return false;
        for(var account:ActorCarriedResources.accounts(ledger,actor)) {
            if(account.actorPresentation().equals(Optional.of(slot)))return false;
            for(var lot:account.lotQuantities().keySet()) {
                var value=ledger.lots().get(lot);
                if(value.economicOwnerId().equals(home.owner().subject()) && value.itemKind().equals("minecraft:arrow"))return false;
            }
        }
        return true;
    }
}
