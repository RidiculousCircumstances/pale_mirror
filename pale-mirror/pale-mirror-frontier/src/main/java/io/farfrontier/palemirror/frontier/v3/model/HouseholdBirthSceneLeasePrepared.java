package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;

import java.util.Objects;

/** Durable-before-effect admission of one exact household birth scene. */
public record HouseholdBirthSceneLeasePrepared(SceneLease lease) implements FrontierPayload, SceneLeaseAdmission {
    public HouseholdBirthSceneLeasePrepared {
        Objects.requireNonNull(lease, "household birth scene lease");
        if (!FrontierSceneBehaviors.isHouseholdBirth(lease)) {
            throw new IllegalArgumentException("household birth scene preparation requires a household-birth cause");
        }
    }
    @Override public String type() { return "frontier.household_birth_scene_lease_prepared"; }
    @Override public boolean requiresDurableBeforeEffect() { return true; }
}
