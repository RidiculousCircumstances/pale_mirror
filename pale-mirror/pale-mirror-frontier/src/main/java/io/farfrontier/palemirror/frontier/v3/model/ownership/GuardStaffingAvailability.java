package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import java.util.*;

/** Executable security places, distinct from the territorial demand that orders weapons. */
public final class GuardStaffingAvailability {
    public record Weapon(SubjectId item, Set<CombatMethod> methods) {
        public Weapon { Objects.requireNonNull(item); methods = Set.copyOf(methods); if (methods.isEmpty()) throw new IllegalArgumentException("weapon has no usable method"); }
    }
    private GuardStaffingAvailability() { }

    public static Optional<Weapon> recruitable(FrontierRuleset rules, GuardRecruitmentState security,
            Optional<GuardRecruitmentOffer> offered, ExactEquipmentState item, boolean nativePresent, boolean ammunitionOwner) {
        if (!nativePresent || item.retired() || item.groundLoss().active() || item.containerMove().pending().isPresent()
                || item.reservation().isPresent() || item.transfer().isPresent() || item.combatPending() || item.death().pending().isPresent()
                || security.appointments().values().stream().anyMatch(value -> value.duty().weapon().equals(item.item().id()))
                || security.pending().filter(value -> value.offer().item().id().equals(item.item().id())).isPresent()
                || offered.filter(value -> value.item().id().equals(item.item().id())).isPresent()) return Optional.empty();
        var methods = EnumSet.noneOf(CombatMethod.class);
        for (var method : CombatMethod.values()) if ((method != CombatMethod.CROSSBOW || ammunitionOwner)
                && GuardEquipment.requirements(method).serviceable(rules.tools(), item.item())) methods.add(method);
        return methods.isEmpty() ? Optional.empty() : Optional.of(new Weapon(item.item().id(), methods));
    }

    public static int staffable(int target, GuardRecruitmentState security, Optional<GuardRecruitmentOffer> offered, Collection<Weapon> available) {
        if (target < 0 || target > security.policy().staffingLimit()) throw new IllegalArgumentException("invalid security target");
        var retained = new HashMap<SubjectId, CombatMethod>();
        var committedWeapons = new HashSet<SubjectId>();
        security.appointments().values().forEach(value -> {
            retained.put(value.duty().execution().actorId(), value.duty().method()); committedWeapons.add(value.duty().weapon());
        });
        security.pending().map(GuardRecruitmentState.Pending::offer).ifPresent(value -> retain(retained, committedWeapons, value));
        offered.ifPresent(value -> retain(retained, committedWeapons, value));
        int rangedTarget = security.policy().rangedTarget(target);
        int melee = Math.max(0, target - rangedTarget - (int) retained.values().stream().filter(value -> value == CombatMethod.MELEE).count());
        int ranged = Math.max(0, rangedTarget - (int) retained.values().stream().filter(value -> value == CombatMethod.CROSSBOW).count());
        // One exact item may support both methods, but can back only one appointment.
        var weapons = new HashMap<SubjectId, Set<CombatMethod>>();
        available.stream().filter(value -> !committedWeapons.contains(value.item())).forEach(value -> weapons.putIfAbsent(value.item(), value.methods()));
        int meleeOnly = 0, rangedOnly = 0, shared = 0;
        for (var methods : weapons.values()) {
            if (methods.size() > 1) shared++;
            else if (methods.contains(CombatMethod.MELEE)) meleeOnly++;
            else rangedOnly++;
        }
        int m = Math.min(melee, meleeOnly), r = Math.min(ranged, rangedOnly);
        return retained.size() + m + r + Math.min(shared, melee - m + ranged - r);
    }
    private static void retain(Map<SubjectId, CombatMethod> people, Set<SubjectId> weapons, GuardRecruitmentOffer offer) {
        people.putIfAbsent(offer.residentAuthority().subject(), offer.method()); weapons.add(offer.item().id());
    }
}
