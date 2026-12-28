package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingStyleId;
import io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldDescription;
import io.farfrontier.palemirror.frontier.v3.worldgen.NaturalSettlementNetwork;
import io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldProfile;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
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
    /** The same places under the settlement economy of natural-solo-30-r12. */
    private static final String ECONOMY = "-economy-r12";
    /** The same, with natural-solo-30-r13. */
    private static final String CLEARING_ECONOMY = "-economy-r13";
    /** The same, with natural-solo-30-r14. */
    private static final String CREW_ECONOMY = "-economy-r14";
    /** The same, with natural-solo-30-r15. */
    private static final String CHOICE_ECONOMY = "-economy-r15";
    /** The same, with natural-solo-30-r16. */
    private static final String REST_ECONOMY = "-economy-r16";
    /** The same, with natural-solo-30-r17. */
    private static final String NIGHT_ECONOMY = "-economy-r17";
    /** The same, with natural-solo-30-r18. */
    private static final String SOWN_ECONOMY = "-economy-r18";
    /** The same, with natural-solo-30-r19. */
    private static final String OPEN_FIELD_ECONOMY = "-economy-r19";
    private static final int STRESS_SETTLEMENT_SURVEY_RADIUS = 176;
    private enum Scenario { INDEPENDENT, ISOLATED, NEIGHBOURS, LINKED, DENSE, LARGE, SPLIT, OVERLOADED, OVERLOAD_CONTROL, STRESS }
    private record Selection(String world, List<Integer> sites, OptionalInt singleReference, int population, Scenario scenario) {
        private Selection { sites = List.copyOf(sites); }
        private Selection(List<Integer> sites, OptionalInt singleReference, int population, Scenario scenario) {
            this("seed140-twelve", sites, singleReference, population, scenario);
        }
        private Selection(List<Integer> sites, OptionalInt singleReference) {
            this(sites, singleReference, 30, Scenario.INDEPENDENT);
        }
    }
    private static final Map<String, Selection> SELECTIONS = selections();
    private static final Map<String, FrontierRuleset> INSTALLED = new ConcurrentHashMap<>();

    private static Map<String, Selection> selections() {
        var result = new HashMap<String, Selection>();
        for (int count : List.of(1, 3, 5, 10)) {
            var sites = IntStream.range(0, count).boxed().toList();
            result.put(PREFIX + count, new Selection(sites, OptionalInt.empty()));
            result.put(PREFIX + "isolated-" + count, new Selection(sites, OptionalInt.empty(), 30, Scenario.ISOLATED));
        }
        // Three settlements in one world, each on its own: no market between them yet. The second place is
        // dry savanna where the crop rules let nothing be sown, so the fourth stands in for it.
        for (var economy : List.of(CHOICE_ECONOMY, REST_ECONOMY, NIGHT_ECONOMY, SOWN_ECONOMY, OPEN_FIELD_ECONOMY))
            result.put(PREFIX + "isolated-3" + economy, new Selection(List.of(0, 2, 3), OptionalInt.empty(), 30, Scenario.ISOLATED));
        // The same rules in a world none of them was tuned on.
        for (var economy : List.of(CHOICE_ECONOMY, REST_ECONOMY, NIGHT_ECONOMY, SOWN_ECONOMY, OPEN_FIELD_ECONOMY)) result.put(PREFIX + "seed141-isolated-3" + economy,
                new Selection("seed141-three", List.of(0, 1, 2), OptionalInt.empty(), 30, Scenario.ISOLATED));
        // The same two worlds with towns that know each other's market. Nothing else differs, so a run shows what trade changes.
        result.put(PREFIX + "neighbours-3" + OPEN_FIELD_ECONOMY, new Selection(List.of(0, 2, 3), OptionalInt.empty(), 30, Scenario.NEIGHBOURS));
        result.put(PREFIX + "seed141-neighbours-3" + OPEN_FIELD_ECONOMY,
                new Selection("seed141-three", List.of(0, 1, 2), OptionalInt.empty(), 30, Scenario.NEIGHBOURS));
        for (int site = 2; site <= 10; site++) {
            result.put(PREFIX + "control-" + site, new Selection(List.of(site - 1), OptionalInt.of(site)));
            result.put(PREFIX + "control-" + site + ECONOMY, new Selection(List.of(site - 1), OptionalInt.of(site)));
            result.put(PREFIX + "control-" + site + CLEARING_ECONOMY, new Selection(List.of(site - 1), OptionalInt.of(site)));
            result.put(PREFIX + "control-" + site + CREW_ECONOMY, new Selection(List.of(site - 1), OptionalInt.of(site)));
            result.put(PREFIX + "control-" + site + CHOICE_ECONOMY, new Selection(List.of(site - 1), OptionalInt.of(site)));
            result.put(PREFIX + "control-" + site + REST_ECONOMY, new Selection(List.of(site - 1), OptionalInt.of(site)));
            result.put(PREFIX + "control-" + site + NIGHT_ECONOMY, new Selection(List.of(site - 1), OptionalInt.of(site)));
            result.put(PREFIX + "control-" + site + SOWN_ECONOMY, new Selection(List.of(site - 1), OptionalInt.of(site)));
            result.put(PREFIX + "control-" + site + OPEN_FIELD_ECONOMY, new Selection(List.of(site - 1), OptionalInt.of(site)));
            result.put(PREFIX + "isolated-control-" + site, new Selection(List.of(site - 1), OptionalInt.of(site), 30, Scenario.ISOLATED));
        }
        result.put(PREFIX + "linked-five", new Selection(IntStream.range(0,5).boxed().toList(),OptionalInt.empty(),30,Scenario.LINKED));
        result.put(PREFIX + "dense-five", new Selection(IntStream.range(0,5).boxed().toList(),OptionalInt.empty(),30,Scenario.DENSE));
        // The full mesh across the first five sites exhausts the native survey run budget.
        // Keep both topologies on the same shorter corridors with the original survey width.
        var localSites = List.of(2, 3, 4, 5, 8);
        result.put(PREFIX + "local-linked-five", new Selection(localSites, OptionalInt.empty(), 30, Scenario.LINKED));
        result.put(PREFIX + "local-dense-five", new Selection(localSites, OptionalInt.empty(), 30, Scenario.DENSE));
        result.put(PREFIX + "large-forty", new Selection(List.of(0),OptionalInt.empty(),40,Scenario.LARGE));
        result.put(PREFIX + "split-forty", new Selection(List.of(0,1),OptionalInt.empty(),20,Scenario.SPLIT));
        result.put(PREFIX + "overloaded-five", new Selection(List.of(0,1,2,3,8),OptionalInt.empty(),30,Scenario.OVERLOADED));
        result.put(PREFIX + "overload-control-five", new Selection(List.of(0,1,2,3,8),OptionalInt.empty(),30,Scenario.OVERLOAD_CONTROL));
        result.put(PREFIX + "stress-thirty", new Selection(IntStream.range(0,30).boxed().toList(),OptionalInt.empty(),30,Scenario.STRESS));
        return Map.copyOf(result);
    }

    static FrontierRuleset find(FrontierRuleset base, String id) {
        var selection = SELECTIONS.get(id);
        if (selection == null) return null;
        return INSTALLED.computeIfAbsent(id, name -> create(base, name, selection));
    }

    private static FrontierRuleset create(FrontierRuleset base, String id, Selection selection) {
        var template = NaturalWorldDescription.installed(selection.world());
        var previous = template.layout();
        var geography = selection.scenario() == Scenario.STRESS ? FrontierWorldLayout.scale() : previous;
        var positions = new ArrayList<BlockPosition>();
        var names = new ArrayList<String>();
        var styles = new HashMap<SubjectId, BuildingStyleId>();
        for (int source : selection.sites()) {
            var target = new SubjectId("settlement:" + (positions.size() + 1));
            int styleSource = selection.scenario() == Scenario.STRESS ? source % Math.min(10, previous.settlements().size()) : source;
            var reference = new SubjectId("settlement:" + (styleSource + 1));
            positions.add(geography.settlements().get(source));
            names.add(geography.settlementNames().get(source));
            styles.put(target, previous.settlementStyles().get(reference));
        }
        var layout = new FrontierWorldLayout(geography.bounds(), positions, names,
                FrontierWorldLayout.Roads.LOCAL_ACCESS, Optional.of(Set.of()), previous.terrain(),
                previous.productionSites(), styles);
        var old = template.genesis();
        var survey = old.natural().orElseThrow();
        boolean stress = selection.scenario() == Scenario.STRESS;
        // All thirty settlement patches and both hives must fit the existing terrain limit.
        int radius = stress ? STRESS_SETTLEMENT_SURVEY_RADIUS : survey.settlementSurveyRadius();
        int maximumChunks = stress ? SurveyedTerrain.MAX_TILES : survey.maximumChunks();
        var policy = new WorldGenesisSpec.NaturalPreparation(survey.seed(), radius,
                survey.hiveSurveyRadius(), survey.routeCorridorHalfWidth(), maximumChunks, 32,
                survey.landParcelChunks(), survey.sitePreparation(), connections(selection));
        var genesis = new WorldGenesisSpec(old.provider(), old.worksites(), old.hiveAnchors(),
                Optional.of(policy), old.streetExtent(), OptionalInt.of(selection.population()));
        var natural = NaturalWorldProfile.createSelected(base, new NaturalWorldDescription(layout, genesis), id + "-base");
        var templateStocks = base.initialSettlementStocks().stream()
                .filter(stock -> stock.settlementId().equals(new SubjectId("settlement:1")))
                .filter(stock -> base.residentLife().foods().find(stock.itemKind()).isEmpty()).toList();
        var stocks = new ArrayList<InitialSettlementStock>();
        for (int i = 0; i < positions.size(); i++) {
            var home = new SubjectId("settlement:" + (i + 1));
            var opening = new LinkedHashMap<String,Integer>();
            var selectedStocks = selection.scenario() == Scenario.STRESS ? templateStocks.stream().limit(1).toList() : templateStocks;
            for (var stock : selectedStocks) {
                int quantity = switch (selection.scenario()) {
                    case LARGE -> Math.multiplyExact(stock.quantity() * 2 / 3, 2);
                    case SPLIT -> stock.quantity() * 2 / 3;
                    default -> stock.quantity();
                };
                if (quantity > 0) opening.put(stock.itemKind(), quantity);
            }
            // Only these explicitly named diagnostic inputs redistribute the
            // opening pantry to exercise supply, market and workload pressure.
            int bread = switch (selection.scenario()) {
                case LINKED, DENSE -> i < 2 ? 384 : 0;
                case OVERLOADED -> i == 4 ? 0 : 384;
                case OVERLOAD_CONTROL -> 384;
                default -> 2 * selection.population();
            };
            if (bread > 0) opening.put("minecraft:bread", bread);
            if ((selection.scenario() == Scenario.LINKED || selection.scenario() == Scenario.DENSE) && i < 2) {
                opening.merge("minecraft:wheat", 128, Math::addExact);
                opening.merge("minecraft:oak_planks", 128, Math::addExact);
            }
            opening.forEach((item, quantity) -> stocks.add(new InitialSettlementStock(home, item, quantity)));
        }
        var tools = GrayboxToolProduction.renewableTools(natural, id, stocks);
        if (id.endsWith(CLEARING_ECONOMY) || id.endsWith(CREW_ECONOMY) || id.endsWith(CHOICE_ECONOMY) || id.endsWith(REST_ECONOMY) || id.endsWith(NIGHT_ECONOMY) || id.endsWith(SOWN_ECONOMY) || id.endsWith(OPEN_FIELD_ECONOMY)) {
            var clearing = FrontierRulesets.withFoliageClearing(
                    FrontierRulesets.withSettlementEconomy(tools, id, new SubjectId("settlement:1"), selection.population()), id);
            if (id.endsWith(CLEARING_ECONOMY)) return clearing;
            var crews = FrontierRulesets.withWorkedThroughShifts(clearing, id);
            if (id.endsWith(CREW_ECONOMY)) return crews;
            var chosen = FrontierRulesets.withCommonWork(crews, id);
            for (int home = 2; home <= positions.size(); home++)
                chosen = FoundingSupplies.forParty(chosen, id, new SubjectId("settlement:" + home), selection.population());
            if (id.endsWith(CHOICE_ECONOMY)) return chosen;
            var rested = FrontierRulesets.withRest(chosen, id);
            if (id.endsWith(REST_ECONOMY)) return rested;
            var night = FrontierRulesets.withNightPeople(rested, id);
            if (id.endsWith(NIGHT_ECONOMY)) return night;
            var sown = FrontierRulesets.withSownFields(night, id);
            return id.endsWith(SOWN_ECONOMY) ? sown : FrontierRulesets.withOpenFields(sown, id);
        }
        return id.endsWith(ECONOMY) ? FrontierRulesets.withSettlementEconomy(tools, id, new SubjectId("settlement:1"), selection.population()) : tools;
    }

    /** Named isolated diagnostics have no remote market addresses. Linked
     * diagnostics mirror their surveyed edges; ordinary and historical fixture
     * rulesets retain their declared public knowledge. */
    static boolean initialMarketPeer(FrontierBootstrap bootstrap, Settlement left, Settlement right) {
        var selection = SELECTIONS.get(bootstrap.ruleset().id());
        if (selection == null) return true;
        return switch (selection.scenario()) {
            case ISOLATED, LARGE, SPLIT, OVERLOADED, OVERLOAD_CONTROL, STRESS -> false;
            case LINKED -> Math.abs(bootstrap.settlements().indexOf(left) - bootstrap.settlements().indexOf(right)) == 1;
            case INDEPENDENT, NEIGHBOURS, DENSE -> true;
        };
    }

    private static List<NaturalSettlementNetwork.Link> connections(Selection selection) {
        var links = new ArrayList<NaturalSettlementNetwork.Link>();
        for (int a = 0; a < selection.sites().size(); a++) {
            if (selection.scenario() == Scenario.LINKED && a + 1 < selection.sites().size())
                links.add(new NaturalSettlementNetwork.Link(a, a + 1));
            if (selection.scenario() == Scenario.DENSE)
                for (int b = a + 1; b < selection.sites().size(); b++) links.add(new NaturalSettlementNetwork.Link(a, b));
        }
        return List.copyOf(links);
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
