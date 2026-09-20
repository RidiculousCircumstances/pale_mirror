package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;

import java.util.Objects;

/** Durable-before-effect admission for one exact retained serving batch. */
public record ProvisionServingSceneLeasePrepared(SceneLease lease) implements FrontierPayload, SceneLeaseAdmission {
    public ProvisionServingSceneLeasePrepared {
        Objects.requireNonNull(lease, "provision serving lease");
        if (!FrontierSceneBehaviors.isProvisionServing(lease)) {
            throw new IllegalArgumentException("provision serving preparation requires its typed cause");
        }
    }
    @Override public String type() { return "frontier.provision_serving_scene_lease_prepared"; }
    @Override public boolean requiresDurableBeforeEffect() { return true; }
}
