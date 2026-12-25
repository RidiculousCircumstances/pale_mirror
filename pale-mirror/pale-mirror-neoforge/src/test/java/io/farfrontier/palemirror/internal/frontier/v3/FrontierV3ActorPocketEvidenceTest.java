package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ActorPocketEvidenceTest {
    private static CompoundTag stack(String kind,int count){var value=new CompoundTag();value.putString("id",kind);value.putInt("count",count);return value;}
    private static CompoundTag saved() {
        var entity=new CompoundTag();var witness=new CompoundTag();witness.putInt("format",1);witness.putInt("capacity",8);
        var slots=new ListTag();for(int slot=0;slot<8;slot++)slots.add(slot==7?stack("minecraft:arrow",12):slot==3?stack("minecraft:bread",3):new CompoundTag());
        witness.put("stacks",slots);entity.put("pm_v3_pocket_layout",witness);
        var nativeSlots=new CompoundTag();nativeSlots.putInt("format",1);nativeSlots.put("slots",slots.copy());entity.put("pmv3_indexed_pockets",nativeSlots);return entity;
    }
    @Test void sparsePocketWitnessKeepsSlotSevenButCannotRestoreAnInventoryWhoseQuantityOrContentsChanged() {
        var entity=saved();var pockets=FrontierV3ActorPocketEvidence.saved(entity);
        assertEquals(Set.of(3,7),pockets.stacks().keySet());assertEquals(12,pockets.stacks().get(7).quantity());
        assertEquals(pockets,FrontierV3ActorPocketEvidence.Pockets.load(pockets.save()));
        var reversed=entity.copy();Collections.reverse(reversed.getCompound("pmv3_indexed_pockets").getList("slots",Tag.TAG_COMPOUND));
        assertThrows(IllegalArgumentException.class,()->FrontierV3ActorPocketEvidence.saved(reversed),"native indexed slot order is an exact physical address");
        for(var change:List.<java.util.function.Consumer<CompoundTag>>of(
                raw->raw.getCompound("pmv3_indexed_pockets").getList("slots",Tag.TAG_COMPOUND).getCompound(7).putInt("count",11),
                raw->raw.getCompound("pmv3_indexed_pockets").getList("slots",Tag.TAG_COMPOUND).getCompound(7).putString("id","minecraft:tipped_arrow"),
                raw->raw.remove("pmv3_indexed_pockets"),
                raw->raw.put("Inventory",new ListTag()),
                raw->raw.remove("pm_v3_pocket_layout"),
                raw->raw.getCompound("pm_v3_pocket_layout").putInt("format",0))) {
            var invalid=entity.copy();change.accept(invalid);
            assertThrows(IllegalArgumentException.class,()->FrontierV3ActorPocketEvidence.saved(invalid));
        }
    }
    @Test void equalCountsDoNotEraseForeignComponentsOrPermitMalformedEmptyInventoryTypes() {
        var raw=saved();var components=new CompoundTag();components.putString("minecraft:custom_name","forged");
        raw.getCompound("pmv3_indexed_pockets").getList("slots",Tag.TAG_COMPOUND).getCompound(7).put("components",components);
        assertThrows(IllegalArgumentException.class,()->FrontierV3ActorPocketEvidence.saved(raw));
        var empty=new CompoundTag();var witness=new CompoundTag();witness.putInt("format",1);witness.putInt("capacity",0);
        var wrong=new ListTag();wrong.add(IntTag.valueOf(1));witness.put("stacks",wrong);empty.put("pm_v3_pocket_layout",witness);
        assertThrows(IllegalArgumentException.class,()->FrontierV3ActorPocketEvidence.saved(empty));
    }
}
