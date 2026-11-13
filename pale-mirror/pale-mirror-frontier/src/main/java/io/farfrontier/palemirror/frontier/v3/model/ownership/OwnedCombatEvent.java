package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.Objects;

/** Domain time and exact peer outcomes, never transport callbacks or native entities. */
public sealed interface OwnedCombatEvent {
    OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged);
    record Prepared(MeleeEquipmentUse.Prepared request, long expectedRevision) implements OwnedCombatEvent {
        public Prepared { Objects.requireNonNull(request); if (expectedRevision < 0) throw new IllegalArgumentException("negative combat revision"); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return state.prepared(request, expectedRevision, rules); }
    }
    record CoordinationRequested(MeleeEquipmentUse.Prepared request, long expectedRevision, CombatEngagement.Key key) implements OwnedCombatEvent {
        public CoordinationRequested { Objects.requireNonNull(request); Objects.requireNonNull(key); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return state.coordinationRequested(request, expectedRevision, key, rules); }
    }
    record Coordinated(MeleeEquipmentUse.Prepared request) implements OwnedCombatEvent {
        public Coordinated { Objects.requireNonNull(request); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return state.coordinated(request); }
    }
    record Closed(MeleeEquipmentUse.Closed receipt, long tick) implements OwnedCombatEvent {
        public Closed { Objects.requireNonNull(receipt); if (tick < 0) throw new IllegalArgumentException("negative combat time"); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return state.closed(receipt, tick, rules); }
    }
    record Refused(MeleeEquipmentUse.Prepared request, long tick) implements OwnedCombatEvent {
        public Refused { Objects.requireNonNull(request); if (tick < 0) throw new IllegalArgumentException("negative combat time"); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return state.refused(request, tick, rules); }
    }
    record RangedPrepared(RangedEquipmentUse.Prepared request, long expectedRevision, RangedStance sight) implements OwnedCombatEvent {
        public RangedPrepared { Objects.requireNonNull(request); Objects.requireNonNull(sight); if (expectedRevision < 0) throw new IllegalArgumentException("negative combat revision"); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return OwnedRangedCombat.prepare(state, request, expectedRevision, sight); }
    }
    record RangedPhase(RangedEquipmentUse.Prepared request, OwnedRangedCombat.Phase phase) implements OwnedCombatEvent {
        public RangedPhase { Objects.requireNonNull(request); Objects.requireNonNull(phase); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return OwnedRangedCombat.phase(state, request, phase); }
    }
    record RangedObserved(RangedEquipmentUse.Observed observed) implements OwnedCombatEvent {
        public RangedObserved { Objects.requireNonNull(observed); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return OwnedRangedCombat.observe(state, observed); }
    }
    record RangedClosed(OwnedRangedCombat.Completion completion) implements OwnedCombatEvent {
        public RangedClosed { Objects.requireNonNull(completion); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return OwnedRangedCombat.closed(state, completion, ranged); }
    }
    record RangedNativeClosed(RangedEquipmentUse.Observed observed) implements OwnedCombatEvent {
        public RangedNativeClosed { Objects.requireNonNull(observed); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return OwnedRangedCombat.nativeClosed(state, observed); }
    }
    record RangedRefused(RangedEquipmentUse.Prepared request) implements OwnedCombatEvent {
        public RangedRefused { Objects.requireNonNull(request); }
        public OwnedCombatState apply(OwnedCombatState state, MeleeRules rules, RangedRules ranged) { return OwnedRangedCombat.refused(state, request, ranged); }
    }
}
