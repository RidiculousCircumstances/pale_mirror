package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Security's appointment protocol. Independent resource/activity owners keep the actual claim and execution grants. */
public record GuardRecruitmentState(CanonicalOwnerId owner, Policy policy, long revision, long acceptedOfferSequence, long lastOperationSequence,
        Map<SubjectId, Appointment> appointments, Optional<Pending> pending, Optional<Settled> lastSettled) {
    public record Policy(int staffingLimit, int rangedPercent) {
        public Policy {
            if (staffingLimit < 0 || staffingLimit > SimulationCapacity.MAX_RESIDENTS || rangedPercent < 0 || rangedPercent > 75)
                throw new IllegalArgumentException("guard staffing policy bound");
        }
        public static Policy of(FrontierRuleset rules) { return new Policy(GuardEquipment.staffingLimit(rules), rules.security().rangedGuardPercent()); }
        public int rangedTarget(int total) { return GuardEquipment.rangedTarget(rangedPercent, total); }
    }
    /** This reference is a loan obligation, never a second authoritative resource claim. */
    public record Appointment(GuardDuty duty, CanonicalOwnerId equipmentOwner, OwnerOperationId reservation) {
        public Appointment {
            Objects.requireNonNull(duty); Objects.requireNonNull(equipmentOwner); Objects.requireNonNull(reservation);
            if (equipmentOwner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !equipmentOwner.subject().equals(duty.weapon())
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE
                    || !reservation.producer().equals(new CanonicalOwnerId(equipmentOwner.world(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, duty.home())))
                throw new IllegalArgumentException("guard appointment lost its exact resource-side loan");
        }
    }
    public enum Phase { RESERVING, ACQUIRING, RELEASING }
    public record Pending(GuardRecruitmentOffer offer, ExactEquipmentChange.Reserve reserve,
            ResidentAuthorityChange.Acquire acquire, ExactEquipmentChange.Release release, Phase phase) {
        public Pending {
            Objects.requireNonNull(offer); Objects.requireNonNull(reserve); Objects.requireNonNull(acquire); Objects.requireNonNull(release); Objects.requireNonNull(phase);
            if (!reserve.activity().equals(acquire) || !reserve.expectedItem().equals(offer.item()) || !reserve.source().equals(offer.source())
                    || reserve.expectedRevision() != offer.equipmentRevision() || !reserve.target().equals(offer.equipmentOwner())
                    || !release.target().equals(offer.equipmentOwner()) || !release.reservation().equals(reserve.operation())
                    || reserve.operation().sequence() == Long.MAX_VALUE || acquire.operation().sequence() != reserve.operation().sequence() + 1
                    || acquire.operation().sequence() == Long.MAX_VALUE || release.operation().sequence() != acquire.operation().sequence() + 1
                    || !acquire.target().equals(offer.residentAuthority()) || acquire.expectedGeneration() != offer.expectedGeneration()
                    || acquire.activity().kind() != ActorActivityKind.GUARD || !acquire.activity().owner().equals(offer.duty())
                    || acquire.activity().interruption() != ActorActivityCapability.Interruption.RETAIN_CONTINUATION
                    || acquire.admission() != ResidentAuthorityChange.Admission.VACANT || !acquire.operation().producer().equals(offer.target()))
                throw new IllegalArgumentException("guard recruitment lost its exact retained peer operations");
        }
        public Pending withPhase(Phase next) { return new Pending(offer, reserve, acquire, release, next); }
    }
    public record Settled(GuardRecruitmentOffer offer, boolean appointed) { public Settled { Objects.requireNonNull(offer); } }
    public GuardRecruitmentState {
        Objects.requireNonNull(owner); Objects.requireNonNull(policy); appointments = Map.copyOf(appointments); Objects.requireNonNull(pending); Objects.requireNonNull(lastSettled);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY || revision < 0 || acceptedOfferSequence < 0 || lastOperationSequence < 0
                || appointments.size() + (pending.isPresent() ? 1 : 0) > policy.staffingLimit())
            throw new IllegalArgumentException("guard recruitment exceeds its declared owner or staffing capacity");
        var residents = new java.util.HashSet<SubjectId>(); var items = new java.util.HashSet<SubjectId>();
        for (var entry : appointments.entrySet()) {
            var duty = entry.getValue().duty();
            if (!entry.getKey().equals(duty.id()) || !duty.home().equals(owner.subject()) || !entry.getValue().equipmentOwner().world().equals(owner.world())
                    || entry.getValue().reservation().sequence() > lastOperationSequence
                    || !residents.add(duty.execution().actorId()) || !items.add(duty.weapon()))
                throw new IllegalArgumentException("guard appointments share a resident/item or name another home");
        }
        pending.ifPresent(attempt -> {
            if (!attempt.offer().target().equals(owner) || attempt.offer().operation().sequence() != acceptedOfferSequence
                    || attempt.release().operation().sequence() != lastOperationSequence
                    || residents.contains(attempt.offer().residentAuthority().subject()) || items.contains(attempt.offer().item().id()))
                throw new IllegalArgumentException("guard recruitment lost its exact outstanding offer");
        });
        lastSettled.ifPresent(done -> {
            if (!done.offer().target().equals(owner) || done.offer().operation().sequence() > acceptedOfferSequence)
                throw new IllegalArgumentException("guard recruitment receipt is foreign or from the future");
        });
    }
    public static GuardRecruitmentState fresh(CanonicalOwnerId owner, FrontierRuleset rules) {
        return new GuardRecruitmentState(owner, Policy.of(rules), 0, 0, 0, Map.of(), Optional.empty(), Optional.empty());
    }
    public GuardRecruitmentState opened(GuardRecruitmentOffer offer) {
        if (!offer.target().equals(owner) || pending.isPresent() || offer.operation().sequence() <= acceptedOfferSequence
                || lastOperationSequence > Long.MAX_VALUE - 3 || offer.expectedGeneration() == Long.MAX_VALUE
                || appointments.containsKey(offer.duty()) || appointments.size() >= Math.min(policy.staffingLimit(), offer.desiredStaffing())
                || appointments.values().stream().anyMatch(existing -> existing.duty().execution().actorId().equals(offer.residentAuthority().subject())
                    || existing.duty().weapon().equals(offer.item().id())))
            throw new IllegalArgumentException("guard recruitment has a stale offer, occupied subject or no staffing vacancy");
        int target = Math.min(policy.staffingLimit(), offer.desiredStaffing()); int ranged = policy.rangedTarget(target);
        long occupied = appointments.values().stream().filter(existing -> existing.duty().method() == offer.method()).count();
        if (occupied >= (offer.method() == CombatMethod.CROSSBOW ? ranged : target - ranged))
            throw new IllegalArgumentException("guard recruitment exceeds this method's funded staffing target");
        var acquire = new ResidentAuthorityChange.Acquire(offer.residentAuthority(),
                new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, lastOperationSequence + 2), offer.expectedGeneration(), Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, offer.duty(), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var reserve = new ExactEquipmentChange.Reserve(offer.equipmentOwner(), new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RESERVE,
                lastOperationSequence + 1), offer.equipmentRevision(), offer.item(), acquire, offer.source());
        var release = new ExactEquipmentChange.Release(offer.equipmentOwner(), new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RELEASE,
                lastOperationSequence + 3), reserve.operation());
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), offer.operation().sequence(), lastOperationSequence + 3, appointments,
                Optional.of(new Pending(offer, reserve, acquire, release, Phase.RESERVING)), lastSettled);
    }
    public GuardRecruitmentState reserved(OwnerOperationId offer) {
        var attempt = require(offer, Phase.RESERVING);
        return next(appointments, Optional.of(attempt.withPhase(Phase.ACQUIRING)), lastSettled);
    }
    public GuardRecruitmentState rejected(OwnerOperationId offer) {
        var attempt = require(offer, Phase.RESERVING);
        return next(appointments, Optional.empty(), Optional.of(new Settled(attempt.offer(), false)));
    }
    public GuardRecruitmentState compensating(OwnerOperationId offer) {
        var attempt = require(offer, Phase.ACQUIRING);
        return next(appointments, Optional.of(attempt.withPhase(Phase.RELEASING)), lastSettled);
    }
    public GuardRecruitmentState released(OwnerOperationId offer) {
        var attempt = require(offer, Phase.RELEASING);
        return next(appointments, Optional.empty(), Optional.of(new Settled(attempt.offer(), false)));
    }
    public GuardRecruitmentState appointed(OwnerOperationId offer, ActorExecutionId execution) {
        var attempt = require(offer, Phase.ACQUIRING);
        if (!execution.equals(attempt.acquire().successor())) throw new IllegalArgumentException("guard received another resident's execution grant");
        var proposal = attempt.offer(); var duty = new GuardDuty(proposal.duty(), owner.subject(), execution, proposal.item().id(), proposal.source(),
                GuardDuty.Phase.EQUIPPING, 1, proposal.method());
        var next = new java.util.LinkedHashMap<>(appointments); next.put(duty.id(), new Appointment(duty, proposal.equipmentOwner(), attempt.reserve().operation()));
        return next(next, Optional.empty(), Optional.of(new Settled(proposal, true)));
    }
    private Pending require(OwnerOperationId offer, Phase phase) {
        return pending.filter(attempt -> attempt.offer().operation().equals(offer) && attempt.phase() == phase)
                .orElseThrow(() -> new IllegalArgumentException("guard peer result lost its exact offer and waiting phase"));
    }
    private GuardRecruitmentState next(Map<SubjectId, Appointment> next, Optional<Pending> waiting, Optional<Settled> settled) {
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence, next, waiting, settled);
    }
}
