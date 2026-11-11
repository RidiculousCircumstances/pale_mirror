package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Active machines prepare fuel policy on their settlement actor. Native effects
 * and current processing clocks stay with the station's exact owners. Idle
 * automatic admission remains a separate, not-yet-migrated branch. */
final class ProductionStationReviewAdvice {
    private ProductionStationReviewAdvice() { }

    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,
            ScheduledAction action, SimInstant at) {
        if (!ProductionStationProcessModule.review(action.subject(), action.dueAt().ticks()).equals(action)
                || at.compareTo(action.dueAt()) < 0) throw new IllegalArgumentException("foreign or future station review");
        var machine = snapshot.productionStations().machines().get(action.subject());
        if (machine == null || machine.operation().isEmpty()) return Optional.empty();
        var record = ProductionStationEnergy.record(snapshot, action.subject());
        if (snapshot.inventory().surfaces().get(record.id()).status() == ContainerSurfaceStatus.RETIRED) return Optional.empty();
        var home = FrontierWorldStateSupport.structureSettlement(snapshot.bootstrap(), record.productionStation().orElseThrow().facilityId());
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home);
        return Optional.of(ScheduledAdvisory.owned(owner, () -> {
            var inputs = ProductionStationInputs.capture(snapshot, action.subject());
            boolean eligible = ProductionStationEnergy.choiceEligible(snapshot, action.subject(), at.ticks());
            var fuel = ProductionStationEnergy.next(snapshot, action.subject(), at.ticks());
            var participant = snapshot.companies().goodsTrade().participants().participants().get(record.ownerId());
            var valuation = fuel.map(ignored -> GoodsResourceValuation.inputs(snapshot, participant));
            long usefulTicks = fuel.isEmpty() ? 0 : StationFuelDemandComposition.activeBurnTicks(snapshot, record.productionStation().orElseThrow(), at.ticks());
            return new ScheduledAdvisory.Completion<>() {
                private String rejection = "NONE";
                @Override public String rejectionReason() { return rejection; }
                private Optional<ScheduledPreparation> reject(String reason) { rejection = reason; return Optional.empty(); }
                @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current, SimInstant now) {
                    rejection = "NONE";
                    if (now.compareTo(at) < 0) return reject("STATION_TIME");
                    if (!inputs.matches(current)) return reject("STATION_INPUTS");
                    if (eligible != ProductionStationEnergy.choiceEligible(current, action.subject(), now.ticks())) return reject("STATION_ENERGY_WINDOW");
                    if (fuel.isPresent()) {
                        var freshParticipant = current.companies().goodsTrade().participants().participants().get(record.ownerId());
                        if (freshParticipant == null || !valuation.orElseThrow().equals(GoodsResourceValuation.inputs(current, freshParticipant)))
                            return reject("STATION_FUEL_VALUATION");
                        if (usefulTicks != StationFuelDemandComposition.activeBurnTicks(current, record.productionStation().orElseThrow(), now.ticks()))
                            return reject("STATION_FUEL_WORK_WINDOW");
                    }
                    var freshFuel = fuel.flatMap(selected -> ProductionStationEnergy.selected(current, action.subject(), selected.itemKind(), now.ticks()));
                    if (fuel.isPresent() && freshFuel.isEmpty()) return reject("STATION_FUEL_PORTION");
                    return Optional.of(new ScheduledPreparation.Ready(() -> ProductionStationProcessModule.active(current, action, now, freshFuel)));
                }
            };
        }));
    }
}
