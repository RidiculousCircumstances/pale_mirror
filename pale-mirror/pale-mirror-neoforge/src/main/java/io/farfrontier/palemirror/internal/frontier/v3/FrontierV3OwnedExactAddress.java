package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** The exact owner survives native pickup; the current custody still comes only from that owner. */
public final class FrontierV3OwnedExactAddress {
    static final String KEY="pm_v3_exact_owner";
    private FrontierV3OwnedExactAddress() { }
    static ItemStack materializedStack(CanonicalOwnerId owner, io.farfrontier.palemirror.frontier.v3.model.ExactItemStack item) {
        var stack=FrontierV3ExactItemPresentation.materializedStack(item);bind(stack,owner);return stack;
    }
    public static boolean declared(ItemStack stack) {
        var data=stack.get(DataComponents.CUSTOM_DATA);return data!=null && data.copyTag().contains(KEY);
    }
    static CanonicalOwnerId read(ItemStack stack) {
        var data=stack.get(DataComponents.CUSTOM_DATA);
        if(data==null || !data.copyTag().contains(KEY,Tag.TAG_COMPOUND))throw new IllegalArgumentException("missing exact native owner");
        return read(data.copyTag().getCompound(KEY),FrontierV3ExactItemPresentation.itemId(stack).orElseThrow(()->new IllegalArgumentException("missing exact item identity")));
    }
    /** Shared strict address codec for offline native-save evidence; no registry initialization. */
    static CanonicalOwnerId read(CompoundTag tag,SubjectId item) {
        if(tag.getAllKeys().size()!=4 || !tag.contains("format",Tag.TAG_INT) || tag.getInt("format")!=1
                || !tag.contains("world",Tag.TAG_STRING) || !tag.contains("kind",Tag.TAG_INT) || !tag.contains("subject",Tag.TAG_STRING))
            throw new IllegalArgumentException("incomplete exact native owner");
        var owner=new CanonicalOwnerId(new WorldId(tag.getString("world")),CanonicalOwnerId.Kind.require(tag.getInt("kind")),new SubjectId(tag.getString("subject")));
        if(owner.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY || !owner.subject().equals(item))throw new IllegalArgumentException("foreign exact native item address");
        return owner;
    }
    static CompoundTag write(CanonicalOwnerId owner) {
        if(owner.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY)throw new IllegalArgumentException("not an exact native owner");
        var tag=new CompoundTag();tag.putInt("format",1);tag.putString("world",owner.world().value());tag.putInt("kind",owner.kind().wireTag());tag.putString("subject",owner.subject().value());return tag;
    }
    static void bind(ItemStack stack,CanonicalOwnerId owner) {
        if(owner.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY || FrontierV3ExactItemPresentation.itemId(stack).filter(owner.subject()::equals).isEmpty()
                || declared(stack) && !read(stack).equals(owner))throw new IllegalArgumentException("exact native owner cannot be replaced");
        CustomData.update(DataComponents.CUSTOM_DATA,stack,data->data.put(KEY,write(owner)));
    }
}
