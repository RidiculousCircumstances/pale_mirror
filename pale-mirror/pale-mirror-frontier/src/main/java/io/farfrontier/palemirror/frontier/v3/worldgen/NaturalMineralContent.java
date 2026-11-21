package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.FrontierRuleset;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Same mineral products as the authored profile; every native source still needs an exact survey. */
final class NaturalMineralContent {
    private NaturalMineralContent() { }
    static io.farfrontier.palemirror.frontier.v3.model.WorkCatalog work(
            io.farfrontier.palemirror.frontier.v3.model.WorkCatalog base, NativeMineralRules policy) {
        var result = base;
        var operation = io.farfrontier.palemirror.frontier.v3.model.WorkOperation.EXTRACT;
        for (var material : policy.materials()) {
            if (base.definitions().stream().anyMatch(value -> value.resourceKind().equals(material.before().kind())
                    && value.operation() == operation)) continue;
            if (!material.toolRequirement().ability().equals(ToolAbilities.DIG))
                throw new IllegalArgumentException("native material requires an explicit mining work definition");
            result = result.withDefinition(new io.farfrontier.palemirror.frontier.v3.model.WorkCatalog.Definition(
                    material.before().kind(), operation, io.farfrontier.palemirror.frontier.v3.model.HumanCapability.EXTRACTION,
                    base.require("minecraft:grass_block", operation).workUnits()));
        }
        return result;
    }
    static NativeMineralRules policy(FrontierRuleset base, int radius) {
        var definitions = new ArrayList<>(base.extraction().definitions());
        var dig = new ToolRequirement(ToolAbilities.DIG, 0, 1);
        for (var kind : List.of("dirt", "coarse_dirt", "rooted_dirt", "sand", "red_sand")) {
            String output = kind;
            definitions.add(new BlockExtraction.Definition("pale_mirror:native_" + kind + "_extraction",
                    new BlockExtraction.Block("minecraft:" + kind, Map.of()), new BlockExtraction.Block("minecraft:air", Map.of()),
                    dig, "minecraft:blocks/" + kind, List.of(new BlockExtraction.Output("minecraft:" + output, 1))));
        }
        for (var kind : List.of("short_grass", "fern")) definitions.add(new BlockExtraction.Definition(
                "pale_mirror:clear_" + kind, new BlockExtraction.Block("minecraft:" + kind, Map.of()),
                new BlockExtraction.Block("minecraft:air", Map.of()), dig, "minecraft:empty", List.of(), BlockExtraction.OutputPolicy.CLEARING));
        return new NativeMineralRules(definitions, radius, 8, ExtractionLayout.MAX_CELLS,
                32, 256, 12, List.of(
                        new NativeMineralRules.StarterTool("minecraft:stone_pickaxe", base.extraction().minersPerSite()),
                        new NativeMineralRules.StarterTool("minecraft:stone_shovel", base.extraction().minersPerSite())));
    }
}
