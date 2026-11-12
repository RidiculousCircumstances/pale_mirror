package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** Recruitment readiness belongs to guard policy. Revalidation checks its
 * retained territorial inputs, never recomputes the coverage allocation. */
final class GuardWorkAvailability {
    private record Guard(SubjectId duty, ActorExecutionId execution, CombatMethod method, ActorLifeStatus life) { }
    private record Inputs(List<Guard> guards, Optional<ProtectionObligations.Read> coverage, Map<CombatMethod, Boolean> stock) {
        boolean available() { return stock.values().stream().anyMatch(Boolean::booleanValue); }
        boolean current(FrontierWorldState state, SubjectId home) {
            return guards.equals(GuardWorkAvailability.guards(state, home)) && coverage.map(read -> read.current(state, home)).orElse(true)
                    && stock.equals(equipment(state, home, stock.keySet()));
        }
    }
    private static List<Guard> guards(FrontierWorldState state, SubjectId home) {
        return GuardEquipment.in(state, home).stream().map(duty -> new Guard(duty.id(), duty.execution(), duty.method(),
                state.actorLocations().get(duty.execution().actorId()).condition().status())).toList();
    }
    private static Map<CombatMethod, Boolean> equipment(FrontierWorldState state, SubjectId home, Set<CombatMethod> methods) {
        var claims = WorkEquipmentClaimComposition.reserved(state);
        var result = new EnumMap<CombatMethod, Boolean>(CombatMethod.class);
        for (var method : methods) result.put(method,
                WorkEquipmentSelection.hasAvailable(state, home, GuardEquipment.requirements(method), claims));
        return Map.copyOf(result);
    }
    private static Inputs capture(FrontierWorldState state, SubjectId home) {
        var guards = guards(state, home);
        long living = guards.stream().filter(guard -> guard.life() == ActorLifeStatus.ALIVE).count();
        ProtectionObligations.Read coverage = null;
        Map<CombatMethod, Boolean> equipment = Map.of();
        if (living < GuardEquipment.staffingLimit(state.bootstrap().ruleset())) {
            var calculation = ProtectionObligations.prepare(state, home);
            if (!calculation.advance(PreparationSliceBudget.inline())) throw new IllegalStateException("inline guard coverage unfinished");
            coverage = calculation.result();
            var rules = state.bootstrap().ruleset();
            int target = GuardEquipment.target(rules, SecurityCoverage.required(rules.security(), rules.resourceHarvestColdTravelTicksPerEdge(),
                    rules.labour().entries().containsKey(ResidentWorkKind.GUARD),
                    new SurfaceAnchor(FrontierWorldStateSupport.settlement(state.bootstrap(), home).anchor()),
                    coverage.targets().stream().map(ProtectedTarget::observationAnchor).toList()));
            if (living < target) {
                equipment = equipment(state, home, Set.copyOf(GuardEquipment.vacancies(state, home, target)));
            }
        }
        return new Inputs(guards, Optional.ofNullable(coverage), equipment);
    }
    static boolean available(FrontierWorldState state, SubjectId home) { return capture(state, home).available(); }
    static ResidentWorkAvailabilityPort.Read read(FrontierWorldState state, ResidentProfile resident, long tick) {
        var inputs = capture(state, resident.settlementId());
        return new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.GUARD, tick,
                inputs.available(), java.util.Optional.empty(), (current, now) -> inputs.current(current, resident.settlementId()));
    }
    private GuardWorkAvailability() { }
}
