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
            boolean visible, CombatThreatObservation threat, Optional<CombatFacing> facing, Set<SurfaceAnchor> failed,
            OwnedEncounterState coordination, List<CombatOrder> peers, long tick) {
        Input { failed = Set.copyOf(failed); peers = List.copyOf(peers); Objects.requireNonNull(coordination); }
        Reaction reaction() {
            var rules = geometrySource.bootstrap().ruleset(); var duty = appointment.duty();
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
            if (envelope.isEmpty()) return new Reaction(mission, assignment, envelope, Optional.empty());
            var contact = home.security().contact(duty.home(), envelope.orElseThrow().target());
            var order = order(rules, duty, home, resident.profile().orElseThrow(), body, origin, tick).orElse(null);
            if (order == null || !mission.response().equals(Optional.of(contact.target()))) {
                // Contact selection is separate from bounded physical station selection.
                order = new CombatOrder(duty.execution(), duty.revision(), duty.weapon(), new CombatPartyId(duty.home()), envelope.orElseThrow(),
                        new SurfaceAnchor(contact.position()), contact.atTick(), rules.security().contactLifetime(), origin, body.location().navigationProfile(), Optional.empty(),
                        rules.melee().styles().require(resident.profile().orElseThrow().combatStyle()), resident.profile().orElseThrow().combatProfile(), use(duty.method()));
            }
            return new Reaction(mission, assignment, envelope, Optional.of(order));
        }
        Result calculate() {
            var rules = geometrySource.bootstrap().ruleset(); var duty = appointment.duty();
            var knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(geometrySource, duty.home(), List.of()).forProfile(body.location().navigationProfile());
            var reaction = reaction(); var mission = reaction.mission(); var assignment = reaction.assignment(); var envelope = reaction.envelope();
            if (reaction.order().isEmpty()) {
                if (mission.response().isPresent()) return new Result(this, knowledge, Optional.empty(), Optional.empty(), "INVESTIGATION", Purpose.INVESTIGATION);
                return new Result(this, knowledge, Optional.empty(), Optional.empty(), "COVERAGE", Purpose.COVERAGE);
            }
            var contact = home.security().contact(duty.home(), envelope.orElseThrow().target()); var order = reaction.order().orElseThrow();
            var retained = home.security().response(duty.id()).map(SecurityState.Response::engagement);
            var mechanical = combat.mechanics().observed(new CombatState.Armament(duty.execution(), duty.weapon(), weapon));
            boolean opportunity = visible && MeleeTactics.opportunity(weapon, MeleeTactics.attack(weapon, distance, separating, rules.melee()), distance, rules.melee());
            mechanical = mechanical.stance(new MeleeStance(actuation, order.target(), visible && distance <= weapon.reach(), opportunity, tick, facing, threat));
            var observation = new EncounterParticipant(order, actuation, weapon, mechanical.stances().get(duty.id()), targetIncarnation);
            var group = coordination.plans().get(CombatEngagement.Key.of(order));
            if (group != null) mechanical = mechanical.withEngagement(group);
            if (mission.response().equals(Optional.of(order.target())) && mechanical.pending().isEmpty() && visible && opportunity
                    && !mechanical.recovering(duty.id(), tick) && targetIncarnation > 0) {
                var attack = MeleeTactics.attack(mechanical, order, actuation, targetIncarnation, tick, weapon, distance, separating, lateral, rules.melee());
                if (!mechanical.affords(duty.id(), tick, CombatMechanics.cost(order.profile(), rules.melee().readiness().cost(attack)), rules.melee())) attack = order.fallback();
                if (order.permitsStrike(attack) && CombatMechanics.unlocked(order.profile(), weapon, attack)
                        && mechanical.affords(duty.id(), tick, CombatMechanics.cost(order.profile(), rules.melee().readiness().cost(attack)), rules.melee())
                        && group != null && group.participants().containsKey(duty.id())
                        && group.participants().get(duty.id()).execution().equals(duty.execution())
                        && (attack != MeleeAttack.LUNGE || group.permits(order, actuation, tick, rules.melee().engagements()))
                        && coordination.committed().values().stream().filter(value -> value.strike().target().equals(observation.order().target())).count() < rules.melee().engagements().maximumWaveSize()) {
                    var item = equipment();
                    var strike = new MeleeStrike(duty.id(), duty.revision(), actuation, order.target(), duty.weapon(), item.item().condition(), weapon, attack,
                            targetIncarnation, Math.incrementExact(combat.lastAttempt()), tick, order.profile(), List.of());
                    var request = new MeleeEquipmentUse.Prepared(item.owner(), new OwnerOperationId(combat.owner(), OwnerOperationId.Kind.MELEE_EQUIPMENT_USE,
                            strike.attemptOrdinal()), appointment.reservation(), item.revision(), item.item(), strike, attackerIncarnation);
                    return new Result(this, knowledge, Optional.empty(), Optional.of(new Strike(request, order)), "CONTACT_ATTACK").observed(observation);
                }
            }
            if (combat.busy()) return new Result(this, knowledge, Optional.empty(), Optional.empty(), "RETAINED_STRIKE").observed(observation);
            var sector = MeleeTactics.sector(mechanical, order, tick, rules.melee());
            var claimed = peers.stream().filter(peer -> !peer.execution().equals(duty.execution())).flatMap(peer -> peer.station().stream()).collect(java.util.stream.Collectors.toSet());
            var retainedStation = mission.response().equals(Optional.of(order.target())) && !failed.contains(mission.station())
                    && knowledge.clearStation(mission.station()) && knowledge.geometry().traversalPenalty(mission.station()) == 0
                    && GuardCombatStations.available(home, duty.execution(), mission.station())
                    && !claimed.contains(mission.station()) && MeleePositions.retains(order, weapon, mission.station(), sector, rules.melee())
                    ? Optional.of(mission.station()) : Optional.<SurfaceAnchor>empty();
            var selected = retainedStation;
            if (selected.isEmpty()) {
                var candidates = new ArrayList<SurfaceAnchor>();
                int radius = CombatApproach.arc(order, sector, rules.melee().engagements()) ? rules.melee().engagements().outerRadius() + 1 : (int) Math.ceil(weapon.reach());
                for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
                    if (x == 0 && z == 0) continue;
                    for (var station : knowledge.geometry().surfacesAt(contact.position().x() + x, contact.position().z() + z))
                        if (!failed.contains(station) && knowledge.clearStation(station) && GuardCombatStations.available(home, duty.execution(), station)) candidates.add(station);
                }
                var ranked = MeleePositions.rankApproach(order, weapon, candidates, peers, sector, rules.melee(), facing);
                // Preserve the shared planner's stable terrain preference before
                // tactical tie-breaking; decorative raised contacts are not flat ground.
                selected = ranked.stream().sorted(Comparator.comparingInt(knowledge.geometry()::traversalPenalty)).findFirst();
            }
            if (selected.isEmpty()) return new Result(this, knowledge, Optional.empty(), Optional.empty(), "WAITING_ATTACK_STATION").observed(observation);
            var response = assignment.filter(value -> value.contact().target().equals(contact.target()) && value.engagement().equals(envelope.orElseThrow()))
                    .orElseGet(() -> new SecurityState.Response(duty.id(), new SecurityState.ContactKey(duty.home(), contact.target()), tick, envelope.orElseThrow(),
                            assignment.filter(value -> value.contact().target().equals(contact.target())).flatMap(SecurityState.Response::investigation)));
            if (mission.stage() != GuardMission.Stage.INTERCEPT || !mission.response().equals(Optional.of(contact.target()))
                    || !mission.station().equals(selected.orElseThrow())
                    || retained.filter(envelope.orElseThrow()::equals).isEmpty())
                return new Result(this, knowledge, Optional.of(new GuardRecruitmentEvent.MissionChanged(duty.id(), duty.revision(),
                        mission.responding(selected.orElseThrow(), contact.target()), Optional.of(response), tick)), Optional.empty(), "INTERCEPT").observed(observation);
            return new Result(this, knowledge, Optional.empty(), Optional.empty(), "PURSUIT").observed(observation);
        }
    }
    record Reaction(GuardMission mission, Optional<SecurityState.Response> assignment, Optional<CombatEnvelope> envelope, Optional<CombatOrder> order) { }
    record Strike(MeleeEquipmentUse.Prepared request, CombatOrder permission) { }
    enum Purpose { COMBAT, COVERAGE, INVESTIGATION }
    record Result(Input input, KnownPedestrianRouteKnowledge knowledge, Optional<GuardRecruitmentEvent.MissionChanged> mission,
            Optional<Strike> strike, String gate, Purpose purpose, Optional<EncounterParticipant> observation) {
        Result(Input input, KnownPedestrianRouteKnowledge knowledge, Optional<GuardRecruitmentEvent.MissionChanged> mission, Optional<Strike> strike, String gate) {
            this(input, knowledge, mission, strike, gate, Purpose.COMBAT, Optional.empty());
        }
        Result(Input input, KnownPedestrianRouteKnowledge knowledge, Optional<GuardRecruitmentEvent.MissionChanged> mission,
                Optional<Strike> strike, String gate, Purpose purpose) {
            this(input, knowledge, mission, strike, gate, purpose, Optional.empty());
        }
        Result observed(EncounterParticipant participant) { return new Result(input, knowledge, mission, strike, gate, purpose, Optional.of(participant)); }
    }
    static Optional<CombatOrder> order(FrontierRuleset rules, GuardDuty duty, GuardRecruitmentState home, ResidentProfile profile,
            ActorActuationFacts body, SurfaceAnchor origin, long tick) {
        var response = home.security().response(duty.id()).orElse(null);
        if (duty.phase() != GuardDuty.Phase.ON_DUTY || response == null) return Optional.empty();
        var contact = home.security().contacts().get(response.contact());
        if (contact == null || !contact.current(tick, rules.security().contactLifetime()) || !response.engagement().contains(new SurfaceAnchor(contact.position()))) return Optional.empty();
        return Optional.of(new CombatOrder(duty.execution(), duty.revision(), duty.weapon(), new CombatPartyId(duty.home()), response.engagement(),
                new SurfaceAnchor(contact.position()), contact.atTick(), rules.security().contactLifetime(), origin, body.location().navigationProfile(),
                duty.mission().map(GuardMission::station), rules.melee().styles().require(profile.combatStyle()), profile.combatProfile(), use(duty.method())));
    }
    private static CombatUse use(CombatMethod method) {
        return switch (method) {
            case MELEE -> meleeUse();
            case CROSSBOW -> new CombatUse.Crossbow(CombatMethod.CROSSBOW, CombatSkillId.CROSSBOW, GuardAmmunition.ARROW);
        };
    }
    private static CombatUse.Melee meleeUse() { return new CombatUse.Melee(CombatMethod.MELEE, CombatSkillId.SWORD, EnumSet.allOf(MeleeAttack.class), MeleeAttack.BASIC_CUT); }
    private FrontierV3OwnedGuardPlanning() { }
}
