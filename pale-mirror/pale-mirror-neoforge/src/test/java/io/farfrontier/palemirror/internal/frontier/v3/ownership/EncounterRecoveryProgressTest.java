package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Lost replies/recovery cannot renew a spent attack slot, exceed the wave cap or authorize another body. */
class EncounterRecoveryProgressTest {
    private static final WorldId WORLD = new WorldId("test:encounter");
    private static final SubjectId HOME = new SubjectId("test:home");
    private static final CanonicalOwnerId SECURITY = owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME);
    private static final MeleeRules RULES = MeleeRules.initial();
    private static final CombatTarget TARGET = new CombatTarget(CombatTarget.Kind.PLAYER, new UUID(1, 2), "minecraft:overworld");
    private static final CombatEngagement.Key KEY = new CombatEngagement.Key(new CombatPartyId(HOME), TARGET);
    private static final SurfaceAnchor POINT = SurfaceAnchor.at(0, 63, 0);
    private static final WeaponProfile WEAPON = new WeaponProfile("minecraft:iron_sword", 6, 13, 3, 1, CombatSkillId.SWORD);
    private static final CombatProfile PROFILE = new CombatProfile(new CombatAttributes(50, 50, 50, 50, 50),
            Map.of(CombatSkillId.SWORD, 100, CombatSkillId.EVASION, 0, CombatSkillId.WEAPON_DEFENCE, 0));
    private static final CombatStyle STYLE = new CombatStyle(new CombatStyleId("test:mechanics"), "Mechanics", 2200000, 1, 1, 1, 0, 1, 0, 0, 0);
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(WORLD, kind, id); }
    private record Fixture(GuardRecruitmentState home, OwnedEncounterState encounter, Map<SubjectId, EncounterParticipant> frames,
            Map<SubjectId, OwnedCombatState> pending, Map<SubjectId, MeleeEquipmentUse.Prepared> requests) { }
    private static Fixture fixture() {
        var appointments = new LinkedHashMap<SubjectId, GuardRecruitmentState.Appointment>();
        for (int i = 1; i <= 3; i++) {
            var actor = new SubjectId("test:person-" + i); var id = new SubjectId("test:guard-" + i); var item = new SubjectId("test:item-" + i);
            var source = new ShipmentEndpoint.Storage(HOME, new SubjectId("test:store-" + i), POINT, Optional.empty(), POINT);
            var duty = new GuardDuty(id, HOME, new ActorExecutionId(actor, ActorActivityKind.GUARD, id, 1), item, source, GuardDuty.Phase.ON_DUTY, 1, CombatMethod.MELEE);
            appointments.put(id, new GuardRecruitmentState.Appointment(duty, owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, item), new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RESERVE, i), (duty).source()));
        }
        var home = new GuardRecruitmentState(SECURITY, new GuardRecruitmentState.Policy(3, 0), 1, 3, 9, appointments, Optional.empty(), Optional.empty());
        var frames = new LinkedHashMap<SubjectId, EncounterParticipant>(); var fresh = new LinkedHashMap<SubjectId, OwnedCombatState>();
        var pending = new LinkedHashMap<SubjectId, OwnedCombatState>(); var requests = new LinkedHashMap<SubjectId, MeleeEquipmentUse.Prepared>();
        int ordinal = 0;
        for (var initial : appointments.values()) {
            var duty = initial.duty(); var body = new ActorActuationId(new ActorBodyId(duty.execution().actorId(), 1), duty.execution());
            var station = POINT.offset(++ordinal == 1 ? 2 : 0, 0, ordinal == 1 ? 0 : ordinal == 2 ? 2 : -2);
            home = home.sighted(body, TARGET, POINT.support(), station.support(), 100);
            var response = new SecurityState.Response(duty.id(), new SecurityState.ContactKey(HOME, TARGET), 100,
                    new CombatEnvelope(TARGET, CombatEnvelope.Kind.SELF_DEFENCE, POINT, 24));
            var post = new GuardMission(ProtectedTarget.Kind.SETTLEMENT, HOME, station, 0, 0, GuardMission.Stage.PATROL);
            home = home.mission(duty.id(), 1, post.responding(station, TARGET), Optional.of(response), 100); duty = home.appointments().get(duty.id()).duty();
            var order = new CombatOrder(duty.execution(), duty.revision(), duty.weapon(), new CombatPartyId(HOME), response.engagement(), POINT, 100, 60,
                    station, UnitNavigationProfile.VILLAGER, Optional.of(station), STYLE, PROFILE,
                    new CombatUse.Melee(CombatMethod.MELEE, CombatSkillId.SWORD, EnumSet.allOf(MeleeAttack.class), MeleeAttack.BASIC_CUT));
            var frame = new EncounterParticipant(order, body, WEAPON, new MeleeStance(body, TARGET, true, true, 100, Optional.empty(), CombatThreatObservation.none()), 1);
            frames.put(duty.id(), frame); var mechanical = OwnedCombatState.fresh(owner(CanonicalOwnerId.Kind.COMBAT, duty.id())); fresh.put(duty.id(), mechanical);
            var item = new ExactItemStack(duty.weapon(), HOME, WEAPON.itemKind(), 1, new InventoryCustody.Actor(body.body().actorId()), new ItemCondition(250, 0));
            var strike = new MeleeStrike(duty.id(), duty.revision(), body, TARGET, duty.weapon(), item.condition(), WEAPON, MeleeAttack.BASIC_CUT, 1, 1, 100, PROFILE, List.of());
            var request = new MeleeEquipmentUse.Prepared(initial.equipmentOwner(), new OwnerOperationId(mechanical.owner(), OwnerOperationId.Kind.MELEE_EQUIPMENT_USE, 1),
                    initial.reservation(), 1, item, strike, 17);
            requests.put(duty.id(), request); pending.put(duty.id(), mechanical.coordinationRequested(request, 0, KEY, RULES));
        }
        var encounter = OwnedEncounterState.fresh(owner(CanonicalOwnerId.Kind.COMBAT_COORDINATION, HOME));
        encounter = encounter.planned(EncounterPlanning.plans(encounter, frames, fresh, 100, RULES), 100);
        return new Fixture(home, encounter, frames, pending, requests);
    }
    @Test void recoveredCommitmentsRespectCapacityAndExactBodiesUntilTheirOwnSettlement() {
        var f = fixture(); var ids = f.requests().keySet().stream().sorted().toList(); var state = f.encounter();
        try (var rules = new EncounterRules(1)) {
            for (int i = 0; i < 2; i++) {
                var id = ids.get(i); var request = f.requests().get(id);
                assertTrue(rules.admits(new EncounterAdmission(state, request, KEY, f.frames().get(id), f.pending().get(id), f.home(), 100, RULES)));
                var event = new OwnedEncounterEvent.Granted(request, KEY, 100);
                state = OwnedEncounterCodec.snapshot(OwnedEncounterCodec.snapshot(OwnedEncounterCodec.event(OwnedEncounterCodec.event(event)).apply(state, RULES)));
            }
            var full = state; var third = f.requests().get(ids.get(2));
            assertFalse(rules.admits(new EncounterAdmission(full, third, KEY, f.frames().get(ids.get(2)), f.pending().get(ids.get(2)), f.home(), 100, RULES)));
            assertThrows(IllegalArgumentException.class, () -> full.granted(third, KEY, 100, RULES));
            var first = f.requests().get(ids.getFirst());
            assertThrows(IllegalArgumentException.class, () -> full.settled(new OwnerOperationId(first.operation().producer(), first.operation().kind(), 2), 100));
            state = full.settled(first.operation(), 100);
            var id = ids.get(2); var frame = f.frames().get(id); var replacement = new ActorActuationId(new ActorBodyId(frame.body().body().actorId(), 2), frame.body().execution());
            var replaced = new EncounterParticipant(frame.order(), replacement, frame.weapon(), new MeleeStance(replacement, TARGET, true, true, 100, Optional.empty(), CombatThreatObservation.none()), 1);
            assertFalse(rules.admits(new EncounterAdmission(state, third, KEY, replaced, f.pending().get(id), f.home(), 100, RULES)));
            assertTrue(rules.admits(new EncounterAdmission(state, third, KEY, frame, f.pending().get(id), f.home(), 100, RULES)));
            assertFalse(rules.admits(new EncounterAdmission(state, third, KEY, frame, f.pending().get(id), f.home(), 161, RULES)), "expired observation cannot authorize a recovered intention");
        }
    }
    @Test void savedCoordinationWaitResumesTheSameIntentionAndRejectsDuplicateOrForeignReplies() {
        var f = fixture(); var id = f.requests().keySet().stream().sorted().findFirst().orElseThrow(); var request = f.requests().get(id);
        var state = OwnedCombatCodec.snapshot(OwnedCombatCodec.snapshot(f.pending().get(id)));
        assertEquals(Optional.of(KEY), state.coordination()); assertEquals(Optional.of(request), state.pending());
        var admitted = OwnedCombatCodec.event(OwnedCombatCodec.event(new OwnedCombatEvent.Coordinated(request))).apply(state, RULES, RangedRules.initial());
        assertTrue(admitted.coordination().isEmpty()); assertEquals(Optional.of(request), admitted.pending());
        assertThrows(IllegalArgumentException.class, () -> admitted.coordinated(request), "duplicate grant must not restart item preparation");
        var foreign = f.requests().values().stream().filter(value -> !value.equals(request)).findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> state.coordinated(foreign));
    }
    @Test void anotherFightersNewerFrameCannotStarveACurrentDelayedParticipant() {
        var f = fixture(); var ids = f.frames().keySet().stream().sorted().toList();
        var fast = f.frames().get(ids.getFirst()); var stance = fast.stance();
        var newer = new EncounterParticipant(fast.order(), fast.body(), fast.weapon(),
                new MeleeStance(stance.observer(), stance.target(), stance.holding(), stance.attackReady(), 101, stance.targetFacing(), stance.threat()), fast.targetIncarnation());
        var frames = new LinkedHashMap<SubjectId, EncounterParticipant>(); frames.put(ids.getFirst(), newer);
        var state = OwnedEncounterState.fresh(f.encounter().owner());
        state = state.planned(EncounterPlanning.plans(state, frames, f.pending(), 101, RULES), 101);
        assertEquals(1, state.plans().get(KEY).participants().size());

        var delayed = f.frames().get(ids.get(1));
        assertTrue(delayed.stance().atTick() < state.atTick());
        assertTrue(delayed.currentAfter(null, state.atTick(), RULES), "a partner's newer clock is not this participant's superseding observation");
        frames.put(ids.get(1), delayed);
        var together = EncounterPlanning.plans(state, frames, f.pending(), state.atTick(), RULES).get(KEY);
        assertEquals(Set.of(ids.getFirst(), ids.get(1)), together.participants().keySet());
        assertFalse(fast.currentAfter(newer, 101, RULES), "late same-fighter delivery cannot replace its fresher frame");
        assertFalse(delayed.currentAfter(null, 101 + 3L * RULES.sensingInterval(), RULES), "independent delivery never renews an expired native stance");
    }
}
