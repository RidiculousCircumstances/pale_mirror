package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import net.minecraft.nbt.CompoundTag;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OwnedExactHandEvidenceTest {
    @Test void savedHandRetainsItsResourceOwnerAndRejectsForeignOrIncompleteNativeDeclarations() {
        var item=new SubjectId("item:guard-sword");
        var owner=new CanonicalOwnerId(new WorldId("frontier:hand-a"),CanonicalOwnerId.Kind.EXACT_CUSTODY,item);
        var raw=new CompoundTag();raw.putString("id","minecraft:iron_sword");raw.putInt("count",1);
        var components=new CompoundTag();components.putInt("minecraft:damage",19);components.putInt("minecraft:max_damage",250);components.putInt("minecraft:max_stack_size",1);
        var data=new CompoundTag();data.putString(FrontierV3ExactItemPresentation.ITEM_ID_KEY,item.value());
        data.put(FrontierV3OwnedExactAddress.KEY,FrontierV3OwnedExactAddress.write(owner));
        components.put("minecraft:custom_data",data);raw.put("components",components);
        var admitted=FrontierV3ActorHandEvidence.saved(raw).orElseThrow();
        assertEquals(Optional.of(owner),admitted.exactOwner());
        var saved=new CompoundTag();FrontierV3ActorBodyDeparture.hand(saved,"mainhand",Optional.of(admitted));
        assertEquals(Optional.of(admitted),FrontierV3ActorBodyDeparture.hand(saved,"mainhand"));
        data.putUUID(FrontierV3ExactItemPresentation.WORLD_CARRIER_ID_KEY,UUID.fromString("00000000-0000-0000-0000-000000000127"));
        assertEquals(Optional.of(admitted),FrontierV3ActorHandEvidence.saved(raw),"a historical ground UUID is not another resource owner");
        var foreign=new CanonicalOwnerId(new WorldId("frontier:hand-b"),CanonicalOwnerId.Kind.EXACT_CUSTODY,item);
        data.put(FrontierV3OwnedExactAddress.KEY,FrontierV3OwnedExactAddress.write(foreign));
        assertNotEquals(Optional.of(admitted),FrontierV3ActorHandEvidence.saved(raw),"equal item id and damage from another world cannot authorize the departure");
        data.getCompound(FrontierV3OwnedExactAddress.KEY).remove("world");
        assertThrows(IllegalArgumentException.class,()->FrontierV3ActorHandEvidence.saved(raw));
        data.put(FrontierV3OwnedExactAddress.KEY,FrontierV3OwnedExactAddress.write(owner));data.putString("foreign_custom_data","unadmitted");
        assertThrows(IllegalArgumentException.class,()->FrontierV3ActorHandEvidence.saved(raw));
    }
}
