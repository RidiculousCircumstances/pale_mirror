package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.agriculture.GroundCover;
import io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import java.util.Objects;

/** A land proposal carries actual soil and clearance predecessors; it is not a completed till operation. */
public record FieldDevelopmentCell(SurfaceAnchor support, KnownBlockGeometry.Sample<NavigationBlockState> soil,
                                   KnownBlockGeometry.Sample<NavigationBlockState> cropSpace) {
    public FieldDevelopmentCell {
        Objects.requireNonNull(support); Objects.requireNonNull(soil); Objects.requireNonNull(cropSpace);
        if (soil.permission() != KnownBlockGeometry.Sample.Permission.PUBLIC
                || cropSpace.permission() != KnownBlockGeometry.Sample.Permission.PUBLIC
                || !open(cropSpace.block(), true))
            throw new IllegalArgumentException("cultivation cannot overwrite protected or occupied land");
        soilKind(soil.block());
    }
    public ResourceFieldCycle.Soil condition() { return soilKind(soil.block()); }
    public BlockPosition crop() { return support.support().offset(0, 1, 0); }
    public static boolean suitable(KnownBlockGeometry.Sample<NavigationBlockState> soil,
                                   KnownBlockGeometry.Sample<NavigationBlockState> cropSpace, boolean clearsCover) {
        return soil.permission() == KnownBlockGeometry.Sample.Permission.PUBLIC
                && cropSpace.permission() == KnownBlockGeometry.Sample.Permission.PUBLIC
                && open(cropSpace.block(), clearsCover)
                && ResourceFieldCycle.Soil.fromBlock(soil.block().kind()) != null;
    }
    /** Empty, or covered by grass and flowers when the rules let a farmer tear them out. */
    static boolean open(NavigationBlockState space, boolean clearsCover) {
        return space.kind().equals("minecraft:air") || clearsCover && GroundCover.covers(space.kind());
    }
    private static ResourceFieldCycle.Soil soilKind(NavigationBlockState block) {
        var soil = ResourceFieldCycle.Soil.fromBlock(block.kind());
        if (soil == null) throw new IllegalArgumentException("ground is not declared cultivable soil");
        return soil;
    }
}
