package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability.Interruption;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecution;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.List;
import java.util.Optional;
import org.drools.model.DSL;
import org.drools.model.PatternDSL;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.KieServices;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.KieSessionsPool;

/** Local rule policy. Sessions are disposable projections, pooled by Drools rather than retained per resident. */
public final class ResidentAuthorityRules implements AutoCloseable {
    public record Resident(CanonicalOwnerId owner, boolean alive, long generation) { }
    public record Current(Optional<ResidentAuthorityState.Grant> grant) {
        public Optional<ActorExecutionId> execution() { return grant.map(ResidentAuthorityState.Grant::execution); }
    }
    public record Chain(List<ResidentAuthorityState.Grant> grants) { }
    public record Basis(ResidentAuthorityChange change) { }
    public record ProducerSequence(CanonicalOwnerId producer, long lastAccepted,
            java.util.Set<io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind> activities) { }
    public record ActivityPolicy(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind kind, Interruption interruption) { }
    public record Admitted(ResidentAuthorityChange change) { }
    public record CheckpointAdmitted(ResidentAuthorityChange.Checkpoint checkpoint) { }
    public record CompletionAdmitted(ResidentAuthorityChange change) { }

    private final KieSessionsPool pool;
    private final java.util.Map<io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind, ActivityPolicy> policies;

