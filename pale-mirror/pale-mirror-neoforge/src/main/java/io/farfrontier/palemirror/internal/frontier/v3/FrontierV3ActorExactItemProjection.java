package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;

/** Exact held inventory is projected only at common private-body admission.
 * No activity may repair an already-live hand from canonical state. */
final class FrontierV3ActorExactItemProjection {
    private FrontierV3ActorExactItemProjection() { }
    static boolean prepareNew(FrontierWorldState state, SubjectId actor, Mob body) {
        var items = state.inventory().actorItems(actor);
        if (items.isEmpty()) return true;
        // Current exact Actor custody has one physical main-hand slot. Never choose
        // an arbitrary item when declarations exceed that capacity.
        if (items.size() != 1) return false;
        return prepareNew(actor, items.getFirst(), body);
    }
    /** Explicit independent resource owner; the native address must survive private-body reconstruction. */
    static boolean prepareOwned(SubjectId actor,io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentState equipment,Mob body) {
        return equipment.permitsPrivateHand(actor) && prepareNew(actor,equipment.item(),body,FrontierV3OwnedExactAddress.materializedStack(equipment.owner(),equipment.item()));
    }
    static boolean prepareNew(SubjectId actor, io.farfrontier.palemirror.frontier.v3.model.ExactItemStack item, Mob body) {
        return prepareNew(actor,item,body,FrontierV3ExactItemPresentation.materializedStack(item));
    }
    private static boolean prepareNew(SubjectId actor,io.farfrontier.palemirror.frontier.v3.model.ExactItemStack item,Mob body,net.minecraft.world.item.ItemStack expected) {
        if (!item.custody().equals(new io.farfrontier.palemirror.frontier.v3.model.InventoryCustody.Actor(actor))
                || body.isAddedToLevel() || body.isRemoved() || body.level() instanceof net.minecraft.server.level.ServerLevel level
                    && level.getEntity(body.getUUID()) != null) return false;
        var actual = body.getMainHandItem();
        if (!actual.isEmpty()) return FrontierV3ActorHandEvidence.matches(actual,expected);
        body.setItemSlot(EquipmentSlot.MAINHAND,expected);
        return FrontierV3ActorHandEvidence.matches(body.getMainHandItem(),expected);
    }
}
