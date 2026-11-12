package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.kernel.DeterministicStagePlan;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierExecutionMetrics;
import net.minecraft.server.level.ServerLevel;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Closed physical service composition for one Frontier v3 server tick.
 *
 * <p>Registration is explicit and deterministic.  It rejects missing dependencies, cycles,
 * duplicate IDs and competing writers before an executor can touch Minecraft.  Each service
 * budget is the declared maximum number of executor invocations in a server tick; individual
 * executors retain their existing bounded domain work limits, while H0.6 timing attributes one
 * noncanonical measurement span to each staged invocation.</p>
 */
final class FrontierV3PhysicalExecutorRegistry {
    /**
     * Stable execution order.  This is deliberately not {@link Enum#ordinal()}:
     * a source-order edit must never silently alter physical causality.
     */
    enum Stage {
        OBSERVATION(0),
        PROJECTION(1),
        /** Durable-before-effect release of a claimed physical custody object. */
        RELEASE(2),
        ACTOR(3),
        CUSTODY(4),
        EFFECT(5),
        SCENE(6);

        private final int order;

        Stage(int order) { this.order = order; }

        int order() { return order; }
    }

    @FunctionalInterface interface Tick { void run(ServerLevel world, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime); }
    enum Admission { REQUIRED, DEFERABLE_PREPARATION }

    record Definition(String id, Stage stage, Set<String> dependencies, Set<String> exclusiveWrites,
                      int maxInvocationsPerTick, FrontierV3PhysicalService service, Admission admission, Tick tick) {
        Definition {
            id = requireId(id, "executor id");
            stage = Objects.requireNonNull(stage, "stage");
            dependencies = normalized(dependencies, "executor dependency");
            exclusiveWrites = normalized(exclusiveWrites, "exclusive write kind");
            if (maxInvocationsPerTick < 1) throw new IllegalArgumentException("executor budget must be positive: " + id);
            tick = Objects.requireNonNull(tick, "tick");
            admission = Objects.requireNonNull(admission, "admission");
            service = Objects.requireNonNull(service, "physical service");
        }
    }

    record Diagnostic(String id, Stage stage, List<String> dependencies, List<String> exclusiveWrites, int maxInvocationsPerTick, FrontierV3PhysicalService service) { }

    private final List<Definition> ordered;
    private final List<Definition> independent, responsive, ordinary;
    private final List<Diagnostic> diagnostics;
    private final java.util.Map<ServerLevel, FrontierV3PreparationAdmission> preparation = new java.util.WeakHashMap<>();
    private final java.util.Map<ServerLevel, FrontierV3PreparationAdmission.Turn> activePreparation = new java.util.IdentityHashMap<>();
    private static final class Turn {
        final FrontierV3PhysicalPass independent = new FrontierV3PhysicalPass(System::nanoTime);
        final FrontierV3PhysicalLanes pass = new FrontierV3PhysicalLanes(System::nanoTime);
        FrontierV3PreparationAdmission.Turn preparation;
    }
    private final java.util.Map<FrontierV3ServerRuntime<?, ?>, Turn> continuations = new java.util.WeakHashMap<>();

    FrontierV3PhysicalExecutorRegistry(Collection<Definition> definitions) {
        List<DeterministicStagePlan.Definition<Definition>> staged = List.copyOf(definitions).stream()
                .map(definition -> new DeterministicStagePlan.Definition<>(definition.id(), definition.stage().order(),
                        definition.dependencies(), definition.exclusiveWrites(), definition))
                .toList();
        ordered = new DeterministicStagePlan<>(staged).ordered().stream().map(DeterministicStagePlan.Definition::payload).toList();
        var byId = ordered.stream().collect(java.util.stream.Collectors.toMap(Definition::id, value -> value));
        for (var definition : ordered) for (var dependency : definition.dependencies())
            if (definition.service() != byId.get(dependency).service())
                throw new IllegalArgumentException("physical dependency crosses independently serviced lanes: " + definition.id() + " -> " + dependency);
        independent = ordered.stream().filter(value -> value.service() == FrontierV3PhysicalService.INDEPENDENT).toList();
        responsive = ordered.stream().filter(value -> value.service() == FrontierV3PhysicalService.RESPONSIVE).toList();
        ordinary = ordered.stream().filter(value -> value.service() == FrontierV3PhysicalService.ORDINARY).toList();
        diagnostics = ordered.stream().map(definition -> new Diagnostic(definition.id(), definition.stage(),
                definition.dependencies().stream().sorted().toList(), definition.exclusiveWrites().stream().sorted().toList(),
                definition.maxInvocationsPerTick(), definition.service())).toList();
    }

