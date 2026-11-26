package io.farfrontier.palemirror.frontier.v3.model.combat;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
/** Pure bounded ranking; shared known geometry/routes supply the candidates. */
public final class EvasionDestinations {
    public static final int MAX_INITIAL_EDGES = 4;
    private static final double MINIMUM_CLEARANCE = 2.0;
    public static List<SurfaceAnchor> rank(SurfaceAnchor origin,Optional<SurfaceAnchor> threat,List<SurfaceAnchor> candidates,List<SurfaceAnchor> protection,EvasionRules rules){
        return candidates.stream().distinct().filter(p->!p.equals(origin))
                .filter(p->threat.isEmpty() || ((double)p.x()-origin.x())*(threat.orElseThrow().x()-(double)origin.x())
                    +((double)p.z()-origin.z())*(threat.orElseThrow().z()-(double)origin.z())<=0)
                .filter(p->threat.isEmpty() || distance(p,threat.orElseThrow())>distance(origin,threat.orElseThrow())+1)
                .sorted(Comparator.comparingDouble((SurfaceAnchor p)->score(origin,threat,p,protection,rules))
                        .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y)).toList();
    }
    private static double score(SurfaceAnchor origin,Optional<SurfaceAnchor> threat,SurfaceAnchor point,List<SurfaceAnchor> protection,EvasionRules rules){
        double separation=threat.map(t->Math.min(rules.safeRadius(),distance(t,point))).orElse(0.0);
        double friendly=protection.stream().mapToDouble(p->distance(p,point)).min().orElse(rules.searchRadius());
        return -4*separation+distance(origin,point)+0.5*friendly;
    }
    public static boolean startsAway(SurfaceAnchor origin, SurfaceAnchor step, SurfaceAnchor threat) {
        double x = (double) step.x() - origin.x(), z = (double) step.z() - origin.z();
        return x * ((double) origin.x() - threat.x()) + z * ((double) origin.z() - threat.z()) >= 0
                && distance(step, threat) > distance(origin, threat);
    }
    public static boolean avoidsAttacker(SurfaceAnchor origin, SurfaceAnchor step, SurfaceAnchor threat) {
        return step.equals(origin) || distance(step, threat) >= Math.min(MINIMUM_CLEARANCE, distance(origin, threat))
                && (step.x() != threat.x() || step.z() != threat.z() || Math.abs(step.y() - threat.y()) > 1);
    }
    public static double distance(SurfaceAnchor a,SurfaceAnchor b){double dx=(double)a.x()-b.x(),dy=(double)a.y()-b.y(),dz=(double)a.z()-b.z();return Math.sqrt(dx*dx+dy*dy+dz*dz);}
    private EvasionDestinations(){}
}
