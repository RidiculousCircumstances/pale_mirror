package io.farfrontier.palemirror.frontier.v3.model.security;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementProjection;
import java.util.*;

/** A settlement's complete dispatch inputs and one derived allocation. Construction
 * selects policy; publication compares facts and dated knowledge without selecting again. */
public final class SecurityAllocation {
    public static final int MAX_AREAS = 65_535;
    public record Defender(GuardDuty duty, SurfaceAnchor position, boolean eligible, Optional<SecurityState.Response> awaitingMission) {
        public Defender(GuardDuty duty, SurfaceAnchor position, boolean eligible) { this(duty, position, eligible, Optional.empty()); }
        public Defender {
            Objects.requireNonNull(duty); Objects.requireNonNull(position); Objects.requireNonNull(awaitingMission);
            if (awaitingMission.filter(response -> !eligible || !response.duty().equals(duty.id())
                    || !response.contact().home().equals(duty.home()) || duty.mission().flatMap(GuardMission::response).equals(Optional.of(response.contact().target()))).isPresent())
                throw new IllegalArgumentException("pending response requires its exact eligible unstarted duty");
        }
    }
    public record Inputs(SubjectId home, SecurityRules rules, SurfaceAnchor anchor,
            List<CombatReactionPolicy.Area> areas, List<Defender> defenders, SecurityState knowledge, boolean coverageEnabled, long travelTicksPerEdge) {
        public Inputs {
            Objects.requireNonNull(home); Objects.requireNonNull(rules); Objects.requireNonNull(anchor); Objects.requireNonNull(knowledge);
            areas = List.copyOf(areas); defenders = List.copyOf(defenders);
            if (travelTicksPerEdge < 1 || defenders.size() > SimulationCapacity.MAX_RESIDENTS || areas.size() > MAX_AREAS
                    || defenders.stream().map(d -> d.duty().id()).distinct().count() != defenders.size()
                    || defenders.stream().anyMatch(d -> !d.duty().home().equals(home))
                    || !knowledge.hostility().isEmpty()
                    || knowledge.contacts().keySet().stream().anyMatch(key -> !key.home().equals(home))
                    || knowledge.responses().values().stream().anyMatch(r -> !r.contact().home().equals(home))
                    || knowledge.awareness().sights().keySet().stream().anyMatch(key -> !key.scope().equals(home))
                    || knowledge.awareness().harms().keySet().stream().anyMatch(key -> !key.scope().equals(home)))
                throw new IllegalArgumentException("foreign or unbounded security allocation inputs");
        }
    }

