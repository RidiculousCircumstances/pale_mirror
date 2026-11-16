package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;

/** Immutable survey index. One shallow candidate per material/4x4 column group, bounded before live planning. */
public final class NativeMineralProspects {
    public record Prospect(SubjectId area, BlockExtraction.Definition material, BlockPosition source, long cost) { }
    private record Bin(String material, int x, int z) { }
    private static final ImmutableResultView<SubjectId,List<Prospect>> INDEX = new ImmutableResultView<>(64);
    private NativeMineralProspects() { }
    public static List<Prospect> read(FrontierWorldState state, SubjectId home) {
        return read(state.bootstrap(), state.siteUses(), home);
    }
    public static List<Prospect> read(FrontierBootstrap bootstrap, io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState rights, SubjectId home) {
        return INDEX.get(List.of(bootstrap, rights.areas()), home, () -> build(bootstrap, rights, home));
    }
    private static List<Prospect> build(FrontierBootstrap bootstrap, io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState rights, SubjectId home) {
        var policy=bootstrap.ruleset().extraction().nativeSources().orElseThrow();
        var survey=bootstrap.terrain().surveyedTerrain().orElseThrow().data();
        var center=bootstrap.settlements().stream().filter(value->value.id().equals(home)).findFirst().orElseThrow().anchor();
        var marketProducts=bootstrap.ruleset().goodsTrade().supplyPlanning().commodities().keySet();
        var goalMaterials=policy.materials().stream().filter(material->material.coldOutput().stream().anyMatch(output->marketProducts.contains(output.itemKind()))).toList();
        var materials=new HashMap<Short,BlockExtraction.Definition>();
        for(int i=0;i<survey.palette().size();i++) {
            var block=survey.palette().get(i).observedState().orElseThrow();
            for(var material:goalMaterials) if(material.before().equals(new BlockExtraction.Block(block.kind(),block.properties()))) materials.put((short)i,material);
        }
        var bins=new HashMap<Bin,Prospect>();
        var areas=rights.areas().values().stream().filter(area->area.kind()==io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.EXTRACTION
                && area.knownBy().contains(home)).sorted(Comparator.comparing(io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area::id)).toList();
        for(var entry:survey.tiles().entrySet()) {
            int tx=entry.getKey().x()*16,tz=entry.getKey().z()*16;
            if(tx>center.x()+policy.prospectRadius() || tx+15<center.x()-policy.prospectRadius()
                    || tz>center.z()+policy.prospectRadius() || tz+15<center.z()-policy.prospectRadius()) continue;
            var tileAreas=areas.stream().filter(area->area.extent().min().x()<=tx+15 && area.extent().max().x()>=tx
                    && area.extent().min().z()<=tz+15 && area.extent().max().z()>=tz).toList();
            if(tileAreas.isEmpty())continue;
            var tile=entry.getValue();var starts=tile.starts();var ends=tile.ends();var cells=tile.cells();var ground=tile.ground();
            for(int c=0;c<256;c++) {
                int x=tx+c/16,z=tz+c%16;
                if(ground[c]==SurveyedTerrain.NO_GROUND || Math.abs((long)x-center.x())>policy.prospectRadius()
                        || Math.abs((long)z-center.z())>policy.prospectRadius())continue;
                for(int run=starts[c];run<starts[c+1];run++) {
                    var material=materials.get(cells[run]);if(material==null)continue;
                    int y=ends[run]-1,depth=ground[c]-y;
                    if(depth<0 || depth>policy.maximumInitialDepth())continue;
                    var source=new BlockPosition(x,y,z);
                    var area=tileAreas.stream().filter(value->value.extent().contains(source)).findFirst();if(area.isEmpty())continue;
                    long cost=depth*16L+Math.abs((long)x-center.x())+Math.abs((long)z-center.z());
                    var candidate=new Prospect(area.orElseThrow().id(),material,source,cost);
                    var bin=new Bin(material.id(),Math.floorDiv(x,4),Math.floorDiv(z,4));var old=bins.get(bin);
                    if(old==null || ORDER.compare(candidate,old)<0)bins.put(bin,candidate);
                }
            }
        }
        // Retain geographic alternatives before extra candidates in the same parcel. Live buildings,
        // fields and depletion are checked at admission; they cannot force a global survey re-index.
        record AreaMaterial(SubjectId area,String material) { }
        record Ranked(int rank,Prospect prospect) { }
        var byArea=new HashMap<AreaMaterial,List<Prospect>>();
        for(var value:bins.values())byArea.computeIfAbsent(new AreaMaterial(value.area(),value.material().id()),ignored->new ArrayList<>()).add(value);
        var ranked=new ArrayList<Ranked>();
        for(var group:byArea.values()) { group.sort(ORDER);for(int i=0;i<group.size();i++)ranked.add(new Ranked(i,group.get(i))); }
        var counts=new HashMap<String,Integer>();
        var retained=ranked.stream().sorted(Comparator.comparingInt(Ranked::rank).thenComparing(Ranked::prospect,ORDER)).map(Ranked::prospect)
                .filter(value->counts.merge(value.material().id(),1,Integer::sum)<=policy.maximumProspectsPerMaterial()).toList();
        return retained.stream().sorted(ORDER).toList();
    }
    private static final Comparator<Prospect> ORDER=Comparator.comparingLong(Prospect::cost).thenComparing(value->value.material().id())
            .thenComparingInt(value->value.source().x()).thenComparingInt(value->value.source().z()).thenComparingInt(value->value.source().y());
}
