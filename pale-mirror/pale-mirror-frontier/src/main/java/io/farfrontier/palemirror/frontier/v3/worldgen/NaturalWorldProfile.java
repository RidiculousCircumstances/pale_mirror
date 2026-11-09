package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionRules;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingStyleId;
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
        return create(base, "frontier-v3-natural-resources-r41", InitialSitePreparation.VANILLA_VEGETATION_V2,
                Optional.of(NaturalMineralContent.policy(base, 192)));
    }
    private static FrontierRuleset create(FrontierRuleset base,String id,InitialSitePreparation preparation) {
        return create(base, id, preparation, Optional.empty());
    }
    private static FrontierRuleset create(FrontierRuleset base,String id,InitialSitePreparation preparation,
            Optional<io.farfrontier.palemirror.frontier.v3.model.extraction.NativeMineralRules> minerals) {
        var layout=new FrontierWorldLayout(new WorldBounds(-2048,-2048,8192,8192),
                List.of(new BlockPosition(3584,0,2368),new BlockPosition(3520,0,2816)),
                List.of("Northwatch","Stonefield"),FrontierWorldLayout.Roads.LOCAL_ACCESS,Optional.of(Set.of()),
                FrontierWorldLayout.Terrain.FLAT,FrontierWorldLayout.ProductionSites.ADJACENT,
                Map.of(new SubjectId("settlement:1"),new BuildingStyleId("pale_mirror:medieval_spruce_furnished"),
                       new SubjectId("settlement:2"),new BuildingStyleId("pale_mirror:medieval_spruce_furnished")));
        var homes=Set.of(new SubjectId("settlement:1"),new SubjectId("settlement:2"));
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
                oldForest.workersPerSettlement(),oldForest.cargoItems(),oldForest.reviewTicks(),oldForest.tool(),harvests,
                oldForest.starterEquipment(),ForestryRules.Source.NATIVE_TREES);
        var yields=new java.util.EnumMap<ResourceSiteKind,Integer>(ResourceSiteKind.class);
        for(var crop:base.fields().crops())yields.put(crop.kind(),1);
        var fields=new FieldBalance(minerals.isPresent() ? base.fields().crops().stream().map(crop ->
                new FieldBalance.CropPolicy(crop.kind(),crop.ordinarySide(),crop.extractiveSide(),crop.minimumStock(),true)).toList()
                : base.fields().crops(),Optional.empty(),base.fields().cultivation(),
                FieldBalance.AgronomySource.SURVEYED_RAINFED,Optional.of(new RainfedAgronomyRules(200,650,1800,150,600,3,yields)));
        var genesis=new WorldGenesisSpec(WorldGenesisSpec.Provider.NATURAL_NOISE,WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,
                List.of(new BlockPosition(512,0,512),new BlockPosition(1536,0,512)),
                Optional.of(new WorldGenesisSpec.NaturalPreparation(140,192,48,32,2304,8,4,preparation)),112);
        var timber=NaturalTimberContent.create(base,harvests);
        var work = minerals.map(policy -> NaturalMineralContent.work(timber.work(), policy)).orElse(timber.work());
        return new FrontierRuleset(id,base.schemaVersion(),base.cadence(),base.spatial(),base.rates(),
                base.facilityCapacity(),base.combat(),base.hiveCommand(),base.residentLife(),base.resourceHarvestColdTravelTicksPerEdge(),
                work,timber.trade(),stocks,base.labour(),base.expedition(),extraction,
                base.execution(),timber.production(),fields,base.tools(),layout,forest,base.security(),base.ranged(),base.clinical(),genesis);
    }
    private NaturalWorldProfile() { }
}
