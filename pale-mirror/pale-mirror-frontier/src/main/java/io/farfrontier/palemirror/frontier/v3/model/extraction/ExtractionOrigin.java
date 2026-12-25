package io.farfrontier.palemirror.frontier.v3.model.extraction;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.NativeMineralTarget;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.util.Objects;
import java.util.Optional;

/** Producer-declared source provenance survives work, depletion and area expansion. */
public sealed interface ExtractionOrigin permits ExtractionOrigin.Authored, ExtractionOrigin.Surveyed {
    enum Kind {
        AUTHORED(1), NATIVE_SURVEY(2), EXTENDED_SURVEY(3);
        private final int tag; Kind(int tag) { this.tag=tag; } public int wireTag() { return tag; }
        public static Kind require(int tag) {
            for (var kind : values()) if (kind.tag == tag) return kind;
            throw new IllegalArgumentException("unknown extraction source owner");
        }
    }
    Kind kind();
    record Authored() implements ExtractionOrigin { public Kind kind() { return Kind.AUTHORED; } }
    record Surveyed(WorldTerrainSurvey.Producer producer, WorldId worldId, String terrainSha256,
                    NativeMineralTarget target, Optional<BlockExtraction.Block> sampledBlock) implements ExtractionOrigin {
        public Surveyed(WorldTerrainSurvey.Producer producer, WorldId worldId, String terrainSha256, NativeMineralTarget target) {
            this(producer, worldId, terrainSha256, target, Optional.empty());
        }
        public Surveyed {
            Objects.requireNonNull(sampledBlock);
            Objects.requireNonNull(producer);Objects.requireNonNull(worldId);Objects.requireNonNull(target);
            if (terrainSha256 == null || !terrainSha256.matches("[a-f0-9]{64}"))
                throw new IllegalArgumentException("native mineral source lacks exact survey identity");
        }
        public Kind kind() { return sampledBlock.isPresent() ? Kind.EXTENDED_SURVEY : Kind.NATIVE_SURVEY; }
    }
}
