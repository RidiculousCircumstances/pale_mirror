package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Objects;

/** Complete selected source and approach. Replay validates this selection instead of rediscovering a mine. */
public record NativeMineralTarget(SubjectId areaId, String materialId, BlockPosition source,
                                  FacilityFacing outward, SurfaceAnchor entrance) {
    public NativeMineralTarget {
        Objects.requireNonNull(areaId); Objects.requireNonNull(source); Objects.requireNonNull(outward); Objects.requireNonNull(entrance);
        if (materialId == null || !materialId.matches("[a-z][a-z0-9_]*:[a-z0-9_./-]+"))
            throw new IllegalArgumentException("native mineral target lacks its material definition");
    }
}
