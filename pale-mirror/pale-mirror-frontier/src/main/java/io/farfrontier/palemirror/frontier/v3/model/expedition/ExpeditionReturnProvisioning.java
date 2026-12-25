package io.farfrontier.palemirror.frontier.v3.model.expedition;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Remaining-trip demand at a supplier. Does not own stock, money or the group's movement. */
public final class ExpeditionReturnProvisioning {
    private ExpeditionReturnProvisioning() { }
    public record Member(SubjectId actor, ResidentNutrition nutrition, int metabolism, int personalFood) {
        public Member { Objects.requireNonNull(actor); Objects.requireNonNull(nutrition); if (metabolism < 1 || personalFood < 0) throw new IllegalArgumentException("invalid actual provisions participant"); }
    }
    /** Current participant facts supplied by independent owners; no inventory,
     * route or market is discovered by this common forecast. */
    public static Map<SubjectId, Integer> missing(List<Member> people, long duration, int shared, FoodCatalog.Food food, FrontierRuleset.ResidentLife life) {
        if (shared < 0 || duration < 0) throw new IllegalArgumentException("invalid remaining provisions horizon");
        var result = new LinkedHashMap<SubjectId, Integer>();
        for (var member : people) {
            int required = ExpeditionProvisioning.requiredFoodItems(duration, member.nutrition().satietyUnits(), member.metabolism(), food, life);
            int shortage = Math.max(0, required - member.personalFood()); int fromShared = Math.min(shared, shortage); shared -= fromShared;
            if (result.putIfAbsent(member.actor(), shortage - fromShared) != null) throw new IllegalArgumentException("duplicate provisions participant");
        }
        return Map.copyOf(result);
    }
    static Map<SubjectId, Integer> missing(FrontierWorldState state, TransportMission mission, long now) {
        if (mission.supplies().isEmpty()) return Map.of();
        var load = mission.supplies().orElseThrow(); var rules = state.bootstrap().ruleset();
        var food = rules.residentLife().foods().foods().get(load.foodKind());
        long duration = rules.expedition().plannedDuration(0, load.journey().returning().edges());
        int shared = ExpeditionSupplyAuthority.sharedFood(state, mission, load.foodKind());
        var people = new ArrayList<Member>();
        for (var member : state.unitGroups().groups().get(mission.groupId()).members()) {
            var resident = state.humanPopulation().resident(member.actorId());
            if (resident == null || state.actorLocations().get(member.actorId()).condition().status() != ActorLifeStatus.ALIVE) continue;
            var nutrition = state.humanPopulation().nutrition(member.actorId());
            long evaluatedAt = Math.max(now, nutrition.lastEvaluatedTick()); int metabolism = resident.characteristics().effectiveMetabolismPermille(evaluatedAt);
            people.add(new Member(member.actorId(), nutrition.accrueThrough(evaluatedAt, rules.residentLife(), metabolism), metabolism,
                    UnitInventory.available(state.inventory().fungibleResources(), member.actorId(), mission.organization().sponsor().id(), load.foodKind())));
        }
        return missing(people, duration, shared, food, rules.residentLife());
    }
}
