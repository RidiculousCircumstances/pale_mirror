package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.item.ItemEntity;

/** Native routing address, never title inferred from nearby stacks or owner collections. */
record FrontierV3OwnedGroundAddress(CanonicalOwnerId stock,SubjectId account,UUID entity,long epoch,long incarnation) {
    private static final String KEY="pm_v3_owned_ground_stock";
    FrontierV3OwnedGroundAddress {
        Objects.requireNonNull(stock);Objects.requireNonNull(account);Objects.requireNonNull(entity);
        if(stock.kind()!=CanonicalOwnerId.Kind.RESOURCE_CUSTODY || epoch<1 || incarnation<1)throw new IllegalArgumentException("invalid owned ground address");
    }
    static boolean declared(ItemEntity entity){return entity.getPersistentData().contains(KEY);}
    static FrontierV3OwnedGroundAddress read(ItemEntity entity) {
        var result=load(entity.getPersistentData().getCompound(KEY));
        if(!entity.getPersistentData().contains(KEY,Tag.TAG_COMPOUND) || !result.entity().equals(entity.getUUID())
                || entity.getPersistentData().getLong(FrontierV3NativeOperationMarkers.LIFETIME)!=result.incarnation())
            throw new IllegalArgumentException("owned ground native identity changed");
        return result;
    }
    void bind(ItemEntity entity) {
        if(!entity.getUUID().equals(this.entity) || entity.getPersistentData().getLong(FrontierV3NativeOperationMarkers.LIFETIME)!=incarnation)
            throw new IllegalArgumentException("owned ground address cannot bind another native birth");
        if(declared(entity) && !read(entity).equals(this))throw new IllegalArgumentException("owned ground address cannot replace another owner");
        entity.getPersistentData().put(KEY,save());
    }
    CompoundTag save() {
        var tag=new CompoundTag();tag.putInt("format",1);tag.putString("world",stock.world().value());tag.putInt("ownerKind",stock.kind().wireTag());
        tag.putString("ownerSubject",stock.subject().value());tag.putString("account",account.value());tag.putUUID("entity",entity);
        tag.putLong("epoch",epoch);tag.putLong("incarnation",incarnation);return tag;
    }
    static FrontierV3OwnedGroundAddress load(CompoundTag tag) {
        if(tag.getAllKeys().size()!=8 || !tag.contains("format",Tag.TAG_INT) || tag.getInt("format")!=1 || !tag.contains("world",Tag.TAG_STRING)
                || !tag.contains("ownerKind",Tag.TAG_INT) || !tag.contains("ownerSubject",Tag.TAG_STRING) || !tag.contains("account",Tag.TAG_STRING)
                || !tag.hasUUID("entity") || !tag.contains("epoch",Tag.TAG_LONG) || !tag.contains("incarnation",Tag.TAG_LONG))
            throw new IllegalArgumentException("owned ground address lost its complete typed declaration");
        return new FrontierV3OwnedGroundAddress(new CanonicalOwnerId(new WorldId(tag.getString("world")),CanonicalOwnerId.Kind.require(tag.getInt("ownerKind")),
                new SubjectId(tag.getString("ownerSubject"))),new SubjectId(tag.getString("account")),tag.getUUID("entity"),tag.getLong("epoch"),tag.getLong("incarnation"));
    }
}
