package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import java.util.Objects;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.*;

/** Source admission consumes the exact recovered body owner's declaration. */
final class FrontierV3ActorSourceAdmission {
    private FrontierV3ActorSourceAdmission() { }
    static JoinFirewallProof observeSourceJoin(ServerLevel level, Entity entity) {
        Objects.requireNonNull(level); Objects.requireNonNull(entity);
        if (!FrontierV3PhysicalWorld.isPhysical(level)) return new JoinFirewallProof(EntityJoinAdmission.NOT_MANAGED, false);
        var bodies = FrontierV3PersistentHosts.bodies(level);
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        if (bodies == null || declaration == null || !bodies.owns(declaration.actorId()))
            return new JoinFirewallProof(EntityJoinAdmission.NOT_MANAGED, false);
        return new JoinFirewallProof(EntityJoinAdmission.RETAINED, bodies.join(level, entity));
    }
}
