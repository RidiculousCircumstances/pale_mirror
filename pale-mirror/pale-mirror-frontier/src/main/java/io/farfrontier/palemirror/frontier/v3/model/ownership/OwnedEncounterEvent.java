package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.*;

/** Cooperative state only; a grant is not a native damage receipt or an item reservation. */
public sealed interface OwnedEncounterEvent {
    OwnedEncounterState apply(OwnedEncounterState state, MeleeRules rules);
    record Planned(Map<CombatEngagement.Key, CombatEngagement> plans, long tick) implements OwnedEncounterEvent {
        public Planned { plans = Map.copyOf(plans); }
        public OwnedEncounterState apply(OwnedEncounterState state, MeleeRules rules) { return state.planned(plans, tick); }
    }
    record Granted(MeleeEquipmentUse.Prepared request, CombatEngagement.Key key, long tick) implements OwnedEncounterEvent {
        public Granted { Objects.requireNonNull(request); Objects.requireNonNull(key); }
        public OwnedEncounterState apply(OwnedEncounterState state, MeleeRules rules) { return state.granted(request, key, tick, rules); }
    }
    record Settled(OwnerOperationId operation, long tick) implements OwnedEncounterEvent {
        public Settled { Objects.requireNonNull(operation); }
        public OwnedEncounterState apply(OwnedEncounterState state, MeleeRules rules) { return state.settled(operation, tick); }
    }
}
