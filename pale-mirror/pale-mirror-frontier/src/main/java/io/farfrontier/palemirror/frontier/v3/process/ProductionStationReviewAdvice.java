package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Machine-owned admission, fuel preference and receipt waits. Publication
 * checks local facts and constructs current clocks, never repeats selection. */
final class ProductionStationReviewAdvice {
    private ProductionStationReviewAdvice() { }

    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,
            ScheduledAction action, SimInstant at) {
        if (!ProductionStationProcessModule.review(action.subject(), action.dueAt().ticks()).equals(action)
                || at.compareTo(action.dueAt()) < 0) throw new IllegalArgumentException("foreign or future station review");
        var machine = snapshot.productionStations().require(action.subject());
        var record = ProductionStationEnergy.record(snapshot, action.subject());
        var home = ProductionStationDirectory.settlement(snapshot.bootstrap(), record.productionStation().orElseThrow());
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home);
        return Optional.of(ScheduledAdvisory.owned(owner, () -> {
            var inputs = ProductionStationInputs.capture(snapshot, action.subject());
            boolean retired = inputs.surface().status() == ContainerSurfaceStatus.RETIRED;
            var wait = retired ? Optional.<ScheduledHold<FrontierWorldState>>empty() : ProductionStationProcessModule.operationWait(snapshot, action);
            if (wait.isPresent()) return new ScheduledAdvisory.Completion<FrontierWorldState>() {
                @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState current, SimInstant now) {
                    return now.compareTo(at) >= 0 && wait.orElseThrow().stillHeld().test(current)
                            ? Optional.of(new ScheduledWait<>(wait.orElseThrow(), () -> { })) : Optional.empty();
                }
                @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current, SimInstant now) { return Optional.empty(); }
                @Override public String rejectionReason() { return "STATION_WAIT_CHANGED"; }
            };
            boolean idle = machine.operation().isEmpty();
            Optional<AutomaticStationProduction.AdmissionInputs> admission = !retired && idle
                    ? Optional.of(AutomaticStationProduction.admissionInputs(snapshot, action.subject(), at.ticks())) : Optional.empty();
            var automatic = !retired && idle ? AutomaticStationProduction.offer(snapshot, action.subject(), at.ticks())
                    : Optional.<AutomaticStationProduction.Offer>empty();
            boolean eligible = !retired && !idle && ProductionStationEnergy.choiceEligible(snapshot, action.subject(), at.ticks());
            var fuel = !retired && !idle ? ProductionStationEnergy.next(snapshot, action.subject(), at.ticks())
                    : Optional.<ProductionStationFuelBurn>empty();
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
                    if (retired) return Optional.of(new ScheduledPreparation.Ready(() -> ProductionStationProcessModule.retire(action, machine.revision())));
                    if (idle) {
                        if (!admission.orElseThrow().equals(AutomaticStationProduction.admissionInputs(current, action.subject(), now.ticks())))
                            return reject("STATION_DEMAND_OR_INSTALLATION");
                        if (automatic.isPresent()) return Optional.of(new ScheduledPreparation.Ready(() ->
                                ProductionStationProcessModule.automatic(action, now, machine.revision(), automatic.orElseThrow())));
                        return Optional.of(new ScheduledPreparation.Ready(() -> ProductionStationProcessModule.active(current, action, now, Optional.empty())));
                    }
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
