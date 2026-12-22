package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import java.util.Set;

/** Disposable negative navigation advice. Activities own the target key and
 * retry boundary; this shared value owns neither resources nor work policy. */
record FrontierV3RejectedApproach(FrontierWorldState geometry, Set<PedestrianGeometryRevision.Region> regions, long until) {
    record Contact(SubjectId actor, SurfaceAnchor origin, SurfaceAnchor station) { }
    FrontierV3RejectedApproach { regions = Set.copyOf(regions); }
    boolean expired(FrontierWorldState current, long tick) {
        return tick >= until || !KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, current, regions);
    }
}
