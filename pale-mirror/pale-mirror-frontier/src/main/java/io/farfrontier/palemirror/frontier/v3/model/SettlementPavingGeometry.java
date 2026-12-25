package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Prospective initial fabric/ground facts. Shared pedestrian geometry owns every physical edge. */
final class SettlementPavingGeometry {
    private record Fabric(BuildingVolume parcel,Map<BlockPosition,GrayboxCell> blocks,
                          Map<BlockPosition,GrayboxCell> preparation,Set<BlockPosition> foundation) { }
    private static final ImmutableResultView<SettlementStructure,Fabric> FABRIC=new ImmutableResultView<>(128);
    private final Map<TerrainColumn,SurfaceAnchor> nodes=new LinkedHashMap<>();
    private final PedestrianRouteGeometry geometry;
    SettlementPavingGeometry(TerrainSurfacePlan terrain,WorldBounds bounds,List<SettlementStructure> buildings,Set<BlockPosition> paving) {
        this(SettlementLayoutTerrain.observed(terrain),bounds,buildings,paving);
    }
    SettlementPavingGeometry(SettlementLayoutTerrain terrain,WorldBounds bounds,List<SettlementStructure> buildings,Set<BlockPosition> paving) {
        if(paving.isEmpty() || paving.size()>32768)throw new IllegalArgumentException("invalid bounded paving proposal");
        var planned=Set.copyOf(paving);
        var entrances=buildings.stream().flatMap(building->BuildingSpatialPlan.of(building).publicEntrances().stream())
                .flatMap(port->port.ingressSurfaces().stream()).map(SurfaceAnchor::support).collect(java.util.stream.Collectors.toSet());
        for(var p:planned) {
            var natural=terrain.knownSupportYAt(p.x(),p.z());
            if(!bounds.contains(p) || !entrances.contains(p) && (natural.isEmpty() || natural.getAsInt()!=p.y()))
                throw new IllegalArgumentException("paving must replace a surveyed ground surface: "+p);
            if(nodes.putIfAbsent(new TerrainColumn(p.x(),p.z()),new SurfaceAnchor(p))!=null)
                throw new IllegalArgumentException("street has competing surface heights");
        }
        var fabric=buildings.stream().map(building->FABRIC.get(List.of(terrain.cacheIdentity()),building,()->new Fabric(
                building.placement().volume(building.definition().parcel()),BuildingSpatialPlan.of(building).blocks(),
                terrain.site(building).preparation(),terrain.foundation(building)))).toList();
        var ground=terrain.survey();
        var clearance=terrain.clearance(planned,buildings);
        NavigationCollisionView collisions=p->{
            for(var owner:fabric) {
                if(p.x()<owner.parcel().min().x() || p.x()>=owner.parcel().max().x()
                        || p.z()<owner.parcel().min().z() || p.z()>=owner.parcel().max().z())continue;
                var cell=owner.blocks().get(p);
                if(cell==null)cell=owner.preparation().get(p);
                if(cell!=null && !(planned.contains(p) && cell.material().emptySpace()))return material(cell.material());
                if(owner.foundation().contains(p))return material(SettlementStructureFootprint.foundationMaterial());
            }
            if(clearance.contains(p))return Optional.of(NavigationCell.AIR);
            if(planned.contains(p))return ground.cellAt(p).filter(NavigationCell::dry).map(ignored->NavigationCell.SOLID);
            return ground.cellAt(p);
        };
        PedestrianRouteGeometry source=new PedestrianRouteGeometry() {
            public WorldBounds bounds(){return bounds;}
            public SurfaceAnchor supportAt(int x,int z){return nodes.get(new TerrainColumn(x,z));}
            public boolean blocked(SurfaceAnchor surface){return !surface.equals(supportAt(surface.x(),surface.z()));}
            public Optional<NavigationCollisionView> collisions(){return Optional.of(collisions);}
            public boolean blockKnown(BlockPosition p){return collisions.cell(p).isPresent();}
        };
        geometry=new ProfiledPedestrianGeometry(source,UnitNavigationProfile.VILLAGER,NavigationObstacleView.indexed(Set.of()));
    }
    private static Optional<NavigationCell> material(StructureMaterial material) {
        if(!(material instanceof StructureMaterial.Authored authored))throw new IllegalArgumentException("initial authored paving encountered a foreign material provider");
        return BuildingCollisionCatalog.standard(authored.block()).flatMap(NavigationObservation::cell);
    }
    /** Bidirectional public access, including body clearance and swept steps. Missing facts close an edge. */
    Set<BlockPosition> component(BlockPosition origin) {
        var start=new SurfaceAnchor(origin);
        if(geometry.blocked(start))return Set.of();
        var reached=new LinkedHashSet<BlockPosition>();var queue=new ArrayDeque<SurfaceAnchor>();queue.add(start);reached.add(origin);
        while(!queue.isEmpty()) {
            var p=queue.remove();
            for(var facing:FacilityFacing.values()) {
                var next=nodes.get(new TerrainColumn(p.x()+facing.x(),p.z()+facing.z()));
                if(next!=null && !reached.contains(next.support()) && geometry.canTraverse(p,next) && geometry.canTraverse(next,p)) {
                    reached.add(next.support());queue.add(next);
                }
            }
        }
        return Collections.unmodifiableSet(reached);
    }
    /** Only new frontage is explored: it must join the already proven connected public component. */
    boolean joins(Set<BlockPosition> frontage,Set<BlockPosition> publicComponent) {
        var pending=new LinkedHashSet<>(frontage);var queue=new ArrayDeque<SurfaceAnchor>();
        for(var p:frontage)if(publicComponent.contains(p) && !geometry.blocked(new SurfaceAnchor(p))){pending.remove(p);queue.add(new SurfaceAnchor(p));}
        while(!queue.isEmpty()) {
            var p=queue.remove();
            for(var facing:FacilityFacing.values()) {
                var next=nodes.get(new TerrainColumn(p.x()+facing.x(),p.z()+facing.z()));
                if(next!=null && pending.contains(next.support()) && geometry.canTraverse(p,next) && geometry.canTraverse(next,p)) {
                    pending.remove(next.support());queue.add(next);
                }
            }
        }
        return pending.isEmpty();
    }
}
