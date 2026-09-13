package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Objects;

/** One exact issued ration batch being served at its retained semantic station. */
public record ProvisionServingSceneCause(SubjectId settlementId, SubjectId allocationId) implements SceneCause {
    public ProvisionServingSceneCause {
        Objects.requireNonNull(settlementId, "provision serving settlement");
        Objects.requireNonNull(allocationId, "provision serving allocation");
        if (!settlementId.value().startsWith("settlement:") || !allocationId.value().startsWith("allocation:provision-")) {
            throw new IllegalArgumentException("provision serving scene requires one exact provision allocation");
        }
    }
    @Override public SceneCauseKind kind() { return SceneCauseKind.PROVISION_SERVING; }
}
