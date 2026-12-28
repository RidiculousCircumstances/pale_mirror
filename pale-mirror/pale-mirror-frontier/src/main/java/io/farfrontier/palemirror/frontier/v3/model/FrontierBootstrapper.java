package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.DecisionKey;
import io.farfrontier.palemirror.frontier.v3.kernel.KeyedRandom;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Deterministic generator for the single supported fresh-world Frontier v3 profile. */
public final class FrontierBootstrapper {
    private FrontierBootstrapper() { }

    public static FrontierBootstrap create(WorldId worldId, long seed) {
        return create(worldId, seed, FrontierRulesets.production());
    }

    /** Creates a fresh world from an explicitly selected immutable balance contract. */
    public static FrontierBootstrap create(WorldId worldId, long seed, FrontierRuleset ruleset) {
        return create(worldId, seed, ruleset, TerrainSurfacePlan.uniform(63));
    }

    /** Creates a fresh world from explicitly surveyed immutable support data. */
    public static FrontierBootstrap create(WorldId worldId, long seed, FrontierRuleset ruleset, TerrainSurfacePlan terrain) {
        return create(worldId,seed,ruleset,terrain,java.util.Optional.empty());
    }

    public static FrontierBootstrap restoreLayouts(WorldId worldId,long seed,FrontierRuleset ruleset,TerrainSurfacePlan terrain,
            java.util.Map<SubjectId,SettlementLayoutPlanner.Result> layouts) {
        if(terrain.preparation()!=ruleset.genesis().sitePreparation())throw new IllegalArgumentException("retained terrain lost its site preparation declaration");
        if(layouts.size()!=ruleset.worldLayout().settlements().size())throw new IllegalArgumentException("incomplete retained settlement layout manifest");
        return create(worldId,seed,ruleset,terrain,java.util.Optional.of(java.util.Map.copyOf(layouts)));
    }
    private static FrontierBootstrap create(WorldId worldId,long seed,FrontierRuleset ruleset,TerrainSurfacePlan terrain,
            java.util.Optional<java.util.Map<SubjectId,SettlementLayoutPlanner.Result>> layouts) {
        java.util.Objects.requireNonNull(ruleset, "ruleset");
        java.util.Objects.requireNonNull(terrain, "terrain surface plan");
        terrain.surveyedTerrain().ifPresent(survey->survey.requireWorld(worldId,seed));
        ruleset.genesis().natural().ifPresent(preparation->{
            if(preparation.seed()!=seed || terrain.surveyedTerrain().isEmpty())
                throw new IllegalArgumentException("natural genesis requires its exact seed and owned three-dimensional survey");
        });
        var admittedTerrain=terrain.withPreparation(ruleset.genesis().sitePreparation());
        List<Settlement> settlements = new ArrayList<>(ruleset.worldLayout().settlements().size());
        if(layouts.isEmpty() && villages(ruleset,admittedTerrain)) {
            // Every village prepares its own ground first; the world then opens on that one land.
            var founded=new java.util.HashMap<SubjectId,SettlementLayoutPlanner.Result>();
            for(int index=0;index<ruleset.worldLayout().settlements().size();index++) {
                var village=village(seed,index,ruleset,admittedTerrain);
                admittedTerrain=village.terrain();founded.put(village.plan().layout().settlementId(),village.plan());
            }
            layouts=java.util.Optional.of(java.util.Map.copyOf(founded));
        }
        var retained=layouts;
        for (int index = 0; index < ruleset.worldLayout().settlements().size(); index++) {
            var id=new SubjectId("settlement:"+(index+1));
            settlements.add(settlement(seed,index,ruleset,admittedTerrain,retained.map(values->java.util.Objects.requireNonNull(values.get(id),"missing retained settlement layout"))));
        }
        // Hive execution is deliberately absent from this fork's resident-only slice.
        return new FrontierBootstrap(worldId, seed, ruleset.worldLayout().bounds(), settlements,
                Hive.absent(new SubjectId("hive:frontier")), ruleset, admittedTerrain);
    }

