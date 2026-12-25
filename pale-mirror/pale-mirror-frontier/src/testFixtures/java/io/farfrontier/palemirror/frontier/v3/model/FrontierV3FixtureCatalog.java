package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.EngineLimits;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.kernel.TransactionCommitter;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.function.BiFunction;

/**
 * The sole catalog for deterministic v3 test fixtures.  It is compiled only into the
 * test-fixtures artifact: neither a production server nor its packaged mod can discover,
 * select or link one of these profiles.
 */
public final class FrontierV3FixtureCatalog {
    private static final String RESOURCE = "frontier-v3-pilot-profiles.properties";
    /** Test-only catalog: an alternate immutable ruleset must be named here and in the profile file. */
    private static final Map<String, FrontierRuleset> RULESETS = Map.of("production", FrontierRulesets.production());
    private static final Map<String, BiFunction<WorldId, Long, FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection>>> PROVIDERS = Map.ofEntries(
            Map.entry("world", FrontierWorldRuntimeDefinition::configuration),
            Map.entry("uncontestedSupply", FrontierV3FixtureCatalog::uncontestedSupplyConfiguration),
            Map.entry("autonomousSupplyInterception", FrontierV3FixtureCatalog::autonomousSupplyInterceptionConfiguration),
            Map.entry("hotSceneStrike", FrontierV3FixtureCatalog::hotSceneStrikeConfiguration),
            Map.entry("settlementAssault", FrontierV3FixtureCatalog::settlementAssaultConfiguration),
            Map.entry("expeditionMarch", FrontierV3FixtureCatalog::expeditionMarchConfiguration),
            Map.entry("multiFrontPressure", FrontierV3FixtureCatalog::multiFrontPressureConfiguration),
            Map.entry("coldBomberAftermath", FrontierV3FixtureCatalog::coldBomberAftermathConfiguration),
            Map.entry("defenderEquipment", FrontierV3FixtureCatalog::defenderEquipmentConfiguration),
            Map.entry("defenderEquipmentReturn", FrontierV3FixtureCatalog::defenderEquipmentReturnConfiguration),
            Map.entry("engineeringEquipment", FrontierV3FixtureCatalog::engineeringEquipmentConfiguration),
            Map.entry("engineeringWorksite", FrontierV3FixtureCatalog::engineeringWorksiteConfiguration),
            Map.entry("hiveGrowth", FrontierV3FixtureCatalog::hiveGrowthConfiguration),
            Map.entry("hiveMobilization", FrontierV3FixtureCatalog::hiveMobilizationConfiguration),
            Map.entry("hiveReturn", FrontierV3FixtureCatalog::hiveReturnConfiguration),
            Map.entry("hiveNutrientTransfer", FrontierV3FixtureCatalog::hiveNutrientTransferConfiguration),
            Map.entry("settlementProvision", FrontierV3FixtureCatalog::settlementProvisionConfiguration),
            Map.entry("settlementHouseholdLife", FrontierV3FixtureCatalog::settlementHouseholdLifeConfiguration),
            Map.entry("routeSceneReturn", FrontierV3FixtureCatalog::routeSceneReturnConfiguration),
            Map.entry("hotScoutSighting", FrontierV3FixtureCatalog::hotScoutSightingConfiguration),
            Map.entry("hotScoutIntercept", FrontierV3FixtureCatalog::hotScoutInterceptConfiguration),
            Map.entry("hotScoutPatrolRecovery", FrontierV3FixtureCatalog::hotScoutPatrolRecoveryConfiguration),
            Map.entry("operationAssembly", FrontierV3FixtureCatalog::operationAssemblyConfiguration),
            Map.entry("healthQuarantine", FrontierV3FixtureCatalog::healthQuarantineConfiguration),
            Map.entry("medicalTreatment", FrontierV3FixtureCatalog::medicalTreatmentConfiguration),
            Map.entry("serviceDecontamination", FrontierV3FixtureCatalog::serviceDecontaminationConfiguration),
            Map.entry("residentTransit", FrontierV3FixtureCatalog::residentTransitConfiguration),
            Map.entry("productionWork", FrontierV3FixtureCatalog::productionWorkConfiguration),
            Map.entry("resourceSiteHarvest", FrontierV3FixtureCatalog::resourceSiteHarvestConfiguration),
            Map.entry("productionInputTheft", FrontierV3FixtureCatalog::productionInputTheftConfiguration),
            Map.entry("productionObstructionLiveness", FrontierV3FixtureCatalog::productionObstructionLivenessConfiguration),
            Map.entry("productionWorkerDeath", FrontierV3FixtureCatalog::productionWorkerDeathConfiguration),
            Map.entry("routeMaintenanceColdSourceFairness", FrontierV3FixtureCatalog::routeMaintenanceColdSourceFairnessConfiguration),
            Map.entry("routePatrol", FrontierV3FixtureCatalog::routePatrolConfiguration),
            Map.entry("steppedRoute", FrontierV3FixtureCatalog::steppedRouteConfiguration));
    private static final Catalog CATALOG = loadCatalog();
    public static final String DEFAULT_PROFILE = CATALOG.defaultProfile();
    private static final Map<String, Profile> PROFILES = CATALOG.profiles();

