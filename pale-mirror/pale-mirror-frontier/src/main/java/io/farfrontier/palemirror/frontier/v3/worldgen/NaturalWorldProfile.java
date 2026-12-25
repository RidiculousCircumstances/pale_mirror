package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** First bounded natural-world geography. No producer/buyer roles or resource injections. */
public final class NaturalWorldProfile {
    public static FrontierRuleset create(FrontierRuleset base) {
        return create(base,"frontier-v3-natural-world-r39",InitialSitePreparation.VANILLA_VEGETATION_V1);
    }
    public static FrontierRuleset createSterile(FrontierRuleset base) {
        return create(base,"frontier-v3-natural-world-r40",InitialSitePreparation.VANILLA_VEGETATION_V2);
    }
    public static FrontierRuleset createResourceParity(FrontierRuleset base) {
        return createSelected(base,"seed140-two","frontier-v3-natural-resources-r41");
    }
    public static FrontierRuleset createSelected(FrontierRuleset base,String description,String id) {
        return createSelected(base, NaturalWorldDescription.installed(description), id);
    }
    public static FrontierRuleset createSelected(FrontierRuleset base, NaturalWorldDescription selected, String id) {
        return create(base,id,InitialSitePreparation.VANILLA_VEGETATION_V2,
                Optional.of(NaturalMineralContent.policy(base,selected.genesis().natural().orElseThrow().settlementSurveyRadius())),selected);
    }
    private static FrontierRuleset create(FrontierRuleset base,String id,InitialSitePreparation preparation) {
        return create(base, id, preparation, Optional.empty(),NaturalWorldDescription.installed("seed140-two"));
    }
    private static FrontierRuleset create(FrontierRuleset base,String id,InitialSitePreparation preparation,
            Optional<io.farfrontier.palemirror.frontier.v3.model.extraction.NativeMineralRules> minerals,
            NaturalWorldDescription description) {
        var layout=description.layout();
        var homes=new HashSet<SubjectId>();
        for(int index=0;index<layout.settlements().size();index++)homes.add(new SubjectId("settlement:"+(index+1)));
        var stocks=base.initialSettlementStocks().stream().filter(stock->homes.contains(stock.settlementId())).toList();
        var prior=base.extraction();
        var extraction=new ExtractionRules(prior.enabled(),prior.producerStride(),prior.width(),prior.depth(),
                prior.reserveItems(),prior.minersPerSite(),prior.haulBatch(),prior.reviewTicks(),prior.exteriorClearance(),
                prior.pitDepth(),prior.projectionWritesPerTurn(),prior.source(),prior.developmentBatchCells());
        if (minerals.isPresent()) extraction = extraction.withNativeSources(minerals.orElseThrow());
        var oldForest=base.forestry();
        var harvests=List.of("oak","spruce","birch","acacia","dark_oak","cherry","jungle").stream()
                .map(kind->new TreeHarvestProfile("pale_mirror:"+kind+"_felling_v1","minecraft:"+kind,
                        "minecraft:"+kind+"_log","minecraft:blocks/"+kind+"_log","minecraft:"+kind+"_log")).toList();
        var forest=new ForestryRules(List.of(),oldForest.reserveItems(),oldForest.resumeBelowItems(),
                oldForest.workersPerSettlement(),oldForest.cargoItems(),oldForest.reviewTicks(),new io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement(
                        io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities.CHOP,0,oldForest.tool().wear()),harvests,
                oldForest.starterEquipment(),ForestryRules.Source.NATIVE_TREES);
        var yields=new java.util.EnumMap<ResourceSiteKind,Integer>(ResourceSiteKind.class);
        for(var crop:base.fields().crops())yields.put(crop.kind(),1);
        var fields=new FieldBalance(minerals.isPresent() ? base.fields().crops().stream().map(crop ->
                new FieldBalance.CropPolicy(crop.kind(),crop.ordinarySide(),crop.extractiveSide(),crop.minimumStock(),true)).toList()
                : base.fields().crops(),Optional.empty(),base.fields().cultivation(),
                FieldBalance.AgronomySource.SURVEYED_RAINFED,Optional.of(new RainfedAgronomyRules(200,650,1800,150,600,3,yields)));
        var declared=description.genesis();var survey=declared.natural().orElseThrow();
        var genesis=new WorldGenesisSpec(declared.provider(),declared.worksites(),declared.hiveAnchors(),
                Optional.of(new WorldGenesisSpec.NaturalPreparation(survey.seed(),survey.settlementSurveyRadius(),survey.hiveSurveyRadius(),
                        survey.routeCorridorHalfWidth(),survey.maximumChunks(),survey.depthBelowGround(),survey.landParcelChunks(),
                        preparation,survey.connections())),declared.streetExtent(),declared.foundingResidents());
        var timber=NaturalToolContent.create(NaturalTimberContent.create(base,harvests),base.tools(),harvests);
        var work = minerals.map(policy -> NaturalMineralContent.work(timber.work(), policy)).orElse(timber.work());
        return new FrontierRuleset(id,base.schemaVersion(),base.cadence(),base.spatial(),base.rates(),
                base.facilityCapacity(),base.combat(),base.hiveCommand(),base.residentLife(),base.resourceHarvestColdTravelTicksPerEdge(),
                work,timber.trade(),stocks,base.labour(),base.expedition(),extraction,
                base.execution(),timber.production(),fields,timber.tools(),layout,forest,base.security(),base.ranged(),base.clinical(),genesis);
    }
    private NaturalWorldProfile() { }
}
