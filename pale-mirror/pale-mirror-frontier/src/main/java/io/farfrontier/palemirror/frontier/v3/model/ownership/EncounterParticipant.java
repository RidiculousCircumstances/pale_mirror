package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.*;

/** Ephemeral native opportunity and addressed role order, never an issued damage permission. */
public record EncounterParticipant(CombatOrder order, ActorActuationId body, WeaponProfile weapon, MeleeStance stance, long targetIncarnation) {
    public EncounterParticipant {
        Objects.requireNonNull(order); Objects.requireNonNull(body); Objects.requireNonNull(weapon); Objects.requireNonNull(stance);
        if (targetIncarnation < 0 || !order.execution().equals(body.execution()) || !stance.observer().equals(body) || !stance.target().equals(order.target())
                || !weapon.skill().equals(order.weaponSkill())) throw new IllegalArgumentException("foreign encounter observation");
    }
    /** Independent workers may finish out of order; only this participant's history is superseded. */
    public boolean currentAfter(EncounterParticipant previous, long tick, MeleeRules rules) {
        return (previous == null || stance.atTick() >= previous.stance().atTick())
                && order.current(tick) && stance.current(order, tick, rules);
    }
}
