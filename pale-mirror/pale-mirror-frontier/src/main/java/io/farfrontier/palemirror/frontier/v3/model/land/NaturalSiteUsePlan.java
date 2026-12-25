package io.farfrontier.palemirror.frontier.v3.model.land;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSiteState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;

/** Unclaimed surveyed land. Crop admission still proves each exact soil/body/route and pays development work. */
final class NaturalSiteUsePlan {
    static SiteUseState initial(FrontierBootstrap bootstrap,ResourceSiteState fields,ExtractionSiteState extraction) {
        if(!fields.declarations().isEmpty() || !extraction.deposits().isEmpty())
            throw new IllegalArgumentException("economic land genesis cannot contain authored resource worksites");
        var survey=bootstrap.terrain().surveyedTerrain().orElseThrow();
        int parcelChunks=bootstrap.ruleset().genesis().natural().orElseThrow().landParcelChunks();int side=parcelChunks*16;
        var groups=new TreeSet<Region>(Comparator.comparingInt(Region::x).thenComparingInt(Region::z));
        if(bootstrap.ruleset().fields().cultivation().isPresent())for(var entry:survey.tiles().entrySet()) {
            var tile=entry.getKey();boolean suitable=false;
            for(int x=0;x<16 && !suitable;x++)for(int z=0;z<16;z++) {
                int wx=tile.x()*16+x,wz=tile.z()*16+z;var ground=survey.groundAt(wx,wz);
                if(ground.isEmpty())continue;var support=new BlockPosition(wx,ground.getAsInt(),wz);
                var soil=survey.cellAt(support).flatMap(cell->cell.observedState());
                if(soil.isPresent() && ResourceFieldCycle.Soil.fromBlock(soil.orElseThrow().kind())!=null
                        && bootstrap.ruleset().fields().cultivationCrops().stream().anyMatch(crop->FieldAgronomy.yield(bootstrap,crop,support.offset(0,1,0))>0)) {
                    suitable=true;break;
                }
            }
            if(suitable)groups.add(new Region(Math.floorDiv(tile.x(),parcelChunks),Math.floorDiv(tile.z(),parcelChunks)));
        }
        var knownBy=bootstrap.settlements().stream().map(Settlement::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
        var areas=new LinkedHashMap<SubjectId,SiteUseState.Area>();
        for(var group:groups) {
            var id=new SubjectId("natural:surveyed-cropland-"+group.x()+"-"+group.z());
            var extent=new BlockVolume(new BlockPosition(group.x()*side,survey.data().minY(),group.z()*side),
                    new BlockPosition(group.x()*side+side-1,survey.data().maxY()-1,group.z()*side+side-1));
            areas.put(id,new SiteUseState.Area(id,SiteUseState.Kind.CULTIVATION,extent,knownBy));
        }
        // Survey coverage declares free land, never a tree, timber stock or operating right.
        // Only captured biological sources can later justify forestry admission here.
        if(bootstrap.ruleset().forestry().source()==io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules.Source.NATIVE_TREES) {
            var forestGroups=new TreeSet<Region>(Comparator.comparingInt(Region::x).thenComparingInt(Region::z));
            survey.tiles().keySet().forEach(tile->forestGroups.add(new Region(Math.floorDiv(tile.x(),parcelChunks),Math.floorDiv(tile.z(),parcelChunks))));
            for(var group:forestGroups) {
                var id=new SubjectId("natural:surveyed-forestland-"+group.x()+"-"+group.z());
                var extent=new BlockVolume(new BlockPosition(group.x()*side,survey.data().minY(),group.z()*side),
                        new BlockPosition(group.x()*side+side-1,survey.data().maxY()-1,group.z()*side+side-1));
                int radius=bootstrap.ruleset().genesis().natural().orElseThrow().settlementSurveyRadius();
                var local=bootstrap.settlements().stream().filter(home->{
                    int minX=((home.anchor().x()-radius)>>4)*16,maxX=((home.anchor().x()+radius)>>4)*16+15;
                    int minZ=((home.anchor().z()-radius)>>4)*16,maxZ=((home.anchor().z()+radius)>>4)*16+15;
                    return extent.min().x()<=maxX && extent.max().x()>=minX && extent.min().z()<=maxZ && extent.max().z()>=minZ;
                }).map(Settlement::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
                areas.put(id,new SiteUseState.Area(id,SiteUseState.Kind.FORESTRY,extent,local));
            }
        }
        bootstrap.ruleset().extraction().nativeSources().ifPresent(policy -> {
            var materials = policy.materials().stream().map(value ->
                    new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState(value.before().kind(), value.before().properties()))
                    .collect(java.util.stream.Collectors.toSet());
            var materialIds = new HashSet<Integer>();
            for (int index = 0; index < survey.data().palette().size(); index++)
                if (materials.contains(survey.data().palette().get(index).observedState().orElseThrow())) materialIds.add(index);
            var mineralGroups = new TreeSet<Region>(Comparator.comparingInt(Region::x).thenComparingInt(Region::z));
            survey.tiles().forEach((tile, data) -> {
                for (short cell : data.cells()) if (cell != io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain.UNKNOWN_CELL
                        && materialIds.contains(Short.toUnsignedInt(cell))) {
                    mineralGroups.add(new Region(Math.floorDiv(tile.x(), parcelChunks), Math.floorDiv(tile.z(), parcelChunks))); break;
                }
            });
            for (var group : mineralGroups) {
                var extent = new BlockVolume(new BlockPosition(group.x()*side,survey.data().minY(),group.z()*side),
                        new BlockPosition(group.x()*side+side-1,survey.data().maxY()-1,group.z()*side+side-1));
                var local = bootstrap.settlements().stream().filter(home -> {
                    int x = Math.max(extent.min().x(), Math.min(extent.max().x(), home.anchor().x()));
                    int z = Math.max(extent.min().z(), Math.min(extent.max().z(), home.anchor().z()));
                    return Math.abs((long)x-home.anchor().x()) <= policy.prospectRadius()
                            && Math.abs((long)z-home.anchor().z()) <= policy.prospectRadius();
                }).map(Settlement::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
                if (!local.isEmpty()) {
                    var id = new SubjectId("natural:surveyed-mineralland-" + group.x() + "-" + group.z());
                    areas.put(id,new SiteUseState.Area(id,SiteUseState.Kind.EXTRACTION,extent,local));
                }
            }
        });
        return new SiteUseState(0,areas,Map.of());
    }
    private NaturalSiteUsePlan() { }
}
