package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** First published owner facts of one real home, before any first-tick command. */
final class SettlementOpening implements SettlementStaffingReview.Manufacturing {
    final SettlementFoundation state;
    final Map<SubjectId, ResidentAuthorityState> authorities = new TreeMap<>();
    final Map<SubjectId, ActorBodyOwnerState> bodies = new TreeMap<>();
    final WorkshopHousehold population;
    SettlementStaffingReview.Person person(SubjectId id) {
        return new SettlementStaffingReview.Person(authorities.get(id), bodies.get(id));
    }
    List<SettlementStaffingReview.Person> residents() {
        return authorities.keySet().stream().map(this::person).toList();
    }
    final Map<SubjectId, ExactEquipmentState> tools = new TreeMap<>();
    final ClinicalOwnerState clinical;
    final LogisticsOwnerState logistics;
    final TransportOwnerState transport;
    final TradeOwnerState trade;
    final GuardRecruitmentState security;

    SettlementOpening(SettlementFoundation source, CustodyBook book) {
        state = source;
        source.implementsById.forEach(tool -> tools.put(tool.owner().subject(), tool));
        var actors = OwnedActorDeclaration.of(state.world);
        for (var profile : state.people) {
            var seeded = InitialActorOwners.of(state.world, actors.get(profile.id()));
            authorities.put(profile.id(), seeded.authority());
            bodies.put(profile.id(), seeded.body());
        }
        var town = source.home;
        population = new WorkshopHousehold(state.world, state.world.ruleset(), town, state.storage, state.activities, authorities, bodies, book, true);
        clinical = ClinicalOwnerState.fresh(source.owner(CanonicalOwnerId.Kind.CLINICAL, town), authorities.keySet());
        logistics = LogisticsOwnerState.fresh(source.owner(CanonicalOwnerId.Kind.LOGISTICS, town), authorities.keySet());
        var fleet = new TreeMap<SubjectId, io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset>();
        actors.values().stream().filter(value -> value.settlementId().equals(town))
                .flatMap(value -> value.attachedStorage().stream()).forEach(asset -> fleet.put(asset.actorId(), asset));
        transport = TransportOwnerState.fresh(source.owner(CanonicalOwnerId.Kind.TRANSPORT, town), authorities.keySet(), fleet);
        trade = TradeOwnerState.fresh(source.owner(CanonicalOwnerId.Kind.TRADE, town), authorities.keySet(),
                GoodsParticipantDeclarations.initial(state.world).participants().get(town));
        security = GuardRecruitmentState.fresh(source.owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, town), state.world.ruleset());
    }

    record Workers(List<TimberWorkSelection.Person> people, List<TimberWorkSelection.Tool> tools) { }

    Workers workers(ResourceStockState stock) {
        var people = new ArrayList<TimberWorkSelection.Person>();
        for (var resident : residents()) {
            var body = resident.body();
            var authority = resident.authority();
            var physical = body.body();
            var cold = Optional.<OwnedWorkEffect.ColdResult>empty();
            if (body.travel().isEmpty()) {
                var unavailable = new ActorBodyTravel.Vacancy(physical.owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
                unavailable.require(physical);
                cold = Optional.of(new OwnedWorkEffect.ColdResult(body, unavailable));
            }
            var facts = ActorActuationFacts.owned(physical.owner(), physical.location(),
                    Optional.ofNullable(physical.recovery().current().get(ActorBodyId.recoveryBindingId(authority.owner().subject()))), authority);
            people.add(new TimberWorkSelection.Person(authority, body, facts, false, cold));
        }
        var sources = new TreeMap<SubjectId, EquipmentContainerMove.Source>();
        for (var source : state.ports) {
            var container = source.container();
            if (container.storage().isPresent()) {
                sources.put(container.id(), new EquipmentContainerMove.Storage(container, source.surface(), source.custody(),
                        EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS));
            } else if (container.productionStation().isPresent()) {
                sources.put(container.id(), new EquipmentContainerMove.StationOutput(container, source.surface(), source.custody()));
            }
        }
        var tools = new ArrayList<TimberWorkSelection.Tool>();
        for (var value : equipment()) {
            if (!(value.lastItem().custody() instanceof InventoryCustody.ContainerSlot slot)) continue;
            var source = sources.get(slot.containerId());
            var receiver = EquipmentSourceAccess.returning(sources, value.lastItem());
            if (source == null || receiver.isEmpty()) continue;
            boolean cold = Optional.ofNullable(stock.sources().containers().get(slot.containerId())).filter(ResourceStockSource::permitsCold).isPresent();
            tools.add(new TimberWorkSelection.Tool(value, source, receiver.orElseThrow(), false, cold));
        }
        return new Workers(List.copyOf(people), List.copyOf(tools));
    }

    @Override public List<ExactEquipmentState> equipment() { return List.copyOf(tools.values()); }
    @Override public SettlementEconomyState economy() { return state.economy; }
    @Override public List<ResidentProfile> living() { return state.people; }
    @Override public ClinicalOwnerState clinical() { return clinical; }
    @Override public Map<Region, SurveyedTerrain> surveys() { return Map.of(); }

    SettlementManufacturing.Input production(SettlementEconomyState publication, ResourceStockState stock, ForestryOwnerState forest, CultivationOwnerState cultivation, ExtractionOwnerState mines, long at) {
        return new SettlementManufacturing.Input(state.world, state.home, stock, state.storage,
                equipment(), population.view(), state.stations, living(), clinical, publication, security,
                Optional.of(cultivation), Optional.of(forest), Optional.of(mines),
                at, trade.incoming(), surveys(), trade.shipment(Optional.empty(), stock, at), List.of(),
                SettlementManufacturing.Input.baseWindow(state.world.ruleset()), Map.copyOf(bodies), List.of(), List.of(),
                logistics.jobs(), SettlementManufacturing.mealObligations(population.view(), authorities));
    }

    SettlementManufacturing.Market market(long at) {
        var policy = state.world.ruleset().goodsTrade().supplyPlanning().sourcing().orElseThrow();
        long cash = EconomicLedger.bootstrap(state.world).availableToReserve(state.home).raw();
        return new SettlementManufacturing.Market(cash, 0, List.of(), List.of(), List.of(), at,
                policy.switchingSavingsPermille(), policy.labourValuePerTick(), List.of(), Map.of());
    }

    SettlementStaffingReview.Input capture(long at, SettlementEconomyState publication, ResourceStockState stock,
            CultivationOwnerState cultivation, ForestryOwnerState forest, ExtractionOwnerState mines) {
        var production = new SettlementStaffingReview.Production(population.view(), stock, state.stations, state.storage,
                this, List.of(), List.of());
        return new SettlementStaffingReview.Input(state.geography(), publication, security, residents(), List.of(),
                Optional.of(production), Optional.of(cultivation), Optional.of(forest), Optional.of(mines),
                logistics, List.of(), trade, false, transport, 0, at);
    }
}