    void tick(ServerLevel world, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime) {
        tickIndependent(world, runtime);
        var turn = continuations.computeIfAbsent(runtime, ignored -> new Turn());
        long allowance = (long) (io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.RUNTIME_BUDGET_MILLIS.get() * 1_000_000D);
        if (turn.pass.begin(world.getGameTime())) turn.preparation = preparation.computeIfAbsent(world, ignored -> new FrontierV3PreparationAdmission(
                ordered.stream().filter(definition -> definition.admission() == Admission.DEFERABLE_PREPARATION)
                        .map(Definition::id).toList())).begin(allowance, turn.pass::elapsed);
        run(world, runtime, turn);
    }
    /** These producers own no legacy canonical facts. An unrelated WAL predecessor cannot gate their physical ports. */
    void tickIndependent(ServerLevel world, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime) {
        var turn = continuations.computeIfAbsent(runtime, ignored -> new Turn()); turn.independent.begin(world.getGameTime());
        turn.independent.run(independent.size(), () -> runtime.status().kind() == FrontierV3RuntimeStatus.Kind.ACTIVE,
                index -> invoke(independent.get(index), world, runtime, null));
    }
    void resume(ServerLevel world, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime) {
        tickIndependent(world, runtime);
        var turn = continuations.get(runtime);
        if (turn != null && turn.pass.current(world.getGameTime())) run(world, runtime, turn);
    }
    private void run(ServerLevel world, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime,
            Turn turn) {
        var admission = turn.preparation;
        activePreparation.put(world, admission);
        try { turn.pass.run(responsive.size(), ordinary.size(), () -> {
            var capacity = runtime.commandAdmissionCapacity();
            // A predecessor can quarantine the runtime. Preserve that primary trace and
            // stop this turn instead of throwing a second missing-Optional exception.
            return capacity.isPresent() && capacity.orElseThrow().hasCausalHeadroom() && !runtime.awaitingCanonicalPredecessor();
        }, index -> invoke(responsive.get(index), world, runtime, admission),
                index -> invoke(ordinary.get(index), world, runtime, admission));
        } finally { activePreparation.remove(world); }
    }
    private void invoke(Definition definition, ServerLevel world,
            FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime,
            FrontierV3PreparationAdmission.Turn admission) {
        // One invocation per stage/native tick, shared by host and ready callbacks.
        try (FrontierExecutionMetrics.Span ignored = FrontierExecutionMetrics.safelyBegin(runtime.executionMetrics(), FrontierExecutionMetrics.Stage.PHYSICAL,
                definition.id(), definition.stage().name().toLowerCase(java.util.Locale.ROOT))) {
            definition.tick().run(world, runtime);
        }
        if (definition.admission() == Admission.DEFERABLE_PREPARATION) admission.completeCandidate(definition.id());
    }

    boolean admitPreparation(ServerLevel world, String id) {
        var turn = activePreparation.get(world);
        return turn == null || turn.admit(id); // Direct owner/recovery entry is not a whole registry turn.
    }

    List<Diagnostic> diagnostics() { return diagnostics; }

    private static Set<String> normalized(Set<String> values, String role) {
        Objects.requireNonNull(values, role + "s");
        return Set.copyOf(values.stream().map(value -> requireId(value, role)).toList());
    }

    private static String requireId(String value, String role) {
        String normalized = Objects.requireNonNull(value, role).trim();
        if (normalized.isEmpty()) throw new IllegalArgumentException(role + " must not be blank");
        return normalized;
    }
}
