package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.*;
import java.util.*;

/** Declared stock targets and complete upstream recipe dependencies. */
final class AttendedStockReserveSupply implements ReserveSupplyPort {
    public Key key() { return Key.ATTENDED_STOCK; }
    public Facts read(FrontierWorldState state, SubjectId home) {
        var needs = new TreeMap<String, Need>(); var flows = new ArrayList<Flow>(); var timing = new TreeMap<String, Timing>();
        var selected = new TreeMap<String, Option>();
        var participant = state.companies().goodsTrade().participants().participants().get(home);
        for (var policy : state.bootstrap().ruleset().production().stockPolicies()) {
            var recipe = state.bootstrap().ruleset().production().require(policy.recipeId());
            if (AutomaticStationProduction.stations(state, home, recipe).isEmpty()) continue;
            needs.merge(recipe.product().itemKind(), new Need(Rate.ZERO, policy.outputReserve()),
                    (a,b)->new Need(Rate.ZERO,Math.max(a.immediate(),b.immediate())));
            var inputs = ProductionRecipeSupplyFlow.read(state.bootstrap().ruleset(), recipe);
            var cost = Rate.ZERO;
            for(var input:inputs.entrySet()) cost=cost.plus(input.getValue().times(Rate.of(
                    GoodsResourceValuation.replacement(state,participant,input.getKey(),0).raw(),1)));
            var option = new Option(policy,recipe,inputs,cost);
            selected.merge(recipe.product().itemKind(),option,(a,b)->a.compareTo(b)<=0?a:b);
        }
        // These are alternative ways to replenish one product, not simultaneous
        // upstream consumption. Reserve/economic expansion retains one selected flow.
        for(var option:selected.values()) {
            var recipe=option.recipe();var policy=option.policy();
            flows.add(new Flow(recipe.product().itemKind(), option.inputs()));
            long duration = state.bootstrap().ruleset().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits();
            timing.put(recipe.product().itemKind(), new Timing(duration * policy.maximumBatches(), TimingBasis.LOCAL_ESTIMATE));
        }
        return new Facts(needs, flows, timing);
    }
    private record Option(ProductionCatalog.StockPolicy policy,ProductionRecipe recipe,Map<String,Rate> inputs,Rate cost) implements Comparable<Option> {
        public int compareTo(Option other) {
            int price=cost.numerator().multiply(other.cost().denominator()).compareTo(other.cost().numerator().multiply(cost.denominator()));
            return price!=0 ? price : recipe.id().value().compareTo(other.recipe().id().value());
        }
    }
}