    public static Inputs inputs(FrontierWorldState state, SubjectId home, long tick) {
        var settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), home);
        var rules = state.bootstrap().ruleset().security();
        var duties = GuardEquipment.in(state, home);
        var living = duties.stream().filter(d -> state.actorLocations().get(d.execution().actorId()).condition().status() == ActorLifeStatus.ALIVE).toList();
        var permitted = SettlementWorkPolicy.permissions(state, home);
        var defenders = new ArrayList<Defender>();
        for (var duty : living) {
            var actor = duty.execution().actorId();
            var authority = state.actorExecutions().actors().get(actor);
            boolean eligible = permitted.permits(ResidentWorkKind.GUARD, actor)
                    && duty.phase() == GuardDuty.Phase.ON_DUTY && GuardEquipment.held(state, duty)
                    && authority != null && authority.current().equals(Optional.of(duty.execution()));
            defenders.add(new Defender(duty, ActorMovementProjection.bodyAt(state, actor, tick).supportingSurface(), eligible));
        }
        var contacts = state.security().contactsIn(home);
        var contactMap = new LinkedHashMap<SecurityState.ContactKey, SecurityState.Contact>();
        contacts.forEach(c -> contactMap.put(new SecurityState.ContactKey(home, c.target()), c));
        long revision = contacts.stream().mapToLong(SecurityState.Contact::revision).max().orElse(0L);
        var knowledge = new SecurityState(Map.of(), contactMap, state.security().responsesIn(home), revision,
                state.security().awareness().inScope(home));
        var areas = ProtectionObligations.read(state, home).stream()
                .map(t -> new CombatReactionPolicy.Area(t.observationAnchor(), rules.pursuitMargin())).toList();
        return new Inputs(home, rules, new SurfaceAnchor(settlement.anchor()), areas, defenders, knowledge,
                state.bootstrap().ruleset().labour().entries().containsKey(ResidentWorkKind.GUARD),
                state.bootstrap().ruleset().resourceHarvestColdTravelTicksPerEdge());
    }

    private final Inputs inputs;
    private final long evaluatedAt;
    private final Map<SubjectId, SecurityState.Response> selected;

    private SecurityAllocation(Inputs inputs, long evaluatedAt, Map<SubjectId, SecurityState.Response> selected) {
        this.inputs = Objects.requireNonNull(inputs);
        if (evaluatedAt < 0) throw new IllegalArgumentException("negative security evaluation clock");
        this.evaluatedAt = evaluatedAt;
        this.selected = Map.copyOf(selected);
    }
    /** Recovery reconstructs the policy proof from its persisted immutable facts. */
    public static SecurityAllocation prepare(Inputs inputs, long atTick) { return new Calculation(inputs, atTick).advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()).orElseThrow(); }
    public Inputs inputs() { return inputs; }
    public long evaluatedAt() { return evaluatedAt; }

    /** One defender reaction or dispatch comparison per work item, with the same policy as synchronous callers. */
    public static final class Calculation {
        private final Inputs inputs;
        private final long tick;
        private final List<SecurityState.Contact> contacts;
        private final List<CombatAwareness.Harm> harms;
        private final List<SecurityDispatch.Candidate> guards = new ArrayList<>();
        private final Set<CombatTarget> targets = new HashSet<>();
        private int defender, contact;
        private Integer staffing;
        private SecurityDispatchSelection dispatch;
        private SecurityAllocation completed;
        public Calculation(Inputs inputs, long tick) {
            this.inputs = Objects.requireNonNull(inputs); this.tick = tick;
            if (tick < 0) throw new IllegalArgumentException("negative security evaluation clock");
            contacts = inputs.knowledge().contactsIn(inputs.home()); harms = inputs.knowledge().awareness().harmsIn(inputs.home());
        }
        public Optional<SecurityAllocation> advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
            if (completed != null) return Optional.of(completed);
            if (staffing == null) {
                if (!budget.tryAcquire()) return Optional.empty();
                staffing = SecurityCoverage.required(inputs.rules(), inputs.travelTicksPerEdge(), inputs.coverageEnabled(), inputs.anchor(),
                        inputs.areas().stream().map(CombatReactionPolicy.Area::anchor).toList());
            }
            while (defender < Math.min(staffing, inputs.defenders().size())) {
                if (!budget.tryAcquire()) return Optional.empty();
                var read = inputs.defenders().get(defender++); if (!read.eligible()) continue;
                var duty = read.duty(); var actor = duty.execution().actorId(); var rules = inputs.rules();
                var threats = contacts.stream().filter(value -> value.current(tick, rules.contactLifetime()))
                        .map(value -> new CombatReactionPolicy.Threat(value.target(), new SurfaceAnchor(value.position()),
                                inputs.knowledge().awareness().sight(inputs.home(), actor, value.target()),
                                harms.stream().filter(harm -> harm.key().attacker().equals(value.target())).toList())).toList();
                var local = CombatReactionPolicy.choose(rules.reactionRules(), actor, read.position(), inputs.areas(), threats,
                        inputs.knowledge().response(duty.id()).map(SecurityState.Response::engagement), tick);
                guards.add(new SecurityDispatch.Candidate(duty.id(), read.position(), duty.mission().flatMap(GuardMission::response), local, read.awaitingMission()));
            }
            while (contact < contacts.size()) {
                if (!budget.tryAcquire()) return Optional.empty();
                var read = contacts.get(contact++); var point = new SurfaceAnchor(read.position());
                if (SecurityCoverage.distance(inputs.anchor(), point) <= inputs.rules().homePursuitLimit()
                        && inputs.areas().stream().anyMatch(area -> area.contains(point))) targets.add(read.target());
            }
            if (dispatch == null) dispatch = new SecurityDispatchSelection(inputs.rules(), inputs.home(), tick, contacts, guards,
                    new SecurityDispatch.Reinforcement(inputs.anchor(), targets), inputs.knowledge().responses());
            var selected = dispatch.advance(budget);
            if (selected.isEmpty()) return Optional.empty();
            completed = new SecurityAllocation(inputs, tick, selected.orElseThrow()); return Optional.of(completed);
        }
    }

    /** Crossing any policy lifetime requires a new calculation, even without a publication. */
    public boolean timeValid(long tick) {
        if (tick < evaluatedAt) return false;
        var rules = inputs.rules(); var knowledge = inputs.knowledge();
        for (var contact : knowledge.contacts().values())
            if (contact.current(tick, rules.contactLifetime()) != contact.current(evaluatedAt, rules.contactLifetime())
                    || contact.current(tick, rules.investigationTicks()) != contact.current(evaluatedAt, rules.investigationTicks())) return false;
        for (var sight : knowledge.awareness().sights().values())
            if (sight.current(tick, rules.contactLifetime()) != sight.current(evaluatedAt, rules.contactLifetime())
                    || sight.current(tick, rules.investigationTicks()) != sight.current(evaluatedAt, rules.investigationTicks())) return false;
        for (var harm : knowledge.awareness().harms().values())
            if (harm.current(tick, rules.harmMemoryTicks()) != harm.current(evaluatedAt, rules.harmMemoryTicks())) return false;
        for (var response : knowledge.responses().values()) {
            var contact = knowledge.contacts().get(response.contact());
            if (response.retains(contact, tick, rules.investigationTicks()) != response.retains(contact, evaluatedAt, rules.investigationTicks())) return false;
        }
        return true;
    }
    public boolean matches(FrontierWorldState state, long tick) {
        return timeValid(tick) && inputs.equals(inputs(state, inputs.home(), tick));
    }
    /** New assignments are dated at publication; retained assignments keep their own history. */
    public Map<SubjectId, SecurityState.Response> responsesAt(long tick) {
        if (!timeValid(tick)) throw new IllegalArgumentException("security allocation crossed its evaluation window");
        var result = new LinkedHashMap<SubjectId, SecurityState.Response>();
        selected.forEach((id, response) -> result.put(id, Objects.equals(inputs.knowledge().responses().get(id), response)
                ? response : new SecurityState.Response(id, response.contact(), tick, response.engagement(), response.investigation())));
        return Map.copyOf(result);
    }
    public boolean expiredAt(long tick) {
        var rules = inputs.rules(); var knowledge = inputs.knowledge();
        return knowledge.awareness().needsPruning(inputs.home(), tick, rules.investigationTicks(), rules.harmMemoryTicks())
                || knowledge.contactsIn(inputs.home()).stream().anyMatch(c -> !c.current(tick, rules.investigationTicks())
                    && knowledge.responses().values().stream().noneMatch(response -> response.retains(c, tick, rules.investigationTicks())));
    }
    public boolean activeAt(long tick) {
        return !inputs.knowledge().awareness().harmsIn(inputs.home()).isEmpty()
                || inputs.knowledge().contactsIn(inputs.home()).stream().anyMatch(c -> c.current(tick, inputs.rules().investigationTicks())
                    || inputs.knowledge().responses().values().stream().anyMatch(response -> response.retains(c, tick, inputs.rules().investigationTicks())));
    }
    @Override public boolean equals(Object other) {
        return other instanceof SecurityAllocation value && evaluatedAt == value.evaluatedAt && inputs.equals(value.inputs);
    }
    @Override public int hashCode() { return Objects.hash(inputs, evaluatedAt); }
}
