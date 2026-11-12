package io.farfrontier.palemirror.frontier.v3.model;

import java.util.*;

/** Shared temporary-buffer geometry. Point providers supply orientation, never meal/job policy. */
final class ServiceWaitingTargets {
    private ServiceWaitingTargets() { }
    static int radius(int population) { return Math.min(16, Math.max(2, (int) Math.ceil(Math.sqrt(population)))); }
    /** Declaration-only broad phase; includes every possible vertical surface, not terrain verdicts. */
    static Set<TerrainColumn> searchColumns(ServiceAccessBoundary boundary, SurfaceAnchor center,
            List<SurfaceAnchor> preferred, int population, boolean waiting) {
        var columns = new HashSet<TerrainColumn>();
        for (var surface : boundary.occupiedSurfaces()) {
            columns.add(new TerrainColumn(surface.x(), surface.z()));
            columns.add(new TerrainColumn(surface.x() + 1, surface.z()));
            columns.add(new TerrainColumn(surface.x() - 1, surface.z()));
            columns.add(new TerrainColumn(surface.x(), surface.z() + 1));
            columns.add(new TerrainColumn(surface.x(), surface.z() - 1));
        }
        if (waiting) {
            preferred.forEach(surface -> columns.add(new TerrainColumn(surface.x(), surface.z())));
            int radius = radius(population);
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++)
                columns.add(new TerrainColumn(center.x() + dx, center.z() + dz));
        }
        return Set.copyOf(columns);
    }
    static List<SurfaceAnchor> select(ServiceAccessBoundary boundary, KnownPedestrianRouteKnowledge knowledge,
            SurfaceAnchor center, List<SurfaceAnchor> preferred, Set<SurfaceAnchor> egress, int population, Set<BlockPosition> noParking) {
        return new Search(boundary,knowledge,center,preferred,egress,population,noParking)
                .advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()).orElseThrow();
    }
    static final class Search {
        private final ServiceAccessBoundary boundary;
        private final KnownPedestrianRouteKnowledge knowledge;
        private final SurfaceAnchor center;
        private final int radius;
        private final Set<SurfaceAnchor> egress;
        private final Set<BlockPosition> noParking;
        private final Iterator<TerrainColumn> columns;
        private final Set<SurfaceAnchor> waiting=new LinkedHashSet<>();
        private Iterator<SurfaceAnchor> surfaces=Collections.emptyIterator(),filter;
        private io.farfrontier.palemirror.frontier.v3.model.geometry.ReachableSurfaceArea.Search reachable;
        private List<SurfaceAnchor> completed;
        Search(ServiceAccessBoundary boundary,KnownPedestrianRouteKnowledge knowledge,SurfaceAnchor center,
                List<SurfaceAnchor> preferred,Set<SurfaceAnchor> egress,int population,Set<BlockPosition> noParking) {
            this.boundary=boundary;this.knowledge=knowledge;this.center=center;this.egress=egress;this.noParking=noParking;
            radius=radius(population);var ordered=new ArrayList<TerrainColumn>();
            preferred.forEach(surface->ordered.add(new TerrainColumn(surface.x(),surface.z())));
            for(int ring=1;ring<=radius;ring++)for(int dx=-ring;dx<=ring;dx++)for(int dz=-ring;dz<=ring;dz++)
                if(Math.max(Math.abs(dx),Math.abs(dz))==ring)ordered.add(new TerrainColumn(center.x()+dx,center.z()+dz));
            columns=ordered.iterator();
        }
        Optional<List<SurfaceAnchor>> advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
            if(completed!=null)return Optional.of(completed);
            if(reachable!=null)return finish(budget);
            while(budget.tryAcquire()) {
                if(filter==null) {
                    if(surfaces.hasNext()) {
                        var surface=surfaces.next();if(boundary.cleared(surface.standingBody()))waiting.add(surface);
                    } else if(columns.hasNext()) {
                        var column=columns.next();surfaces=knowledge.surfacesAt(column.x(),column.z()).iterator();
                    } else filter=waiting.iterator();
                } else if(filter.hasNext()) {
                    var surface=filter.next();
                    if(Math.max(Math.abs(surface.x()-center.x()),Math.abs(surface.z()-center.z()))>radius
                            || Math.abs(surface.y()-center.y())>radius || noParking.contains(surface.support())
                            || egress.contains(surface) || !knowledge.traversable(List.of(surface)))filter.remove();
                } else {
                    if(waiting.isEmpty()){completed=List.of();return Optional.of(completed);}
                    reachable=new io.farfrontier.palemirror.frontier.v3.model.geometry.ReachableSurfaceArea.Search(
                            knowledge.geometry(),List.of(center),center,radius,waiting.size(),2048,waiting::contains);
                    break;
                }
            }
            return reachable==null?Optional.empty():finish(budget);
        }
        private Optional<List<SurfaceAnchor>> finish(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
            return reachable.advance(budget).map(result->{completed=result.selected();return completed;});
        }
    }

}
