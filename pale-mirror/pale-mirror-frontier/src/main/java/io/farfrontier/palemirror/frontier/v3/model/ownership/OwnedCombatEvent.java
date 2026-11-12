package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules;
import java.util.Objects;

/** Domain time and exact peer outcomes, never transport callbacks or native entities. */
public sealed interface OwnedCombatEvent {
    OwnedCombatState apply(OwnedCombatState state, MeleeRules rules);
    record Prepared(MeleeEquipmentUse.Prepared request, long expectedRevision) implements OwnedCombatEvent {
        public Prepared { Objects.requireNonNull(request); if (expectedRevision < 0) throw new IllegalArgumentException("negative combat revision"); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules) { return state.prepared(request, expectedRevision, rules); }
    }
    record Closed(MeleeEquipmentUse.Closed receipt, long tick) implements OwnedCombatEvent {
        public Closed { Objects.requireNonNull(receipt); if (tick < 0) throw new IllegalArgumentException("negative combat time"); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules) { return state.closed(receipt, tick, rules); }
    }
    record Refused(MeleeEquipmentUse.Prepared request, long tick) implements OwnedCombatEvent {
        public Refused { Objects.requireNonNull(request); if (tick < 0) throw new IllegalArgumentException("negative combat time"); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules) { return state.refused(request, tick, rules); }
    }
}
