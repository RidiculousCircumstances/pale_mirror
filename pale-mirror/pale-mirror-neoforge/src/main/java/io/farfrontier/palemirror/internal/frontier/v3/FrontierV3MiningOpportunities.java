package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSite;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;

/** Volatile mining advice; source owners retain all admission and stock authority. */
final class FrontierV3MiningOpportunities {
    private record Review(Map<SubjectId, ExtractionSite> declarations, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys, Set<SubjectId> busySources, long expires, Optional<MiningSourceOpportunity> opportunity) {
        boolean current(ExtractionOwnerState state, SiteUseState land, Map<SubjectId, ResourceFieldLayout> protectedFields, Map<Region, SurveyedTerrain> knownSurveys, long tick) {
            return tick < expires && rights == land && fields == protectedFields && surveys == knownSurveys
                    && declarations.equals(state.sourceDeclarations())
                    && busySources.equals(FrontierV3MiningOpportunities.busySources(state));
        }
    }
    private static Set<SubjectId> busySources(ExtractionOwnerState state) {
        return state.jobs().values().stream().flatMap(job -> job.work().stream()).map(work -> work.site())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    private volatile Map<String, Review> reviews = Map.of();
    List<MiningSourceOpportunity> read(ExtractionOwnerState state, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys, long tick) {
        return reviews.values().stream().filter(r -> r.current(state, rights, fields, surveys, tick)).flatMap(r -> r.opportunity().stream())
                .sorted(Comparator.comparing(MiningSourceOpportunity::product)).toList();
    }
    Optional<String> next(FrontierRuleset rules, ExtractionOwnerState state, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys, long tick) {
        return rules.extraction().nativeSources().orElseThrow().materials().stream()
                .filter(m -> m.before().kind().endsWith("_ore")).flatMap(m -> m.coldOutput().stream()).map(o -> o.itemKind()).distinct().sorted()
                .filter(p -> !reviews.containsKey(p) || !reviews.get(p).current(state, rights, fields, surveys, tick)).findFirst();
    }
    boolean expire(ExtractionOwnerState state, SiteUseState rights, Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys, long tick) {
        var copy = new HashMap<>(reviews);
        copy.values().removeIf(r -> !r.current(state, rights, fields, surveys, tick));
        if (copy.size() == reviews.size()) return false;
        reviews = Map.copyOf(copy); return true;
    }
    void publish(String product, ExtractionOwnerState state, SiteUseState rights, Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys,
            long expires, Optional<MiningSourceOpportunity> opportunity) {
        opportunity = opportunity.filter(o -> o.current(state, rights, fields.values(), expires - 1));
        var copy = new HashMap<>(reviews);
        copy.put(product, new Review(state.sourceDeclarations(), rights, Map.copyOf(fields), Map.copyOf(surveys), busySources(state), expires, opportunity));
        reviews = Map.copyOf(copy);
    }
    void discard(String product) {
        var copy = new HashMap<>(reviews); copy.remove(product); reviews = Map.copyOf(copy);
    }
}
