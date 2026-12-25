package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Objects;

/** Producer-declared volatile execution address, never a reservation or durable title. */
public record ScheduledExecutionOwner(Kind kind, SubjectId subject) {
    public enum Kind { SETTLEMENT, HIVE, COMBAT, BODY, TERRAIN, NAVIGATION }
    public ScheduledExecutionOwner {
        Objects.requireNonNull(kind); Objects.requireNonNull(subject);
    }
}
