package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Bounded, demand-local shape observation. No chunk loading, block repair or actor movement. */
final class FrontierV3NavigationObservation {
    static final int BATCH_SIZE = 125;
    private static final Map<ServerLevel, Window> WINDOWS = new WeakHashMap<>();
    private static final int MAX_PENDING_CELLS = 8192;
    private static final class Window {
        final Object bootstrap;
        Window(Object bootstrap) { this.bootstrap = bootstrap; }
        int cursor;
        List<io.farfrontier.palemirror.frontier.v3.api.SubjectId> roster = List.of();
        Object declarations;
        final Set<NavigationBlockState> checkedDefinitions = new HashSet<>();
        boolean fenceRejected;
        final Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, Pose> seen = new HashMap<>();
        final Set<BlockPosition> dirty = new LinkedHashSet<>();
        final Set<BlockPosition> committed = new LinkedHashSet<>();
        Iterator<Map.Entry<BlockPosition, NavigationObservation>> recovery = Collections.emptyIterator();
        Set<BlockPosition> demands = Set.of();
        Iterator<BlockPosition> demandCursor = Collections.emptyIterator();
    }
    private record Pose(BodyPosition position, java.lang.ref.WeakReference<Object> loadedChunk) {
        boolean matches(BodyPosition current, Object chunk) { return position.equals(current) && loadedChunk.get() == chunk; }
    }
    private FrontierV3NavigationObservation() { }

    /** Native terrain is evidence only after authored geometry has been projected.
     * Before then, air at a declared floor is an incomplete replica, not a world mutation.
     * Keep the request queued, including any contextual shape dependencies. */
    static Map<BlockPosition, NavigationObservation> captureAvailable(List<BlockPosition> positions,
            java.util.function.Predicate<BlockPosition> available,
            java.util.function.Predicate<BlockPosition> projected,
            java.util.function.Function<BlockPosition, NavigationObservation> capture) {
        var result = new LinkedHashMap<BlockPosition, NavigationObservation>();
        for (var position : positions) if (available.test(position) && projected.test(position)) {
            var observation = capture.apply(position);
            if (observation.dependencies().keySet().stream().allMatch(projected)) result.put(position, observation);
        }
        return result;
    }

    /** A directly written cell can also depend on another cell in the same batch.
     * Preserve the same predecessor dependencies in both roles: dropping them for
     * the direct write made preparation and the actual write alternate fence values. */
    static NavigationObservation writePending(NavigationObservation prior) {
        return NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING,
                prior==null?Map.of():prior.dependencies());
    }

}
