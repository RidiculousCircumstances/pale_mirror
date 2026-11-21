package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ClinicalOwnerState.*;

/** One bounded medical decision over immutable owner observations. No native calls or path searches. */
public final class ClinicalWorkReview {
    private ClinicalWorkReview() { }
    public record Person(ResidentAuthorityState authority, ActorBodyOwnerState body, Optional<ActorStationArrival> arrival,
            Optional<ActorColdTravel.Vacancy> vacancy) {
        public Person {
            Objects.requireNonNull(authority); Objects.requireNonNull(body); Objects.requireNonNull(arrival); Objects.requireNonNull(vacancy);
            if (!authority.owner().subject().equals(body.body().owner().subject()) || !authority.owner().world().equals(body.body().owner().world()))
                throw new IllegalArgumentException("clinical observation has another body");
            vacancy.ifPresent(value -> value.require(body.body()));
        }
        public boolean alive() { return authority.alive() && body.body().location().condition().status() == ActorLifeStatus.ALIVE; }
        public boolean active(Participant participant) { return alive() && authority.permitsActuation(participant.admission().successor()); }
        public boolean arrived(Participant participant, SurfaceAnchor station) {
            return active(participant) && body.travel().isEmpty() && body.body().location().supportingSurface().equals(station)
                    && (vacancy.isPresent() || arrival.filter(value -> value.matches(body, authority, station)).isPresent());
        }
    }
    public record Input(Map<SubjectId, Person> people, ResourceStockState stock, SettlementEconomyState economy,
            Optional<Session> offer, Optional<ResourceStockChange> stockAction, boolean stockUnavailable, Set<ResidentAuthorityChange> rejected, long tick) {
        public Input { people = Map.copyOf(people); rejected = Set.copyOf(rejected); Objects.requireNonNull(offer); Objects.requireNonNull(stockAction); if (tick < 0) throw new IllegalArgumentException("negative medical tick"); }
    }
    public static Optional<Changed> review(ClinicalOwnerState state, ClinicalRules rules, Input input) {
        if (!input.people().keySet().equals(state.residents()) || !input.stock().owner().world().equals(state.owner().world())
                || !input.stock().owner().subject().equals(state.owner().subject()) || !input.economy().owner().world().equals(state.owner().world())
                || !input.economy().owner().subject().equals(state.owner().subject())
                || input.people().entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().authority().owner().subject())
                    || !entry.getValue().authority().owner().world().equals(state.owner().world()))) return Optional.empty();
        long tick = input.tick(); var wounds = new HashMap<>(state.wounds()); var recoveries = new HashMap<>(state.recovery());
        for (var entry : input.people().entrySet()) {
            var actor = entry.getKey(); var person = entry.getValue();
            if (!person.alive()) { wounds.remove(actor); recoveries.remove(actor); continue; }
            var health = person.body().body().location().condition().health(); var wound = wounds.get(actor); var pending = recoveries.get(actor);
            if (pending != null) {
                boolean accepted = person.body().lastAccepted().filter(value -> value.operation().equals(BodyOperationIdentity.of(pending.target(), pending.operation()))).isPresent();
                if (accepted || !health.equals(pending.before())) {
                    recoveries.remove(actor);
                    if (wound != null) wound = wound.observe(health, accepted ? Math.max(wound.evaluatedAt(), pending.throughTick()) : tick);
                }
            }
            if (wound == null && health.compareTo(ActorCondition.HEALTHY.health()) < 0) wound = ClinicalWound.observed(actor, health, ActorCondition.HEALTHY.health(), tick);
            else if (wound != null && wound.observedHealth() != health.raw()) wound = wound.observe(health, tick);
            if (wound == null) continue;
            if (health.raw() >= wound.maximumHealth()) { wounds.remove(actor); recoveries.remove(actor); continue; }
            wounds.put(actor, wound);
            if (!recoveries.containsKey(actor) && tick >= wound.evaluatedAt() + rules.reviewTicks()) {
                long amount = wound.recoveryUnits(tick, rules.naturalUnitsPerTick(), rules);
                if (amount > 0) recoveries.put(actor, new VitalityRecovery(state.owner(), person.body().body().owner(),
                        new CommandId("clinical-recovery:" + actor.value().replace(':', '-') + "/" + (state.revision() + 1)), health,
                        new FixedScalar(health.raw() + amount), new FixedScalar(wound.maximumHealth()), tick));
            }
        }
        var session = state.session(); long sequence = state.sequence(), dressings = state.dressings();
        if (session.isPresent()) {
            var before = session.orElseThrow(); var outcome = advance(state, before, wounds, rules, input);
            session = outcome.session();
            if (outcome.dressed() && wounds.containsKey(before.patient())) {
                var wound = wounds.get(before.patient());
                if (wound.harmRevision() == before.harmRevision() && wound.needsDressing(outcome.quality())) {
                    wounds.put(before.patient(), wound.dressed(outcome.quality(), rules.coverageUnits(), before.harmRevision(), tick)); dressings++;
                }
            }
        } else if (input.offer().isPresent()) {
            var offer = input.offer().orElseThrow(); var wound = wounds.get(offer.patient());
            if (wound != null && offer.id().equals(state.nextSession()) && offer.phase() == Phase.ADMITTING && offer.stock().isEmpty()
                    && offer.harmRevision() == wound.harmRevision() && input.economy().permissions().permits(ResidentWorkKind.MEDICAL, offer.carer())
                    && offer.participants().values().stream().allMatch(participant -> admissible(state, participant, input.people().get(participant.actor())))
                    && input.people().get(offer.carer()).authority().profile().orElseThrow().capability(HumanCapability.MEDICINE) > 0
                    && medicalPortion(input.stock(), offer, rules) && wound.needsDressing(quality(rules, input.people().get(offer.carer())))) { session = Optional.of(offer); sequence++; }
        }
        if (wounds.equals(state.wounds()) && recoveries.equals(state.recovery()) && session.equals(state.session()) && dressings == state.dressings()) return Optional.empty();
        return Optional.of(new Changed(state.revision(), state.changed(wounds, recoveries, session, sequence, tick + rules.reviewTicks(), dressings)));
    }
    private static boolean admissible(ClinicalOwnerState state, Participant participant, Person person) {
        if (person == null || !person.alive() || person.authority().pending().isPresent() || !participant.admission().operation().producer().equals(state.owner())
                || !participant.admission().target().equals(person.authority().owner()) || participant.admission().expectedGeneration() != person.authority().generation()
                || !participant.admission().predecessor().equals(person.authority().current().map(ResidentAuthorityState.Grant::execution))
                || !participant.returnTo().equals(person.body().body().location().supportingSurface())) return false;
        var current = person.authority().current();
        return current.isEmpty() ? participant.admission().admission() == ResidentAuthorityChange.Admission.VACANT
                : participant.role() == Role.PATIENT && participant.admission().admission() == ResidentAuthorityChange.Admission.SUSPEND
                    && current.orElseThrow().request().activity().interruption() == ActorActivityCapability.Interruption.RETAIN_CONTINUATION;
    }
    private record Outcome(Optional<Session> session, boolean dressed, int quality) { }
    private static Outcome keep(Session session) { return new Outcome(Optional.of(session), false, 0); }
    private static Outcome advance(ClinicalOwnerState owner, Session session, Map<SubjectId, ClinicalWound> wounds, ClinicalRules rules, Input input) {
        long tick = input.tick(); var stock = input.stock(); var patient = input.people().get(session.patient()); var carer = input.people().get(session.carer());
        int quality = quality(rules, carer); var wound = wounds.get(session.patient());
        if (session.stock().isPresent()) {
            var use = session.stock().orElseThrow(); var request = use.request();
            if (request instanceof ResourceStockChange.Release release)
                return stock.accepted(release) ? keep(session.advance(session.phase(), Optional.empty(), session.work().pause(tick), session.harmRevision(), tick)) : keep(session);
            boolean applied = false, terminal = false;
            if (request instanceof ResourceStockColdChange cold) { terminal = stock.accepted(cold); applied = terminal; }
            if (request instanceof ResourceStockChange.Prepared prepared) {
                var closed = Optional.ofNullable(stock.closed().get(owner.owner())).filter(value -> value.observed().request().equals(prepared));
                terminal = closed.isPresent() || Optional.ofNullable(stock.unattempted().get(owner.owner())).filter(value -> value.request().equals(prepared)).isPresent();
                applied = closed.filter(value -> value.observed().outcome() == ResourceStockChange.Outcome.APPLIED).isPresent();
            }
            if (terminal) {
                boolean consumed = request instanceof ResourceStockChange.Consume || request instanceof ResourceStockColdChange.Consume;
                var phase = applied ? consumed ? Phase.CLEARING : Phase.TO_PATIENT : Phase.CLEARING;
                var released = new Stock(new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE,
                        use.access().operation().sequence() + 1), use.access()));
                return new Outcome(Optional.of(session.advance(phase, Optional.of(released), session.work().pause(tick), session.harmRevision(), tick)), consumed && applied, quality);
            }
            if (!(request instanceof ResourceStockChange.Borrow borrow) || !stock.accepted(borrow)) return keep(session);
            boolean admitted = contact(session, input) && (session.phase() != Phase.TREAT || wound != null && wound.harmRevision() == session.harmRevision() && session.work().complete());
            if (input.stockUnavailable()) admitted = false;
            if (admitted && input.stockAction().isEmpty()) return keep(session);
            if (admitted && input.stockAction().filter(value -> sameAccess(value, borrow)).isPresent()) {
                var proposed = input.stockAction().orElseThrow();
                boolean transfer = proposed instanceof ResourceStockChange.Transfer value && session.supply().equals(Optional.of(value.order()))
                        || proposed instanceof ResourceStockColdChange.Transfer coldTransfer && session.supply().equals(Optional.of(coldTransfer.order()));
                boolean consume = proposed instanceof ResourceStockChange.Consume value && value.lots().equals(session.lots()) && value.binding().accountId().equals(session.account())
                        || proposed instanceof ResourceStockColdChange.Consume coldConsume && coldConsume.lots().equals(session.lots()) && coldConsume.expected().id().equals(session.account());
                if (session.phase() == Phase.TAKE && transfer || session.phase() == Phase.TREAT && consume)
                    return keep(session.advance(session.phase(), Optional.of(new Stock(proposed)), session.work(), session.harmRevision(), tick));
            }
            var released = new Stock(new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, borrow.operation().sequence() + 1), borrow));
            return keep(session.advance(session.phase(), Optional.of(released), session.work().pause(tick), session.harmRevision(), tick));
        }
        var participants = new HashMap<>(session.participants()); boolean resumed = false;
        for (var entry : participants.entrySet()) {
            var authority = input.people().get(entry.getKey()).authority();
            var current = authority.resumptionSuccessor(owner.owner(), entry.getValue().grant().execution())
                    .or(() -> authority.current().filter(grant -> grant.controller().equals(owner.owner()) && grant.execution().activityOwnerId().equals(session.id())));
            if (current.isPresent() && !current.orElseThrow().equals(entry.getValue().grant())) { entry.setValue(entry.getValue().resumed(current.orElseThrow())); resumed = true; }
        }
        if (resumed) return keep(session.participants(participants, tick).advance(session.phase() == Phase.RELEASING ? Phase.CLEARING : session.phase(), Optional.empty(), session.work().pause(tick), session.harmRevision(), tick));
        if (session.phase() == Phase.ADMITTING && session.participants().values().stream().anyMatch(value -> {
            var person = input.people().get(value.actor());
            return person.alive() && !owns(value, person.authority()) && !input.rejected().contains(value.admission());
        })) return keep(session); // Wait for a positive admission/refusal before retiring the pair.
        if (session.phase() == Phase.RELEASING) {
            boolean done = session.participants().values().stream().allMatch(person -> {
                var authority = input.people().get(person.actor()).authority();
                return !authority.alive() || person.release().isPresent() && (person.release().filter(change -> change instanceof ResidentAuthorityChange.Release release
                        ? authority.released(release) : authority.lastCompleted().equals(Optional.of(change))).isPresent() || input.rejected().contains(person.release().orElseThrow()))
                        || !owns(person, authority);
            });
            return done ? new Outcome(Optional.empty(), false, 0) : keep(session);
        }
        if (session.phase() == Phase.CLEARING) {
            for (var value : session.participants().values()) {
                var person = input.people().get(value.actor()); var authority = person.authority();
                if (!person.alive() || !owns(value, authority)) continue;
                var current = authority.current().filter(grant -> grant.controller().equals(owner.owner()) && grant.execution().activityOwnerId().equals(session.id()));
                if (current.isPresent() && !person.arrived(value, value.returnTo()) && authority.pending().isEmpty()) return keep(session);
                if (authority.pending().isPresent()) return keep(session);
                ResidentAuthorityChange release = current.isPresent() ? new ResidentAuthorityChange.Release(authority.owner(),
                        new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE, authority.acceptedSequences().getOrDefault(owner.owner(), 0L) + 1), authority.generation(), current.orElseThrow().execution())
                        : new ResidentAuthorityChange.Retire(authority.owner(), new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.ACTIVITY_RETIRE, authority.acceptedSequences().getOrDefault(owner.owner(), 0L) + 1),
                                authority.generation(), authority.current().map(ResidentAuthorityState.Grant::execution), value.admission().successor());
                participants.put(value.actor(), value.released(release));
            }
            var next = session.participants(participants, tick);
            return keep(next.advance(Phase.RELEASING, Optional.empty(), session.work().pause(tick), session.harmRevision(), tick));
        }
        if (!patient.alive() || !carer.alive() || wound == null || !wound.needsDressing(quality)
                || session.participants().values().stream().anyMatch(value -> input.rejected().contains(value.admission())))
            return keep(session.advance(Phase.CLEARING, Optional.empty(), session.work().pause(tick), session.harmRevision(), tick));
        boolean active = session.participants().values().stream().allMatch(value -> input.people().get(value.actor()).active(value));
        if (!active) return session.work().running() ? keep(session.advance(session.phase(), Optional.empty(), session.work().pause(tick), session.harmRevision(), tick)) : keep(session);
        if (session.phase() == Phase.ADMITTING) return keep(session.advance(session.supply().isPresent() ? Phase.TO_SUPPLY : Phase.TO_PATIENT, Optional.empty(), session.work(), session.harmRevision(), tick));
        if (!carries(stock, session) && (session.phase() == Phase.TO_PATIENT || session.phase() == Phase.TREAT))
            return keep(session.advance(Phase.CLEARING, Optional.empty(), session.work().pause(tick), session.harmRevision(), tick));
        if (session.phase() == Phase.TO_SUPPLY && contact(session, input)) return keep(session.advance(Phase.TAKE, Optional.empty(), session.work(), session.harmRevision(), tick));
        if (session.phase() == Phase.TO_PATIENT && contact(session, input)) return keep(session.advance(Phase.TREAT, Optional.empty(),
                WorkProgress.pending(rules.procedureTicks(carer.authority().profile().orElseThrow().capability(HumanCapability.MEDICINE)), tick), wound.harmRevision(), tick));
        if (session.phase() == Phase.TREAT) {
            if (!contact(session, input) || wound.harmRevision() != session.harmRevision())
                return keep(session.advance(Phase.TO_PATIENT, Optional.empty(), WorkProgress.pending(rules.procedureTicks(carer.authority().profile().orElseThrow().capability(HumanCapability.MEDICINE)), tick), wound.harmRevision(), tick));
            if (session.work().running() && tick < session.work().activeUntilTick()) return keep(session);
            var progress = session.work().complete() ? session.work() : session.work().pause(tick);
            if (!progress.complete()) {
                progress = progress.resume(tick, 1000, tick + 20);
                return keep(session.advance(session.phase(), Optional.empty(), progress, session.harmRevision(), tick));
            }
            if (!progress.equals(session.work())) return keep(session.advance(session.phase(), Optional.empty(), progress, session.harmRevision(), tick));
        }
        if ((session.phase() == Phase.TAKE || session.phase() == Phase.TREAT && session.work().complete()) && contact(session, input)
                && !stock.access().containsKey(owner.owner()) && !stock.pending().containsKey(owner.owner())) {
            var access = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.RESOURCE_BORROW,
                    stock.accessSequences().getOrDefault(owner.owner(), 0L) + 1), owner.owner(), session.participant(session.carer()).grant());
            return keep(session.advance(session.phase(), Optional.of(new Stock(access)), session.work(), session.harmRevision(), tick));
        }
        return keep(session);
    }
    private static boolean owns(Participant participant, ResidentAuthorityState authority) {
        return authority.current().filter(value -> value.execution().equals(participant.admission().successor())).isPresent()
                || authority.continuations().stream().anyMatch(value -> value.execution().equals(participant.admission().successor()));
    }
    private static boolean sameAccess(ResourceStockChange request, ResourceStockChange.Borrow access) {
        return request instanceof ResourceStockChange.Prepared prepared && prepared.access().equals(access) || request instanceof ResourceStockColdChange cold && cold.access().equals(access);
    }
    private static boolean medicalPortion(ResourceStockState stock, Session session, ClinicalRules rules) {
        if (session.lots().entrySet().stream().anyMatch(entry -> {
            var lot = stock.resources().lots().get(entry.getKey());
            return lot == null || !lot.itemKind().equals(rules.bandage()) || !lot.economicOwnerId().equals(stock.owner().subject());
        })) return false;
        if (session.supply().isEmpty()) return carries(stock, session);
        var order = session.supply().orElseThrow(); var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        var source = stock.resources().accounts().get(portion.sourceAccountId());
        return order.direction() == ActorContainerItemOrder.Direction.TAKE && portion.itemKind().equals(rules.bandage())
                && source != null && source.claimQuantities().isEmpty() && source.custody().equals(portion.sourceCustody())
                && portion.lotQuantities().entrySet().stream().allMatch(entry -> source.lotQuantities().getOrDefault(entry.getKey(), 0) >= entry.getValue());
    }
    public static boolean carries(ResourceStockState stock, Session session) {
        var account = stock.resources().accounts().get(session.account());
        return account != null && account.custody().equals(new ResourceCustody.Actor(session.carer())) && session.lots().entrySet().stream().allMatch(entry -> account.lotQuantities().getOrDefault(entry.getKey(), 0) >= entry.getValue());
    }
    public static boolean contact(Session session, Input input) {
        var medic = session.participant(session.carer()); var carer = input.people().get(session.carer());
        if (!carer.arrived(medic, session.station(session.carer()))) return false;
        if (session.phase() == Phase.TO_SUPPLY || session.phase() == Phase.TAKE) return true;
        var person = session.participant(session.patient()); var patient = input.people().get(session.patient());
        if (!patient.arrived(person, session.station(session.patient())) || !carer.active(medic) || !patient.active(person)) return false;
        var a = carer.body().body().location().body(); var b = patient.body().body().location().body();
        return Math.abs(a.supportingSurface().x() - b.supportingSurface().x()) + Math.abs(a.supportingSurface().y() - b.supportingSurface().y())
                + Math.abs(a.supportingSurface().z() - b.supportingSurface().z()) <= 2 && !a.equals(b);
    }
    private static int quality(ClinicalRules rules, Person carer) { return rules.quality(carer.authority().profile().orElseThrow().capability(HumanCapability.MEDICINE), false); }
}
