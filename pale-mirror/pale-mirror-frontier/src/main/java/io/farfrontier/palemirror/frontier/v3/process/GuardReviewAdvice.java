package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** Roster/coverage preparation has local proofs and retains its CPU cursor.
 * Actual appointments still require the explicit common preference port. */
final class GuardReviewAdvice {
    private record Appointment(SubjectId duty, ActorExecutionId execution) { }
    private static Map<SubjectId, ActorLifeStatus> lives(FrontierWorldState state, List<Appointment> appointments) {
        var result = new HashMap<SubjectId, ActorLifeStatus>();
        for (var appointment : appointments) result.put(appointment.execution().actorId(),
                state.actorLocations().get(appointment.execution().actorId()).condition().status());
        return Map.copyOf(result);
    }
    private record Coverage(int target, Optional<ProtectionObligations.Read> obligations, Map<SubjectId, ActorLifeStatus> lives) {
        boolean full() {
            return lives.values().stream().filter(value -> value == ActorLifeStatus.ALIVE).count() >= target;
        }
        boolean current(FrontierWorldState state, SubjectId home, List<Appointment> appointments) {
            return lives.equals(GuardReviewAdvice.lives(state, appointments))
                    && obligations.map(read -> read.current(state, home)).orElse(true);
        }
    }
    private record Inputs(List<Appointment> appointments, Set<SubjectId> approved, Optional<Coverage> coverage) {
        private static List<Appointment> appointments(FrontierWorldState state, SubjectId home) {
            return GuardEquipment.in(state, home).stream().map(duty -> new Appointment(duty.id(), duty.execution())).toList();
        }
        boolean full() { return coverage.isEmpty() || coverage.orElseThrow().full(); }
        boolean rosterCurrent(FrontierWorldState state, SubjectId home) {
            return approved.equals(SettlementWorkPolicy.permissions(state, home).workers(ResidentWorkKind.GUARD))
                    && appointments.equals(appointments(state, home));
        }
        boolean current(FrontierWorldState state, SubjectId home) {
            return rosterCurrent(state, home) && coverage.map(value -> value.current(state, home, appointments)).orElse(true);
        }
    }
    private static final class Preparation {
        private List<Appointment> appointments;
        private Set<SubjectId> approved;
        private Map<SubjectId, ActorLifeStatus> lives;
        private boolean allAssigned, limit;
        private ProtectionObligations.Calculation obligations;
        private Inputs inputs;
        private GuardAppointmentPreparation staffing;
        boolean advance(FrontierWorldState snapshot, SubjectId home) {
            if (inputs != null) return true;
            if (appointments == null) {
                appointments = Inputs.appointments(snapshot, home);
                approved = SettlementWorkPolicy.permissions(snapshot, home).workers(ResidentWorkKind.GUARD);
                var assigned = appointments.stream().map(value -> value.execution().actorId()).collect(java.util.stream.Collectors.toSet());
                // A retained dead guard owns its role until its owner retires it.
                allAssigned = assigned.containsAll(approved);
                if (!allAssigned) {
                    lives = GuardReviewAdvice.lives(snapshot, appointments);
                    limit = lives.values().stream().filter(value -> value == ActorLifeStatus.ALIVE).count()
                            >= GuardEquipment.staffingLimit(snapshot.bootstrap().ruleset());
                    if (!limit) obligations = ProtectionObligations.prepare(snapshot, home);
                }
            }
            if (obligations != null && !obligations.advance(PreparationSliceBudget.bounded(256))) return false;
            Optional<Coverage> coverage = Optional.empty();
            if (!allAssigned) {
                var territorial = obligations == null ? Optional.<ProtectionObligations.Read>empty() : Optional.of(obligations.result());
                var rules = snapshot.bootstrap().ruleset();
                int target = limit ? GuardEquipment.staffingLimit(rules) : GuardEquipment.target(rules,
                        SecurityCoverage.required(rules.security(), rules.resourceHarvestColdTravelTicksPerEdge(),
                                rules.labour().entries().containsKey(ResidentWorkKind.GUARD),
                                new SurfaceAnchor(FrontierWorldStateSupport.settlement(snapshot.bootstrap(), home).anchor()),
                                territorial.orElseThrow().targets().stream().map(ProtectedTarget::observationAnchor).toList()));
                coverage = Optional.of(new Coverage(target, territorial, lives));
            }
            inputs = new Inputs(appointments, approved, coverage);
            return true;
        }
    }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                throw new IllegalArgumentException("guard review needs its execution instant");
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                return GuardWorkProcess.review(state, action, at.ticks());
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState snapshot, ScheduledAction action, SimInstant at) {
                if (!action.equals(GuardContinuation.review(action.subject(), action.dueAt().ticks())) || at.compareTo(action.dueAt()) < 0)
                    throw new IllegalArgumentException("foreign or future guard review");
                FrontierWorldStateSupport.settlement(snapshot.bootstrap(), action.subject());
                var bootstrap = snapshot.bootstrap(); var preparation = new Preparation();
                return Optional.of(ScheduledAdvisory.sliced(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, action.subject()), () -> {
                    if (!preparation.advance(snapshot, action.subject())) return Optional.empty();
                    var inputs = preparation.inputs; boolean full = inputs.full();
                    var absent = full ? Optional.<WorkEquipmentSelection.StoredAbsence>empty()
                            : WorkEquipmentSelection.storedAbsence(snapshot, action.subject(), GuardEquipment.RECRUITMENT_REQUIREMENTS);
                    if (!full && absent.isEmpty()) {
                        if (preparation.staffing == null) preparation.staffing = new GuardAppointmentPreparation(snapshot, action.subject(), at.ticks(), inputs.coverage().orElseThrow().target());
                        if (!preparation.staffing.advance()) return Optional.empty();
                        var staffing = preparation.staffing.result();
                        if (staffing.isPresent())
                            return Optional.of(appointment(bootstrap, inputs, staffing.orElseThrow(), action, at));
                        var refused = preparation.staffing.absence();
                        if (refused.isPresent()) return Optional.of((current, now) -> {
                            if (!inputs.current(current, action.subject()) || !refused.orElseThrow().current(current, now.ticks())) return Optional.empty();
                            return Optional.of(new ScheduledPreparation.Ready(() -> {
                                var events = new ArrayList<ProposedEvent>();
                                for (var appointment : inputs.appointments()) events.add(GuardContinuation.wake(appointment.duty(), now.ticks()));
                                events.add(GuardWorkProcess.nextReview(current, action, now.ticks())); return List.copyOf(events);
                            }));
                        });
                    }
                    return Optional.of((current, now) -> {
                        if (current.bootstrap() != bootstrap || now.compareTo(at) < 0) return Optional.empty();
                        if (!full && absent.isEmpty()) return Optional.of(() -> () -> GuardWorkProcess.review(current, action, now.ticks()));
                        if (full ? !inputs.current(current, action.subject())
                                : !inputs.rosterCurrent(current, action.subject())
                                || !absent.orElseThrow().current(current, action.subject(), GuardEquipment.RECRUITMENT_REQUIREMENTS)) return Optional.empty();
                        return Optional.of(new ScheduledPreparation.Ready(() -> {
                            var events = new ArrayList<ProposedEvent>();
                            for (var appointment : inputs.appointments()) events.add(GuardContinuation.wake(appointment.duty(), now.ticks()));
                            events.add(GuardWorkProcess.nextReview(current, action, now.ticks())); return List.copyOf(events);
                        }));
                    });
                }));
            }
        };
    }
    private static ScheduledAdvisory.Completion<FrontierWorldState> appointment(FrontierBootstrap bootstrap, Inputs inputs,
            GuardAppointmentPreparation.Result staffing, ScheduledAction action, SimInstant capturedAt) {
        return new ScheduledAdvisory.Completion<>() {
            private String rejection = "NONE";
            @Override public String rejectionReason() { return rejection; }
            @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState current, SimInstant now) {
                if (!staffing.waiting() || now.compareTo(capturedAt) < 0 || current.bootstrap() != bootstrap
                        || !inputs.current(current, action.subject()) || !staffing.current(current, now.ticks())) return Optional.empty();
                var proof = ScheduledHold.<FrontierWorldState>until(action, staffing.wakeKeys(), new SimInstant(staffing.recheckAt(current, now.ticks())),
                        later -> later.bootstrap() == bootstrap && inputs.current(later, action.subject()) && staffing.current(later, now.ticks()));
                return Optional.of(ScheduledWait.passive(proof));
            }
            @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current, SimInstant now) {
                if (current.bootstrap() != bootstrap || now.compareTo(capturedAt) < 0 || !inputs.current(current, action.subject())
                        || !staffing.current(current, now.ticks())) {
                    rejection = "GUARD_APPOINTMENT_INPUTS"; return Optional.empty();
                }
                if (staffing.waiting()) { rejection = "GUARD_APPOINTMENT_ROUTE_WAIT"; return Optional.empty(); }
                rejection = "NONE";
                return Optional.of(new ScheduledPreparation.Ready(() -> {
                    var events = new ArrayList<ProposedEvent>();
                    for (var appointment : inputs.appointments()) events.add(GuardContinuation.wake(appointment.duty(), now.ticks()));
                    var duty = staffing.duty().orElseThrow();
                    events.add(new ProposedEvent(duty.id(), new GuardDutyEvent.Appointed(duty)));
                    events.add(GuardContinuation.wake(duty.id(), now.ticks()));
                    // A successful appointment changes the selection inputs. The
                    // remaining vacancies continue from current facts under the
                    // same due review instead of waiting a strategic interval.
                    events.add(new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(), action)));
                    return List.copyOf(events);
                }));
            }
        };
    }
    private GuardReviewAdvice() { }
}