    private FrontierV3FixtureCatalog() { }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration(String profileId, WorldId worldId, long seed) {
        Objects.requireNonNull(profileId, "profileId");
        Objects.requireNonNull(worldId, "worldId");
        Profile profile = PROFILES.get(profileId);
        if (profile == null) throw new IllegalArgumentException("unknown Frontier v3 test fixture profile: " + profileId);
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration = profile.factory().apply(worldId, seed);
        FrontierRuleset expected = RULESETS.get(profile.rulesetId());
        if (expected == null || !expected.equals(configuration.initialState().bootstrap().ruleset())) {
            throw new IllegalStateException("fixture profile ruleset is undeclared or does not match its canonical bootstrap: " + profile.id());
        }
        return configuration;
    }

    public static Profile profile(String profileId) {
        Profile profile = PROFILES.get(Objects.requireNonNull(profileId, "profileId"));
        if (profile == null) throw new IllegalArgumentException("unknown Frontier v3 test fixture profile: " + profileId);
        return profile;
    }

    public static List<Profile> profiles() { return List.copyOf(PROFILES.values()); }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> uncontestedSupplyConfiguration(WorldId worldId, long seed) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = FrontierWorldRuntimeDefinition.configuration(worldId, seed, false);
        // This fixture establishes one isolated cargo vertical.  Population lifecycle scenarios
        // use their own explicit schedules; allowing autonomous births here would make a supply
        // oracle depend on unrelated household cadence rather than on the retained cargo chain.
        List<ScheduledAction> cargoOnly = base.initialSchedules().stream()
                .filter(action -> !action.kind().startsWith("frontier.population.birth.")).toList();
        return withReserve(configured(base.worldId(), base.initialState(), base.initialInstant(), cargoOnly, false), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> autonomousSupplyInterceptionConfiguration(WorldId worldId, long seed) {
        return withReserve(FrontierWorldRuntimeDefinition.configuration(worldId, seed, true), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hotSceneStrikeConfiguration(WorldId worldId, long seed) {
        FrontierWorldState initial = FrontierDevelopmentScenarios.hotSceneStrikeState(worldId, seed);
        return configured(worldId, initial, new SimInstant(2_600L), List.of(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> settlementAssaultConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.settlementAssaultFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), true);
    }

    /** Candidate-bound approach fixture: mobilisation has departed, but no COLD edge is pre-run. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> expeditionMarchConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.startedSettlementAssaultFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), List.of(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> multiFrontPressureConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MultiFrontPressureFixture fixture = FrontierDevelopmentScenarios.multiFrontPressureFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> coldBomberAftermathConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.coldBomberAftermathFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> defenderEquipmentConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.defenderEquipmentFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> defenderEquipmentReturnConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.defenderEquipmentReturnFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> engineeringEquipmentConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RouteConstructionFixture fixture = FrontierDevelopmentScenarios.engineeringEquipmentFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> engineeringWorksiteConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RouteConstructionFixture fixture = FrontierDevelopmentScenarios.engineeringWorksiteFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hiveGrowthConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HiveGrowthFixture fixture = FrontierDevelopmentScenarios.hiveGrowthFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hiveMobilizationConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HiveMobilizationFixture fixture = FrontierDevelopmentScenarios.hiveMobilizationFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hiveReturnConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HiveMobilizationFixture fixture = FrontierDevelopmentScenarios.hiveReturnFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hiveNutrientTransferConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HiveNutrientTransferFixture fixture = FrontierDevelopmentScenarios.hiveNutrientTransferFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> settlementProvisionConfiguration(WorldId worldId, long seed) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = FrontierWorldRuntimeDefinition.configuration(worldId, seed, false);
        FrontierWorldState state = base.initialState(); Settlement settlement = state.bootstrap().settlements().getFirst(); SubjectId depot = FrontierWorldState.depotId(settlement.id());
        SubjectId bread = new SubjectId("item:provision-fixture-bread"); int rations = settlement.residents().size();
        ExactItemStack stack = new ExactItemStack(bread, settlement.id(), SettlementProvisionProcess.BREAD, 64, new InventoryCustody.ContainerSlot(depot, 1));
        List<SubjectId> recipients = state.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .map(ResidentProfile::id).sorted().toList();
        HumanPopulation population = state.humanPopulation();
        for (SubjectId recipient : recipients) population = population.resolveNutrition(recipient, 1, false);
        SettlementStructure hall = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.HALL).findFirst().orElseThrow();
        List<SettlementRationAllocation> allocations = new ArrayList<>();
        for (int offset = 0, ordinal = 0; offset < recipients.size(); offset += ProvisionServingStation.MAX_BATCH_LIMIT, ordinal++) {
            int end = Math.min(recipients.size(), offset + ProvisionServingStation.MAX_BATCH_LIMIT);
            allocations.add(SettlementRationAllocation.exact(new SubjectId("allocation:provision-fixture-" + ordinal), bread, recipients.subList(offset, end)));
        }
        SettlementRationAllocation allocation = allocations.getFirst();
        SettlementProvision provision = SettlementProvision.started(settlement.id(), 2, 0L, rations, recipients,
                allocations,
                new ProvisionServingStation(hall.id(), SettlementAccessPort.forHall(hall).routeFloor(), ProvisionServingStation.MAX_BATCH_LIMIT));
        PhysicalIntent intent = new PhysicalIntent(new PhysicalIntentId("intent:settlement-provision-source-issue-1-2-0"), PhysicalIntentKind.PROVISION_SOURCE_ISSUE,
                PhysicalIntentStatus.PREPARED, settlement.id(), io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding
                .provisionSourceIssue(settlement.id(), allocation.allocationId(), bread, allocation.batchBearerId()),
                new FixedPosition(FixedScalar.whole(state.inventory().surfaces().get(depot).position().x()), FixedScalar.whole(state.inventory().surfaces().get(depot).position().y()),
                FixedScalar.whole(state.inventory().surfaces().get(depot).position().z())), 0, PhysicalPostcondition.PROVISION_SOURCE_ISSUED_OBSERVED,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.SETTLEMENT_PROVISION);
        state = state.withInventory(state.inventory().store(stack)).withHumanPopulation(population.withProvision(provision.beginPhysical(intent.id())))
                .preparePhysicalIntent(intent);
        // This fixture starts after the durable preparation command.  Preserve the same fenced
        // authority that the production reducer records before a loaded executor may transition
        // the exact issued batch; otherwise a first ordinary player visit would manufacture an
        // unfenced recovery boundary.
        state = state.withChanges(FrontierWorldStateUpdate.begin().fencedRecovery(
                FencedRecoveryPhysicalIntentSupport.prepared(state.fencedRecovery(), intent, FencedRecoveryAsset.EFFECT)));
        return new FrontierEngineConfiguration<>(base.worldId(), state, SimInstant.ZERO, base.commandPlanner(), base.scheduledPlanner(), base.reducer(),
                new FrontierWorldStateCodec(state.bootstrap()), base.projectionMapper(), base.limits(), List.of(), base.transactionCommitter(), base.stateValidator());
    }

    /**
     * The one ordinary MAT-006 pilot precondition: a hungry settlement has one exact issued
     * meal batch and a different exact household food item.  It deliberately does not install
     * a scene lease, body, child, or observed food receipt; a normal loaded player visit must
     * make both population-owned lifecycles progress through their production executors.
     */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> settlementHouseholdLifeConfiguration(WorldId worldId, long seed) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> provision = settlementProvisionConfiguration(worldId, seed);
        FrontierWorldState state = provision.initialState(); Settlement settlement = state.bootstrap().settlements().getFirst();
        SubjectId depot = FrontierWorldState.depotId(settlement.id()); SubjectId food = new SubjectId("item:household-life-bread");
        state = state.withInventory(state.inventory().store(new ExactItemStack(food, settlement.id(), PopulationBirthProcess.BREAD, 1,
                new InventoryCustody.ContainerSlot(depot, 2))));
        List<ProposedEvent> planned = PopulationBirthProcess.planReview(state, PopulationBirthProcess.review(settlement.id(), 1, 100L));
        ResidentBirthStarted started = planned.stream().map(ProposedEvent::payload).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow(() -> new IllegalStateException("household-life fixture did not start its birth"));
        state = PopulationBirthProcess.reduceStarted(state, settlement.id(), started);
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(started.job().id());
        // A normal unloaded reference depot would take the COLD food branch at planning time.
        // This player-loadable fixture explicitly declares the alternative pending physical
        // branch, without pretending that food was observed or a care scene was admitted.
        io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent intent = new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent(
                job.consumptionIntentId(), io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind.EXACT_ITEM_CONSUMPTION,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus.PREPARED, job.id(),
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.populationBirthConsumption(job.id(), job.foodItemId()),
                new FixedPosition(FixedScalar.whole(job.position().x()), FixedScalar.whole(job.position().y()), FixedScalar.whole(job.position().z())),
                0, io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition.EXACT_ITEM_CONSUMED_OBSERVED,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.POPULATION_BIRTH);
        state = PopulationBirthProcess.reducePrepared(state, settlement.id(), intent);
        // The fixture describes a durable already-prepared command.  Production attaches this
        // binding in PhysicalIntentLifecycleCapabilities before an executor can read the intent.
        state = state.withChanges(FrontierWorldStateUpdate.begin().fencedRecovery(
                FencedRecoveryPhysicalIntentSupport.prepared(state.fencedRecovery(), intent, FencedRecoveryAsset.EFFECT)));
        return new FrontierEngineConfiguration<>(provision.worldId(), state, provision.initialInstant(), provision.commandPlanner(),
                provision.scheduledPlanner(), provision.reducer(), new FrontierWorldStateCodec(state.bootstrap()), provision.projectionMapper(),
                provision.limits(), List.of(), provision.transactionCommitter(), provision.stateValidator());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> routeSceneReturnConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RouteSceneReturnFixture fixture = FrontierDevelopmentScenarios.routeSceneReturnFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hotScoutSightingConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RouteSceneReturnFixture fixture = FrontierDevelopmentScenarios.hotScoutSightingFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false, true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hotScoutInterceptConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RouteSceneReturnFixture fixture = FrontierDevelopmentScenarios.hotScoutInterceptFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false, true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hotScoutPatrolRecoveryConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.AmbientScoutPatrolFixture fixture = FrontierDevelopmentScenarios.hotScoutPatrolRecoveryFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false, true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> operationAssemblyConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.OperationAssemblyFixture fixture = FrontierDevelopmentScenarios.operationAssemblyFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> healthQuarantineConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HealthQuarantineFixture fixture = FrontierDevelopmentScenarios.healthQuarantineFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> medicalTreatmentConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MedicalTreatmentFixture fixture = FrontierDevelopmentScenarios.medicalTreatmentFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    /**
     * One player-loadable service-work precondition. The fixture retains an ordinary pending
     * local-containment task, one depot reagent and one infection cell, but neither a worker
     * lease nor an effect receipt. A loaded depot and the normal service scan must perform the
     * complete admission and materialized work.
     */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> serviceDecontaminationConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.ServiceDecontaminationFixture fixture = FrontierDevelopmentScenarios.serviceDecontaminationFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> residentTransitConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.ResidentTransitFixture fixture = FrontierDevelopmentScenarios.residentTransitFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), true);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> productionInputTheftConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MaterializedProductionFixture fixture = FrontierDevelopmentScenarios.materializedProductionInputTheftFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> productionWorkConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MaterializedProductionFixture fixture = FrontierDevelopmentScenarios.materializedProductionWorkFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    /**
     * A mature field at its first retained crop station. The fixture establishes only ordinary
     * canonical preparation and COLD traversal; a real player visit must still admit the exact
     * farmer scene and perform every visible crop effect.
     */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> resourceSiteHarvestConfiguration(WorldId worldId, long seed) {
        FrontierResourceSiteHarvestFixture.Fixture fixture = FrontierResourceSiteHarvestFixture.create(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> productionWorkerDeathConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MaterializedProductionFixture fixture = FrontierDevelopmentScenarios.materializedProductionWorkerDeathFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> productionObstructionLivenessConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MaterializedProductionFixture fixture = FrontierDevelopmentScenarios.materializedProductionObstructionLivenessFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    /**
     * Read-only two-owner precondition for the native scheduler proof. The first exact repair
     * waits on an unvisited maintenance source; the second retains independent cargo and crew.
     */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> routeMaintenanceColdSourceFairnessConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RouteMaintenanceFairnessFixture fixture = FrontierDevelopmentScenarios.routeMaintenanceColdSourceFairnessFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> routePatrolConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RoutePatrolFixture fixture = FrontierDevelopmentScenarios.routePatrolFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules(), false);
    }

    /**
     * Test-only surveyed rise on Northwatch's normal supply corridor. The immutable terrain
     * provider remains a datum at y=63; the ordinary graybox plan owns the exact gray-concrete
     * ramp fill beneath every raised route carpet. The fixture itself writes no Minecraft block.
     */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> steppedRouteConfiguration(WorldId worldId, long seed) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = FrontierWorldRuntimeDefinition.configuration(worldId, seed, false);
        FrontierWorldState state = base.initialState();
        SubjectId settlementId = state.bootstrap().settlements().getFirst().id();
        List<BlockPosition> baseline = FrontierRouteNetwork.supplyWaypoints(state.bootstrap(), settlementId);
        BlockPosition origin = baseline.getFirst();
        List<BlockPosition> declared = new ArrayList<>();
        declared.add(origin);
        // Step out west before climbing. The grade stays clear of the retained local flat
        // carriageway, so every new support remains an ordinary player-placeable block.
        declared.add(origin.offset(0, 0, -3));
        declared.add(origin.offset(-4, 0, -3));
        declared.add(origin.offset(-6, 2, -3));
        declared.add(origin.offset(-8, 0, -3));
        declared.add(origin.offset(-8, 0, 36));
        // Join at the trunk's westward continuation rather than turning back across the same
        // surveyed cells to the lane point; a traversal topology may not encode a retraced
        // centre-line under duplicate node identities.
        declared.addAll(baseline.subList(2, baseline.size()));
        RouteTopology topology = state.routeTopology().replaceSupplyRoute(state.bootstrap(), settlementId, declared);
        return configured(worldId, state.withRouteTopology(topology), base.initialInstant(), base.initialSchedules(), false);
    }

