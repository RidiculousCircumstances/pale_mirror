package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionDeposit;

/** Read-only preparation/opening evidence; an admitted support is not an opened landing. */
public record ExtractionTerraceView(int depthLimit, int plannedDepth, int openDepth, long preparationBlocks,
                                    java.util.Optional<SurfaceAnchor> lowerLanding) {
    public static ExtractionTerraceView read(FrontierWorldState state, ExtractionDeposit deposit) {
        var layout = deposit.site().layout();
        int root = layout.storagePort().y();
        int limit = state.bootstrap().ruleset().extraction().terraces().map(value -> value.maximumDepth()).orElse(0);
        var geometry = KnownPedestrianRouteKnowledge.forFrontier(state).geometry();
        int planned = layout.accessSurfaces().stream().mapToInt(surface -> Math.max(0, root - surface.y())).max().orElse(0);
        int open = layout.accessSurfaces().stream().filter(surface -> !geometry.blocked(surface))
                .mapToInt(surface -> Math.max(0, root - surface.y())).max().orElse(0);
        var remainingSources = new java.util.HashSet<BlockPosition>();
        for (var cell : layout.cells()) if (!deposit.cells().get(cell.id()).knownBlock().kind().equals("minecraft:air"))
            remainingSources.add(cell.source());
        long pending = layout.accessSurfaces().stream().filter(surface -> surface.y() < root)
                .flatMap(surface -> java.util.stream.Stream.of(surface.support().offset(0, 1, 0), surface.support().offset(0, 2, 0)))
                .distinct().filter(remainingSources::contains).count();
        var landing = layout.accessSurfaces().stream().filter(surface -> surface.y() < root && !geometry.blocked(surface))
                .min(java.util.Comparator.comparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z));
        return new ExtractionTerraceView(limit, planned, open, pending, landing);
    }
}
