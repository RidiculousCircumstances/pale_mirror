package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.GuardEquipment;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import org.drools.model.DSL;
import org.drools.model.PatternDSL;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.KieServices;
import org.kie.api.runtime.KieSessionsPool;

/** Security considers an economic offer against its own roster and the world's declared tool policy. */
public final class GuardRecruitmentRules implements AutoCloseable {
    public record Home(CanonicalOwnerId owner, GuardRecruitmentState.Policy policy, long offerSequence, long operationSequence, int count, long ranged) { }
    public record Occupied(SubjectId duty, SubjectId resident, SubjectId item) { }
    public record ToolPolicy(ToolCatalog catalog) { }
    public record Waiting() { }
    public record Admitted(GuardRecruitmentOffer offer) { }
    private final KieSessionsPool pool;
    public GuardRecruitmentRules(int workers) {
        if (workers < 1 || workers > 16) throw new IllegalArgumentException("guard rule worker bound");
        var home = DSL.declarationOf(Home.class, "home"); var occupied = DSL.declarationOf(Occupied.class, "occupied");
        var tools = DSL.declarationOf(ToolPolicy.class, "tools"); var waiting = DSL.declarationOf(Waiting.class, "waiting");
        var offer = DSL.declarationOf(GuardRecruitmentOffer.class, "offer");
        var model = new ModelImpl().addRule(PatternDSL.rule("funded guard offer has a vacant resident/item and method slot").build(
                PatternDSL.pattern(home), PatternDSL.pattern(tools), DSL.not(PatternDSL.pattern(waiting)),
                PatternDSL.pattern(offer)
                        .expr("exact home and unused economic offer", home, (proposal, state) -> proposal.target().equals(state.owner())
                                && proposal.operation().sequence() > state.offerSequence() && state.operationSequence() <= Long.MAX_VALUE - 3
                                && proposal.expectedGeneration() < Long.MAX_VALUE)
                        .expr("funded method vacancy", home, (proposal, state) -> {
                            int target = Math.min(state.policy().staffingLimit(), proposal.desiredStaffing()); int ranged = state.policy().rangedTarget(target);
                            return state.count() < target && (proposal.method() == CombatMethod.CROSSBOW ? state.ranged() < ranged
                                    : state.count() - state.ranged() < target - ranged);
                        })
                        .expr("serviceable declared weapon capability", tools, (proposal, policy) ->
                                GuardEquipment.requirements(proposal.method()).serviceable(policy.catalog(), proposal.item())),
                DSL.not(PatternDSL.pattern(occupied).expr("no duplicate appointment participant", offer, (existing, proposal) ->
                        existing.duty().equals(proposal.duty()) || existing.resident().equals(proposal.residentAuthority().subject()) || existing.item().equals(proposal.item().id()))),
                DSL.on(offer).execute((drools, proposal) -> drools.logicalInsert(new Admitted(proposal)))));
        var config = KieServices.Factory.get().newKieBaseConfiguration(null, GuardRecruitmentRules.class.getClassLoader());
        pool = KieBaseBuilder.createKieBaseFromModel(model, config).newKieSessionsPool(workers);
    }
    public boolean admits(GuardRecruitmentState state, ToolCatalog tools, GuardRecruitmentOffer offer) {
        var session = pool.newKieSession();
        try {
            session.insert(new Home(state.owner(), state.policy(), state.acceptedOfferSequence(), state.lastOperationSequence(), state.appointments().size(),
                    state.appointments().values().stream().filter(appointment -> appointment.duty().method() == CombatMethod.CROSSBOW).count()));
            session.insert(new ToolPolicy(tools)); state.pending().ifPresent(ignored -> session.insert(new Waiting()));
            state.appointments().values().forEach(appointment -> session.insert(new Occupied(appointment.duty().id(), appointment.duty().execution().actorId(), appointment.duty().weapon())));
            session.insert(offer);
            if (session.fireAllRules(4) == 4) throw new IllegalStateException("guard recruitment rule activation bound exceeded");
            return session.getObjects(Admitted.class::isInstance).stream().map(Admitted.class::cast).anyMatch(result -> result.offer().equals(offer));
        } finally { session.dispose(); }
    }
    @Override public void close() { pool.shutdown(); }
}
