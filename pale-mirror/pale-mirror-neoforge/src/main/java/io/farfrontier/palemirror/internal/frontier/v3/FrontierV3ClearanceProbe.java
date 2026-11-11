package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Ephemeral native feasibility pass. A time-sliced budget is not evidence of unreachable terrain. */
final class FrontierV3ClearanceProbe {
    static final int PROBES_PER_TURN = 8, MAX_RETAINED_REJECTIONS = 4096;
    static final class Pending extends RuntimeException {
        Pending(String reason) { super(reason, null, false, false); }
    }
    private final ActorActuationId authority;
    private final SurfaceAnchor origin;
    private final Object geometry;
    private final Set<SurfaceAnchor> rejected = new HashSet<>();
    private int probes;
    private long nativeTurn = Long.MIN_VALUE;

    FrontierV3ClearanceProbe(ActorActuationId authority, SurfaceAnchor origin, Object geometry) {
        this.authority = authority; this.origin = origin; this.geometry = geometry;
    }
    boolean matches(ActorActuationId authority, SurfaceAnchor origin, Object geometry) {
        return this.authority.equals(authority) && this.origin.equals(origin) && this.geometry == geometry;
    }
    /** Local service parking may retain negative probes across unrelated immutable publications. */
    boolean matchesLocalGeometry(ActorActuationId authority,SurfaceAnchor origin,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometry,int radius) {
        if(radius<1 || radius>FrontierV3PhysicalPathPolicy.MAX_PATH_NODES+2)throw new IllegalArgumentException("unbounded clearance evidence region");
        if(!this.authority.equals(authority) || !this.origin.equals(origin))return false;
        if(this.geometry==geometry)return true;
        if(!(this.geometry instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry before))return false;
        var prior=before.regionalRevision();var current=geometry.regionalRevision();
        if(prior.isEmpty() || current.isEmpty())return false;
        var regions=new java.util.HashSet<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region>();
        for(int x=Math.floorDiv(origin.x()-radius,16);x<=Math.floorDiv(origin.x()+radius,16);x++)
            for(int z=Math.floorDiv(origin.z()-radius,16);z<=Math.floorDiv(origin.z()+radius,16);z++)
                regions.add(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(x,z));
        return before.bounds().equals(geometry.bounds()) && current.orElseThrow().matches(prior.orElseThrow(),regions);
    }
    java.util.Set<SurfaceAnchor> rejections() {return java.util.Set.copyOf(rejected);}
    /** Reentrant callbacks in one native tick share the same quota. */
    void nextTurn(long tick) {
        if (nativeTurn != tick) { nativeTurn = tick; probes = 0; }
    }
    boolean rejected(SurfaceAnchor station) { return rejected.contains(station); }
    int probes() { return probes; }
    int rejectedCount() { return rejected.size(); }
    /** An actually stalled accepted destination joins the same finite candidate pass. */
    void reject(SurfaceAnchor station) {
        if (rejected.size() == MAX_RETAINED_REJECTIONS) rejected.clear();
        rejected.add(station);
    }
    boolean test(SurfaceAnchor station, BooleanSupplier reachable) {
        if (rejected(station)) return false;
        if (probes == PROBES_PER_TURN) throw new Pending("native-probe-budget;rejected=" + rejected.size());
        if (rejected.size() == MAX_RETAINED_REJECTIONS) {
            rejected.clear();
            throw new Pending("native-search-safety-bound");
        }
        probes++;
        if (reachable.getAsBoolean()) return true;
        reject(station);
        return false;
    }
}
