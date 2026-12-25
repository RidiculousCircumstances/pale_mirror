package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Guard capability contract; neither a Minecraft sword name nor an imaginary work/wear operation. */
public final class GuardEquipment {
    public static final String RANGED_WEAPON = "pale_mirror:ranged_weapon";
    public static final String MELEE_WEAPON = "pale_mirror:melee_weapon";
    public static final EquipmentRequirement.Capability CAPABILITY = new EquipmentRequirement.Capability(MELEE_WEAPON, 0);
    public static final EquipmentRequirements REQUIREMENTS = EquipmentRequirements.all(Set.of(CAPABILITY));
    public static final EquipmentRequirements RECRUITMENT_REQUIREMENTS = new EquipmentRequirements(List.of(
            Set.of(capability(io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.MELEE)),
            Set.of(capability(io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.CROSSBOW))));
    public static io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentRequirement.Capability capability(
            io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod method) {
        return switch (java.util.Objects.requireNonNull(method)) {
            case MELEE -> CAPABILITY;
            case CROSSBOW -> new io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentRequirement.Capability(RANGED_WEAPON, 0);
        };
    }
    public static io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentRequirements requirements(
            io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod method) {
        return io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentRequirements.all(java.util.Set.of(capability(method)));
    }
    public static int rangedTarget(FrontierWorldState state, SubjectId home, int total) {
        return rangedTarget(state.bootstrap().ruleset().security().rangedGuardPercent(), total);
    }
    public static int rangedTarget(int percent, int total) {
        if (percent < 0 || percent > 75 || total < 0 || total > SimulationCapacity.MAX_RESIDENTS)
            throw new IllegalArgumentException("invalid explicit guard staffing inputs");
        return percent == 0 || total < 2 ? 0 : Math.min(total - 1, Math.max(1, total * percent / 100));
    }
    public static java.util.List<io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod> vacancies(FrontierWorldState state, SubjectId home) {
        return vacancies(state, home, target(state, home));
    }
    /** Reuse a producer's coverage allocation without repeating its territorial search. */
    public static java.util.List<io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod> vacancies(FrontierWorldState state, SubjectId home, int total) {
        if (total < 0 || total > staffingLimit(state.bootstrap().ruleset())) throw new IllegalArgumentException("invalid guard staffing target");
        int ranged = rangedTarget(state, home, total);
        var current = in(state, home).stream().filter(d -> state.actorLocations().get(d.execution().actorId()).condition().status() == ActorLifeStatus.ALIVE).toList();
        var result = new java.util.ArrayList<io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod>();
        for (var method : java.util.List.of(io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.MELEE,
                io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.CROSSBOW)) {
            int wanted = method == io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.CROSSBOW ? ranged : total-ranged;
            if (current.stream().filter(d -> d.method() == method).count() < wanted) result.add(method);
        }
        return java.util.List.copyOf(result);
    }
    public static boolean carried(FrontierWorldState state, GuardDuty duty) {
        var item = state.inventory().items().get(duty.weapon());
        return item != null && item.custody().equals(new InventoryCustody.Actor(duty.execution().actorId()));
    }
    public static boolean held(FrontierWorldState state, GuardDuty duty) {
        var item = state.inventory().items().get(duty.weapon());
        return item != null && item.economicOwnerId().equals(duty.home())
                && carried(state, duty)
                && requirements(duty.method()).serviceable(state.bootstrap().ruleset().tools(), item);
    }
    public static int target(FrontierWorldState state, SubjectId home) {
        return target(state.bootstrap().ruleset(),io.farfrontier.palemirror.frontier.v3.model.security.SecurityCoverage.required(state,home));
    }
    /** Territorial demand may exceed funded simultaneous appointments. Permission
     * pools can also retain workers busy in another family; neither raises this cap. */
    public static int target(FrontierRuleset rules,int coverageDemand) {
        if(coverageDemand<0)throw new IllegalArgumentException("negative guard coverage demand");
        return Math.min(staffingLimit(rules),coverageDemand);
    }
    public static int staffingLimit(FrontierRuleset rules) {
        var entry=rules.labour().entries().get(ResidentWorkKind.GUARD);
        return entry==null?0:entry.targetWorkers();
    }
    private static final ImmutableGroupView<SubjectId,GuardDuty,SubjectId> DUTIES = new ImmutableGroupView<>();
    private static final ImmutableKeyedInputView<SubjectId,List<GuardDuty>> ORDERED_DUTIES = new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);
    public static List<GuardDuty> in(FrontierWorldState state, SubjectId home) {
        var local=DUTIES.unorderedRows(state.bootstrap(),state.strategicPlans().guards(),duty->Set.of(duty.home()),home);
        return ORDERED_DUTIES.getPublished(state.bootstrap(),home,List.of(local),()->local.stream().sorted(Comparator.comparing(GuardDuty::id)).toList());
    }
    private GuardEquipment() { }
}
