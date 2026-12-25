package io.farfrontier.palemirror.frontier.v3.kernel;

import java.util.concurrent.CompletableFuture;

/** Short exclusive access to a shared cooperative builder. A contender awaits
 * release of this slice, not completion of the whole algorithm: it may become
 * the next helper even if the original consumer withdrew. Never blocks a thread. */
public final class SharedPreparationLease {
    private boolean held;
    private CompletableFuture<Void> released;

    public synchronized boolean tryAcquire() {
        if (held) return false;
        held = true; return true;
    }
    /** Register after a failed tryAcquire. A release in between is already ready. */
    public synchronized Pending pending() {
        if (!held) return new Pending(CompletableFuture.completedFuture(null));
        if (released == null) released = new CompletableFuture<>();
        return new Pending(released);
    }
    public void release() {
        CompletableFuture<Void> signal;
        synchronized (this) {
            if (!held) throw new IllegalStateException("preparation lease is not held");
            held = false; signal = released; released = null;
        }
        // Never execute readiness callbacks inside the lease monitor.
        if (signal != null) signal.complete(null);
    }
    /** Stackless cooperative yield. Builder finally blocks release nested leases;
     * the calculation boundary retains the cursor and readiness signal. */
    public static final class Pending extends RuntimeException {
        private final CompletableFuture<Void> readiness;
        private int work;
        private Pending(CompletableFuture<Void> readiness) {
            super(null, null, false, false); this.readiness = readiness;
        }
        public CompletableFuture<Void> readiness() { return readiness; }
        /** Thread-confined receipt travelling with this one stackless yield.
         * Each unwinding producer adds only its unreturned local work. */
        public Pending addWork(int spent) {
            if (spent < 0) throw new IllegalArgumentException("negative preparation work");
            work = Math.addExact(work, spent); return this;
        }
        public int takeWork() { int spent = work; work = 0; return spent; }
        public int reportedWork() { return work; }
    }
}
