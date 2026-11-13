package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.component.CustomData;
import java.util.Optional;
import java.util.Set;

/** Shared physical hand image. Capturing identity is not a resource transfer or a custody grant. */
final class FrontierV3ActorHandEvidence {
    private FrontierV3ActorHandEvidence() { }
    static boolean capturable(ItemStack actual) {
        if (actual.isEmpty()) return true;
        var expected = new ItemStack(actual.getItem(), actual.getCount());
        try { FrontierV3HandComponents.copy(actual, expected); }
        catch (IllegalArgumentException unsupported) { return false; }
        var data=actual.get(DataComponents.CUSTOM_DATA);
        if(data!=null) {
            try { nativeOwner(data.copyTag()); }
            catch(IllegalArgumentException malformed) {return false;}
            expected.set(DataComponents.CUSTOM_DATA,data);
        }
        // Vanilla reads an absent charge as EMPTY. Preserve that exact patch for
        // comparison; this admits no loaded projectile or other removed component.
        var charge = actual.getComponentsPatch().get(DataComponents.CHARGED_PROJECTILES);
        if (actual.is(net.minecraft.world.item.Items.CROSSBOW) && charge != null && charge.isEmpty())
            expected.remove(DataComponents.CHARGED_PROJECTILES);
        return ItemStack.isSameItemSameComponents(actual, expected);
    }
    static Optional<FrontierV3ActorBodyDeparture.HandStack> observed(ItemStack actual) {
        if (!capturable(actual)) throw new IllegalArgumentException("unsupported actor hand components");
        return actual.isEmpty() ? Optional.empty() : Optional.of(new FrontierV3ActorBodyDeparture.HandStack(
                BuiltInRegistries.ITEM.getKey(actual.getItem()).toString(), actual.getCount(), FrontierV3ExactItemPresentation.itemId(actual), FrontierV3HandComponents.patch(actual),
                Optional.ofNullable(actual.get(DataComponents.CUSTOM_DATA)).flatMap(data->nativeOwner(data.copyTag()))));
    }
    /** Vanilla serialized stack read, without registries or loading the entity/chunk into the world. */
    static Optional<FrontierV3ActorBodyDeparture.HandStack> saved(CompoundTag raw) {
        if (raw.isEmpty()) return Optional.empty();
        if (!raw.contains("id", Tag.TAG_STRING) || !raw.contains("count", Tag.TAG_INT))
            throw new IllegalArgumentException("incomplete serialized actor hand");
        Optional<SubjectId> id = Optional.empty();
        Optional<CanonicalOwnerId> owner = Optional.empty();
        var values = new java.util.TreeMap<String, Integer>();
        if (raw.contains("components")) {
            if (!raw.contains("components", Tag.TAG_COMPOUND)) throw new IllegalArgumentException("invalid hand components");
            var components = raw.getCompound("components");
            if (components.isEmpty() || !components.getAllKeys().stream().allMatch(key -> key.equals("minecraft:custom_data")
                    || FrontierV3HandComponents.keys().contains(key) || emptyCrossbowCharge(raw, components, key)))
                throw new IllegalArgumentException("unsupported serialized actor hand components");
            for (var key : FrontierV3HandComponents.keys()) if (components.contains(key)) {
                if (!components.contains(key, Tag.TAG_INT)) throw new IllegalArgumentException("invalid saved hand integer component");
                values.put(key, components.getInt(key));
            }
            if (components.contains("minecraft:custom_data")) {
                if (!components.contains("minecraft:custom_data", Tag.TAG_COMPOUND)) throw new IllegalArgumentException("invalid saved hand identity");
                var data = components.getCompound("minecraft:custom_data");
                owner=nativeOwner(data);
                id = Optional.of(new SubjectId(data.getString(FrontierV3ExactItemPresentation.ITEM_ID_KEY)));
            }
        }
        return Optional.of(new FrontierV3ActorBodyDeparture.HandStack(raw.getString("id"), raw.getInt("count"), id, values, owner));
    }
    /** The old ground-carrier UUID is historical after pickup; it grants no actor custody. */
    private static Optional<CanonicalOwnerId> nativeOwner(CompoundTag data) {
        if(!data.contains(FrontierV3ExactItemPresentation.ITEM_ID_KEY,Tag.TAG_STRING))throw new IllegalArgumentException("missing exact hand identity");
        var id=new SubjectId(data.getString(FrontierV3ExactItemPresentation.ITEM_ID_KEY));
        if(!data.contains(FrontierV3OwnedExactAddress.KEY)) {
            if(!data.getAllKeys().equals(Set.of(FrontierV3ExactItemPresentation.ITEM_ID_KEY)))throw new IllegalArgumentException("unsupported exact hand declaration");
            return Optional.empty();
        }
        var supported=Set.of(FrontierV3ExactItemPresentation.ITEM_ID_KEY,FrontierV3OwnedExactAddress.KEY,FrontierV3ExactItemPresentation.WORLD_CARRIER_ID_KEY);
        if(!supported.containsAll(data.getAllKeys()) || !data.contains(FrontierV3OwnedExactAddress.KEY,Tag.TAG_COMPOUND)
                || data.contains(FrontierV3ExactItemPresentation.WORLD_CARRIER_ID_KEY) && !data.hasUUID(FrontierV3ExactItemPresentation.WORLD_CARRIER_ID_KEY))
            throw new IllegalArgumentException("unsupported owned exact hand declaration");
        return Optional.of(FrontierV3OwnedExactAddress.read(data.getCompound(FrontierV3OwnedExactAddress.KEY),id));
    }
    static boolean matches(ItemStack actual,ItemStack expected) {
        try{return observed(actual).equals(observed(expected));}
        catch(IllegalArgumentException unsupported){return false;}
    }
    private static boolean emptyCrossbowCharge(CompoundTag raw, CompoundTag components, String key) {
        return raw.getString("id").equals("minecraft:crossbow") && key.equals("!minecraft:charged_projectiles")
                && components.contains(key, Tag.TAG_COMPOUND) && components.getCompound(key).isEmpty();
    }
}
