package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Source/land/recovery counterexamples. No fabricated native or production
 * result is presented as evidence that a resident actually harvested wood. */
class ForestryOwnerSourceTest {
    private static final WorldId WORLD = new WorldId("test:owned-forest");
    private static final SubjectId HOME = new SubjectId("settlement:forest"), OTHER = new SubjectId("settlement:other"), AREA = new SubjectId("area:forest");
    private static final BlockExtraction.Block LOG = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y"));
    private static final TreeDescriptor TREE = tree(1);
    private static TreeDescriptor tree(long generation) {
        var origin = new BlockPosition(-1, 64, 0);
        return new TreeDescriptor(new TreeId(UUID.fromString("707aa01a-8889-4e4e-a832-5b8979fbd76d")), generation, "minecraft:oak", "minecraft:oak", origin,
                TreeBlocks.capture(origin, Map.of(origin, LOG, origin.offset(0, 1, 0), LOG, origin.offset(1, 2, 0), LOG)));
    }
    private static LandUseOwnerState land() {
        var area = new SiteUseState.Area(AREA, SiteUseState.Kind.FORESTRY, new BlockVolume(new BlockPosition(-16, 64, 0), new BlockPosition(15, 96, 15)), Set.of(HOME, OTHER));
        return new LandUseOwnerState(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")), new SiteUseState(0, Map.of(AREA, area), Map.of()));
    }
    private static ForestryOwnerState.Pending proposal(LandUseOwnerState land) {
        return new ForestryOwnerState.Pending(TREE, new SiteUseState.Operation(SiteUseState.Kind.FORESTRY, AREA), land.rights().areas().get(AREA));
    }
    private static ForestryOwnerState persisted(ForestryOwnerState state, ForestryOwnerState.Change event) {
        var decoded = ForestryOwnerCodec.event(ForestryOwnerCodec.event(event)); assertEquals(event, decoded);
        var next = decoded.apply(state); var recovered = ForestryOwnerCodec.snapshot(ForestryOwnerCodec.snapshot(next)); assertEquals(next, recovered); return recovered;
    }
    private static ForestryOwnerState admitted() {
        var land = land(); var proposed = proposal(land); var state = ForestryOwnerState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.FORESTRY, HOME));
        state = persisted(state, new ForestryOwnerState.Offered(0, proposed, 20)); land = proposed.request(HOME).apply(land);
        return persisted(state, new ForestryOwnerState.LandAnswered(proposed, Optional.of(land.rights().grants().get(AREA)), 20));
    }
    @Test void competingLandRepliesAndADifferentGenerationCannotRecreateAnAdmittedSource() {
        var land = land(); var proposed = proposal(land); var accepted = admitted();
        var loser = ForestryOwnerState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.FORESTRY, OTHER));
        loser = persisted(loser, new ForestryOwnerState.Offered(0, proposed, 20));
        var occupied = proposed.request(HOME).apply(land);
        assertThrows(IllegalArgumentException.class, () -> proposed.request(OTHER).apply(occupied));
        var contender = loser;
        assertThrows(IllegalArgumentException.class, () -> new ForestryOwnerState.LandAnswered(proposed, Optional.of(occupied.rights().grants().get(AREA)), 20).apply(contender));
        loser = persisted(loser, new ForestryOwnerState.LandAnswered(proposed, Optional.empty(), 20)); assertTrue(loser.sources().isEmpty());
        var freshLooking = new ForestryOwnerState.Pending(tree(2), proposed.operation(), proposed.area());
        assertThrows(IllegalArgumentException.class, () -> new ForestryOwnerState.Offered(accepted.revision(), freshLooking, 30).apply(accepted));
        var narrow = new SiteUseState.Area(AREA, SiteUseState.Kind.FORESTRY, new BlockVolume(new BlockPosition(-16, 64, 0), new BlockPosition(-1, 96, 15)), Set.of(HOME));
        assertThrows(IllegalArgumentException.class, () -> new ForestryOwnerState.Pending(TREE, proposed.operation(), narrow), "a border tree cannot spend a neighbouring parcel");
    }
    @Test void catalogueRetainsImmutableDeclarationsAcrossPhysicalProgressButObservesRevocationAndRecovery() {
        var state = admitted();
        var source = state.sources().get(TREE.id());
        var reader = new ProductionSourceCatalog.Reader();
        var before = reader.read(Optional.empty(), Optional.of(state), Optional.empty(), List.of());
        assertEquals(ProductionSourceCatalog.read(Optional.empty(), Optional.of(state), Optional.empty(), List.of()), before);
        assertSame(before.timber(), reader.read(Optional.empty(), Optional.of(state), Optional.empty(), List.of()).timber());
        var captured = persisted(state, new ForestryOwnerState.SourceCaptured(source, Map.of(0, LOG, 1, LOG, 2, LOG), Set.of(1)));
        var after = reader.read(Optional.empty(), Optional.of(captured), Optional.empty(), List.of());
        assertEquals(ProductionSourceCatalog.read(Optional.empty(), Optional.of(captured), Optional.empty(), List.of()), after);
        assertSame(before.timber(), after.timber(), "physical progress changes the live source, not its retained declaration");
        assertEquals(1, reader.builds());
        var removed = ForestryOwnerState.fresh(state.owner());
        var absent = reader.read(Optional.empty(), Optional.of(removed), Optional.empty(), List.of());
        assertTrue(absent.timber().isEmpty());
        assertFalse(before.retainedBy(absent, new ProductionSourceCatalog.SourceUse(Set.of(), true, false, Set.of())));
        var recovered = reader.read(Optional.empty(), Optional.of(ForestryOwnerCodec.snapshot(ForestryOwnerCodec.snapshot(captured))), Optional.empty(), List.of());
        assertEquals(after, recovered);
        assertEquals(3, reader.builds());
    }
    @Test void foreignFabricPartialImagesAndLoadConflictsCannotRestoreLogsOrReplayAnOldCapture() {
        var state = admitted(); var initial = state.sources().get(TREE.id()); var observed = Map.of(0, LOG, 1, LOG, 2, LOG);
        var firstHot = new ForestrySurface(initial.tree().reference(), 1, Map.of(), Set.of(), false); var nativeCut = initial.tree().extract(0, "forestry:first-hot/log-0");
        assertThrows(IllegalArgumentException.class, () -> firstHot.cut(nativeCut, 0, false), "COLD still requires its saved predecessor");
        assertEquals(Map.of(0, ForestrySurface.AIR), firstHot.cut(nativeCut, 0, true).saved(), "a completed first HOT effect supplies its own postimage");
        state = persisted(state, new ForestryOwnerState.SourceCaptured(initial, observed, Set.of(1)));
        var captured = state.sources().get(TREE.id()); assertEquals(2, captured.tree().remaining()); assertFalse(captured.tree().extracted(1));
        assertTrue(captured.surface().orElseThrow().permitsCold(captured.tree()));
        var current = state;
        assertThrows(IllegalArgumentException.class, () -> new ForestryOwnerState.SourceCaptured(captured, Map.of(0, LOG, 2, LOG), Set.of()).apply(current), "unknown is not a proven loss");
        assertThrows(IllegalArgumentException.class, () -> new ForestryOwnerState.SourceCaptured(initial, observed, Set.of()).apply(current), "an old native image cannot revive a withdrawn log");
        // Isolated fixture for an already accepted cut: this test owns only its
        // ensuing source projection, not a claim about the missing worker path.
        var cut = captured.tree().extract(2, "forestry:fixture/log-2"); var pending = captured.changed(cut, captured.surface().orElseThrow().cut(cut, 2, false));
        state = new ForestryOwnerState(state.owner(), state.revision() + 1, Map.of(TREE.id(), pending), Optional.empty(), 20, state.workSequence(), state.jobs());
        state = persisted(state, new ForestryOwnerState.SourceLoading(pending, new ForestRegion(-1, 0)));
        var frozen = state.sources().get(TREE.id()); assertFalse(frozen.surface().orElseThrow().permitsCold(frozen.tree()));
        state = persisted(state, new ForestryOwnerState.SourcePresented(frozen, new ForestRegion(-1, 0), Map.of(), Set.of(0)));
        var first = state.sources().get(TREE.id()); assertFalse(first.tree().present(0)); assertFalse(first.tree().extracted(0));
        state = persisted(state, new ForestryOwnerState.SourceLoading(first, new ForestRegion(0, 0)));
        var next = state.sources().get(TREE.id());
        state = persisted(state, new ForestryOwnerState.SourcePresented(next, new ForestRegion(0, 0), Map.of(2, ForestrySurface.AIR), Set.of()));
        var presented = state.sources().get(TREE.id()); assertEquals(Optional.of("forestry:fixture/log-2"), presented.tree().extractionOperation(2));
        assertEquals(0, presented.tree().remaining());
        state = persisted(state, new ForestryOwnerState.SourceCaptured(presented, Map.of(0, LOG, 1, LOG, 2, LOG), Set.of()));
        var lost = state.sources().get(TREE.id()); assertEquals(0, lost.tree().remaining()); assertFalse(lost.tree().extracted(2), "a later foreign edit revokes projection, never regenerates the source");
        assertTrue(lost.surface().orElseThrow().saved().isEmpty());
        var bytes = ForestryOwnerCodec.snapshot(state); bytes[0] = 0; assertThrows(java.io.UncheckedIOException.class, () -> ForestryOwnerCodec.snapshot(bytes));
    }
}
