package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate;
import java.util.List;

/** Productive time uses the same rate as the retained mining labour clock.
 * Travel and non-work calendar time are accounted separately by the caller. */
public final class MiningWorkEstimate {
    private MiningWorkEstimate() { }
    public static int rate(FrontierRuleset rules, ResidentProfile worker, ExactItemStack tool,
            BlockExtraction.Definition material) {
        var definition = rules.workCatalog().require(material.before().kind(), WorkOperation.EXTRACT);
        return ToolWorkRate.speedPermille(ResidentWorkStatistics.speedPermille(worker, definition, rules.workCatalog()),
                rules.tools(), tool, material.toolRequirement());
    }
    static int minimumRate(FrontierRuleset rules, List<ResidentProfile> workers, ExactItemStack tool,
            BlockExtraction.Definition material) {
        // Empty worker lists are the explicit nominal domain fixtures. Native
        // production supplies its captured eligible profiles, never this default.
        return workers.isEmpty() ? 1000 : workers.stream().mapToInt(worker -> rate(rules, worker, tool, material)).min().orElseThrow();
    }
    static long duration(FrontierRuleset rules, BlockExtraction.Definition material, int rate, long completedMilliWork) {
        long required = Math.multiplyExact(rules.workCatalog().require(material.before().kind(), WorkOperation.EXTRACT).workUnits(), 1000);
        return Math.ceilDiv(Math.max(0, required - completedMilliWork), rate);
    }
}
