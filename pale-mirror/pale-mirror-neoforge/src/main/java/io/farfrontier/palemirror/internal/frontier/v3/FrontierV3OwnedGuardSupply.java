package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.RangedSupply;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.util.*;

/** Guard-specific selection consequence over the common sliced carried-supply planner. */
final class FrontierV3OwnedGuardSupply {
    record Input(FrontierWorldState geometry, GuardDuty duty, ActorActuationFacts body, PersistentResourceStock.Indexed read,
            Map<SubjectId,ResourceStockGenesis.Source> sources, int loadSize) { }
    record Result(Optional<GuardRecruitmentEvent.SupplySelected> selected, String gate) { }
    private final FrontierV3OwnedSupplyPlanning planning;
    FrontierV3OwnedGuardSupply(Runnable ready) { planning = new FrontierV3OwnedSupplyPlanning(ready); }
    Result advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        var duty = input.duty();
        var result = planning.advance(environment, new FrontierV3OwnedSupplyPlanning.Input(input.geometry(), duty.home(), duty.execution(),
                GuardDuty.Phase.RESUPPLYING.wireTag(), duty.revision() + 1, GuardAmmunition.accountId(duty), GuardAmmunition.ARROW,
                input.body(), input.read(), input.sources(),
                () -> KnownPedestrianRouteKnowledge.forPublicJourney(input.geometry(), duty.home(), List.of()).forProfile(input.body().location().navigationProfile()), input.loadSize(), 1, Set.of(), Optional.empty()), tick);
        return new Result(result.selected().map(value -> new GuardRecruitmentEvent.SupplySelected(duty.id(), duty.revision(),
                new RangedSupply(duty.execution(), duty.method(), duty.home(), value.order(), Optional.empty()), value.endpoint())), result.gate());
    }
    void clear() { planning.clear(); }
}
