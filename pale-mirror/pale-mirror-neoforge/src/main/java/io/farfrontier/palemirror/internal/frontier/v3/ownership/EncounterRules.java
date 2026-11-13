package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.EncounterAdmission;
import org.drools.model.DSL;
import org.drools.model.PatternDSL;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.runtime.KieSessionsPool;

/** Local derived permission; the durable encounter grant is persisted separately. */
public final class EncounterRules implements AutoCloseable {
    private record Admitted(EncounterAdmission input) { }
    private final KieSessionsPool pool;
    public EncounterRules(int sessions) {
        if (sessions < 1 || sessions > 16) throw new IllegalArgumentException("encounter rule pool bound");
        var input = DSL.declarationOf(EncounterAdmission.class);
        var model = new ModelImpl().addRule(PatternDSL.rule("admit exact current cooperative attack commitment").build(
                PatternDSL.pattern(input).expr("current participant and available attack slot", EncounterAdmission::permits),
                DSL.on(input).execute((drools, facts) -> drools.logicalInsert(new Admitted(facts)))));
        pool = KieBaseBuilder.createKieBaseFromModel(model).newKieSessionsPool(sessions);
    }
    public boolean admits(EncounterAdmission input) {
        var session = pool.newKieSession();
        try {
            session.insert(input); session.fireAllRules(2);
            return session.getObjects(value -> value instanceof Admitted admitted && admitted.input().equals(input)).size() == 1;
        } finally { session.dispose(); }
    }
    @Override public void close() { pool.shutdown(); }
}
