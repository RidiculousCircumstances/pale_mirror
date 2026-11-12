package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.Objects;

/** Addressed peer outcomes advance the retained business operation, not an incidental callback generation. */
public sealed interface GuardRecruitmentEvent {
    GuardRecruitmentState apply(GuardRecruitmentState state);
    record Opened(GuardRecruitmentOffer offer) implements GuardRecruitmentEvent {
        public Opened { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.opened(offer); }
    }
    record Reserved(OwnerOperationId offer) implements GuardRecruitmentEvent {
        public Reserved { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.reserved(offer); }
    }
    record Rejected(OwnerOperationId offer) implements GuardRecruitmentEvent {
        public Rejected { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.rejected(offer); }
    }
    record Compensating(OwnerOperationId offer) implements GuardRecruitmentEvent {
        public Compensating { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.compensating(offer); }
    }
    record Released(OwnerOperationId offer) implements GuardRecruitmentEvent {
        public Released { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.released(offer); }
    }
    record Appointed(OwnerOperationId offer, ActorExecutionId execution) implements GuardRecruitmentEvent {
        public Appointed { Objects.requireNonNull(offer); Objects.requireNonNull(execution); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.appointed(offer, execution); }
    }
}
