package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import java.util.function.ToLongFunction;

/** Hands the chosen batches of a product to all stations that can make it. The plan decides how much is made and only
 * asks that it fits its window, so it may put four days of bread into one oven and leave its neighbour cold. Among
 * equal stations a free one takes the next load. Totals, materials and fuel kinds stay as the plan chose them. */
final class StationSpread {
    private StationSpread() { }

    /** @param able stations that can make a recipe, by recipe
     *  @param occupied stations with other work of this plan or an order they already hold
     *  @param load batches of a recipe one station takes at once */
    static List<ProductionWorkplace> spread(List<ProductionWorkplace> selected, Map<String, ? extends Collection<SubjectId>> able,
            Set<SubjectId> occupied, ToLongFunction<String> load) {
        var result = new ArrayList<>(selected);
        for (var recipe : new TreeMap<>(able).entrySet()) {
            long full = load.applyAsLong(recipe.getKey());
            for (var station : recipe.getValue().stream().sorted(Comparator.comparing(SubjectId::value)).toList()) {
                if (occupied.contains(station) || result.stream().anyMatch(work -> work.station().equals(station) && !same(work, recipe.getKey()))) continue;
                long held = result.stream().filter(work -> work.station().equals(station)).mapToLong(ProductionWorkplace::batches).sum();
                var donor = result.stream().filter(work -> same(work, recipe.getKey()) && !work.station().equals(station))
                        .max(Comparator.comparingLong(ProductionWorkplace::batches).thenComparing(work -> work.station().value(), Comparator.reverseOrder())).orElse(null);
                if (donor == null) continue;
                long moved = Math.min(full - held, donor.batches() - full);
                // A small remainder is not worth another fire.
                if (moved < 1 || held + moved < (full + 1) / 2) continue;
                result.set(result.indexOf(donor), part(donor, donor.station(), donor.batches() - moved, false));
                var share = part(donor, station, moved, true);
                int own = -1; for (int i = 0; i < result.size(); i++) if (result.get(i).station().equals(station)) own = i;
                if (own < 0) result.add(share); else result.set(own, join(result.get(own), share));
            }
        }
        return List.copyOf(result);
    }
    private static boolean same(ProductionWorkplace work, String recipe) {
        return work.recipe().equals(recipe) && work.maintenanceTarget().isEmpty();
    }
    private static ProductionWorkplace part(ProductionWorkplace whole, SubjectId station, long batches, boolean moved) {
        var materials = new TreeMap<String, Long>(); var fuels = new TreeMap<String, Long>();
        whole.materials().forEach((item, count) -> materials.put(item, count / whole.batches() * batches));
        // Every fire keeps its kind of fuel, down to the last piece.
        whole.fuels().forEach((item, count) -> fuels.put(item, Math.max(1, moved ? Math.ceilDiv(Math.multiplyExact(count, batches), whole.batches())
                : Math.multiplyExact(count, batches) / whole.batches())));
        return new ProductionWorkplace(station, whole.recipe(), batches, materials, fuels);
    }
    private static ProductionWorkplace join(ProductionWorkplace own, ProductionWorkplace share) {
        var materials = new TreeMap<>(own.materials()); share.materials().forEach((item, count) -> materials.merge(item, count, Math::addExact));
        var fuels = new TreeMap<>(own.fuels()); share.fuels().forEach((item, count) -> fuels.merge(item, count, Math::addExact));
        return new ProductionWorkplace(own.station(), own.recipe(), own.batches() + share.batches(), materials, fuels);
    }
}
