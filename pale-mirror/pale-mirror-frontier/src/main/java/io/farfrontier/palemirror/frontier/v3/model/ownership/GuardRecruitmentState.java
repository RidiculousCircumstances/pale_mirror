package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Security's appointment protocol. Independent resource/activity owners keep the actual claim and execution grants. */
public record GuardRecruitmentState(CanonicalOwnerId owner, Policy policy, long revision, long acceptedOfferSequence, long lastOperationSequence,
        Map<SubjectId, Appointment> appointments, Optional<Pending> pending, Optional<Settled> lastSettled,
        SecurityState security, Optional<NativeFact> lastNative, GuardRoutePatrolState routePatrols) {
    /** Initial recruitment-only value; persistence has no old-format recovery path. */
    public GuardRecruitmentState(CanonicalOwnerId owner, Policy policy, long revision, long acceptedOfferSequence, long lastOperationSequence,
            Map<SubjectId, Appointment> appointments, Optional<Pending> pending, Optional<Settled> lastSettled) {
        this(owner, policy, revision, acceptedOfferSequence, lastOperationSequence, appointments, pending, lastSettled, SecurityState.empty(), Optional.empty(), GuardRoutePatrolState.fresh(owner));
    }
    public GuardRecruitmentState(CanonicalOwnerId owner, Policy policy, long revision, long acceptedOfferSequence, long lastOperationSequence,
            Map<SubjectId, Appointment> appointments, Optional<Pending> pending, Optional<Settled> lastSettled,
            SecurityState security, Optional<NativeFact> lastNative) {
        this(owner, policy, revision, acceptedOfferSequence, lastOperationSequence, appointments, pending, lastSettled, security, lastNative,
                GuardRoutePatrolState.fresh(owner));
    }
    public record NativeFact(CommandId id, SecurityEvent fact, long tick) {
        public NativeFact { Objects.requireNonNull(id); Objects.requireNonNull(fact); if (tick < 0) throw new IllegalArgumentException("negative native security time"); }
    }
    public record Policy(int staffingLimit, int rangedPercent, int nightWatchPermille, boolean shifts) {
        public Policy(int staffingLimit, int rangedPercent) { this(staffingLimit, rangedPercent, 0, false); }
        public Policy {
            if (staffingLimit < 0 || staffingLimit > SimulationCapacity.MAX_RESIDENTS || rangedPercent < 0 || rangedPercent > 75
                    || nightWatchPermille < 0 || nightWatchPermille > 1_000 || !shifts && nightWatchPermille != 0)
                throw new IllegalArgumentException("guard staffing policy bound");
        }
        public static Policy of(FrontierRuleset rules) { 
            var rest = rules.residentLife().rest();
            return new Policy(GuardEquipment.staffingLimit(rules), rules.security().rangedGuardPercent(), rest.map(value -> value.nightWatchPermille()).orElse(0), rest.isPresent());
        }
        /** The shift that is short of its share once one more guard joins. */
        Optional<GuardShift> joining(java.util.Collection<Appointment> serving) {
            if (!shifts) return Optional.empty();
            long night = serving.stream().filter(value -> value.duty().shift().equals(Optional.of(GuardShift.NIGHT))).count();
            return Optional.of(night < (serving.size() + 1L) * nightWatchPermille / 1_000 ? GuardShift.NIGHT : GuardShift.DAY);
        }
        public int rangedTarget(int total) { return GuardEquipment.rangedTarget(rangedPercent, total); }
    }
    /** This reference is a loan obligation, never a second authoritative resource claim. */
    public record Appointment(GuardDuty duty, CanonicalOwnerId equipmentOwner, OwnerOperationId reservation,ShipmentEndpoint equipmentSource,
            Optional<EquipmentAttempt> equipmentTransfer, Optional<EquipmentCompletion> lastEquipment, Optional<Retirement> retirement, Optional<StoredDeath> storedDeath,
            Optional<StoredRecall> storedRecall,Optional<GuardStockService> stock,Optional<ReturnDisposal> returnDisposal) {
        public Appointment(GuardDuty duty,CanonicalOwnerId equipmentOwner,OwnerOperationId reservation,ShipmentEndpoint equipmentSource,
                Optional<EquipmentAttempt> equipmentTransfer,Optional<EquipmentCompletion> lastEquipment,Optional<Retirement> retirement,Optional<StoredDeath> storedDeath,
                Optional<StoredRecall> storedRecall,Optional<GuardStockService> stock) {
            this(duty,equipmentOwner,reservation,equipmentSource,equipmentTransfer,lastEquipment,retirement,storedDeath,storedRecall,stock,Optional.empty());
        }
        public Appointment(GuardDuty duty, CanonicalOwnerId equipmentOwner, OwnerOperationId reservation,ShipmentEndpoint equipmentSource,
                Optional<EquipmentAttempt> equipmentTransfer, Optional<EquipmentCompletion> lastEquipment, Optional<Retirement> retirement, Optional<StoredDeath> storedDeath) {
            this(duty, equipmentOwner, reservation,equipmentSource, equipmentTransfer, lastEquipment, retirement, storedDeath, Optional.empty(),Optional.empty());
        }
        public Appointment(GuardDuty duty, CanonicalOwnerId equipmentOwner, OwnerOperationId reservation,ShipmentEndpoint equipmentSource,
                Optional<EquipmentAttempt> equipmentTransfer,Optional<EquipmentCompletion> lastEquipment,Optional<Retirement> retirement,Optional<StoredDeath> storedDeath,Optional<StoredRecall> storedRecall) {
            this(duty,equipmentOwner,reservation,equipmentSource,equipmentTransfer,lastEquipment,retirement,storedDeath,storedRecall,Optional.empty());
        }
        public Appointment(GuardDuty duty, CanonicalOwnerId equipmentOwner, OwnerOperationId reservation,ShipmentEndpoint equipmentSource) {
            this(duty, equipmentOwner, reservation,equipmentSource, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        }
        public Appointment {
            Objects.requireNonNull(duty); Objects.requireNonNull(equipmentOwner); Objects.requireNonNull(reservation);
            Objects.requireNonNull(equipmentTransfer); Objects.requireNonNull(lastEquipment); Objects.requireNonNull(retirement); Objects.requireNonNull(storedDeath);
            Objects.requireNonNull(storedRecall);Objects.requireNonNull(returnDisposal);
            returnDisposal.ifPresent(disposal->{
                var request=disposal.request();
                if(duty.phase()!=GuardDuty.Phase.RETURNING || equipmentTransfer.isPresent() || retirement.isPresent() || storedDeath.isPresent() || storedRecall.isPresent()
                        || !request.target().equals(equipmentOwner) || !request.reservation().equals(reservation) || !request.actuation().execution().equals(duty.execution())
                        || !disposal.release().activity().execution().equals(duty.execution()) || stock.filter(value->!value.closed()).isPresent())
                    throw new IllegalArgumentException("return disposal lost its exclusive returning borrower");
            });
            Objects.requireNonNull(equipmentSource);Objects.requireNonNull(stock);
            if(!equipmentSource.settlementId().equals(duty.home()) || (duty.method()==CombatMethod.CROSSBOW)!=stock.isPresent())
                throw new IllegalArgumentException("guard appointment lost its original equipment source or explicit stock protocol");
            stock.ifPresent(value->{
                if(!value.access().activity().execution().equals(duty.execution()) || !value.access().operation().producer().equals(reservation.producer())
                        || !value.access().client().equals(new CanonicalOwnerId(equipmentOwner.world(),CanonicalOwnerId.Kind.COMBAT,duty.id())))
                    throw new IllegalArgumentException("guard stock protocol has another controller, duty or execution");
                if((retirement.isPresent() || storedRecall.isPresent() || storedDeath.isPresent()) && !value.closed())throw new IllegalArgumentException("guard retirement precedes stock access closure");
                value.supply().ifPresent(supply->{
                    if(supply.method()!=duty.method() || !supply.execution().equals(duty.execution())
                            || duty.phase()!=GuardDuty.Phase.RESUPPLYING && duty.phase()!=GuardDuty.Phase.RETURNING)
                        throw new IllegalArgumentException("guard supply has another active duty phase");
                });
            });
            storedRecall.ifPresent(waiting -> {
                var release = waiting.release();
                if (duty.phase() != GuardDuty.Phase.RETURNING || equipmentTransfer.isPresent() || retirement.isPresent() || storedDeath.isPresent()
                        || !release.loan().target().equals(equipmentOwner) || !release.loan().reservation().equals(reservation)
                        || !release.activity().target().equals(new CanonicalOwnerId(equipmentOwner.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, duty.execution().actorId()))
                        || !release.activity().execution().equals(duty.execution()))
                    throw new IllegalArgumentException("unissued recall lost its exact stored loan and resident release");
            });
            if (equipmentOwner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !equipmentOwner.subject().equals(duty.weapon())
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE
                    || !reservation.producer().equals(new CanonicalOwnerId(equipmentOwner.world(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, duty.home())))
                throw new IllegalArgumentException("guard appointment lost its exact resource-side loan");
            equipmentTransfer.ifPresent(attempt -> {
                var request = attempt.request();
                if (!request.target().equals(equipmentOwner) || !request.reservation().equals(reservation)
                        || !request.actuation().execution().equals(duty.execution()) || !request.endpoint().equals(duty.source())
                        || attempt.dutyRevision() != (request.visit().direction() == ActorContainerItemOrder.Direction.TAKE
                            ? duty.revision() : duty.revision() - 1)
                        || (request.visit().direction() == ActorContainerItemOrder.Direction.TAKE
                            ? duty.phase() != GuardDuty.Phase.EQUIPPING : duty.phase() != GuardDuty.Phase.RETURNING))
                    throw new IllegalArgumentException("guard transfer lost its exact equipment, execution or visit");
            });
            retirement.ifPresent(waiting -> {
                if (duty.phase() != GuardDuty.Phase.RETURNING || equipmentTransfer.isPresent()
                        || !waiting.loan().target().equals(equipmentOwner) || !waiting.loan().reservation().equals(reservation)
                        || !waiting.activity().target().subject().equals(duty.execution().actorId())
                        || !waiting.activity().execution().equals(duty.execution())
                        || lastEquipment.flatMap(EquipmentCompletion::closed).filter(closed -> closed.observed().outcome() == ExactEquipmentChange.Outcome.APPLIED
                            && closed.observed().transfer().visit().direction() == ActorContainerItemOrder.Direction.PLACE).isEmpty())
                    throw new IllegalArgumentException("guard retirement lost its actual returned item or exact execution");
            });
            storedDeath.ifPresent(waiting -> {
                if (equipmentTransfer.isPresent() || retirement.isPresent() || !waiting.loan().target().equals(equipmentOwner)
                        || !waiting.loan().reservation().equals(reservation) || !waiting.death().target().world().equals(equipmentOwner.world())
                        || !waiting.death().body().actorId().equals(duty.execution().actorId()))
                    throw new IllegalArgumentException("stored equipment death lost its exact dead borrower and loan");
            });
            lastEquipment.ifPresent(done -> {
                if (!done.attempt().request().target().equals(equipmentOwner) || !done.attempt().request().reservation().equals(reservation)
                        || !done.attempt().request().actuation().execution().actorId().equals(duty.execution().actorId())
                        || !done.attempt().request().actuation().execution().activityOwnerId().equals(duty.id())
                        || done.attempt().dutyRevision() >= duty.revision())
                    throw new IllegalArgumentException("guard equipment completion lost its loan");
            });
        }
    }
    public record ReturnDisposal(EquipmentActorDrop.Prepared request,Retirement release) {
        public ReturnDisposal {
            Objects.requireNonNull(request);Objects.requireNonNull(release);
            if(request.operation().sequence()>Long.MAX_VALUE-2 || release.phase()!=RetirementPhase.RELEASING_LOAN
                    || !release.loan().target().equals(request.target()) || !release.loan().reservation().equals(request.reservation())
                    || !release.loan().operation().producer().equals(request.operation().producer())
                    || release.loan().operation().sequence()!=request.operation().sequence()+1
                    || release.activity().operation().sequence()!=request.operation().sequence()+2)
                throw new IllegalArgumentException("return disposal lost its exact successor releases");
        }
    }
    public GuardRecruitmentState returnDisposalOpened(SubjectId dutyId,long dutyRevision,EquipmentActorDrop.Prepared request) {
        var appointment=appointments.get(dutyId);
        if(appointment==null || appointment.duty().revision()!=dutyRevision || appointment.duty().phase()!=GuardDuty.Phase.RETURNING
                || appointment.returnDisposal().isPresent() || appointment.equipmentTransfer().isPresent() || appointment.retirement().isPresent()
                || appointment.storedRecall().isPresent() || appointment.storedDeath().isPresent() || !request.operation().producer().equals(owner)
                || lastOperationSequence>Long.MAX_VALUE-3 || request.operation().sequence()!=lastOperationSequence+1)
            throw new IllegalArgumentException("return disposal lost its returning appointment or next operation");
        requireStockReleased(appointment);
        var loan=new ExactEquipmentChange.Release(appointment.equipmentOwner(),new OwnerOperationId(owner,OwnerOperationId.Kind.EQUIPMENT_RELEASE,request.operation().sequence()+1),appointment.reservation());
        var activity=new ResidentAuthorityChange.Release(new CanonicalOwnerId(owner.world(),CanonicalOwnerId.Kind.ACTOR_EXECUTION,appointment.duty().execution().actorId()),
                new OwnerOperationId(owner,OwnerOperationId.Kind.ACTIVITY_RELEASE,request.operation().sequence()+2),appointment.duty().execution().generation(),appointment.duty().execution());
        var disposal=new ReturnDisposal(request,new Retirement(loan,activity,RetirementPhase.RELEASING_LOAN));
        var next=new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId,new Appointment(appointment.duty(),appointment.equipmentOwner(),appointment.reservation(),appointment.equipmentSource(),Optional.empty(),appointment.lastEquipment(),
                Optional.empty(),Optional.empty(),Optional.empty(),appointment.stock(),Optional.of(disposal)));
        return new GuardRecruitmentState(owner,policy,Math.incrementExact(revision),acceptedOfferSequence,activity.operation().sequence(),next,pending,lastSettled,security,lastNative,routePatrols);
    }
    public GuardRecruitmentState returnDisposalFinished(SubjectId dutyId,EquipmentActorDrop.Prepared request,Optional<EquipmentActorDrop.Closed> closed) {
        var appointment=appointments.get(dutyId);
        var disposal=appointment==null?null:appointment.returnDisposal().filter(value->value.request().equals(request)).orElse(null);
        if(disposal==null || closed.filter(value->!value.observed().request().equals(request)).isPresent())
            throw new IllegalArgumentException("return disposal outcome lost its retained preparation");
        var release=closed.filter(value->value.observed().outcome()==ExactEquipmentChange.Outcome.APPLIED).map(ignored->new StoredRecall(disposal.release()));
        var next=new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId,new Appointment(appointment.duty(),appointment.equipmentOwner(),appointment.reservation(),appointment.equipmentSource(),Optional.empty(),appointment.lastEquipment(),
                Optional.empty(),Optional.empty(),release,appointment.stock(),Optional.empty()));
        return next(next,pending,lastSettled);
    }
    public record EquipmentAttempt(long dutyRevision, ExactEquipmentChange.Transfer request, Optional<Retirement> afterReturn) {
        public EquipmentAttempt {
            Objects.requireNonNull(request); Objects.requireNonNull(afterReturn);
            if (dutyRevision < 1 || (request.visit().direction() == ActorContainerItemOrder.Direction.PLACE) != afterReturn.isPresent())
                throw new IllegalArgumentException("equipment visit lacks its revision or retained return releases");
            afterReturn.ifPresent(waiting -> {
                if (waiting.phase() != RetirementPhase.RELEASING_LOAN || !waiting.loan().target().equals(request.target())
                        || !waiting.loan().reservation().equals(request.reservation()) || !waiting.activity().execution().equals(request.actuation().execution())
                        || request.operation().sequence() == Long.MAX_VALUE || waiting.loan().operation().sequence() != request.operation().sequence() + 1)
                    throw new IllegalArgumentException("equipment return lost its reserved successor operations");
            });
        }
    }
    /** A dead resident has no activity to release; its still-stored resource claim needs its own acknowledgement. */
    public record StoredDeath(ResidentDeathNotice death, ExactEquipmentChange.Release loan) {
        public StoredDeath { Objects.requireNonNull(death); Objects.requireNonNull(loan);
            if (!death.target().world().equals(loan.target().world())) throw new IllegalArgumentException("foreign death loan release"); }
    }
    /** No physical return is claimed: this retained release is for an unissued, positively stored loan. */
    public record StoredRecall(Retirement release) {
        public StoredRecall {
            Objects.requireNonNull(release);
            if (release.phase() == RetirementPhase.CLEARING_SERVICE || release.exit().isPresent())
                throw new IllegalArgumentException("unissued loan cannot claim a post-return service exit");
        }
    }
    public enum ReleaseOrigin { RETURNED_ITEM, UNISSUED_STOCK }
    public enum EquipmentResult { REFUSED, PHYSICAL_CLOSED }
    /** Retained peer proof, never another canonical item/custody value. */
    public record EquipmentCompletion(EquipmentAttempt attempt, EquipmentResult result, Optional<ExactEquipmentChange.Closed> closed) {
        public EquipmentCompletion {
            Objects.requireNonNull(attempt); Objects.requireNonNull(result); Objects.requireNonNull(closed);
            if ((result == EquipmentResult.PHYSICAL_CLOSED) != closed.isPresent()
                    || closed.filter(value -> !value.observed().transfer().equals(attempt.request())).isPresent())
                throw new IllegalArgumentException("guard completion lacks its exact native closure or explicit peer refusal");
        }
    }
    public record ServiceExit(ServiceAccessBoundary boundary, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order) {
        public ServiceExit {
            Objects.requireNonNull(boundary); Objects.requireNonNull(order);
            if (order.capability() != TraversalCapability.PEDESTRIAN
                    || order.arrivalPolicy() != io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION
                    || order.legalStations().stream().anyMatch(surface -> boundary.occupied(surface.standingBody())))
                throw new IllegalArgumentException("service exit retains an occupied destination");
        }
    }
    public enum RetirementPhase { RELEASING_LOAN, CLEARING_SERVICE, RELEASING_ACTIVITY, CHECKPOINTING, WAITING_PHYSICAL }
    public record Retirement(ExactEquipmentChange.Release loan, ResidentAuthorityChange.Release activity, RetirementPhase phase, Optional<ServiceExit> exit) {
        public Retirement(ExactEquipmentChange.Release loan, ResidentAuthorityChange.Release activity, RetirementPhase phase) {
            this(loan, activity, phase, Optional.empty());
        }
        public Retirement {
            Objects.requireNonNull(loan); Objects.requireNonNull(activity); Objects.requireNonNull(phase); Objects.requireNonNull(exit);
            if (!loan.operation().producer().equals(activity.operation().producer())
                    || !loan.target().world().equals(activity.target().world()) || !loan.target().world().equals(loan.operation().producer().world())
                    || loan.operation().sequence() == Long.MAX_VALUE
                    || activity.operation().sequence() != loan.operation().sequence() + 1)
                throw new IllegalArgumentException("guard retirement lost its exact retained release operations");
            exit.ifPresent(value -> {
                if (!value.order().actorId().equals(activity.execution().actorId()) || !value.order().ownerId().equals(activity.execution().activityOwnerId())
                        || value.order().goalRevision() < activity.operation().sequence() || phase == RetirementPhase.RELEASING_LOAN)
                    throw new IllegalArgumentException("guard exit lost its exact retained activity release");
            });
        }
        public Retirement withPhase(RetirementPhase next) { return new Retirement(loan, activity, next, exit); }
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
        Objects.requireNonNull(security); Objects.requireNonNull(lastNative); Objects.requireNonNull(routePatrols);
        if (!routePatrols.owner().equals(owner)) throw new IllegalArgumentException("foreign route inspection owner");
        var ownedAppointments = appointments;
        if (security.contacts().keySet().stream().anyMatch(key -> !key.home().equals(owner.subject()))
                || security.hostility().keySet().stream().anyMatch(key -> !key.home().equals(owner.subject()))
                || security.responses().keySet().stream().anyMatch(duty -> !ownedAppointments.containsKey(duty)))
            throw new IllegalArgumentException("security owner contains foreign-home facts or an absent appointment");
        Objects.requireNonNull(owner); Objects.requireNonNull(policy); appointments = Map.copyOf(appointments); Objects.requireNonNull(pending); Objects.requireNonNull(lastSettled);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY || revision < 0 || acceptedOfferSequence < 0 || lastOperationSequence < 0
                || appointments.size() + (pending.isPresent() ? 1 : 0) > policy.staffingLimit())
            throw new IllegalArgumentException("guard recruitment exceeds its declared owner or staffing capacity");
        var residents = new java.util.HashSet<SubjectId>(); var items = new java.util.HashSet<SubjectId>();
        for (var entry : appointments.entrySet()) {
            var duty = entry.getValue().duty();
            if (!entry.getKey().equals(duty.id()) || !duty.home().equals(owner.subject()) || !entry.getValue().equipmentOwner().world().equals(owner.world())
                    || entry.getValue().reservation().sequence() > lastOperationSequence
                    || entry.getValue().equipmentTransfer().filter(attempt -> attempt.afterReturn().map(waiting -> waiting.activity().operation().sequence())
                        .orElse(attempt.request().operation().sequence()) > lastOperationSequence).isPresent()
                    || entry.getValue().lastEquipment().filter(done -> done.attempt().afterReturn().map(waiting -> waiting.activity().operation().sequence())
                        .orElse(done.attempt().request().operation().sequence()) > lastOperationSequence).isPresent()
                    || entry.getValue().returnDisposal().filter(value->value.release().activity().operation().sequence()>lastOperationSequence).isPresent()
                    || entry.getValue().retirement().filter(waiting -> waiting.activity().operation().sequence() > lastOperationSequence).isPresent()
                    || entry.getValue().storedDeath().filter(waiting -> waiting.loan().operation().sequence() > lastOperationSequence).isPresent()
                    || entry.getValue().storedRecall().filter(waiting -> waiting.release().activity().operation().sequence() > lastOperationSequence).isPresent()
                    || entry.getValue().stock().filter(stock->stock.access().operation().sequence()>lastOperationSequence
                        || stock.release().filter(release->release.operation().sequence()>lastOperationSequence).isPresent()
                        || stock.transfer().filter(transfer->transfer.operation().sequence()>lastOperationSequence).isPresent()
                        || stock.lastTransfer().filter(done->done.request().operation().sequence()>lastOperationSequence).isPresent()).isPresent()
                    || !residents.add(duty.execution().actorId()) || !items.add(duty.weapon()))
                throw new IllegalArgumentException("guard appointments share a resident/item or name another home");
        }
        pending.ifPresent(attempt -> {
            if (!attempt.offer().target().equals(owner) || attempt.offer().operation().sequence() != acceptedOfferSequence
                    || attempt.release().operation().sequence() > lastOperationSequence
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
                || lastOperationSequence > Long.MAX_VALUE - (offer.stockOwner().isPresent()?4:3) || offer.expectedGeneration() == Long.MAX_VALUE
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
                Optional.of(new Pending(offer, reserve, acquire, release, Phase.RESERVING)), lastSettled, security, lastNative, routePatrols);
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
                GuardDuty.Phase.EQUIPPING, 1, proposal.method(), Optional.empty(), policy.joining(appointments.values()));
        long operation=lastOperationSequence;
        Optional<GuardStockService> stock=Optional.empty();
        if(proposal.stockOwner().isPresent()) {
            var access=new ResourceStockChange.Borrow(proposal.stockOwner().orElseThrow(),new OwnerOperationId(owner,OwnerOperationId.Kind.RESOURCE_BORROW,Math.incrementExact(operation)),
                    new CanonicalOwnerId(owner.world(),CanonicalOwnerId.Kind.COMBAT,duty.id()),new ResidentAuthorityState.Grant(attempt.acquire(),execution));
            stock=Optional.of(GuardStockService.acquiring(access));operation=access.operation().sequence();
        }
        var next = new java.util.LinkedHashMap<>(appointments); next.put(duty.id(), new Appointment(duty, proposal.equipmentOwner(), attempt.reserve().operation(),proposal.source(),
                Optional.empty(),Optional.empty(),Optional.empty(),Optional.empty(),Optional.empty(),stock));
        return new GuardRecruitmentState(owner,policy,Math.incrementExact(revision),acceptedOfferSequence,operation,next,Optional.empty(),Optional.of(new Settled(proposal,true)),security,lastNative,routePatrols);
    }
    private Appointment stockAppointment(SubjectId duty) {
        var appointment=appointments.get(duty);
        if(appointment==null || appointment.stock().isEmpty())throw new IllegalArgumentException("guard has no declared stock participant");
        return appointment;
    }
    private GuardRecruitmentState stockUpdated(Appointment before,GuardDuty duty,GuardStockService stock,long operation) {
        if(!before.equals(appointments.get(duty.id())) || operation<lastOperationSequence)throw new IllegalArgumentException("guard stock update changed its appointment/counter");
        var next=new java.util.LinkedHashMap<>(appointments);
        next.put(duty.id(),new Appointment(duty,before.equipmentOwner(),before.reservation(),before.equipmentSource(),before.equipmentTransfer(),
                before.lastEquipment(),before.retirement(),before.storedDeath(),before.storedRecall(),Optional.of(stock),before.returnDisposal()));
        return new GuardRecruitmentState(owner,policy,Math.incrementExact(revision),acceptedOfferSequence,operation,next,pending,lastSettled,security,lastNative,routePatrols);
    }
    public GuardRecruitmentState stockAccessObserved(SubjectId duty,ResourceStockChange.Borrow expected,boolean accepted) {
        var before=stockAppointment(duty);var stock=before.stock().orElseThrow();
        if(!stock.access().equals(expected))throw new IllegalArgumentException("stock access outcome belongs to another admitted request");
        return stockUpdated(before,before.duty(),stock.acquired(accepted),lastOperationSequence);
    }
    public GuardRecruitmentState stockReleaseOpened(SubjectId duty,ResourceStockChange.Release request,Optional<ResidentDeathNotice> death) {
        var before=stockAppointment(duty);var stock=before.stock().orElseThrow();
        if(death.filter(value->!value.target().equals(stock.access().activity().request().target())).isPresent())
            throw new IllegalArgumentException("stock release has another resident's death notice");
        if(!request.access().equals(stock.access()) || !request.operation().producer().equals(owner)
                || lastOperationSequence==Long.MAX_VALUE || request.operation().sequence()!=lastOperationSequence+1
                || before.duty().phase()!=GuardDuty.Phase.RETURNING && before.duty().phase()!=GuardDuty.Phase.EQUIPPING && death.isEmpty())
            throw new IllegalArgumentException("stock release lost its next exact role operation or leaving/dead guard");
        return stockUpdated(before,before.duty(),stock.releasing(request),request.operation().sequence());
    }
    public GuardRecruitmentState stockReleaseObserved(SubjectId duty,ResourceStockChange.Release expected) {
        var before=stockAppointment(duty);
        return stockUpdated(before,before.duty(),before.stock().orElseThrow().released(expected),lastOperationSequence);
    }
    /** Suspend a retained task; its weapon loan and carried quantities remain owned. */
    public GuardRecruitmentState suspendStock(SubjectId duty, ResidentAuthorityChange.Acquire suspension) {
        var before = stockAppointment(duty);
        if (suspension.admission() != ResidentAuthorityChange.Admission.SUSPEND
                || !suspension.target().equals(new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, before.duty().execution().actorId()))
                || !suspension.predecessor().equals(Optional.of(before.duty().execution()))
                || suspension.expectedGeneration() != before.duty().execution().generation())
            throw new IllegalArgumentException("guard stock suspension lost its exact predecessor");
        var stock = before.stock().orElseThrow();
        var release = new ResourceStockChange.Release(stock.access().target(), new OwnerOperationId(owner,
                OwnerOperationId.Kind.RESOURCE_RELEASE, Math.incrementExact(lastOperationSequence)), stock.access());
        return stockUpdated(before, before.duty(), stock.releasing(release), release.operation().sequence());
    }
    public GuardRecruitmentState resumed(SubjectId duty, ResidentAuthorityState.Grant grant) {
        var before = appointments.get(duty);
        if (before == null || !grant.controller().equals(owner) || grant.request().admission() != ResidentAuthorityChange.Admission.RESUME
                || !grant.request().target().equals(new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, before.duty().execution().actorId()))
                || !grant.request().continuation().equals(Optional.of(before.duty().execution()))
                || before.equipmentTransfer().isPresent() || before.retirement().isPresent() || before.storedDeath().isPresent()
                || before.storedRecall().isPresent() || before.returnDisposal().isPresent() || before.stock().filter(value -> !value.closed()).isPresent())
            throw new IllegalArgumentException("guard resumption precedes its exact handoff closure");
        var previous = before.duty();
        var nextDuty = (previous.phase() == GuardDuty.Phase.RESUPPLYING ? previous.resupplied() : previous).resumed(grant.execution());
        long operation = lastOperationSequence;
        Optional<GuardStockService> stock = Optional.empty();
        if (before.stock().isPresent()) {
            var old = before.stock().orElseThrow().access();
            var access = new ResourceStockChange.Borrow(old.target(), new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_BORROW,
                    Math.incrementExact(operation)), old.client(), grant);
            stock = Optional.of(GuardStockService.acquiring(access)); operation = access.operation().sequence();
        }
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(duty, new Appointment(nextDuty, before.equipmentOwner(), before.reservation(), before.equipmentSource(),
                Optional.empty(), before.lastEquipment(), Optional.empty(), Optional.empty(), Optional.empty(), stock));
        var inspections = routePatrols;
        var grouped = inspections.patrol().filter(value -> value.patrol().active() && value.member(previous.execution()));
        if (grouped.isPresent()) inspections = inspections.updated(grouped.orElseThrow(), grouped.orElseThrow().resumed(previous.execution(), grant.execution()));
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, operation, next, pending, lastSettled, security, lastNative, inspections);
    }
    public GuardRecruitmentState supplySelected(SubjectId duty,long dutyRevision,io.farfrontier.palemirror.frontier.v3.model.combat.RangedSupply supply,ShipmentEndpoint endpoint) {
        var before=stockAppointment(duty);var current=before.duty();
        if(current.revision()!=dutyRevision || current.phase()!=GuardDuty.Phase.ON_DUTY || before.equipmentTransfer().isPresent()
                || before.retirement().isPresent() || before.storedRecall().isPresent() || before.storedDeath().isPresent()
                || supply.order().goalOrdinal()!=GuardDuty.Phase.RESUPPLYING.wireTag() || supply.order().goalRevision()!=dutyRevision+1
                || !endpoint.containerId().equals(supply.order().containerEndpoint().containerId()) || !endpoint.station().equals(supply.order().station())
                || !endpoint.settlementId().equals(current.home()) || !((ActorContainerItemOrder.Portion.Fungible)supply.order().portion()).sourceCustody().equals(endpoint.custody()))
            throw new IllegalArgumentException("ammunition plan lost its exact duty revision or declared source endpoint");
        return stockUpdated(before,current.resupplying(endpoint),before.stock().orElseThrow().selected(supply),lastOperationSequence);
    }
    public GuardRecruitmentState supplyPrepared(SubjectId duty,long dutyRevision,ResourceStockChange.Transfer request) {
        var before=stockAppointment(duty);
        if(before.duty().revision()!=dutyRevision || before.duty().phase()!=GuardDuty.Phase.RESUPPLYING || !request.operation().producer().equals(owner)
                || lastOperationSequence==Long.MAX_VALUE || request.operation().sequence()!=lastOperationSequence+1)
            throw new IllegalArgumentException("ammunition transfer has another duty revision/phase");
        return stockUpdated(before,before.duty(),before.stock().orElseThrow().prepared(request),request.operation().sequence());
    }
    public GuardRecruitmentState supplyFinished(SubjectId duty,ResourceStockChange.Transfer expected,Optional<ResourceStockChange.Closed> closed) {
        var before=stockAppointment(duty);var current=before.duty();
        if(current.phase()!=GuardDuty.Phase.RESUPPLYING && current.phase()!=GuardDuty.Phase.RETURNING)
            throw new IllegalArgumentException("ammunition result belongs to an inactive visit");
        return stockUpdated(before,current.phase()==GuardDuty.Phase.RESUPPLYING?current.resupplied():current,before.stock().orElseThrow().finished(expected,closed),lastOperationSequence);
    }
    public GuardRecruitmentState supplyCancelled(SubjectId duty,long dutyRevision,io.farfrontier.palemirror.frontier.v3.model.combat.RangedSupply expected) {
        var before=stockAppointment(duty);
        if(before.duty().revision()!=dutyRevision || before.duty().phase()!=GuardDuty.Phase.RESUPPLYING)
            throw new IllegalArgumentException("ammunition cancellation lost its exact current visit");
        return stockUpdated(before,before.duty().resupplied(),before.stock().orElseThrow().cancelled(expected),lastOperationSequence);
    }
    public GuardRecruitmentState equipmentOpened(long dutyRevision, ExactEquipmentChange.Transfer request) {
        var dutyId = request.actuation().execution().activityOwnerId();
        var appointment = appointments.get(dutyId);
        if(appointment!=null && appointment.stock().filter(stock->request.visit().direction()==ActorContainerItemOrder.Direction.TAKE
                ? stock.phase()!=GuardStockService.Phase.ACTIVE:!stock.closed()).isPresent())
            throw new IllegalArgumentException("guard equipment visit precedes its required stock access transition");
        if (appointment == null || appointment.duty().revision() != dutyRevision || appointment.equipmentTransfer().isPresent()
                || appointment.retirement().isPresent() || appointment.storedDeath().isPresent() || appointment.returnDisposal().isPresent() || appointment.storedRecall().isPresent()
                || !request.operation().producer().equals(owner) || lastOperationSequence == Long.MAX_VALUE
                || request.operation().sequence() != lastOperationSequence + 1 || !request.target().equals(appointment.equipmentOwner())
                || !request.reservation().equals(appointment.reservation()) || !request.actuation().execution().equals(appointment.duty().execution()))
            throw new IllegalArgumentException("guard transfer lost its appointment, retained loan or next producer operation");
        var duty = appointment.duty();
        boolean taking = request.visit().direction() == ActorContainerItemOrder.Direction.TAKE;
        if (taking ? duty.phase() != GuardDuty.Phase.EQUIPPING || !request.endpoint().equals(duty.source())
                : duty.phase() != GuardDuty.Phase.ON_DUTY && duty.phase() != GuardDuty.Phase.RETURNING)
            throw new IllegalArgumentException("guard cannot perform this equipment transition from its current phase");
        Optional<Retirement> afterReturn = Optional.empty(); long operation = request.operation().sequence();
        if (!taking) {
            duty = duty.returning(request.endpoint());
            if (operation > Long.MAX_VALUE - 2) throw new IllegalArgumentException("guard release operation capacity exhausted");
            var loan = new ExactEquipmentChange.Release(appointment.equipmentOwner(),
                    new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RELEASE, operation + 1), appointment.reservation());
            var activity = new ResidentAuthorityChange.Release(new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, duty.execution().actorId()),
                    new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_RELEASE, operation + 2), duty.execution().generation(), duty.execution());
            afterReturn = Optional.of(new Retirement(loan, activity, RetirementPhase.RELEASING_LOAN)); operation += 2;
        }
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(duty, appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                Optional.of(new EquipmentAttempt(dutyRevision, request, afterReturn)), appointment.lastEquipment(), Optional.empty(), Optional.empty(), Optional.empty(), appointment.stock()));
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, operation, next, pending, lastSettled, security, lastNative, routePatrols);
    }
    public GuardRecruitmentState equipmentRefused(ExactEquipmentChange.Transfer request) {
        return equipmentFinished(request, Optional.empty());
    }
    public GuardRecruitmentState equipmentSettled(ExactEquipmentChange.Closed closed) {
        if (!(closed.observed().transfer() instanceof ExactEquipmentChange.Transfer request))
            throw new IllegalArgumentException("guard equipment closure lacks its native actor transfer");
        return equipmentFinished(request, Optional.of(closed));
    }
    /** A weapon handed over far from every player. The item's own owner has already moved it, so this only follows its
     * closed receipt: a pickup starts the duty, a return opens the ordinary release of a stored loan. */
    public GuardRecruitmentState coldHandled(SubjectId dutyId, ColdEquipmentUse.Closed closed) {
        if (!coldHandover(dutyId, closed)) throw new IllegalArgumentException("unseen weapon handover lost its exact appointment, loan or outcome");
        var appointment = appointments.get(dutyId); var duty = appointment.duty();
        // The item has accepted this sequence from us, so a later loan operation must follow it.
        long operation = Math.max(lastOperationSequence, closed.request().operation().sequence());
        Optional<StoredRecall> release = Optional.empty();
        if (taking(closed)) duty = duty.equipped();
        else {
            if (operation > Long.MAX_VALUE - 2) throw new IllegalArgumentException("guard release operation capacity exhausted");
            release = Optional.of(new StoredRecall(new Retirement(new ExactEquipmentChange.Release(appointment.equipmentOwner(),
                        new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RELEASE, operation + 1), appointment.reservation()),
                    new ResidentAuthorityChange.Release(new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, duty.execution().actorId()),
                        new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_RELEASE, operation + 2), duty.execution().generation(), duty.execution()),
                    RetirementPhase.RELEASING_LOAN)));
            operation += 2;
        }
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(duty, appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                Optional.empty(), appointment.lastEquipment(), Optional.empty(), Optional.empty(), release, appointment.stock()));
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, operation, next, pending, lastSettled, security, lastNative, routePatrols);
    }
    public boolean coldHandover(SubjectId dutyId, ColdEquipmentUse.Closed closed) {
        var appointment = appointments.get(dutyId); var request = closed.request();
        return appointment != null && closed.applied() && awaitingHandover(appointment).equals(Optional.of(request.source().direction()))
                && request.operation().producer().equals(owner) && request.target().equals(appointment.equipmentOwner())
                && request.reservation().equals(appointment.reservation()) && request.activity().execution().equals(appointment.duty().execution())
                && request.source().endpoint().equals(appointment.duty().source());
    }
    private static boolean taking(ColdEquipmentUse.Closed closed) { return closed.request().source().direction() == ActorContainerItemOrder.Direction.TAKE; }
    /** What this guard may do at the weapon chest now, if anything. A bowman's stock access opens before the pickup and closes before the return. */
    public static Optional<ActorContainerItemOrder.Direction> awaitingHandover(Appointment appointment) {
        if (appointment.equipmentTransfer().isPresent() || appointment.retirement().isPresent() || appointment.storedDeath().isPresent()
                || appointment.storedRecall().isPresent() || appointment.returnDisposal().isPresent()) return Optional.empty();
        return switch (appointment.duty().phase()) {
            case EQUIPPING -> appointment.stock().filter(stock -> stock.phase() != GuardStockService.Phase.ACTIVE).isPresent()
                    ? Optional.empty() : Optional.of(ActorContainerItemOrder.Direction.TAKE);
            case RETURNING -> appointment.stock().filter(stock -> !stock.closed()).isPresent()
                    ? Optional.empty() : Optional.of(ActorContainerItemOrder.Direction.PLACE);
            case ON_DUTY, RESUPPLYING -> Optional.empty();
        };
    }
    private GuardRecruitmentState equipmentFinished(ExactEquipmentChange.Transfer request, Optional<ExactEquipmentChange.Closed> closed) {
        var dutyId = request.actuation().execution().activityOwnerId();
        var appointment = appointments.get(dutyId);
        if (appointment == null || appointment.equipmentTransfer().filter(attempt -> attempt.request().equals(request)).isEmpty())
            throw new IllegalArgumentException("equipment result lost the exact outstanding guard attempt");
        var duty = appointment.duty();
        boolean equipped = request.visit().direction() == ActorContainerItemOrder.Direction.TAKE
                && closed.filter(value -> value.observed().outcome() == ExactEquipmentChange.Outcome.APPLIED).isPresent();
        var nextDuty = equipped ? duty.equipped() : new GuardDuty(duty.id(), duty.home(), duty.execution(), duty.weapon(), duty.source(),
                duty.phase(), Math.incrementExact(duty.revision()), duty.method(), duty.mission(), duty.shift());
        var completed = new EquipmentCompletion(appointment.equipmentTransfer().orElseThrow(),
                closed.isPresent() ? EquipmentResult.PHYSICAL_CLOSED : EquipmentResult.REFUSED, closed);
        var next = new java.util.LinkedHashMap<>(appointments);
        Optional<Retirement> retirement = Optional.empty();
        boolean returned = request.visit().direction() == ActorContainerItemOrder.Direction.PLACE
                && closed.filter(value -> value.observed().outcome() == ExactEquipmentChange.Outcome.APPLIED).isPresent();
        if (returned) retirement = appointment.equipmentTransfer().orElseThrow().afterReturn();
        next.put(dutyId, new Appointment(nextDuty, appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                Optional.empty(), Optional.of(completed), retirement, Optional.empty(), Optional.empty(), appointment.stock()));
        return next(next, pending, lastSettled);
    }
    public GuardRecruitmentState retirementAdvanced(io.farfrontier.palemirror.frontier.v3.api.SubjectId dutyId, Retirement expected, RetirementPhase phase) {
        var appointment = appointments.get(dutyId);
        if (appointment == null || !appointment.retirement().equals(Optional.of(expected))
                || !(expected.phase() == RetirementPhase.RELEASING_LOAN && (phase == RetirementPhase.RELEASING_ACTIVITY || phase == RetirementPhase.CLEARING_SERVICE)
                    || expected.phase() == RetirementPhase.RELEASING_ACTIVITY && phase == RetirementPhase.CHECKPOINTING
                    || expected.phase() == RetirementPhase.CHECKPOINTING && phase == RetirementPhase.WAITING_PHYSICAL))
            throw new IllegalArgumentException("guard release step lost its exact predecessor");
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(appointment.duty(), appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                appointment.equipmentTransfer(), appointment.lastEquipment(), Optional.of(expected.withPhase(phase)), appointment.storedDeath(), Optional.empty(), appointment.stock()));
        return next(next, pending, lastSettled);
    }
    public GuardRecruitmentState serviceExitPlanned(SubjectId dutyId, Retirement expected, ServiceExit exit) {
        var appointment = appointments.get(dutyId);
        if (appointment == null || !appointment.retirement().equals(Optional.of(expected))
                || expected.phase() != RetirementPhase.CLEARING_SERVICE
                || expected.exit().filter(previous -> previous.order().goalRevision() == Long.MAX_VALUE
                    || !previous.boundary().equals(exit.boundary())).isPresent())
            throw new IllegalArgumentException("service exit lost its retained return and release");
        long goalRevision = expected.exit().map(previous -> previous.order().goalRevision() + 1).orElse(expected.activity().operation().sequence());
        if (exit.order().goalRevision() != goalRevision) throw new IllegalArgumentException("service exit lost its next exact goal revision");
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(appointment.duty(), appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                appointment.equipmentTransfer(), appointment.lastEquipment(), Optional.of(new Retirement(expected.loan(), expected.activity(), expected.phase(), Optional.of(exit))), appointment.storedDeath(), Optional.empty(), appointment.stock()));
        return next(next, pending, lastSettled);
    }
    public GuardRecruitmentState serviceExitCleared(SubjectId dutyId, Retirement expected, ActorExecutionId execution, SurfaceAnchor observed) {
        var appointment = appointments.get(dutyId); var exit = expected.exit().orElse(null);
        if (appointment == null || !appointment.retirement().equals(Optional.of(expected)) || expected.phase() != RetirementPhase.CLEARING_SERVICE
                || exit == null || !appointment.duty().execution().equals(execution) || !exit.order().arrivedAt(observed)
                || !exit.boundary().cleared(observed.standingBody())) throw new IllegalArgumentException("service exit lacks its exact observed arrival");
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(appointment.duty(), appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                appointment.equipmentTransfer(), appointment.lastEquipment(), Optional.of(expected.withPhase(RetirementPhase.RELEASING_ACTIVITY)), appointment.storedDeath(), Optional.empty(), appointment.stock()));
        return next(next, pending, lastSettled);
    }
    private Appointment recallable(CanonicalOwnerId sponsor, long policyRevision, SubjectId dutyId, long dutyRevision, GuardDuty.Phase phase) {
        var appointment = appointments.get(dutyId);
        if (!sponsor.equals(new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, owner.subject())) || policyRevision < 0
                || appointment == null || appointment.duty().revision() != dutyRevision || appointment.duty().phase() != phase
                || appointment.equipmentTransfer().isPresent() || appointment.retirement().isPresent() || appointment.storedDeath().isPresent()
                || appointment.returnDisposal().isPresent() || appointment.storedRecall().isPresent() || security.response(dutyId).isPresent())
            throw new IllegalArgumentException("economic recall lost its exact peaceful appointment or sponsor");
        return appointment;
    }
    public GuardRecruitmentState returnSelected(CanonicalOwnerId sponsor, long policyRevision, SubjectId dutyId, long dutyRevision) {
        var before=appointments.get(dutyId);
        if(before==null || before.duty().phase()!=GuardDuty.Phase.ON_DUTY && before.duty().phase()!=GuardDuty.Phase.RESUPPLYING)
            throw new IllegalArgumentException("issued guard cannot be recalled from this phase");
        var appointment = recallable(sponsor, policyRevision, dutyId, dutyRevision, before.duty().phase());
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(appointment.duty().returning(appointment.equipmentSource()), appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                Optional.empty(), appointment.lastEquipment(), Optional.empty(), Optional.empty(), Optional.empty(), appointment.stock()));
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence,
                next, pending, lastSettled, security.retired(dutyId), lastNative, routePatrols);
    }
    public GuardRecruitmentState storedRecallOpened(CanonicalOwnerId sponsor, long policyRevision, SubjectId dutyId, long dutyRevision, StoredRecall waiting) {
        var appointment = recallable(sponsor, policyRevision, dutyId, dutyRevision, GuardDuty.Phase.EQUIPPING);
        requireStockReleased(appointment);
        var release = waiting.release();
        if (lastOperationSequence > Long.MAX_VALUE - 2 || release.phase() != RetirementPhase.RELEASING_LOAN
                || !release.loan().operation().producer().equals(owner) || release.loan().operation().sequence() != lastOperationSequence + 1)
            throw new IllegalArgumentException("unissued recall lacks its next exact release operations");
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(appointment.duty().returning(appointment.equipmentSource()), appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                Optional.empty(), appointment.lastEquipment(), Optional.empty(), Optional.empty(), Optional.of(waiting), appointment.stock()));
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, release.activity().operation().sequence(),
                next, pending, lastSettled, security.retired(dutyId), lastNative, routePatrols);
    }
    public GuardRecruitmentState storedRecallAdvanced(SubjectId dutyId, StoredRecall expected, RetirementPhase phase) {
        var appointment = appointments.get(dutyId); var release = expected.release();
        if (appointment == null || !appointment.storedRecall().equals(Optional.of(expected))
                || !(release.phase() == RetirementPhase.RELEASING_LOAN && phase == RetirementPhase.RELEASING_ACTIVITY
                    || release.phase() == RetirementPhase.RELEASING_ACTIVITY && phase == RetirementPhase.CHECKPOINTING
                    || release.phase() == RetirementPhase.CHECKPOINTING && phase == RetirementPhase.WAITING_PHYSICAL))
            throw new IllegalArgumentException("unissued recall lost its exact release predecessor");
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(appointment.duty(), appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                Optional.empty(), appointment.lastEquipment(), Optional.empty(), Optional.empty(), Optional.of(new StoredRecall(release.withPhase(phase))), appointment.stock()));
        return next(next, pending, lastSettled);
    }
    public GuardRecruitmentState storedRecallRetired(SubjectId dutyId, StoredRecall expected) {
        var appointment = appointments.get(dutyId);
        if (appointment == null || !appointment.storedRecall().equals(Optional.of(expected)) || expected.release().phase() == RetirementPhase.RELEASING_LOAN)
            throw new IllegalArgumentException("unissued recall cannot retire an unreleased or foreign loan");
        requireStockReleased(appointment);
        var next = new java.util.LinkedHashMap<>(appointments); next.remove(dutyId);
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence,
                next, pending, lastSettled, security.retired(dutyId), lastNative, routePatrols);
    }
    public GuardRecruitmentState retired(io.farfrontier.palemirror.frontier.v3.api.SubjectId dutyId, Retirement expected) {
        var appointment = appointments.get(dutyId);
        if (appointment == null || !appointment.retirement().equals(Optional.of(expected)) || expected.phase() == RetirementPhase.RELEASING_LOAN)
            throw new IllegalArgumentException("guard cannot retire before its resource loan is released");
        requireStockReleased(appointment);
        var next = new java.util.LinkedHashMap<>(appointments); next.remove(dutyId);
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence,
                next, pending, lastSettled, security.retired(dutyId), lastNative, routePatrols);
    }
    public GuardRecruitmentState storedDeathOpened(SubjectId dutyId, long dutyRevision, StoredDeath waiting) {
        var appointment = appointments.get(dutyId); var release = waiting.loan();
        if (appointment == null || appointment.duty().revision() != dutyRevision || appointment.equipmentTransfer().isPresent()
                || appointment.retirement().isPresent() || appointment.storedDeath().isPresent() || appointment.returnDisposal().isPresent() || appointment.storedRecall().isPresent()
                || !waiting.death().body().actorId().equals(appointment.duty().execution().actorId())
                || !release.target().equals(appointment.equipmentOwner()) || !release.reservation().equals(appointment.reservation())
                || !release.operation().producer().equals(owner) || lastOperationSequence == Long.MAX_VALUE || release.operation().sequence() != lastOperationSequence + 1)
            throw new IllegalArgumentException("stored death release lost its dead borrower, current appointment or exact next loan operation");
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(appointment.duty(), appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                appointment.equipmentTransfer(), appointment.lastEquipment(), appointment.retirement(), Optional.of(waiting), Optional.empty(), appointment.stock()));
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, release.operation().sequence(), next, pending, lastSettled, security, lastNative, routePatrols);
    }
    public GuardRecruitmentState storedDeathFinished(SubjectId dutyId, StoredDeath waiting) {
        var appointment = appointments.get(dutyId);
        if (appointment == null || !appointment.storedDeath().equals(Optional.of(waiting))) throw new IllegalArgumentException("stored death closure changed its loan obligation");
        requireStockReleased(appointment);
        var next = new java.util.LinkedHashMap<>(appointments); next.remove(dutyId);
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence, next, pending, lastSettled, security.retired(dutyId), lastNative, routePatrols);
    }
    public Appointment deadAppointment(SubjectId dutyId,ResidentDeathNotice death,EquipmentDeath.Closed equipment) {
        var appointment = appointments.get(dutyId); var request = equipment.observed().request();
        if (appointment == null || !death.target().world().equals(owner.world())
                || !death.body().equals(request.death().body()) || !death.target().subject().equals(appointment.duty().execution().actorId())
                || !request.target().equals(appointment.equipmentOwner()) || !request.reservation().equals(appointment.reservation())
                || !request.reservation().producer().equals(owner))
            throw new IllegalArgumentException("guard fatality lost its actual resident death and released exact resource loan");
        return appointment;
    }
    public GuardRecruitmentState died(SubjectId dutyId, ResidentDeathNotice death, EquipmentDeath.Closed equipment) {
        var appointment=deadAppointment(dutyId,death,equipment);
        requireStockReleased(appointment);
        var next = new java.util.LinkedHashMap<>(appointments); next.remove(dutyId);
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence,
                next, pending, lastSettled, security.retired(dutyId), lastNative, routePatrols);
    }
    private static void requireStockReleased(Appointment appointment) {
        if(appointment.stock().filter(stock->!stock.closed()).isPresent())throw new IllegalArgumentException("guard retirement cannot forget its stock access or unfinished effects");
    }
    public GuardRecruitmentState nativeObserved(NativeFact observation) {
        if (lastNative.equals(Optional.of(observation))) return this;
        var fact = observation.fact(); var next = security;
        if (fact instanceof SecurityEvent.Incident incident) {
            if (!incident.home().equals(owner.subject())) throw new IllegalArgumentException("foreign security incident");
            next = security.harmed(incident, observation.tick());
        } else if (fact instanceof SecurityEvent.ContactEnded ended) {
            if (!ended.home().equals(owner.subject())) throw new IllegalArgumentException("foreign contact end");
            var contact = security.contact(owner.subject(), ended.target());
            if (contact != null && contact.revision() == ended.expectedRevision()) next = security.contactEnded(new SecurityState.ContactKey(owner.subject(), ended.target()));
        } else throw new IllegalArgumentException("security native fact requires incident or terminal contact");
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence,
                appointments, pending, lastSettled, next, Optional.of(observation), routePatrols);
    }
    public GuardRecruitmentState sighted(ActorActuationId observer, CombatTarget target, BlockPosition position, BlockPosition observerPosition, long tick) {
        var appointment = appointments.get(observer.execution().activityOwnerId());
        if (appointment == null || !appointment.duty().execution().equals(observer.execution()) || appointment.duty().phase() != GuardDuty.Phase.ON_DUTY)
            throw new IllegalArgumentException("sighting lost its current guard appointment");
        var contact = security.contact(owner.subject(), target);
        if (contact != null && tick < contact.atTick()) throw new IllegalArgumentException("stale security sighting");
        var next = security.seen(new SecurityState.Contact(owner.subject(), target, position, tick, Math.incrementExact(security.observationRevision())), observer.execution().actorId(), observerPosition);
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence,
                appointments, pending, lastSettled, next, lastNative, routePatrols);
    }
    public GuardRecruitmentState responsesAllocated(GuardRecruitmentEvent.ResponsesAllocated event) {
        if (event.observationRevision() != security.observationRevision()) throw new IllegalArgumentException("response review lost its exact local knowledge");
        for (var entry : event.responses().entrySet()) {
            var appointment = appointments.get(entry.getKey()); var response = entry.getValue(); var contact = security.contacts().get(response.contact());
            if (!response.retains(contact, event.tick(), event.investigationTicks()) || response.assignedAt() > event.tick()
                    || !response.engagement().contains(new SurfaceAnchor(contact.position())) || appointment == null || !response.duty().equals(entry.getKey()) || !response.contact().home().equals(owner.subject())
                    || appointment.duty().phase() != GuardDuty.Phase.ON_DUTY || appointment.equipmentTransfer().isPresent()
                    || appointment.retirement().isPresent() || appointment.returnDisposal().isPresent() || appointment.storedRecall().isPresent() || appointment.storedDeath().isPresent())
                throw new IllegalArgumentException("response review lost an eligible local appointment");
        }
        var nextSecurity = security.allocated(owner.subject(), event.responses(), event.tick(), event.investigationTicks(), event.harmMemoryTicks());
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence,
                appointments, pending, lastSettled, nextSecurity, lastNative, routePatrols);
    }
    public GuardRecruitmentState mission(SubjectId dutyId, long expectedRevision, GuardMission mission, Optional<SecurityState.Response> response, long tick) {
        var appointment = appointments.get(dutyId);
        if (appointment == null || appointment.duty().revision() != expectedRevision || appointment.duty().phase() != GuardDuty.Phase.ON_DUTY
                || appointment.equipmentTransfer().isPresent()
                || appointment.retirement().isPresent() || appointment.storedDeath().isPresent() || appointment.returnDisposal().isPresent() || appointment.storedRecall().isPresent()
                || !mission.response().equals(response.map(value -> value.contact().target()))
                || response.filter(value -> !value.duty().equals(dutyId) || !value.contact().home().equals(owner.subject())
                    || !value.engagement().contains(mission.station()) || !security.contacts().containsKey(value.contact())).isPresent())
            throw new IllegalArgumentException("guard mission lost its current appointment or bounded contact");
        var assignments = new java.util.LinkedHashMap<>(security.responsesIn(owner.subject())); assignments.remove(dutyId);
        response.ifPresent(value -> assignments.put(dutyId, value));
        var nextSecurity = new SecurityState(security.hostility(), security.contacts(), assignments, security.observationRevision(), security.awareness());
        var next = new java.util.LinkedHashMap<>(appointments);
        next.put(dutyId, new Appointment(appointment.duty().withMission(mission), appointment.equipmentOwner(), appointment.reservation(), appointment.equipmentSource(),
                appointment.equipmentTransfer(), appointment.lastEquipment(), appointment.retirement(), appointment.storedDeath(), Optional.empty(), appointment.stock()));
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence,
                next, pending, lastSettled, nextSecurity, lastNative, routePatrols);
    }
    public GuardRecruitmentState routeObserved(TraversalTopology route, BlockPosition position, boolean blocked, long tick) {
        return withRoutePatrols(routePatrols.observed(route, position, blocked, tick));
    }
    public GuardRecruitmentState routeSelecting(GuardPatrolSelection selected) { return withRoutePatrols(routePatrols.selecting(selected)); }
    public GuardRecruitmentState routeSelectionFailed(GuardPatrolSelection selected, RoutePatrolBlockReason reason) {
        return withRoutePatrols(routePatrols.selectionFailed(selected, reason));
    }
    public GuardRecruitmentState routeStarted(GuardRoutePatrol selected) {
        return withRoutePatrols(routePatrols.started(selected, appointments));
    }
    public GuardRecruitmentState routeArrived(SubjectId id, long predecessor, SubjectId actor, SurfaceAnchor observed) {
        var current = requireRoutePatrol(id, predecessor);
        return withRoutePatrols(routePatrols.updated(current, current.arrived(predecessor, actor, observed)));
    }
    public GuardRecruitmentState routeMode(SubjectId id, long predecessor, GuardRoutePatrol.Mode mode) {
        var current = requireRoutePatrol(id, predecessor);
        boolean valid = switch (current.mode()) {
            case ACTIVE -> mode == GuardRoutePatrol.Mode.PAUSED;
            case PAUSED -> mode == GuardRoutePatrol.Mode.REJOINING;
            case REJOINING -> mode == GuardRoutePatrol.Mode.ACTIVE || mode == GuardRoutePatrol.Mode.PAUSED;
        };
        if (!valid) throw new IllegalArgumentException("group patrol mode skips its retained rejoin");
        return withRoutePatrols(routePatrols.updated(current, current.mode(mode)));
    }
    public GuardRecruitmentState routeEnded(SubjectId id, long predecessor, Optional<BlockPosition> obstruction, Optional<RoutePatrolBlockReason> blocked) {
        var current = requireRoutePatrol(id, predecessor);
        if (obstruction.isPresent() && blocked.isPresent()) throw new IllegalArgumentException("ambiguous patrol result");
        var next = obstruction.map(current.patrol()::confirm).orElseGet(() -> blocked.map(current.patrol()::block).orElseGet(current.patrol()::fail));
        return withRoutePatrols(routePatrols.updated(current, current.ended(next)));
    }
    private GuardRoutePatrol requireRoutePatrol(SubjectId id, long revision) {
        return routePatrols.patrol().filter(value -> value.patrol().active() && value.patrol().taskId().equals(id) && value.revision() == revision)
                .orElseThrow(() -> new IllegalArgumentException("stale group patrol operation"));
    }
    private GuardRecruitmentState withRoutePatrols(GuardRoutePatrolState next) {
        return next.equals(routePatrols) ? this : new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence,
                lastOperationSequence, appointments, pending, lastSettled, security, lastNative, next);
    }
    private Pending require(OwnerOperationId offer, Phase phase) {
        return pending.filter(attempt -> attempt.offer().operation().equals(offer) && attempt.phase() == phase)
                .orElseThrow(() -> new IllegalArgumentException("guard peer result lost its exact offer and waiting phase"));
    }
    private GuardRecruitmentState next(Map<SubjectId, Appointment> next, Optional<Pending> waiting, Optional<Settled> settled) {
        return new GuardRecruitmentState(owner, policy, Math.incrementExact(revision), acceptedOfferSequence, lastOperationSequence, next, waiting, settled, security, lastNative, routePatrols);
    }
}
