package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Native combat presentation for externally controlled bodies. Does not acquire movement or damage authority. */
final class FrontierV3CombatFacing {
    private FrontierV3CombatFacing() { }
    static void face(Mob body, Vec3 target) {
        // Vanilla head control turns gradually and never the body: an exact strike needs
        // both now. The queued look then holds this aim through the entity's own turn.
        body.lookAt(EntityAnchorArgument.Anchor.EYES, target);
        body.yBodyRot = body.getYRot();
        body.getLookControl().setLookAt(target.x, target.y, target.z, 90, 90);
    }
}
