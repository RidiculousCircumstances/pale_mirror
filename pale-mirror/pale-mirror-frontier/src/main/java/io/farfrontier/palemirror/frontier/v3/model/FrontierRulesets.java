package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;

import java.util.Map;

/** Installed immutable ruleset catalog. Selection is always exact by id, schema and content digest. */
public final class FrontierRulesets {
    /**
     * R4 keeps the retained pedestrian edge at the server-turn cadence.  R3's five-turn
     * semantic checkpoint left a HOT farmer visibly pausing at every grid cell even though the
     * motion actuator was continuous.  Crop work remains a slower, distinct boundary.
     */
    private static final FrontierRuleset PREVIOUS_PRODUCTION_R14 = ruleset("frontier-v3-production-r14", 17, 1L, 20L, 20L);
    private static final FrontierRuleset PRODUCTION = caravanPace("frontier-v3-production-r15", PREVIOUS_PRODUCTION_R14, 15L);
    // Named deterministic precondition profile; it shares the adopted production expedition policy.
    private static final FrontierRuleset PREVIOUS_EXPEDITION_CANDIDATE_R1 = ruleset("frontier-v3-expedition-candidate-r1", 17, 1L, 20L, 20L);
    private static final FrontierRuleset EXPEDITION_CANDIDATE = caravanPace("frontier-v3-expedition-candidate-r2", PREVIOUS_EXPEDITION_CANDIDATE_R1, 15L);
    private static final FrontierRuleset PREVIOUS_TRADE_PLAYTEST_R3 = new FrontierRuleset("frontier-v3-trade-playtest-r3", 17,
            PREVIOUS_PRODUCTION_R14.cadence(), PREVIOUS_PRODUCTION_R14.spatial(), PREVIOUS_PRODUCTION_R14.rates(), PREVIOUS_PRODUCTION_R14.facilityCapacity(),
            PREVIOUS_PRODUCTION_R14.combat(), PREVIOUS_PRODUCTION_R14.hiveCommand(), PREVIOUS_PRODUCTION_R14.residentLife(),
            PREVIOUS_PRODUCTION_R14.resourceHarvestColdTravelTicksPerEdge(), PREVIOUS_PRODUCTION_R14.workCatalog(), PREVIOUS_PRODUCTION_R14.goodsTrade(),
            java.util.List.of(new InitialSettlementStock(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:7"), "minecraft:bread", 256)));
    private static final FrontierRuleset TRADE_PLAYTEST = caravanPace("frontier-v3-trade-playtest-r4", PREVIOUS_TRADE_PLAYTEST_R3, 15L);
    private static final FrontierRuleset PREVIOUS_QUARRY_GRAYBOX = new FrontierRuleset("frontier-v3-quarry-graybox-r1", 18,
            TRADE_PLAYTEST.cadence(), TRADE_PLAYTEST.spatial(), TRADE_PLAYTEST.rates(), TRADE_PLAYTEST.facilityCapacity(),
            TRADE_PLAYTEST.combat(), TRADE_PLAYTEST.hiveCommand(), TRADE_PLAYTEST.residentLife(),
            TRADE_PLAYTEST.resourceHarvestColdTravelTicksPerEdge(), TRADE_PLAYTEST.workCatalog().withDefinition(
                    new WorkCatalog.Definition("minecraft:stone", WorkOperation.EXTRACT, HumanCapability.EXTRACTION, 120)),
            TRADE_PLAYTEST.goodsTrade().withCommodity(GoodsPolicyKind.PUBLIC_SETTLEMENT,
                    new GoodsTradeRules.Commodity("minecraft:cobblestone", 0,
                            io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules.graybox().reserveItems(),
                            io.farfrontier.palemirror.frontier.v3.api.FixedScalar.ONE, io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(2))),
            TRADE_PLAYTEST.initialSettlementStocks(), TRADE_PLAYTEST.labour().with(ResidentWorkKind.EXTRACTION,
                    new SettlementLabourRules.Entry(2, 1, 2)), TRADE_PLAYTEST.expedition(),
            io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules.graybox());
    private static final FrontierRuleset PREVIOUS_QUARRY_GRAYBOX_R2 = populationExecution("frontier-v3-quarry-graybox-r2", PREVIOUS_QUARRY_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_QUARRY_GRAYBOX_R3 = expandingQuarry(PREVIOUS_QUARRY_GRAYBOX_R2);
    private static final FrontierRuleset QUARRY_GRAYBOX = developingQuarry(PREVIOUS_QUARRY_GRAYBOX_R3);
    private static final FrontierRuleset TERRACED_QUARRY_GRAYBOX = terracedQuarry(QUARRY_GRAYBOX);
    private static final FrontierRuleset AVAILABLE_FRONT_QUARRY_GRAYBOX = availableFrontQuarry(TERRACED_QUARRY_GRAYBOX);
    private static final FrontierRuleset HIGH_RESERVE_QUARRY_GRAYBOX = quarryReserve(AVAILABLE_FRONT_QUARRY_GRAYBOX);
    private static final FrontierRuleset FUELLED_QUARRY_GRAYBOX = fuelledQuarry(HIGH_RESERVE_QUARRY_GRAYBOX);
    private static final FrontierRuleset SUPPLY_QUARRY_GRAYBOX = supplyQuarry(FUELLED_QUARRY_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_MARKET_QUARRY_GRAYBOX = marketQuarry(SUPPLY_QUARRY_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_STOCKED_QUARRY_GRAYBOX = longFuelReserve(PREVIOUS_MARKET_QUARRY_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_DEPOSIT_QUARRY_GRAYBOX = longFuelDeposits(PREVIOUS_MARKET_QUARRY_GRAYBOX);
    private static final FrontierRuleset DYNAMIC_RESERVE_QUARRY_GRAYBOX = dynamicReserves(PREVIOUS_DEPOSIT_QUARRY_GRAYBOX);
    private static final FrontierRuleset DISTRIBUTED_QUARRY_GRAYBOX = distributedDeposits(DYNAMIC_RESERVE_QUARRY_GRAYBOX);
    private static final FrontierRuleset TERRITORIAL_QUARRY_GRAYBOX = territorialAgriculture(DISTRIBUTED_QUARRY_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_ECONOMIC_QUARRY_GRAYBOX = economicPlanning(TERRITORIAL_QUARRY_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_FUEL_TRADE_QUARRY_GRAYBOX = balancedFuelTrade(PREVIOUS_ECONOMIC_QUARRY_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_PRODUCTIVE_QUARRY_GRAYBOX = productiveMiningTerritories(PREVIOUS_FUEL_TRADE_QUARRY_GRAYBOX);
    private static final FrontierRuleset MARKET_QUARRY_GRAYBOX = coherentEconomy(PREVIOUS_PRODUCTIVE_QUARRY_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_DYNAMIC_FARMING_GRAYBOX = dynamicFarming(MARKET_QUARRY_GRAYBOX);
    private static final FrontierRuleset DYNAMIC_FARMING_GRAYBOX = higherFuelDemand(PREVIOUS_DYNAMIC_FARMING_GRAYBOX);
    private static final FrontierRuleset MINERAL_DEPOSITS_GRAYBOX = ironDeposits(DYNAMIC_FARMING_GRAYBOX);
    private static final FrontierRuleset SMELTING_GRAYBOX = smelting(MINERAL_DEPOSITS_GRAYBOX);
    private static final FrontierRuleset TOOL_GRAYBOX = GrayboxToolProduction.extend(SMELTING_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_DISTANT_TOOL_GRAYBOX = distant(TOOL_GRAYBOX);
    private static final FrontierRuleset DISTANT_TOOL_GRAYBOX = operatingPrices(PREVIOUS_DISTANT_TOOL_GRAYBOX);
    private static final FrontierRuleset PREVIOUS_FORESTRY_GRAYBOX = GrayboxForestryProduction.extend(DISTANT_TOOL_GRAYBOX);
    private static final FrontierRuleset FORESTRY_GRAYBOX = GrayboxWoodProduction.extend(PREVIOUS_FORESTRY_GRAYBOX);
    private static final FrontierRuleset DEMAND_DRIVEN_WOOD_GRAYBOX = GrayboxWoodProduction.demandDriven(FORESTRY_GRAYBOX);
    private static final FrontierRuleset SIMULATION_BASELINE = GrayboxSimulationProfiles.baseline(DEMAND_DRIVEN_WOOD_GRAYBOX);
    private static final FrontierRuleset SIMULATION_TERRAIN = GrayboxSimulationProfiles.terrain(DEMAND_DRIVEN_WOOD_GRAYBOX);
    private static final FrontierRuleset TEXTILES_TERRAIN = GrayboxTextileProduction.extend(SIMULATION_TERRAIN);
    private static final FrontierRuleset RANGED_GUARDS = GrayboxRangedContent.extend(TEXTILES_TERRAIN);
    private static final FrontierRuleset CLINICAL_CARE = GrayboxClinicalContent.extend(RANGED_GUARDS);
    private static final FrontierRuleset LIVING_RESIDENTS = livingResidents(CLINICAL_CARE, false);
    private static final FrontierRuleset LEISURE_SEATS = livingResidents(CLINICAL_CARE, true);
    private static final FrontierRuleset FURNISHED_RESTAURANT = furnishedRestaurant(LEISURE_SEATS);
    private static final FrontierRuleset NATURAL_WORLD = io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldProfile.create(FURNISHED_RESTAURANT);
    private static final FrontierRuleset STERILE_NATURAL_WORLD = io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldProfile.createSterile(FURNISHED_RESTAURANT);
    private static final FrontierRuleset NATURAL_RESOURCES = io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldProfile.createResourceParity(FURNISHED_RESTAURANT);
    private static final FrontierRuleset NATURAL_TWELVE = io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldProfile.createSelected(
            FURNISHED_RESTAURANT,"seed140-twelve","frontier-v3-natural-twelve-r42");
    private static final FrontierRuleset NATURAL_TOOL_REPAIR = GrayboxToolProduction.renewableTools(NATURAL_TWELVE,
            "frontier-v3-natural-twelve-r43", NATURAL_TWELVE.initialSettlementStocks().stream()
                    .filter(stock -> NATURAL_TWELVE.residentLife().foods().find(stock.itemKind()).isEmpty()).toList());
    private static final FrontierRuleset NATURAL_THREE = naturalThree("seed140-three", "frontier-v3-natural-three-r43");
    private static final FrontierRuleset NATURAL_THREE_DEEP_SURVEY = naturalThree("seed140-three-depth32", "frontier-v3-natural-three-r44");
    private static FrontierRuleset naturalThree(String description, String id) {
        var base = io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldProfile.createSelected(
                FURNISHED_RESTAURANT, description, "frontier-v3-natural-three-base");
        return GrayboxToolProduction.renewableTools(base, id, base.initialSettlementStocks().stream()
                .filter(stock -> base.residentLife().foods().find(stock.itemKind()).isEmpty()).toList());
    }
    private static final FrontierRuleset SOLO_THIRTY = soloThirty();
    /** The same land and people; a pickaxe can also dig, slowly. */
    private static final FrontierRuleset SOLO_THIRTY_R2 = GrayboxToolProduction.pickaxeDigging(SOLO_THIRTY, "frontier-v3-natural-solo-30-r2");
    /** The same settlement, provisioned for the thirty people who found it. */
    private static final FrontierRuleset SOLO_THIRTY_R3 = FoundingSupplies.forParty(SOLO_THIRTY_R2, "frontier-v3-natural-solo-30-r3",
            new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:1"), 30);
    /** The same party; its smelter also chars wood into a fuel worth carrying. */
    private static final FrontierRuleset SOLO_THIRTY_R4 = CharcoalBurning.extend(SOLO_THIRTY_R3, "frontier-v3-natural-solo-30-r4");
    /** The same rules; bread is carried from the oven in useful lots while the store holds a day of food. */
    private static final FrontierRuleset SOLO_THIRTY_R5 = collecting(SOLO_THIRTY_R3, "frontier-v3-natural-solo-30-r5");
    private static final FrontierRuleset SOLO_THIRTY_R6 = collecting(SOLO_THIRTY_R4, "frontier-v3-natural-solo-30-r6");
    /** Also keeps two days of charcoal, so an oven does not wait for a tree still standing. */
    private static final FrontierRuleset SOLO_THIRTY_R7 = withFuelReserve(SOLO_THIRTY_R6, "frontier-v3-natural-solo-30-r7");
    /** Timber reaches a furnace only as planks or charcoal, which give four times the heat of the bare log. */
    private static final FrontierRuleset SOLO_THIRTY_R8 = withoutLogFuel(SOLO_THIRTY_R7, "frontier-v3-natural-solo-30-r8");
    /** Two days of food stay first; more food, fuel, arrows and bandages are filled in step. */
    private static final FrontierRuleset SOLO_THIRTY_R9 = withStagedReserves(SOLO_THIRTY_R7, "frontier-v3-natural-solo-30-r9");
    /** As r7 and as r9, with grain carried to the store in lots of five loaves. */
    private static final FrontierRuleset SOLO_THIRTY_R10 = withHarvestLots(SOLO_THIRTY_R7, "frontier-v3-natural-solo-30-r10");
    private static final FrontierRuleset SOLO_THIRTY_R11 = withHarvestLots(SOLO_THIRTY_R9, "frontier-v3-natural-solo-30-r11");
    private static final FrontierRuleset SOLO_THIRTY_R12 = withRenewedTools(SOLO_THIRTY_R11, "frontier-v3-natural-solo-30-r12");
    /** As r12; a woodcutter may cut a few natural leaves to reach a trunk covered by its own crown. */
    private static final FrontierRuleset SOLO_THIRTY_R13 = withFoliageClearing(SOLO_THIRTY_R12, "frontier-v3-natural-solo-30-r13");
    /** As r13; the number of farmers follows the work in the field instead of growing at every review, and a
     * miner fills a lot before the walk home. */
    private static final FrontierRuleset SOLO_THIRTY_R14 = withWorkedThroughShifts(SOLO_THIRTY_R13, "frontier-v3-natural-solo-30-r14");
    /** As r14; residents choose from one list of open work. In progress, not used by any world. */
    private static final FrontierRuleset SOLO_THIRTY_R15 = withCommonWork(SOLO_THIRTY_R14, "frontier-v3-natural-solo-30-r15");
    /** As r15; residents tire, sleep in their own beds and work whenever they are rested. In progress, not used by any world. */
    private static final FrontierRuleset SOLO_THIRTY_R16 = withRest(SOLO_THIRTY_R15, "frontier-v3-natural-solo-30-r16");
    /** As r16; one resident in five lives by night, so loaded ovens do not stand cold until morning, and the field has a hoe for every hand it calls. */
    private static final FrontierRuleset SOLO_THIRTY_R17 = withNightPeople(SOLO_THIRTY_R16, "frontier-v3-natural-solo-30-r17");
    /** As r17; developed fields stay sown while their crop is used, and grain is kept in store by the reserve formula instead of being cut only for the baking already planned. A new town is a village along a main street on prepared ground. */
    private static final FrontierRuleset SOLO_THIRTY_R18 = withSownFields(SOLO_THIRTY_R17, "frontier-v3-natural-solo-30-r18");
    private static final FrontierRuleset SOLO_THIRTY_R19 = withOpenFields(SOLO_THIRTY_R18, "frontier-v3-natural-solo-30-r19");
    private static FrontierRuleset collecting(FrontierRuleset base, String id) {
        return supplying(base, id, base.goodsTrade().supplyPlanning().collecting(java.util.Map.of(FoodCatalog.BREAD, 16)));
    }
    private static FrontierRuleset supplying(FrontierRuleset base, String id, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules supply) {
        var trade = base.goodsTrade();
        var next = new GoodsTradeRules(trade.reviewInterval(), trade.orderLifetime(), trade.maximumBatch(), trade.maximumPairReviews(), trade.policies(),
                supply, trade.pricing());
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), next, base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields(), base.tools(), base.worldLayout(), base.forestry(), base.security(), base.ranged(),
                base.clinical(), base.genesis());
    }
    private static FrontierRuleset soloThirty() {
        var base = io.farfrontier.palemirror.frontier.v3.worldgen.NaturalWorldProfile.createSelected(
                FURNISHED_RESTAURANT, "seed140-solo", "frontier-v3-natural-solo-base");
        var stocks = new java.util.ArrayList<>(base.initialSettlementStocks());
        stocks.removeIf(stock -> base.residentLife().foods().find(stock.itemKind()).isPresent());
        stocks.add(new InitialSettlementStock(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:1"),
                "minecraft:bread", 60));
        return GrayboxToolProduction.renewableTools(base, "frontier-v3-natural-solo-30", stocks);
    }
    private static final FrontierRuleset SIMULATION_SCALE = GrayboxSimulationProfiles.scale(DEMAND_DRIVEN_WOOD_GRAYBOX);
    private static final FrontierRuleset SIMULATION_SCALE_FIFTY = GrayboxSimulationProfiles.scaleFifty(DEMAND_DRIVEN_WOOD_GRAYBOX);
    private static final FrontierRuleset SIMULATION_STRESS_THIRTY = GrayboxSimulationProfiles.stressThirty(DEMAND_DRIVEN_WOOD_GRAYBOX);
    /** New-world startup references match current recipes; historical profiles stay immutable. */
    private static FrontierRuleset livingResidents(FrontierRuleset base, boolean seated) {
        var routines = io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutineRules.initial();
        if (seated) routines = routines.withSeatedRest();
        var layout = seated ? base.worldLayout().withSettlementStyle(
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:1"),
                new io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingStyleId("pale_mirror:medieval_spruce_leisure")) : base.worldLayout();
        return new FrontierRuleset(seated ? "frontier-v3-leisure-seats-r37" : "frontier-v3-living-residents-r36",base.schemaVersion(),base.cadence(),base.spatial(),base.rates(),base.facilityCapacity(),
                base.combat(),base.hiveCommand(),FrontierRuleset.ResidentLife.dailyBreadMeals().withRoutines(routines),
                base.resourceHarvestColdTravelTicksPerEdge(),base.workCatalog(),base.goodsTrade(),base.initialSettlementStocks(),base.labour(),base.expedition(),base.extraction(),
                base.execution(),base.production(),base.fields(),base.tools(),layout,base.forestry(),base.security(),base.ranged(),base.clinical());
    }
    private static FrontierRuleset furnishedRestaurant(FrontierRuleset base) {
        var layout = base.worldLayout().withSettlementStyle(
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:1"),
                new io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingStyleId("pale_mirror:medieval_spruce_furnished"));
        return new FrontierRuleset("frontier-v3-furnished-restaurant-r38", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(), base.facilityCapacity(),
                base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(), base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields(), base.tools(), layout, base.forestry(), base.security(), base.ranged(), base.clinical());
    }
    private static FrontierRuleset operatingPrices(FrontierRuleset base) {
        var trade = base.goodsTrade().withPriceSeeds(GoodsPolicyKind.PUBLIC_SETTLEMENT,
                "minecraft:coal", FixedScalar.whole(2), FixedScalar.whole(3));
        return new FrontierRuleset("frontier-v3-quarry-graybox-r27", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), trade, base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields(), base.tools(), base.worldLayout());
    }
    private static FrontierRuleset distant(FrontierRuleset base) {
        var layout = FrontierWorldLayout.distant();
        var fields = new FieldBalance(base.fields().ordinarySide(), base.fields().extractiveSide(),
                java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.agriculture.GrayboxAgriculture.forLayout(layout)),
                base.fields().cultivation());
        return new FrontierRuleset("frontier-v3-quarry-graybox-r26", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), fields, base.tools(), layout);
    }
    /** Existing worlds retain their exact selector and timing; they are never silently retuned. */
    private static final FrontierRuleset PREVIOUS_PRODUCTION_R6 = ruleset("frontier-v3-production-r6", 8, 1L, 20L, 1L);
    private static final FrontierRuleset PREVIOUS_PRODUCTION_R4 = ruleset("frontier-v3-production-r4", 6, 1L, 20L, 1L);
    /** Exact decoder for the accepted R3 world; it is never selected for a new world. */
    private static final FrontierRuleset PREVIOUS_PRODUCTION_R3 = ruleset("frontier-v3-production-r3", 5, 5L, 20L, 5L);
    /** Exact decoder for the accepted R2 world; it is never selected for a new world. */
    private static final FrontierRuleset PREVIOUS_PRODUCTION_R2 = ruleset("frontier-v3-production-r2", 4, 200L, 20L, 200L);
    /**
     * Explicit anchor for snapshots written before selector persistence existed. It is not a
     * current default: decoding old bytes is a named compatibility migration with fixed data.
     */
    private static final FrontierRuleset LEGACY_PRE_RULESET_R79 = ruleset("frontier-v3-legacy-pre-ruleset-r79", 3, 200L, 100L, 200L);
    private static final Map<String, FrontierRuleset> INSTALLED = Map.ofEntries(
            Map.entry(NATURAL_WORLD.id(), NATURAL_WORLD),
            Map.entry(STERILE_NATURAL_WORLD.id(), STERILE_NATURAL_WORLD),
            Map.entry(NATURAL_RESOURCES.id(), NATURAL_RESOURCES),
            Map.entry(NATURAL_TWELVE.id(), NATURAL_TWELVE),
            Map.entry(NATURAL_TOOL_REPAIR.id(), NATURAL_TOOL_REPAIR),
            Map.entry(SOLO_THIRTY.id(), SOLO_THIRTY),
            Map.entry(SOLO_THIRTY_R2.id(), SOLO_THIRTY_R2),
            Map.entry(SOLO_THIRTY_R3.id(), SOLO_THIRTY_R3),
            Map.entry(SOLO_THIRTY_R4.id(), SOLO_THIRTY_R4),
            Map.entry(SOLO_THIRTY_R5.id(), SOLO_THIRTY_R5),
            Map.entry(SOLO_THIRTY_R6.id(), SOLO_THIRTY_R6),
            Map.entry(SOLO_THIRTY_R7.id(), SOLO_THIRTY_R7),
            Map.entry(SOLO_THIRTY_R8.id(), SOLO_THIRTY_R8),
            Map.entry(SOLO_THIRTY_R9.id(), SOLO_THIRTY_R9),
            Map.entry(SOLO_THIRTY_R10.id(), SOLO_THIRTY_R10),
            Map.entry(SOLO_THIRTY_R11.id(), SOLO_THIRTY_R11),
            Map.entry(SOLO_THIRTY_R12.id(), SOLO_THIRTY_R12), Map.entry(SOLO_THIRTY_R13.id(), SOLO_THIRTY_R13),
            Map.entry(SOLO_THIRTY_R14.id(), SOLO_THIRTY_R14),
            Map.entry(SOLO_THIRTY_R15.id(), SOLO_THIRTY_R15), Map.entry(SOLO_THIRTY_R16.id(), SOLO_THIRTY_R16),
            Map.entry(SOLO_THIRTY_R17.id(), SOLO_THIRTY_R17),
            Map.entry(SOLO_THIRTY_R18.id(), SOLO_THIRTY_R18), Map.entry(SOLO_THIRTY_R19.id(), SOLO_THIRTY_R19),
            Map.entry(NATURAL_THREE.id(), NATURAL_THREE),
            Map.entry(NATURAL_THREE_DEEP_SURVEY.id(), NATURAL_THREE_DEEP_SURVEY),
            Map.entry(TEXTILES_TERRAIN.id(), TEXTILES_TERRAIN),
            Map.entry(RANGED_GUARDS.id(), RANGED_GUARDS),
            Map.entry(CLINICAL_CARE.id(), CLINICAL_CARE),
            Map.entry(LIVING_RESIDENTS.id(), LIVING_RESIDENTS),
            Map.entry(LEISURE_SEATS.id(), LEISURE_SEATS),
            Map.entry(FURNISHED_RESTAURANT.id(), FURNISHED_RESTAURANT),
            Map.entry(SIMULATION_BASELINE.id(), SIMULATION_BASELINE),
            Map.entry(SIMULATION_TERRAIN.id(), SIMULATION_TERRAIN),
            Map.entry(SIMULATION_SCALE.id(), SIMULATION_SCALE),
            Map.entry(SIMULATION_SCALE_FIFTY.id(), SIMULATION_SCALE_FIFTY),
            Map.entry(SIMULATION_STRESS_THIRTY.id(), SIMULATION_STRESS_THIRTY),
            Map.entry(DEMAND_DRIVEN_WOOD_GRAYBOX.id(), DEMAND_DRIVEN_WOOD_GRAYBOX),
            Map.entry(FORESTRY_GRAYBOX.id(), FORESTRY_GRAYBOX),
            Map.entry(PREVIOUS_FORESTRY_GRAYBOX.id(), PREVIOUS_FORESTRY_GRAYBOX),
            Map.entry(TOOL_GRAYBOX.id(), TOOL_GRAYBOX),
            Map.entry(DISTANT_TOOL_GRAYBOX.id(), DISTANT_TOOL_GRAYBOX),
            Map.entry(PREVIOUS_DISTANT_TOOL_GRAYBOX.id(), PREVIOUS_DISTANT_TOOL_GRAYBOX),
            Map.entry(MINERAL_DEPOSITS_GRAYBOX.id(), MINERAL_DEPOSITS_GRAYBOX),
            Map.entry(SMELTING_GRAYBOX.id(), SMELTING_GRAYBOX),
            Map.entry(DYNAMIC_FARMING_GRAYBOX.id(), DYNAMIC_FARMING_GRAYBOX),
            Map.entry(PREVIOUS_DYNAMIC_FARMING_GRAYBOX.id(), PREVIOUS_DYNAMIC_FARMING_GRAYBOX),
            Map.entry(MARKET_QUARRY_GRAYBOX.id(), MARKET_QUARRY_GRAYBOX),
            Map.entry(PREVIOUS_PRODUCTIVE_QUARRY_GRAYBOX.id(), PREVIOUS_PRODUCTIVE_QUARRY_GRAYBOX),
            Map.entry(PREVIOUS_FUEL_TRADE_QUARRY_GRAYBOX.id(), PREVIOUS_FUEL_TRADE_QUARRY_GRAYBOX),
            Map.entry(PREVIOUS_ECONOMIC_QUARRY_GRAYBOX.id(), PREVIOUS_ECONOMIC_QUARRY_GRAYBOX),
            Map.entry(TERRITORIAL_QUARRY_GRAYBOX.id(), TERRITORIAL_QUARRY_GRAYBOX),
            Map.entry(DISTRIBUTED_QUARRY_GRAYBOX.id(), DISTRIBUTED_QUARRY_GRAYBOX),
            Map.entry(DYNAMIC_RESERVE_QUARRY_GRAYBOX.id(), DYNAMIC_RESERVE_QUARRY_GRAYBOX),
            Map.entry(PREVIOUS_DEPOSIT_QUARRY_GRAYBOX.id(), PREVIOUS_DEPOSIT_QUARRY_GRAYBOX),
            Map.entry(PREVIOUS_MARKET_QUARRY_GRAYBOX.id(), PREVIOUS_MARKET_QUARRY_GRAYBOX),
            Map.entry(PREVIOUS_STOCKED_QUARRY_GRAYBOX.id(), PREVIOUS_STOCKED_QUARRY_GRAYBOX),
            Map.entry(SUPPLY_QUARRY_GRAYBOX.id(), SUPPLY_QUARRY_GRAYBOX),
            Map.entry(TERRACED_QUARRY_GRAYBOX.id(), TERRACED_QUARRY_GRAYBOX),
            Map.entry(AVAILABLE_FRONT_QUARRY_GRAYBOX.id(), AVAILABLE_FRONT_QUARRY_GRAYBOX),
            Map.entry(HIGH_RESERVE_QUARRY_GRAYBOX.id(), HIGH_RESERVE_QUARRY_GRAYBOX),
            Map.entry(FUELLED_QUARRY_GRAYBOX.id(), FUELLED_QUARRY_GRAYBOX),
            Map.entry(QUARRY_GRAYBOX.id(), QUARRY_GRAYBOX),
            Map.entry(PREVIOUS_QUARRY_GRAYBOX_R3.id(), PREVIOUS_QUARRY_GRAYBOX_R3),
            Map.entry(PREVIOUS_QUARRY_GRAYBOX_R2.id(), PREVIOUS_QUARRY_GRAYBOX_R2),
            Map.entry(PREVIOUS_QUARRY_GRAYBOX.id(), PREVIOUS_QUARRY_GRAYBOX),
            Map.entry(PRODUCTION.id(), PRODUCTION), Map.entry(TRADE_PLAYTEST.id(), TRADE_PLAYTEST),
            Map.entry(EXPEDITION_CANDIDATE.id(), EXPEDITION_CANDIDATE),
            Map.entry(PREVIOUS_PRODUCTION_R14.id(), PREVIOUS_PRODUCTION_R14),
            Map.entry(PREVIOUS_TRADE_PLAYTEST_R3.id(), PREVIOUS_TRADE_PLAYTEST_R3),
            Map.entry(PREVIOUS_EXPEDITION_CANDIDATE_R1.id(), PREVIOUS_EXPEDITION_CANDIDATE_R1),
            Map.entry(PREVIOUS_PRODUCTION_R6.id(), PREVIOUS_PRODUCTION_R6),
            Map.entry(PREVIOUS_PRODUCTION_R4.id(), PREVIOUS_PRODUCTION_R4),
            Map.entry(PREVIOUS_PRODUCTION_R3.id(), PREVIOUS_PRODUCTION_R3),
            Map.entry(PREVIOUS_PRODUCTION_R2.id(), PREVIOUS_PRODUCTION_R2),
            Map.entry(LEGACY_PRE_RULESET_R79.id(), LEGACY_PRE_RULESET_R79));

    private FrontierRulesets() { }

    /** Finished bread waits at the oven for a lot of sixteen; for new worlds only. */
    public static FrontierRuleset withBreadLots(FrontierRuleset base, String id) { return collecting(base, id); }
    /** One charcoal a resident bakes about five loaves, more than two days of bread. */
    public static FrontierRuleset withFuelReserve(FrontierRuleset base, String id) {
        return supplying(base, id, base.goodsTrade().supplyPlanning().reservingFuel(java.util.Map.of(CharcoalBurning.CHARCOAL, 1)));
    }
    public static FrontierRuleset withHarvestLots(FrontierRuleset base, String id) {
        var lots = new java.util.TreeMap<>(base.goodsTrade().supplyPlanning().collectionLots());
        lots.put("minecraft:wheat", 15);
        return supplying(base, id, base.goodsTrade().supplyPlanning().collecting(lots));
    }
    public static FrontierRuleset withStagedReserves(FrontierRuleset base, String id) {
        return supplying(base, id, base.goodsTrade().supplyPlanning().stagingReserves(48_000));
    }
    /** Half a repair took the same trips to the forge as a whole new tool, so worn tools were never mended and
     * filled the warehouse. A repair of a working tool now restores all of it and comes before a new one. */
    public static FrontierRuleset withRenewedTools(FrontierRuleset base, String id) {
        var working = java.util.Set.of(io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities.CHOP,
                io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities.MINE, io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities.DIG,
                io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities.TILL, io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities.HARVEST);
        var catalog = base.production();
        var recipes = catalog.recipes().stream().map(recipe -> {
            var tool = base.tools().find(recipe.product().itemKind());
            if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Repair) || tool.isEmpty()
                    || java.util.Collections.disjoint(tool.orElseThrow().abilities().keySet(), working)) return recipe;
            return new ProductionRecipe(recipe.id(), recipe.capability(), recipe.ingredients(), recipe.product(), recipe.requiresCombustion(),
                    recipe.processingMode(), new ProductionRecipeOutcome.Repair(tool.orElseThrow().durability()), recipe.nativeCraftingRecipe());
        }).toList();
        var production = new ProductionCatalog(recipes, catalog.fuels(), catalog.equipment(), catalog.automaticPolicies(), catalog.stockPolicies());
        var supplied = supplying(base, id, base.goodsTrade().supplyPlanning().renewingTools());
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), supplied.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), production, base.fields(), base.tools(), base.worldLayout(), base.forestry(), base.security(), base.ranged(),
                base.clinical(), base.genesis());
    }
    public static FrontierRuleset withFoliageClearing(FrontierRuleset base, String id) {
        var foliage = java.util.List.of("oak", "spruce", "birch", "acacia", "dark_oak", "cherry", "jungle").stream().map(kind -> "minecraft:" + kind + "_leaves").toList();
        var work = base.workCatalog();
        for (var kind : foliage) work = work.withDefinition(new WorkCatalog.Definition(kind, WorkOperation.EXTRACT, HumanCapability.EXTRACTION,
                work.require("minecraft:grass_block", WorkOperation.EXTRACT).workUnits()));
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                work, base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields(), base.tools(), base.worldLayout(),
                base.forestry().withClearing(new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules.FoliageClearing(4, foliage)),
                base.security(), base.ranged(), base.clinical(), base.genesis());
    }
    /** All of what r14 changes over r13. */
    public static FrontierRuleset withWorkedThroughShifts(FrontierRuleset base, String id) {
        return withStationFuelLot(withKeptStationOrders(withFuelDays(withFuelOutlook(withMiningLots(withCrewLimits(withCrewsFollowingWork(base, id), id), id), id), id, FUEL_RESERVE_DAYS), id), id, STATION_FUEL_LOT);
    }
    private static final int FUEL_RESERVE_DAYS = 7;
    /** About two days of one oven's baking. */
    private static final int STATION_FUEL_LOT = 8;
    public static FrontierRuleset withStationFuelLot(FrontierRuleset base, String id, int items) {
        return supplying(base, id, base.goodsTrade().supplyPlanning().fillingStationFuel(items));
    }
    public static FrontierRuleset withKeptStationOrders(FrontierRuleset base, String id) {
        return supplying(base, id, base.goodsTrade().supplyPlanning().keepingStationOrders());
    }
    /** Baking for ten residents burns four charcoal a day; the reserve is declared in whole items a resident. */
    public static FrontierRuleset withFuelDays(FrontierRuleset base, String id, int days) {
        return supplying(base, id, base.goodsTrade().supplyPlanning().reservingFuel(
                java.util.Map.of(CharcoalBurning.CHARCOAL, Math.max(1, Math.ceilDiv(days * 4, 10)))));
    }
    /** A mine is opened and a tree is reached days after the search for it starts. */
    public static FrontierRuleset withFuelOutlook(FrontierRuleset base, String id) {
        return supplying(base, id, base.goodsTrade().supplyPlanning().lookingAheadForFuel(14 * 24_000L));
    }
    /** Two woodcutters and two miners were a fixed ceiling. Eight is what the work owners can hold; the plan, the
     * tools and the people at hand decide how many go. The founders still start with two axes and two picks. */
    public static FrontierRuleset withCrewLimits(FrontierRuleset base, String id) {
        var labour = base.labour().limiting(ResidentWorkKind.FORESTRY, 8).limiting(ResidentWorkKind.EXTRACTION, 8);
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), labour, base.expedition(), base.extraction().withMiners(8),
                base.execution(), base.production(), base.fields(), base.tools(), base.worldLayout(), base.forestry().withWorkers(8),
                base.security(), base.ranged(), base.clinical(), base.genesis());
    }
    public static FrontierRuleset withRest(FrontierRuleset source, String id) {
        // Shorter working days leave less time for walks, so each lit oven has to make a full load.
        var base = supplying(source, id, source.goodsTrade().supplyPlanning().fillingStations());
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife().withRest(io.farfrontier.palemirror.frontier.v3.model.rest.RestRules.initial()),
                base.resourceHarvestColdTravelTicksPerEdge(), base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields(), base.tools(), base.worldLayout(), base.forestry(),
                base.security(), base.ranged(), base.clinical(), base.genesis());
    }
    public static FrontierRuleset withNightPeople(FrontierRuleset base, String id) {
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife().withRest(base.residentLife().rest().orElseThrow().withNightPeople(5)),
                base.resourceHarvestColdTravelTicksPerEdge(), base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour().equippingWholeCrew(), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields(), base.tools(), base.worldLayout(), base.forestry(),
                base.security(), base.ranged(), base.clinical(), base.genesis());
    }
    public static FrontierRuleset withSownFields(FrontierRuleset base, String id) {
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(),
                base.resourceHarvestColdTravelTicksPerEdge(), base.workCatalog(), base.goodsTrade().withSupplyPlanning(base.goodsTrade().supplyPlanning().reservingInputs(base.residentLife().dayTicks())), base.initialSettlementStocks(), base.labour().choosingWork(base.labour().commonWork().orElseThrow().asVillage().onLevelFields(60)), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields().withCultivation(base.fields().cultivation().orElseThrow().keepingFieldSown()), base.tools(), base.worldLayout(), base.forestry(),
                base.security(), base.ranged(), base.clinical(), base.genesis());
    }
    /** Rules r19: a field lies under the open sky, a town reads its own site, and wood is charred before it bakes. */
    public static FrontierRuleset withOpenFields(FrontierRuleset base, String id) {
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(),
                base.resourceHarvestColdTravelTicksPerEdge(), base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour().choosingWork(base.labour().commonWork().orElseThrow().readingSite().servingScarceTools().datingRawWork()), base.expedition(), base.extraction(),
                base.execution(), base.production().weighingFuelByLabour(base.workCatalog()), base.fields().withCultivation(base.fields().cultivation().orElseThrow().underOpenSky()), base.tools(), base.worldLayout(), base.forestry(),
                base.security(), base.ranged(), base.clinical(), base.genesis());
    }
    public static FrontierRuleset withCommonWork(FrontierRuleset source, String id) {
        var lots = new java.util.TreeMap<>(source.goodsTrade().supplyPlanning().collectionLots());
        lots.put(CharcoalBurning.CHARCOAL, 8);
        // Mined coal burns as long as charcoal. Keeping a third of the same store in coal sends a crew
        // below ground before the last tree is gone, not after it.
        var base = supplying(source, id, source.goodsTrade().supplyPlanning().collecting(lots)
                .reservingFuel(java.util.Map.of(CharcoalBurning.CHARCOAL, 2, "minecraft:coal", 1)));
        var labour = base.labour().choosingWork(new io.farfrontier.palemirror.frontier.v3.model.work.WorkRules(6_000, 24_000, 16, 8, 4,
                new io.farfrontier.palemirror.frontier.v3.model.land.LandPlots.Rules(8, 1, 500, 250), 8, 160));
        var spoil = java.util.Set.of("minecraft:dirt", "minecraft:grass_block", "minecraft:coarse_dirt", "minecraft:rooted_dirt");
        var extraction = base.extraction().nativeSources().map(policy -> base.extraction().withNativeSources(policy.discarding(spoil))).orElse(base.extraction());
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), labour, base.expedition(), extraction,
                base.execution(), base.production().conservingFuelHeat(), base.fields(), base.tools(), base.worldLayout(),
                // A town fells about two trees a day: some twenty sites near home then supply it for good.
                base.forestry().withReplanting(new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules.Replanting(240_000, 100, 10, 50, java.util.Map.of("minecraft:jungle", 25))
                        .withGrove(new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules.Grove(12, 128, 64, 4, 2))),
                base.security(), base.ranged(), base.clinical(), base.genesis());
    }
    public static FrontierRuleset withMiningLots(FrontierRuleset base, String id) {
        var lots = new java.util.TreeMap<>(base.goodsTrade().supplyPlanning().collectionLots());
        for (var mineral : java.util.List.of("minecraft:coal", "minecraft:cobblestone", "minecraft:raw_iron")) lots.put(mineral, 16);
        return supplying(base, id, base.goodsTrade().supplyPlanning().collecting(lots));
    }
    public static FrontierRuleset withCrewsFollowingWork(FrontierRuleset base, String id) {
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour().followingWork(), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields(), base.tools(), base.worldLayout(), base.forestry(),
                base.security(), base.ranged(), base.clinical(), base.genesis());
    }
    /** All the rules of r12 over another place and party. */
    public static FrontierRuleset withSettlementEconomy(FrontierRuleset base, String id, io.farfrontier.palemirror.frontier.v3.api.SubjectId home, int people) {
        var supplied = FoundingSupplies.forParty(GrayboxToolProduction.pickaxeDigging(base, id), id, home, people);
        var fuelled = withFuelReserve(collecting(CharcoalBurning.extend(supplied, id), id), id);
        return withRenewedTools(withHarvestLots(withStagedReserves(fuelled, id), id), id);
    }
    public static FrontierRuleset withoutLogFuel(FrontierRuleset base, String id) {
        var catalog = base.production();
        var logs = base.forestry().harvests().stream().map(harvest -> harvest.outputItem()).collect(java.util.stream.Collectors.toSet());
        var production = new ProductionCatalog(catalog.recipes(), catalog.fuels().stream().filter(fuel -> !logs.contains(fuel.itemKind())).toList(),
                catalog.equipment(), catalog.automaticPolicies(), catalog.stockPolicies());
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), production, base.fields(), base.tools(), base.worldLayout(), base.forestry(), base.security(), base.ranged(),
                base.clinical(), base.genesis());
    }
    public static FrontierRuleset withCharcoal(FrontierRuleset base, String id) { return CharcoalBurning.extend(base, id); }

    public static FrontierRuleset production() { return PRODUCTION; }
    public static FrontierRuleset fuelledQuarryGraybox() { return FUELLED_QUARRY_GRAYBOX; }
    public static FrontierRuleset supplyQuarryGraybox() { return SUPPLY_QUARRY_GRAYBOX; }
    public static FrontierRuleset marketQuarryGraybox() { return MARKET_QUARRY_GRAYBOX; }
    public static FrontierRuleset dynamicFarmingGraybox() { return DYNAMIC_FARMING_GRAYBOX; }
    public static FrontierRuleset mineralDepositsGraybox() { return MINERAL_DEPOSITS_GRAYBOX; }
    public static FrontierRuleset smeltingGraybox() { return SMELTING_GRAYBOX; }
    public static FrontierRuleset toolGraybox() { return TOOL_GRAYBOX; }

    private static FrontierRuleset smelting(FrontierRuleset base) {
        var id = new ProductionRecipe.Id("pale_mirror:iron_smelting");
        var recipes = new java.util.ArrayList<>(base.production().recipes());
        recipes.add(new ProductionRecipe(id, ProductionStationSpec.Capability.SMELTING,
                new ProductionRecipe.Ingredient(java.util.Set.of("minecraft:raw_iron"), 1),
                new ProductionRecipe.Product("minecraft:iron_ingot", 1), true, ProductionRecipe.ProcessingMode.AUTOMATIC));
        var equipment = new java.util.ArrayList<>(base.production().equipment()); equipment.add(ProductionEquipment.smelter());
        var production = new ProductionCatalog(recipes, base.production().fuels(), equipment,
                java.util.List.of(new ProductionCatalog.AutomaticPolicy(id, 64, 8)));
        var policies = new java.util.EnumMap<GoodsPolicyKind, java.util.List<GoodsTradeRules.Commodity>>(GoodsPolicyKind.class);
        policies.putAll(base.goodsTrade().policies());
        var commodities = new java.util.ArrayList<>(policies.get(GoodsPolicyKind.PUBLIC_SETTLEMENT));
        commodities.add(new GoodsTradeRules.Commodity("minecraft:iron_ingot", 0, 0, FixedScalar.whole(3), FixedScalar.whole(5)));
        policies.put(GoodsPolicyKind.PUBLIC_SETTLEMENT, java.util.List.copyOf(commodities));
        var prior = base.goodsTrade().supplyPlanning(); var supplies = new java.util.HashMap<>(prior.commodities());
        supplies.put("minecraft:iron_ingot", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy(500, 64, 64, 12000, 12000, false));
        var planning = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules(supplies,
                prior.maximumOrderItems(), prior.workCargoSlots(), prior.personalFoodItems(), prior.maximumTripCargoStacks(),
                prior.reserves(), prior.sourcing(), prior.economics());
        var trade = new GoodsTradeRules(base.goodsTrade().reviewInterval(), base.goodsTrade().orderLifetime(),
                base.goodsTrade().maximumBatch(), base.goodsTrade().maximumPairReviews(), policies, planning, base.goodsTrade().pricing());
        return new FrontierRuleset("frontier-v3-quarry-graybox-r24", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog().withDefinition(new WorkCatalog.Definition("minecraft:iron_ingot", WorkOperation.PRODUCE,
                        HumanCapability.INDUSTRY, 200)), trade, base.initialSettlementStocks(), base.labour(), base.expedition(),
                base.extraction(), base.execution(), production, base.fields());
    }

    /** Finite iron sources, not a stock grant or a reason to manufacture demand.
     * Existing coal installations remain unchanged; every second mining town
     * also knows a separate iron-bearing installation. */
    private static FrontierRuleset ironDeposits(FrontierRuleset base) {
        var iron = new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Definition(
                "pale_mirror:iron_extraction",
                new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block("minecraft:iron_ore", Map.of()),
                new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block("minecraft:air", Map.of()),
                new io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement(
                        io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities.MINE, 1, 2), "minecraft:blocks/iron_ore",
                java.util.List.of(new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output("minecraft:raw_iron", 1)));
        var pockets = new java.util.ArrayList<>(base.extraction().additionalPockets());
        pockets.add(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionPocketProfile(2, 2, 16, 1, 6, iron));
        var policies = new java.util.EnumMap<GoodsPolicyKind, java.util.List<GoodsTradeRules.Commodity>>(GoodsPolicyKind.class);
        policies.putAll(base.goodsTrade().policies());
        var commodities = new java.util.ArrayList<>(policies.get(GoodsPolicyKind.PUBLIC_SETTLEMENT));
        commodities.add(new GoodsTradeRules.Commodity("minecraft:raw_iron", 0, 0, FixedScalar.whole(2), FixedScalar.whole(3)));
        policies.put(GoodsPolicyKind.PUBLIC_SETTLEMENT, java.util.List.copyOf(commodities));
        var prior = base.goodsTrade().supplyPlanning();
        var supplies = new java.util.HashMap<>(prior.commodities());
        supplies.put("minecraft:raw_iron", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy(500, 64, 64, 12000, 12000, false));
        var planning = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules(supplies,
                prior.maximumOrderItems(), prior.workCargoSlots(), prior.personalFoodItems(), prior.maximumTripCargoStacks(),
                prior.reserves(), prior.sourcing(), prior.economics());
        var trade = new GoodsTradeRules(base.goodsTrade().reviewInterval(), base.goodsTrade().orderLifetime(),
                base.goodsTrade().maximumBatch(), base.goodsTrade().maximumPairReviews(), policies, planning, base.goodsTrade().pricing());
        return new FrontierRuleset("frontier-v3-quarry-graybox-r23", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog().withDefinition(new WorkCatalog.Definition("minecraft:iron_ore", WorkOperation.EXTRACT,
                        HumanCapability.EXTRACTION, 210)), trade, base.initialSettlementStocks(), base.labour(), base.expedition(),
                base.extraction().withAdditionalPockets(pockets), base.execution(), base.production(), base.fields());
    }

    /** Explicit balance trial: eightfold baking heat and fourfold finite ore volume.
     * Prices, fuel energy, loot, population and initial warehouse stocks stay unchanged. */
    private static FrontierRuleset higherFuelDemand(FrontierRuleset base) {
        var production = base.production();
        var work = base.workCatalog().replaceDefinition(new WorkCatalog.Definition("minecraft:bread", WorkOperation.PRODUCE, HumanCapability.INDUSTRY, 640));
        java.util.function.UnaryOperator<io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionPocketProfile> larger =
                pocket -> new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionPocketProfile(
                        pocket.producerPeriod(), pocket.firstDepth(), Math.multiplyExact(pocket.depthCells(), 2),
                        pocket.firstRow(), Math.multiplyExact(pocket.rowCells(), 2), pocket.material());
        var extraction = base.extraction().withPocket(larger.apply(base.extraction().pocket().orElseThrow()))
                .withAdditionalPockets(base.extraction().additionalPockets().stream().map(larger).toList());
        return new FrontierRuleset("frontier-v3-quarry-graybox-r22", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                work, base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), extraction,
                base.execution(), production, base.fields());
    }

    private static FrontierRuleset dynamicFarming(FrontierRuleset base) {
        return new FrontierRuleset("frontier-v3-quarry-graybox-r21", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), new FieldBalance(base.fields().ordinarySide(), base.fields().extractiveSide(),
                        base.fields().agriculture(), java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationRules.graybox())));
    }

    private static FrontierRuleset coherentEconomy(FrontierRuleset base) {
        var prior = base.expedition();
        var expedition = new io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules(prior.personalStackSlots(),
                prior.personalFoodItems(), prior.packAnimalStackSlots(), prior.ticksPerRouteEdge(), prior.destinationWorkTicks(),
                prior.durationMarginPermille(), io.farfrontier.palemirror.frontier.v3.api.FixedScalar.ZERO,
                prior.formationSpacing(), prior.maxFormationStretch());
        return new FrontierRuleset("frontier-v3-quarry-graybox-r20", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade().withPricing(io.farfrontier.palemirror.frontier.v3.model.market.MarketPricingRules.adaptive()),
                base.initialSettlementStocks(), base.labour(), expedition, base.extraction(), base.execution(), base.production(), base.fields());
    }

    /** Mining towns have small fields: their export opportunity must be in the
     * finite terrain, not an initial stock grant or a guaranteed buyer. */
    private static FrontierRuleset productiveMiningTerritories(FrontierRuleset base) {
        java.util.function.UnaryOperator<io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionPocketProfile> everyProducer =
                pocket -> new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionPocketProfile(1,
                        pocket.firstDepth(), pocket.depthCells(), pocket.firstRow(), pocket.rowCells(), pocket.material());
        var extraction = base.extraction().withPocket(everyProducer.apply(base.extraction().pocket().orElseThrow()))
                .withAdditionalPockets(base.extraction().additionalPockets().stream().map(everyProducer).toList());
        return new FrontierRuleset("frontier-v3-quarry-graybox-r19", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), extraction,
                base.execution(), base.production(), base.fields());
    }

    /** A price seed, not a guaranteed sale or subsidy. One coal heats twenty
     * bread (sixty wheat); the old two-unit seed made fuel exports negligible
     * against a mining settlement's recurring grain imports. Recipes and cash
     * stay unchanged, and the existing market still adapts both quotes. */
    private static FrontierRuleset balancedFuelTrade(FrontierRuleset base) {
        var trade = base.goodsTrade().withPriceSeeds(GoodsPolicyKind.PUBLIC_SETTLEMENT,
                "minecraft:coal", FixedScalar.whole(20), FixedScalar.whole(30));
        return new FrontierRuleset("frontier-v3-quarry-graybox-r18", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), trade, base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields());
    }

    private static FrontierRuleset economicPlanning(FrontierRuleset base) {
        var prior = base.goodsTrade().supplyPlanning();
        var planning = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules(prior.commodities(),
                prior.maximumOrderItems(), prior.workCargoSlots(), prior.personalFoodItems(), prior.maximumTripCargoStacks(),
                prior.reserves(), prior.sourcing(), java.util.Optional.of(
                    new io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlanningRules(4, 4, 256)));
        return new FrontierRuleset("frontier-v3-quarry-graybox-r17", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade().withSupplyPlanning(planning), base.initialSettlementStocks(), base.labour(), base.expedition(),
                base.extraction(), base.execution(), base.production(), base.fields());
    }

    private static FrontierRuleset territorialAgriculture(FrontierRuleset base) {
        var prior = base.goodsTrade().supplyPlanning();
        var planning = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules(prior.commodities(),
                prior.maximumOrderItems(), prior.workCargoSlots(), prior.personalFoodItems(), prior.maximumTripCargoStacks(),
                prior.reserves(), java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingRules(10000, 100, 1500)));
        return new FrontierRuleset("frontier-v3-quarry-graybox-r16", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade().withSupplyPlanning(planning), base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), new FieldBalance(base.fields().ordinarySide(), base.fields().extractiveSide(),
                    java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.agriculture.GrayboxAgriculture.rules())));
    }

    private static FrontierRuleset distributedDeposits(FrontierRuleset base) {
        var prior = base.extraction().pocket().orElseThrow();
        var extraction = base.extraction().withAdditionalPockets(java.util.List.of(
                new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionPocketProfile(
                    prior.producerPeriod(), 4, 16, 0, 12, prior.material())));
        return new FrontierRuleset("frontier-v3-quarry-graybox-r15", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), extraction,
                base.execution(), base.production(), base.fields());
    }

    private static FrontierRuleset dynamicReserves(FrontierRuleset base) {
        var prior = base.goodsTrade().supplyPlanning();
        var planning = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules(prior.commodities(),
                prior.maximumOrderItems(), prior.workCargoSlots(), prior.personalFoodItems(), prior.maximumTripCargoStacks(),
                java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ReservePolicy(
                        base.goodsTrade().reviewInterval(), 500)));
        return new FrontierRuleset("frontier-v3-quarry-graybox-r14", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade().withSupplyPlanning(planning), base.initialSettlementStocks(), base.labour(),
                base.expedition(), base.extraction(), base.execution(), base.production(), base.fields());
    }

    /** Coal stays finite geology, not a warehouse grant. Ordinary mining and trade obtain it. */
    private static FrontierRuleset longFuelDeposits(FrontierRuleset base) {
        var prior = base.extraction().pocket().orElseThrow();
        var extraction = base.extraction().withPocket(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionPocketProfile(
                prior.producerPeriod(), 0, 32, 2, 21, prior.material()));
        var stocks = base.initialSettlementStocks().stream().filter(stock -> !stock.itemKind().equals("minecraft:coal")).toList();
        return new FrontierRuleset("frontier-v3-quarry-graybox-r13", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), stocks, base.labour(), base.expedition(), extraction, base.execution(), base.production(), base.fields());
    }

    /** New finite-stock profile: the graybox has one shared baking station per settlement.
     * Two bakers cannot run that single station concurrently. Historical R11 is unchanged. */
    private static FrontierRuleset longFuelReserve(FrontierRuleset base) {
        int reserve = Math.toIntExact(Math.multiplyExact(64L, Math.ceilDiv(ProductionFuelReserve.requiredItems(
                base.production(), base.workCatalog(), BakeryRecipes.BREAD, "minecraft:coal", 64, 1, 100_000L), 64L)));
        var stocks = base.initialSettlementStocks().stream().map(stock -> stock.itemKind().equals("minecraft:coal")
                ? new InitialSettlementStock(stock.settlementId(), stock.itemKind(), reserve) : stock).toList();
        var priorTrade = base.goodsTrade();
        var goods = new java.util.EnumMap<GoodsPolicyKind, java.util.List<GoodsTradeRules.Commodity>>(GoodsPolicyKind.class);
        goods.putAll(priorTrade.policies());
        goods.put(GoodsPolicyKind.PUBLIC_SETTLEMENT, goods.get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream().map(value ->
                value.itemKind().equals("minecraft:coal") ? new GoodsTradeRules.Commodity(value.itemKind(), 0, reserve,
                        value.minimumSellPrice(), value.maximumBuyPrice()) : value).toList());
        var trade = new GoodsTradeRules(priorTrade.reviewInterval(), priorTrade.orderLifetime(), priorTrade.maximumBatch(),
                priorTrade.maximumPairReviews(), goods, priorTrade.supplyPlanning(), priorTrade.pricing());
        var policies = new java.util.LinkedHashMap<>(trade.supplyPlanning().commodities());
        var coal = policies.get("minecraft:coal");
        policies.put("minecraft:coal", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy(
                coal.reorderPermille(), 32, 64, coal.leadTicks(), coal.maximumWaitTicks(), coal.essential()));
        var planning = trade.supplyPlanning();
        trade = trade.withSupplyPlanning(new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules(
                policies, planning.maximumOrderItems(), planning.workCargoSlots(), planning.personalFoodItems(), planning.maximumTripCargoStacks()));
        return new FrontierRuleset("frontier-v3-quarry-graybox-r12", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), trade, stocks, base.labour(), base.expedition(), base.extraction(), base.execution(), base.production(), base.fields());
    }

    private static FrontierRuleset marketQuarry(FrontierRuleset base) {
        var trade = base.goodsTrade().withPricing(io.farfrontier.palemirror.frontier.v3.model.market.MarketPricingRules.initial())
                .withPriceSeeds(GoodsPolicyKind.PUBLIC_SETTLEMENT, "minecraft:bread", FixedScalar.whole(4), FixedScalar.whole(6))
                .withPriceSeeds(GoodsPolicyKind.OWN_ACCOUNT_COMPANY, "minecraft:bread", FixedScalar.whole(4), FixedScalar.whole(6));
        return new FrontierRuleset("frontier-v3-quarry-graybox-r11", 27, base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), trade,
                base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(), base.execution(), base.production(), base.fields());
    }

    private static FrontierRuleset supplyQuarry(FrontierRuleset base) {
        var planning = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules(Map.of(
                "minecraft:bread", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy(500, 32, 64, 12000, 12000, true),
                "minecraft:wheat", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy(500, 32, 64, 12000, 12000, false),
                "minecraft:coal", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy(500, 4, 8, 12000, 12000, false),
                "minecraft:cobblestone", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy(500, 64, 128, 12000, 12000, false)),
                512, 1, 8, 4);
        var expedition = base.expedition();
        var bounded = new io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules(expedition.personalStackSlots(), planning.personalFoodItems(),
                6, expedition.ticksPerRouteEdge(), expedition.destinationWorkTicks(),
                expedition.durationMarginPermille(), expedition.replenishmentBudget(), expedition.formationSpacing(), expedition.maxFormationStretch());
        return new FrontierRuleset("frontier-v3-quarry-graybox-r10", 26, base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade().withSupplyPlanning(planning), base.initialSettlementStocks(), base.labour(),
                bounded, base.extraction(), base.execution(), base.production(), base.fields());
    }

    private static FrontierRuleset fuelledQuarry(FrontierRuleset base) {
        var coal = new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Definition(
                "pale_mirror:coal_extraction", new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block("minecraft:coal_ore", Map.of()),
                new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block("minecraft:air", Map.of()),
                base.extraction().source().toolRequirement(), "minecraft:blocks/coal_ore",
                java.util.List.of(new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output("minecraft:coal", 1)));
        var extraction = base.extraction().withPocket(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionPocketProfile(2, 1, 2, 2, 2, coal));
        var stocks = new java.util.ArrayList<InitialSettlementStock>();
        for (int home = 1; home <= 12; home++) {
            var id = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:" + home);
            stocks.add(new InitialSettlementStock(id, "minecraft:bread", 128));
            stocks.add(new InitialSettlementStock(id, "minecraft:coal", 4));
        }
        var trade = base.goodsTrade().withCommodity(GoodsPolicyKind.PUBLIC_SETTLEMENT,
                new GoodsTradeRules.Commodity("minecraft:coal", 0, 8, FixedScalar.whole(2), FixedScalar.whole(3)));
        return new FrontierRuleset("frontier-v3-quarry-graybox-r9", 25, base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog().withDefinition(new WorkCatalog.Definition("minecraft:coal_ore", WorkOperation.EXTRACT, HumanCapability.EXTRACTION, 140)),
                trade, stocks, base.labour(), base.expedition(), extraction, base.execution(), ProductionCatalog.fuelledGraybox(), new FieldBalance(16, 8));
    }

    private static FrontierRuleset expandingQuarry(FrontierRuleset base) {
        return new FrontierRuleset("frontier-v3-quarry-graybox-r3", 20, base.cadence(), base.spatial(), base.rates(), base.facilityCapacity(),
                base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(),
                io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules.expandingGraybox(), base.execution());
    }
    private static FrontierRuleset developingQuarry(FrontierRuleset base) {
        return new FrontierRuleset("frontier-v3-quarry-graybox-r4", 21, base.cadence(), base.spatial(), base.rates(), base.facilityCapacity(),
                base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(),
                io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules.developingGraybox(), base.execution());
    }
    private static FrontierRuleset terracedQuarry(FrontierRuleset base) {
        return new FrontierRuleset("frontier-v3-quarry-graybox-r6", 23, base.cadence(), base.spatial(), base.rates(), base.facilityCapacity(),
                base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog().withDefinition(new WorkCatalog.Definition("minecraft:grass_block", WorkOperation.EXTRACT,
                        HumanCapability.EXTRACTION, 40)), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(),
                io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules.terracedGraybox(), base.execution());
    }
    private static FrontierRuleset availableFrontQuarry(FrontierRuleset base) {
        return new FrontierRuleset("frontier-v3-quarry-graybox-r7", 24, base.cadence(), base.spatial(), base.rates(), base.facilityCapacity(),
                base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(),
                io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules.availableFrontGraybox(), base.execution());
    }

    /** Balance-only selector: production and public trade share the same larger stone target. */
    private static FrontierRuleset quarryReserve(FrontierRuleset base) {
        var extraction = base.extraction().withReserveItems(Math.multiplyExact(base.extraction().reserveItems(), 3));
        var priorTrade = base.goodsTrade();
        var policies = new java.util.EnumMap<GoodsPolicyKind, java.util.List<GoodsTradeRules.Commodity>>(GoodsPolicyKind.class);
        policies.putAll(priorTrade.policies());
        var publicGoods = policies.get(GoodsPolicyKind.PUBLIC_SETTLEMENT);
        if (publicGoods.stream().noneMatch(value -> value.itemKind().equals("minecraft:cobblestone")))
            throw new IllegalArgumentException("quarry balance requires its declared stone commodity");
        policies.put(GoodsPolicyKind.PUBLIC_SETTLEMENT, publicGoods.stream().map(value ->
                value.itemKind().equals("minecraft:cobblestone") ? new GoodsTradeRules.Commodity(value.itemKind(),
                        value.targetPerResident(), extraction.reserveItems(), value.minimumSellPrice(), value.maximumBuyPrice()) : value).toList());
        var trade = new GoodsTradeRules(priorTrade.reviewInterval(), priorTrade.orderLifetime(),
                priorTrade.maximumBatch(), priorTrade.maximumPairReviews(), policies);
        return new FrontierRuleset("frontier-v3-quarry-graybox-r8", base.schemaVersion(), base.cadence(), base.spatial(),
                base.rates(), base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(),
                base.resourceHarvestColdTravelTicksPerEdge(), base.workCatalog(), trade, base.initialSettlementStocks(),
                base.labour(), base.expedition(), extraction, base.execution());
    }

    private static FrontierRuleset populationExecution(String id, FrontierRuleset base) {
        return new FrontierRuleset(id, 19, base.cadence(), base.spatial(), base.rates(), base.facilityCapacity(),
                base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(),
                base.extraction(), FrontierRuleset.Execution.population());
    }

    /** A new pinned balance selector; old worlds retain their exact expedition clock and digest. */
    private static FrontierRuleset caravanPace(String id, FrontierRuleset base, long ticksPerEdge) {
        var prior = base.expedition();
        var expedition = new io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules(
                prior.personalStackSlots(), prior.personalFoodItems(), prior.packAnimalStackSlots(), ticksPerEdge,
                prior.destinationWorkTicks(), prior.durationMarginPermille(), prior.replenishmentBudget(),
                prior.formationSpacing(), prior.maxFormationStretch());
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(),
                base.resourceHarvestColdTravelTicksPerEdge(), base.workCatalog(), base.goodsTrade(),
                base.initialSettlementStocks(), base.labour(), expedition);
    }

    /** Explicit installed configuration, including its complete pinned digest on persistence. */
    public static FrontierRuleset installed(String id) {
        var selected = INSTALLED.get(id);
        if (selected == null) selected = IndependentSettlementProfiles.find(FURNISHED_RESTAURANT, id);
        if (selected == null) throw new IllegalArgumentException("unavailable Frontier ruleset: " + id);
        return selected;
    }

    public static FrontierRuleset legacyForSnapshotVersion(int version) {
        if (version < 41 || version > 79) throw new IllegalArgumentException("no explicit legacy ruleset for state version " + version);
        return LEGACY_PRE_RULESET_R79;
    }

    public static FrontierRuleset require(String id, int schemaVersion, String contentSha256) {
        FrontierRuleset ruleset = INSTALLED.get(id);
        if (ruleset == null) ruleset = IndependentSettlementProfiles.find(FURNISHED_RESTAURANT, id);
        if (ruleset == null || ruleset.schemaVersion() != schemaVersion || !ruleset.contentSha256().equals(contentSha256)) {
            throw new IllegalArgumentException("unavailable or incompatible Frontier ruleset: " + id);
        }
        return ruleset;
    }

    private static FrontierRuleset ruleset(String id, int schemaVersion, long resourceHarvestTraversalInterval,
                                           long routePatrolStepInterval, long coldTravelTicksPerEdge) {
        return new FrontierRuleset(id, schemaVersion,
                new FrontierRuleset.Cadence(1L, 3_000L, resourceHarvestTraversalInterval, 200L,
                        24_000L, 400L, 24_000L, 200L, 24_000L, 24_000L, 1_200L, 20L, 1_200L, 400L, 24_000L, 600L, 100L,
                        20L, 800L, 20L, 20L, routePatrolStepInterval, 6_000L, 200L, 200L, 100L, 800L, 900L, 1_000L, 2_000L,
                        6_000L, 1_000L, 8_000L, 1_600L, 20L, 3_200L, 100L, 2_400L, 2_400L),
                new FrontierRuleset.Spatial(160, 160, 32, 48, 64, 128, 16, 64, 12),
                new FrontierRuleset.Rates(new FixedScalar(125_000L), new FixedScalar(250_000L), FixedScalar.whole(100L), FixedScalar.whole(2L)),
                new FrontierRuleset.FacilityCapacity(4, 8, 4, 2, 3, 1),
                new FrontierRuleset.Combat(FixedScalar.whole(4), FixedScalar.whole(2), FixedScalar.whole(6), FixedScalar.whole(3), FixedScalar.ONE),
                new FrontierRuleset.HiveCommand(6, 1, 2, 1, 200L, 100L), FrontierRuleset.ResidentLife.initial(),
                coldTravelTicksPerEdge);
    }
}
