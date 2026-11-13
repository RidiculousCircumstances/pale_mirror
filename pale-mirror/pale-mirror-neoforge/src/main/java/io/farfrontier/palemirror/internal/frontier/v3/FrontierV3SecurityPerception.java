package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;

/** Common native perception policy. These reads grant no contact, movement, damage or physical custody. */
final class FrontierV3SecurityPerception {
    private FrontierV3SecurityPerception() { }
    static List<LivingEntity> visible(ServerLevel level, Mob observer, SubjectId home, SecurityState knowledge, SecurityRules policy) {
        int radius = policy.observationRadius();
        return level.getEntitiesOfClass(LivingEntity.class, observer.getBoundingBox().inflate(radius),
                candidate -> candidate != observer && candidate.isAlive()
                    && (candidate instanceof ServerPlayer player ? !player.isCreative() && !player.isSpectator()
                        && knowledge.hostile(home, player.getUUID()) : candidate instanceof Enemy)).stream()
                .filter(candidate -> observer.distanceToSqr(candidate) <= radius * (double) radius)
                .filter(observer::hasLineOfSight)
                .sorted(Comparator.comparingDouble((LivingEntity candidate) -> observer.distanceToSqr(candidate)).thenComparing(Entity::getUUID))
                .limit(SecurityState.MAX_CONTACTS_PER_HOME).toList();
    }
    static CombatTarget target(ServerLevel level, LivingEntity entity) {
        return new CombatTarget(entity instanceof ServerPlayer ? CombatTarget.Kind.PLAYER : CombatTarget.Kind.HOSTILE_MOB,
                entity.getUUID(), level.dimension().location().toString());
    }
    static boolean refresh(SecurityState knowledge, SubjectId home, SubjectId observer, CombatTarget target,
            BlockPosition position, long tick, SecurityRules policy) {
        var previous = knowledge.contact(home, target); var personal = knowledge.awareness().sight(home, observer, target);
        return personal.isEmpty() || tick - personal.orElseThrow().atTick() >= policy.contactRefreshTicks()
                || previous == null || !previous.position().equals(position) || tick - previous.atTick() >= policy.contactRefreshTicks();
    }
    static boolean terminal(ServerLevel level, Mob observer, SecurityState.Contact contact, SecurityRules policy) {
        var player = contact.target().kind() == CombatTarget.Kind.PLAYER
                ? level.getServer().getPlayerList().getPlayer(contact.target().entity()) : null;
        var known = contact.target().kind() == CombatTarget.Kind.PLAYER ? player : level.getEntity(contact.target().entity());
        boolean departed = contact.target().kind() == CombatTarget.Kind.PLAYER && (player == null || player.serverLevel() != level);
        boolean witnessedDeath = known instanceof LivingEntity living && Float.isFinite(living.getHealth()) && living.getHealth() <= 0.0F
                && observer.distanceToSqr(living) <= policy.observationRadius() * (double) policy.observationRadius() && observer.hasLineOfSight(living);
        // A missing non-player UUID may simply have left the loaded entity index.
        return departed || witnessedDeath;
    }
}
