package io.farfrontier.palemirror.frontier.v3.model.security;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
/** Coverage demand, distinct from workforce approval and armed readiness. */
public final class SecurityCoverage {
    public static int required(FrontierWorldState state, SubjectId home) {
        if (!state.bootstrap().ruleset().labour().entries().containsKey(ResidentWorkKind.GUARD)) return 0;
        return required(state.bootstrap().ruleset().security(), state.bootstrap().ruleset().resourceHarvestColdTravelTicksPerEdge(),
                state.bootstrap().ruleset().labour().entries().containsKey(ResidentWorkKind.GUARD),
                new SurfaceAnchor(FrontierWorldStateSupport.settlement(state.bootstrap(), home).anchor()),
                ProtectionObligations.read(state, home).stream().map(ProtectedTarget::observationAnchor).toList());
    }
    /** Coverage selection runs with the allocation, never as its input-proof comparison. */
    public static int required(SecurityRules rules, long ticksPerEdge, boolean enabled, SurfaceAnchor anchor, List<SurfaceAnchor> obligations) {
        if (!enabled) return 0;
        var centres = new ArrayList<SurfaceAnchor>();
        for (var point : obligations)
            if (centres.stream().noneMatch(post -> distance(post, point) <= rules.observationRadius() / 2)) centres.add(point);
        long workload = centres.size() * rules.watchTicks();
        for (var centre : centres) workload += distance(anchor, centre) * ticksPerEdge;
        return centres.isEmpty() ? 0 : (int) Math.max(1, Math.floorDiv(Math.addExact(workload, rules.coverageCycleTicks() - 1), rules.coverageCycleTicks()));
    }
    public static List<ProtectedTarget> posts(FrontierWorldState state,SubjectId home) {
        return posts(state.bootstrap().ruleset().security(), ProtectionObligations.read(state, home));
    }
    public static List<ProtectedTarget> posts(SecurityRules rules, List<ProtectedTarget> obligations) {
        var posts=new ArrayList<ProtectedTarget>();
        for(var target:obligations)
            if(posts.stream().noneMatch(post->distance(post.observationAnchor(),target.observationAnchor())<=rules.observationRadius()/2)) posts.add(target);
        return List.copyOf(posts);
    }
    /** Continue after the actual retained post. Skipped inaccessible targets
     * never make a later visit begin before the place just guarded. */
    public static int nextPostStart(List<ProtectedTarget> targets, Optional<GuardMission.Post> previous, long ordinal, int rosterOffset) {
        if (targets.isEmpty() || ordinal < 0 || rosterOffset < 0) throw new IllegalArgumentException("invalid coverage rotation inputs");
        if (previous.isPresent()) {
            var retained = previous.orElseThrow();
            for (int index = 0; index < targets.size(); index++) {
                var target = targets.get(index);
                if (target.kind() == retained.kind() && target.id().equals(retained.target())) return (index + 1) % targets.size();
            }
        }
        return (int) ((ordinal % targets.size() + rosterOffset) % targets.size());
    }
    /** Same current protected-area contract for selection, retained posts and admission. */
    public static boolean permitsPost(ProtectedTarget target, SurfaceAnchor station) {
        var anchor = target.observationAnchor();
        return Math.abs((long) station.x() - anchor.x()) <= 6
                && Math.abs((long) station.z() - anchor.z()) <= 6
                && Math.abs((long) station.y() - anchor.y()) <= 4;
    }
    public static long distance(SurfaceAnchor a, SurfaceAnchor b) {
        return a.manhattanDistance(b);
    }
    private SecurityCoverage() { }
}