    /** Production content program shared by native site preflight and actual fresh-world admission. */
    public record SettlementProgram(SubjectId settlementId,int residents,List<SettlementLayoutPlanner.Request> requests) {
        public SettlementProgram {
            Objects.requireNonNull(settlementId);requests=List.copyOf(requests);
            if(residents<1 || requests.isEmpty())throw new IllegalArgumentException("incomplete settlement content program");
        }
    }
    public static SettlementProgram settlementProgram(long seed,int index,FrontierRuleset ruleset,
            io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingStyleId style) {
        if(index<0 || index>=ruleset.worldLayout().settlements().size())throw new IllegalArgumentException("absent settlement declaration");
        SubjectId settlementId=new SubjectId("settlement:"+(index+1));
        var declarationHome = IndependentSettlementProfiles.declarationHome(ruleset, settlementId);
        int residents = ruleset.genesis().foundingResidents().orElseGet(() ->
                20 + KeyedRandom.nextInt(new DecisionKey(seed, "bootstrap", settlementId, "resident-count", 0L), 21));
        var content=io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingCatalog.standard();
        var requests=new ArrayList<SettlementLayoutPlanner.Request>();
        for(var kind:StructureKind.values()) {
            if(kind==StructureKind.HOUSING)continue;
            if(kind==StructureKind.SMELTERY && ruleset.production().recipes().stream().noneMatch(recipe->recipe.capability()==ProductionStationSpec.Capability.SMELTING))continue;
            if(kind==StructureKind.FORGE && ruleset.production().recipes().stream().noneMatch(recipe->recipe.capability()==ProductionStationSpec.Capability.FABRICATION))continue;
            if(kind==StructureKind.WOODSHOP && ruleset.production().recipes().stream().noneMatch(recipe->recipe.capability()==ProductionStationSpec.Capability.WOODWORKING))continue;
            if (kind == StructureKind.TEXTILE_WORKSHOP && ruleset.production().recipes().stream().noneMatch(recipe ->
                    recipe.capability() == ProductionStationSpec.Capability.SPINNING || recipe.capability() == ProductionStationSpec.Capability.WEAVING)) continue;
            requests.add(new SettlementLayoutPlanner.Request(new SubjectId("structure:"+(index+1)+"-"+kind.name().toLowerCase(Locale.ROOT)),kind,content.select(style,kind)));
        }
        int capacity=0,house=0;var variants=content.variants(style,StructureKind.HOUSING);
        while(capacity<residents+SettlementLayoutRules.standard().spareBeds()) {
            var selected=house<SettlementLayoutRules.standard().smallHouseCount()
                    ? variants.get(Math.floorMod(Objects.hash(seed,declarationHome,house),variants.size()))
                    : variants.stream().max(java.util.Comparator.comparingInt(v->content.require(v,StructureKind.HOUSING).beds().size())).orElseThrow();
            int beds=content.require(selected,StructureKind.HOUSING).beds().size();
            if(beds==0)throw new IllegalArgumentException("housing template has no declared beds");
            requests.add(new SettlementLayoutPlanner.Request(new SubjectId("structure:"+(index+1)+"-housing-"+(++house)),StructureKind.HOUSING,selected));capacity+=beds;
        }
        return new SettlementProgram(settlementId,residents,requests);
    }

