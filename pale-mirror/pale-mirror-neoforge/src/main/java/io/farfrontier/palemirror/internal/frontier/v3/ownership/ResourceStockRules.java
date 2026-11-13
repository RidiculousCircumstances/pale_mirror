package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.Optional;
import org.drools.model.DSL;
import org.drools.model.PatternDSL;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.runtime.KieSessionsPool;

/** Local access/continuation rules; route selection and native effects have no authority here. */
public final class ResourceStockRules implements AutoCloseable {
    public record Basis(ResourceStockChange request) { }
    public record Admitted(ResourceStockChange request) { }
    private final KieSessionsPool pool;
    public ResourceStockRules(int workers) {
        if(workers<1 || workers>16)throw new IllegalArgumentException("resource rule worker bound");
        var stock=DSL.declarationOf(ResourceStockState.class,"stock");var change=DSL.declarationOf(ResourceStockChange.class,"change");
        var basis=DSL.declarationOf(Basis.class,"basis");var borrow=DSL.declarationOf(ResourceStockChange.Borrow.class,"borrow");
        var release=DSL.declarationOf(ResourceStockChange.Release.class,"release");var prepared=DSL.declarationOf(ResourceStockChange.Prepared.class,"prepared");
        var observed=DSL.declarationOf(ResourceStockChange.Observed.class,"observed");var closed=DSL.declarationOf(ResourceStockChange.Closed.class,"closed");
        var layout=DSL.declarationOf(ResourceStockChange.LayoutObserved.class,"layout");
        var model=new ModelImpl()
            .addRule(PatternDSL.rule("declared local resource owner").build(
                PatternDSL.pattern(stock).expr("journal capacity",s->s.revision()<Long.MAX_VALUE),
                PatternDSL.pattern(change).expr("exact local target",stock,(c,s)->c.target().equals(s.owner())),
                DSL.on(change).execute((drools,c)->drools.logicalInsert(new Basis(c)))))
            .addRule(PatternDSL.rule("current physical layout outside any pending resource effect").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(layout).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("current owner observation",stock,(c,s)->c.operation().sequence()==s.revision()+1
                        && s.pending().values().stream().noneMatch(p->p.request().accounts().contains(c.layout().expected().id()))),
                DSL.on(layout).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("access for an explicitly admitted local client").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(borrow).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("permitted controller and current client",stock,(c,s)->s.controllers().getOrDefault(c.operation().producer(),java.util.Set.of()).contains(c.activity().execution().activityKind())
                        && !s.access().containsKey(c.client()) && c.operation().sequence()>s.accessSequences().getOrDefault(c.client(),0L))
                    .expr("complete client declaration",c->switch(c.client().kind()) {
                        case COMBAT -> c.client().subject().equals(c.activity().execution().activityOwnerId())
                            && c.activity().controller().kind()==CanonicalOwnerId.Kind.SETTLEMENT_SECURITY && c.activity().execution().activityKind()==ActorActivityKind.GUARD;
                        case SETTLEMENT_ACTIVITY -> c.client().equals(c.activity().controller());
                        default -> false;
                    }),
                DSL.on(borrow).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("release after exact client effect closure").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(release).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("current idle access",stock,(c,s)->c.access().equals(s.access().get(c.access().client())) && !s.pending().containsKey(c.access().client())),
                DSL.on(release).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("independent current resource effect").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(prepared).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("current borrower and unused operation",stock,(c,s)->c.access().equals(s.access().get(c.access().client()))
                        && !s.pending().containsKey(c.access().client()) && s.sequence(c)<c.operation().sequence()
                        && s.available(c)),
                DSL.on(prepared).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("physical outcome continues its exact retained effect").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(observed).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("retained preimage and native identity",stock,(c,s)->Optional.ofNullable(s.pending().get(c.request().access().client())).filter(p->p.accepts(c)).isPresent()),
                DSL.on(observed).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("close only the durable resolved outcome").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(closed).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("exact published observation",stock,(c,s)->Optional.ofNullable(s.pending().get(c.observed().request().access().client()))
                        .filter(p->p.observed().equals(Optional.of(c.observed()))).isPresent()),
                DSL.on(closed).execute((drools,c)->drools.logicalInsert(new Admitted(c)))));
        pool=KieBaseBuilder.createKieBaseFromModel(model).newKieSessionsPool(workers);
    }
    public boolean admits(ResourceStockState state,ResourceStockChange request) {
        var session=pool.newKieSession();
        try {
            session.insert(state);session.insert(request);session.fireAllRules();
            return !session.getObjects(object->object instanceof Admitted admitted && admitted.request().equals(request)).isEmpty();
        }finally{session.dispose();}
    }
    @Override public void close(){pool.shutdown();}
}
