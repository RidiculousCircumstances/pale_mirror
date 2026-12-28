package io.farfrontier.palemirror.frontier.v3.model.agriculture;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.worldgen.RainfedAgronomyRules;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.util.Optional;

/** What a farmer could make of one surveyed column. */
public enum ArableGround {
    /** Rock, water, a barren climate or something other than wild plants in the way. */
    NONE,
    /** Good soil that a tree stands on or hangs over. It becomes field once the tree is felled. */
    WOODED,
    OPEN;

    public static ArableGround read(WorldTerrainSurvey survey, int x, int z, Optional<RainfedAgronomyRules> rainfed) {
        var ground = survey.groundAt(x, z);
        if (ground.isEmpty()) return NONE;
        var support = new BlockPosition(x, ground.getAsInt(), z); var crop = support.offset(0, 1, 0);
        if (kind(survey, support).filter(soil -> ResourceFieldCycle.Soil.fromBlock(soil) != null).isEmpty()) return NONE;
        if (rainfed.filter(rules -> survey.climateAt(new SurfaceAnchor(support)).filter(rules::suitable).isEmpty()).isPresent()) return NONE;
        var above = kind(survey, crop).orElse("");
        if (tree(above)) return WOODED;
        if (!OpenSky.free(above)) return NONE;
        return OpenSky.above(crop, at -> kind(survey, at)) ? OPEN : WOODED;
    }
    private static boolean tree(String kind) { return kind.endsWith("_log") || kind.endsWith("_leaves") || kind.endsWith("_sapling"); }
    private static Optional<String> kind(WorldTerrainSurvey survey, BlockPosition at) {
        return survey.cellAt(at).flatMap(NavigationCell::observedState).map(NavigationBlockState::kind);
    }
}
