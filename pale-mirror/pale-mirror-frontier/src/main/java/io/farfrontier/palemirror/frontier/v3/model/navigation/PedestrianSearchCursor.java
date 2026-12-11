package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** One scheduler-owned calculation lifecycle, independent of its implementation language.
 * It owns no actor, work, movement or resource authority. close must not wait for
 * a running worker: the implementation releases its state after that call ends. */
public interface PedestrianSearchCursor extends AutoCloseable {
    record Progress(String phase, long workSinceReset, int regions, int nodes, int queued,
            int refinement, int itinerarySize, int routeSurfaces, int expansionDirection, int expansionPortal,
            long optimisticWork, int unknownFrontiers, boolean itineraryReusePending,
            long retainedTopologyBytes, int frontierTileX, int frontierTileZ,
            long frontierCost, long frontierHeuristic, int maximumPortalPenalty, long penalizedPortals, int reverseNodes, int reverseQueued,
            int forwardExpanded, int reverseExpanded, boolean reverseFrontier, long forwardLowerBound, long reverseLowerBound,
            int sectors, int sectorAreas, int sectorQueued, long sectorWork) {
        /** A wrapper adds its own work/phase, never substitutes its empty queues
         * for the active child's frontier and knowledge state. */
        Progress wrapped(String outerPhase, long outerWork) {
            return new Progress(outerPhase, outerWork, regions, nodes, queued, refinement, itinerarySize,
                    routeSurfaces, expansionDirection, expansionPortal, optimisticWork, unknownFrontiers,
                    itineraryReusePending, retainedTopologyBytes, frontierTileX, frontierTileZ, frontierCost,
                    frontierHeuristic, maximumPortalPenalty, penalizedPortals, reverseNodes, reverseQueued,
                    forwardExpanded, reverseExpanded, reverseFrontier, forwardLowerBound, reverseLowerBound,
                    sectors, sectorAreas, sectorQueued, sectorWork);
        }
    }
    long workUnits();
    Progress progress();
    /** Passive estimate for a parked, non-running cursor. Shared payload may
     * be charged conservatively more than once; no geometry is prepared here. */
    default long retainedMemoryEstimate() {
        var value = progress();
        return value.retainedTopologyBytes() + 192L * ((long) value.nodes() + value.queued()
                + value.reverseNodes() + value.reverseQueued() + value.sectorAreas() + value.sectorQueued());
    }
    boolean lightweightRetention();
    boolean finished();
    PedestrianRegionDependencies dependencies();
    boolean compatible(PedestrianRouteGeometry geometry);
    boolean rebase(PedestrianRouteGeometry geometry);
    /** Queue a sliced validation, never rebuild geometry on the publication thread. */
    default boolean resumeKnowledge(PedestrianRouteGeometry geometry) { return false; }
    default boolean restartRequired() { return false; }
    Map<String, Object> incompatibility(PedestrianRouteGeometry geometry);
    void prepareReuse(boolean allowHeavy);
    boolean prepareSharedReuse();
    PedestrianRouteResult advance(int budget, BooleanSupplier mayContinue, boolean allowHeavy);
    void preparePublication();
    void publishReuse();
    Optional<PedestrianCalculationMemory.Read> preparedRead();
    CompletableFuture<Void> preparationReadiness();
    Optional<BlockPosition> surveyAhead();
    Map<String, Object> inspectConnectivity();
    @Override default void close() { }
}