    public ResidentAuthorityRules(int workerCount) {
        if (workerCount < 1 || workerCount > 16) throw new IllegalArgumentException("rule worker bound");
        policies = java.util.Arrays.stream(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.values())
                .map(kind -> new ActivityPolicy(kind, io.farfrontier.palemirror.frontier.v3.model.ActorExecutionComposition.CAPABILITIES
                        .require(kind).interruption())).collect(java.util.stream.Collectors.toUnmodifiableMap(ActivityPolicy::kind,
                                java.util.function.Function.identity()));
        var resident = DSL.declarationOf(Resident.class, "resident");
        var current = DSL.declarationOf(Current.class, "current");
        var chain = DSL.declarationOf(Chain.class, "continuations");
        var change = DSL.declarationOf(ResidentAuthorityChange.class, "change");
        var acquire = DSL.declarationOf(ResidentAuthorityChange.Acquire.class, "acquire");
        var release = DSL.declarationOf(ResidentAuthorityChange.Release.class, "release");
        var retirement = DSL.declarationOf(ResidentAuthorityChange.Retire.class, "retirement");
        var pending = DSL.declarationOf(ResidentAuthorityState.Pending.class, "pending");
        var basis = DSL.declarationOf(Basis.class, "basis");
        var checkpoint = DSL.declarationOf(ResidentAuthorityChange.Checkpoint.class, "checkpoint");
        var producer = DSL.declarationOf(ProducerSequence.class, "producer");
        var policy = DSL.declarationOf(ActivityPolicy.class, "policy");

        var model = new ModelImpl()
                .addRule(PatternDSL.rule("living local activity predecessor").build(
                        PatternDSL.pattern(resident).expr("alive", Resident::alive),
                        PatternDSL.pattern(current),
                        PatternDSL.pattern(producer),
                        DSL.not(PatternDSL.pattern(pending)),
                        PatternDSL.pattern(change)
                                .expr("local world and generation", resident, (request, actor) ->
                                        request.target().equals(actor.owner()) && request.operation().producer().world().equals(actor.owner().world())
                                                && request.expectedGeneration() == actor.generation()
                                                && request.expectedGeneration() < Long.MAX_VALUE)
                                .expr("exact predecessor", current, (request, active) -> request.predecessor().equals(active.execution()))
                                .expr("declared producer and unused operation", producer, (request, sequence) ->
                                        request.operation().producer().equals(sequence.producer()) && request.operation().sequence() > sequence.lastAccepted()
                                                && (!(request instanceof ResidentAuthorityChange.Acquire acquisition)
                                                    || sequence.activities().contains(acquisition.activity().kind()))),
                        DSL.on(change).execute((drools, request) -> drools.logicalInsert(new Basis(request)))))
                .addRule(PatternDSL.rule("vacant activity admission").build(
                        PatternDSL.pattern(basis), PatternDSL.pattern(current).expr("vacant", active -> active.grant().isEmpty()),
                        PatternDSL.pattern(policy),
                        PatternDSL.pattern(chain),
                        PatternDSL.pattern(acquire).expr("same vacant request", basis, (request, proof) ->
                                request.equals(proof.change()))
                                .expr("vacancy with retained work", chain, (request, retained) -> request.acceptsVacancy(!retained.grants().isEmpty()))
                                .expr("declared activity policy", policy, ResidentAuthorityRules::declaredPolicy)
                                .expr("distinct retained owners", chain, ResidentAuthorityRules::newActivityOwner),
                        DSL.on(acquire).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("replace explicitly releasable activity").build(
                        PatternDSL.pattern(basis),
                        PatternDSL.pattern(policy),
                        PatternDSL.pattern(current).expr("release policy", active -> active.grant().isPresent()
                                && active.grant().orElseThrow().request().activity().interruption() == Interruption.RELEASE),
                        PatternDSL.pattern(chain),
                        PatternDSL.pattern(acquire).expr("same replacement request", basis, (request, proof) ->
                                request.equals(proof.change()) && request.admission() == ResidentAuthorityChange.Admission.REPLACE)
                                .expr("declared activity policy", policy, ResidentAuthorityRules::declaredPolicy)
                                .expr("distinct retained owners", chain, ResidentAuthorityRules::newActivityOwner),
                        DSL.on(acquire).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("retain bounded interrupted activity").build(
                        PatternDSL.pattern(basis),
                        PatternDSL.pattern(policy),
                        PatternDSL.pattern(current).expr("continuation policy", active -> active.grant().isPresent()
                                && active.grant().orElseThrow().request().activity().interruption() == Interruption.RETAIN_CONTINUATION),
                        PatternDSL.pattern(chain).expr("continuation capacity", retained -> retained.grants().size() < ActorExecution.MAX_CONTINUATIONS),
                        PatternDSL.pattern(acquire).expr("same interruption request", basis, (request, proof) ->
                                request.equals(proof.change()) && request.admission() == ResidentAuthorityChange.Admission.SUSPEND)
                                .expr("declared activity policy", policy, ResidentAuthorityRules::declaredPolicy)
                                .expr("distinct retained owners", chain, ResidentAuthorityRules::newActivityOwner)
                                .expr("distinct current owner", current, (request, active) ->
                                        !sameActivity(request, active.grant().orElseThrow().execution())),
                        DSL.on(acquire).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("resume exact immediate activity continuation").build(
                        PatternDSL.pattern(basis),
                        PatternDSL.pattern(policy),
                        PatternDSL.pattern(current).expr("vacant or releasable predecessor", active -> active.grant().isEmpty()
                                || active.grant().orElseThrow().request().activity().interruption() == Interruption.RELEASE),
                        PatternDSL.pattern(chain).expr("retained continuation", retained -> !retained.grants().isEmpty()),
                        PatternDSL.pattern(acquire).expr("same resumption request", basis, (request, proof) ->
                                request.equals(proof.change()) && request.admission() == ResidentAuthorityChange.Admission.RESUME)
                                .expr("declared activity policy", policy, ResidentAuthorityRules::declaredPolicy)
                                .expr("exact continuation and controller", chain, (request, retained) -> {
                                    var first = retained.grants().getFirst();
                                    return request.continuation().equals(Optional.of(first.execution()))
                                            && sameActivity(request, first.execution())
                                            && request.activity().interruption() == first.request().activity().interruption()
                                            && request.operation().producer().equals(first.controller());
                                }),
                        DSL.on(acquire).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("current controller releases its execution").build(
                        PatternDSL.pattern(basis), PatternDSL.pattern(current).expr("current execution", active -> active.grant().isPresent()),
                        PatternDSL.pattern(release).expr("same release request", basis, (request, proof) -> request.equals(proof.change()))
                                .expr("exact controller", current, (request, active) ->
                                        request.operation().producer().equals(active.grant().orElseThrow().controller())),
                        DSL.on(release).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("paused controller retires its exact continuation").build(
                        PatternDSL.pattern(basis), PatternDSL.pattern(chain),
                        PatternDSL.pattern(retirement).expr("same retirement request", basis, (request, proof) -> request.equals(proof.change()))
                                .expr("exact paused controller", chain, (request, retained) -> retained.grants().stream().anyMatch(grant ->
                                        grant.execution().equals(request.continuation()) && grant.controller().equals(request.operation().producer()))),
                        DSL.on(retirement).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("current activity owner confirms quiescence").build(
                        PatternDSL.pattern(resident).expr("alive", Resident::alive), PatternDSL.pattern(pending),
                        PatternDSL.pattern(current).expr("current execution", active -> active.grant().isPresent()),
                        PatternDSL.pattern(checkpoint).expr("same retained handoff", pending, (ack, waiting) -> ack.change().equals(waiting.change()))
                                .expr("activity party", ack -> ack.party() == ResidentAuthorityChange.Party.ACTIVITY)
                                .expr("current controller", current, (ack, active) -> ack.acknowledger().equals(active.grant().orElseThrow().controller())),
                        DSL.on(checkpoint).execute((drools, ack) -> drools.logicalInsert(new CheckpointAdmitted(ack)))))
                .addRule(PatternDSL.rule("physical owner confirms closed effect fence").build(
                        PatternDSL.pattern(resident).expr("alive", Resident::alive), PatternDSL.pattern(pending),
                        PatternDSL.pattern(checkpoint).expr("same retained handoff", pending, (ack, waiting) -> ack.change().equals(waiting.change()))
                                .expr("physical party", ack -> ack.party() == ResidentAuthorityChange.Party.PHYSICAL)
                                .expr("exact physical owner", resident, (ack, actor) -> ack.acknowledger().equals(
                                        new CanonicalOwnerId(actor.owner().world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor.owner().subject()))),
                        DSL.on(checkpoint).execute((drools, ack) -> drools.logicalInsert(new CheckpointAdmitted(ack)))))
                .addRule(PatternDSL.rule("resuming owner confirms new execution reference").build(
                        PatternDSL.pattern(resident).expr("alive", Resident::alive), PatternDSL.pattern(pending),
                        PatternDSL.pattern(chain).expr("retained continuation", retained -> !retained.grants().isEmpty()),
                        PatternDSL.pattern(checkpoint).expr("same retained resumption", pending, (ack, waiting) ->
                                ack.change().equals(waiting.change()) && waiting.change() instanceof ResidentAuthorityChange.Acquire request
                                        && request.admission() == ResidentAuthorityChange.Admission.RESUME)
                                .expr("resuming party", ack -> ack.party() == ResidentAuthorityChange.Party.RESUMING_ACTIVITY)
                                .expr("exact retained controller", chain, (ack, retained) -> ack.acknowledger().equals(retained.grants().getFirst().controller())),
                        DSL.on(checkpoint).execute((drools, ack) -> drools.logicalInsert(new CheckpointAdmitted(ack)))))
                .addRule(PatternDSL.rule("acknowledged local handoff completes").build(
                        PatternDSL.pattern(resident).expr("alive", Resident::alive),
                        PatternDSL.pattern(pending).expr("all checkpoints closed", ResidentAuthorityState.Pending::ready),
                        DSL.on(pending).execute((drools, waiting) -> drools.logicalInsert(new CompletionAdmitted(waiting.change())))));
        var config = KieServices.Factory.get().newKieBaseConfiguration(null, ResidentAuthorityRules.class.getClassLoader());
        pool = KieBaseBuilder.createKieBaseFromModel(model, config).newKieSessionsPool(workerCount);
    }

    public boolean admits(ResidentAuthorityState state, ResidentAuthorityChange request) {
        return evaluate(state, request, Admitted.class, result -> result.change().equals(request));
    }
    public boolean admits(ResidentAuthorityState state, ResidentAuthorityChange.Checkpoint acknowledgement) {
        return evaluate(state, acknowledgement, CheckpointAdmitted.class, result -> result.checkpoint().equals(acknowledgement));
    }
    public boolean completes(ResidentAuthorityState state) {
        return evaluate(state, null, CompletionAdmitted.class, result -> state.pending().orElseThrow().change().equals(result.change()));
    }
    private <T> boolean evaluate(ResidentAuthorityState state, Object input, Class<T> conclusion, java.util.function.Predicate<T> matches) {
        KieSession session = pool.newKieSession();
        try {
            session.insert(new Resident(state.owner(), state.alive(), state.generation()));
            session.insert(new Current(state.current())); session.insert(new Chain(state.continuations()));
            state.acceptedSequences().forEach((producer, sequence) -> session.insert(new ProducerSequence(producer, sequence, state.permittedActivities().get(producer))));
            if (input instanceof ResidentAuthorityChange.Acquire acquisition) session.insert(policies.get(acquisition.activity().kind()));
            state.pending().ifPresent(session::insert);
            if (input != null) session.insert(input);
            // There are at most two derivations per input, no iterative search or route work.
            // The activation ceiling detects a rule cycle; it is not a CPU-time budget.
            if (session.fireAllRules(16) == 16) throw new IllegalStateException("resident authority rule activation bound exceeded");
            return session.getObjects(conclusion::isInstance).stream().map(conclusion::cast).anyMatch(matches);
        } finally { session.dispose(); }
    }
    private static boolean sameActivity(ResidentAuthorityChange.Acquire request, ActorExecutionId execution) {
        return request.activity().kind() == execution.activityKind() && request.activity().owner().equals(execution.activityOwnerId());
    }
    private static boolean declaredPolicy(ResidentAuthorityChange.Acquire request, ActivityPolicy policy) {
        return request.activity().kind() == policy.kind() && request.activity().interruption() == policy.interruption();
    }
    private static boolean newActivityOwner(ResidentAuthorityChange.Acquire request, Chain retained) {
        return retained.grants().stream().noneMatch(grant -> sameActivity(request, grant.execution()));
    }
    @Override public void close() { pool.shutdown(); }
}
