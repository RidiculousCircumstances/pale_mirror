package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Objects;

/** COLD semantic receipt for one exact birth-food allocation; it is never a physical observation. */
public record ResidentBirthFoodConsumed(SubjectId jobId, SubjectId itemId) implements FrontierPayload {
    public ResidentBirthFoodConsumed {
        Objects.requireNonNull(jobId, "birth food job"); Objects.requireNonNull(itemId, "birth food item");
    }
    @Override public String type() { return "frontier.resident_birth_food_consumed"; }
}
