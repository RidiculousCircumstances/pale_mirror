package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** What becomes of the saplings a town brings home. The place of a grove tree is an ordinary owned source, so growth,
 * display, loss and felling need nothing new. The stock of saplings is read from the trees themselves. */
public final class GrovePlanting {
    private GrovePlanting() { }

    /** Saplings gathered from every felled crown less those already set. */
    public static Map<String, Integer> saplings(ForestryRules.Replanting rules, ForestryOwnerState state) {
        var stock = new TreeMap<String, Integer>();
        for (var source : state.sources().values()) {
            var tree = source.tree().declaration(); long first = tree.inGrove() ? 2 : 1, last = source.tree().felled() ? tree.generation() : tree.generation() - 1;
            long found = -(tree.generation() - 1 + (source.ripeAt().isPresent() ? 1 : 0)) * tree.roots().size();
            for (long generation = first; generation <= last; generation++) found += rules.saplings(tree, generation);
            if (found != 0) stock.merge(tree.species(), Math.toIntExact(found), Integer::sum);
        }
        state.jobs().values().forEach(job -> job.planting().ifPresent(planting -> planting.trees().forEach(id ->
                stock.merge(state.sources().get(id).tree().declaration().species(), -1, Integer::sum))));
        stock.values().removeIf(count -> count <= 0);
        return stock;
    }
    /** An admitted grove place with nothing on it. */
    static boolean vacant(ForestryOwnerState.Source source) {
        return source.tree().declaration().inGrove() && source.tree().felled() && source.ripeAt().isEmpty();
    }
    private static boolean ready(ForestryOwnerState.Source source) {
        return vacant(source) && source.surface().filter(image -> image.loading().isEmpty()).isPresent();
    }
    private static TreeId id(ForestryOwnerState state, BlockPosition place) {
        return new TreeId(UUID.nameUUIDFromBytes((state.owner().subject().value() + "/grove/" + place.x() + "/" + place.z()).getBytes(StandardCharsets.UTF_8)));
    }

    /** The next place to ask the land owner for, while the town holds more saplings than places for them. */
    public static Optional<ForestryOwnerState.Pending> opening(FrontierBootstrap bootstrap, ForestryOwnerState state, SiteUseState rights) {
        var rules = bootstrap.ruleset().forestry().replanting().orElse(null);
        if (rules == null || rules.grove().isEmpty() || state.pending().isPresent()) return Optional.empty();
        var home = state.owner().subject(); var plots = HusbandryGround.of(bootstrap).plots(home);
        BlockPosition place = null; SiteUseState.Area area = null;
        for (var plot : plots) for (var candidate : plot.places()) if (place == null && !state.sources().containsKey(id(state, candidate))) {
            area = rights.candidate(home, SiteUseState.Kind.FORESTRY, candidate).orElse(null);
            if (area != null) place = candidate;
        }
        if (place == null) return Optional.empty();
        var spare = new TreeMap<>(saplings(rules, state));
        state.sources().values().stream().filter(GrovePlanting::vacant).forEach(source -> spare.merge(source.tree().declaration().species(), -1, Integer::sum));
        // A wide trunk needs four saplings in a square; a grove keeps to trees that grow from one.
        var logs = new TreeMap<String, BlockExtraction.Block>();
        state.sources().values().stream().map(source -> source.tree().declaration()).filter(tree -> tree.roots().size() == 1)
                .sorted(Comparator.comparing(TreeDescriptor::id)).forEach(tree -> logs.putIfAbsent(tree.species(), tree.logs().block(tree.logs().indexOf(tree.origin(), tree.origin()))));
        var species = spare.entrySet().stream().filter(entry -> entry.getValue() > 0 && logs.containsKey(entry.getKey()))
                .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.<String, Integer>comparingByKey().reversed()));
        if (species.isEmpty()) return Optional.empty();
        var grove = rules.grove().orElseThrow(); var id = id(state, place); var trunk = new HashMap<BlockPosition, BlockExtraction.Block>();
        int height = grove.trunk() + new SplittableRandom(id.value().getLeastSignificantBits()).nextInt(grove.spread() + 1);
        for (int rise = 0; rise < height; rise++) trunk.put(place.offset(0, rise, 0), logs.get(species.orElseThrow().getKey()));
        var tree = new TreeDescriptor(id, 1, TreeDescriptor.GROVE, species.orElseThrow().getKey(), place, TreeBlocks.capture(place, trunk));
        return Optional.of(new ForestryOwnerState.Pending(tree, new SiteUseState.Operation(SiteUseState.Kind.FORESTRY, area.id()), area));
    }

    /** The nearest plot that can be filled in one visit. */
    public static Optional<ForestryJob.Planting> next(FrontierBootstrap bootstrap, ForestryOwnerState state, SurfaceAnchor from,
            Set<TimberWorkSelection.TreeContact> rejected, long tick) {
        var rules = bootstrap.ruleset().forestry().replanting().orElse(null);
        if (rules == null || rules.grove().isEmpty()) return Optional.empty();
        var busy = new HashSet<TreeId>();
        state.jobs().values().forEach(job -> { job.work().ifPresent(work -> busy.add(work.felling().tree().id())); job.planting().ifPresent(planting -> busy.addAll(planting.trees())); });
        var plots = HusbandryGround.of(bootstrap).plots(state.owner().subject()).stream()
                .sorted(Comparator.comparingLong(plot -> plot.station().support().manhattanDistance(from.support()))).toList();
        Map<String, Integer> stock = null;
        for (var plot : plots) {
            var trees = new ArrayList<TreeId>(); boolean whole = true; var needed = new HashMap<String, Integer>();
            for (var place : plot.places()) {
                var id = id(state, place); var source = state.sources().get(id);
                // One walk fills the plot: places still being asked for, cut or planted by a colleague come first.
                if (source == null || busy.contains(id) || vacant(source) && !ready(source)) { whole = false; break; }
                if (vacant(source) && !rejected.contains(new TimberWorkSelection.TreeContact(id, plot.station()))) {
                    trees.add(id); needed.merge(source.tree().declaration().species(), 1, Integer::sum);
                }
            }
            if (!whole || trees.isEmpty()) continue;
            if (stock == null) stock = saplings(rules, state);
            var held = stock;
            if (needed.entrySet().stream().anyMatch(entry -> held.getOrDefault(entry.getKey(), 0) < entry.getValue())) continue;
            return Optional.of(new ForestryJob.Planting(trees, plot.station(),
                    WorkProgress.pending(Math.multiplyExact((long) rules.workUnits(), trees.size()), tick), rules.growthTicks()));
        }
        return Optional.empty();
    }
}
