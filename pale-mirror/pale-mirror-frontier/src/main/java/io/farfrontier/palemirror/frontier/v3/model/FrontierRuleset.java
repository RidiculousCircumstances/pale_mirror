package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Immutable balance and cadence contract for one Frontier world lineage.
 *
 * <p>This is deliberately data rather than a process-local bag of constants: its selector is
 * persisted with every recovery image and its content digest is part of the bootstrap manifest.
 * Limits which merely protect memory or bounded algorithms do not belong here.</p>
 */
public record FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                              FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                              ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                              GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                              SettlementLabourRules labour,
                              io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
                              io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction,
                              Execution execution, ProductionCatalog production, FieldBalance fields,
                              io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools, FrontierWorldLayout worldLayout,
                              io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules forestry,
                              io.farfrontier.palemirror.frontier.v3.model.security.SecurityRules security,
                              io.farfrontier.palemirror.frontier.v3.model.combat.RangedRules ranged,
                              io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalRules clinical,
                              io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec genesis) {
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
            FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand, ResidentLife residentLife,
            long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog, GoodsTradeRules goodsTrade,
            java.util.List<InitialSettlementStock> initialSettlementStocks, SettlementLabourRules labour,
            io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
            io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction, Execution execution,
            ProductionCatalog production, FieldBalance fields, io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools,
            FrontierWorldLayout worldLayout, io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules forestry,
            io.farfrontier.palemirror.frontier.v3.model.security.SecurityRules security,
            io.farfrontier.palemirror.frontier.v3.model.combat.RangedRules ranged,
            io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalRules clinical) {
        this(id,schemaVersion,cadence,spatial,rates,facilityCapacity,combat,hiveCommand,residentLife,
                resourceHarvestColdTravelTicksPerEdge,workCatalog,goodsTrade,initialSettlementStocks,labour,
                expedition,extraction,execution,production,fields,tools,worldLayout,forestry,security,ranged,clinical,
                io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec.authoredGraybox());
    }

    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
            FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand, ResidentLife residentLife,
            long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog, GoodsTradeRules goodsTrade,
            java.util.List<InitialSettlementStock> initialSettlementStocks, SettlementLabourRules labour,
            io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
            io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction, Execution execution,
            ProductionCatalog production, FieldBalance fields, io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools,
            FrontierWorldLayout worldLayout, io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules forestry,
            io.farfrontier.palemirror.frontier.v3.model.security.SecurityRules security,io.farfrontier.palemirror.frontier.v3.model.combat.RangedRules ranged) {
        this(id,schemaVersion,cadence,spatial,rates,facilityCapacity,combat,hiveCommand,residentLife,resourceHarvestColdTravelTicksPerEdge,
                workCatalog,goodsTrade,initialSettlementStocks,labour,expedition,extraction,execution,production,fields,tools,worldLayout,forestry,security,ranged,
                io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalRules.initial());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
            FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand, ResidentLife residentLife,
            long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog, GoodsTradeRules goodsTrade,
            java.util.List<InitialSettlementStock> initialSettlementStocks, SettlementLabourRules labour,
            io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
            io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction, Execution execution,
            ProductionCatalog production, FieldBalance fields, io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools,
            FrontierWorldLayout worldLayout, io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules forestry,
            io.farfrontier.palemirror.frontier.v3.model.security.SecurityRules security) {
        this(id,schemaVersion,cadence,spatial,rates,facilityCapacity,combat,hiveCommand,residentLife,resourceHarvestColdTravelTicksPerEdge,
                workCatalog,goodsTrade,initialSettlementStocks,labour,expedition,extraction,execution,production,fields,tools,worldLayout,forestry,
                security,io.farfrontier.palemirror.frontier.v3.model.combat.RangedRules.initial());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                           SettlementLabourRules labour,
                           io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
                           io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction,
                           Execution execution, ProductionCatalog production, FieldBalance fields,
                           io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools, FrontierWorldLayout worldLayout,
                           io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules forestry) {
        this(id,schemaVersion,cadence,spatial,rates,facilityCapacity,combat,hiveCommand,residentLife,
                resourceHarvestColdTravelTicksPerEdge,workCatalog,goodsTrade,initialSettlementStocks,labour,
                expedition,extraction,execution,production,fields,tools,worldLayout,forestry,
                io.farfrontier.palemirror.frontier.v3.model.security.SecurityRules.initial());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                           SettlementLabourRules labour,
                           io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
                           io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction,
                           Execution execution, ProductionCatalog production, FieldBalance fields,
                           io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools, FrontierWorldLayout worldLayout) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand, residentLife,
                resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, initialSettlementStocks, labour,
                expedition, extraction, execution, production, fields, tools, worldLayout,
                io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules.disabled());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                           SettlementLabourRules labour,
                           io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
                           io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction,
                           Execution execution, ProductionCatalog production, FieldBalance fields,
                           io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand, residentLife,
                resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, initialSettlementStocks, labour,
                expedition, extraction, execution, production, fields, tools, FrontierWorldLayout.compact());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                           SettlementLabourRules labour,
                           io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
                           io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction,
                           Execution execution, ProductionCatalog production, FieldBalance fields) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand, residentLife,
                resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, initialSettlementStocks, labour,
                expedition, extraction, execution, production, fields,
                GrayboxToolCatalog.initial());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                           SettlementLabourRules labour,
                           io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
                           io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction,
                           Execution execution, ProductionCatalog production) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand, residentLife,
                resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, initialSettlementStocks, labour,
                expedition, extraction, execution, production, FieldBalance.uniform());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                           SettlementLabourRules labour,
                           io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
                           io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction,
                           Execution execution) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand, residentLife,
                resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, initialSettlementStocks, labour,
                expedition, extraction, execution, ProductionCatalog.initial());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                           SettlementLabourRules labour,
                           io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition,
                           io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules extraction) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand, residentLife,
                resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, initialSettlementStocks, labour,
                expedition, extraction, Execution.previous());
    }

    /** Deterministic admission costs, never wall-clock durations or work/satiety cadence. */
    public record Execution(int maxActions, int maxWeight, int policyReviewWeight) {
        public Execution {
            if (maxActions < 1 || maxActions > 512 || maxWeight < 1 || maxWeight > 4096
                    || policyReviewWeight < 1 || policyReviewWeight > maxWeight)
                throw new IllegalArgumentException("invalid bounded execution policy");
        }
        public static Execution previous() { return new Execution(4, 512, 1); }
        public static Execution population() { return new Execution(64, 128, 8); }
        String canonicalText() { return maxActions + ":" + maxWeight + ":" + policyReviewWeight; }
        public io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget budget() {
            return new io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget(maxActions, maxWeight);
        }
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                           SettlementLabourRules labour,
                           io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules expedition) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand, residentLife,
                resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, initialSettlementStocks, labour,
                expedition, io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules.disabled());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks,
                           SettlementLabourRules labour) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand, residentLife,
                resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, initialSettlementStocks, labour,
                io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules.initial());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade, java.util.List<InitialSettlementStock> initialSettlementStocks) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand, residentLife,
                resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, initialSettlementStocks, SettlementLabourRules.initial());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog,
                           GoodsTradeRules goodsTrade) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand,
                residentLife, resourceHarvestColdTravelTicksPerEdge, workCatalog, goodsTrade, java.util.List.of());
    }
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge, WorkCatalog workCatalog) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand,
                residentLife, resourceHarvestColdTravelTicksPerEdge, workCatalog, GoodsTradeRules.standard());
    }
    /** Retains exact historical R4-and-earlier digests while those selectors remain installed. */
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand,
                ResidentLife.initial(), cadence.resourceHarvestTraversalInterval());
    }

    /** Historical selectors used one cadence for both visible checkpoints and COLD travel. */
    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand,
                residentLife, cadence.resourceHarvestTraversalInterval());
    }

    public FrontierRuleset(String id, int schemaVersion, Cadence cadence, Spatial spatial, Rates rates,
                           FacilityCapacity facilityCapacity, Combat combat, HiveCommand hiveCommand,
                           ResidentLife residentLife, long resourceHarvestColdTravelTicksPerEdge) {
        this(id, schemaVersion, cadence, spatial, rates, facilityCapacity, combat, hiveCommand,
                residentLife, resourceHarvestColdTravelTicksPerEdge, WorkCatalog.initial());
    }

    public FrontierRuleset {
        Objects.requireNonNull(genesis,"explicit genesis owner and preparation policy");
        Objects.requireNonNull(clinical);Objects.requireNonNull(ranged);
        Objects.requireNonNull(security);
        Objects.requireNonNull(forestry);
        Objects.requireNonNull(worldLayout);
        java.util.Objects.requireNonNull(tools);
        java.util.Objects.requireNonNull(fields);
        if (schemaVersion < 25 && (!fields.equals(FieldBalance.uniform()) || extraction.pocket().isPresent()))
            throw new IllegalArgumentException("specialized authored deposits/fields require the explicit production profile");
        if (id == null || id.isBlank() || !id.matches("[a-z0-9][a-z0-9._-]*")) {
            throw new IllegalArgumentException("ruleset id must be a stable lowercase identifier");
        }
        if (schemaVersion <= 0) throw new IllegalArgumentException("ruleset schema version must be positive");
        workCatalog = Objects.requireNonNull(workCatalog, "work catalog");
        goodsTrade = Objects.requireNonNull(goodsTrade, "goods trade rules");
        labour = Objects.requireNonNull(labour, "labour rules");
        expedition = Objects.requireNonNull(expedition, "expedition rules");
        extraction = Objects.requireNonNull(extraction, "extraction rules");
        execution = Objects.requireNonNull(execution, "execution policy");
        production = Objects.requireNonNull(production, "production catalog");
        if (schemaVersion < 25 && !production.equals(ProductionCatalog.initial()))
            throw new IllegalArgumentException("custom production catalog requires hashed schema25");
        for (var recipe : production.recipes())
            workCatalog.require(recipe.product().itemKind(), WorkOperation.PRODUCE);
        if (schemaVersion < 19 && !execution.equals(Execution.previous()))
            throw new IllegalArgumentException("custom execution budgets require hashed schema19");
        if (schemaVersion < 18 && !extraction.equals(
                io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules.disabled()))
            throw new IllegalArgumentException("custom extraction rules require hashed schema18");
        if (extraction.enabled() != labour.entries().containsKey(ResidentWorkKind.EXTRACTION))
            throw new IllegalArgumentException("extraction content and staffing must be explicitly enabled together");
        if (forestry.enabled() != labour.entries().containsKey(ResidentWorkKind.FORESTRY))
            throw new IllegalArgumentException("forestry content and staffing must be explicitly enabled together");
        if (forestry.enabled() && labour.entries().get(ResidentWorkKind.FORESTRY).targetWorkers() != forestry.workersPerSettlement())
            throw new IllegalArgumentException("forestry staffing differs from its declared content policy");
        if (extraction.enabled()) {
            var operation = workCatalog.require(extraction.source().before().kind(), WorkOperation.EXTRACT);
            if (operation.capability() != HumanCapability.EXTRACTION
                    || labour.entries().get(ResidentWorkKind.EXTRACTION).targetWorkers() != extraction.minersPerSite())
                throw new IllegalArgumentException("extraction work rate or staffing differs from its content declaration");
        }
        if (schemaVersion < 17 && !expedition.equals(
                io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionRules.initial()))
            throw new IllegalArgumentException("custom expedition policy requires hashed schema17");
        if (schemaVersion < 16 && !labour.equals(SettlementLabourRules.initial()))
            throw new IllegalArgumentException("custom labour rules require their hashed schema16 profile");
        initialSettlementStocks = java.util.List.copyOf(initialSettlementStocks);
        if (initialSettlementStocks.size() > 64 || schemaVersion < 15 && !initialSettlementStocks.isEmpty()
                || initialSettlementStocks.stream().map(value -> value.settlementId().value() + '|' + value.itemKind()).distinct().count()
                    != initialSettlementStocks.size())
            throw new IllegalArgumentException("initial settlement stock requires a bounded unique schema15 catalog");
        cadence = Objects.requireNonNull(cadence, "cadence");
        spatial = Objects.requireNonNull(spatial, "spatial");
        rates = Objects.requireNonNull(rates, "rates");
        facilityCapacity = Objects.requireNonNull(facilityCapacity, "facility capacity");
        combat = Objects.requireNonNull(combat, "combat");
        hiveCommand = Objects.requireNonNull(hiveCommand, "hive command");
        residentLife = Objects.requireNonNull(residentLife, "resident life");
        if (resourceHarvestColdTravelTicksPerEdge <= 0L)
            throw new IllegalArgumentException("resource harvest cold travel ticks per edge must be positive");
    }

    /** SHA-256 of the complete stable selector and canonical field values. */
    public String contentSha256() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonicalText().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", impossible);
        }
    }

    public io.farfrontier.palemirror.frontier.v3.model.combat.EvasionRules evasion(){return io.farfrontier.palemirror.frontier.v3.model.combat.EvasionRules.initial();}
    public io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalRules pedestrianTraversal(){return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalRules.initial();}
    public io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionRules locomotion(){return io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionRules.initial();}
    public io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules melee(){return io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules.initial();}

    private String canonicalText() {
        return io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingCatalog.standard().canonicalText() + '|' + id + '|' + schemaVersion + '|' + cadence.canonicalText() + '|' + spatial.canonicalText() + '|' + rates.canonicalText()
                + '|' + facilityCapacity.canonicalText() + '|' + combat.canonicalText() + '|' + hiveCommand.canonicalText()
                + (schemaVersion >= 7 ? "|" + residentLife.canonicalText() : "")
                + (schemaVersion >= 9 ? "|" + resourceHarvestColdTravelTicksPerEdge : "")
                + (schemaVersion >= 13 ? "|" + workCatalog.canonicalText() : "")
                + (schemaVersion >= 14 ? "|" + goodsTrade.canonicalText() : "")
                + (schemaVersion >= 15 ? "|" + initialSettlementStocks.stream()
                    .map(InitialSettlementStock::canonicalText).sorted().collect(java.util.stream.Collectors.joining(";")) : "")
                + (schemaVersion >= 16 ? "|" + labour.canonicalText() : "")
                + (schemaVersion >= 17 ? "|" + expedition.canonicalText() : "")
                + (schemaVersion >= 18 ? "|" + extraction.canonicalText() : "")
                + (schemaVersion >= 19 ? "|" + execution.canonicalText() : "")
                + (schemaVersion >= 25 ? "|" + production.canonicalText() + "|fields=" + fields.canonicalText() : "")
                + (tools.definitions().isEmpty() ? "" : "|tools=" + tools.canonicalText())
                + (worldLayout.equals(FrontierWorldLayout.compact()) ? "" : "|layout=" + worldLayout.canonicalText())
                + (forestry.enabled() ? "|forestry=" + forestry.canonicalText() : "")
                + "|security=" + security.canonicalText()+"|ranged="+ranged.canonicalText()+"|melee="+melee().canonicalText()+"|locomotion="+locomotion().canonicalText()+"|evasion="+evasion().canonicalText()
                        +"|pedestrianTraversal="+pedestrianTraversal().canonicalText()+"|clinical="+clinical().canonicalText()
                + (genesis.equals(io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec.authoredGraybox()) ? "" : "|genesis="+genesis.canonicalText());
    }

    /** Balance and settlement policy for exact resident activities. No competing due-time queue. */
    public record ResidentLife(int dayTicks, int workTicks, long satietyUnitTicks,
                               int eatBelowUnits, int mealTargetUnits,
                               FoodCatalog foods, int satietyCapacityUnits,
                               int metabolismDefaultPermille, int metabolismMinPermille,
                               int metabolismMaxPermille, int metabolismBaselineSpreadPermille,
                               StarvationPolicy starvation, io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutineRules routines,
                               java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.rest.RestRules> rest) {
        public ResidentLife(int dayTicks,int workTicks,long satietyUnitTicks,int eatBelowUnits,int mealTargetUnits,
                FoodCatalog foods,int satietyCapacityUnits,int metabolismDefaultPermille,int metabolismMinPermille,
                int metabolismMaxPermille,int metabolismBaselineSpreadPermille,StarvationPolicy starvation,io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutineRules routines) {
            this(dayTicks,workTicks,satietyUnitTicks,eatBelowUnits,mealTargetUnits,foods,satietyCapacityUnits,metabolismDefaultPermille,
                    metabolismMinPermille,metabolismMaxPermille,metabolismBaselineSpreadPermille,starvation,routines,java.util.Optional.empty());
        }
        /** People grow tired and sleep. Older rules know neither. */
        public ResidentLife withRest(io.farfrontier.palemirror.frontier.v3.model.rest.RestRules value) {
            return new ResidentLife(dayTicks,workTicks,satietyUnitTicks,eatBelowUnits,mealTargetUnits,foods,satietyCapacityUnits,
                    metabolismDefaultPermille,metabolismMinPermille,metabolismMaxPermille,metabolismBaselineSpreadPermille,starvation,routines,java.util.Optional.of(value));
        }
        public ResidentLife(int dayTicks,int workTicks,long satietyUnitTicks,int eatBelowUnits,int mealTargetUnits,
                FoodCatalog foods,int satietyCapacityUnits,int metabolismDefaultPermille,int metabolismMinPermille,
                int metabolismMaxPermille,int metabolismBaselineSpreadPermille,StarvationPolicy starvation) {
            this(dayTicks,workTicks,satietyUnitTicks,eatBelowUnits,mealTargetUnits,foods,satietyCapacityUnits,
                    metabolismDefaultPermille,metabolismMinPermille,metabolismMaxPermille,metabolismBaselineSpreadPermille,starvation,
                    io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutineRules.disabled());
        }
        public ResidentLife withRoutines(io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutineRules value) {
            return new ResidentLife(dayTicks,workTicks,satietyUnitTicks,eatBelowUnits,mealTargetUnits,foods,satietyCapacityUnits,
                    metabolismDefaultPermille,metabolismMinPermille,metabolismMaxPermille,metabolismBaselineSpreadPermille,starvation,value,rest);
        }
        public ResidentLife(int dayTicks, int workTicks, long satietyUnitTicks,
                            int eatBelowUnits, int mealTargetUnits, int breadNutritionUnits, int satietyCapacityUnits,
                            int metabolismDefaultPermille, int metabolismMinPermille, int metabolismMaxPermille,
                            int metabolismBaselineSpreadPermille, StarvationPolicy starvation) {
            this(dayTicks, workTicks, satietyUnitTicks, eatBelowUnits, mealTargetUnits,
                    FoodCatalog.bread(breadNutritionUnits), satietyCapacityUnits, metabolismDefaultPermille,
                    metabolismMinPermille, metabolismMaxPermille, metabolismBaselineSpreadPermille, starvation);
        }
        public ResidentLife(int dayTicks, int workTicks, long satietyUnitTicks,
                            int eatBelowUnits, int mealTargetUnits, int breadNutritionUnits, int satietyCapacityUnits,
                            int metabolismDefaultPermille, int metabolismMinPermille, int metabolismMaxPermille,
                            int metabolismBaselineSpreadPermille) {
            this(dayTicks, workTicks, satietyUnitTicks, eatBelowUnits, mealTargetUnits, breadNutritionUnits,
                    satietyCapacityUnits, metabolismDefaultPermille, metabolismMinPermille, metabolismMaxPermille,
                    metabolismBaselineSpreadPermille, new StarvationPolicy(240L, 120L, eatBelowUnits));
        }
        public ResidentLife(int dayTicks, int workTicks, long satietyUnitTicks,
                            int eatBelowUnits, int mealTargetUnits,
                            int breadNutritionUnits, int satietyCapacityUnits) {
            this(dayTicks, workTicks, satietyUnitTicks, eatBelowUnits, mealTargetUnits,
                    breadNutritionUnits, satietyCapacityUnits,
                    ResidentCharacteristics.DEFAULT_METABOLISM_PERMILLE,
                    ResidentCharacteristics.MIN_METABOLISM_PERMILLE,
                    ResidentCharacteristics.MAX_METABOLISM_PERMILLE, 100);
        }

        public ResidentLife(int dayTicks, int workTicks, long satietyUnitTicks,
                            int eatBelowUnits, int mealTargetUnits,
                            int breadNutritionUnits, int satietyCapacityUnits,
                            int metabolismDefaultPermille, int metabolismMinPermille,
                            int metabolismMaxPermille) {
            this(dayTicks, workTicks, satietyUnitTicks, eatBelowUnits, mealTargetUnits,
                    breadNutritionUnits, satietyCapacityUnits, metabolismDefaultPermille,
                    metabolismMinPermille, metabolismMaxPermille, 100);
        }

        public ResidentLife {
            Objects.requireNonNull(foods, "edible catalog");
            Objects.requireNonNull(starvation, "starvation policy");
            Objects.requireNonNull(routines, "resident routine policy");
            if (rest.filter(value -> value.sleepStartTick() < workTicks || (long) value.sleepStartTick() + value.sleepTicks() > dayTicks).isPresent())
                throw new IllegalArgumentException("sleep must lie within the free part of the day");
            if (dayTicks < 2 || workTicks < 1 || workTicks >= dayTicks || satietyUnitTicks < 1
                    || eatBelowUnits < 1 || mealTargetUnits <= eatBelowUnits
                    || satietyCapacityUnits < mealTargetUnits
                    || satietyCapacityUnits > ResidentNutrition.MAX_SATIETY_UNITS
                    || satietyUnitTicks > Long.MAX_VALUE / (Math.max(1L, satietyCapacityUnits) * 1_000L)
                    || starvation.recoverAtOrAboveUnits() > satietyCapacityUnits
                    || metabolismMinPermille < ResidentCharacteristics.MIN_METABOLISM_PERMILLE
                    || metabolismDefaultPermille < metabolismMinPermille
                    || metabolismDefaultPermille > metabolismMaxPermille
                    || metabolismMaxPermille > ResidentCharacteristics.MAX_METABOLISM_PERMILLE
                    || metabolismBaselineSpreadPermille < 0
                    || metabolismBaselineSpreadPermille > 1_000) {
                throw new IllegalArgumentException("resident life policy has invalid schedule or hunger bounds");
            }
        }

        /** Bread production/export balance, not the resident's generic consumption protocol. */
        public int breadNutritionUnits() { return foods.require(FoodCatalog.BREAD).nutritionPerItem(); }

        public static ResidentLife initial() {
            return new ResidentLife(24_000, 12_000, 72L, 668, 900, 1_000, 1_000);
        }
        public static ResidentLife dailyBreadMeals() {
            // A normal meal replaces one day's metabolism: two 500-unit loaves.
            // The remaining 1000 units are a reserve, not a debt of missed meals.
            return new ResidentLife(24_000, 12_000, 24L, 1_001, 2_000,
                    new FoodCatalog(java.util.Map.of(FoodCatalog.BREAD, new FoodCatalog.Food(FoodCatalog.BREAD, 500, 2))),
                    2_000, ResidentCharacteristics.DEFAULT_METABOLISM_PERMILLE,
                    ResidentCharacteristics.MIN_METABOLISM_PERMILLE, ResidentCharacteristics.MAX_METABOLISM_PERMILLE,
                    100, new StarvationPolicy(240L, 120L, 1_001));
        }

        public io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules melee(){return io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules.initial();}

    private String canonicalText() {
            return dayTicks + "," + workTicks + "," + satietyUnitTicks + "," + eatBelowUnits
                    + "," + mealTargetUnits + ",foods[" + foods.canonicalText() + "]," + satietyCapacityUnits
                    + "," + metabolismDefaultPermille + "," + metabolismMinPermille + "," + metabolismMaxPermille
                    + "," + metabolismBaselineSpreadPermille + "," + starvation.gainTicksPerUnit()
                    + "," + starvation.recoveryTicksPerUnit() + "," + starvation.recoverAtOrAboveUnits()
                    + ",routines[" + routines.canonicalText() + "]"
                    + rest.map(value -> ",rest[" + value.canonicalText() + "]").orElse("");
        }
    }

    public record StarvationPolicy(long gainTicksPerUnit, long recoveryTicksPerUnit, int recoverAtOrAboveUnits) {
        public StarvationPolicy {
            if (gainTicksPerUnit < 1 || recoveryTicksPerUnit < 1 || recoverAtOrAboveUnits < 1
                    || gainTicksPerUnit > Long.MAX_VALUE / ResidentStarvation.MAX_SEVERITY_UNITS
                    || recoveryTicksPerUnit > Long.MAX_VALUE / ResidentStarvation.MAX_SEVERITY_UNITS)
                throw new IllegalArgumentException("invalid starvation exposure/recovery policy");
        }
    }

    /** All elapsed-time choices used by the canonical process layer. */
    public record Cadence(long resourceInitialPreparationTick,
                          long resourceGrowthStageInterval,
                          long resourceHarvestTraversalInterval,
                          long resourceHarvestRetryInterval,
                          long companyFoundationReviewInterval,
                          long strategicReviewInterval,
                          long populationBirthReviewInterval,
                          long populationBirthCompletionDelay,
                          long provisionInitialReviewTick,
                          long provisionReviewInterval,
                          long migrationReviewInterval,
                          long migrationStepInterval,
                          long humanHealthProgressionDelay,
                          long marketRetryInterval,
                          long marketDemandLifetime,
                          long hiveInfectionPulseInterval,
                          long hiveScoutPatrolInterval,
                          long hiveNutrientTransferStepInterval,
                          long hivePerceptionRefreshInterval,
                          long hiveSettlementAssaultStepInterval,
                          long hiveSettlementAssaultCombatInterval,
                          long routePatrolStepInterval,
                          long transportReviewInterval,
                          long decontaminationScanInterval,
                          long structuralRepairScanInterval,
                          long routeConstructionScanInterval,
                          long structuralRepairInitialScanTick,
                          long routeConstructionInitialScanTick,
                          long decontaminationInitialScanTick,
                          long settlementStrategicInitialReviewTick,
                          long populationBirthInitialReviewTick,
                          long companyFoundationInitialReviewTick,
                          long populationMigrationInitialReviewTick,
                          long hiveScoutInitialPatrolTick,
                          long hiveScoutInitialStagger,
                          long hiveStrategicInitialReviewTick,
                          long settlementInitialStagger,
                          long hiveTerritoryKnowledgeMaxAge,
                          long hiveSettlementKnowledgeMaxAge) {
        public Cadence {
            requirePositive(resourceInitialPreparationTick, "resource initial preparation tick");
            requirePositive(resourceGrowthStageInterval, "resource growth stage interval");
            requirePositive(resourceHarvestTraversalInterval, "resource harvest traversal interval");
            requirePositive(resourceHarvestRetryInterval, "resource harvest retry interval");
            requirePositive(companyFoundationReviewInterval, "company foundation review interval");
            requirePositive(strategicReviewInterval, "strategic review interval");
            requirePositive(populationBirthReviewInterval, "population birth review interval");
            requirePositive(populationBirthCompletionDelay, "population birth completion delay");
            requirePositive(provisionInitialReviewTick, "provision initial review tick");
            requirePositive(provisionReviewInterval, "provision review interval");
            requirePositive(migrationReviewInterval, "migration review interval");
            requirePositive(migrationStepInterval, "migration step interval");
            requirePositive(humanHealthProgressionDelay, "human health progression delay");
            requirePositive(marketRetryInterval, "market retry interval");
            requirePositive(marketDemandLifetime, "market demand lifetime");
            requirePositive(hiveInfectionPulseInterval, "hive infection pulse interval");
            requirePositive(hiveScoutPatrolInterval, "hive scout patrol interval");
            requirePositive(hiveNutrientTransferStepInterval, "hive nutrient transfer step interval");
            requirePositive(hivePerceptionRefreshInterval, "hive perception refresh interval");
            requirePositive(hiveSettlementAssaultStepInterval, "hive settlement assault step interval");
            requirePositive(hiveSettlementAssaultCombatInterval, "hive settlement assault combat interval");
            requirePositive(routePatrolStepInterval, "route patrol step interval");
            requirePositive(transportReviewInterval, "transport review interval");
            requirePositive(decontaminationScanInterval, "decontamination scan interval");
            requirePositive(structuralRepairScanInterval, "structural repair scan interval");
            requirePositive(routeConstructionScanInterval, "route construction scan interval");
            requirePositive(structuralRepairInitialScanTick, "structural repair initial scan tick");
            requirePositive(routeConstructionInitialScanTick, "route construction initial scan tick");
            requirePositive(decontaminationInitialScanTick, "decontamination initial scan tick");
            requirePositive(settlementStrategicInitialReviewTick, "settlement strategic initial review tick");
            requirePositive(populationBirthInitialReviewTick, "population birth initial review tick");
            requirePositive(companyFoundationInitialReviewTick, "company foundation initial review tick");
            requirePositive(populationMigrationInitialReviewTick, "population migration initial review tick");
            requirePositive(hiveScoutInitialPatrolTick, "hive scout initial patrol tick");
            requirePositive(hiveScoutInitialStagger, "hive scout initial stagger");
            requirePositive(hiveStrategicInitialReviewTick, "hive strategic initial review tick");
            requirePositive(settlementInitialStagger, "settlement initial stagger");
            requirePositive(hiveTerritoryKnowledgeMaxAge, "hive territory knowledge max age");
            requirePositive(hiveSettlementKnowledgeMaxAge, "hive settlement knowledge max age");
        }
        public io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules melee(){return io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules.initial();}

    private String canonicalText() {
            return resourceInitialPreparationTick + "," + resourceGrowthStageInterval + "," + resourceHarvestTraversalInterval + "," + resourceHarvestRetryInterval + "," + companyFoundationReviewInterval
                    + "," + strategicReviewInterval + "," + populationBirthReviewInterval + "," + populationBirthCompletionDelay + "," + provisionInitialReviewTick
                    + "," + provisionReviewInterval + "," + migrationReviewInterval + "," + migrationStepInterval + "," + humanHealthProgressionDelay
                    + "," + marketRetryInterval + "," + marketDemandLifetime + "," + hiveInfectionPulseInterval + "," + hiveScoutPatrolInterval
                    + "," + hiveNutrientTransferStepInterval + "," + hivePerceptionRefreshInterval
                    + "," + hiveSettlementAssaultStepInterval + "," + hiveSettlementAssaultCombatInterval + "," + routePatrolStepInterval + "," + transportReviewInterval
                    + "," + decontaminationScanInterval + "," + structuralRepairScanInterval + "," + routeConstructionScanInterval
                    + "," + structuralRepairInitialScanTick + "," + routeConstructionInitialScanTick + "," + decontaminationInitialScanTick
                    + "," + settlementStrategicInitialReviewTick + "," + populationBirthInitialReviewTick + "," + companyFoundationInitialReviewTick
                    + "," + populationMigrationInitialReviewTick + "," + hiveScoutInitialPatrolTick
                    + "," + hiveScoutInitialStagger + "," + hiveStrategicInitialReviewTick + "," + settlementInitialStagger
                    + "," + hiveTerritoryKnowledgeMaxAge + "," + hiveSettlementKnowledgeMaxAge;
        }
    }

    /** World-scale distances and COLD movement strides used by the canonical process layer. */
    public record Spatial(int decontaminationResponseRadius,
                          int settlementInfectionRadius,
                          int hiveTerritoryGanglionRadius,
                          int hiveTerritoryScoutRadius,
                          int hiveSettlementSightRadius,
                          int hiveScoutPatrolRadius,
                          int hiveScoutPatrolStep,
                          int hiveSettlementAssaultTerritoryRadius,
                          int hiveSettlementAssaultColdStepBlocks) {
        public Spatial {
            requirePositive(decontaminationResponseRadius, "decontamination response radius");
            requirePositive(settlementInfectionRadius, "settlement infection radius");
            requirePositive(hiveTerritoryGanglionRadius, "hive territory ganglion radius");
            requirePositive(hiveTerritoryScoutRadius, "hive territory scout radius");
            requirePositive(hiveSettlementSightRadius, "hive settlement sight radius");
            requirePositive(hiveScoutPatrolRadius, "hive scout patrol radius");
            requirePositive(hiveScoutPatrolStep, "hive scout patrol step");
            requirePositive(hiveSettlementAssaultTerritoryRadius, "hive settlement assault territory radius");
            requirePositive(hiveSettlementAssaultColdStepBlocks, "hive settlement assault COLD step");
        }
        public io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules melee(){return io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules.initial();}

    private String canonicalText() {
            return decontaminationResponseRadius + "," + settlementInfectionRadius + "," + hiveTerritoryGanglionRadius
                    + "," + hiveTerritoryScoutRadius + "," + hiveSettlementSightRadius + "," + hiveScoutPatrolRadius + "," + hiveScoutPatrolStep
                    + "," + hiveSettlementAssaultTerritoryRadius + "," + hiveSettlementAssaultColdStepBlocks;
        }
    }

    /** Fixed-point gains belong to the world contract for the same reason as cadence does. */
    public record Rates(FixedScalar hiveInfectionPulseGain, FixedScalar decontaminationReduction,
                        FixedScalar initialSettlementTreasury, FixedScalar worksJobPrice) {
        public Rates {
            hiveInfectionPulseGain = Objects.requireNonNull(hiveInfectionPulseGain, "hive infection pulse gain");
            decontaminationReduction = Objects.requireNonNull(decontaminationReduction, "decontamination reduction");
            initialSettlementTreasury = Objects.requireNonNull(initialSettlementTreasury, "initial settlement treasury");
            worksJobPrice = Objects.requireNonNull(worksJobPrice, "works job price");
            if (hiveInfectionPulseGain.compareTo(FixedScalar.ZERO) <= 0 || hiveInfectionPulseGain.compareTo(FixedScalar.ONE) > 0) {
                throw new IllegalArgumentException("hive infection pulse gain must be in (0, 1]");
            }
            if (decontaminationReduction.compareTo(FixedScalar.ZERO) <= 0 || decontaminationReduction.compareTo(FixedScalar.ONE) > 0) {
                throw new IllegalArgumentException("decontamination reduction must be in (0, 1]");
            }
            if (initialSettlementTreasury.compareTo(FixedScalar.ZERO) < 0 || worksJobPrice.compareTo(FixedScalar.ZERO) <= 0) {
                throw new IllegalArgumentException("economic rates must be non-negative treasury and positive price");
            }
        }
        public io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules melee(){return io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules.initial();}

    private String canonicalText() {
            return hiveInfectionPulseGain.raw() + "," + decontaminationReduction.raw() + "," + initialSettlementTreasury.raw() + "," + worksJobPrice.raw();
        }
    }

    /** Structure output is world balance, while the capability projection remains pure code. */
    public record FacilityCapacity(int intactHallWorkCapacity,
                                   int intactFarmWorkCapacity, int intactWorkshopWorkCapacity, int intactDepotWorkCapacity,
                                   int intactInfirmaryWorkCapacity, int damagedWorkCapacity) {
        public FacilityCapacity {
            requirePositive(intactHallWorkCapacity, "intact hall work capacity");
            requirePositive(intactFarmWorkCapacity, "intact farm work capacity");
            requirePositive(intactWorkshopWorkCapacity, "intact workshop work capacity");
            requirePositive(intactDepotWorkCapacity, "intact depot work capacity");
            requirePositive(intactInfirmaryWorkCapacity, "intact infirmary work capacity");
            requirePositive(damagedWorkCapacity, "damaged work capacity");
        }
        public io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules melee(){return io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules.initial();}

    private String canonicalText() {
            return intactHallWorkCapacity + "," + intactFarmWorkCapacity
                    + "," + intactWorkshopWorkCapacity + "," + intactDepotWorkCapacity + "," + intactInfirmaryWorkCapacity + "," + damagedWorkCapacity;
        }
    }

    /** Per-role COLD combat output; physical combat remains Minecraft-authoritative while HOT. */
    public record Combat(FixedScalar hiveGuardDamage, FixedScalar hiveWorkerScoutDamage, FixedScalar hiveBomberDamage,
                         FixedScalar residentGuardDamage, FixedScalar residentWorkerDamage) {
        public Combat {
            hiveGuardDamage = positive(hiveGuardDamage, "hive guard damage");
            hiveWorkerScoutDamage = positive(hiveWorkerScoutDamage, "hive worker/scout damage");
            hiveBomberDamage = positive(hiveBomberDamage, "hive bomber damage");
            residentGuardDamage = positive(residentGuardDamage, "resident guard damage");
            residentWorkerDamage = positive(residentWorkerDamage, "resident worker damage");
        }
        public io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules melee(){return io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules.initial();}

    private String canonicalText() {
            return hiveGuardDamage.raw() + "," + hiveWorkerScoutDamage.raw() + "," + hiveBomberDamage.raw() + ","
                    + residentGuardDamage.raw() + "," + residentWorkerDamage.raw();
        }
    }

    /** Exact mobile synaptic command budget; each value is world-balance data. */
    public record HiveCommand(int overseerSubordinateCapacity, int runtSubordinateWeight,
                              int sentinelSubordinateWeight, int visibleMutationSurcharge,
                              long signalMemoryTicks, long instinctReclaimInterval) {
        public HiveCommand {
            requirePositive(overseerSubordinateCapacity, "overseer subordinate capacity");
            requirePositive(runtSubordinateWeight, "runt subordinate weight");
            requirePositive(sentinelSubordinateWeight, "sentinel subordinate weight");
            if (visibleMutationSurcharge < 0) {
                throw new IllegalArgumentException("visible mutation command surcharge must be non-negative");
            }
            requirePositive(signalMemoryTicks, "hive signal memory interval");
            requirePositive(instinctReclaimInterval, "hive instinct reclaim interval");
        }

        public io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules melee(){return io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules.initial();}

    private String canonicalText() {
            return overseerSubordinateCapacity + "," + runtSubordinateWeight + "," + sentinelSubordinateWeight
                    + "," + visibleMutationSurcharge + "," + signalMemoryTicks + "," + instinctReclaimInterval;
        }
    }

    private static void requirePositive(long value, String name) {
        if (value <= 0L) throw new IllegalArgumentException(name + " must be positive");
    }

    private static FixedScalar positive(FixedScalar value, String name) {
        value = Objects.requireNonNull(value, name);
        if (value.compareTo(FixedScalar.ZERO) <= 0) throw new IllegalArgumentException(name + " must be positive");
        return value;
    }
}
