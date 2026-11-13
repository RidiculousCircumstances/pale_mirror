package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;

/** Read-only evidence of the existing indexed native inventory. Its provider
 * alone restores slots; this witness never repairs a loaded body or quantity. */
final class FrontierV3ActorPocketEvidence {
    private static final String KEY="pm_v3_pocket_layout";
    record Pockets(int capacity,Map<Integer,FrontierV3ActorBodyDeparture.HandStack> stacks) {
        Pockets {
            stacks=Map.copyOf(stacks);
            if(capacity!=0 && capacity!=8 || stacks.keySet().stream().anyMatch(slot->slot<0 || slot>=capacity))
                throw new IllegalArgumentException("unsupported or out-of-range native pocket declaration");
        }
        static Pockets empty(){return new Pockets(0,Map.of());}
        CompoundTag save() {
            var tag=new CompoundTag();tag.putInt("format",1);tag.putInt("capacity",capacity);
            for(int slot=0;slot<capacity;slot++)FrontierV3ActorBodyDeparture.hand(tag,"slot"+slot,Optional.ofNullable(stacks.get(slot)));
            return tag;
        }
        static Pockets load(CompoundTag tag) {
            if(!tag.contains("format",Tag.TAG_INT) || tag.getInt("format")!=1 || !tag.contains("capacity",Tag.TAG_INT))
                throw new IllegalArgumentException("missing or incompatible pocket evidence");
            int capacity=tag.getInt("capacity");
            if(capacity!=0 && capacity!=8)throw new IllegalArgumentException("unsupported pocket capacity");
            var stacks=new HashMap<Integer,FrontierV3ActorBodyDeparture.HandStack>();
            for(int slot=0;slot<capacity;slot++) {
                var value=FrontierV3ActorBodyDeparture.hand(tag,"slot"+slot);
                if(value.isPresent())stacks.put(slot,value.orElseThrow());
            }
            return new Pockets(capacity,stacks);
        }
    }
    private FrontierV3ActorPocketEvidence(){ }
    static Pockets observed(Mob body) {
        if(!(body instanceof Villager villager))return Pockets.empty();
        var inventory=villager.getInventory();var stacks=new HashMap<Integer,FrontierV3ActorBodyDeparture.HandStack>();
        for(int slot=0;slot<inventory.getContainerSize();slot++) {
            var actual=FrontierV3ActorHandEvidence.observed(inventory.getItem(slot));
            if(actual.isPresent())stacks.put(slot,actual.orElseThrow());
        }
        return new Pockets(inventory.getContainerSize(),stacks);
    }
    static void observeSave(Entity entity,CompoundTag saved) {
        if(!(entity instanceof Mob body))return;
        var tag=new CompoundTag();tag.putInt("format",1);
        var rows=new ListTag();
        if(body instanceof Villager villager)for(int slot=0;slot<villager.getInventory().getContainerSize();slot++) {
            var stack=villager.getInventory().getItem(slot);
            rows.add(stack.isEmpty()?new CompoundTag():stack.save(entity.registryAccess()));
        }
        tag.putInt("capacity",rows.size());tag.put("stacks",rows);saved.put(KEY,tag);
    }
    static Pockets saved(CompoundTag entity) {
        if(!entity.contains(KEY,Tag.TAG_COMPOUND))throw new IllegalArgumentException("missing native pocket layout witness");
        var tag=entity.getCompound(KEY);
        if(!tag.contains("format",Tag.TAG_INT) || tag.getInt("format")!=1 || !tag.contains("capacity",Tag.TAG_INT)
                || !tag.contains("stacks",Tag.TAG_LIST))throw new IllegalArgumentException("invalid native pocket layout witness");
        int capacity=tag.getInt("capacity");
        if(capacity!=0 && capacity!=8)throw new IllegalArgumentException("unsupported native pocket inventory");
        var rows=(ListTag)tag.get("stacks");
        if(!rows.isEmpty() && rows.getElementType()!=Tag.TAG_COMPOUND)throw new IllegalArgumentException("invalid native pocket slot type");
        if(rows.size()!=capacity)throw new IllegalArgumentException("native pocket witness lost an exact slot");
        var result=new HashMap<Integer,FrontierV3ActorBodyDeparture.HandStack>();
        for(int slot=0;slot<capacity;slot++) {
            var stack=FrontierV3ActorHandEvidence.saved(rows.getCompound(slot));
            if(stack.isPresent())result.put(slot,stack.orElseThrow());
        }
        var pockets=new Pockets(capacity,result);
        if(capacity==8) {
            if(!rows.equals(FrontierV3ResidentInventoryPersistence.savedSlots(entity,capacity)))
                throw new IllegalArgumentException("pocket witness differs from the exact saved native slots");
        } else if(FrontierV3ResidentInventoryPersistence.hasSavedSlots(entity) || entity.contains("Inventory"))
            throw new IllegalArgumentException("zero-capacity pocket witness has a foreign native inventory provider");
        return pockets;
    }
    static void observeLoad(Entity entity,CompoundTag saved) {
        if(!(entity instanceof Mob body) || FrontierV3ActorCarrierComposition.declaredBy(entity).isEmpty())return;
        try {
            var expected=saved(saved);var actual=observed(body);
            if(!expected.equals(actual))
                throw new IllegalArgumentException("loaded pocket inventory differs from its saved contents");
        } catch(IllegalArgumentException | IllegalStateException | NoSuchElementException conflict) {
            // Preserve unclassified native inventory; ordinary body admission
            // subsequently requires matching positive pocket evidence.
            PaleMirrorMod.LOGGER.warn("PMV3_BODY_POCKET_CONFLICT entity={} reason={}",entity.getUUID(),conflict.getMessage());
        }
    }
}
