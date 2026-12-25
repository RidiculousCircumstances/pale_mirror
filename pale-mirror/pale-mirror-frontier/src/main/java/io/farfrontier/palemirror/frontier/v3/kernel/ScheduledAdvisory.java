package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import java.util.Optional;

/** Explicit owner capability for disposable snapshot advice, never precomputed mutations.
 * While it runs, independent canonical work may proceed. Only its owner may validate
 * dependencies and supply a fresh exact-predecessor preparation for publication.
 * Preparation may resume against the same captured immutable inputs after
 * external calculation readiness; it must have no publication side effects. */
@FunctionalInterface
public interface ScheduledAdvisory<S> {
    Completion<S> prepare();
    /** One bounded CPU slice. Empty retains this exact unfinished computation,
     * not a business refusal or an external I/O wait. */
    default Optional<Completion<S>> advance() { return Optional.of(prepare()); }
    /** Hosts dispatch only explicitly addressed work; pure inline callers need no address. */
    default ScheduledExecutionOwner executionOwner() {
        throw new IllegalStateException("asynchronous preparation requires a declared execution owner");
    }
    /** Ordinary service has no special admission rights. Producers must explicitly
     * declare responsive work; wrappers preserve that declaration. */
    default ScheduledAdviceService executionService() { return ScheduledAdviceService.ORDINARY; }
    default ScheduledExecutionUrgency executionUrgency() { return ScheduledExecutionUrgency.ORDINARY; }
    static <S> ScheduledAdvisory<S> owned(ScheduledExecutionOwner owner, ScheduledAdvisory<S> work) {
        return owned(owner, ScheduledAdviceService.ORDINARY, work);
    }
    static <S> ScheduledAdvisory<S> owned(ScheduledExecutionOwner owner, ScheduledAdviceService service, ScheduledAdvisory<S> work) {
        return owned(owner,service,work.executionUrgency(),work);
    }
    static <S> ScheduledAdvisory<S> owned(ScheduledExecutionOwner owner, ScheduledAdviceService service,
            ScheduledExecutionUrgency urgency,ScheduledAdvisory<S> work) {
        java.util.Objects.requireNonNull(owner); java.util.Objects.requireNonNull(service); java.util.Objects.requireNonNull(work);
        java.util.Objects.requireNonNull(urgency);
        return new ScheduledAdvisory<>() {
            @Override public ScheduledExecutionOwner executionOwner() { return owner; }
            @Override public ScheduledAdviceService executionService() { return service; }
            @Override public ScheduledExecutionUrgency executionUrgency() { return urgency; }
            @Override public Completion<S> prepare() { return work.prepare(); }
            @Override public Optional<Completion<S>> advance() { return work.advance(); }
        };
    }
    static <S> ScheduledAdvisory<S> sliced(ScheduledExecutionOwner owner,
            java.util.function.Supplier<Optional<Completion<S>>> slice) {
        return sliced(owner, ScheduledAdviceService.ORDINARY, slice);
    }
    static <S> ScheduledAdvisory<S> sliced(ScheduledExecutionOwner owner, ScheduledAdviceService service,
            java.util.function.Supplier<Optional<Completion<S>>> slice) {
        return sliced(owner,service,ScheduledExecutionUrgency.ORDINARY,slice);
    }
    static <S> ScheduledAdvisory<S> sliced(ScheduledExecutionOwner owner, ScheduledAdviceService service,
            ScheduledExecutionUrgency urgency,java.util.function.Supplier<Optional<Completion<S>>> slice) {
        java.util.Objects.requireNonNull(owner); java.util.Objects.requireNonNull(service); java.util.Objects.requireNonNull(slice);
        java.util.Objects.requireNonNull(urgency);
        return new ScheduledAdvisory<>() {
            @Override public ScheduledExecutionOwner executionOwner() { return owner; }
            @Override public ScheduledAdviceService executionService() { return service; }
            @Override public ScheduledExecutionUrgency executionUrgency() { return urgency; }
            @Override public Optional<Completion<S>> advance() { return slice.get(); }
            /** Pure inline hosts finish the same finite CPU computation. Native
             * hosts call advance and yield the owner mailbox between slices. */
            @Override public Completion<S> prepare() {
                for (;;) {
                    if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("advice interrupted");
                    var result = advance(); if (result.isPresent()) return result.orElseThrow();
                }
            }
        };
    }
    @FunctionalInterface
    interface Completion<S> {
        /** A worker-produced refusal is a retained wait, never a completion
         * event or an instruction to run expensive admission on the host. */
        default Optional<ScheduledWait<S>> hold(S current, SimInstant executionAt) { return Optional.empty(); }
        static <S> Completion<S> waiting(ScheduledHold<S> proof) {
            var waiting = ScheduledWait.passive(proof);
            return new Completion<>() {
                @Override public Optional<ScheduledWait<S>> hold(S current, SimInstant at) { return Optional.of(waiting); }
                @Override public Optional<ScheduledPreparation> revalidate(S current, SimInstant at) { return Optional.empty(); }
                @Override public String rejectionReason() { return "OWNER_WAIT_CHANGED"; }
            };
        }
        /** Empty rejects obsolete advice without consuming the retained due action. */
        Optional<ScheduledPreparation> revalidate(S current, SimInstant executionAt);
        /** Bounded advisory telemetry only; never consulted by admission or policy. */
        default String rejectionReason() { return "UNSPECIFIED"; }
    }
}
