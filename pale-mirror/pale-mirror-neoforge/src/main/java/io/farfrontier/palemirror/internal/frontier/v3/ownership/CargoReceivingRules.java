package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import org.drools.model.DSL;
import org.drools.model.PatternDSL;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.KieBase;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.rule.FactHandle;

/** Derived receiving advice, confined to one retained material visit. No world,
 * actor reference, inventory mutation or route search is exposed to the rules.
 * The executor still validates capacity/custody before the actual transfer. */
public final class CargoReceivingRules implements AutoCloseable {
    public record Cargo(Map<SubjectId,Integer> remaining, boolean unchanged, boolean refreshable) {
        public Cargo { remaining = Map.copyOf(remaining); }
    }
    public record Receiver(SubjectId container, boolean known, boolean usable, boolean capacityPending) {
        public Receiver { Objects.requireNonNull(container); }
    }
    /** Retained movement intent, not a newly minted reachability certificate. */
    public record Approach(SubjectId container, SurfaceAnchor station, boolean retained) {
        public Approach { Objects.requireNonNull(container); Objects.requireNonNull(station); }
    }
    public enum Action { KEEP, REFRESH_MANIFEST, SELECT_RECEIVER, WAIT_FOR_CAPACITY, WAIT }
    private record Advice(Action action) { }
    private static final class Model {
        static final KieBase BASE = create();
        private static KieBase create() {
            var cargo = DSL.declarationOf(Cargo.class);
            var receiver = DSL.declarationOf(Receiver.class);
            var approach = DSL.declarationOf(Approach.class);
            var model = new ModelImpl()
                .addRule(PatternDSL.rule("retain unchanged material receiving").build(
                    PatternDSL.pattern(cargo).expr("unchanged manifest", Cargo::unchanged),
                    PatternDSL.pattern(receiver).expr("usable known receiver", value -> value.known() && value.usable()),
                    PatternDSL.pattern(approach).expr("retained receiver contact", receiver,
                        (route, target) -> route.retained() && route.container().equals(target.container())),
                    DSL.execute(drools -> drools.logicalInsert(new Advice(Action.KEEP)))))
                .addRule(PatternDSL.rule("refresh remaining cargo without rediscovering its receiver").build(
                    PatternDSL.pattern(cargo).expr("legitimate remaining manifest", value -> !value.unchanged() && value.refreshable()),
                    PatternDSL.pattern(receiver).expr("usable known receiver", value -> value.known() && value.usable()),
                    PatternDSL.pattern(approach).expr("retained receiver contact", receiver,
                        (route, target) -> route.retained() && route.container().equals(target.container())),
                    DSL.execute(drools -> drools.logicalInsert(new Advice(Action.REFRESH_MANIFEST)))))
                .addRule(PatternDSL.rule("retain a consuming receiver through temporary capacity backpressure").build(
                    PatternDSL.pattern(receiver).expr("declared capacity wait", value -> value.known() && !value.usable() && value.capacityPending()),
                    PatternDSL.pattern(cargo).expr("retained or refreshable load", value -> value.unchanged() || value.refreshable()),
                    PatternDSL.pattern(approach).expr("retained capacity contact", receiver,
                        (route, target) -> route.retained() && route.container().equals(target.container())),
                    DSL.execute(drools -> drools.logicalInsert(new Advice(Action.WAIT_FOR_CAPACITY)))))
                .addRule(PatternDSL.rule("reselect a known unusable receiver").build(
                    PatternDSL.pattern(receiver).expr("known receiver refused", value -> value.known() && !value.usable() && !value.capacityPending()),
                    DSL.execute(drools -> drools.logicalInsert(new Advice(Action.SELECT_RECEIVER)))))
                .addRule(PatternDSL.rule("reselect an invalidated contact or incompatible manifest").build(
                    PatternDSL.pattern(receiver).expr("known receiving target", value -> value.known() && (value.usable() || value.capacityPending())),
                    PatternDSL.pattern(cargo),
                    PatternDSL.pattern(approach).expr("actual receiving dependency changed", cargo, receiver,
                        (route, load, target) -> !route.retained() || !route.container().equals(target.container())
                            || !load.unchanged() && !load.refreshable()),
                    DSL.execute(drools -> drools.logicalInsert(new Advice(Action.SELECT_RECEIVER)))));
            return KieBaseBuilder.createKieBaseFromModel(model);
        }
    }
    private final KieSession session = Model.BASE.newKieSession();
    /** Compile once while the host opens, never on the first live courier step. */
    public static void prepare() { Objects.requireNonNull(Model.BASE); }
    private FactHandle cargoHandle, receiverHandle, approachHandle;
    private Cargo cargo;
    private Receiver receiver;
    private Approach approach;
    private Action advice = Action.WAIT;
    private long updates;
    private boolean closed;

    /** Caller serializes this small derived scope. Equal facts retain the rule network. */
    public Action update(Cargo nextCargo, Receiver nextReceiver, Approach nextApproach) {
        if (closed) throw new IllegalStateException("receiving advice is closed");
        boolean changed = false;
        if (!nextCargo.equals(cargo)) { cargoHandle = replace(cargoHandle, nextCargo); cargo = nextCargo; changed = true; }
        if (!nextReceiver.equals(receiver)) { receiverHandle = replace(receiverHandle, nextReceiver); receiver = nextReceiver; changed = true; }
        if (!nextApproach.equals(approach)) { approachHandle = replace(approachHandle, nextApproach); approach = nextApproach; changed = true; }
        if (changed) {
            session.fireAllRules(); updates++;
            var results = session.getObjects(Advice.class::isInstance).stream().map(Advice.class::cast).map(Advice::action).distinct().toList();
            if (results.size() > 1) throw new IllegalStateException("conflicting receiving advice " + results);
            advice = results.isEmpty() ? Action.WAIT : results.getFirst();
        }
        return advice;
    }
    private FactHandle replace(FactHandle handle, Object value) {
        if (handle == null) return session.insert(value);
        session.update(handle, value); return handle;
    }
    public long updates() { return updates; }
    @Override public void close() { if (!closed) { closed = true; session.dispose(); } }
}
