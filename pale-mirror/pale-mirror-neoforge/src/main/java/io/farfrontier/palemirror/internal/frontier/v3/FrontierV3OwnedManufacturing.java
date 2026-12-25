package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.supply.EquipmentTimeline;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExchangePlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExportPlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPortfolioValue;
import io.farfrontier.palemirror.frontier.v3.model.economy.HouseholdServiceValuation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPortfolioChoice;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionRequirement;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionLayout;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentWearValuation;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing.Input;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeFelling;

/** Composition of domain work needs, over immutable independent-owner publications.
 * Called by existing preparation slices, never by a native mutation callback. */
final class FrontierV3OwnedManufacturing {
    static Map<String, Object> evidence(Input input, OwnedProductionDemand.Result result, ProductionForecast forecast) {
        Map<String,Object> evidence = Map.of();
            if (Boolean.getBoolean("pale_mirror.frontier_v3.economy_analytics")) {
                try { evidence = FrontierV3ForecastEvidence.read(input, result, forecast); }
                catch (RuntimeException failure) {
                    io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_OBSERVATORY forecast evidence unavailable", failure);
                }
            }
        return evidence;
    }

    static List<ResourceConsumptionCommitment> activeConsumptions(FrontierV3SecurityOwners.Bindings bindings, SubjectId home) {
        var transport = bindings.transports().get(home).state().flatMap(TransportOwnerState::job);
        if (transport.isPresent()) return switch (transport.orElseThrow().phase()) {
            case CANCELLING, RELEASING, COMPLETE, LOST -> List.of();
            default -> transport.orElseThrow().consumption().stream().toList();
        };
        // Preserve the same intent between the buyer's accepted contract and
        // publication by transport. Neither publication grants stock or crew.
        return bindings.trades().values().stream().flatMap(value -> value.state().stream()).flatMap(value -> value.group().stream())
                .filter(value -> value.proposal().controller().subject().equals(home)
                    && (value.phase() == GroupTradeJob.Phase.RESERVING_TRANSPORT || value.phase() == GroupTradeJob.Phase.FUNDING
                        || value.phase() == GroupTradeJob.Phase.CONSENT || value.phase() == GroupTradeJob.Phase.DISPATCHING))
                .flatMap(value -> value.proposal().consumption().stream()).distinct().toList();
    }
    static List<TransportJob> activeOperations(FrontierV3SecurityOwners.Bindings bindings, SubjectId home) {
        var job = bindings.transports().get(home).state().flatMap(TransportOwnerState::job);
        if (job.isPresent()) return job.stream().filter(value -> value.phase() != TransportJob.Phase.COMPLETE
                && value.phase() != TransportJob.Phase.LOST).toList();
        return bindings.trades().values().stream().flatMap(value -> value.state().stream()).flatMap(value -> value.group().stream())
                .filter(value -> value.proposal().controller().subject().equals(home)
                        && (value.phase() == GroupTradeJob.Phase.RESERVING_TRANSPORT || value.phase() == GroupTradeJob.Phase.FUNDING
                            || value.phase() == GroupTradeJob.Phase.CONSENT || value.phase() == GroupTradeJob.Phase.DISPATCHING))
                .map(GroupTradeJob::proposal).toList();
    }
    record PeerSelectionRead(Map<SubjectId, List<SourcingMarket.Selection>> selections, int examined, int refreshed) { }
    static PeerSelectionRead peerSelections(FrontierV3SecurityOwners.Bindings bindings, SubjectId organizer, List<TradeMarketPricing.Offer> offers, long tick) {
        var result = new TreeMap<SubjectId, List<SourcingMarket.Selection>>();
        int examined = 0, refreshed = 0;
        for (var entry : bindings.economies().entrySet()) {
            var buyer = entry.getKey();
            if (buyer.equals(organizer)) continue;
            examined++;
            var assessment = entry.getValue().productionAssessmentForOrganizer(organizer);
            if (assessment.isEmpty()) continue;
            refreshed++;
            long cash = bindings.finance().state().map(value -> value.ledger().availableToReserve(buyer).raw()).orElse(0L);
            // A qualifying organizer still competes for the buyer's full cash ceiling.
            var selected = TradeMarketPricing.refreshForeignIntents(buyer, assessment.orElseThrow().sourcingSelections(), offers, cash, tick).stream()
                    .filter(value -> value.preparationGroup().filter(organizer::equals).isPresent()).toList();
            if (!selected.isEmpty()) result.put(buyer, selected);
        }
        return new PeerSelectionRead(Map.copyOf(result), examined, refreshed);
    }
    static Input capture(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings, SubjectId home, ResourceStockState stock,
            List<ContainerRecord> stores, SettlementActivityState activities, List<ProductionStationOwnerState> stations, List<ResidentProfile> living, long tick,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents) {
        var bodies = new HashMap<SubjectId, ActorBodyOwnerState>();
        var authorities = new HashMap<SubjectId, ResidentAuthorityState>();
        for (var worker : living) {
            var resident = residents.get(worker.id());
            if (resident == null) continue;
            resident.bodyView().ifPresent(view -> bodies.put(worker.id(), view.state()));
            resident.authorityView().ifPresent(view -> authorities.put(worker.id(), view.state()));
        }
        var blocked = SettlementManufacturing.mealObligations(activities, authorities);
        var pursuits = bindings.sourcePursuits(home, tick).stream().map(value -> value.execution().filter(execution -> blocked.contains(execution.actorId())).isPresent()
                ? new SourceProductionPursuit(value.source(), value.quantity(), value.execution(), value.actualUse(), value.preparation(), "SUSPENDED_MEAL") : value).toList();
        var courier = bindings.logistics().get(home);
        var trade = bindings.trades().get(home).state();
        var shipment = trade.flatMap(TradeOwnerState::group).flatMap(order -> bindings.transports()
                .get(order.proposal().controller().subject()).state()).flatMap(TransportOwnerState::job);
        return new Input(bootstrap, home, stock, stores, bindings.homeEquipment(home).stream().flatMap(value -> value.state().stream()).toList(), activities, stations, living, bindings.clinicals().get(home).state().orElseThrow(),
                bindings.economies().get(home).state().orElseThrow(), bindings.homes().get(home).view().orElseThrow().state(),
                Optional.ofNullable(bindings.cultivations().get(home)).flatMap(FrontierV3SecurityOwners.CultivationHandle::state),
                Optional.ofNullable(bindings.forestries().get(home)).flatMap(FrontierV3SecurityOwners.ForestryHandle::state),
                Optional.ofNullable(bindings.extractions().get(home)).flatMap(FrontierV3SecurityOwners.ExtractionHandle::state), tick,
                            trade.map(TradeOwnerState::incoming).orElse(Map.of()), bindings.landSurveys(),
                trade.map(state -> state.shipment(shipment, stock, tick)).orElse(TradeOwnerState.ShipmentOutlook.EMPTY),
                mineralOpportunities(bindings, home, tick), Input.baseWindow(bootstrap.ruleset()), bodies, pursuits, bindings.materialTransits(home),
                courier == null ? Map.of() : courier.state().map(state -> state.jobs()).orElse(Map.of()), blocked);
    }
    private static List<MiningSourceOpportunity> mineralOpportunities(FrontierV3SecurityOwners.Bindings bindings, SubjectId home, long tick) {
        var mine = bindings.extractions().get(home);
        if (mine == null || mine.state().isEmpty()) return List.of();
        return bindings.land().flatMap(land -> land.state()).map(land ->
                mine.opportunities.read(mine.state().orElseThrow(), land.rights(), bindings.managedFields(), land.surveys(), tick)).orElse(List.of());
    }
    private FrontierV3OwnedManufacturing() { }
}
