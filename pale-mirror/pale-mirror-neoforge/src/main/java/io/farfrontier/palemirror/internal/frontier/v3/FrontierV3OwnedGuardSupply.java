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
    private FrontierWorldState geometry;
    private GuardDuty preparingDuty;
    private ActorActuationFacts departure;
    FrontierV3OwnedGuardSupply(Runnable ready) { planning = new FrontierV3OwnedSupplyPlanning(ready); }
    Result advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        var duty = input.duty();
        // Read publications, including our own geometry replies, are not a new
        // supply intent. Preserve the cursor while the held departure is current.
        if (geometry == null || geometry.bootstrap() != input.geometry().bootstrap() || !duty.equals(preparingDuty) || !input.body().equals(departure)) {
            clear(); geometry = input.geometry(); preparingDuty = duty; departure = input.body();
        }
        var captured = geometry;
        var result = planning.advanceAssigned(environment, new FrontierV3OwnedSupplyPlanning.Input(captured, duty.home(), duty.execution(),
                GuardDuty.Phase.RESUPPLYING.wireTag(), duty.revision() + 1, GuardAmmunition.accountId(duty), GuardAmmunition.ARROW,
                input.body(), input.read(), input.sources(),
                current -> KnownPedestrianRouteKnowledge.forPublicJourney(current, duty.home(), List.of()).forProfile(input.body().location().navigationProfile()),
                input.loadSize(), 1, Set.of(), Optional.empty()), tick);
        return new Result(result.selected().map(value -> new GuardRecruitmentEvent.SupplySelected(duty.id(), duty.revision(),
                new RangedSupply(duty.execution(), duty.method(), duty.home(), value.order(), Optional.empty()), value.endpoint())), result.gate());
    }
    void clear() { planning.clear(); geometry = null; preparingDuty = null; departure = null; }
}
