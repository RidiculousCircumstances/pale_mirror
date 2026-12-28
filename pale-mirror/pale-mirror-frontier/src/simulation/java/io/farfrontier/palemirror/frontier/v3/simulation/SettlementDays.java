package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Reads published owners at a day boundary. It checks what no single owner
 * can check alone and never changes a state. */
final class SettlementDays {
    /** Uses left in all tools of a shape before they need a repair. */
    private static final List<String> TOOLS = List.of("hoe", "axe", "pickaxe");
    private final SettlementOpening opening;
    private final SettlementAdmission owners;
    private final StringBuilder rows = new StringBuilder(
            "day,tick,living,hungry,meals,busy,foodStored,wheat,planks,logs,fuel,breadProduced,tools,wornTools,openDeliveries,hoeWear,axeWear,pickaxeWear\n");
    private final Map<String, Command> commands = new TreeMap<>();
    private record Command(String owner, String handler, long firstTick, long lastTick, long count) { }

    SettlementDays(SettlementOpening opening, SettlementAdmission owners) {
        this.opening = opening;
        this.owners = owners;
    }

    void command(String kind, String owner, String handler, long tick) {
        commands.merge(kind, new Command(owner, handler, tick, tick, 1),
                (old, next) -> new Command(old.owner(), old.handler(), old.firstTick(), tick, old.count() + 1));
    }

    /** Every admitted step needs an executing owner in this host; otherwise the run is incomplete here. */
    void admitted(SettlementProductionPlan plan, OwnedProductionDemand.Result demand, long tick) {
        var recipes = opening.state.world.ruleset().production();
        for (var step : plan.steps()) {
            var recipe = recipes.require(step.recipe());
            if (opening.stations.values().stream().noneMatch(station -> station.owner().equals(step.producer())))
                throw new UnsupportedOperationException("no station host for " + step.recipe().value() + " owner=" + step.producer() + " tick=" + tick);
            command("station/" + recipe.processingMode() + "/" + recipe.outcome().getClass().getSimpleName() + "/" + step.phase() + "/" + step.recipe().value(),
                    step.producer().subject().value(), "SettlementWorkshops", tick);
        }
        for (var source : plan.sourceRequests()) {
            var kind = source.witness().producer().kind();
            var handler = switch (kind) {
                case FORESTRY -> "SettlementCut";
                case CULTIVATION -> "SettlementFieldJob";
                case EXTRACTION -> "SettlementDig";
                default -> throw new UnsupportedOperationException("no source host for " + kind + " request=" + source.id().value() + " tick=" + tick);
            };
            command("source/" + kind, source.witness().producer().subject().value(), handler, tick);
        }
        if (!demand.exportOrders().isEmpty() || !demand.sourcingSelections().isEmpty())
            throw new UnsupportedOperationException("trade orders have no host in a single settlement, tick=" + tick);
    }

    private int stored(Map<String, Integer> stock, String... kinds) {
        return Arrays.stream(kinds).mapToInt(kind -> stock.getOrDefault(kind, 0)).sum();
    }

    /** Towns fell whatever grows nearby, so wood is counted over every species. */
    private int wood(Map<String, Integer> stock, String suffix) {
        return stock.entrySet().stream().filter(entry -> entry.getKey().endsWith(suffix)).mapToInt(Map.Entry::getValue).sum();
    }

    void close(long tick, long day) {
        owners.book().balance(owners.stock());
        var household = opening.population.view();
        var life = opening.state.world.ruleset().residentLife();
        var slots = new HashMap<InventoryCustody, SubjectId>();
        int tools = 0, worn = 0, busy = 0, hungry = 0, living = 0;
        long meals = 0;
        var wear = new HashMap<String, Integer>();
        for (var entry : opening.tools.entrySet()) {
            var item = entry.getValue();
            var held = item.currentItem().orElse(null);
            if (held == null) continue;
            tools++;
            if (held.condition().damage() > 0) worn++;
            int left = opening.state.world.ruleset().tools().require(held.itemKind()).usableWear(held.condition(), 1);
            for (var shape : TOOLS) if (held.itemKind().endsWith("_" + shape)) wear.merge(shape, left, Math::addExact);
            if (held.custody() instanceof InventoryCustody.ContainerSlot && slots.putIfAbsent(held.custody(), entry.getKey()) != null)
                throw new IllegalStateException("two exact tools share " + held.custody() + " at " + tick);
        }
        for (var entry : opening.authorities.entrySet()) {
            var id = entry.getKey();
            var member = household.people().get(id);
            var authority = entry.getValue();
            if (authority.alive() && opening.bodies.get(id).body().location().condition().status() == ActorLifeStatus.ALIVE) living++;
            if (authority.current().isPresent()) busy++;
            if (member.nutrition().wantsFood(life)) hungry++;
            meals += member.mealsConsumed();
            boolean courier = opening.logistics.jobs().containsKey(id);
            // A meal pauses a delivery and the courier keeps the load. A station appointment shares the household record with a meal.
            if (member.production().isPresent() && (member.meal().isPresent() || courier))
                throw new IllegalStateException("resident holds incompatible appointments " + id + " at " + tick);
        }
        var totals = new TreeMap<String, Integer>();
        owners.stock().resources().lots().values().forEach(lot -> totals.merge(lot.itemKind(), lot.quantity(), Math::addExact));
        rows.append(day).append(',').append(tick).append(',').append(living).append(',').append(hungry).append(',').append(meals).append(',')
                .append(busy).append(',').append(stored(totals, "minecraft:bread")).append(',').append(stored(totals, "minecraft:wheat")).append(',')
                .append(wood(totals, "_planks")).append(',').append(wood(totals, "_log")).append(',')
                .append(stored(totals, "minecraft:coal", "minecraft:charcoal")).append(',').append(owners.book().produced("minecraft:bread")).append(',')
                .append(tools).append(',').append(worn).append(',').append(opening.logistics.jobs().size());
        for (var shape : TOOLS) rows.append(',').append(wear.getOrDefault(shape, 0));
        rows.append('\n');
    }

    String table() { return rows.toString(); }
    Map<String, ?> commands() { return Collections.unmodifiableMap(commands); }
}
