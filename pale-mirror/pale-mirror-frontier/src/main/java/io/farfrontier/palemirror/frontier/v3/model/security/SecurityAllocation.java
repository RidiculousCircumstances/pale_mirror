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
    public record Defender(GuardDuty duty, SurfaceAnchor position, boolean eligible) {
        public Defender { Objects.requireNonNull(duty); Objects.requireNonNull(position); }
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

    private SecurityAllocation(Inputs inputs, long evaluatedAt) {
        this.inputs = Objects.requireNonNull(inputs);
        if (evaluatedAt < 0) throw new IllegalArgumentException("negative security evaluation clock");
        this.evaluatedAt = evaluatedAt;
        this.selected = select(inputs, evaluatedAt);
    }
    /** Recovery reconstructs the policy proof from its persisted immutable facts. */
    public static SecurityAllocation prepare(Inputs inputs, long atTick) { return new SecurityAllocation(inputs, atTick); }
    public Inputs inputs() { return inputs; }
    public long evaluatedAt() { return evaluatedAt; }

    private static Map<SubjectId, SecurityState.Response> select(Inputs inputs, long tick) {
        var knowledge = inputs.knowledge(); var rules = inputs.rules();
        var contacts = knowledge.contactsIn(inputs.home());
        var harms = knowledge.awareness().harmsIn(inputs.home());
        int staffing = SecurityCoverage.required(rules, inputs.travelTicksPerEdge(), inputs.coverageEnabled(), inputs.anchor(),
                inputs.areas().stream().map(CombatReactionPolicy.Area::anchor).toList());
        var guards = inputs.defenders().stream().limit(staffing).filter(Defender::eligible).map(defender -> {
            var duty = defender.duty(); var actor = duty.execution().actorId();
            var threats = contacts.stream().filter(c -> c.current(tick, rules.contactLifetime()))
                    .map(c -> new CombatReactionPolicy.Threat(c.target(), new SurfaceAnchor(c.position()),
                            knowledge.awareness().sight(inputs.home(), actor, c.target()),
                            harms.stream().filter(h -> h.key().attacker().equals(c.target())).toList())).toList();
            var local = CombatReactionPolicy.choose(rules.reactionRules(), actor, defender.position(), inputs.areas(), threats,
                    knowledge.response(duty.id()).map(SecurityState.Response::engagement), tick);
            return new SecurityDispatch.Candidate(duty.id(), defender.position(), duty.mission().flatMap(GuardMission::response), local);
        }).toList();
        var reinforcement = new SecurityDispatch.Reinforcement(inputs.anchor(), contacts.stream()
                .filter(c -> SecurityCoverage.distance(inputs.anchor(), new SurfaceAnchor(c.position())) <= rules.homePursuitLimit()
                        && inputs.areas().stream().anyMatch(area -> area.contains(new SurfaceAnchor(c.position()))))
                .map(SecurityState.Contact::target).collect(java.util.stream.Collectors.toSet()));
        return SecurityDispatch.select(rules, inputs.home(), tick, contacts, guards, reinforcement, knowledge.responses());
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
                ? response : new SecurityState.Response(id, response.contact(), tick, response.engagement())));
        return Map.copyOf(result);
    }
    public boolean expiredAt(long tick) {
        var rules = inputs.rules(); var knowledge = inputs.knowledge();
        return knowledge.awareness().needsPruning(inputs.home(), tick, rules.investigationTicks(), rules.harmMemoryTicks())
                || knowledge.contactsIn(inputs.home()).stream().anyMatch(c -> !c.current(tick, rules.investigationTicks()));
    }
    public boolean activeAt(long tick) {
        return !inputs.knowledge().awareness().harmsIn(inputs.home()).isEmpty()
                || inputs.knowledge().contactsIn(inputs.home()).stream().anyMatch(c -> c.current(tick, inputs.rules().investigationTicks()));
    }
    @Override public boolean equals(Object other) {
        return other instanceof SecurityAllocation value && evaluatedAt == value.evaluatedAt && inputs.equals(value.inputs);
    }
    @Override public int hashCode() { return Objects.hash(inputs, evaluatedAt); }
}
