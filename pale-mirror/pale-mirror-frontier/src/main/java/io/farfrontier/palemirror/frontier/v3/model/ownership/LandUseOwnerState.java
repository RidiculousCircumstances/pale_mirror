package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** Shared nominal land rights; neither household copies nor a global economy round grant land. */
public record LandUseOwnerState(CanonicalOwnerId owner, SiteUseState rights) {
    public LandUseOwnerState {
        Objects.requireNonNull(owner); Objects.requireNonNull(rights);
        if (owner.kind() != CanonicalOwnerId.Kind.LAND_USE) throw new IllegalArgumentException("foreign land authority");
    }
    public record Admit(SubjectId home, Map<SiteUseState.Operation, Set<SubjectId>> areas) {
        public Admit {
            Objects.requireNonNull(home);
            var copy = new LinkedHashMap<SiteUseState.Operation, Set<SubjectId>>();
            areas.forEach((operation, values) -> copy.put(Objects.requireNonNull(operation), Set.copyOf(values)));
            areas = Map.copyOf(copy);
            if (areas.isEmpty() || areas.size() > 16 || areas.values().stream().anyMatch(values -> values.isEmpty() || values.size() > SiteUseState.MAX_AREAS))
                throw new IllegalArgumentException("empty or unbounded land admission");
        }
        public LandUseOwnerState apply(LandUseOwnerState state) {
            var next = state.rights();
            for (var operation : areas.keySet().stream().sorted(Comparator.comparingInt((SiteUseState.Operation value) -> value.kind().wireTag()).thenComparing(SiteUseState.Operation::id)).toList())
                for (var area : areas.get(operation).stream().sorted().toList()) next = next.admit(operation, area, home);
            return next == state.rights() ? state : new LandUseOwnerState(state.owner(), next);
        }
    }
}
