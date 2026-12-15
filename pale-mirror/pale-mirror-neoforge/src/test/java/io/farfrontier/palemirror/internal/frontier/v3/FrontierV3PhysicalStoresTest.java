package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.nbt.*;
import net.minecraft.nbt.Tag;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import static org.junit.jupiter.api.Assertions.*;

/** Disk coverage of the real eight adapters, not a mock acknowledgement of an effect. */
class FrontierV3PhysicalStoresTest {
    @BeforeAll static void installVersion() { net.minecraft.SharedConstants.tryDetectVersion(); }
    @TempDir Path directory;
    private static final WorldId WORLD = new WorldId("frontier:shared-storage-test");
    private static final ResourceLocation DIMENSION = ResourceLocation.parse("minecraft:overworld");
    private static final SubjectId SITE = new SubjectId("site:1-wheat-field");
    private record Case(String name, Supplier<FrontierV3CheckpointData> fresh,
                        Function<CompoundTag,FrontierV3CheckpointData> decode,
                        Consumer<FrontierV3CheckpointData> change) { }
    private static CompoundTag empty(int format, String... tables) {
        var root = new CompoundTag(); root.putInt("format",format);
        for (String table : tables) root.put(table,new ListTag());
        return root;
    }
    private static CompoundTag block() { var tag=new CompoundTag(); tag.putString("Name","minecraft:stone"); return tag; }
    @Test void worldRoutingWitnessCannotAcknowledgeAnotherGenesisOrTreatMalformedRowsAsEmpty() {
        var owner = new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(WORLD,
                io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:root"));
        var declaration = new io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration(owner, UUID.randomUUID(), 139, "a".repeat(64));
        var root = empty(1, "namespace"); var row = new CompoundTag();
        row.putByteArray("registration", io.farfrontier.palemirror.frontier.v3.persistence.WorldRegistrationCodec.encode(declaration));
        row.putBoolean("registered", false); root.getList("namespace", Tag.TAG_COMPOUND).add(row);
        var ledger = FrontierV3WorldNamespace.load(root, null);
        var other = new io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration(owner, declaration.incarnation(), 140, "a".repeat(64));
        assertThrows(IllegalArgumentException.class, () -> ledger.registered(other));
        assertEquals(root, ledger.save(new CompoundTag(), null));
        ledger.registered(declaration);
        assertTrue(ledger.save(new CompoundTag(), null).getList("namespace", Tag.TAG_COMPOUND).getCompound(0).getBoolean("registered"));
        var wrongRows = new ListTag(); wrongRows.add(StringTag.valueOf("not-an-address")); root.put("namespace", wrongRows);
        assertThrows(IllegalArgumentException.class, () -> FrontierV3WorldNamespace.load(root, null));
        root.put("namespace", new ListTag()); root.putString("unrecognized", "value");
        assertThrows(IllegalArgumentException.class, () -> FrontierV3WorldNamespace.load(root, null));
    }
    private static ResourceSite field() {
        var slots=new ArrayList<BlockPosition>();
        for (int x=0;x<8;x++) for (int z=0;z<8;z++) slots.add(new BlockPosition(x,64,z));
        return new ResourceSite(SITE,new SubjectId("settlement:1"),new SubjectId("structure:1-farm"),
                ResourceSiteKind.WHEAT_FIELD,FrontierResourceSitePlan.initialGrayboxLayout(slots));
    }
    private static FrontierV3DepotClickWitness click() {
        return new FrontierV3DepotClickWitness(new SubjectId("container:1-depot"),Map.of(ContainerSectionId.STOCK,new SubjectId("custody:container-1-depot")),
                new SubjectId("settlement:1"),1,UUID.fromString("00000000-0000-0000-0000-000000000001"),
                UUID.fromString("00000000-0000-0000-0000-000000000002"),List.of(),Optional.empty());
    }
    private static List<Case> cases() {
        return List.of(
            new Case("fields", () -> { var value=FrontierV3ResourceSiteLedger.fixture();
                value.reserveFieldInitialization(field(),new PhysicalIntentId("intent:site-prepare-1-wheat-field")); return value; },
                tag -> FrontierV3ResourceSiteLedger.load(tag,null), value -> ((FrontierV3ResourceSiteLedger)value).conflict(SITE)),
            new Case("blocks", () -> { var value=FrontierV3GrayboxLedger.inMemory();
                value.applied(new BlockPos(1,64,1),"structure:1-farm",PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE.wireTag(),
                    GrayboxMaterial.values()[0].name(),GrayboxSemanticPart.values()[0].name()); return value; },
                tag -> FrontierV3GrayboxLedger.load(tag,null), value -> ((FrontierV3GrayboxLedger)value).defer(new BlockPos(1,64,1))),
            new Case("worksite-blocks", () -> {
                var ledger = FrontierV3GrayboxLedger.inMemory();
                ledger.worksite(worksite(FrontierV3WorksiteBlockWitness.Phase.PREPARED, Optional.empty())); return ledger;
            }, tag -> FrontierV3GrayboxLedger.load(tag, null), value -> ((FrontierV3GrayboxLedger) value).worksite(
                    worksite(FrontierV3WorksiteBlockWitness.Phase.EFFECT_BLOCK_APPLIED, Optional.of("effect:mine-1")))),
            new Case("clicks", () -> { var value=FrontierV3DepotClickLedger.load(empty(5,"pending","completed"),null); value.prepare(click()); return value; },
                tag -> FrontierV3DepotClickLedger.load(tag,null), value -> ((FrontierV3DepotClickLedger)value).retire(click())),
            new Case("boards", () -> { var value=FrontierV3ObjectBoardLedger.load(empty(1,"claims"),null);
                value.applied("structure:1-farm",17,UUID.randomUUID().toString()); return value; },
                tag -> FrontierV3ObjectBoardLedger.load(tag,null), value -> ((FrontierV3ObjectBoardLedger)value).conflict("structure:1-farm"))
        );
    }
    private static FrontierV3WorksiteBlockWitness worksite(FrontierV3WorksiteBlockWitness.Phase phase, Optional<String> effect) {
        var block = new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block("minecraft:stone", Map.of());
        return new FrontierV3WorksiteBlockWitness(new WorksiteBlock(new WorksiteBlock.Key(
                CellMutationKey.OwnerFamily.EXTRACTIVE_SITE, new SubjectId("extraction:test"), WorksiteBlock.Role.RESOURCE, 1),
                new BlockPosition(2, 64, 1), 1, block), block, phase, effect);
    }
    @Test void externalWorksiteIndexTracksOnlyUnacknowledgedFactsAndRebuildsFromTheJournalImage() {
        var ledger = FrontierV3GrayboxLedger.inMemory();
        var position = new BlockPos(2, 64, 1);
        ledger.worksite(worksite(FrontierV3WorksiteBlockWitness.Phase.SETTLED, Optional.empty()));
        assertTrue(ledger.externalWorksites().isEmpty());
        ledger.worksite(worksite(FrontierV3WorksiteBlockWitness.Phase.EXTERNAL_PENDING, Optional.empty()));
        assertEquals(List.of(position), ledger.externalWorksites());
        ledger.worksite(worksite(FrontierV3WorksiteBlockWitness.Phase.EXTERNAL, Optional.empty()));
        var recovered = FrontierV3GrayboxLedger.load(ledger.save(new CompoundTag(), null), null);
        assertEquals(List.of(position), recovered.externalWorksites());
        recovered.worksite(worksite(FrontierV3WorksiteBlockWitness.Phase.SETTLED, Optional.empty()));
        assertTrue(recovered.externalWorksites().isEmpty());
        assertEquals(List.of(position), ledger.externalWorksites(), "hydration must not mutate the original witness index");
    }
    @TestFactory Collection<DynamicTest> everyAdapterRecoversItsCompleteNativeImage() {
        return cases().stream().map(item -> DynamicTest.dynamicTest(item.name, () -> {
            Path path = directory.resolve(item.name + ".dat"); var ledger = item.fresh.get();
            FrontierV3CheckpointData.writeImage(ledger, null, path);
            item.change.accept(ledger);
            assertTrue(ledger.isDirty(), "changed table must request native autosave");
            FrontierV3CheckpointData.writeImage(ledger, null, path);
            var recovered = item.decode.apply(NbtIo.readCompressed(path, NbtAccounter.create(64L * 1024 * 1024)).getCompound("data"));
            assertEquals(ledger.save(new CompoundTag(), null), recovered.save(new CompoundTag(), null));
            assertFalse(ledger.isDirty());
        })).toList();
    }
    @Test void failingDiskFenceKeepsDirtyStateAndCannotAcknowledgeTheWitness() throws Exception {
        var ledger = FrontierV3DepotClickLedger.load(empty(5,"pending","completed"),null);
        var path = directory.resolve("blocked"); Files.createFile(path); ledger.prepare(click());
        assertThrows(java.io.UncheckedIOException.class, () -> FrontierV3CheckpointData.writeImage(ledger, null, path.resolve("image.dat")));
        assertTrue(ledger.isDirty()); assertEquals(click(), ledger.pending(click().containerId()));
    }
    @Test void immutableQueueDropsHeadsWithoutCopyAndRetainsAbsoluteShardCursor() {
        var original=FrontierV3WitnessQueue.copy(java.util.stream.IntStream.range(0,600).boxed().toList());
        var tail=FrontierV3WitnessQueue.copy(original.subList(257,600));
        assertSame(original.imageIdentity(),tail.imageIdentity()); assertEquals(257,tail.start());
        assertEquals(257,tail.getFirst());
        var recovered=FrontierV3WitnessQueue.restored(tail.retained(),tail.start());
        assertEquals(tail,recovered); assertEquals(tail.start(),recovered.start());
        var empty=FrontierV3WitnessQueue.restored(List.of(),600); assertEquals(600,empty.start()); assertTrue(empty.isEmpty());
    }
}
