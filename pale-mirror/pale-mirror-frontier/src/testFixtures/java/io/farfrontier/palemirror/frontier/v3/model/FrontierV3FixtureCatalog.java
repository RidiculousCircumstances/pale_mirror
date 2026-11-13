package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.EngineLimits;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.kernel.TransactionCommitter;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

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

  /**
   * Test-only catalog: an alternate immutable ruleset must be named here and in the profile file.
   */
  private static final Map<String, FrontierRuleset> RULESETS = Map.ofEntries(
          Map.entry("ranged-r34", FrontierRulesets.installed("frontier-v3-ranged-guards-r34")),
          Map.entry("restaurant-r38", FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")),
          Map.entry("leisure-r37", FrontierRulesets.installed("frontier-v3-leisure-seats-r37")),
          Map.entry("living-r36", FrontierRulesets.installed("frontier-v3-living-residents-r36")),
          Map.entry("clinical-r35", FrontierRulesets.installed("frontier-v3-clinical-care-r35")),Map.entry("wood-production-r29",
        FrontierRulesets.installed("frontier-v3-wood-production-graybox-r29")),
            Map.entry("textiles-r32", FrontierRulesets.installed("frontier-v3-textiles-terrain-r32")),
            Map.entry("simulation-baseline-r31", FrontierRulesets.installed("frontier-v3-simulation-baseline-r31")),
            Map.entry("wood-demand-r30", FrontierRulesets.installed("frontier-v3-wood-demand-graybox-r30")),
            Map.entry("production", FrontierRulesets.production()),
            Map.entry("simulation-terrain-r31", FrontierRulesets.installed("frontier-v3-simulation-terrain-r31")),
            Map.entry("tool-graybox", FrontierRulesets.toolGraybox()),
            Map.entry("expedition-candidate", FrontierRulesets.installed("frontier-v3-expedition-candidate-r2")),
            Map.entry("quarry-graybox", FrontierRulesets.installed("frontier-v3-quarry-graybox-r4")),
            Map.entry("quarry-front", FrontierRulesets.installed("frontier-v3-quarry-graybox-r7")),
            Map.entry("fuelled-quarry", FrontierRulesets.fuelledQuarryGraybox()),
            Map.entry("supply-quarry", FrontierRulesets.supplyQuarryGraybox()),
            Map.entry("market-quarry", FrontierRulesets.marketQuarryGraybox()),
            Map.entry("forestry-r28", FrontierRulesets.installed("frontier-v3-forestry-graybox-r28")),
            Map.entry("quarry-r22", FrontierRulesets.installed("frontier-v3-quarry-graybox-r22")));
    private static final Map<String, BiFunction<WorldId, Long, FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection>>> PROVIDERS = Map.ofEntries(
            Map.entry("rangedGuardWorld", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("ranged-r34"))),
            Map.entry("northwatchStationWork", (world, seed) -> fungibleProductionWorkConfiguration(world, seed, false, true, RULESETS.get("clinical-r35"))),
            Map.entry("northwatchRestaurant", NorthwatchRestaurantFixture::configuration),
            Map.entry("northwatchLeisure", NorthwatchLeisureFixture::configuration),
            Map.entry("northwatchWorld", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("clinical-r35"))),
            Map.entry("world", FrontierWorldRuntimeDefinition::configuration),
            Map.entry("northwatchAccess", NorthwatchAccessFixture::configuration),
              Map.entry("northwatchDining", NorthwatchDiningFixture::configuration),
              Map.entry(
                  "northwatchRoutines",
                  (world, seed) -> NorthwatchDiningFixture.configuration(world, seed, true)),
            Map.entry("clinicalCare", ClinicalCareFixture::configuration),
            Map.entry("authoredBuildingsWorld", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("simulation-terrain-r31"))),
            Map.entry("peacefulGuards", PeacefulGuardFixture::configuration),
            Map.entry("equipmentRepair", (world, seed) -> equipmentWorkConfiguration(world, seed, true)),
            Map.entry("equipmentManufacture", (world, seed) -> equipmentWorkConfiguration(world, seed, false)),
            Map.entry("woodProductionWorld", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("wood-demand-r30"))),
            Map.entry("forestryWorld", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("forestry-r28"))),
            Map.entry("forestryEquipped", ForestryFixture::configuration),
            Map.entry("forestryReserve", ForestryFixture::reserveConfiguration),
            Map.entry("quarryR22World", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("quarry-r22"))),
            Map.entry("quarryWorld", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("quarry-graybox"))),
            Map.entry("fuelledQuarryWorld", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("fuelled-quarry"))),
            Map.entry("supplyQuarryWorld", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("supply-quarry"))),
            Map.entry("distributedQuarryWorld", (world, seed) -> FrontierWorldRuntimeDefinition.configuration(world, seed, RULESETS.get("market-quarry"))),
            Map.entry("consolidatedTrade", FrontierV3FixtureCatalog::consolidatedTradeConfiguration),
            Map.entry("buyerCollection", FrontierV3FixtureCatalog::buyerCollectionConfiguration),
            Map.entry("quarryFront", QuarryFrontFixture::configuration),
            Map.entry("storageGround", StorageGroundFixture::configuration),
            Map.entry("goodsShipment", FrontierV3FixtureCatalog::goodsShipmentConfiguration),
            Map.entry("expeditionProvisioning", FrontierV3FixtureCatalog::expeditionProvisioningConfiguration),
            Map.entry("residentMeal", FrontierV3FixtureCatalog::residentMealConfiguration),
            Map.entry("textileWorld", FrontierV3FixtureCatalog::textileConfiguration),
            Map.entry("communalDining", FrontierV3FixtureCatalog::communalDiningConfiguration),
            Map.entry("residentMealClaimedSource", FrontierV3FixtureCatalog::residentMealClaimedSourceConfiguration),
            Map.entry("residentMealAfterColdTake", FrontierV3FixtureCatalog::residentMealAfterColdTakeConfiguration),
            Map.entry("residentWorkerMeal", FrontierV3FixtureCatalog::residentWorkerMealConfiguration),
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
            Map.entry("hotScoutPatrolRecovery", FrontierV3FixtureCatalog::hotScoutPatrolRecoveryConfiguration),
            Map.entry("healthQuarantine", FrontierV3FixtureCatalog::healthQuarantineConfiguration),
            Map.entry("medicalTreatment", FrontierV3FixtureCatalog::medicalTreatmentConfiguration),
            Map.entry("serviceDecontamination", FrontierV3FixtureCatalog::serviceDecontaminationConfiguration),
            Map.entry("residentTransit", FrontierV3FixtureCatalog::residentTransitConfiguration),
            Map.entry("productionWork", FrontierV3FixtureCatalog::productionWorkConfiguration),
            Map.entry("fungibleProductionWork", FrontierV3FixtureCatalog::fungibleProductionWorkConfiguration),
            Map.entry("bakeryFreshJob", FrontierV3FixtureCatalog::bakeryFreshJobConfiguration),
            Map.entry("fungibleProductionTwoLotWork", FrontierV3FixtureCatalog::fungibleProductionTwoLotWorkConfiguration),
            Map.entry("resourceSiteHarvest", FrontierV3FixtureCatalog::resourceSiteHarvestConfiguration),
            Map.entry("concurrentFieldHarvest", FrontierV3FixtureCatalog::concurrentFieldHarvestConfiguration),
            Map.entry("resourceSiteHarvest65", FrontierV3FixtureCatalog::resourceSiteHarvest65Configuration),
            Map.entry("resourceSiteHarvest65AfterColdPart", FrontierV3FixtureCatalog::resourceSiteHarvest65AfterColdPartConfiguration),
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

    /** Immutable composition input, available before any world chunks or runtime exist. */
    public static FrontierRuleset ruleset(String profileId) {
        return Objects.requireNonNull(RULESETS.get(profile(profileId).rulesetId()), "undeclared fixture ruleset");
    }
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> goodsShipmentConfiguration(WorldId worldId, long seed) {
        var state = ShipmentFixture.initial(worldId, seed);
        return configured(worldId, state, SimInstant.ZERO, tradeSchedules(state, List.of(io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.progress(ShipmentFixture.ID, 1))));
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> autonomousGoodsConfiguration(WorldId worldId, long seed) {
        return autonomousGoodsConfiguration(worldId, seed, FrontierRulesets.production());
    }
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> consolidatedTradeConfiguration(WorldId worldId, long seed) {
        var state = ConsolidatedTradeFixture.initial(worldId, seed, true);
        var seller = state.companies().goodsTrade().participants().participants().get(new SubjectId("settlement:1"));
        var schedules = new ArrayList<>(tradeSchedules(state, List.of(GoodsParticipantProcess.review(seller.party().id(), 400),
                GoodsParticipantProcess.review(seller.known().getFirst().party().id(), 401))));
        for (var resident : state.humanPopulation().residents().values()) schedules.add(ResidentNeedProcess.review(resident.id(),
                state.humanPopulation().nutrition(resident.id()).nextThresholdTick(state.bootstrap().ruleset().residentLife(),
                        resident.characteristics().effectiveMetabolismPermille(0))));
        return configured(worldId, state, SimInstant.ZERO, schedules);
    }
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> buyerCollectionConfiguration(WorldId worldId, long seed) {
        var state = BuyerCollectionFixture.initial(worldId, seed);
        var seller = state.companies().goodsTrade().participants().participants().get(new SubjectId("settlement:1"));
        var schedules = new ArrayList<>(tradeSchedules(state, List.of(GoodsParticipantProcess.review(seller.party().id(), 400),
                GoodsParticipantProcess.review(seller.known().getFirst().party().id(), 401))));
        for (var resident : state.humanPopulation().residents().values()) schedules.add(ResidentNeedProcess.review(resident.id(),
                state.humanPopulation().nutrition(resident.id()).nextThresholdTick(state.bootstrap().ruleset().residentLife(),
                        resident.characteristics().effectiveMetabolismPermille(0))));
        return configured(worldId, state, SimInstant.ZERO, schedules);
    }

    /** Finite native preconditions only: no pre-created mission, cargo receipt or journey. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> expeditionProvisioningConfiguration(WorldId worldId, long seed) {
        var base = autonomousGoodsConfiguration(worldId, seed, RULESETS.get("expedition-candidate"));
        var state = base.initialState();
        var resources = state.inventory().fungibleResources();
        var population = state.humanPopulation();
        for (var resident : state.humanPopulation().residents().values()) {
            if (!resident.settlementId().equals(new SubjectId("settlement:1"))) continue;
            population = population.withProfile(resident.withCharacteristics(resident.characteristics().withBaseMetabolism(4_000)));
            for (int slot = 0; slot < 9; slot++) {
                var suffix = resident.id().value().replace(':', '-') + "/" + slot;
                var lot = new SubjectId("lot:expedition-fixture/" + suffix);
                resources = resources.issue(new ResourceLot(lot, resident.settlementId(), "minecraft:stone", 64,
                        "fixture:finite-personal-equipment", List.of()), new CustodyAccount(
                        new SubjectId("custody:expedition-fixture/" + suffix), new ResourceCustody.Actor(resident.id()),
                        Map.of(lot, 64), Map.of(), java.util.Optional.of(UnitInventoryPresentation.slots().get(slot))));
            }
        }
        state = state.withInventory(state.inventory().withFungibleResources(resources));
        state = state.withChanges(FrontierWorldStateUpdate.begin().humanPopulation(population));
        // The narrow commerce fixture parks activity until48000. A native
        // provisioning story must run the ordinary selector/need clocks now,
        // otherwise loaded food cannot be eaten during its outbound journey.
        var schedules = new ArrayList<>(base.initialSchedules().stream().filter(action ->
                !action.kind().equals(ResidentActivityProcess.REVIEW)).toList());
        for (var resident : state.humanPopulation().residents().values()) {
            schedules.add(ResidentActivityProcess.review(resident.id(), 1));
            schedules.add(ResidentNeedProcess.review(resident.id(),
                    state.humanPopulation().nutrition(resident.id()).nextThresholdTick(state.bootstrap().ruleset().residentLife(),
                            resident.characteristics().effectiveMetabolismPermille(0))));
        }
        return configured(worldId, state, SimInstant.ZERO, schedules);
    }
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> autonomousGoodsConfiguration(WorldId worldId, long seed,
                                                                                                                       FrontierRuleset rules) {
        var state = AutonomousTradeFixture.initial(worldId, seed, rules);
        var seller = state.companies().goodsTrade().participants().participants().get(new SubjectId("settlement:1"));
        return configured(worldId, state, SimInstant.ZERO, tradeSchedules(state, List.of(
                io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.review(seller.party().id(), 1),
                io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.review(seller.known().getFirst().party().id(), 2))));
    }

    /** Narrow trade fixtures retain wakeable clocks without running an unrelated population day. */
    private static List<ScheduledAction> tradeSchedules(FrontierWorldState state, List<ScheduledAction> trade) {
        var schedules = new ArrayList<>(trade);
        state.humanPopulation().residents().keySet().stream().sorted().forEach(actor -> schedules.add(
                io.farfrontier.palemirror.frontier.v3.process.ResidentActivityProcess.review(actor, 48_000L)));
        return List.copyOf(schedules);
    }


    /**
     * COLD custody/restart fixture with a declared level terminal apron. The ordinary
     * rigid escort formation extends past the final corner onto terrain; an unequal
     * support there correctly rejects travel, which is not this fixture's subject.
     * All production movement, resource and obstruction guards remain unchanged.
     */

    /** Same level-apron custody fixture, frozen after real assembly for scene/restart boundary checks. */


    /** Native templates supply an immutable translated manifest, never relocate a live actor. */

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> settlementAssaultConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.settlementAssaultFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> settlementAssaultConfiguration(FrontierBootstrap bootstrap) {
        var fixture = FrontierDevelopmentScenarios.settlementAssaultFixture(bootstrap);
        return configured(bootstrap.worldId(), fixture.state(), fixture.instant(), fixture.schedules());
    }

    /** Candidate-bound approach fixture: mobilisation has departed, but no COLD edge is pre-run. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> expeditionMarchConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.startedSettlementAssaultFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), List.of());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> multiFrontPressureConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MultiFrontPressureFixture fixture = FrontierDevelopmentScenarios.multiFrontPressureFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> coldBomberAftermathConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.coldBomberAftermathFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> defenderEquipmentConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.defenderEquipmentFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> defenderEquipmentReturnConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.SettlementAssaultFixture fixture = FrontierDevelopmentScenarios.defenderEquipmentReturnFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> engineeringEquipmentConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RouteConstructionFixture fixture = FrontierDevelopmentScenarios.engineeringEquipmentFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> engineeringWorksiteConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RouteConstructionFixture fixture = FrontierDevelopmentScenarios.engineeringWorksiteFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hiveGrowthConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HiveGrowthFixture fixture = FrontierDevelopmentScenarios.hiveGrowthFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hiveMobilizationConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HiveMobilizationFixture fixture = FrontierDevelopmentScenarios.hiveMobilizationFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hiveReturnConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HiveMobilizationFixture fixture = FrontierDevelopmentScenarios.hiveReturnFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hiveNutrientTransferConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HiveNutrientTransferFixture fixture = FrontierDevelopmentScenarios.hiveNutrientTransferFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> settlementProvisionConfiguration(WorldId worldId, long seed) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = FrontierWorldRuntimeDefinition.configuration(worldId, seed);
        FrontierWorldState state = base.initialState(); Settlement settlement = state.bootstrap().settlements().getFirst(); SubjectId depot = FrontierWorldState.depotId(settlement.id());
        SubjectId bread = new SubjectId("item:provision-fixture-bread"); int rations = settlement.residents().size();
        ExactItemStack stack = new ExactItemStack(bread, settlement.id(), SettlementFoodPolicy.BREAD, 64, new InventoryCustody.ContainerSlot(depot, 1));
        List<SubjectId> recipients = state.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .map(ResidentProfile::id).sorted().toList();
        HumanPopulation population = state.humanPopulation();
        for (SubjectId recipient : recipients) population = population.resolveNutrition(recipient, 1, false);
        SettlementProvision provision = SettlementProvision.started(settlement.id(), 2, 0L, rations, recipients,
                List.of(new SettlementRationAllocation(bread, recipients)));
        PhysicalIntent intent = new PhysicalIntent(new PhysicalIntentId("intent:settlement-provision-1-2-0"), PhysicalIntentKind.EXACT_ITEM_CONSUMPTION,
                PhysicalIntentStatus.PREPARED, settlement.id(), PhysicalIntentRoleBinding.settlementProvisionConsumption(settlement.id(), bread), new FixedPosition(FixedScalar.whole(settlement.anchor().x()),
                FixedScalar.whole(settlement.anchor().y()), FixedScalar.whole(settlement.anchor().z())), 0, PhysicalPostcondition.EXACT_ITEM_CONSUMED_OBSERVED,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.SETTLEMENT_PROVISION);
        state = state.withInventory(state.inventory().store(stack)).withHumanPopulation(population.withProvision(provision.beginPhysical(intent.id())))
                .preparePhysicalIntent(intent);
        return new FrontierEngineConfiguration<>(base.worldId(), state, SimInstant.ZERO, base.commandPlanner(), base.scheduledPlanner(), base.reducer(),
                new FrontierWorldStateCodec(state.bootstrap()), base.projectionMapper(), base.limits(), List.of(), base.transactionCommitter(), base.stateValidator());
    }


    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> hotScoutPatrolRecoveryConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.AmbientScoutPatrolFixture fixture = FrontierDevelopmentScenarios.hotScoutPatrolRecoveryFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }


    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> healthQuarantineConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.HealthQuarantineFixture fixture = FrontierDevelopmentScenarios.healthQuarantineFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> medicalTreatmentConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MedicalTreatmentFixture fixture = FrontierDevelopmentScenarios.medicalTreatmentFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    /**
     * One player-loadable service-work precondition. The fixture retains an ordinary pending
     * local-containment task, one depot reagent and one infection cell, but neither a worker
     * lease nor an effect receipt. A loaded depot and the normal service scan must perform the
     * complete admission and materialized work.
     */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> serviceDecontaminationConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.ServiceDecontaminationFixture fixture = FrontierDevelopmentScenarios.serviceDecontaminationFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> residentTransitConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.ResidentTransitFixture fixture = FrontierDevelopmentScenarios.residentTransitFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> productionInputTheftConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MaterializedProductionFixture fixture = FrontierDevelopmentScenarios.materializedProductionInputTheftFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> equipmentWorkConfiguration(WorldId world, long seed, boolean repair) {
        var fixture = EquipmentWorkFixture.create(world, seed, repair);
        return configured(world, fixture.state(), SimInstant.ZERO, List.of(ProductionProcess.complete(fixture.job(), 300)));
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> productionWorkConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MaterializedProductionFixture fixture = FrontierDevelopmentScenarios.materializedProductionWorkFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    /** Ordinary fungible admission and station-local COLD labor; no job/progress/output is injected. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> fungibleProductionWorkConfiguration(WorldId worldId, long seed) {
        return fungibleProductionWorkConfiguration(worldId, seed, false, false);
    }

    /** A naturally admitted bread job before any transfer; the pilot observes the entire bakery cycle. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> bakeryFreshJobConfiguration(WorldId worldId, long seed) {
        return fungibleProductionWorkConfiguration(worldId, seed, false, true);
    }

    /** The same ordinary work path, with two distinct 32-unit wheat lots in COLD depot custody. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> fungibleProductionTwoLotWorkConfiguration(WorldId worldId, long seed) {
        return fungibleProductionWorkConfiguration(worldId, seed, true, false);
    }

    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> fungibleProductionWorkConfiguration(WorldId worldId, long seed,
                                                                                                                                    boolean twoLots, boolean freshJob) {
        return fungibleProductionWorkConfiguration(worldId, seed, twoLots, freshJob, FrontierRulesets.production());
    }
    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> fungibleProductionWorkConfiguration(WorldId worldId, long seed,
            boolean twoLots, boolean freshJob, FrontierRuleset rules) {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(worldId, seed, rules));
        if (twoLots) state = splitFixtureWheat(state);
        SubjectId settlement = new SubjectId("settlement:1");
        var starts=new ArrayList<ScheduledAction>();
        if(rules.goodsTrade().supplyPlanning().economics().isPresent()) {
            // A current-world economic plan, unlike the legacy profile, must first publish demand.
            // Low initial pantry stock is a prerequisite, never a manufactured work/output receipt.
            var pantry=CommunalDiningPlan.initialFoodStorage(state.bootstrap(),settlement);
            var ledger=state.inventory().fungibleResources();
            var account=FungibleResourceCustodySupport.accountAtContainer(state,pantry).orElseThrow();
            var bread=new LinkedHashMap<SubjectId,Integer>();
            for(var entry:account.lotQuantities().entrySet())
                if(ledger.lots().get(entry.getKey()).itemKind().equals("minecraft:bread"))bread.put(entry.getKey(),entry.getValue());
            state=state.withInventory(state.inventory().withFungibleResources(ledger.destroy(account.id(),bread,Map.of())));
            var machine=ProductionStationDirectory.require(state.inventory(),new SubjectId("station:structure-1-workshop-bakery"));
            var fuel=FungibleResourceCustodySupport.accountAtContainer(state,machine.id(),ContainerSectionId.FUEL);
            var coal=new SubjectId("lot:station-facing-initial-fuel");
            var staging=new SubjectId("custody:station-facing-initial-fuel");
            ledger=state.inventory().fungibleResources().issue(new ResourceLot(coal,settlement,"minecraft:coal",64,
                    "fixture:finite-station-fuel",List.of()),new CustodyAccount(staging,
                    new ResourceCustody.Container(machine.id(),ContainerSectionId.FUEL),Map.of(coal,64),Map.of()));
            if(fuel.isPresent())ledger=ledger.transfer(staging,fuel.orElseThrow().id(),Map.of(coal,64),Map.of());
            state=state.withInventory(state.inventory().withFungibleResources(ledger));
            starts.add(GoodsParticipantProcess.review(settlement,1L));
        }
        StrategicObjective objective = new StrategicObjective(new SubjectId("objective:development-fungible-production"), settlement,
                StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD, java.util.Optional.empty(), 1, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(new SubjectId("task:development-fungible-production"), objective.id(), settlement,
                StrategicTaskKind.PRODUCE_AT_STATION, java.util.Optional.empty(),
                List.of(StrategicTaskRequirement.ACTIVE_PRODUCTION_FACILITY, StrategicTaskRequirement.AVAILABLE_PRODUCTION_INPUT), List.of(), StrategicTaskStatus.PENDING);
        state = state.withStrategicPlans(state.strategicPlans().addObjective(objective).addTask(task));
        starts.add(ProductionProcess.start(task,200L));
        var engine = io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines.createCanonicalStateAccess(
                configured(worldId, state, SimInstant.ZERO, starts));
        for (int step = 0; step < 300; step++) {
            var checkpoint = engine.checkpoint();
            if (checkpoint.schedules().isEmpty()) break;
            var due = engine.nextExecutionBoundary().orElseThrow();
            engine.advanceTo(new SimInstant(Math.max(checkpoint.instant().ticks(), due.ticks())),
                    new io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget(100, 100));
            var current = engine.canonicalState().state();
            var selected=current.productionJobs().get(new SubjectId("job:production-development-fungible-production"));
            if (selected != null && selected
                    .stationWork().filter(work -> freshJob ? work.phase() == StationWorkState.Phase.DEPOT_PICKUP
                            : work.phase() == StationWorkState.Phase.PROCESSING
                            && StationWorkLabour.progress(current, selected)
                                .filter(progress -> progress.running() && !progress.complete()).isPresent()).isPresent()) {
                var boundary = engine.checkpoint();
                return configured(worldId, current, boundary.instant(), boundary.schedules());
            }
        }
        throw new IllegalStateException("fungible production fixture did not reach its ordinary bakery boundary");
    }

    private static FrontierWorldState splitFixtureWheat(FrontierWorldState state) {
        SubjectId accountId = new SubjectId("custody:container-1-depot");
        FungibleResourceLedger resources = state.inventory().fungibleResources();
        CustodyAccount account = resources.accounts().get(accountId);
        if (account == null || account.lotQuantities().size() != 1 || !account.claimQuantities().isEmpty())
            throw new IllegalStateException("two-lot fixture lacks its exact unclaimed depot stock");
        SubjectId originalId = account.lotQuantities().keySet().iterator().next();
        ResourceLot original = resources.lots().get(originalId);
        if (original == null || !original.itemKind().equals("minecraft:wheat") || original.quantity() != 64
                || account.lotQuantities().get(originalId) != 64)
            throw new IllegalStateException("two-lot fixture cannot split foreign wheat stock");
        SubjectId firstId = new SubjectId("lot:production-two-field-first");
        SubjectId secondId = new SubjectId("lot:production-two-field-second");
        Map<SubjectId, Integer> portions = Map.of(firstId, 32, secondId, 32);
        Map<SubjectId, ResourceLot> lots = new LinkedHashMap<>(resources.lots());
        lots.remove(originalId);
        lots.put(firstId, new ResourceLot(firstId, original.economicOwnerId(), "minecraft:wheat", 32,
                "fixture:two-field-first", List.of()));
        lots.put(secondId, new ResourceLot(secondId, original.economicOwnerId(), "minecraft:wheat", 32,
                "fixture:two-field-second", List.of()));
        Map<SubjectId, CustodyAccount> accounts = new LinkedHashMap<>(resources.accounts());
        accounts.put(accountId, new CustodyAccount(accountId, account.custody(), portions, Map.of()));
        return state.withInventory(state.inventory().withFungibleResources(
                new FungibleResourceLedger(lots, resources.claims(), accounts, resources.bindings())));
    }

    /**
     * A mature field at its first retained crop station. The fixture establishes only ordinary
     * canonical preparation and COLD traversal; a real player visit must still admit the exact
     * farmer scene and perform every visible crop effect.
     */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> resourceSiteHarvestConfiguration(WorldId worldId, long seed) {
        FrontierResourceSiteHarvestFixture.Fixture fixture = FrontierResourceSiteHarvestFixture.create(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> concurrentFieldHarvestConfiguration(WorldId worldId, long seed) {
        var fixture = FrontierResourceSiteHarvestFixture.createConcurrent(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> resourceSiteHarvest65Configuration(WorldId worldId, long seed) {
        FrontierResourceSiteHarvestFixture.Fixture fixture = FrontierResourceSiteHarvestFixture.createWithOneExtraCell(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> resourceSiteHarvest65AfterColdPartConfiguration(WorldId worldId, long seed) {
        FrontierResourceSiteHarvestFixture.Fixture fixture = FrontierResourceSiteHarvestFixture.createWithOneExtraCellAfterColdPart(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> productionWorkerDeathConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MaterializedProductionFixture fixture = FrontierDevelopmentScenarios.materializedProductionWorkerDeathFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> productionObstructionLivenessConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.MaterializedProductionFixture fixture = FrontierDevelopmentScenarios.materializedProductionObstructionLivenessFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    /**
     * Read-only two-owner precondition for the native scheduler proof. The first exact repair
     * waits on an unvisited maintenance source; the second retains independent cargo and crew.
     */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> routeMaintenanceColdSourceFairnessConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RouteMaintenanceFairnessFixture fixture = FrontierDevelopmentScenarios.routeMaintenanceColdSourceFairnessFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> routePatrolConfiguration(WorldId worldId, long seed) {
        FrontierDevelopmentScenarios.RoutePatrolFixture fixture = FrontierDevelopmentScenarios.routePatrolFixture(worldId, seed);
        return configured(worldId, fixture.state(), fixture.instant(), fixture.schedules());
    }

    /** One naturally stocked resident reaches hunger before the rest of the normal world. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> residentMealConfiguration(WorldId worldId, long seed) {
        return residentMealConfiguration(worldId, seed, FrontierRulesets.production());
    }
    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> residentMealConfiguration(
            WorldId worldId, long seed, FrontierRuleset rules) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base =
                FrontierWorldRuntimeDefinition.configuration(worldId, seed, rules);
        FrontierWorldState original = base.initialState();
        SubjectId id = new SubjectId("resident:6-1");
        ResidentCharacteristics previous = original.humanPopulation().resident(id).characteristics();
        ResidentCharacteristics faster = previous.withBaseMetabolism(4_000);
        FrontierWorldState state = original.withHumanPopulation(original.humanPopulation().changeMetabolism(id,
                previous, faster, 0L, original.bootstrap().ruleset().residentLife()));
        // The normal bootstrap stocks this kitchen with one finite ledger lot.
        // The fixture changes only the resident's rate; custody stays on the production path.
        long due = state.humanPopulation().nutrition(id).nextThresholdTick(state.bootstrap().ruleset().residentLife(),
                faster.effectiveMetabolismPermille(0L));
        List<ScheduledAction> schedules = new ArrayList<>(base.initialSchedules());
        schedules.removeIf(action -> action.subject().equals(id) && action.kind().equals(ResidentNeedProcess.REVIEW));
        schedules.add(ResidentNeedProcess.review(id, due));
        return configured(worldId, state, base.initialInstant(), schedules);
    }

    /** Read-only finite crop precondition. No harvested material, station work or outcome is seeded. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> textileConfiguration(WorldId world, long seed) {
        var original = FrontierBootstrapper.create(world, seed, RULESETS.get("textiles-r32"));
        var id = new SubjectId("site:1-cotton-field");
        var plot = FrontierResourceSitePlan.compile(original).get(id).layout();
        var small = new ResourceFieldLayout(1, plot.nextCellId(), plot.cells().subList(0, 4), List.of());
        var bootstrap = new FrontierBootstrap(world, seed, original.bounds(), original.settlements(), original.hive(), original.ruleset(),
                original.terrain(), Map.of(id, small));
        var base = FrontierWorldRuntimeDefinition.configuration(bootstrap); var state = base.initialState();
        var wheat = new SubjectId("site:1-wheat-field");
        var young = ResourceSiteProcess.planPreparation(state, ResourceSiteProcess.preparation(wheat, 0));
        state = ResourceSiteProcess.reducePreparationStarted(state, wheat, (ResourceSitePreparationStarted) young.getFirst().payload());
        state = ResourceSiteProcess.reducePrepared(state, wheat, (ResourceSitePrepared) young.get(1).payload());
        var preparing = ResourceSiteProcess.planPreparation(state, ResourceSiteProcess.preparation(id, 0));
        state = ResourceSiteProcess.reducePreparationStarted(state, id, (ResourceSitePreparationStarted) preparing.getFirst().payload());
        state = ResourceSiteProcess.reducePrepared(state, id, (ResourceSitePrepared) preparing.get(1).payload());
        for (int stage = 0; stage < ResourceSiteLifecycle.MATURE_STAGE; stage++) {
            var current = state.resourceSites().site(id);
            state = ResourceSiteProcess.reduceGrowth(state, id, new ResourceSiteGrowthAdvanced(id, current.growthEpoch(), current.growthStage()));
        }
        state = state.withHumanPopulation(state.humanPopulation().withSchedule(new SubjectId("settlement:1"),
                new SettlementDailySchedule(24_000, List.of(new SettlementDailySchedule.Segment(0, 23_999, SettlementDailySchedule.Window.WORK),
                        new SettlementDailySchedule.Segment(23_999, 24_000, SettlementDailySchedule.Window.FREE)))));
        var schedules = new ArrayList<>(base.initialSchedules());
        schedules.add(StrategicObjectiveProcess.resourceHarvestOpportunity(state, state.resourceSites().site(id), 1, "fixture-initial-ready-crop"));
        return configured(world, state, SimInstant.ZERO, schedules);
    }

    /** Native kitchen precondition only: a resident approaches hunger near the public entrance. */
    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> communalDiningConfiguration(WorldId world, long seed) {
        var base = residentMealConfiguration(world, seed, RULESETS.get("simulation-terrain-r31"));
        var state = base.initialState(); var actor = new SubjectId("resident:6-1");
        var rules = state.bootstrap().ruleset().residentLife(); var people = state.humanPopulation();
        var nutrition = new LinkedHashMap<>(people.nutrition());
        nutrition.put(actor, new ResidentNutrition(ResidentNutritionStatus.NOURISHED, rules.eatBelowUnits() + 100, 0, 0));
        people = new HumanPopulation(people.households(), people.residents(), people.birthJobs(), people.health(), people.quarantines(),
                people.migrations(), people.provisions(), nutrition, people.medicalOperations(), people.schedules(), people.meals(), people.mealResourceObligations());
        var home = state.bootstrap().settlements().get(5);
        var kitchen = home.structures().stream().filter(b -> b.kind() == StructureKind.KITCHEN).findFirst().orElseThrow();
        var entrance = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(kitchen).primaryEntrance().exteriorApproach().getFirst();
        state = state.withHumanPopulation(people).withActorBody(actor, entrance.standingBody());
        var schedules = new ArrayList<>(base.initialSchedules());
        schedules.removeIf(action -> action.subject().equals(actor) && action.kind().equals(ResidentNeedProcess.REVIEW));
        schedules.add(ResidentNeedProcess.review(actor, people.nutrition(actor).nextThresholdTick(rules, 4000)));
        return configured(world, state, SimInstant.ZERO, schedules);
    }

    /** One hungry resident has a real reserved depot bread before any physical TAKE. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> residentMealClaimedSourceConfiguration(
            WorldId worldId, long seed) {
        var base = residentMealConfiguration(worldId, seed);
        FrontierWorldState initial = base.initialState();
        SubjectId resident = new SubjectId("resident:6-1");
        long hungryAt = initial.humanPopulation().nutrition(resident).nextThresholdTick(
                initial.bootstrap().ruleset().residentLife(),
                initial.humanPopulation().resident(resident).characteristics().effectiveMetabolismPermille(0L));
        FrontierWorldState state = initial.withHumanPopulation(initial.humanPopulation().accrueHunger(
                resident, hungryAt, initial.bootstrap().ruleset().residentLife()));
        ResidentMealStarted started = ResidentMealProcess.selectSourceAtYield(state, resident, hungryAt).orElseThrow();
        state = ResidentMealProcess.reduceStarted(state, resident, started);
        if (state.humanPopulation().meals().get(resident).phase() != ResidentMeal.Phase.MOVE
                || !state.inventory().fungibleResources().claims().containsKey(started.meal().claimId()))
            throw new IllegalStateException("claimed-source fixture lacks its resident-owned bread hold");
        long nextNeed = state.humanPopulation().nutrition(resident).nextThresholdTick(
                state.bootstrap().ruleset().residentLife(),
                state.humanPopulation().resident(resident).characteristics().effectiveMetabolismPermille(hungryAt));
        return configured(worldId, state, new SimInstant(hungryAt), List.of(ResidentMealProcess.progress(started.meal(), hungryAt + 1_000L),
                        ResidentActivityProcess.review(resident, hungryAt + 1_000L),
                        ResidentNeedProcess.review(resident, nextNeed)));
    }

    /** A real COLD meal has already moved one claimed bread into the exact resident hand. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> residentMealAfterColdTakeConfiguration(WorldId worldId, long seed) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = residentMealConfiguration(worldId, seed);
        FrontierWorldState initial = base.initialState();
        SubjectId residentId = new SubjectId("resident:6-1");
        Settlement settlement = initial.bootstrap().settlements().get(5);
        SettlementStructure depot = settlement.structures().stream()
                .filter(value -> value.kind() == StructureKind.DEPOT).findFirst().orElseThrow();
        SurfaceAnchor service = ResourceStorageAccess.at(initial, CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), settlement.id())).interactionStation(initial);
        Map<SubjectId, ActorLocation> actors = new LinkedHashMap<>(initial.actorLocations());
        actors.put(residentId, ActorLocation.standingOn(service, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER));
        long hungryAt = initial.humanPopulation().nutrition(residentId).nextThresholdTick(
                initial.bootstrap().ruleset().residentLife(),
                initial.humanPopulation().resident(residentId).characteristics().effectiveMetabolismPermille(0L));
        FrontierWorldState state = initial.withChanges(FrontierWorldStateUpdate.begin()
                .actorLocations(actors).humanPopulation(initial.humanPopulation().accrueHunger(residentId,
                        hungryAt, initial.bootstrap().ruleset().residentLife())));
        ResidentMealStarted started = ResidentMealProcess.selectSourceAtYield(state, residentId, hungryAt).orElseThrow();
        state = ResidentMealProcess.reduceStarted(state, residentId, started);
        for (long due : List.of(hungryAt + 1L, hungryAt + 2L)) {
            ResidentMealColdStep step = ResidentMealProcess.planColdStep(state, residentId, due).orElseThrow();
            state = ResidentMealProcess.reduceColdStep(state, residentId, step);
        }
        if (state.humanPopulation().meals().get(residentId).phase() != ResidentMeal.Phase.CLEAR_ACCESS
                || state.inventory().fungibleResources().accounts().get(started.meal().actorAccountId()) == null)
            throw new IllegalStateException("after-take fixture lacks its exact claimed actor-held bread");
        long instant = hungryAt + 2L;
        // The retained action remains the only due-time owner. A deliberate later due time
        // makes the post-take snapshot stable through an ordinary server restart and ingress.
        long nextNeed = state.humanPopulation().nutrition(residentId).nextThresholdTick(
                state.bootstrap().ruleset().residentLife(),
                state.humanPopulation().resident(residentId).characteristics().effectiveMetabolismPermille(instant));
        return configured(worldId, state, new SimInstant(instant), List.of(ResidentMealProcess.progress(started.meal(), instant + 1_000L),
                        ResidentActivityProcess.review(residentId, instant + 1_000L),
                        ResidentNeedProcess.review(residentId, nextNeed)));
    }

    /** A retained field job reaches an exact resident hunger threshold while visibly HOT. */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> residentWorkerMealConfiguration(WorldId worldId, long seed) {
        // A 65-cell field has already completed and delivered its first 64-cell
        // batch by ordinary COLD transitions. The exact same job still owns
        // its final cell, but the farmer's hand is free at a real work-family
        // yield checkpoint. This avoids fabricating a mid-batch hand release.
        FrontierWorldState state = FrontierResourceSiteHarvestFixture.initialWithOneExtraCell(worldId, seed);
        FungibleResourceLedger current = state.inventory().fungibleResources();
        SubjectId settlement = new SubjectId("settlement:1");
        SubjectId depot = FrontierWorldState.depotId(settlement);
        SubjectId accountId = ReferenceContainerCustody.scopeId(depot);
        CustodyAccount account = current.accounts().get(accountId);
        SubjectId breadId = new SubjectId("lot:resident-worker-meal-bread");
        Map<SubjectId, ResourceLot> lots = new java.util.LinkedHashMap<>(current.lots());
        lots.put(breadId, new ResourceLot(breadId, settlement, ResidentMeal.BREAD_KIND, 64,
                "fixture:resident-worker-meal-stock", List.of()));
        Map<SubjectId, Integer> quantities = new java.util.LinkedHashMap<>(account.lotQuantities());
        quantities.put(breadId, 64);
        Map<SubjectId, CustodyAccount> accounts = new java.util.LinkedHashMap<>(current.accounts());
        accounts.put(accountId, new CustodyAccount(accountId, account.custody(), quantities, account.claimQuantities()));
        state = state.withInventory(state.inventory().withFungibleResources(new FungibleResourceLedger(
                lots, current.claims(), accounts, current.bindings())));
        state = KitchenFoodFixture.relocateDepotFood(state, settlement);
        FrontierResourceSiteHarvestFixture.Fixture fixture =
                FrontierResourceSiteHarvestFixture.createWithOneExtraCellAfterColdPart(state);
        state = fixture.state();
        ResourceSiteHarvestJob job = (ResourceSiteHarvestJob) state.resourceSites().site(fixture.siteId()).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        SubjectId resident = job.workerId();
        long at = fixture.instant().ticks();
        HumanPopulation people = state.humanPopulation();
        ResidentCharacteristics prior = people.resident(resident).characteristics();
        people = people.changeMetabolism(resident, prior, prior.withBaseMetabolism(4_000), at,
                state.bootstrap().ruleset().residentLife());
        Map<SubjectId, ResidentNutrition> needs = new java.util.LinkedHashMap<>(people.nutrition());
        long unit = Math.multiplyExact(state.bootstrap().ruleset().residentLife().satietyUnitTicks(), 1_000L);
        // Hold this exact retained final-cell continuation until the pilot has
        // observed the resident's meal and the work owner can resume it.
        long workDue = Math.addExact(at, 600L);
        long hungerDue = Math.addExact(at, 150L);
        long depletion = Math.multiplyExact(150L, 4_000L);
        long units = Math.ceilDiv(depletion, unit);
        needs.put(resident, new ResidentNutrition(ResidentNutritionStatus.NOURISHED,
                Math.toIntExact(state.bootstrap().ruleset().residentLife().eatBelowUnits() + units - 1), at,
                Math.subtractExact(Math.multiplyExact(units, unit), depletion)));
        people = new HumanPopulation(people.households(), people.residents(), people.birthJobs(), people.health(),
                people.quarantines(), people.migrations(), people.provisions(), needs, people.medicalOperations(),
                people.schedules(), people.meals(), people.mealResourceObligations());
        state = state.withHumanPopulation(people);
        List<ScheduledAction> schedules = new ArrayList<>();
        schedules.add(ResourceSiteHarvestProcess.coldProgress(job, workDue));
        schedules.add(ResidentNeedProcess.review(resident, hungerDue));
        schedules.add(ResidentActivityProcess.review(resident, hungerDue));
        return configured(worldId, state, fixture.instant(), schedules);
    }

    /**
     * Test-only surveyed rise on Northwatch's normal supply corridor. The immutable terrain
     * provider remains a datum at y=63; the ordinary graybox plan owns the exact gray-concrete
     * ramp fill beneath every raised route carpet. The fixture itself writes no Minecraft block.
     */
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> steppedRouteConfiguration(WorldId worldId, long seed) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = FrontierWorldRuntimeDefinition.configuration(worldId, seed);
        FrontierWorldState state = base.initialState();
        SubjectId settlementId = state.bootstrap().settlements().getFirst().id();
        List<BlockPosition> declared = DeclaredRouteFixtures.raised(state.bootstrap(), state.routeTopology(), settlementId);
        RouteTopology topology = state.routeTopology().replaceSettlementRoute(state.bootstrap(), settlementId, declared);
        return configured(worldId, state.withRouteTopology(topology), base.initialInstant(), base.initialSchedules());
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


    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configured(WorldId worldId, FrontierWorldState state, SimInstant instant, List<ScheduledAction> schedules) {
        return new FrontierEngineConfiguration<>(worldId, state, instant, FrontierWorldRuntimeDefinition::planCommand,
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledActionPlanner<FrontierWorldState>() {
                    @Override public List<ProposedEvent> plan(FrontierWorldState candidate, ScheduledAction action) {
                        return plan(candidate, action, action.dueAt());
                    }
                    @Override public List<ProposedEvent> plan(FrontierWorldState candidate, ScheduledAction action, SimInstant currentInstant) {
                        return FrontierWorldRuntimeDefinition.planScheduled(candidate, action, currentInstant);
                    }
                    @Override public boolean held(FrontierWorldState candidate, ScheduledAction action) {
                        return FrontierWorldRuntimeDefinition.scheduledHeld(candidate, action);
                    }
                    @Override public java.util.Set<SubjectId> holdWakeKeys(FrontierWorldState candidate, ScheduledAction action) {
                        return FrontierWorldRuntimeDefinition.holdWakeKeys(candidate, action);
                    }
                    @Override public java.util.Set<SubjectId> wakeKeys(FrontierWorldState previous, FrontierWorldState next,
                            io.farfrontier.palemirror.frontier.v3.api.FrontierEvent event) {
                        return FrontierWorldRuntimeDefinition.wakeKeys(previous, next, event);
                    }
                    @Override public List<ScheduledAction> retiredBy(FrontierWorldState previous, FrontierWorldState next,
                            io.farfrontier.palemirror.frontier.v3.api.FrontierEvent event,
                            java.util.function.Supplier<List<ScheduledAction>> pending) {
                        return FrontierWorldRuntimeDefinition.retiredSchedules(previous, next, event, pending);
                    }
                },
                FrontierWorldRuntimeDefinition::reduce, new FrontierWorldStateCodec(state.bootstrap()), FrontierWorldProjectionCompiler::compile,
                new EngineLimits(4_096, 1_200L, 4_096), schedules, TransactionCommitter.noOp(), FrontierWorldStateTransitionValidator.INSTANCE);
    }


    /** Explicit test demand; production settlement policy never invents tribute to the hive. */

    public record Profile(String id, String provider, String rulesetId, String sourceProfile, String allowedRunner, String requiredAssertion,
                          BiFunction<WorldId, Long, FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection>> factory) {
        public Profile {
            if (id == null || id.isBlank() || provider == null || provider.isBlank() || rulesetId == null || rulesetId.isBlank() || sourceProfile == null || sourceProfile.isBlank() || allowedRunner == null || allowedRunner.isBlank()
                    || requiredAssertion == null || requiredAssertion.isBlank() || factory == null) throw new IllegalArgumentException("invalid Frontier v3 test fixture profile");
        }
    }

    private record Catalog(String defaultProfile, Map<String, Profile> profiles) { }
}
