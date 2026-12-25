package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import java.util.*;

/** Rebuildable local geometry only. Regional terrain/profile revisions and the
 * exact declaration establish validity, never stock, reservations or occupancy. */
final class ServicePointGeometryCache {
    record Request(SubjectId facility, SubjectId settlement, SurfaceAnchor station,
                   ServiceAccessBoundary boundary, SurfaceAnchor center,
                   List<SurfaceAnchor> preferred, int population, boolean waiting) {
        Request { preferred = List.copyOf(preferred); }
        Request atStation(SurfaceAnchor selected) {
            return new Request(facility, settlement, selected, boundary, center, preferred, population, waiting);
        }
        ServiceBoundaryProvider.SearchFootprint searchFootprint() {
            return new ServiceBoundaryProvider.SearchFootprint(boundary, center, preferred, population, waiting);
        }
    }
    private record Entry(Request request, Optional<PedestrianGeometryRevision> revision,
                         Optional<PedestrianGeometryRevision> waitingRevision, Set<BlockPosition> noParking, Set<PedestrianGeometryRevision.Region> dependencies, ServiceAccessPoint point) { }
    private final Map<SubjectId, Entry> entries = new LinkedHashMap<>(16, .75f, true);
    ServiceAccessPoint get(SubjectId id, Request request, KnownPedestrianRouteKnowledge knowledge,
            KnownPedestrianRouteKnowledge waitingKnowledge, Set<BlockPosition> noParking) {
        return prepare(id,request,knowledge,waitingKnowledge,noParking)
                .advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()).orElseThrow();
    }
    ServiceBoundaryProvider.GeometryCalculation prepare(SubjectId id, Request request, KnownPedestrianRouteKnowledge knowledge,
            KnownPedestrianRouteKnowledge waitingKnowledge, Set<BlockPosition> noParking) {
        Entry previous;
        synchronized (this) { previous = entries.get(id); }
        // Complete immutable dependency comparison and terrain calculations run
        // outside the directory monitor. Another settlement's cold geometry is
        // not a lock on this owner's completed service point or CPU handler.
        if (previous != null && previous.request().facility().equals(request.facility())
                && previous.request().settlement().equals(request.settlement())
                && previous.request().searchFootprint().equals(request.searchFootprint())
                && previous.noParking() == noParking && compatible(previous.revision(), knowledge, previous.dependencies())
                && compatible(previous.waitingRevision(), waitingKnowledge, previous.dependencies())) {
            var point=previous.request().equals(request)?previous.point():new ServiceAccessPoint(request.facility(),request.settlement(),
                    request.station(),request.boundary(),previous.point().waitingSurfaces(),previous.point().egressSurfaces());
            if (point!=previous.point())
                publish(id, previous, new Entry(request, previous.revision(), previous.waitingRevision(), noParking, previous.dependencies(), point));
            return budget->Optional.of(point);
        }
        var expected=previous;
        return new ServiceBoundaryProvider.GeometryCalculation() {
            private final ServiceClearanceTargets.EgressSearch exits=new ServiceClearanceTargets.EgressSearch(request.boundary(),knowledge);
            private Set<SurfaceAnchor> egress;
            private ServiceWaitingTargets.Search waiting;
            private ServiceAccessPoint completed;
            public Optional<ServiceAccessPoint> advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
                if(completed!=null)return Optional.of(completed);
                if(egress==null) {
                    var result=exits.advance(budget);if(result.isEmpty())return Optional.empty();egress=result.orElseThrow();
                }
                List<SurfaceAnchor> places=List.of();
                if(request.waiting()) {
                    if(waiting==null)waiting=new ServiceWaitingTargets.Search(request.boundary(),waitingKnowledge,request.center(),
                            request.preferred(),egress,request.population(),noParking);
                    var result=waiting.advance(budget);if(result.isEmpty())return Optional.empty();places=result.orElseThrow();
                }
                completed=new ServiceAccessPoint(request.facility(),request.settlement(),request.station(),request.boundary(),places,egress);
                var dependencies=request.searchFootprint().geometryRegions();
                publish(id,expected,new Entry(request,localRevision(knowledge,dependencies),localRevision(waitingKnowledge,dependencies),noParking,dependencies,completed));
                return Optional.of(completed);
            }
        };
    }
    private synchronized void publish(SubjectId id, Entry expected, Entry next) {
        // A late computation can return its own immutable result, but cannot
        // replace a cache entry published since it read the directory.
        if (entries.get(id) != expected) return;
        entries.put(id, next);
        if (entries.size() > 64) entries.remove(entries.keySet().iterator().next());
    }
    /** A completed local result must not pin a historical whole-world view. */
    private static Optional<PedestrianGeometryRevision> localRevision(KnownPedestrianRouteKnowledge knowledge,
            Set<PedestrianGeometryRevision.Region> dependencies) {
        return knowledge.geometry().regionalRevision().map(value->value.restrictedTo(dependencies));
    }
    private static boolean compatible(Optional<PedestrianGeometryRevision> previous, KnownPedestrianRouteKnowledge knowledge,
            Set<PedestrianGeometryRevision.Region> dependencies) {
        var after = knowledge.geometry().regionalRevision();
        return previous.isPresent() && after.isPresent() && after.orElseThrow().matches(previous.orElseThrow(), dependencies);
    }
}
