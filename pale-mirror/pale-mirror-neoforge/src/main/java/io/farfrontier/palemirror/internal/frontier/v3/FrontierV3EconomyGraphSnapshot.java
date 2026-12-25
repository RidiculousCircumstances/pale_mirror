package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Immutable independent-owner publications, captured once on the server thread.
 * No global revision, actor asks, native inspection, routes or chunk demand. */
record FrontierV3EconomyGraphSnapshot(UUID incarnation, WorldId world, SubjectId home, long tick, FrontierRuleset rules,
        List<FrontierV3ResidentEconomy.Binding> bindings, List<Publication> publications,
        Optional<ResourceStockState> stock, List<ContainerRecord> stores, Optional<SettlementActivityState> household,
        List<ResidentProfile> living, Optional<SettlementEconomyState> staffing, List<ProductionStationOwnerState> stations,
        Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, Optional<ClinicalOwnerState> clinical,
        Optional<GuardRecruitmentState> security, List<ExactEquipmentState> equipment, Deliveries deliveries, Map<String, Object> productionPreparation,
        Map<CanonicalOwnerId, OwnerWait> stationContinuations, Map<CanonicalOwnerId, ActorBodyOwnerState> bodies,
        List<FrontierV3OwnedProductionPlanning.PreparationState> workerPreparations, EconomicExecution economicExecution,
        CultivationPreparations cultivationPreparations, List<SourceProductionPursuit> sourcePursuits, List<ProductionMaterialTransit> materialTransits) {
    FrontierV3EconomyGraphSnapshot(UUID incarnation, WorldId world, SubjectId home, long tick, FrontierRuleset rules,
            List<FrontierV3ResidentEconomy.Binding> bindings, List<Publication> publications,
            Optional<ResourceStockState> stock, List<ContainerRecord> stores, Optional<SettlementActivityState> household,
            List<ResidentProfile> living, Optional<SettlementEconomyState> staffing, List<ProductionStationOwnerState> stations,
            Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, Optional<ClinicalOwnerState> clinical,
            Optional<GuardRecruitmentState> security, List<ExactEquipmentState> equipment, Deliveries deliveries, Map<String, Object> productionPreparation,
            Map<CanonicalOwnerId, OwnerWait> stationContinuations, Map<CanonicalOwnerId, ActorBodyOwnerState> bodies,
            List<FrontierV3OwnedProductionPlanning.PreparationState> workerPreparations, EconomicExecution economicExecution,
            CultivationPreparations cultivationPreparations) {
        this(incarnation, world, home, tick, rules, bindings, publications, stock, stores, household, living, staffing, stations,
                fields, forest, mining, clinical, security, equipment, deliveries, productionPreparation, stationContinuations, bodies,
                workerPreparations, economicExecution, cultivationPreparations, List.of(), List.of());
    }
    record CultivationPreparations(List<FrontierV3OwnedFieldWork.SelectionObservation> cells,
            Optional<FrontierV3OwnedFieldWork.AdmissionObservation> worker) {
        static final CultivationPreparations EMPTY = new CultivationPreparations(List.of(), Optional.empty());
        CultivationPreparations { cells = List.copyOf(cells); }
    }
    record EconomicExecution(List<FrontierV3OwnedProductionAllocation.PreparationState> preparations,
            Optional<FrontierV3ProductionPlanDelivery.Observation> delivery) {
        static final EconomicExecution EMPTY = new EconomicExecution(List.of(), Optional.empty());
        EconomicExecution { preparations = List.copyOf(preparations); }
    }
    FrontierV3EconomyGraphSnapshot(UUID incarnation, WorldId world, SubjectId home, long tick, FrontierRuleset rules,
            List<FrontierV3ResidentEconomy.Binding> bindings, List<Publication> publications,
            Optional<ResourceStockState> stock, List<ContainerRecord> stores, Optional<SettlementActivityState> household,
            List<ResidentProfile> living, Optional<SettlementEconomyState> staffing, List<ProductionStationOwnerState> stations,
            Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, Optional<ClinicalOwnerState> clinical,
            Optional<GuardRecruitmentState> security, List<ExactEquipmentState> equipment, Deliveries deliveries, Map<String, Object> productionPreparation,
            Map<CanonicalOwnerId, OwnerWait> stationContinuations, Map<CanonicalOwnerId, ActorBodyOwnerState> bodies,
            List<FrontierV3OwnedProductionPlanning.PreparationState> workerPreparations, EconomicExecution economicExecution) {
        this(incarnation, world, home, tick, rules, bindings, publications, stock, stores, household, living, staffing, stations,
                fields, forest, mining, clinical, security, equipment, deliveries, productionPreparation, stationContinuations, bodies, workerPreparations, economicExecution, CultivationPreparations.EMPTY);
    }
    FrontierV3EconomyGraphSnapshot(UUID incarnation, WorldId world, SubjectId home, long tick, FrontierRuleset rules,
            List<FrontierV3ResidentEconomy.Binding> bindings, List<Publication> publications,
            Optional<ResourceStockState> stock, List<ContainerRecord> stores, Optional<SettlementActivityState> household,
            List<ResidentProfile> living, Optional<SettlementEconomyState> staffing, List<ProductionStationOwnerState> stations,
            Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, Optional<ClinicalOwnerState> clinical,
            Optional<GuardRecruitmentState> security, List<ExactEquipmentState> equipment, Deliveries deliveries, Map<String, Object> productionPreparation,
            Map<CanonicalOwnerId, OwnerWait> stationContinuations, Map<CanonicalOwnerId, ActorBodyOwnerState> bodies,
            List<FrontierV3OwnedProductionPlanning.PreparationState> workerPreparations) {
        this(incarnation, world, home, tick, rules, bindings, publications, stock, stores, household, living, staffing, stations,
                fields, forest, mining, clinical, security, equipment, deliveries, productionPreparation, stationContinuations, bodies, workerPreparations, EconomicExecution.EMPTY);
    }
    FrontierV3EconomyGraphSnapshot(UUID incarnation, WorldId world, SubjectId home, long tick, FrontierRuleset rules,
            List<FrontierV3ResidentEconomy.Binding> bindings, List<Publication> publications,
            Optional<ResourceStockState> stock, List<ContainerRecord> stores, Optional<SettlementActivityState> household,
            List<ResidentProfile> living, Optional<SettlementEconomyState> staffing, List<ProductionStationOwnerState> stations,
            Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, Optional<ClinicalOwnerState> clinical,
            Optional<GuardRecruitmentState> security, List<ExactEquipmentState> equipment, Deliveries deliveries, Map<String, Object> productionPreparation,
            Map<CanonicalOwnerId, OwnerWait> stationContinuations, Map<CanonicalOwnerId, ActorBodyOwnerState> bodies) {
        this(incarnation, world, home, tick, rules, bindings, publications, stock, stores, household, living, staffing, stations,
                fields, forest, mining, clinical, security, equipment, deliveries, productionPreparation, stationContinuations, bodies, List.of());
    }
    FrontierV3EconomyGraphSnapshot(UUID incarnation, WorldId world, SubjectId home, long tick, FrontierRuleset rules,
            List<FrontierV3ResidentEconomy.Binding> bindings, List<Publication> publications,
            Optional<ResourceStockState> stock, List<ContainerRecord> stores, Optional<SettlementActivityState> household,
            List<ResidentProfile> living, Optional<SettlementEconomyState> staffing, List<ProductionStationOwnerState> stations,
            Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, Optional<ClinicalOwnerState> clinical,
            Optional<GuardRecruitmentState> security, List<ExactEquipmentState> equipment, Deliveries deliveries, Map<String, Object> productionPreparation,
            Map<CanonicalOwnerId, OwnerWait> stationContinuations) {
        this(incarnation, world, home, tick, rules, bindings, publications, stock, stores, household, living, staffing, stations,
                fields, forest, mining, clinical, security, equipment, deliveries, productionPreparation, stationContinuations, Map.of());
    }
    FrontierV3EconomyGraphSnapshot(UUID incarnation, WorldId world, SubjectId home, long tick, FrontierRuleset rules,
            List<FrontierV3ResidentEconomy.Binding> bindings, List<Publication> publications,
            Optional<ResourceStockState> stock, List<ContainerRecord> stores, Optional<SettlementActivityState> household,
            List<ResidentProfile> living, Optional<SettlementEconomyState> staffing, List<ProductionStationOwnerState> stations,
            Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, Optional<ClinicalOwnerState> clinical,
            Optional<GuardRecruitmentState> security, List<ExactEquipmentState> equipment, Deliveries deliveries, Map<String, Object> productionPreparation) {
        this(incarnation, world, home, tick, rules, bindings, publications, stock, stores, household, living, staffing, stations,
                fields, forest, mining, clinical, security, equipment, deliveries, productionPreparation, Map.of());
    }
    FrontierV3EconomyGraphSnapshot(UUID incarnation, WorldId world, SubjectId home, long tick, FrontierRuleset rules,
            List<FrontierV3ResidentEconomy.Binding> bindings, List<Publication> publications,
            Optional<ResourceStockState> stock, List<ContainerRecord> stores, Optional<SettlementActivityState> household,
            List<ResidentProfile> living, Optional<SettlementEconomyState> staffing, List<ProductionStationOwnerState> stations,
            Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, Optional<ClinicalOwnerState> clinical,
            Optional<GuardRecruitmentState> security, List<ExactEquipmentState> equipment, Deliveries deliveries) {
        this(incarnation, world, home, tick, rules, bindings, publications, stock, stores, household, living, staffing, stations,
                fields, forest, mining, clinical, security, equipment, deliveries, Map.of());
    }
    record Deliveries(Optional<LogisticsOwnerState> state, List<CargoDeliveryNeed> needs, Optional<TradeOwnerState> trade, Optional<FinanceOwnerState> money,
            List<FrontierV3ActivityContinuations.Observation> continuations, Optional<ResourceStockChange> refusedStock,
            List<FrontierV3OwnedLogisticsPlanning.PreparationState> preparations,
            List<FrontierV3FollowingApproach.Observation> followingApproaches,
            Optional<FrontierV3OwnedLogistics.DemandPreparationState> demandPreparation) {
        Deliveries(Optional<LogisticsOwnerState> state, List<CargoDeliveryNeed> needs, Optional<TradeOwnerState> trade, Optional<FinanceOwnerState> money,
                List<FrontierV3ActivityContinuations.Observation> continuations, Optional<ResourceStockChange> refusedStock,
                List<FrontierV3OwnedLogisticsPlanning.PreparationState> preparations, List<FrontierV3FollowingApproach.Observation> followingApproaches) {
            this(state, needs, trade, money, continuations, refusedStock, preparations, followingApproaches, Optional.empty());
        }

        Deliveries(Optional<LogisticsOwnerState> state, List<CargoDeliveryNeed> needs, Optional<TradeOwnerState> trade, Optional<FinanceOwnerState> money,
                List<FrontierV3ActivityContinuations.Observation> continuations, Optional<ResourceStockChange> refusedStock,
                List<FrontierV3OwnedLogisticsPlanning.PreparationState> preparations) {
            this(state, needs, trade, money, continuations, refusedStock, preparations, List.of());
        }
        Deliveries(Optional<LogisticsOwnerState> state, List<CargoDeliveryNeed> needs, Optional<TradeOwnerState> trade, Optional<FinanceOwnerState> money,
                List<FrontierV3ActivityContinuations.Observation> continuations, Optional<ResourceStockChange> refusedStock) {
            this(state, needs, trade, money, continuations, refusedStock, List.of());
        }
        Deliveries(Optional<LogisticsOwnerState> state, List<CargoDeliveryNeed> needs, Optional<TradeOwnerState> trade, Optional<FinanceOwnerState> money,
                List<FrontierV3ActivityContinuations.Observation> continuations) {
            this(state, needs, trade, money, continuations, Optional.empty());
        }
        Deliveries(Optional<LogisticsOwnerState> state, List<CargoDeliveryNeed> needs, Optional<TradeOwnerState> trade, Optional<FinanceOwnerState> money) {
            this(state, needs, trade, money, List.of(), Optional.empty());
        }
        Deliveries { needs = List.copyOf(needs); continuations = List.copyOf(continuations); preparations = List.copyOf(preparations); followingApproaches = List.copyOf(followingApproaches); }
    }
    FrontierV3EconomyGraphSnapshot(UUID incarnation, WorldId world, SubjectId home, long tick, FrontierRuleset rules,
        List<FrontierV3ResidentEconomy.Binding> bindings, List<Publication> publications,
        Optional<ResourceStockState> stock, List<ContainerRecord> stores, Optional<SettlementActivityState> household,
        List<ResidentProfile> living, Optional<SettlementEconomyState> staffing, List<ProductionStationOwnerState> stations,
        Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, Optional<ClinicalOwnerState> clinical,
        Optional<GuardRecruitmentState> security, List<ExactEquipmentState> equipment) {
        this(incarnation, world, home, tick, rules, bindings, publications, stock, stores, household, living, staffing, stations, fields, forest, mining, clinical, security, equipment, new Deliveries(Optional.empty(), List.of(),
                Optional.empty(), Optional.empty()));
    }
    record Publication(CanonicalOwnerId owner, long revision, String status) { }
    FrontierV3EconomyGraphSnapshot {
        sourcePursuits = List.copyOf(sourcePursuits); materialTransits = List.copyOf(materialTransits);
        bindings = List.copyOf(bindings); publications = List.copyOf(publications); stores = List.copyOf(stores);
        living = List.copyOf(living); stations = List.copyOf(stations); equipment = List.copyOf(equipment);
        productionPreparation = Map.copyOf(productionPreparation); stationContinuations = Map.copyOf(stationContinuations); bodies = Map.copyOf(bodies);
        workerPreparations = List.copyOf(workerPreparations); Objects.requireNonNull(cultivationPreparations);
    }
    static FrontierV3EconomyGraphSnapshot capture(FrontierV3PersistentHost host, SubjectId home, long tick) {
        var declaration = host.bootstrap().settlements().stream().filter(value -> value.id().equals(home)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown settlement: " + home.value()));
        var owners = host.diagnosticOwners().orElseThrow(() -> new IllegalStateException("Persistent owners not ready"));
        var publications = new ArrayList<Publication>();
        var resource = owners.resources().get(home);
        var stock = resource == null ? Optional.<ResourceStockState>empty() : resource.state();
        if (resource != null) publications.add(new Publication(resource.owner, stock.map(ResourceStockState::revision).orElse(-1L), status(resource.failed(), stock.isPresent())));
        var activity = owners.activities().get(home);
        var household = activity == null ? Optional.<SettlementActivityState>empty() : activity.state();
        if (activity != null) publications.add(new Publication(activity.owner, household.map(SettlementActivityState::revision).orElse(-1L), status(activity.failed(), household.isPresent())));
        var economy = owners.economies().get(home);
        var staffing = economy == null ? Optional.<SettlementEconomyState>empty() : economy.state();
        if (economy != null) publications.add(new Publication(economy.owner, staffing.map(SettlementEconomyState::revision).orElse(-1L), status(economy.failed(), staffing.isPresent())));
        var cultivation = owners.cultivations().get(home);
        var fields = cultivation == null ? Optional.<CultivationOwnerState>empty() : cultivation.state();
        if (cultivation != null) publications.add(new Publication(cultivation.owner, fields.map(CultivationOwnerState::revision).orElse(-1L), status(cultivation.failed(), fields.isPresent())));
        var forestry = owners.forestries().get(home);
        var forest = forestry == null ? Optional.<ForestryOwnerState>empty() : forestry.state();
        if (forestry != null) publications.add(new Publication(forestry.owner, forest.map(ForestryOwnerState::revision).orElse(-1L), status(forestry.failed(), forest.isPresent())));
        var extraction = owners.extractions().get(home);
        var mining = extraction == null ? Optional.<ExtractionOwnerState>empty() : extraction.state();
        if (extraction != null) publications.add(new Publication(extraction.owner, mining.map(ExtractionOwnerState::revision).orElse(-1L), status(extraction.failed(), mining.isPresent())));
        var medical = owners.clinicals().get(home);
        var clinical = medical == null ? Optional.<ClinicalOwnerState>empty() : medical.state();
        if (medical != null) publications.add(new Publication(medical.owner, clinical.map(ClinicalOwnerState::revision).orElse(-1L), status(medical.failed(), clinical.isPresent())));
        var courier = owners.logistics().get(home);
        var courierPublication = courier == null ? Optional.<io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection>empty() : courier.projection();
        var logistics = courierPublication.map(io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection::state);
        if (courier != null) publications.add(new Publication(courier.owner, logistics.map(LogisticsOwnerState::revision).orElse(-1L), status(courier.failed(), logistics.isPresent())));
        var trader = owners.trades().get(home); var trade = trader == null ? Optional.<TradeOwnerState>empty() : trader.state();
        if (trader != null) publications.add(new Publication(trader.owner, trade.map(TradeOwnerState::revision).orElse(-1L), status(trader.failed(), trade.isPresent())));
        var finance = owners.finance(); var money = finance == null ? Optional.<FinanceOwnerState>empty() : finance.state();
        if (finance != null) publications.add(new Publication(finance.owner, money.map(FinanceOwnerState::revision).orElse(-1L), status(finance.failed(), money.isPresent())));
        var guards = owners.homes().get(home);
        var security = guards == null ? Optional.<GuardRecruitmentState>empty() : guards.view().map(value -> value.state());
        if (guards != null) publications.add(new Publication(guards.owner(), security.map(GuardRecruitmentState::revision).orElse(-1L), status(guards.failed(), security.isPresent())));
        var stations = new ArrayList<ProductionStationOwnerState>();
        var stationContinuations = new HashMap<CanonicalOwnerId, OwnerWait>();
        for (var station : owners.stations().values()) if (station.stock.owner.subject().equals(home)) {
            var state = station.state(); state.ifPresent(stations::add);
            station.reviewWait.get().ifPresent(wait -> stationContinuations.put(station.owner, wait));
            publications.add(new Publication(station.owner, state.map(ProductionStationOwnerState::revision).orElse(-1L), status(station.failed(), state.isPresent())));
        }
        var living = new ArrayList<ResidentProfile>();
        var bodies = new HashMap<CanonicalOwnerId, ActorBodyOwnerState>();
        for (var person : declaration.residents()) {
            var resident = host.residents().get(person.id());
            if (resident == null) {
                publications.add(new Publication(new CanonicalOwnerId(host.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person.id()), -1, "PENDING"));
                continue;
            }
            var authority = resident.authorityView(); var body = resident.bodyView();
            body.ifPresent(value -> bodies.put(resident.bodyId(), value.state()));
            publications.add(new Publication(resident.authorityId(), authority.map(value -> value.sequence()).orElse(-1L), status(resident.failed(), authority.isPresent())));
            publications.add(new Publication(resident.bodyId(), body.map(value -> value.sequence()).orElse(-1L), status(resident.failed(), body.isPresent())));
            authority.filter(value -> value.state().alive()).flatMap(value -> value.state().profile())
                    .filter(value -> body.filter(p -> p.state().body().location().condition().status() == ActorLifeStatus.ALIVE).isPresent()).ifPresent(living::add);
        }
        var equipment = new ArrayList<ExactEquipmentState>();
        for (var item : owners.homeEquipment(home)) {
            var state = item.state(); state.ifPresent(equipment::add);
            publications.add(new Publication(item.owner, state.map(ExactEquipmentState::revision).orElse(-1L), status(item.failed(), state.isPresent())));
        }
        var services = host.economy() == null ? List.<FrontierV3ResidentEconomy.Binding>of() : host.economy().bindings();
        var homeStations = owners.stations().values().stream().filter(value -> value.stock.owner.subject().equals(home))
                .map(value -> value.owner).collect(java.util.stream.Collectors.toSet());
        var preparation = new HashMap<String, Object>(economy == null ? Map.of() : economy.productionPreparation);
        if (economy != null) preparation.put("firstProductionSourceInvalidation", economy.productionSourceInvalidation);
        if (extraction != null) preparation.put("miningFirstRevocations", extraction.opportunities.firstRevocations());
        return new FrontierV3EconomyGraphSnapshot(host.incarnation(), host.worldId(), home, tick, host.bootstrap().ruleset(),
                services.stream().filter(value -> value.owner().subject().equals(home) || homeStations.contains(value.owner())).toList(), publications,
                stock, resource == null ? List.of() : resource.sources.values().stream().map(value -> value.container()).toList(),
                household, living, staffing, stations, fields, forest, mining, clinical, security, equipment, new Deliveries(logistics, courier == null ? List.of() : courier.demands, trade, money,
                        courier == null ? List.of() : courier.continuations.get(),
                        courierPublication.flatMap(io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLogistics.Projection::refusedStock),
                        courier == null ? List.of() : courier.preparations.get(), courier == null ? List.of() : courier.followingApproaches.get(),
                        courier == null ? Optional.empty() : courier.demandPreparation.get()),
                preparation, stationContinuations, bodies, activity == null ? List.of() : activity.workerPreparations.get(),
                economy == null ? EconomicExecution.EMPTY : new EconomicExecution(economy.executionPreparations.get(), economy.planDelivery.get()),
                cultivation == null ? CultivationPreparations.EMPTY : new CultivationPreparations(cultivation.cellSelections.get(), cultivation.workerPreparation.get()), owners.sourcePursuits(home, tick), owners.materialTransits(home));
    }
    private static String status(boolean failed, boolean published) { return failed ? "FAILED" : published ? "PUBLISHED" : "PENDING"; }
}
