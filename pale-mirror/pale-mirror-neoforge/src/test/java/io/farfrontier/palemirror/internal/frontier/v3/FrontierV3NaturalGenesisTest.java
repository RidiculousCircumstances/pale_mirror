package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import java.util.*;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NaturalGenesisTest {
    @Test void sterileGenesisRejectsSavedNativeStructuresBeforePreparingAnyGeometry() {
        assertDoesNotThrow(()->FrontierV3NaturalGenesis.requireSterileGeneration(false));
        var error=assertThrows(IllegalStateException.class,()->FrontierV3NaturalGenesis.requireSterileGeneration(true));
        assertTrue(error.getMessage().contains("saved generate-structures=false"));
    }

    @Test void emptyOptionalAttachmentIsNoReceiptAndPresentForeignProvenanceStillRefuses() {
        var expected=new FrontierV3GeneratedStructures("pale_mirror:natural_structures_v1","owned",140,Map.of());
        assertDoesNotThrow(()->FrontierV3NaturalGenesis.requireReceipt(Optional.empty(),expected));
        assertDoesNotThrow(()->FrontierV3NaturalGenesis.requireReceipt(Optional.of(expected),expected));
        for(var foreign:List.of(new FrontierV3GeneratedStructures("foreign","owned",140,Map.of()),
                new FrontierV3GeneratedStructures(expected.provider(),"other",140,Map.of()),
                new FrontierV3GeneratedStructures(expected.provider(),"owned",141,Map.of())))
            assertThrows(IllegalStateException.class,()->FrontierV3NaturalGenesis.requireReceipt(Optional.of(foreign),expected));
    }
    @Test void overworldInitializationDoesNotMakeTheNewPhysicalDimensionAnOldWorld(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws Exception {
        java.nio.file.Files.writeString(root.resolve("level.dat"),"already initialized overworld");
        var physical=root.resolve("dimensions/pale_mirror/frontier_graybox");
        assertFalse(FrontierV3NaturalGenesis.hasNativeHistory(physical));
        java.nio.file.Files.createDirectories(physical.resolve("region"));
        assertFalse(FrontierV3NaturalGenesis.hasNativeHistory(physical));
        java.nio.file.Files.writeString(physical.resolve("region/r.0.0.mca"),"retained native chunks");
        assertTrue(FrontierV3NaturalGenesis.hasNativeHistory(physical));
    }
    @Test void partialPreparationCannotRelabelOldChunksWithAChangedSource(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws Exception {
        var owned=root.resolve("owned");
        FrontierV3NaturalGenesis.requirePreparationContext(owned,"source-a",false);
        FrontierV3NaturalGenesis.requirePreparationContext(owned,"source-a",true);
        assertThrows(IllegalStateException.class,()->FrontierV3NaturalGenesis.requirePreparationContext(owned,"source-b",true));
        assertEquals("source-a",java.nio.file.Files.readString(owned.resolve("preparation-source.txt")));
        var foreign=root.resolve("foreign");
        assertThrows(IllegalStateException.class,()->FrontierV3NaturalGenesis.requirePreparationContext(foreign,"source-a",true));
        assertFalse(java.nio.file.Files.exists(foreign));
    }

    @Test
    @org.junit.jupiter.api.parallel.ResourceLock(org.junit.jupiter.api.parallel.Resources.SYSTEM_PROPERTIES)
    void importedTerrainPermitsTheIdenticalSitesWithIsolatedMarketDeclarations() {
        String flag = "pale_mirror.independentTerrainImport";
        String previous = System.getProperty(flag);
        try {
            System.setProperty(flag, "true");
            String prefix = "frontier-v3-independent-scaling-r1-";
            for (String profile : List.of("3", "control-2", "isolated-3", "isolated-control-2"))
                assertTrue(FrontierV3IndependentTerrainFixture.importRequested(FrontierRulesets.installed(prefix + profile)));
            var terrainSource = FrontierRulesets.installed(prefix + "10");
            var sourceAreas = preparationAreas(terrainSource);
            for (String profile : List.of("overloaded-five", "overload-control-five", "large-forty", "split-forty")) {
                var variant = FrontierRulesets.installed(prefix + profile);
                assertTrue(FrontierV3IndependentTerrainFixture.importRequested(variant));
                assertTrue(sourceAreas.containsAll(preparationAreas(variant)), profile);
            }
            for (String profile : List.of("dense-five", "linked-five", "stress-thirty"))
                assertThrows(IllegalStateException.class, () -> FrontierV3IndependentTerrainFixture.importRequested(
                        FrontierRulesets.installed(prefix + profile)));
        } finally {
            if (previous == null) System.clearProperty(flag);
            else System.setProperty(flag, previous);
        }
    }

    private static Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region> preparationAreas(FrontierRuleset rules) {
        return new HashSet<>(io.farfrontier.palemirror.frontier.v3.worldgen.NaturalPreparationAreas.compile(rules.worldLayout().bounds(),
                rules.worldLayout().settlements(), rules.genesis().hiveAnchors(), rules.genesis().natural().orElseThrow()));
    }

    @Test void independentTerrainReceiptRequiresExactPreFabricNativeBytes(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws Exception {
        var physical=root.resolve("dimension");
        java.nio.file.Files.createDirectories(physical.resolve("region"));
        var region=physical.resolve("region/r.0.0.mca");
        java.nio.file.Files.writeString(region,"native fixture");
        var receipt=root.resolve("source.txt");
        var digest=FrontierV3IndependentTerrainFixture.treeDigest(physical);
        java.nio.file.Files.writeString(receipt,FrontierV3IndependentTerrainFixture.receipt(140,"a".repeat(64),digest));
        assertDoesNotThrow(()->FrontierV3IndependentTerrainFixture.verifyReceipt(physical,receipt,140));
        assertThrows(IllegalStateException.class,()->FrontierV3IndependentTerrainFixture.verifyReceipt(physical,receipt,141));
        java.nio.file.Files.writeString(region,"different native fixture");
        assertThrows(IllegalStateException.class,()->FrontierV3IndependentTerrainFixture.verifyReceipt(physical,receipt,140));
    }

    @Test void manifestRetainsExactNativePreimagesAndRejectsTornOrChangedIntent() throws Exception {
        var bootstrap=FrontierBootstrapper.create(new WorldId("frontier:genesis-manifest"),139,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
        var before=Map.of(new BlockPosition(-17,63,9),new BlockExtraction.Block("minecraft:oak_log",Map.of("axis","y")),
                new BlockPosition(16,64,-1),new BlockExtraction.Block("minecraft:air",Map.of()));
        var original=new FrontierV3NaturalGenesis.Manifest(bootstrap,before);
        var bytes=FrontierV3NaturalGenesis.encode(original);var restored=FrontierV3NaturalGenesis.decode(bytes);
        assertEquals(bootstrap,restored.bootstrap());assertEquals(before,restored.before());
        assertArrayEquals(bytes,FrontierV3NaturalGenesis.encode(restored));
        // A valid envelope cannot re-admit the retired aggregate manifest format.
        var oldFormat = bytes.clone(); java.nio.ByteBuffer.wrap(oldFormat).putInt(2);
        var digest = java.security.MessageDigest.getInstance("SHA-256").digest(Arrays.copyOf(oldFormat, oldFormat.length - 32));
        System.arraycopy(digest, 0, oldFormat, oldFormat.length - 32, 32);
        var unsupported = assertThrows(IOException.class, () -> FrontierV3NaturalGenesis.decode(oldFormat));
        assertTrue(unsupported.getMessage().contains("unsupported natural genesis format"));
        var corrupt=bytes.clone();corrupt[12]^=1;
        assertThrows(IOException.class,()->FrontierV3NaturalGenesis.decode(corrupt));
        assertThrows(IOException.class,()->FrontierV3NaturalGenesis.decode(Arrays.copyOf(bytes,bytes.length-1)));
        assertThrows(IOException.class,()->FrontierV3NaturalGenesis.decode(Arrays.copyOf(bytes,bytes.length+1)));
    }
}
