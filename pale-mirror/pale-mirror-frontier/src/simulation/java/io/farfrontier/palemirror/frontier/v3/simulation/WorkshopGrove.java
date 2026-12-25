package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** A finite trunk image from the authored terrain. Occupancy, land consent
 * and complete generation provenance precede economic consideration. */
final class WorkshopGrove {
    private WorkshopGrove() { }

    static final BlockExtraction.Block TRUNK = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y"));
    static final int HEIGHT = 5;

    static BlockPosition origin(BlockPosition home) { return home.offset(16, 1, 5); }

    static ForestryOwnerState capture(WorkshopMap map) {
        var region = new SubjectId("parcel:offline-oak");
        var forest = ForestryOwnerState.fresh(map.owner(CanonicalOwnerId.Kind.FORESTRY, map.home));
        var root = origin(map.floor.support());
        var cells = new LinkedHashMap<BlockPosition, BlockExtraction.Block>();
        var knowledge = map.world.terrain().surveyedTerrain().orElseThrow();
        for (int log = 0; log < HEIGHT; log++) {
            var at = root.offset(0, log, 0);
            var fact = knowledge.cellAt(at).flatMap(cell -> cell.observedState()).orElseThrow();
            if (!fact.kind().equals(TRUNK.kind()) || !fact.properties().equals(TRUNK.properties()))
                throw new IllegalArgumentException("declared trunk lost its terrain preimage");
            cells.put(at, new BlockExtraction.Block(fact.kind(), fact.properties()));
        }
        var tree = new TreeDescriptor(new TreeId(UUID.nameUUIDFromBytes(map.world.canonicalSha256()
                .getBytes(java.nio.charset.StandardCharsets.US_ASCII))), 1L, "offline:authored-trunk", "minecraft:oak",
                root, TreeBlocks.capture(root, cells));
        var area = new SiteUseState.Area(region, SiteUseState.Kind.FORESTRY,
                new BlockVolume(root.offset(-1, -1, -1), root.offset(1, HEIGHT, 1)), Set.of(map.home));
        var land = new LandUseOwnerState(map.owner(CanonicalOwnerId.Kind.LAND_USE, new SubjectId("land:offline")),
                new SiteUseState(0, Map.of(region, area), Map.of()));
        var pending = new ForestryOwnerState.Pending(tree, new SiteUseState.Operation(area.kind(), region), area);
        var proposed = new ForestryOwnerState.Offered(forest.revision(), pending, 0).apply(forest);
        var admitted = pending.request(map.home).apply(land);
        var title = admitted.rights().operations().get(pending.operation()).stream()
                .filter(claim -> claim.area().equals(region)).findFirst();
        var owned = new ForestryOwnerState.LandAnswered(pending, title, 0).apply(proposed);
        var input = owned.sources().get(tree.id());
        var logView = new TreeMap<Integer, BlockExtraction.Block>();
        for (int i = 0; i < tree.logs().size(); i++) logView.put(i, cells.get(tree.logs().position(root, i)));
        return new ForestryOwnerState.SourceCaptured(input, logView, Set.of()).apply(owned);
    }
}
