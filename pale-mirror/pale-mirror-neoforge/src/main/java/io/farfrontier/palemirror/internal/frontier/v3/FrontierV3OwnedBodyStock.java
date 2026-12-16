package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

/** Fungible part of the existing private-body admission/departure capability.
 * Reads exact local stock participants; never owns quantities or live repairs. */
final class FrontierV3OwnedBodyStock {
    private FrontierV3OwnedBodyStock(){ }
    static boolean idle(FrontierV3SecurityOwners.Bindings addresses,SubjectId actor) {
        if(addresses==null || !addresses.stockInputsReady(actor))return false;
        for(var handle:addresses.stockInputs(actor)) {
            if(handle.failed())throw new IllegalStateException("body stock owner failed");
            var view=handle.read().orElse(null);
            if(view==null || handle.preparingCold(actor) || view.busyActors().contains(actor))return false;
        }
        return true;
    }
    static Optional<Map<ActorItemSlot,ItemStack>> expected(FrontierV3SecurityOwners.Bindings addresses,SubjectId actor) {
        if(!idle(addresses,actor))return Optional.empty();
        var stacks=new LinkedHashMap<ActorItemSlot,ItemStack>();
        for(var handle:addresses.stockInputs(actor)) {
            var view=handle.read().orElseThrow();
            for(var account:view.actors().getOrDefault(actor,List.of())) {
                if(account.actorPresentation().isEmpty())throw new IllegalStateException("idle carried account lacks its declared presentation");
                var carry=new ActorCarriedResources.Presentation(actor,account.id(),account.actorPresentation().orElseThrow());
                var stack=stack(view.state().resources(),carry);
                if(stack.isEmpty())throw new IllegalStateException("idle carried account has no supported native stack");
                if(stacks.putIfAbsent(carry.slot(),stack)!=null)throw new IllegalStateException("idle carried accounts claim the same native slot");
            }
        }
        return Optional.of(Map.copyOf(stacks));
    }
    private static ItemStack stack(FungibleResourceLedger ledger,ActorCarriedResources.Presentation carry) {
        var account=carry.requireAccount(ledger);
        var kind=ledger.lots().get(account.lotQuantities().keySet().iterator().next()).itemKind();
        var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(kind));
        int count=account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        return item==net.minecraft.world.item.Items.AIR || count>item.getDefaultMaxStackSize()?ItemStack.EMPTY:new ItemStack(item,count);
    }
    static boolean previousIncarnationReleased(FrontierV3SecurityOwners.Bindings addresses,SubjectId actor,Mob body) {
        var declaration=FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if(declaration==null || !declaration.actorId().equals(actor) || !idle(addresses,actor))return false;
        for(var handle:addresses.stockInputs(actor)) {
            var view=handle.read().orElseThrow();
            for(var account:view.actors().getOrDefault(actor,List.of()))
                if(view.bindings().getOrDefault(account.id(),List.of()).stream().anyMatch(binding->binding.authorityEpoch()>=declaration.epoch()))return false;
        }
        // The caller additionally requires the common body's exact private
        // adoption/insertion permit, not merely an older binding number.
        return true;
    }
    static boolean matchesDeparture(Map<ActorItemSlot,ItemStack> expected,FrontierV3ActorBodyDeparture departure) {
        var pockets=new HashMap<Integer,FrontierV3ActorBodyDeparture.HandStack>();
        var off=Optional.<FrontierV3ActorBodyDeparture.HandStack>empty();var main=off;
        for(var entry:expected.entrySet()) {
            var observed=FrontierV3ActorHandEvidence.observed(entry.getValue());
            switch(entry.getKey()) {
                case ActorItemSlot.Pocket pocket -> pockets.put(pocket.index(),observed.orElseThrow());
                case ActorItemSlot.Hand hand -> {
                    if(hand.hand()==ActorContainerItemOrder.Hand.MAIN)main=observed;else off=observed;
                }
                case ActorItemSlot.AttachedStorage ignored -> {return false;}
            }
        }
        return departure.offhand().equals(off) && departure.mainhand().equals(main) && departure.pockets().stacks().equals(pockets);
    }
}
