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
    private record SurveyRead(Region region, SurveyedTerrain value) {
        boolean current(Map<Region, SurveyedTerrain> surveys) { return Objects.equals(value, surveys.get(region)); }
    }
    private record Review(Map<SubjectId, ExtractionSite> declarations, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys, Set<SubjectId> busySources,
            List<SurveyRead> surveyReads, long expires, Optional<MiningSourceOpportunity> opportunity) {
        boolean current(ExtractionOwnerState state, SiteUseState land, Map<SubjectId, ResourceFieldLayout> protectedFields, Map<Region, SurveyedTerrain> knownSurveys, long tick) {
            if (tick >= expires) return false;
            // A selected project depends on its own parcel, protected columns,
            // predecessor and actual survey reads. Unrelated development must
            // not revoke it and restart every settlement's economic forecast.
            if (opportunity.isPresent()) return surveyReads.stream().allMatch(read -> read.current(knownSurveys))
                    && opportunity.orElseThrow().current(state, land, protectedFields.values(), tick);
            // A negative search has no selected footprint: new knowledge or
            // released land anywhere in its search input may reveal a project.
            return rights == land && fields == protectedFields && surveys == knownSurveys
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
            Set<Region> selectedSurveyReads, long expires, Optional<MiningSourceOpportunity> opportunity) {
        opportunity = opportunity.filter(o -> o.current(state, rights, fields.values(), expires - 1));
        if (opportunity.isPresent() && selectedSurveyReads.isEmpty()) throw new IllegalArgumentException("selected mineral project has no survey reads");
        var reads = opportunity.isEmpty() ? List.<SurveyRead>of() : selectedSurveyReads.stream().map(region -> new SurveyRead(region, surveys.get(region))).toList();
        var copy = new HashMap<>(reviews);
        copy.put(product, new Review(state.sourceDeclarations(), rights, Map.copyOf(fields), Map.copyOf(surveys), busySources(state), reads, expires, opportunity));
        reviews = Map.copyOf(copy);
    }
    void discard(String product) {
        var copy = new HashMap<>(reviews); copy.remove(product); reviews = Map.copyOf(copy);
    }
}
