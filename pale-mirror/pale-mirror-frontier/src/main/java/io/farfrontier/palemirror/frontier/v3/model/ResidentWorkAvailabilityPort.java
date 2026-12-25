package io.farfrontier.palemirror.frontier.v3.model;

/** Family-owned immediate opportunity inquiry. It must be read-only and must not call the selector. */
public interface ResidentWorkAvailabilityPort {
    ResidentWorkKind kind();
    HumanCapability capability();
    boolean available(FrontierWorldState state, ResidentProfile resident, long atTick);

    /** Family-owned facts behind a prepared opportunity. A legacy inquiry cannot
     * manufacture a publication proof from its boolean answer. */
    default java.util.Optional<Read> read(FrontierWorldState state, ResidentProfile resident, long atTick) {
        return java.util.Optional.empty();
    }
    /** A CPU yield retains this exact inquiry. Completed empty means an explicit
     * unported proof, never a business refusal or an unfinished calculation. */
    interface ReadCalculation {
        boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget);
        java.util.Optional<Read> result();
    }
    default ReadCalculation prepareRead(FrontierWorldState state, ResidentProfile resident, long atTick) {
        return new ReadCalculation() {
            private boolean done;
            private java.util.Optional<Read> result;
            public boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
                if (done) return true;
                if (!budget.tryAcquire()) return false;
                result = read(state, resident, atTick); done = true; return true;
            }
            public java.util.Optional<Read> result() {
                if (!done) throw new IllegalStateException("work opportunity calculation is not complete");
                return result;
            }
        };
    }
    record Read(FrontierBootstrap bootstrap, ResidentProfile resident, ResidentWorkKind kind,
                long atTick, boolean available, java.util.Optional<Long> recheckAt,
                java.util.function.BiPredicate<FrontierWorldState, Long> inputsCurrent) {
        public Read {
            java.util.Objects.requireNonNull(bootstrap); java.util.Objects.requireNonNull(resident);
            java.util.Objects.requireNonNull(kind); java.util.Objects.requireNonNull(inputsCurrent);
            java.util.Objects.requireNonNull(recheckAt);
            if (atTick < 0) throw new IllegalArgumentException("negative work opportunity time");
            if (recheckAt.filter(boundary -> boundary <= atTick).isPresent()) throw new IllegalArgumentException("expired work opportunity");
        }
        public boolean current(FrontierWorldState state, long now) {
            return state.bootstrap() == bootstrap && now >= atTick
                    && recheckAt.map(boundary -> now < boundary).orElse(true)
                    && resident.equals(state.humanPopulation().resident(resident.id())) && inputsCurrent.test(state, now);
        }
    }

    /** Selection inspects retained readiness; only a selected owner requests calculation.
     * UNRESOLVED is not a reservation and cannot claim or hold a resident. */
    default io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.Readiness readiness(
            FrontierWorldState state, ResidentProfile resident, long atTick) {
        return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.inspectAvailability(
                () -> available(state, resident, atTick));
    }
}
