package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutine;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof;
import io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;

/** Optional personal purposes and dated safety episodes. Shared owners retain bodies, work and items. */
public record ResidentBehaviourState(CanonicalOwnerId owner, long revision, Set<SubjectId> residents,
        Map<SubjectId, Job> jobs, Map<SubjectId, Threat> threats, Map<SubjectId, Cooldown> cooldowns, long sequence) {
    public enum Purpose {
        LEISURE(1, ActorActivityKind.LEISURE), SAFETY(2, ActorActivityKind.SAFETY),
        /** Explicit operator scenario, carried by the ordinary behaviour/activity owners. */
        OPERATOR_WALK(3, ActorActivityKind.LEISURE);
        public static final long OPERATOR_WALK_BUDGET_TICKS = 12_000;
        private final int tag; private final ActorActivityKind activity;
        Purpose(int tag, ActorActivityKind activity) { this.tag = tag; this.activity = activity; }
        public int wireTag() { return tag; } public ActorActivityKind activity() { return activity; }
        public static Purpose require(int tag) { return switch (tag) { case 1 -> LEISURE; case 2 -> SAFETY; case 3 -> OPERATOR_WALK; default -> throw new IllegalArgumentException("unknown personal purpose"); }; }
    }
    public enum Phase {
        ADMITTING(1), WALKING(2), PAUSING(3), SEATING(4), EXITING(5), CLEARING(6), RELEASING(7), SELECTING(8), ESCAPING(9);
        private final int tag; Phase(int tag) { this.tag = tag; } public int wireTag() { return tag; }
        public boolean isMovement() { return this == WALKING || this == ESCAPING; }
        public static Phase require(int tag) { for (var value : values()) if (value.tag == tag) return value; throw new IllegalArgumentException("unknown personal phase"); }
    }
    /** Confirmed perception supplied by its exact source publication, never an omniscient entity handle. */
    public record Threat(CommandId observation, CanonicalOwnerId source, long sourceRevision, ActorBodyId victim,
            CombatTarget target, SurfaceAnchor incident, Optional<SurfaceAnchor> visibleTarget, long atTick, long quietUntil) {
        public Threat {
            Objects.requireNonNull(observation); Objects.requireNonNull(source); Objects.requireNonNull(victim); Objects.requireNonNull(target);
            Objects.requireNonNull(incident); Objects.requireNonNull(visibleTarget);
            if (source.kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY || sourceRevision < 0 || atTick < 0 || quietUntil < 0)
                throw new IllegalArgumentException("safety needs a confirmed dated perception source");
        }
    }
    public record Cooldown(long completedSequence, long eligibleAt) {
        public Cooldown { if (completedSequence < 0 || eligibleAt < 0) throw new IllegalArgumentException("invalid personal cooldown"); }
    }
    public record Job(Purpose purpose, Optional<ResidentRoutine.Kind> routine, ResidentAuthorityChange.Acquire admission,
            SurfaceAnchor target, SurfaceAnchor origin, Phase phase, long startedAt, long phaseAt, long goalRevision,
            Optional<SeatUse> seat, Optional<ResidentAuthorityChange.Release> release, Optional<PedestrianPathProof> routeHint) {
        public Job(Purpose purpose, Optional<ResidentRoutine.Kind> routine, ResidentAuthorityChange.Acquire admission,
                SurfaceAnchor target, SurfaceAnchor origin, Phase phase, long startedAt, long phaseAt, long goalRevision,
                Optional<SeatUse> seat, Optional<ResidentAuthorityChange.Release> release) {
            this(purpose, routine, admission, target, origin, phase, startedAt, phaseAt, goalRevision, seat, release, Optional.empty());
        }
        public Job {
            Objects.requireNonNull(purpose); Objects.requireNonNull(routine); Objects.requireNonNull(admission); Objects.requireNonNull(target);
            Objects.requireNonNull(origin); Objects.requireNonNull(phase); Objects.requireNonNull(seat); Objects.requireNonNull(release);
            Objects.requireNonNull(routeHint);
            if (routeHint.filter(path -> !path.destination().equals(target) || path.edges() >= TimedKnownRoute.MAX_SURFACES).isPresent())
                throw new IllegalArgumentException("personal route hint exceeds its bounded target");
            if (startedAt < 0 || phaseAt < startedAt || goalRevision < 1
                    || admission.operation().producer().kind() != CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR
                    || admission.activity().kind() != purpose.activity() || (purpose != Purpose.SAFETY) != routine.isPresent()
                    || purpose == Purpose.OPERATOR_WALK && (routine.filter(value -> value == ResidentRoutine.Kind.STROLL).isEmpty() || seat.isPresent())
                    || (routine.filter(value -> value == ResidentRoutine.Kind.SIT).isPresent()) != seat.isPresent()
                    || seat.filter(value -> !value.execution().equals(admission.successor()) || !value.place().approach().equals(target)).isPresent()
                    || release.filter(value -> !value.execution().equals(admission.successor())).isPresent()
                    || phase == Phase.ESCAPING && (purpose != Purpose.SAFETY || routeHint.filter(path -> path.edges() > 0
                            && path.edges() <= io.farfrontier.palemirror.frontier.v3.model.combat.EvasionDestinations.MAX_INITIAL_EDGES).isEmpty())
                    || (phase == Phase.RELEASING) != release.isPresent()) throw new IllegalArgumentException("inconsistent personal purpose declaration");
        }
        public SubjectId actor() { return admission.target().subject(); }
        public ResidentAuthorityState.Grant grant() { return new ResidentAuthorityState.Grant(admission, admission.successor()); }
        public Job escapeStep(PedestrianPathProof step, long tick) {
            return new Job(purpose, routine, admission, step.destination(), origin, Phase.ESCAPING, startedAt, tick,
                    goalRevision + 1, seat, Optional.empty(), Optional.of(step));
        }
        public Job phase(Phase next, long tick) { return new Job(purpose, routine, admission, target, origin, next, startedAt, tick, goalRevision, seat, Optional.empty(), routeHint); }
        public Job target(SurfaceAnchor next, long tick) { return target(next, Optional.empty(), tick); }
        public Job target(SurfaceAnchor next, Optional<PedestrianPathProof> path, long tick) { return new Job(purpose, routine, admission, next, origin, Phase.WALKING, startedAt, tick, goalRevision + 1, seat, Optional.empty(), path); }
        public Job seat(SeatUse next, Phase nextPhase, long tick) { return new Job(purpose, routine, admission, target, origin, nextPhase, startedAt, tick, goalRevision, Optional.of(next), Optional.empty(), routeHint); }
        public Job releasing(ResidentAuthorityChange.Release request, long tick) { return new Job(purpose, routine, admission, target, origin, Phase.RELEASING, startedAt, tick, goalRevision, seat, Optional.of(request), routeHint); }
    }
    /** Validate persisted or proposed values against the owner's pinned authored REST partition. */
    public ResidentBehaviourState requireSeats(Set<SeatPlace> authoredRest) {
        if (jobs.values().stream().flatMap(job -> job.seat().stream()).anyMatch(use -> !authoredRest.contains(use.place())))
            throw new IllegalArgumentException("personal behaviour contains a foreign or non-REST seat");
        return this;
    }
    public ResidentBehaviourState {
        Objects.requireNonNull(owner); residents = Set.copyOf(residents); jobs = Map.copyOf(jobs); threats = Map.copyOf(threats); cooldowns = Map.copyOf(cooldowns);
        if (owner.kind() != CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR || revision < 0 || sequence < 0 || residents.size() > SimulationCapacity.MAX_RESIDENTS
                || !residents.containsAll(jobs.keySet()) || !residents.containsAll(threats.keySet()) || !residents.containsAll(cooldowns.keySet()))
            throw new IllegalArgumentException("personal behaviour lost its declared population");
        var places = new HashSet<SeatPlace.Id>();
        jobs.forEach((actor, job) -> {
            if (!actor.equals(job.actor()) || !job.admission().operation().producer().equals(owner) || job.admission().operation().sequence() > sequence
                    || job.seat().filter(value -> !value.place().home().equals(owner.subject()) || !places.add(value.place().id())).isPresent())
                throw new IllegalArgumentException("foreign personal purpose or multiply reserved rest seat");
        });
        threats.forEach((actor, threat) -> {
            if (!actor.equals(threat.victim().actorId()) || !threat.source().world().equals(owner.world()) || !threat.source().subject().equals(owner.subject()))
                throw new IllegalArgumentException("foreign personal threat");
        });
    }
    public static ResidentBehaviourState fresh(CanonicalOwnerId owner, Set<SubjectId> residents) { return new ResidentBehaviourState(owner, 0, residents, Map.of(), Map.of(), Map.of(), 0); }
    public boolean reviewBasisMatches(ResidentBehaviourState basis, SubjectId actor) {
        return owner.equals(basis.owner()) && Objects.equals(jobs.get(actor), basis.jobs().get(actor))
                && Objects.equals(threats.get(actor), basis.threats().get(actor))
                && Objects.equals(cooldowns.get(actor), basis.cooldowns().get(actor));
    }
    public ResidentBehaviourState changed(Map<SubjectId, Job> nextJobs, Map<SubjectId, Threat> nextThreats, Map<SubjectId, Cooldown> nextCooldowns, long nextSequence) {
        return new ResidentBehaviourState(owner, revision + 1, residents, nextJobs, nextThreats, nextCooldowns, nextSequence);
    }
    public record Changed(long predecessor, ResidentBehaviourState next) {
        public ResidentBehaviourState apply(ResidentBehaviourState before) {
            if (before.revision() != predecessor || next.revision() != predecessor + 1 || !before.owner().equals(next.owner()) || !before.residents().equals(next.residents()))
                throw new IllegalArgumentException("stale or foreign personal behaviour change");
            return next;
        }
    }
}
