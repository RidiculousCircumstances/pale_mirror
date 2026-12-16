package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSite;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.lang.ref.WeakReference;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;

/** Volatile mining advice; source owners retain all admission and stock authority. */
final class FrontierV3MiningOpportunities {
    private record SurveyRead(Region region, SurveyedTerrain value) {
        boolean current(Map<Region, SurveyedTerrain> surveys) { return Objects.equals(value, surveys.get(region)); }
    }
    /** A negative search needs exact broad-input identities, not ownership
     * of historical world maps. Collection is a conservative cache miss. */
    private record NegativeProof(Map<SubjectId, ExtractionSite> declarations,
            WeakReference<SiteUseState> rights, WeakReference<Map<SubjectId, ResourceFieldLayout>> fields,
            WeakReference<Map<Region, SurveyedTerrain>> surveys, Set<SubjectId> busySources) {
        boolean current(ExtractionOwnerState state, SiteUseState land, Map<SubjectId, ResourceFieldLayout> protectedFields,
                Map<Region, SurveyedTerrain> knownSurveys) {
            return rights.get() == land && fields.get() == protectedFields && surveys.get() == knownSurveys
                    && state.hasDeclarations(declarations)
                    && busySources.equals(FrontierV3MiningOpportunities.busySources(state));
        }
    }
    private record Review(Optional<NegativeProof> negative, List<SurveyRead> surveyReads,
            long expires, Optional<MiningSourceOpportunity> opportunity) {
        boolean current(ExtractionOwnerState state, SiteUseState land, Map<SubjectId, ResourceFieldLayout> protectedFields,
                Map<Region, SurveyedTerrain> knownSurveys, long tick) {
            if (tick >= expires) return false;
            if (opportunity.isPresent()) return surveyReads.stream().allMatch(read -> read.current(knownSurveys))
                    && opportunity.orElseThrow().current(state, land, protectedFields.values(), tick);
            return negative.orElseThrow().current(state, land, protectedFields, knownSurveys);
        }
    }
    private static Set<SubjectId> busySources(ExtractionOwnerState state) {
        return state.jobs().values().stream().flatMap(job -> job.work().stream()).map(work -> work.site())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    private volatile Map<String, Review> reviews = Map.of();
    /** One first revocation per product in this runtime. Immutable inputs are
     * retained only for a diagnostic export, never read by admission/planning. */
    private volatile Map<String, Map<String, Object>> firstRevocations = Map.of();
    Map<String, Map<String, Object>> firstRevocations() { return firstRevocations; }
    private synchronized void observeRevocation(Review review, ExtractionOwnerState state, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys, long tick) {
        if (review.opportunity().isEmpty()) return;
        var opportunity = review.opportunity().orElseThrow();
        if (firstRevocations.containsKey(opportunity.product())) return;
        var facts = new LinkedHashMap<String, Object>();
        facts.put("tick", tick); facts.put("previousOpportunity", opportunity);
        facts.put("currentOpportunities", reviews.values().stream().filter(r -> r.current(state, rights, fields, surveys, tick))
                .flatMap(r -> r.opportunity().stream()).toList());
        facts.put("mine", state); facts.put("rights", rights); facts.put("fields", fields);
        facts.put("reviewExpires", review.expires()); facts.put("reviewLifetimeCurrent", tick < review.expires());
        facts.put("reason", "CURRENCY_CHANGED");
        facts.put("opportunityPredicates", opportunity.currency(state, rights, fields.values(), tick));
        facts.put("surveyReads", review.surveyReads().stream().map(read -> Map.of("region", read.region(),
                "previous", Optional.ofNullable(read.value()), "current", Optional.ofNullable(surveys.get(read.region())),
                "matches", read.current(surveys))).toList());
        var copy = new HashMap<>(firstRevocations); copy.put(opportunity.product(), Map.copyOf(facts));
        firstRevocations = Map.copyOf(copy);
    }
    private boolean current(Review review, ExtractionOwnerState state, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys, long tick) {
        boolean current = review.current(state, rights, fields, surveys, tick);
        if (!current) observeRevocation(review, state, rights, fields, surveys, tick);
        return current;
    }
    List<MiningSourceOpportunity> read(ExtractionOwnerState state, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys, long tick) {
        return reviews.values().stream().filter(r -> current(r, state, rights, fields, surveys, tick)).flatMap(r -> r.opportunity().stream())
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
        copy.values().removeIf(r -> !current(r, state, rights, fields, surveys, tick));
        if (copy.size() == reviews.size()) return false;
        reviews = Map.copyOf(copy); return true;
    }
    void publish(String product, ExtractionOwnerState state, SiteUseState rights, Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys,
            Set<Region> selectedSurveyReads, long expires, Optional<MiningSourceOpportunity> opportunity) {
        opportunity = opportunity.filter(o -> o.current(state, rights, fields.values(), expires - 1));
        if (opportunity.isPresent() && selectedSurveyReads.isEmpty()) throw new IllegalArgumentException("selected mineral project has no survey reads");
        var reads = opportunity.isEmpty() ? List.<SurveyRead>of() : selectedSurveyReads.stream().map(region -> new SurveyRead(region, surveys.get(region))).toList();
        var copy = new HashMap<>(reviews);
        var negative = opportunity.isPresent() ? Optional.<NegativeProof>empty()
                : Optional.of(new NegativeProof(state.sourceDeclarations(), new WeakReference<>(rights),
                        new WeakReference<>(Map.copyOf(fields)), new WeakReference<>(Map.copyOf(surveys)), busySources(state)));
        copy.put(product, new Review(negative, reads, expires, opportunity));
        reviews = Map.copyOf(copy);
    }
    void discard(String product, ExtractionOwnerState state, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<Region, SurveyedTerrain> surveys, long tick) {
        var review = reviews.get(product);
        if (review != null && !firstRevocations.containsKey(product)) {
            observeRevocation(review, state, rights, fields, surveys, tick);
            var facts = new HashMap<>(firstRevocations.getOrDefault(product, Map.of()));
            if (!facts.isEmpty()) {
                facts.put("reason", "ACCEPTED_PROSPECT_CHANGED");
                var retained = new HashMap<>(firstRevocations); retained.put(product, Map.copyOf(facts)); firstRevocations = Map.copyOf(retained);
            }
        }
        var copy = new HashMap<>(reviews); copy.remove(product); reviews = Map.copyOf(copy);
    }
}
