package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.GrayboxCell;
import io.farfrontier.palemirror.frontier.v3.model.GrayboxMaterial;
import io.farfrontier.palemirror.frontier.v3.model.GrayboxSemanticPart;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTarget;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTargetKind;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/** Loaded-demand selection must not wait for unrelated, unloaded world geometry. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3GrayboxCursorGameTests {
    private FrontierV3GrayboxCursorGameTests() { }

    @GameTest(batch = "pm-frontier-v3-graybox", templateNamespace = "minecraft", template = "bastion/treasure/big_air_full", timeoutTicks = 20)
    public static void worksiteRetirementIndexSurvivesLedgerReloadWithoutScanningStructuralClaims(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FrontierV3GrayboxLedger ledger = FrontierV3GrayboxLedger.get(level);
        // The index invariant needs unrelated structural provenance, not an out-of-template
        // 512-cell world write.  Keep this complete semantic fixture inside its allocated
        // air template so another GameTest cannot inherit its SavedData claims.
        for (int offset = 0; offset < 16; offset++) {
            BlockPos position = helper.absolutePos(new BlockPos(offset, 8, 4));
            ledger.applied(position, "structure:static-" + offset,
                    io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE.wireTag(),
                    GrayboxMaterial.HALL.wireIdentity(), GrayboxSemanticPart.FOUNDATION.name());
        }
        BlockPos first = helper.absolutePos(new BlockPos(0, 8, 8));
        BlockPos second = helper.absolutePos(new BlockPos(1, 8, 8));
        ledger.applied(first, "construction:index-a",
                io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTargetKind.ROUTE_CONSTRUCTION.wireTag(),
                GrayboxMaterial.WORKSITE.wireIdentity(), GrayboxSemanticPart.WORKSITE_STAGING.name());
        ledger.applied(second, "construction:index-b",
                io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTargetKind.ROUTE_CONSTRUCTION.wireTag(),
                GrayboxMaterial.WORKSITE.wireIdentity(), GrayboxSemanticPart.WORKSITE_STAGING.name());
        FrontierV3GrayboxLedger restored = FrontierV3GrayboxLedger.load(ledger.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess()), level.registryAccess());
        helper.assertValueEqual(restored.claimsWithSemanticPart(GrayboxSemanticPart.WORKSITE_STAGING.name()).stream()
                        .filter(value -> value.claim().owner().startsWith("construction:index-"))
                        .map(value -> value.position().asLong()).toList(), List.of(first.asLong(), second.asLong()),
                "only this test's exact retained temporary claims are returned in stable order after restart; concurrent worksite provenance is not this owner's work");
        restored.retire(first, "construction:index-a",
                io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTargetKind.ROUTE_CONSTRUCTION.wireTag(),
                GrayboxMaterial.WORKSITE.wireIdentity(), GrayboxSemanticPart.WORKSITE_STAGING.name());
        helper.assertValueEqual(restored.claimsWithSemanticPart(GrayboxSemanticPart.WORKSITE_STAGING.name()).stream()
                        .filter(value -> value.claim().owner().startsWith("construction:index-"))
                        .count(), 1L,
                "retiring one owned temporary floor immediately removes it from this owner's bounded index");
        helper.succeed();
    }

    private static GrayboxCell cell(int x, int y, int z, String owner) {
        return new GrayboxCell(new BlockPosition(x, y, z), target(PhysicalDeltaSemanticTargetKind.HIVE_ORGAN, owner), GrayboxMaterial.HIVE_STORE, GrayboxSemanticPart.HIVE_TISSUE);
    }

    private static GrayboxCell routeSurface(BlockPos position) {
        return new GrayboxCell(new BlockPosition(position.getX(), position.getY(), position.getZ()),
                target(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, "route:frontier-network"), GrayboxMaterial.ROUTE, GrayboxSemanticPart.ROUTE_SURFACE);
    }

    private static GrayboxCell routeFoundation(BlockPos position) {
        return new GrayboxCell(new BlockPosition(position.getX(), position.getY(), position.getZ()),
                target(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, "route:frontier-network"), GrayboxMaterial.ROUTE_FOUNDATION, GrayboxSemanticPart.ROUTE_FOUNDATION);
    }
    private static PhysicalDeltaSemanticTarget target(PhysicalDeltaSemanticTargetKind kind, String subject) {
        return new PhysicalDeltaSemanticTarget(kind, new SubjectId(subject));
    }
}
