package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutineRules;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentBehaviourState.*;

/** Addressed short transitions. Destination/route discovery is prepared outside this actor handler. */
public final class ResidentBehaviourReview {
    private ResidentBehaviourReview() { }
    public record Person(ResidentAuthorityState authority, ActorBodyOwnerState body, Optional<ActorStationArrival> arrival,
            Optional<ActorBodyTravel.Vacancy> vacancy) {
        public Person { Objects.requireNonNull(authority); Objects.requireNonNull(body); Objects.requireNonNull(arrival); Objects.requireNonNull(vacancy);
            if (!authority.owner().subject().equals(body.body().owner().subject()) || !authority.owner().world().equals(body.body().owner().world()))
                throw new IllegalArgumentException("personal review has a foreign body");
            vacancy.ifPresent(value -> value.require(body.body())); }
        public boolean alive() { return authority.alive() && body.body().location().condition().status() == ActorLifeStatus.ALIVE; }
        public boolean arrived(Job job) { return authority.permitsActuation(job.admission().successor()) && body.travel().isEmpty()
                && body.body().location().supportingSurface().equals(job.target())
                && (vacancy.isPresent() || arrival.filter(value -> value.matches(body, authority, job.target())).isPresent()); }
    }
    public record Sight(ActorHotObservation observer, io.farfrontier.palemirror.frontier.v3.api.CommandId threat, SurfaceAnchor target, boolean dangerous, long atTick) {
        public Sight { Objects.requireNonNull(observer); Objects.requireNonNull(threat); Objects.requireNonNull(target); if (atTick < 0) throw new IllegalArgumentException("negative safety sight time"); }
    }
    public record Input(Person person, Optional<Job> offer, Optional<SurfaceAnchor> saferTarget, boolean ordinaryNeed,
            Optional<ResidentSeatProgress> settledSeat, Optional<Sight> sight, Set<ResidentAuthorityChange> rejected, long tick,
            Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof> saferRouteHint,
            Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof> escapeStep) {
        public Input(Person person, Optional<Job> offer, Optional<SurfaceAnchor> saferTarget, boolean ordinaryNeed,
                Optional<ResidentSeatProgress> settledSeat, Optional<Sight> sight, Set<ResidentAuthorityChange> rejected, long tick) {
            this(person, offer, saferTarget, ordinaryNeed, settledSeat, sight, rejected, tick, Optional.empty(), Optional.empty());
        }
        public Input { Objects.requireNonNull(person); Objects.requireNonNull(offer); Objects.requireNonNull(saferTarget); Objects.requireNonNull(settledSeat); Objects.requireNonNull(sight);
            rejected = Set.copyOf(rejected); Objects.requireNonNull(saferRouteHint); Objects.requireNonNull(escapeStep);
            if (tick < 0 || saferRouteHint.filter(path -> !saferTarget.equals(Optional.of(path.destination()))).isPresent()) throw new IllegalArgumentException("invalid personal clock or target/path correlation"); }
    }
    public static Optional<Changed> threat(ResidentBehaviourState state, Threat threat) {
        var actor = threat.victim().actorId(); var old = state.threats().get(actor);
        if (!state.residents().contains(actor) || !threat.source().world().equals(state.owner().world()) || !threat.source().subject().equals(state.owner().subject()))
            throw new IllegalArgumentException("foreign safety ingress");
        if (old != null && (old.observation().equals(threat.observation()) || old.sourceRevision() > threat.sourceRevision()
                || old.sourceRevision() == threat.sourceRevision() && old.atTick() >= threat.atTick())) return Optional.empty();
        var next = new HashMap<>(state.threats()); next.put(actor, threat);
        return Optional.of(new Changed(state.revision(), state.changed(state.jobs(), next, state.cooldowns(), state.sequence())));
    }
    public static boolean danger(ResidentBehaviourState state, Person person, EvasionRules rules, long tick) {
        var value = state.threats().get(person.authority().owner().subject());
        return value != null && tick < value.quietUntil();
    }
    public static Optional<Changed> review(ResidentBehaviourState state, ResidentRoutineRules routines, EvasionRules safety, Input input) {
        var person = input.person(); var actor = person.authority().owner().subject(); var authority = person.authority(); long tick = input.tick();
        if (!state.residents().contains(actor) || !state.owner().world().equals(authority.owner().world())) throw new IllegalArgumentException("foreign personal review");
        var threats = new HashMap<>(state.threats());
        var seen = input.sight().orElse(null); var threat = threats.get(actor);
        if (seen != null && threat != null && seen.threat().equals(threat.observation()) && seen.atTick() == tick && tick > threat.atTick()
                && new ActorStationArrival(seen.observer(), person.body().body().location().supportingSurface())
                    .matches(person.body(), authority, person.body().body().location().supportingSurface())) {
            threats.put(actor, new Threat(threat.observation(), threat.source(), threat.sourceRevision(), threat.victim(), threat.target(), threat.incident(), Optional.of(seen.target()), tick, seen.dangerous() ?
                Math.max(threat.quietUntil(), Math.addExact(tick, safety.quietTicks())) : threat.quietUntil()));
        }
        var current = new ResidentBehaviourState(state.owner(), state.revision(), state.residents(), state.jobs(), threats, state.cooldowns(), state.sequence());
        var jobs = new HashMap<>(state.jobs()); var cooldowns = new HashMap<>(state.cooldowns()); var job = jobs.get(actor); long sequence = state.sequence();
        if (!person.alive()) {
            if (job == null) return Optional.empty(); jobs.remove(actor);
        } else if (job == null && input.offer().isPresent()) {
            var offered = input.offer().orElseThrow();
            boolean wanted = offered.purpose() == Purpose.SAFETY ? danger(current, person, safety, tick)
                    : offered.purpose() == Purpose.OPERATOR_WALK ? !input.ordinaryNeed() && !danger(current, person, safety, tick)
                    : routines.enabled() && !input.ordinaryNeed() && !danger(current, person, safety, tick)
                        && tick >= cooldowns.getOrDefault(actor, new Cooldown(0, routines.admissionInterval() * (1 + Math.floorMod(actor.hashCode(), 40)))).eligibleAt()
                        && jobs.values().stream().filter(value -> value.purpose() == Purpose.LEISURE).count() < routines.activeLimit();
            if (wanted && offered.actor().equals(actor) && offered.admission().operation().producer().equals(state.owner())
                    && offered.admission().operation().sequence() == sequence + 1 && offered.phase() == Phase.ADMITTING
                    && offered.admission().expectedGeneration() == authority.generation() && authority.pending().isEmpty()
                    && offered.admission().predecessor().equals(authority.current().map(ResidentAuthorityState.Grant::execution))
                    && admissible(offered, authority) && offered.origin().equals(person.body().body().location().supportingSurface())
                    && offered.routeHint().filter(path -> !path.origin().equals(offered.origin())).isEmpty()
                    && offered.seat().filter(value -> jobs.values().stream().flatMap(other -> other.seat().stream()).anyMatch(other -> other.place().id().equals(value.place().id()))).isEmpty()) {
                sequence++; jobs.put(actor, offered);
            }
        } else if (job != null) {
            boolean owned = authority.current().filter(value -> value.equals(job.grant())).isPresent();
            if (job.phase() == Phase.ADMITTING) {
                // The grant may complete and be replaced before our first activation review.
                // Its predecessor still owns activity cleanup, even though actuation is fenced.
                if (owned && authority.pending().isPresent()) jobs.put(actor, job.phase(job.seat()
                        .filter(value -> value.phase() == SeatUse.Phase.SEATED || value.pendingBody().isPresent()).isPresent() ? Phase.EXITING : Phase.CLEARING, tick));
                else if (authority.permitsActuation(job.admission().successor())) {
                    var next = job.purpose() == Purpose.SAFETY ? Phase.SELECTING : Phase.WALKING;
                    if (job.purpose() != Purpose.SAFETY && input.ordinaryNeed()) next = job.seat()
                            .filter(value -> value.phase() == SeatUse.Phase.SEATED || value.pendingBody().isPresent()).isPresent() ? Phase.EXITING : Phase.CLEARING;
                    jobs.put(actor, job.phase(next, tick));
                }
                else if (input.rejected().contains(job.admission()) || authority.generation() > job.admission().expectedGeneration()
                        && !owned && authority.pending().filter(value -> value.change().equals(job.admission())).isEmpty()) jobs.remove(actor);
            } else if (!owned && authority.pending().filter(value -> value.change().equals(job.release().orElse(null))).isEmpty()) {
                jobs.remove(actor); cooldowns.put(actor, new Cooldown(cooldowns.getOrDefault(actor, new Cooldown(0, 0)).completedSequence() + 1, tick + routines.cooldownTicks()));
            } else if (job.phase() == Phase.RELEASING) {
                if (authority.released(job.release().orElseThrow())) {
                    jobs.remove(actor); cooldowns.put(actor, new Cooldown(cooldowns.getOrDefault(actor, new Cooldown(0, 0)).completedSequence() + 1, tick + routines.cooldownTicks()));
                }
            } else {
                var currentJob = job;
                boolean finish = currentJob.purpose() != Purpose.SAFETY
                        ? input.ordinaryNeed() || danger(current, person, safety, tick) || authority.pending().isPresent()
                            // Admission and prior completed phases cannot spend this phase's window.
                            // A pending walk/seat still expires if its own phase stops progressing.
                            || currentJob.purpose() == Purpose.OPERATOR_WALK && currentJob.phase() == Phase.PAUSING
                            || tick >= currentJob.phaseAt() + (currentJob.purpose() == Purpose.OPERATOR_WALK ? Purpose.OPERATOR_WALK_BUDGET_TICKS
                                : currentJob.phase() == Phase.PAUSING ? routines.pauseTicks() : routines.walkingBudgetTicks())
                        : !danger(current, person, safety, tick);
                if (input.settledSeat().filter(value -> !value.expected().equals(value.next()) && value.accepted(authority, person.body(), person.vacancy(), job.grant(), job.seat().orElseThrow(),
                        job.phase() == Phase.SEATING ? Optional.of(SeatUse.Action.ENTER) : job.phase() == Phase.EXITING ? Optional.of(SeatUse.Action.EXIT) : Optional.empty(), tick)).isPresent()) {
                    var next = input.settledSeat().orElseThrow().next();
                    var phase = next.pendingBody().isPresent() ? currentJob.phase() : next.phase() == SeatUse.Phase.SEATED ? Phase.PAUSING : Phase.CLEARING;
                    currentJob = currentJob.seat(next, phase, tick); jobs.put(actor, currentJob);
                }
                if (finish && currentJob.phase() != Phase.CLEARING && currentJob.phase() != Phase.EXITING) {
                    currentJob = currentJob.phase(currentJob.seat().filter(value -> value.phase() == SeatUse.Phase.SEATED || value.pendingBody().isPresent()).isPresent() ? Phase.EXITING : Phase.CLEARING, tick); jobs.put(actor, currentJob);
                }
                if (person.vacancy().isPresent() && currentJob.seat().filter(value -> value.phase() == SeatUse.Phase.RESERVED && value.pendingBody().isEmpty()).isPresent()
                        && currentJob.phase() != Phase.RELEASING) { currentJob = currentJob.phase(Phase.CLEARING, tick); jobs.put(actor, currentJob); }
                if (currentJob.phase() == Phase.CLEARING && currentJob.seat().filter(value -> value.phase() == SeatUse.Phase.SEATED || value.pendingBody().isPresent()).isEmpty()
                        && person.body().travel().isEmpty() && authority.pending().isEmpty()) {
                    var release = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE, ++sequence), authority.generation(), currentJob.admission().successor());
                    jobs.put(actor, currentJob.releasing(release, tick));
                } else if (!finish && authority.pending().isEmpty() && currentJob.purpose() == Purpose.SAFETY
                        && (currentJob.phase() == Phase.SELECTING && currentJob.goalRevision() == 1 || currentJob.phase() == Phase.PAUSING)
                        && input.escapeStep().isPresent() && acceptedEscapeStep(input, current, actor)) {
                    jobs.put(actor, currentJob.escapeStep(input.escapeStep().orElseThrow(), tick));
                } else if (!finish && authority.pending().isEmpty() && currentJob.purpose() == Purpose.SAFETY
                        && (currentJob.phase() == Phase.SELECTING || currentJob.phase() == Phase.PAUSING || currentJob.phase() == Phase.ESCAPING) &&
                    input.saferTarget().isPresent() && !input.saferTarget().orElseThrow().equals(currentJob.target())
                        && input.saferRouteHint().filter(path -> !path.origin().equals(person.body().body().location().supportingSurface())).isEmpty()
                        && !EvasionDestinations.rank(person.body().body().location().supportingSurface(), Optional.ofNullable(threats.get(actor)).flatMap(Threat::visibleTarget),
                            List.of(input.saferTarget().orElseThrow()), List.of(), safety).isEmpty())
                    jobs.put(actor, currentJob.target(input.saferTarget().orElseThrow(), input.saferRouteHint(), tick));
                else if (!finish && currentJob.phase() == Phase.ESCAPING) {
                    if (person.arrived(currentJob)) jobs.put(actor, currentJob.phase(Phase.PAUSING, tick));
                    else if (tick >= currentJob.phaseAt() + safety.reviewTicks() * (2 + currentJob.routeHint().orElseThrow().edges()))
                        jobs.put(actor, currentJob.phase(Phase.SELECTING, tick));
                }
                else if (!finish && currentJob.phase() == Phase.WALKING && person.arrived(currentJob))
                    jobs.put(actor, currentJob.phase(currentJob.seat().isPresent() ? Phase.SEATING : Phase.PAUSING, tick));
            }
        }
        return threats.equals(state.threats()) && jobs.equals(state.jobs()) && cooldowns.equals(state.cooldowns()) && sequence == state.sequence() ? Optional.empty()
                : Optional.of(new Changed(state.revision(), state.changed(jobs, threats, cooldowns, sequence)));
    }
    private static boolean acceptedEscapeStep(Input input, ResidentBehaviourState state, SubjectId actor) {
        var threat = state.threats().get(actor);
        var origin = input.person().body().body().location().supportingSurface();
        if (threat == null || threat.visibleTarget().isEmpty()) return false;
        var target = threat.visibleTarget().orElseThrow();
        var proof = input.escapeStep().orElseThrow();
        if (!proof.origin().equals(origin) || proof.edges() < 1 || proof.edges() > EvasionDestinations.MAX_INITIAL_EDGES) return false;
        var profile = input.person().body().body().location().navigationProfile();
        var previous = origin;
        for (var step : proof.surfaces().subList(1, Math.toIntExact(proof.edges()) + 1)) {
            if (!profile.permitsGrade(previous.y(), step.y()) || Math.abs(step.x() - previous.x()) + Math.abs(step.z() - previous.z()) != 1
                    || !EvasionDestinations.startsAway(previous, step, target)) return false;
            previous = step;
        }
        return true;
    }

    private static boolean admissible(Job job, ResidentAuthorityState authority) {
        var current = authority.current(); var admission = job.admission().admission();
        if (current.isEmpty()) return job.admission().acceptsVacancy(!authority.continuations().isEmpty());
        if (job.purpose() != Purpose.SAFETY) return admission == ResidentAuthorityChange.Admission.REPLACE && current.orElseThrow().execution().activityKind() == ActorActivityKind.PRESENCE;
        if (current.orElseThrow().execution().activityKind() == ActorActivityKind.GUARD) return false;
        return switch (current.orElseThrow().request().activity().interruption()) {
            case RELEASE -> admission == ResidentAuthorityChange.Admission.REPLACE;
            case RETAIN_CONTINUATION -> admission == ResidentAuthorityChange.Admission.SUSPEND;
            case TERMINAL_ONLY -> false;
        };
    }
}
