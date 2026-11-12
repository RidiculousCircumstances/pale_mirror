package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianCalculationMemory;
import java.util.List;
import java.util.function.Supplier;

/** Connects declared process continuations to their actual calculation dependencies, not their business stages. */
public final class PedestrianPlanningContinuations {
    private static PedestrianPlanningWakeIndex current;
    private PedestrianPlanningContinuations() { }
    record RecoveryCandidate(ScheduledAction action, Supplier<List<ProposedEvent>> planning) { }
    private record RecoveredWait(ScheduledAction action, PedestrianRoutePlanning.Prepared<List<ProposedEvent>> advice) { }
    /** Volatile hints only: effects are discarded; changed or already registered continuations win. */
    public static final class Recovery {
        private final PedestrianPlanningWakeIndex owner;
        private final List<RecoveredWait> waits;
        private Recovery(PedestrianPlanningWakeIndex owner, List<RecoveredWait> waits) { this.owner = owner; this.waits = List.copyOf(waits); }
        public void publish(java.util.function.Predicate<ScheduledAction> retained) {
            if (current != owner) throw new IllegalStateException("planning recovery lost its runtime owner");
            for (var wait : waits) if (retained.test(wait.action()) && !owner.tracks(wait.action())) {
                if (!wait.advice().inspectionsCurrent()) continue;
                var ready = wait.advice().acquire();
                owner.restore(wait.action(), wait.advice().observation().requests(), wait.advice().reads(), wait.advice().observation().unresolvedInspections());
                owner.acknowledgeAvailable(wait.action(), PedestrianRoutePlanning::readFact);
                owner.changed(ready, PedestrianRoutePlanning::readFact);
            }
        }
    }
    static Supplier<Recovery> prepareRestore(Supplier<List<RecoveryCandidate>> candidates) {
        var owner = java.util.Objects.requireNonNull(current, "planning recovery owner");
        var view = PedestrianRoutePlanning.readView();
        return () -> {
            var waits = new java.util.ArrayList<RecoveredWait>();
            for (var candidate : candidates.get()) {
                var advice = PedestrianRoutePlanning.prepare(view, candidate.planning());
                if (!advice.observation().requests().isEmpty()) waits.add(new RecoveredWait(candidate.action(), advice));
            }
            return new Recovery(owner, waits);
        };
    }
    static boolean held(ScheduledAction action, java.util.function.BooleanSupplier ownerAssessment) {
        if (waiting(action)) return true;
        boolean held = ownerAssessment.getAsBoolean();
        var index = current; if (index != null) index.ownerHeld(action, held);
        return held;
    }
    static boolean waiting(ScheduledAction action) {
        var index = current;
        return index != null && index.waiting(action);
    }
    static void reconsiderOwnerHold(FrontierWorldState state, ScheduledAction action, SimInstant at) {
        var index = current;
        if (index == null) return;
        var proof = index.ownerHold(action);
        if (proof.isPresent() && (!proof.orElseThrow().action().equals(action) || !proof.orElseThrow().current(state, at)))
            index.obsoleteAdvice(action);
    }
    static java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>> technicalHold(
            FrontierWorldState state, ScheduledAction action, SimInstant at) {
        reconsiderOwnerHold(state, action, at);
        var index = current;
        if (index == null || !index.waiting(action)) return java.util.Optional.empty();
        var proof = index.ownerHold(action);
        return java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<>(action, java.util.Set.of(),
                proof.flatMap(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold::recheckAt),
                later -> current == index && index.waiting(action) && proof.map(value -> value.stillHeld().test(later)).orElse(true)));
    }
    static void markParked(ScheduledAction action) {
        if (current == null) throw new IllegalStateException("calculation hold has no continuation owner");
        current.markParked(action);
    }
    public static synchronized AutoCloseable bind(PedestrianPlanningWakeIndex index) {
        if (current != null) throw new IllegalStateException("planning continuations already have an owner");
        current = java.util.Objects.requireNonNull(index);
        return () -> { synchronized (PedestrianPlanningContinuations.class) {
            if (current != index) throw new IllegalStateException("foreign planning continuation release");
            current = null;
        } };
    }
    static List<ProposedEvent> plan(ScheduledAction action, Supplier<List<ProposedEvent>> planning) {
        var index = current;
        if (index == null) return planning.get();
        var observation = PedestrianRoutePlanning.observe(index.reads(action), planning);
        return publish(index, action, observation, observation.update());
    }
    /** Detached advice captures route evidence; only accepted owner completion publishes dependencies. */
    static io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation prepare(
            ScheduledAction action, Supplier<List<ProposedEvent>> planning) {
        var index = current;
        var view = PedestrianRoutePlanning.readView();
        var reads = index == null ? PedestrianCalculationMemory.empty() : index.reads(action);
        return () -> {
            var prepared = PedestrianRoutePlanning.prepare(view, reads, planning);
            return () -> {
                if (current != index) throw new IllegalStateException("prepared planning lost its runtime owner");
                if (!prepared.inspectionsCurrent()) return retryInspection(index, action);
                var ready = prepared.acquire(index == null ? PedestrianCalculationMemory.empty() : index.reads(action));
                if (index == null) return prepared.observation().result();
                var result = publish(index, action, prepared.observation(), prepared.update());
                index.changed(ready, PedestrianRoutePlanning::readFact);
                return result;
            };
        };
    }
    /** Advice and its fresh exact continuation share one declared route-dependency story.
     * Worker reads never acquire native work; only revalidated owner completion does. */
    static io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState> advisory(
            ScheduledAction action,
            io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState> advice) {
        var index = current; var view = PedestrianRoutePlanning.readView();
        var reads = index == null ? PedestrianCalculationMemory.empty() : index.reads(action);
        var snapshot = index == null ? advice : index.advice(action).orElse(advice);
        class SliceReads {
            PedestrianCalculationMemory.Update update = PedestrianCalculationMemory.Update.adding(PedestrianCalculationMemory.empty()).basedOn(reads);
            final java.util.Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest> requests = new java.util.LinkedHashSet<>();
            final java.util.Map<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest,
                    io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPlanningService> demands = new java.util.LinkedHashMap<>();
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianInspectionReads inspections =
                    index == null ? io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianInspectionReads.empty() : index.inspections(action);
        }
        var progress = new SliceReads();
        return ScheduledAdvisory.sliced(advice.executionOwner(), advice.executionService(), advice.executionUrgency(), () -> {
            var slice = PedestrianRoutePlanning.prepare(view, progress.update.result(), snapshot::advance);
            if (slice.observation().result().isEmpty() && !slice.observation().requests().isEmpty())
                throw new IllegalStateException("a CPU continuation must return its external route wait to the owner");
            progress.update = progress.update.then(slice.update());
            progress.requests.addAll(slice.observation().requests()); progress.demands.putAll(slice.demands());
            progress.inspections = progress.inspections.merge(slice.observation().unresolvedInspections());
            return slice.observation().result().map(completion -> {
            var prepared = new PedestrianRoutePlanning.Prepared<>(new PedestrianRoutePlanning.Observation<>(completion,
                    java.util.List.copyOf(progress.requests), progress.update, progress.inspections), progress.demands);
            java.util.function.BooleanSupplier inspectionsCurrent = () -> prepared.inspectionsCurrent()
                    && (index == null || index.inspections(action).current());
            return new ScheduledAdvisory.Completion<FrontierWorldState>() {
                private boolean staleInspection;
                @Override public String rejectionReason() {
                    return staleInspection ? prepared.observation().unresolvedInspections().complete()
                            ? "ROUTE_INSPECTION_CHANGED" : "ROUTE_INSPECTION_CAPACITY" : prepared.observation().result().rejectionReason();
                }
                @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledWait<FrontierWorldState>> hold(
                        FrontierWorldState state, SimInstant at) {
                    if (current != index) throw new IllegalStateException("owner wait lost its planning runtime");
                    staleInspection = !inspectionsCurrent.getAsBoolean();
                    if (staleInspection) { if (index != null) index.obsoleteAdvice(action); return java.util.Optional.empty(); }
                    var waiting = prepared.observation().result().hold(state, at);
                    if (waiting.isEmpty()) return waiting;
                    var wait = waiting.orElseThrow();
                    if (!wait.proof().action().equals(action)) throw new IllegalArgumentException("owner wait has a foreign planning generation");
                    if (!wait.proof().current(state, at)) {
                        if (index != null) index.obsoleteAdvice(action);
                        return java.util.Optional.empty();
                    }
                    return java.util.Optional.of(wrapWait(index, action, prepared, snapshot, wait));
                }
                @Override public java.util.Optional<ScheduledPreparation> revalidate(FrontierWorldState state, SimInstant at) {
                    if (current != index) throw new IllegalStateException("advice lost its planning runtime owner");
                    staleInspection = !inspectionsCurrent.getAsBoolean();
                    if (staleInspection) { if (index != null) index.obsoleteAdvice(action); return java.util.Optional.empty(); }
                    var accepted = prepared.observation().result().revalidate(state, at);
                    if (accepted.isEmpty() && index != null) index.obsoleteAdvice(action);
                    return accepted.map(preparation -> {
                        var ready = prepared.acquire(index == null ? PedestrianCalculationMemory.empty() : index.reads(action));
                        if (index != null) index.changed(ready, PedestrianRoutePlanning::readFact);
                        var exactView = PedestrianRoutePlanning.readView();
                        if (preparation instanceof ScheduledPreparation.Ready publication) {
                            return new ScheduledPreparation.Ready(() -> {
                                if (current != index) throw new IllegalStateException("ready advice lost its planning owner");
                                if (!inspectionsCurrent.getAsBoolean()) return retryInspection(index, action);
                                var observed = PedestrianRoutePlanning.observe(prepared.reads(), publication.completion());
                                if (index == null) return observed.result();
                                var requests = new java.util.LinkedHashSet<>(prepared.observation().requests());
                                requests.addAll(observed.requests());
                                return publish(index, action, new PedestrianRoutePlanning.Observation<>(observed.result(),
                                        java.util.List.copyOf(requests), observed.update(), prepared.observation().unresolvedInspections().merge(observed.unresolvedInspections())), prepared.update().then(observed.update()),
                                        java.util.Optional.of(snapshot));
                            });
                        }
                        return () -> {
                            var exact = PedestrianRoutePlanning.prepare(exactView, prepared.reads(), preparation::prepare);
                            return () -> {
                                if (current != index) throw new IllegalStateException("advice continuation lost its planning owner");
                                if (!inspectionsCurrent.getAsBoolean() || !exact.inspectionsCurrent()) return retryInspection(index, action);
                                var changes = exact.acquire(index == null ? PedestrianCalculationMemory.empty() : index.reads(action));
                                var completion = PedestrianRoutePlanning.observe(exact.reads(), exact.observation().result());
                                if (index == null) return completion.result();
                                var requests = new java.util.LinkedHashSet<>(prepared.observation().requests());
                                requests.addAll(exact.observation().requests()); requests.addAll(completion.requests());
                                var update = prepared.update().then(exact.update()).then(completion.update());
                                var result = publish(index, action,
                                        new PedestrianRoutePlanning.Observation<>(completion.result(), java.util.List.copyOf(requests), completion.update(),
                                                prepared.observation().unresolvedInspections().merge(exact.observation().unresolvedInspections()).merge(completion.unresolvedInspections())),
                                        update, java.util.Optional.of(snapshot));
                                index.changed(changes, PedestrianRoutePlanning::readFact); return result;
                            };
                        };
                    });
                }
            };
            });
        });
    }
    /** Operational readiness changed after preparation, without a world event.
     * No old business effects or new dependencies may escape. Preserve the exact
     * canonical due generation; recovery can rebuild its disposable preparation. */
    private static List<ProposedEvent> retryInspection(PedestrianPlanningWakeIndex index, ScheduledAction action) {
        if (index != null) index.obsoleteAdvice(action);
        return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(), action)));
    }
    private static io.farfrontier.palemirror.frontier.v3.kernel.ScheduledWait<FrontierWorldState> wrapWait(
            PedestrianPlanningWakeIndex index, ScheduledAction action,
            PedestrianRoutePlanning.Prepared<ScheduledAdvisory.Completion<FrontierWorldState>> prepared,
            ScheduledAdvisory<FrontierWorldState> advice,
            io.farfrontier.palemirror.frontier.v3.kernel.ScheduledWait<FrontierWorldState> wait) {
        var inspections = prepared.observation().unresolvedInspections();
        if (index == null || prepared.observation().requests().isEmpty()) {
            // A canonical refusal must not retain the advisory's whole snapshot
            // just to remember that this actor is waiting for stock/ownership.
            var activated = new boolean[1];
            var proof = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>(action, wait.proof().wakeKeys(), wait.proof().recheckAt(),
                    state -> current == index && inspections.current() && wait.proof().stillHeld().test(state));
            return new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledWait<>(proof, () -> {
                if (current != index || activated[0]) throw new IllegalStateException("owner wait activated in another runtime or twice");
                wait.activate().run();
                activated[0] = true;
                if (index != null) index.ownerHeld(action, true);
            });
        }
        var registered = new boolean[1];
        var proof = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>(action, wait.proof().wakeKeys(), wait.proof().recheckAt(),
                state -> current == index && (registered[0] ? index.inspections(action).current() : inspections.current())
                        && (!registered[0] || index.waiting(action)) && wait.proof().stillHeld().test(state));
        return new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledWait<>(proof, () -> {
            if (current != index || registered[0]) throw new IllegalStateException("owner calculation wait has a stale or repeated activation");
            wait.activate().run();
            var ready = prepared.acquire(index.reads(action));
            var reads = prepared.update().applyTo(index.reads(action));
            index.retainCalculation(action, prepared.observation().requests(), reads, advice, prepared.observation().unresolvedInspections(), wait.proof());
            registered[0] = true;
            index.acknowledgeAvailable(action, PedestrianRoutePlanning::readFact);
            index.changed(ready, PedestrianRoutePlanning::readFact);
        });
    }
    private static List<ProposedEvent> publish(PedestrianPlanningWakeIndex index, ScheduledAction action,
            PedestrianRoutePlanning.Observation<List<ProposedEvent>> observation, PedestrianCalculationMemory.Update reads) {
        return publish(index, action, observation, reads, index.advice(action));
    }
    private static List<ProposedEvent> publish(PedestrianPlanningWakeIndex index, ScheduledAction action,
            PedestrianRoutePlanning.Observation<List<ProposedEvent>> observation, PedestrianCalculationMemory.Update reads,
            java.util.Optional<ScheduledAdvisory<FrontierWorldState>> advice) {
        // A calculation-only wait changes no business state and has no elapsed-time
        // deadline. Retain the exact due generation instead of inventing a future
        // retry which later needs a second durable command to become runnable.
        // A real transition owns its successor timing and is never rewritten here.
        var result = observation.result();
        boolean calculationOnly = !observation.requests().isEmpty() && result.size() == 1
                && result.getFirst().payload() instanceof ScheduleEffect.Rescheduled replacement
                && replacement.scheduleId().equals(action.id())
                && result.getFirst().subject().equals(action.subject())
                && replacement.replacement().equals(new ScheduledAction(action.id(), replacement.replacement().dueAt(),
                        action.priority(), action.subject(), action.kind(), action.weight()));
        if (calculationOnly) result = List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(), action)));
        ScheduledAction successor = null;
        for (var event : result) {
            if (event.payload() instanceof ScheduleEffect.Rescheduled replacement && replacement.scheduleId().equals(action.id()))
                successor = replacement.replacement();
            else if (event.payload() instanceof ScheduleEffect.Created created && created.action().id().equals(action.id()))
                successor = created.action();
            else if (event.payload() instanceof ScheduleEffect.Cancelled cancelled && cancelled.scheduleId().equals(action.id()))
                successor = null;
        }
        if (successor == null) index.remove(action.id());
        else {
            index.stage(action, successor, observation.requests(), calculationOnly
                    ? reads.applyTo(index.reads(action)) : PedestrianCalculationMemory.empty(), calculationOnly ? advice : java.util.Optional.empty(),
                    calculationOnly ? observation.unresolvedInspections() : io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianInspectionReads.empty());
            index.acknowledgeAvailable(successor, PedestrianRoutePlanning::readFact);
        }
        return result;
    }
}
