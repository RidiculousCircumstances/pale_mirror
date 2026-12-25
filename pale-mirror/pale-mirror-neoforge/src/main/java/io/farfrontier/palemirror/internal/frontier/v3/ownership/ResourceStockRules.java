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
        var unused=DSL.declarationOf(ResourceStockChange.Unattempted.class,"unusedInteraction");
        var withdrawal=DSL.declarationOf(ResourceStockOperatorWithdrawal.class,"operatorWithdrawal");
        var layout=DSL.declarationOf(ResourceStockChange.LayoutObserved.class,"layout");
        var source=DSL.declarationOf(ResourceStockSourceChange.class,"source");
        var cold=DSL.declarationOf(ResourceStockColdChange.class,"cold");
        var extracted=DSL.declarationOf(ResourceExtractionAccrued.class,"completed-extraction");
        var cargo=DSL.declarationOf(ResourceCargoChange.class,"cargo-handoff");
        var allocation=DSL.declarationOf(ResourceAllocationChanged.class,"economic-allocation");
        var station=DSL.declarationOf(StationStockCold.class,"station");
        var nativePrepared=DSL.declarationOf(ResourceStockNativeChange.Prepared.class,"nativePrepared");
        var nativeObserved=DSL.declarationOf(ResourceStockNativeChange.Observed.class,"nativeObserved");
        var nativeClosed=DSL.declarationOf(ResourceStockNativeChange.Closed.class,"nativeClosed");
        var nativeAcknowledged=DSL.declarationOf(ResourceStockNativeChange.Acknowledged.class,"nativeAcknowledged");
        var nativeUnused=DSL.declarationOf(ResourceStockNativeChange.UnusedBeforeNative.class,"nativeUnused");
        var model=new ModelImpl()
            .addRule(PatternDSL.rule("economic owner replaces only its previous allocation").build(
                PatternDSL.pattern(basis), PatternDSL.pattern(stock),
                PatternDSL.pattern(allocation).expr("same allocation", basis, (c,b) -> c.equals(b.request()))
                    .expr("next economic decision", stock, (c,s) -> c.plan().sequence() > s.allocations().sequence()),
                DSL.on(allocation).execute((drools,c) -> drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("explicit operator withdrawal from current detached stock").build(
                PatternDSL.pattern(basis), PatternDSL.pattern(stock),
                PatternDSL.pattern(withdrawal).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("current unclaimed source",stock,(c,s)->c.current(s)),
                DSL.on(withdrawal).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("addressed finite cargo handoff").build(
                PatternDSL.pattern(basis), PatternDSL.pattern(cargo).expr("same cargo request", basis, (c,b) -> c.equals(b.request())),
                DSL.on(cargo).execute((drools,c) -> drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("completed extraction adopts only its exact admitted worker and account").build(
                PatternDSL.pattern(stock), PatternDSL.pattern(extracted).expr("current completed extraction", stock, (c,s) -> c.current(s)),
                DSL.on(extracted).execute((drools,c) -> drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("declared local resource owner").build(
                PatternDSL.pattern(stock).expr("journal capacity",s->s.revision()<Long.MAX_VALUE),
                PatternDSL.pattern(change).expr("exact local target",stock,(c,s)->c.target().equals(s.owner())),
                DSL.on(change).execute((drools,c)->drools.logicalInsert(new Basis(c)))))
            .addRule(PatternDSL.rule("COLD installed station retains its exact next material consequence").build(
                PatternDSL.pattern(basis), PatternDSL.pattern(stock),
                PatternDSL.pattern(station).expr("same request", basis, (c,b) -> c.equals(b.request()))
                    .expr("next station sequence", stock, (c,s) -> !s.stationUses().containsKey(c.use().producer())
                        || s.stationUses().get(c.use().producer()).operation().sequence() < c.operation().sequence()),
                DSL.on(station).execute((drools,c) -> drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("COLD consequence uses the exact retained activity loan").build(
                PatternDSL.pattern(basis), PatternDSL.pattern(stock),
                PatternDSL.pattern(cold).expr("same request", basis, (c,b) -> c.equals(b.request()))
                    .expr("current loan and next operation", stock, (c,s) -> c.access().equals(s.access().get(c.access().client()))
                        && !s.pending().containsKey(c.access().client())
                        && c.operation().sequence() > s.operationSequences().getOrDefault(new ResourceStockState.Requester(c.access().client(), c.operation().kind()), 0L)),
                DSL.on(cold).execute((drools,c) -> drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("handoff the exact declared source presentation").build(
                PatternDSL.pattern(basis), PatternDSL.pattern(stock),
                PatternDSL.pattern(source).expr("same request", basis, (c,b) -> c.equals(b.request()))
                    .expr("current source", stock, (c,s) -> c.expected().equals(s.sources().containers().get(c.expected().container()))),
                DSL.on(source).execute((drools,c) -> drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("current physical layout outside any pending resource effect").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(layout).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("current owner observation",stock,(c,s)->c.operation().sequence()==s.revision()+1
                        && s.nativeEffects().available(java.util.Set.of(c.layout().expected().id()))
                        && s.pending().values().stream().noneMatch(p->p.request().accounts().contains(c.layout().expected().id()))),
                DSL.on(layout).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("unused interaction releases its exact unobserved preparation").build(
                PatternDSL.pattern(basis), PatternDSL.pattern(stock),
                PatternDSL.pattern(unused).expr("same request", basis, (c,b) -> c.equals(b.request()))
                    .expr("no observed attempt", stock, (c,s) -> Optional.ofNullable(s.pending().get(c.request().access().client()))
                        .filter(p -> p.request().equals(c.request()) && p.observed().isEmpty()).isPresent()),
                DSL.on(unused).execute((drools,c) -> drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("access for an explicitly admitted local client").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(borrow).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("permitted controller and current client",stock,(c,s)->(s.controllers().getOrDefault(c.operation().producer(),java.util.Set.of()).contains(c.activity().execution().activityKind()) || s.cargo().permits(c))
                        && !s.access().containsKey(c.client()) && c.operation().sequence()>s.accessSequences().getOrDefault(c.client(),0L))
                    .expr("complete client declaration",c->switch(c.client().kind()) {
                        case COMBAT -> c.client().subject().equals(c.activity().execution().activityOwnerId())
                            && c.activity().controller().kind()==CanonicalOwnerId.Kind.SETTLEMENT_SECURITY && c.activity().execution().activityKind()==ActorActivityKind.GUARD;
                        case TRADE -> c.client().equals(c.activity().controller()) && c.activity().execution().activityKind() == ActorActivityKind.TRADE_TRANSPORT;
                        case TRANSPORT -> c.client().equals(c.activity().controller()) && c.activity().execution().activityKind() == ActorActivityKind.GROUP_MEMBER;
                        case SETTLEMENT_ACTIVITY, CULTIVATION, FORESTRY, EXTRACTION, CLINICAL, LOGISTICS -> c.client().equals(c.activity().controller());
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
                DSL.on(closed).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("admit native resource disruption outside borrowed footprints").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(nativePrepared).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("next independent native intention",stock,(c,s)->s.nativeEffects().admitted()<Long.MAX_VALUE && c.operation().sequence()==s.nativeEffects().admitted()+1
                        && s.nativeEffects().pending().size()+s.nativeEffects().closed().size()<ResourceStockNativeState.MAX_RETAINED
                        && s.nativeEffects().available(c.effect().accounts())
                        && s.pending().values().stream().noneMatch(p->!java.util.Collections.disjoint(p.request().accounts(),c.effect().accounts()))),
                DSL.on(nativePrepared).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("native resource result continues the exact retained intention").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(nativeObserved).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("retained native identity",stock,(c,s)->Optional.ofNullable(s.nativeEffects().pending().get(c.request().operation().sequence())).filter(p->p.accepts(c)).isPresent()),
                DSL.on(nativeObserved).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("native resource closure follows durable resolved result").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(nativeClosed).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("exact resolved observation",stock,(c,s)->Optional.ofNullable(s.nativeEffects().pending().get(c.observed().request().operation().sequence()))
                        .filter(p->p.observed().equals(Optional.of(c.observed()))).isPresent()),
                DSL.on(nativeClosed).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("sole native publisher positively cancels an unregistered preparation").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(nativeUnused).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("no observed effect",stock,(c,s)->Optional.ofNullable(s.nativeEffects().pending().get(c.request().operation().sequence()))
                        .filter(p->p.request().equals(c.request()) && p.observed().isEmpty()).isPresent()),
                DSL.on(nativeUnused).execute((drools,c)->drools.logicalInsert(new Admitted(c)))))
            .addRule(PatternDSL.rule("native resource consumer acknowledges the exact closed reply").build(
                PatternDSL.pattern(basis),PatternDSL.pattern(stock),
                PatternDSL.pattern(nativeAcknowledged).expr("same request",basis,(c,b)->c.equals(b.request()))
                    .expr("exact retained closed reply",stock,(c,s)->c.closed().equals(s.nativeEffects().closed().get(c.closed().request().operation().sequence()))),
                DSL.on(nativeAcknowledged).execute((drools,c)->drools.logicalInsert(new Admitted(c)))));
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