    /** Same layout and resident-ingress admission as fresh bootstrap, without committing a world. */
    public static Settlement settlement(long seed,int index,FrontierRuleset ruleset,TerrainSurfacePlan terrain) {
        var admitted=terrain.withPreparation(ruleset.genesis().sitePreparation());
        if(villages(ruleset,admitted)) {
            var village=village(seed,index,ruleset,admitted);
            return settlement(seed,index,ruleset,village.terrain(),java.util.Optional.of(village.plan()));
        }
        return settlement(seed,index,ruleset,admitted,java.util.Optional.empty());
    }
    private static boolean villages(FrontierRuleset ruleset,TerrainSurfacePlan terrain) {
        return terrain.surveyedTerrain().isPresent() && ruleset.labour().commonWork().filter(io.farfrontier.palemirror.frontier.v3.model.work.WorkRules::village).isPresent();
    }
    private static VillageFounding.Founded village(long seed,int index,FrontierRuleset ruleset,TerrainSurfacePlan terrain) {
        var id=new SubjectId("settlement:"+(index+1));var at=ruleset.worldLayout().settlements().get(index);
        var style=ruleset.worldLayout().settlementStyles().getOrDefault(id,SettlementLayoutRules.standard().styleFor(id));
        var program=settlementProgram(seed,index,ruleset,style);
        return VillageFounding.found(seed,id,style,new TerrainColumn(at.x(),at.z()),terrain,ruleset.worldLayout().bounds(),program.requests(),
                IndependentSettlementProfiles.declarationHome(ruleset,id),
                new FarmsteadPlanner.Rules(ruleset.labour().commonWork().orElseThrow(),program.residents(),ruleset.fields().rainfed(),
                        ruleset.fields().cultivation().filter(io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationRules::openSky).isPresent()));
    }

    private static Settlement settlement(long seed, int index, FrontierRuleset ruleset, TerrainSurfacePlan terrain, java.util.Optional<SettlementLayoutPlanner.Result> retained) {
        SubjectId settlementId = new SubjectId("settlement:" + (index + 1));
        BlockPosition horizontalAnchor = ruleset.worldLayout().settlements().get(index);
        var style=retained.map(value -> value.layout().style())
                .orElseGet(() -> ruleset.worldLayout().settlementStyles().getOrDefault(
                        settlementId, SettlementLayoutRules.standard().styleFor(settlementId)));
        var program = settlementProgram(seed,index,ruleset,style);
        int residents = program.residents();
        var requests = program.requests();
        var anchor=new BlockPosition(horizontalAnchor.x(),terrain.supportYAt(horizontalAnchor.x(),horizontalAnchor.z()),horizontalAnchor.z());
        var planned=retained.orElseGet(()->SettlementLayoutPlanner.plan(seed,settlementId,style,anchor,terrain,ruleset.worldLayout().bounds(),requests,ruleset.genesis().streetExtent(),
                IndependentSettlementProfiles.declarationHome(ruleset,settlementId),
                ruleset.labour().commonWork().map(work->new FarmsteadPlanner.Rules(work,residents,ruleset.fields().rainfed(),
                        ruleset.fields().cultivation().filter(io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationRules::openSky).isPresent()))));
        SettlementLayoutValidation.validate(planned,terrain,ruleset.worldLayout().bounds());
        if(!planned.layout().settlementId().equals(settlementId))throw new IllegalArgumentException("retained layout belongs to another settlement");
        int capacity=planned.buildings().stream().filter(b->b.kind()==StructureKind.HOUSING).mapToInt(b->b.definition().beds().size()).sum();
        if(capacity<residents)throw new IllegalArgumentException("retained layout lacks resident bed capacity");
        var structures=planned.buildings();
        var placements=SettlementResidentIngressPlan.compile(ruleset.worldLayout().bounds(),terrain,settlementId,anchor,structures,
                planned.layout(),Math.max(residents,capacity)).homeSlots().subList(0,residents);
        List<Resident> people = new ArrayList<>(residents);
        for (int ordinal = 0; ordinal < residents; ordinal++) {
            people.add(new Resident(new SubjectId("resident:" + (index + 1) + "-" + (ordinal + 1)), settlementId,
                    ResidentRole.values()[ordinal % ResidentRole.values().length], placements.get(ordinal)));
        }
        return new Settlement(settlementId, ruleset.worldLayout().settlementNames().get(index), anchor, people, structures, planned.layout());
    }
}
