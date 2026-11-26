package io.farfrontier.palemirror.frontier.v3.runtime;

import io.farfrontier.palemirror.frontier.v3.api.FrontierEvent;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.EngineLimits;
import io.farfrontier.palemirror.frontier.v3.kernel.DeterministicProcessDescriptor;
import io.farfrontier.palemirror.frontier.v3.kernel.DeterministicProcessRegistry;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodecs;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledWait;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledActionPlanner;
import io.farfrontier.palemirror.frontier.v3.kernel.TransactionCommitter;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjectionCompiler;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldStateTransitionValidator;
import io.farfrontier.palemirror.frontier.v3.model.KernelQuarantineObserved;
import io.farfrontier.palemirror.frontier.v3.model.SceneCauseKind;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldProcessCodecs;
import io.farfrontier.palemirror.frontier.v3.process.FrontierDurationProcessDriverRegistry;
import io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** Composes the kernel's initial state, scheduler and failure reporter. */
public final class FrontierWorldConfigurationFactory {
    private FrontierWorldConfigurationFactory() { }

    static DeterministicProcessRegistry processRegistry(PayloadCodecs codecs) {
        FrontierWorldProcessCatalog.requirePhysicalLifecycleComposition();
        List<DeterministicProcessDescriptor> descriptors = FrontierWorldProcessCatalog.descriptors();
        DeterministicProcessRegistry registry = new DeterministicProcessRegistry(descriptors, codecs,
                FrontierWorldProcessCodecs.typesByProcess());
        FrontierDurationProcessDriverRegistry.requireCurrentComposition(descriptors, FrontierWorldProcessCatalog.scheduledKinds(),
                Set.of(SceneCauseKind.values()), codecs.types());
        return registry;
    }

