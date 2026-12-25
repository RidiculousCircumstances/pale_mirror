package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** Local wound/treatment accounting. Current health, stock and activity grants have separate owners. */
public record ClinicalOwnerState(CanonicalOwnerId owner, long revision, Set<SubjectId> residents,
        Map<SubjectId, ClinicalWound> wounds, Map<SubjectId, VitalityRecovery> recovery,
        Optional<Session> session, long sequence, long nextReview, long dressings) {
    public enum Role {
        PATIENT(1), CARER(2);
        private final int tag; Role(int tag) { this.tag = tag; } public int wireTag() { return tag; }
        public static Role require(int tag) { return switch (tag) { case 1 -> PATIENT; case 2 -> CARER; default -> throw new IllegalArgumentException("unknown clinical role"); }; }
    }
    public enum Phase {
        ADMITTING(1), TO_SUPPLY(2), TAKE(3), TO_PATIENT(4), TREAT(5), CLEARING(6), RELEASING(7);
        private final int tag; Phase(int tag) { this.tag = tag; } public int wireTag() { return tag; }
        public static Phase require(int tag) { for (var value : values()) if (value.tag == tag) return value; throw new IllegalArgumentException("unknown clinical phase"); }
    }
    public record Participant(Role role, ResidentAuthorityChange.Acquire admission, SurfaceAnchor station, SurfaceAnchor returnTo,
            Optional<ResidentAuthorityChange> release) {
        public Participant {
            Objects.requireNonNull(role); Objects.requireNonNull(admission); Objects.requireNonNull(station); Objects.requireNonNull(returnTo); Objects.requireNonNull(release);
            if (admission.activity().kind() != ActorActivityKind.CLINICAL_CARE || admission.operation().producer().kind() != CanonicalOwnerId.Kind.CLINICAL
                    || release.filter(value -> !(value instanceof ResidentAuthorityChange.Release closed && closed.execution().equals(admission.successor())
                        || value instanceof ResidentAuthorityChange.Retire retired && retired.continuation().equals(admission.successor()))).isPresent()) throw new IllegalArgumentException("invalid clinical participant declaration");
        }
        public SubjectId actor() { return admission.target().subject(); }
        public ResidentAuthorityState.Grant grant() { return new ResidentAuthorityState.Grant(admission, admission.successor()); }
        public Participant released(ResidentAuthorityChange next) { return new Participant(role, admission, station, returnTo, Optional.of(next)); }
        public Participant resumed(ResidentAuthorityState.Grant next) {
            if (!next.controller().equals(admission.operation().producer()) || !next.execution().actorId().equals(actor())
                    || !next.execution().activityOwnerId().equals(admission.activity().owner())) throw new IllegalArgumentException("foreign clinical resumption");
            return new Participant(role, next.request(), station, returnTo, Optional.empty());
        }
    }
    public record Stock(ResourceStockChange request) {
        public Stock {
            Objects.requireNonNull(request);
            if (!(request instanceof ResourceStockChange.Borrow || request instanceof ResourceStockChange.Prepared || request instanceof ResourceStockColdChange || request instanceof ResourceStockChange.Release))
                throw new IllegalArgumentException("unsupported clinical stock request");
        }
        public ResourceStockChange.Borrow access() {
            return switch (request) {
                case ResourceStockChange.Borrow value -> value;
                case ResourceStockChange.Prepared value -> value.access();
                case ResourceStockColdChange value -> value.access();
                case ResourceStockChange.Release value -> value.access();
                default -> throw new IllegalStateException("unsupported clinical stock request");
            };
        }
    }
    public record Session(SubjectId id, Map<SubjectId, Participant> participants, SubjectId patient, SubjectId carer,
            Phase phase, Optional<ActorContainerItemOrder> supply, SubjectId account, Map<SubjectId, Integer> lots,
            Optional<Stock> stock, WorkProgress work, long harmRevision, long changedAt) {
        public Session {
            Objects.requireNonNull(id); participants = Map.copyOf(participants); Objects.requireNonNull(patient); Objects.requireNonNull(carer);
            Objects.requireNonNull(phase); Objects.requireNonNull(supply); Objects.requireNonNull(account); lots = Map.copyOf(lots); Objects.requireNonNull(stock); Objects.requireNonNull(work);
            if (patient.equals(carer) || participants.size() != 2 || participants.get(patient) == null || participants.get(patient).role() != Role.PATIENT
                    || participants.get(carer) == null || participants.get(carer).role() != Role.CARER || changedAt < 0 || harmRevision < 1
                    || lots.values().stream().mapToInt(Integer::intValue).sum() != 1 || lots.values().stream().anyMatch(value -> value != 1))
                throw new IllegalArgumentException("clinical session lost its exact two participants or single dressing");
            participants.forEach((actor, value) -> {
                if (!actor.equals(value.actor()) || !id.equals(value.admission().activity().owner())) throw new IllegalArgumentException("foreign clinical participant");
            });
            var declaredLots = lots;
            supply.ifPresent(order -> {
                if (!order.actorId().equals(carer) || !order.ownerId().equals(id) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                        || !portion.destinationAccountId().equals(account) || !portion.lotQuantities().equals(declaredLots)) throw new IllegalArgumentException("clinical supply differs from retained portion");
            });
            var declared = participants;
            stock.ifPresent(use -> {
                if (!use.access().activity().execution().actorId().equals(carer) || !use.access().activity().execution().activityOwnerId().equals(id)
                        || !use.access().client().equals(declared.get(carer).admission().operation().producer())) throw new IllegalArgumentException("foreign clinical stock loan");
            });
        }
        public Participant participant(SubjectId actor) { return participants.get(actor); }
        public SurfaceAnchor station(SubjectId actor) {
            var value = Objects.requireNonNull(participant(actor));
            if (phase == Phase.CLEARING || phase == Phase.RELEASING) return value.returnTo();
            return value.role() == Role.CARER && (phase == Phase.TO_SUPPLY || phase == Phase.TAKE) && supply.isPresent() ? supply.orElseThrow().station() : value.station();
        }
        public Session advance(Phase next, Optional<Stock> use, WorkProgress progress, long harm, long tick) {
            return new Session(id, participants, patient, carer, next, supply, account, lots, use, progress, harm, tick);
        }
        public Session participants(Map<SubjectId, Participant> next, long tick) { return new Session(id, next, patient, carer, phase, supply, account, lots, stock, work, harmRevision, tick); }
    }
    public ClinicalOwnerState {
        Objects.requireNonNull(owner); residents = Set.copyOf(residents); wounds = Map.copyOf(wounds); recovery = Map.copyOf(recovery); Objects.requireNonNull(session);
        if (owner.kind() != CanonicalOwnerId.Kind.CLINICAL || revision < 0 || residents.isEmpty() || residents.size() > SimulationCapacity.MAX_RESIDENTS
                || !residents.containsAll(wounds.keySet()) || !residents.containsAll(recovery.keySet()) || sequence < 0 || nextReview < 0 || dressings < 0)
            throw new IllegalArgumentException("invalid clinical owner state");
        wounds.forEach((actor, wound) -> { if (!actor.equals(wound.actor())) throw new IllegalArgumentException("foreign wound"); });
        recovery.forEach((actor, request) -> {
            if (!request.source().equals(owner) || !request.target().subject().equals(actor)) throw new IllegalArgumentException("foreign clinical recovery request");
        });
        var members = residents;
        session.ifPresent(value -> {
            if (!members.containsAll(value.participants().keySet()) || value.participants().values().stream().anyMatch(person -> !person.admission().operation().producer().equals(owner)))
                throw new IllegalArgumentException("foreign clinical session");
        });
    }
    public static ClinicalOwnerState fresh(CanonicalOwnerId owner, Collection<SubjectId> residents) { return new ClinicalOwnerState(owner, 0, Set.copyOf(residents), Map.of(), Map.of(), Optional.empty(), 0, 0, 0); }
    public SubjectId nextSession() { return new SubjectId("clinical:" + owner.subject().value().replace(':', '-') + "-" + (sequence + 1)); }
    public record Changed(long predecessor, ClinicalOwnerState next) {
        public Changed { Objects.requireNonNull(next); if (predecessor < 0 || next.revision() != predecessor + 1) throw new IllegalArgumentException("clinical predecessor"); }
        public ClinicalOwnerState apply(ClinicalOwnerState state) {
            if (state.revision() != predecessor || !state.owner().equals(next.owner()) || !state.residents().equals(next.residents())
                    || next.sequence() < state.sequence() || next.sequence() > state.sequence() + 1 || next.dressings() < state.dressings() || next.dressings() > state.dressings() + 1)
                throw new IllegalArgumentException("clinical change lost local predecessor");
            return next;
        }
    }
    public ClinicalOwnerState changed(Map<SubjectId, ClinicalWound> nextWounds, Map<SubjectId, VitalityRecovery> nextRecovery,
            Optional<Session> nextSession, long nextSequence, long tick, long nextDressings) {
        return new ClinicalOwnerState(owner, revision + 1, residents, nextWounds, nextRecovery, nextSession, nextSequence, tick, nextDressings);
    }
}
