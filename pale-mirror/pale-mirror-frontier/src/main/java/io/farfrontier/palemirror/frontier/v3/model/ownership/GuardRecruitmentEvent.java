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
    record EquipmentOpened(long dutyRevision, ExactEquipmentChange.Transfer request) implements GuardRecruitmentEvent {
        public EquipmentOpened { Objects.requireNonNull(request); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.equipmentOpened(dutyRevision, request); }
    }
    record EquipmentRefused(ExactEquipmentChange.Transfer request) implements GuardRecruitmentEvent {
        public EquipmentRefused { Objects.requireNonNull(request); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.equipmentRefused(request); }
    }
    record EquipmentSettled(ExactEquipmentChange.Closed closed) implements GuardRecruitmentEvent {
        public EquipmentSettled { Objects.requireNonNull(closed); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.equipmentSettled(closed); }
    }
    record RetirementAdvanced(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, GuardRecruitmentState.Retirement expected,
            GuardRecruitmentState.RetirementPhase phase) implements GuardRecruitmentEvent {
        public RetirementAdvanced { Objects.requireNonNull(duty); Objects.requireNonNull(expected); Objects.requireNonNull(phase); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.retirementAdvanced(duty, expected, phase); }
    }
    record Retired(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, GuardRecruitmentState.Retirement expected) implements GuardRecruitmentEvent {
        public Retired { Objects.requireNonNull(duty); Objects.requireNonNull(expected); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.retired(duty, expected); }
    }
}