    private static java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation> prepareScheduled(
            DeterministicProcessRegistry registry, FrontierWorldState state, ScheduledAction action, io.farfrontier.palemirror.frontier.v3.api.SimInstant instant) {
        return FrontierWorldProcessCatalog.prepareScheduled(registry, state, action, instant).map(preparation -> preparation.within(
                scope -> () -> FrontierWorldState.duringUnpublishedTransition(() ->
                        io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(scope)),
                completion -> () -> FrontierWorldState.duringUnpublishedTransition(() ->
                        io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(completion))));
    }
    static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> create(FrontierBootstrap bootstrap) {
        return create(bootstrap,io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState.empty());
    }
    public static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> create(FrontierBootstrap bootstrap,
            io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState sources) {
        return create(bootstrap,sources,Optional.empty());
    }
    public static FrontierEngineConfiguration<FrontierWorldState,FrontierWorldProjection> create(FrontierBootstrap bootstrap,
            io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState sources,
            io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration independentOutputs) {
        if(!independentOutputs.owner().world().equals(bootstrap.worldId()))throw new IllegalArgumentException("output assignment belongs to another world");
        return create(bootstrap,sources,Optional.of(independentOutputs));
    }
    private static FrontierEngineConfiguration<FrontierWorldState,FrontierWorldProjection> create(FrontierBootstrap bootstrap,
            io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState sources,
            Optional<io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration> independentOutputs) {
        FrontierWorldState seeded=FrontierWorldState.initial(bootstrap,sources);
        FrontierWorldState initial=independentOutputs.map(world->seeded.withChanges(io.farfrontier.palemirror.frontier.v3.model.FrontierWorldStateUpdate.begin()
                .productionStations(seeded.productionStations().assignIndependentOutputs(world)))).orElse(seeded);
        var registry = FrontierWorldRuntimeDefinition.processRegistry();
        ScheduledActionPlanner<FrontierWorldState> scheduler = new ScheduledActionPlanner<>() {
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return FrontierWorldRuntimeDefinition.planScheduled(state, action);
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                                                      SimInstant currentInstant) {
                return FrontierWorldRuntimeDefinition.planScheduled(state, action, currentInstant);
            }
            @Override public Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation> preparation(
                    FrontierWorldState state, ScheduledAction action, SimInstant instant) {
                return prepareScheduled(registry, state, action, instant);
            }
            @Override public Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<FrontierWorldState>> advice(
                    FrontierWorldState state, ScheduledAction action, SimInstant instant) {
                return FrontierWorldProcessCatalog.adviceScheduled(registry, state, action, instant).map(advice -> ScheduledAdvisory.sliced(advice.executionOwner(), advice.executionService(), advice.executionUrgency(), () ->
                    FrontierWorldState.duringUnpublishedTransition(() ->
                            io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(advice::advance)).map(completion ->
                    new ScheduledAdvisory.Completion<FrontierWorldState>() {
                        @Override public String rejectionReason() { return completion.rejectionReason(); }
                        @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState current, SimInstant at) {
                            return FrontierWorldState.duringUnpublishedTransition(() ->
                                    io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(() -> completion.hold(current, at)))
                                    .map(wait -> new ScheduledWait<>(new ScheduledHold<>(wait.proof().action(), wait.proof().wakeKeys(), wait.proof().recheckAt(), candidate ->
                                            FrontierWorldState.duringUnpublishedTransition(() ->
                                                    io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(
                                                            () -> wait.proof().stillHeld().test(candidate)))), wait.activate()));
                        }
                        @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current, SimInstant at) {
                            return FrontierWorldState.duringUnpublishedTransition(() ->
                                    io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(() -> completion.revalidate(current, at)))
                                    .map(preparation -> preparation.within(
                                        scope -> () -> FrontierWorldState.duringUnpublishedTransition(() ->
                                                io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(scope)),
                                        exact -> () -> FrontierWorldState.duringUnpublishedTransition(() ->
                                                io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope.within(exact))));
                        }
                    })));

            }
            @Override public boolean held(FrontierWorldState state, ScheduledAction action) {
                return FrontierWorldRuntimeDefinition.scheduledHeld(state, action);
            }
            @Override public boolean admissionInPreparation(ScheduledAction action) {
                return FrontierWorldProcessCatalog.admissionInPreparation(registry, action);
            }
            @Override public Optional<ScheduledHold<FrontierWorldState>> technicalHold(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                return FrontierWorldProcessCatalog.technicalHold(registry, state, action, at);
            }
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>>
                    holdProof(FrontierWorldState state, ScheduledAction action) {
                return FrontierWorldRuntimeDefinition.holdProof(state, action);
            }
            @Override public int admissionWeight(FrontierWorldState state, ScheduledAction action) {
                return FrontierWorldRuntimeDefinition.scheduledAdmissionWeight(state, action);
            }
            @Override public java.util.Set<SubjectId> holdWakeKeys(FrontierWorldState state, ScheduledAction action) {
                return FrontierWorldRuntimeDefinition.holdWakeKeys(state, action);
            }
            @Override public java.util.Set<SubjectId> wakeKeys(FrontierWorldState previous,
                                                                 FrontierWorldState next, FrontierEvent event) {
                return FrontierWorldRuntimeDefinition.wakeKeys(previous, next, event);
            }
            @Override public List<ScheduledAction> reconsideredBy(FrontierWorldState previous, FrontierWorldState next, SimInstant instant) {
                return FrontierWorldProcessCatalog.reconsideredSchedules(registry, previous, next, instant);
            }
            @Override public List<ScheduledAction> retiredBy(FrontierWorldState previous, FrontierWorldState next,
                                                               FrontierEvent event, Supplier<List<ScheduledAction>> pending) {
                return FrontierWorldRuntimeDefinition.retiredSchedules(previous, next, event, pending);
            }
        };
        var initialSchedules = FrontierWorldProcessCatalog.initialSchedule(bootstrap);
        // Retain four declared initial cohorts (needs, work, movement and wakes),
        // without increasing per-host-turn classification or execution budgets.
        int scheduleCapacity = Math.min(io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SCHEDULES,
                Math.max(4_096, Math.multiplyExact(initialSchedules.size(), 4)));
        return new FrontierEngineConfiguration<>(bootstrap.worldId(), initial, SimInstant.ZERO, FrontierWorldRuntimeDefinition::planCommand,
                scheduler, FrontierWorldRuntimeDefinition::reduce, new FrontierWorldStateCodec(bootstrap), FrontierWorldProjectionCompiler::compile,
                new EngineLimits(4_096, 1_200L, 4_096, scheduleCapacity), initialSchedules,
                TransactionCommitter.noOp(), FrontierWorldStateTransitionValidator.INSTANCE)
                .withKernelQuarantineReporter((state, world, causes, instant, boundary, failure) -> Optional.of(new ProposedEvent(
                        new SubjectId(world.value()), new KernelQuarantineObserved(new SubjectId(world.value()),
                        switch (boundary) {
                            case COMMAND_TRANSACTION -> KernelQuarantineObserved.Producer.COMMAND_TRANSACTION;
                            case DUE_CAPACITY -> KernelQuarantineObserved.Producer.DUE_CAPACITY;
                            case DUE_TRANSACTION -> KernelQuarantineObserved.Producer.DUE_TRANSACTION;
                        }, failure.getClass().getSimpleName()))));
    }
}
