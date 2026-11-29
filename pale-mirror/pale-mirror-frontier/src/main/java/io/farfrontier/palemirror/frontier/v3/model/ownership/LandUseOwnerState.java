package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;

/** Shared nominal land rights; neither household copies nor a global economy round grant land. */
public record LandUseOwnerState(CanonicalOwnerId owner, SiteUseState rights, Map<Region, SurveyedTerrain> surveys) {
    public static final int MAX_EXTRA_SURVEYS = 192;
    public LandUseOwnerState(CanonicalOwnerId owner, SiteUseState rights) {
        this(owner, rights, Map.of());
    }
    public LandUseOwnerState {
        Objects.requireNonNull(owner); Objects.requireNonNull(rights); surveys = Map.copyOf(surveys);
        if (surveys.size() > MAX_EXTRA_SURVEYS || surveys.entrySet().stream().anyMatch(entry ->
                entry.getValue().tiles().size() != 1 || !entry.getValue().tiles().containsKey(entry.getKey())))
            throw new IllegalArgumentException("invalid surveyed land catalogue");
        if (owner.kind() != CanonicalOwnerId.Kind.LAND_USE) throw new IllegalArgumentException("foreign land authority");
    }
    public sealed interface Change permits Admit, Discover {
        LandUseOwnerState apply(LandUseOwnerState state);
    }
    /** An observed parcel adds knowledge. The normal use-right decision still follows. */
    public record Discover(SubjectId home, SiteUseState.Area area, Optional<SurveyedTerrain> terrain) implements Change {
        public Discover(SubjectId home, SiteUseState.Area area) { this(home, area, Optional.empty()); }
        public Discover {
            Objects.requireNonNull(home);
            Objects.requireNonNull(area); Objects.requireNonNull(terrain);
            terrain.ifPresent(value -> {
                if (value.tiles().size() != 1) throw new IllegalArgumentException("discovery requires one complete survey tile");
                var region = value.tiles().keySet().iterator().next();
                int x = region.x() * 16, z = region.z() * 16;
                if (x < area.extent().min().x() || x + 15 > area.extent().max().x()
                        || z < area.extent().min().z() || z + 15 > area.extent().max().z())
                    throw new IllegalArgumentException("survey tile crosses its parcel");
            });
            if (!area.knownBy().equals(Set.of(home))) throw new IllegalArgumentException("foreign discovery knowledge");
        }
        @Override public LandUseOwnerState apply(LandUseOwnerState state) {
            var next = state.rights.discover(area, home);
            var atlas = state.surveys;
            if (terrain.isPresent()) {
                var tile = terrain.orElseThrow();
                var region = tile.tiles().keySet().iterator().next();
                if (!atlas.containsKey(region)) {
                    if (atlas.size() >= MAX_EXTRA_SURVEYS) throw new IllegalArgumentException("survey catalogue is full");
                    atlas = new HashMap<>(atlas);
                    atlas.put(region, tile);
                    if (next == state.rights) next = next.reviseSurvey();
                }
            }
            return next == state.rights ? state : new LandUseOwnerState(state.owner, next, atlas);
        }
    }
    public record Admit(SubjectId home, Map<SiteUseState.Operation, Set<SubjectId>> areas) implements Change {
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
            return next == state.rights() ? state : new LandUseOwnerState(state.owner(), next, state.surveys());
        }
    }
}
