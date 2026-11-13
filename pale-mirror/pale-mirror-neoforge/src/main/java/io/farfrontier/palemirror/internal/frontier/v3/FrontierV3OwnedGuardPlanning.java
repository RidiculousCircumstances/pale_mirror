package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** Pure worker input. Existing reaction, technique, ranking and readiness policies consume local owner facts. */
final class FrontierV3OwnedGuardPlanning {
    record Input(FrontierWorldState geometrySource, GuardRecruitmentState home, GuardRecruitmentState.Appointment appointment,
            OwnedCombatState combat, ExactEquipmentState equipment, ResidentAuthorityState resident, ActorActuationFacts body, ActorActuationId actuation,
            SurfaceAnchor origin, WeaponProfile weapon, long attackerIncarnation, long targetIncarnation, double distance, double separating, double lateral,
            boolean visible, CombatThreatObservation threat, Optional<CombatFacing> facing, Set<SurfaceAnchor> failed, long tick) {
        Input { failed = Set.copyOf(failed); }
        Result calculate() {
            var rules = geometrySource.bootstrap().ruleset(); var duty = appointment.duty();
            var knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(geometrySource, duty.home(), List.of()).forProfile(body.location().navigationProfile());
            // A first response can bookmark the actual current place before a
            // peaceful post was selected. It never turns the weapon source into a patrol post.
            var mission = duty.mission().orElseGet(() -> new GuardMission(ProtectedTarget.Kind.SETTLEMENT,
                    duty.home(), origin, 0, 0, GuardMission.Stage.PATROL));
            var awareness = home.security().awareness();
            var threats = home.security().contactsIn(duty.home()).stream().filter(contact -> contact.current(tick, rules.security().contactLifetime()))
                    .map(contact -> new CombatReactionPolicy.Threat(contact.target(), new SurfaceAnchor(contact.position()),
                        awareness.sight(duty.home(), duty.execution().actorId(), contact.target()),
                        awareness.harmsIn(duty.home()).stream().filter(harm -> harm.key().attacker().equals(contact.target())).toList())).toList();
            var retained = home.security().response(duty.id()).map(SecurityState.Response::engagement);
            var local = CombatReactionPolicy.choose(rules.security().reactionRules(), duty.execution().actorId(), origin,
                    List.of(new CombatReactionPolicy.Area(mission.post().station(), rules.security().pursuitMargin())), threats, retained, tick);
            var assignment = home.security().response(duty.id());
            var envelope = local.or(() -> assignment.filter(value -> {
                var contact = home.security().contact(duty.home(), value.contact().target());
                return contact != null && contact.current(tick, rules.security().contactLifetime())
                        && value.engagement().contains(new SurfaceAnchor(contact.position()));
            }).map(SecurityState.Response::engagement));
            if (envelope.isEmpty()) {
                if (mission.response().isPresent()) return new Result(this, knowledge, Optional.empty(), Optional.empty(), "INVESTIGATION", Purpose.INVESTIGATION);
                return new Result(this, knowledge, Optional.empty(), Optional.empty(), "COVERAGE", Purpose.COVERAGE);
            }
            var contact = home.security().contact(duty.home(), envelope.orElseThrow().target());
            var order = order(rules, duty, home, resident.profile().orElseThrow(), body, origin, tick).orElse(null);
            if (order == null || !mission.response().equals(Optional.of(contact.target()))) {
                // Contact selection is separate from bounded physical station selection.
                order = new CombatOrder(duty.execution(), duty.revision(), duty.weapon(), new CombatPartyId(duty.home()), envelope.orElseThrow(),
                        new SurfaceAnchor(contact.position()), contact.atTick(), rules.security().contactLifetime(), origin, body.location().navigationProfile(), Optional.empty(),
                        rules.melee().styles().require(resident.profile().orElseThrow().combatStyle()), resident.profile().orElseThrow().combatProfile(), meleeUse());
            }
            var mechanical = combat.mechanics().observed(new CombatState.Armament(duty.execution(), duty.weapon(), weapon));
            boolean opportunity = visible && MeleeTactics.opportunity(weapon, MeleeTactics.attack(weapon, distance, separating, rules.melee()), distance, rules.melee());
            mechanical = mechanical.stance(new MeleeStance(actuation, order.target(), visible && distance <= weapon.reach(), opportunity, tick, facing, threat));
            if (mission.response().equals(Optional.of(order.target())) && mechanical.pending().isEmpty() && visible && opportunity
                    && !mechanical.recovering(duty.id(), tick) && targetIncarnation > 0) {
                var attack = MeleeTactics.attack(mechanical, order, actuation, targetIncarnation, tick, weapon, distance, separating, lateral, rules.melee());
                if (!mechanical.affords(duty.id(), tick, CombatMechanics.cost(order.profile(), rules.melee().readiness().cost(attack)), rules.melee())) attack = order.fallback();
                if (order.permitsStrike(attack) && CombatMechanics.unlocked(order.profile(), weapon, attack)
                        && mechanical.affords(duty.id(), tick, CombatMechanics.cost(order.profile(), rules.melee().readiness().cost(attack)), rules.melee())) {
                    var item = equipment();
                    var strike = new MeleeStrike(duty.id(), duty.revision(), actuation, order.target(), duty.weapon(), item.item().condition(), weapon, attack,
                            targetIncarnation, Math.incrementExact(combat.lastAttempt()), tick, order.profile(), List.of());
                    var request = new MeleeEquipmentUse.Prepared(item.owner(), new OwnerOperationId(combat.owner(), OwnerOperationId.Kind.MELEE_EQUIPMENT_USE,
                            strike.attemptOrdinal()), appointment.reservation(), item.revision(), item.item(), strike, attackerIncarnation);
                    return new Result(this, knowledge, Optional.empty(), Optional.of(new Strike(request, order)), "CONTACT_ATTACK");
                }
            }
            if (combat.pending().isPresent()) return new Result(this, knowledge, Optional.empty(), Optional.empty(), "RETAINED_STRIKE");
            var retainedStation = mission.response().equals(Optional.of(order.target())) && !failed.contains(mission.station())
                    && MeleePositions.legal(order, weapon, mission.station()) ? Optional.of(mission.station()) : Optional.<SurfaceAnchor>empty();
            var selected = retainedStation;
            if (selected.isEmpty()) {
                var candidates = new ArrayList<SurfaceAnchor>(); int radius = (int) Math.ceil(weapon.reach());
                for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
                    if (x == 0 && z == 0) continue;
                    for (var station : knowledge.geometry().surfacesAt(contact.position().x() + x, contact.position().z() + z))
                        if (!failed.contains(station) && knowledge.clearStation(station) && MeleePositions.legal(order, weapon, station)) candidates.add(station);
                }
                var ranked = MeleePositions.rank(order, weapon, candidates, List.of(), MeleeTactics.sector(mechanical, order, tick, rules.melee()), rules.melee(), facing);
                selected = ranked.stream().findFirst();
            }
            if (selected.isEmpty()) return new Result(this, knowledge, Optional.empty(), Optional.empty(), "WAITING_ATTACK_STATION");
            var response = assignment.filter(value -> value.contact().target().equals(contact.target()) && value.engagement().equals(envelope.orElseThrow()))
                    .orElseGet(() -> new SecurityState.Response(duty.id(), new SecurityState.ContactKey(duty.home(), contact.target()), tick, envelope.orElseThrow()));
            if (mission.stage() != GuardMission.Stage.INTERCEPT || !mission.response().equals(Optional.of(contact.target()))
                    || !mission.station().equals(selected.orElseThrow())
                    || retained.filter(envelope.orElseThrow()::equals).isEmpty())
                return new Result(this, knowledge, Optional.of(new GuardRecruitmentEvent.MissionChanged(duty.id(), duty.revision(),
                        mission.responding(selected.orElseThrow(), contact.target()), Optional.of(response), tick)), Optional.empty(), "INTERCEPT");
            return new Result(this, knowledge, Optional.empty(), Optional.empty(), "PURSUIT");
        }
    }
    record Strike(MeleeEquipmentUse.Prepared request, CombatOrder permission) { }
    enum Purpose { COMBAT, COVERAGE, INVESTIGATION }
    record Result(Input input, KnownPedestrianRouteKnowledge knowledge, Optional<GuardRecruitmentEvent.MissionChanged> mission,
            Optional<Strike> strike, String gate, Purpose purpose) {
        Result(Input input, KnownPedestrianRouteKnowledge knowledge, Optional<GuardRecruitmentEvent.MissionChanged> mission, Optional<Strike> strike, String gate) {
            this(input, knowledge, mission, strike, gate, Purpose.COMBAT);
        }
    }
    static Optional<CombatOrder> order(FrontierRuleset rules, GuardDuty duty, GuardRecruitmentState home, ResidentProfile profile,
            ActorActuationFacts body, SurfaceAnchor origin, long tick) {
        var response = home.security().response(duty.id()).orElse(null);
        if (duty.phase() != GuardDuty.Phase.ON_DUTY || duty.method() != CombatMethod.MELEE || response == null) return Optional.empty();
        var contact = home.security().contacts().get(response.contact());
        if (contact == null || !contact.current(tick, rules.security().contactLifetime()) || !response.engagement().contains(new SurfaceAnchor(contact.position()))) return Optional.empty();
        return Optional.of(new CombatOrder(duty.execution(), duty.revision(), duty.weapon(), new CombatPartyId(duty.home()), response.engagement(),
                new SurfaceAnchor(contact.position()), contact.atTick(), rules.security().contactLifetime(), origin, body.location().navigationProfile(),
                duty.mission().map(GuardMission::station), rules.melee().styles().require(profile.combatStyle()), profile.combatProfile(), meleeUse()));
    }
    private static CombatUse.Melee meleeUse() { return new CombatUse.Melee(CombatMethod.MELEE, CombatSkillId.SWORD, EnumSet.allOf(MeleeAttack.class), MeleeAttack.BASIC_CUT); }
    private FrontierV3OwnedGuardPlanning() { }
}
