package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingStyleId;
import io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldDescription;
import io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldProfile;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/**
 * Explicit native diagnostic inputs. The same ten natural geographies are
 * used at every population size, with individual single-home controls because
 * terrain and resources differ across them. No changes to rates, recipes,
 * owner authority or ordinary publication policy are made here.
 */
public final class IndependentSettlementProfiles {
    private static final String PREFIX = "frontier-v3-independent-scaling-r1-";
    private record Selection(List<Integer> sites, OptionalInt singleReference) {
        private Selection { sites = List.copyOf(sites); }
    }
    private static final Map<String, Selection> SELECTIONS = selections();
    private static final Map<String, FrontierRuleset> INSTALLED = new ConcurrentHashMap<>();

    private static Map<String, Selection> selections() {
        var result = new HashMap<String, Selection>();
        for (int count : List.of(1, 3, 5, 10)) {
            result.put(PREFIX + count, new Selection(IntStream.range(0, count).boxed().toList(), OptionalInt.empty()));
        }
        for (int site = 2; site <= 10; site++)
            result.put(PREFIX + "control-" + site, new Selection(List.of(site - 1), OptionalInt.of(site)));
        return Map.copyOf(result);
    }

    static FrontierRuleset find(FrontierRuleset base, String id) {
        var selection = SELECTIONS.get(id);
        if (selection == null) return null;
        return INSTALLED.computeIfAbsent(id, name -> create(base, name, selection));
    }

    private static FrontierRuleset create(FrontierRuleset base, String id, Selection selection) {
        var template = NaturalWorldDescription.installed("seed140-twelve");
        var previous = template.layout();
        var positions = new ArrayList<BlockPosition>();
        var names = new ArrayList<String>();
        var styles = new HashMap<SubjectId, BuildingStyleId>();
        for (int source : selection.sites()) {
            var target = new SubjectId("settlement:" + (positions.size() + 1));
            var reference = new SubjectId("settlement:" + (source + 1));
            positions.add(previous.settlements().get(source));
            names.add(previous.settlementNames().get(source));
            styles.put(target, previous.settlementStyles().get(reference));
        }
        var layout = new FrontierWorldLayout(previous.bounds(), positions, names,
                FrontierWorldLayout.Roads.LOCAL_ACCESS, Optional.of(Set.of()), previous.terrain(),
                previous.productionSites(), styles);
        var old = template.genesis();
        var survey = old.natural().orElseThrow();
        var policy = new WorldGenesisSpec.NaturalPreparation(survey.seed(), survey.settlementSurveyRadius(),
                survey.hiveSurveyRadius(), survey.routeCorridorHalfWidth(), survey.maximumChunks(), 32,
                survey.landParcelChunks(), survey.sitePreparation(), List.of());
        var genesis = new WorldGenesisSpec(old.provider(), old.worksites(), old.hiveAnchors(),
                Optional.of(policy), old.streetExtent(), OptionalInt.of(30));
        var natural = NaturalWorldProfile.createSelected(base, new NaturalWorldDescription(layout, genesis), id + "-base");
        var templateStocks = base.initialSettlementStocks().stream()
                .filter(stock -> stock.settlementId().equals(new SubjectId("settlement:1")))
                .filter(stock -> base.residentLife().foods().find(stock.itemKind()).isEmpty()).toList();
        var stocks = new ArrayList<InitialSettlementStock>();
        for (int i = 0; i < positions.size(); i++) {
            var home = new SubjectId("settlement:" + (i + 1));
            templateStocks.forEach(stock -> stocks.add(new InitialSettlementStock(home, stock.itemKind(), stock.quantity())));
            stocks.add(new InitialSettlementStock(home, "minecraft:bread", 60));
        }
        return GrayboxToolProduction.renewableTools(natural, id, stocks);
    }

    /** Only the initial layout/profile draws of a singleton reference the
     * original site's ordinal. Its actual owners, resources and residents
     * have the ordinary unique identity of that world. */
    public static SubjectId declarationHome(FrontierRuleset ruleset, SubjectId actual) {
        var selected = SELECTIONS.get(ruleset.id());
        if (selected == null || selected.singleReference().isEmpty()) return actual;
        return new SubjectId("settlement:" + selected.singleReference().getAsInt());
    }

    private IndependentSettlementProfiles() { }
}
