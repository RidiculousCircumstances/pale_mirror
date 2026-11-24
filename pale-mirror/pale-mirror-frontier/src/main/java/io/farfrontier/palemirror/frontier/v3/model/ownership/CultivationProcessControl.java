package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Objects;

/** Reconstructed external coordination grant, not canonical field/resource state. */
public final class CultivationProcessControl {
    private CultivationProcessControl() { }
    public enum Operation { LOCAL, WAIT, EQUIP, CULTIVATE, DEPOSIT, CLOSE }
    public record Grant(SubjectId visit, long step, Operation operation) {
        public Grant {
            Objects.requireNonNull(visit); Objects.requireNonNull(operation);
            if (step < 1 || operation == Operation.LOCAL || operation == Operation.WAIT)
                throw new IllegalArgumentException("invalid external field grant");
        }
    }
}
