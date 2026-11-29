package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability.Interruption;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.Objects;
import java.util.Optional;

/** Exact activity transitions. Retries retain the complete request, including its predecessor. */
public sealed interface ResidentAuthorityChange {
    CanonicalOwnerId target();
    OwnerOperationId operation();
    long expectedGeneration();
    Optional<ActorExecutionId> predecessor();

    record Activity(ActorActivityKind kind, SubjectId owner, Interruption interruption) {
        public Activity { Objects.requireNonNull(kind); Objects.requireNonNull(owner); Objects.requireNonNull(interruption); }
    }
    enum Admission { VACANT, REPLACE, SUSPEND, RESUME }

    record Acquire(CanonicalOwnerId target, OwnerOperationId operation, long expectedGeneration, Optional<ActorExecutionId> predecessor,
                   Activity activity, Admission admission, Optional<ActorExecutionId> continuation) implements ResidentAuthorityChange {
        public Acquire {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(predecessor); Objects.requireNonNull(activity);
            Objects.requireNonNull(admission); Objects.requireNonNull(continuation);
            var kind = admission == Admission.RESUME ? OwnerOperationId.Kind.ACTIVITY_RESUME : OwnerOperationId.Kind.ACTIVITY_ACQUIRE;
            if (target.kind() != CanonicalOwnerId.Kind.ACTOR_EXECUTION || expectedGeneration < 0 || operation.kind() != kind
                    || (admission == Admission.RESUME) != continuation.isPresent()
                    || admission == Admission.VACANT && predecessor.isPresent()
                    || (admission == Admission.REPLACE || admission == Admission.SUSPEND) && predecessor.isEmpty())
                throw new IllegalArgumentException("activity admission has an inconsistent operation or predecessor");
        }
        public boolean acceptsVacancy(boolean hasContinuations) {
            return admission == Admission.VACANT && (!hasContinuations || activity.kind() == ActorActivityKind.SAFETY);
        }
        public ActorExecutionId successor() {
            return new ActorExecutionId(target.subject(), activity.kind(), activity.owner(), Math.incrementExact(expectedGeneration));
        }
    }
    record Release(CanonicalOwnerId target, OwnerOperationId operation, long expectedGeneration, ActorExecutionId execution) implements ResidentAuthorityChange {
        public Release {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(execution);
            if (target.kind() != CanonicalOwnerId.Kind.ACTOR_EXECUTION || !target.subject().equals(execution.actorId())
                    || operation.kind() != OwnerOperationId.Kind.ACTIVITY_RELEASE || expectedGeneration != execution.generation())
                throw new IllegalArgumentException("activity release requires its exact execution generation");
        }
        @Override public Optional<ActorExecutionId> predecessor() { return Optional.of(execution); }
    }
    /** A paused family settles its own terminal outcome without displacing the current activity. */
    record Retire(CanonicalOwnerId target, OwnerOperationId operation, long expectedGeneration,
                  Optional<ActorExecutionId> predecessor, ActorExecutionId continuation) implements ResidentAuthorityChange {
        public Retire {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(predecessor); Objects.requireNonNull(continuation);
            if (target.kind() != CanonicalOwnerId.Kind.ACTOR_EXECUTION || !target.subject().equals(continuation.actorId())
                    || expectedGeneration < continuation.generation() || operation.kind() != OwnerOperationId.Kind.ACTIVITY_RETIRE)
                throw new IllegalArgumentException("continuation retirement needs its exact resident and operation");
        }
    }

    /** Different owners acknowledge semantic quiescence and the physical effect fence. */
    enum Party { ACTIVITY, PHYSICAL, RESUMING_ACTIVITY }
    record Checkpoint(ResidentAuthorityChange change, Party party, CanonicalOwnerId acknowledger) {
        public Checkpoint { Objects.requireNonNull(change); Objects.requireNonNull(party); Objects.requireNonNull(acknowledger); }
    }
}
