package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;

/** First published owner facts of one real home, before any first-tick command. */
final class SettlementOpening implements SettlementStaffingReview.Manufacturing {
    final SettlementFoundation state;
    final Map<SubjectId, SettlementStaffingReview.Person> people = new TreeMap<>();
    final Map<SubjectId, ExactEquipmentState> tools = new TreeMap<>();
    final ClinicalOwnerState clinical;
    final LogisticsOwnerState logistics;
    final TransportOwnerState transport;
    final TradeOwnerState trade;
    final GuardRecruitmentState security;

    SettlementOpening(SettlementFoundation source) {
        state = source;
        source.implementsById.forEach(tool -> tools.put(tool.owner().subject(), tool));
        var actors = OwnedActorDeclaration.of(state.world);
        for (var profile : state.people) {
            var seeded = InitialActorOwners.of(state.world, actors.get(profile.id()));
            people.put(profile.id(), new SettlementStaffingReview.Person(seeded.authority(), seeded.body()));
        }
        var town = source.home;
        clinical = ClinicalOwnerState.fresh(source.owner(CanonicalOwnerId.Kind.CLINICAL, town), people.keySet());
        logistics = LogisticsOwnerState.fresh(source.owner(CanonicalOwnerId.Kind.LOGISTICS, town), people.keySet());
        var fleet = new TreeMap<SubjectId, io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset>();
        actors.values().stream().filter(value -> value.settlementId().equals(town))
                .flatMap(value -> value.attachedStorage().stream()).forEach(asset -> fleet.put(asset.actorId(), asset));
        transport = TransportOwnerState.fresh(source.owner(CanonicalOwnerId.Kind.TRANSPORT, town), people.keySet(), fleet);
        trade = TradeOwnerState.fresh(source.owner(CanonicalOwnerId.Kind.TRADE, town), people.keySet(),
                GoodsParticipantDeclarations.initial(state.world).participants().get(town));
        security = GuardRecruitmentState.fresh(source.owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, town), state.world.ruleset());
    }

    @Override public List<ExactEquipmentState> equipment() { return List.copyOf(tools.values()); }
    @Override public SettlementEconomyState economy() { return state.economy; }
    @Override public List<ResidentProfile> living() { return state.people; }
    @Override public ClinicalOwnerState clinical() { return clinical; }
    @Override public Map<Region, SurveyedTerrain> surveys() { return Map.of(); }

    SettlementManufacturing.Input production(SettlementEconomyState publication, ResourceStockState stock, ForestryOwnerState forest, CultivationOwnerState cultivation, ExtractionOwnerState mines, long at) {
        var bodies = new TreeMap<SubjectId, ActorBodyOwnerState>();
        var authorities = new TreeMap<SubjectId, ResidentAuthorityState>();
        people.forEach((id, person) -> {
            bodies.put(id, person.body());
            authorities.put(id, person.authority());
        });
        return new SettlementManufacturing.Input(state.world, state.home, stock, state.storage,
                equipment(), state.activities, state.stations, living(), clinical, publication, security,
                Optional.of(cultivation), Optional.of(forest), Optional.of(mines),
                at, trade.incoming(), surveys(), trade.shipment(Optional.empty(), stock, at), List.of(),
                SettlementManufacturing.Input.baseWindow(state.world.ruleset()), bodies, List.of(), List.of(),
                logistics.jobs(), SettlementManufacturing.mealObligations(state.activities, authorities));
    }

    SettlementManufacturing.Market market(long at) {
        var policy = state.world.ruleset().goodsTrade().supplyPlanning().sourcing().orElseThrow();
        long cash = EconomicLedger.bootstrap(state.world).availableToReserve(state.home).raw();
        return new SettlementManufacturing.Market(cash, 0, List.of(), List.of(), List.of(), at,
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of());
    }

    SettlementStaffingReview.Input capture(long at, SettlementEconomyState publication, ResourceStockState stock,
            CultivationOwnerState cultivation, ForestryOwnerState forest, ExtractionOwnerState mines) {
        var production = new SettlementStaffingReview.Production(state.activities, stock, state.stations, state.storage,
                this, List.of(), List.of());
        return new SettlementStaffingReview.Input(state.geography, publication, security, List.copyOf(people.values()), List.of(),
                Optional.of(production), Optional.of(cultivation), Optional.of(forest), Optional.of(mines),
                logistics, List.of(), trade, false, transport, 0, at);
    }
}
