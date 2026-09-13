package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;

import java.util.List;
import java.util.Objects;

/** Exact ambient-to-household-scene transfer; it never creates a parent or child. */
public record HouseholdBirthSceneLeaseHandoff(SceneLease lease, List<SceneMemberPosition> ambientMembers) implements FrontierPayload, SceneLeaseAdmission {
    public HouseholdBirthSceneLeaseHandoff {
        Objects.requireNonNull(lease, "household birth scene lease");
        ambientMembers = List.copyOf(Objects.requireNonNull(ambientMembers, "household birth ambient members"));
        if (!FrontierSceneBehaviors.isHouseholdBirth(lease)) {
            throw new IllegalArgumentException("household birth scene hand-off requires a household-birth cause");
        }
    }
    @Override public String type() { return "frontier.household_birth_scene_lease_handoff"; }
    @Override public boolean requiresDurableBeforeEffect() { return true; }
}
