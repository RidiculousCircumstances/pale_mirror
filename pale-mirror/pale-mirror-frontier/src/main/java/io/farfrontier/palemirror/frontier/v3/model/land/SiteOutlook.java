package io.farfrontier.palemirror.frontier.v3.model.land;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.util.*;

/** What the land around a new town offers, as the labour one log and one piece of coal cost there. It only divides a
 * start between them: a town goes on choosing by its own demand and its known sources. Derived from the founding survey
 * and never stored. */
public record SiteOutlook(long logTicks, long coalTicks) {
    private static final WorldViews<Map<SubjectId, SiteOutlook>> VIEWS = new WorldViews<>(SiteOutlook::read);
    private static final String CHARCOAL = "minecraft:charcoal", COAL = "minecraft:coal";
    /** Cells a miner opens for one that yields, and yields brought home at a time, as measured over four sites. */
    private static final int CELLS_PER_ORE_TENTHS = 24, ORES_PER_TRIP = 2;
    /** Nobody relies on one fuel alone. */
    private static final int LEAST_SHARE_PERMILLE = 200;

    public SiteOutlook {
        if (logTicks < 1 || coalTicks < 1) throw new IllegalArgumentException("labour costs time");
    }

    /** The declared fuel reserve of a town, in items; where the rules read the site, divided by labour. */
    public static Map<String, Long> fuelReserve(FrontierBootstrap bootstrap, SubjectId home, int residents) {
        var reserve = new TreeMap<String, Long>();
        bootstrap.ruleset().goodsTrade().supplyPlanning().fuelPerResident().forEach((fuel, count) -> reserve.put(fuel, Math.multiplyExact((long) count, residents)));
        if (!reserve.keySet().equals(Set.of(CHARCOAL, COAL)) || !reads(bootstrap)) return reserve;
        long total = reserve.values().stream().mapToLong(Long::longValue).sum();
        long charred = Math.ceilDiv(total * VIEWS.of(bootstrap).get(home).charcoalPermille(), 1000L);
        reserve.put(CHARCOAL, charred); reserve.put(COAL, total - charred);
        return reserve;
    }
    public static Optional<SiteOutlook> of(FrontierBootstrap bootstrap, SubjectId home) {
        return reads(bootstrap) ? Optional.of(VIEWS.of(bootstrap).get(home)) : Optional.empty();
    }
    private static boolean reads(FrontierBootstrap bootstrap) {
        return bootstrap.ruleset().labour().commonWork().filter(io.farfrontier.palemirror.frontier.v3.model.work.WorkRules::site).isPresent()
                && bootstrap.ruleset().forestry().replanting().flatMap(ForestryRules.Replanting::grove).isPresent()
                && bootstrap.ruleset().extraction().nativeSources().isPresent() && bootstrap.terrain().surveyedTerrain().isPresent();
    }
    /** The cheaper fuel gets the larger part; one charcoal in eight is burnt to char the rest. */
    int charcoalPermille() {
        long wood = Math.ceilDiv(logTicks * 9, 8L);
        return Math.clamp(1000 * coalTicks / (wood + coalTicks), LEAST_SHARE_PERMILLE, 1000 - LEAST_SHARE_PERMILLE);
    }

    private static Map<SubjectId, SiteOutlook> read(FrontierBootstrap bootstrap) {
        var rights = FrontierWorldState.initial(bootstrap).siteUses(); var result = new HashMap<SubjectId, SiteOutlook>();
        for (var home : bootstrap.settlements()) result.put(home.id(), new SiteOutlook(logs(bootstrap, home), coal(bootstrap, rights, home)));
        return Map.copyOf(result);
    }
    /** Chopping one log and its share of the walk to the wood of one growing period: wild trees first, then the town's own grove. */
    private static long logs(FrontierBootstrap bootstrap, Settlement home) {
        var rules = bootstrap.ruleset(); var grove = rules.forestry().replanting().flatMap(ForestryRules.Replanting::grove).orElseThrow();
        var survey = bootstrap.terrain().surveyedTerrain().orElseThrow(); int reach = grove.reach(), wanted = grove.plots() * 4;
        var walks = new ArrayList<Long>();
        for (int x = home.anchor().x() - reach; x <= home.anchor().x() + reach; x++) for (int z = home.anchor().z() - reach; z <= home.anchor().z() + reach; z++)
            if (trunk(survey, x, z)) walks.add(walk(home, x, z));
        Collections.sort(walks);
        long walk = 0;
        for (int tree = 0; tree < wanted; tree++) walk += tree < walks.size() ? Math.min(reach, walks.get(tree)) : reach;
        long chop = rules.workCatalog().require(rules.forestry().harvests().getFirst().outputItem(), WorkOperation.EXTRACT).workUnits();
        return chop + 2 * walk * TICKS_PER_BLOCK / wanted / Math.max(1, grove.trunk() + grove.spread() / 2);
    }
    /** Opening the rock around one piece of coal and its share of the walk to the nearest coal of the first survey. */
    private static long coal(FrontierBootstrap bootstrap, SiteUseState rights, Settlement home) {
        int wanted = 16;
        var walks = NativeMineralProspects.read(bootstrap, rights, home.id()).stream()
                .filter(prospect -> prospect.material().coldOutput().stream().anyMatch(output -> output.itemKind().equals(COAL)))
                .map(prospect -> walk(home, prospect.source().x(), prospect.source().z())).sorted().limit(wanted).toList();
        int far = bootstrap.ruleset().extraction().nativeSources().orElseThrow().prospectRadius();
        long walk = walks.stream().mapToLong(Long::longValue).sum() + (long) (wanted - walks.size()) * far;
        long dig = bootstrap.ruleset().workCatalog().require("minecraft:coal_ore", WorkOperation.EXTRACT).workUnits();
        return dig * CELLS_PER_ORE_TENTHS / 10 + 2 * walk * TICKS_PER_BLOCK / wanted / ORES_PER_TRIP;
    }
    private static final int TICKS_PER_BLOCK = 11;
    private static long walk(Settlement home, int x, int z) { return Math.abs((long) x - home.anchor().x()) + Math.abs((long) z - home.anchor().z()); }
    private static boolean trunk(WorldTerrainSurvey survey, int x, int z) {
        var ground = survey.groundAt(x, z);
        return ground.isPresent() && survey.cellAt(new BlockPosition(x, ground.getAsInt() + 1, z)).flatMap(cell -> cell.observedState())
                .filter(block -> block.kind().endsWith("_log")).isPresent();
    }
}
