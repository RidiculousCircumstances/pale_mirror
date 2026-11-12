package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.drools.model.DSL;
import org.drools.model.PatternDSL;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.runtime.KieSessionsPool;

/** Local admission over addressed peer publications. A logical conclusion never grants a native effect. */
public final class OwnedCombatRules implements AutoCloseable {
    public record Permission(GuardDuty duty, ResidentAuthorityState authority, ExactEquipmentState equipment, CombatOrder order, long tick) {
        public Permission { Objects.requireNonNull(duty); Objects.requireNonNull(authority); Objects.requireNonNull(equipment); Objects.requireNonNull(order); }
        boolean permits(MeleeEquipmentUse.Prepared request) {
            var strike = request.strike();
            return tick == strike.preparedAt() && order.current(tick) && duty.phase() == GuardDuty.Phase.ON_DUTY
                    && duty.method() == CombatMethod.MELEE && duty.execution().equals(order.execution()) && duty.revision() == order.revision()
                    && duty.weapon().equals(order.weapon()) && duty.mission().flatMap(io.farfrontier.palemirror.frontier.v3.model.security.GuardMission::response)
                        .filter(order.target()::equals).isPresent()
                    && authority.profile().filter(profile -> profile.combatProfile().equals(order.profile())).isPresent()
                    && authority.alive() && authority.pending().isEmpty() && authority.current()
                        .filter(grant -> grant.execution().equals(order.execution())).isPresent()
                    && authority.owner().world().equals(request.target().world()) && authority.owner().subject().equals(order.execution().actorId())
                    && equipment.owner().equals(request.target()) && equipment.revision() == request.expectedRevision()
                    && equipment.item().equals(request.expectedItem()) && equipment.transfer().isEmpty() && equipment.meleeUse().pending().isEmpty()
                    && equipment.reservation().filter(loan -> MeleeEquipmentUse.borrowerMatches(loan, request)).isPresent()
                    && strike.attacker().execution().equals(order.execution()) && strike.ownerRevision() == order.revision()
                    && strike.target().equals(order.target()) && strike.weapon().equals(order.weapon()) && strike.actorProfile().equals(order.profile())
                    && strike.profile().skill().equals(order.weaponSkill()) && order.permitsStrike(strike.attack());
        }
    }
    private record Candidate(MeleeEquipmentUse.Prepared request, long revision) { }
    private record Admitted(Candidate candidate) { }
    private final KieSessionsPool pool;
    public OwnedCombatRules(int sessions) {
        if (sessions < 1 || sessions > 16) throw new IllegalArgumentException("combat rule pool bound");
        var state = DSL.declarationOf(OwnedCombatState.class); var permission = DSL.declarationOf(Permission.class); var candidate = DSL.declarationOf(Candidate.class);
        var model = new ModelImpl().addRule(PatternDSL.rule("admit one exact currently permitted melee intention").build(
                PatternDSL.pattern(state).expr("free combat owner", value -> value.pending().isEmpty() && value.revision() < Long.MAX_VALUE && value.lastAttempt() < Long.MAX_VALUE),
                PatternDSL.pattern(permission), PatternDSL.pattern(candidate)
                    .expr("exact combat revision and next attempt", state, (request, current) -> request.revision() == current.revision()
                        && request.request().operation().producer().equals(current.owner()) && request.request().strike().attemptOrdinal() == current.lastAttempt() + 1
                        && request.request().strike().preparedAt() >= current.atTick())
                    .expr("live role activity and borrowed item", permission, (request, facts) -> facts.permits(request.request())),
                DSL.on(candidate).execute((drools, value) -> drools.logicalInsert(new Admitted(value)))));
        pool = KieBaseBuilder.createKieBaseFromModel(model).newKieSessionsPool(sessions);
    }
    public boolean admits(OwnedCombatState state, MeleeEquipmentUse.Prepared request, long expectedRevision, Permission permission) {
        var session = pool.newKieSession();
        try {
            var candidate = new Candidate(request, expectedRevision); session.insert(state); session.insert(permission); session.insert(candidate);
            session.fireAllRules(2);
            return session.getObjects(object -> object instanceof Admitted admitted && admitted.candidate().equals(candidate)).size() == 1;
        } finally { session.dispose(); }
    }
    @Override public void close() { pool.shutdown(); }
}