    static Map<String, Profile> catalog(Profile... profiles) {
        Map<String, Profile> result = new LinkedHashMap<>();
        for (Profile profile : profiles) {
            if (result.putIfAbsent(profile.id(), profile) != null) throw new IllegalArgumentException("duplicate Frontier v3 test fixture profile: " + profile.id());
        }
        return Collections.unmodifiableMap(result);
    }

    private static Catalog loadCatalog() {
        Properties properties = new Properties();
        try (InputStream stream = FrontierV3FixtureCatalog.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) throw new IllegalStateException("missing Frontier v3 test fixture catalog resource");
            properties.load(stream);
        } catch (IOException failure) {
            throw new IllegalStateException("cannot read Frontier v3 test fixture catalog", failure);
        }
        String listed = required(properties, "profiles");
        List<Profile> profiles = new java.util.ArrayList<>();
        for (String rawId : listed.split(",", -1)) {
            String id = rawId.trim();
            if (id.isEmpty()) throw new IllegalStateException("blank Frontier v3 test fixture profile id");
            String provider = required(properties, id + ".provider");
            BiFunction<WorldId, Long, FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection>> factory = PROVIDERS.get(provider);
            if (factory == null) throw new IllegalStateException("unknown Frontier v3 test fixture provider: " + provider);
            profiles.add(new Profile(id, provider, required(properties, id + ".ruleset"), required(properties, id + ".source"), required(properties, id + ".runner"),
                    required(properties, id + ".assertion"), factory));
        }
        Map<String, Profile> byId = catalog(profiles.toArray(Profile[]::new));
        String defaultProfile = required(properties, "default");
        if (!byId.containsKey(defaultProfile)) throw new IllegalStateException("Frontier v3 test fixture catalog default is not declared: " + defaultProfile);
        return new Catalog(defaultProfile, byId);
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("missing Frontier v3 test fixture catalog entry: " + key);
        return value;
    }

    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> withReserve(FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base,
                                                                                                           boolean autonomousInterception) {
        Settlement settlement = base.initialState().bootstrap().settlements().getFirst(); SubjectId depot = FrontierWorldState.depotId(settlement.id());
        int remaining = SettlementProvisionProcess.reserveRequirement(base.initialState(), settlement.id()); ExactInventory inventory = base.initialState().inventory(); int ordinal = 0;
        while (remaining > 0) {
            int count = Math.min(63, remaining);
            inventory = inventory.store(new ExactItemStack(new SubjectId("item:development-supply-reserve-" + ordinal), settlement.id(), "minecraft:bread", count,
                    new InventoryCustody.ContainerSlot(depot, ordinal + 1)));
            remaining -= count; ordinal++;
        }
        return configured(base.worldId(), base.initialState().withInventory(inventory), base.initialInstant(), base.initialSchedules(), autonomousInterception);
    }

    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configured(WorldId worldId, FrontierWorldState state,
                                                                                                         SimInstant instant, List<ScheduledAction> schedules,
                                                                                                         boolean autonomousInterception) {
        return configured(worldId, state, instant, schedules, autonomousInterception, false);
    }

    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configured(WorldId worldId, FrontierWorldState state,
                                                                                                         SimInstant instant, List<ScheduledAction> schedules,
                                                                                                         boolean autonomousInterception, boolean freezeScoutProgress) {
        return new FrontierEngineConfiguration<>(worldId, state, instant, FrontierWorldRuntimeDefinition::planCommand,
                (candidate, action) -> freezeScoutProgress ? frozenScoutSightingProgress(candidate, action)
                        : FrontierWorldRuntimeDefinition.planScheduled(candidate, action, autonomousInterception),
                FrontierWorldRuntimeDefinition::reduce, new FrontierWorldStateCodec(state.bootstrap()), FrontierWorldProjectionCompiler::compile,
                new EngineLimits(4_096, 1_200L, 4_096), schedules, TransactionCommitter.noOp(), FrontierWorldStateTransitionValidator.INSTANCE);
    }

    private static List<ProposedEvent> frozenScoutSightingProgress(FrontierWorldState state, ScheduledAction action) {
        if (action.subject().equals(new SubjectId("operation:supply-1-2")) && action.kind().equals("frontier.operation.progress")) {
            return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Cancelled(action.id())));
        }
        return FrontierWorldRuntimeDefinition.planScheduled(state, action, false);
    }

    public record Profile(String id, String provider, String rulesetId, String sourceProfile, String allowedRunner, String requiredAssertion,
                          BiFunction<WorldId, Long, FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection>> factory) {
        public Profile {
            if (id == null || id.isBlank() || provider == null || provider.isBlank() || rulesetId == null || rulesetId.isBlank() || sourceProfile == null || sourceProfile.isBlank() || allowedRunner == null || allowedRunner.isBlank()
                    || requiredAssertion == null || requiredAssertion.isBlank() || factory == null) throw new IllegalArgumentException("invalid Frontier v3 test fixture profile");
        }
    }

    private record Catalog(String defaultProfile, Map<String, Profile> profiles) { }
}
