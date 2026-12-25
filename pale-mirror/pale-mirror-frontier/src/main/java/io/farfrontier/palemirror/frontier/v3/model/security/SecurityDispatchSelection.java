package io.farfrontier.palemirror.frontier.v3.model.security;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.*;

/** Cooperative form of settlement dispatch. Private cursors do not own assignments or body movement. */
public final class SecurityDispatchSelection {
    private enum Phase { LOCAL, BUDGET, NEAREST, RETAINED, COMPLETE }
    private final SecurityRules rules;
    private final SubjectId home;
    private final long tick;
    private final List<SecurityState.Contact> contacts;
    private final Map<CombatTarget, SecurityState.Contact> byTarget;
    private final List<SecurityDispatch.Candidate> guards;
    private final SecurityDispatch.Reinforcement reinforcement;
    private final Map<SubjectId, SecurityState.Response> previous;
    private final Map<SubjectId, SecurityState.Response> result = new LinkedHashMap<>();
    private final Map<CombatTarget, Integer> assignedCounts = new HashMap<>();
    private Phase phase = Phase.LOCAL;
    private int guard, contact, slot, sent, budget, nearby;
    private SecurityDispatch.Candidate nearest, retained;
    private Map<SubjectId, SecurityState.Response> completed;

    public SecurityDispatchSelection(SecurityRules rules, SubjectId home, long tick, List<SecurityState.Contact> observations,
            List<SecurityDispatch.Candidate> guards, SecurityDispatch.Reinforcement reinforcement, Map<SubjectId, SecurityState.Response> previous) {
        this.rules = Objects.requireNonNull(rules); this.home = Objects.requireNonNull(home); this.tick = tick;
        this.guards = List.copyOf(guards); this.reinforcement = Objects.requireNonNull(reinforcement); this.previous = Map.copyOf(previous);
        if (guards.stream().map(SecurityDispatch.Candidate::duty).distinct().count() != guards.size()
                || observations.stream().anyMatch(value -> !value.home().equals(home))
                || observations.stream().map(SecurityState.Contact::target).distinct().count() != observations.size())
            throw new IllegalArgumentException("foreign or duplicate dispatch inputs");
        contacts = observations.stream().filter(value -> value.current(tick, rules.investigationTicks())
                        || previous.values().stream().anyMatch(response -> response.retains(value, tick, rules.investigationTicks())))
                .sorted(Comparator.comparing((SecurityState.Contact value) -> !value.current(tick, rules.contactLifetime()))
                        .thenComparing(value -> value.target().kind().wireTag()).thenComparing(value -> value.target().entity())
                        .thenComparing(value -> value.target().dimension())).toList();
        var indexed = new HashMap<CombatTarget, SecurityState.Contact>(); contacts.forEach(value -> indexed.put(value.target(), value)); byTarget = Map.copyOf(indexed);
    }
    public Optional<Map<SubjectId, SecurityState.Response>> advance(PreparationSliceBudget slice) {
        if (completed != null) return Optional.of(completed);
        while (slice.tryAcquire()) {
            switch (phase) {
                case LOCAL -> {
                    if (guard == guards.size()) {
                        budget = SecurityDispatch.budget(rules, Math.max(0, guards.size() - result.size()));
                        guard = 0; phase = Phase.BUDGET; continue;
                    }
                    var defender = guards.get(guard++); var local = defender.localReaction();
                    if (local.isPresent()) {
                        var envelope = local.orElseThrow(); var sight = byTarget.get(envelope.target());
                        if (sight == null || !sight.current(tick, rules.contactLifetime()) || !envelope.contains(new SurfaceAnchor(sight.position())))
                            throw new IllegalArgumentException("local reaction lacks a current bounded contact");
                        put(defender.duty(), response(defender.duty(), envelope));
                    } else {
                        var old = previous.get(defender.duty());
                        if (old != null && old.contact().home().equals(home) && old.engagement().kind().local()
                                && (defender.missionTarget().equals(Optional.of(old.contact().target())) || defender.awaitingMission().equals(Optional.of(old)))) {
                            var sight = byTarget.get(old.contact().target());
                            if (sight != null && old.engagement().contains(new SurfaceAnchor(sight.position()))) put(defender.duty(), old);
                        }
                    }
                }
                case BUDGET -> {
                    if (contact == contacts.size()) { contact = 0; guard = 0; phase = Phase.NEAREST; continue; }
                    var sight = contacts.get(contact); var point = new SurfaceAnchor(sight.position());
                    if (!sight.current(tick, rules.contactLifetime()) || !reinforcement.targets().contains(sight.target())) {
                        contact++; guard = 0; nearby = 0; continue;
                    }
                    if (guard < guards.size()) {
                        var position = guards.get(guard++).position();
                        if (SecurityCoverage.distance(position, point) <= rules.observationRadius()
                                || SecurityCoverage.distance(reinforcement.anchor(), point) <= rules.observationRadius()
                                    && SecurityCoverage.distance(position, reinforcement.anchor()) <= rules.pursuitMargin()) nearby++;
                    } else {
                        long assigned = assignedCounts.getOrDefault(sight.target(), 0);
                        budget = Math.max(budget, (int) Math.max(0, Math.min(nearby, rules.respondersPerThreat()) - assigned));
                        contact++; guard = 0; nearby = 0;
                    }
                }
                case NEAREST -> {
                    if (sent >= budget || slot >= rules.respondersPerThreat() || contacts.isEmpty()) { phase = Phase.COMPLETE; continue; }
                    if (contact == contacts.size()) { contact = 0; slot++; continue; }
                    var sight = contacts.get(contact); var point = new SurfaceAnchor(sight.position());
                    if (!reinforcement.targets().contains(sight.target()) || SecurityCoverage.distance(reinforcement.anchor(), point) > rules.homePursuitLimit()
                            || assignedCounts.getOrDefault(sight.target(), 0) > slot) {
                        nextContact(); continue;
                    }
                    if (guard < guards.size()) {
                        var defender = guards.get(guard++);
                        if (!eligible(defender, sight)) continue;
                        if (nearest == null || closer(defender, nearest, point)) nearest = defender;
                    } else if (nearest == null) nextContact();
                    else { guard = 0; phase = Phase.RETAINED; }
                }
                case RETAINED -> {
                    var sight = contacts.get(contact); var point = new SurfaceAnchor(sight.position());
                    if (guard < guards.size()) {
                        var defender = guards.get(guard++); var old = previous.get(defender.duty());
                        if (eligible(defender, sight) && old != null && old.contact().equals(new SecurityState.ContactKey(home, sight.target()))
                                && SecurityCoverage.distance(defender.position(), point) <= SecurityCoverage.distance(nearest.position(), point) + rules.reassignmentAdvantage()
                                && (retained == null || defender.duty().compareTo(retained.duty()) < 0)) retained = defender;
                    } else {
                        var selected = retained == null ? nearest : retained;
                        put(selected.duty(), response(selected.duty(), new CombatEnvelope(sight.target(), CombatEnvelope.Kind.REINFORCEMENT,
                                reinforcement.anchor(), rules.homePursuitLimit())));
                        sent++; nextContact(); phase = Phase.NEAREST;
                    }
                }
                case COMPLETE -> { completed = Map.copyOf(result); return Optional.of(completed); }
            }
        }
        return Optional.empty();
    }
    private void put(SubjectId duty, SecurityState.Response response) {
        if (result.putIfAbsent(duty, response) != null) throw new IllegalStateException("dispatch assigned the same defender twice");
        assignedCounts.merge(response.contact().target(), 1, Math::addExact);
    }
    private boolean eligible(SecurityDispatch.Candidate defender, SecurityState.Contact sight) {
        if (result.containsKey(defender.duty())) return false;
        var old = previous.get(defender.duty());
        return sight.current(tick, rules.contactLifetime()) || old != null && old.retains(sight, tick, rules.investigationTicks())
                && old.contact().equals(new SecurityState.ContactKey(home, sight.target())) && old.engagement().kind() == CombatEnvelope.Kind.REINFORCEMENT
                && (defender.missionTarget().equals(Optional.of(sight.target())) || defender.awaitingMission().equals(Optional.of(old)));
    }
    private static boolean closer(SecurityDispatch.Candidate a, SecurityDispatch.Candidate b, SurfaceAnchor point) {
        long left = SecurityCoverage.distance(a.position(), point), right = SecurityCoverage.distance(b.position(), point);
        return left < right || left == right && a.duty().compareTo(b.duty()) < 0;
    }
    private void nextContact() { contact++; guard = 0; nearest = null; retained = null; }
    private SecurityState.Response response(SubjectId duty, CombatEnvelope envelope) {
        var key = new SecurityState.ContactKey(home, envelope.target()); var old = previous.get(duty);
        if (old == null || !old.contact().equals(key)) return new SecurityState.Response(duty, key, tick, envelope);
        return old.engagement().equals(envelope) ? old : new SecurityState.Response(duty, key, tick, envelope, old.investigation());
    }
}
