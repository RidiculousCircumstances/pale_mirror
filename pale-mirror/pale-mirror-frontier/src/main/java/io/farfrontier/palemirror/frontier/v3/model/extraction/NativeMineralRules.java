package io.farfrontier.palemirror.frontier.v3.model.extraction;

import java.util.*;
import java.util.stream.Collectors;

/** Persisted native-survey policy. A material definition grants neither land use nor stock. */
public record NativeMineralRules(List<BlockExtraction.Definition> materials, int prospectRadius,
                                 int maximumSitesPerSettlement, int maximumCellsPerSite,
                                 int cellsPerAdmission, int maximumProspectsPerMaterial, int maximumInitialDepth, List<StarterTool> starterTools) {
    public record StarterTool(String itemKind, int quantity) {
        public StarterTool {
            if (itemKind == null || !itemKind.matches("[a-z][a-z0-9_]*:[a-z0-9_./-]+") || quantity < 1 || quantity > 8)
                throw new IllegalArgumentException("invalid initial mineral equipment");
        }
    }
    public NativeMineralRules {
        materials = List.copyOf(materials); starterTools = List.copyOf(starterTools);
        if (materials.isEmpty() || materials.size() > 32
                || materials.stream().anyMatch(material->material.outputPolicy() == BlockExtraction.OutputPolicy.GATHER && material.coldOutput().size()!=1)
                || materials.stream().map(BlockExtraction.Definition::id).distinct().count() != materials.size()
                || materials.stream().map(BlockExtraction.Definition::before).distinct().count() != materials.size()
                || prospectRadius < 16 || prospectRadius > 512
                || maximumSitesPerSettlement < 1 || maximumSitesPerSettlement > 32
                || maximumCellsPerSite < 2 || maximumCellsPerSite > ExtractionLayout.MAX_CELLS
                || cellsPerAdmission < 1 || cellsPerAdmission > Math.min(256, maximumCellsPerSite)
                || maximumProspectsPerMaterial < 16 || maximumProspectsPerMaterial > 1024
                || maximumInitialDepth < 1 || maximumInitialDepth > cellsPerAdmission / 2
                || starterTools.isEmpty() || starterTools.size() > 8
                || starterTools.stream().map(StarterTool::itemKind).distinct().count() != starterTools.size())
            throw new IllegalArgumentException("invalid bounded native mineral policy");
    }
    /** The named blocks are still dug out of the way, but nobody carries them home: no recipe takes them
     * and a store that never empties of them has no room left for the harvest. */
    public NativeMineralRules discarding(Set<String> blocks) {
        return new NativeMineralRules(materials.stream().map(material -> !blocks.contains(material.before().kind()) ? material
                : new BlockExtraction.Definition("pale_mirror:clear_" + material.before().kind().substring(material.before().kind().indexOf(':') + 1),
                        material.before(), material.after(), material.toolRequirement(), "minecraft:empty", List.of(), BlockExtraction.OutputPolicy.CLEARING)).toList(),
                prospectRadius, maximumSitesPerSettlement, maximumCellsPerSite, cellsPerAdmission, maximumProspectsPerMaterial, maximumInitialDepth, starterTools);
    }
    public String canonicalText() {
        return materials.stream().sorted(Comparator.comparing(BlockExtraction.Definition::id)).map(definition ->
                definition.id() + ":" + ExtractionRules.blockText(definition.before()) + ":"
                        + ExtractionRules.blockText(definition.after()) + ":" + definition.toolRequirement()
                        + ":" + definition.lootTable() + ":" + definition.outputPolicy() + ":" + definition.coldOutput())
                .collect(Collectors.joining(";")) + "|radius=" + prospectRadius + "|sites=" + maximumSitesPerSettlement
                + "|prospects=" + maximumProspectsPerMaterial + "|depth=" + maximumInitialDepth
                + "|cells=" + maximumCellsPerSite + "|admission=" + cellsPerAdmission + "|equipment="
                + starterTools.stream().sorted(Comparator.comparing(StarterTool::itemKind)).toList();
    }
}
