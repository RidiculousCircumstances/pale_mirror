package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;

import java.util.List;
import java.util.Objects;

/** Exact ambient-recipient to serving-scene transfer; it preserves each observed carrier. */
public record ProvisionServingSceneLeaseHandoff(SceneLease lease, List<SceneMemberPosition> ambientMembers) implements FrontierPayload, SceneLeaseAdmission {
    public ProvisionServingSceneLeaseHandoff {
        Objects.requireNonNull(lease, "provision serving scene lease");
        ambientMembers = List.copyOf(Objects.requireNonNull(ambientMembers, "provision serving ambient members"));
        if (!FrontierSceneBehaviors.isProvisionServing(lease)) {
            throw new IllegalArgumentException("provision hand-off requires a provision serving cause");
        }
    }

    @Override public String type() { return "frontier.provision_serving_scene_lease_handoff"; }
    @Override public boolean requiresDurableBeforeEffect() { return true; }
}
