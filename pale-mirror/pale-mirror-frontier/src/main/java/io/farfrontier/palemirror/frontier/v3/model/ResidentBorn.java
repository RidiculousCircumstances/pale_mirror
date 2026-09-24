package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.ActorBirthIdentity;

import java.util.Objects;

/** Durable admission of one new exact resident; physical materialization is a later HOT lease. */
public record ResidentBorn(ResidentProfile resident, BlockPosition position, ActorBirthIdentity birth) implements FrontierPayload {
    public ResidentBorn {
        Objects.requireNonNull(resident, "resident"); Objects.requireNonNull(position, "birth position");
        Objects.requireNonNull(birth, "birth identity");
        if (birth.kind() != ActorBirthIdentity.Kind.RESIDENT || !birth.actorId().equals(resident.id()))
            throw new IllegalArgumentException("resident birth identity differs from resident");
    }
    @Override public java.util.Optional<ActorBirthIdentity> actorBirth() { return java.util.Optional.of(birth); }
    @Override public boolean requiresDurableBeforeEffect() { return true; }
    @Override public String type() { return "frontier.resident_born"; }
}
