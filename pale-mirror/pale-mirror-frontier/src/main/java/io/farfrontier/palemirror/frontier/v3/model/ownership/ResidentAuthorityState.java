package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecution;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** One resident's activity authority. Pending handoff fences actuation; it grants no successor permission. */
public record ResidentAuthorityState(CanonicalOwnerId owner, Optional<ResidentDeathNotice> death,
        Map<CanonicalOwnerId, Long> acceptedSequences, Map<CanonicalOwnerId, Set<ActorActivityKind>> permittedActivities,
        long generation, Optional<Grant> current, List<Grant> continuations, Optional<Pending> pending,
        Optional<ResidentAuthorityChange> lastCompleted, Optional<io.farfrontier.palemirror.frontier.v3.model.ResidentProfile> profile) {
    public ResidentAuthorityState(CanonicalOwnerId owner, Optional<ResidentDeathNotice> death,
            Map<CanonicalOwnerId, Long> acceptedSequences, Map<CanonicalOwnerId, Set<ActorActivityKind>> permittedActivities,
            long generation, Optional<Grant> current, List<Grant> continuations, Optional<Pending> pending, Optional<ResidentAuthorityChange> lastCompleted) {
        this(owner, death, acceptedSequences, permittedActivities, generation, current, continuations, pending, lastCompleted, Optional.empty());
    }
    public ResidentAuthorityState withInitialProfile(io.farfrontier.palemirror.frontier.v3.model.ResidentProfile initial) {
        if (generation != 0 || current.isPresent() || pending.isPresent() || lastCompleted.isPresent() || death.isPresent() || profile.isPresent())
            throw new IllegalArgumentException("person declaration can be supplied only to its unused genesis authority");
        return new ResidentAuthorityState(owner, death, acceptedSequences, permittedActivities, generation, current, continuations, pending, lastCompleted, Optional.of(initial));
    }
    public static final int MAX_CONTROLLERS = 10;
    public record Grant(ResidentAuthorityChange.Acquire request, ActorExecutionId execution) {
        public Grant {
            Objects.requireNonNull(request); Objects.requireNonNull(execution);
            if (!request.successor().equals(execution))
                throw new IllegalArgumentException("grant differs from its admitted request");
        }
        public CanonicalOwnerId controller() { return request.operation().producer(); }
    }
    public record Pending(ResidentAuthorityChange change, boolean activityReady, boolean physicalReady, boolean resumeReady) {
        public Pending {
            Objects.requireNonNull(change);
            if (change instanceof ResidentAuthorityChange.Retire) throw new IllegalArgumentException("paused retirement does not hand off current actuation");
        }
        public static Pending opened(ResidentAuthorityChange change) {
            boolean vacant = change.predecessor().isEmpty();
            boolean resuming = change instanceof ResidentAuthorityChange.Acquire acquire
                    && acquire.admission() == ResidentAuthorityChange.Admission.RESUME;
            return new Pending(change, vacant, vacant, !resuming);
        }
        public Pending acknowledged(ResidentAuthorityChange.Party party) {
            return switch (party) {
                case ACTIVITY -> new Pending(change, true, physicalReady, resumeReady);
                case PHYSICAL -> new Pending(change, activityReady, true, resumeReady);
                case RESUMING_ACTIVITY -> new Pending(change, activityReady, physicalReady, true);
            };
        }
        public boolean ready() { return activityReady && physicalReady && resumeReady; }
    }

    public ResidentAuthorityState {
        Objects.requireNonNull(profile);
        if (profile.filter(value -> !value.id().equals(owner.subject())).isPresent()) throw new IllegalArgumentException("foreign resident profile");
        Objects.requireNonNull(owner); Objects.requireNonNull(death);
        acceptedSequences = Map.copyOf(acceptedSequences);
        permittedActivities = permittedActivities.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
        if (!permittedActivities.keySet().equals(acceptedSequences.keySet()) || permittedActivities.values().stream().anyMatch(Set::isEmpty))
            throw new IllegalArgumentException("each resident controller requires its explicit nonempty activity permissions");
        var permissions = permittedActivities;
        Objects.requireNonNull(current); continuations = List.copyOf(continuations);
        Objects.requireNonNull(pending); Objects.requireNonNull(lastCompleted);
        if (owner.kind() != CanonicalOwnerId.Kind.ACTOR_EXECUTION || generation < 0)
            throw new IllegalArgumentException("resident authority requires its declared owner and generation");
        if (acceptedSequences.isEmpty() || acceptedSequences.size() > MAX_CONTROLLERS)
            throw new IllegalArgumentException("resident activity controllers must be declared and bounded");
        for (var entry : acceptedSequences.entrySet()) {
            if (!entry.getKey().world().equals(owner.world()) || entry.getValue() < 0
                    || entry.getKey().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                        && entry.getKey().kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY
                        && entry.getKey().kind() != CanonicalOwnerId.Kind.COMBAT
                        && entry.getKey().kind() != CanonicalOwnerId.Kind.CULTIVATION
                        && entry.getKey().kind() != CanonicalOwnerId.Kind.FORESTRY
                        && entry.getKey().kind() != CanonicalOwnerId.Kind.EXTRACTION
                        && entry.getKey().kind() != CanonicalOwnerId.Kind.CLINICAL && entry.getKey().kind() != CanonicalOwnerId.Kind.LOGISTICS && entry.getKey().kind() != CanonicalOwnerId.Kind.TRADE && entry.getKey().kind()
                            != CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR && entry.getKey().kind() != CanonicalOwnerId.Kind.TRANSPORT)
                throw new IllegalArgumentException("foreign or non-activity controller");
        }
        if (generation == 0 && (current.isPresent() || !continuations.isEmpty() || lastCompleted.isPresent()))
            throw new IllegalArgumentException("unused resident authority cannot retain completed authority");
        if (death.isPresent() && (current.isPresent() || !continuations.isEmpty() || pending.isPresent()))
            throw new IllegalArgumentException("dead resident cannot retain execution authority");
        if (generation > 0) new ActorExecution(owner.subject(), generation, current.map(Grant::execution),
                continuations.stream().map(Grant::execution).toList());
        death.ifPresent(notice -> {
            if (!notice.target().equals(owner)) throw new IllegalArgumentException("foreign terminal activity revocation");
        });
        var grants = new ArrayList<>(continuations); current.ifPresent(grants::add);
        for (var grant : grants) if (!grant.controller().world().equals(owner.world()) || !grant.request().target().equals(owner)
                || acceptedSequences.getOrDefault(grant.controller(), -1L) < grant.request().operation().sequence()
                || !permissions.getOrDefault(grant.controller(), Set.of()).contains(grant.execution().activityKind()))
            throw new IllegalArgumentException("execution grant lacks its declared owner or accepted operation");
        pending.ifPresent(value -> {
            if (!value.change().target().equals(owner) || value.change().expectedGeneration() != generation
                    || !value.change().predecessor().equals(current.map(Grant::execution))
                    || !value.change().operation().producer().world().equals(owner.world())
                    || value.change() instanceof ResidentAuthorityChange.Acquire acquire
                        && !permissions.getOrDefault(acquire.operation().producer(), Set.of()).contains(acquire.activity().kind()))
                throw new IllegalArgumentException("handoff lost its exact local predecessor");
        });
    }

    public static ResidentAuthorityState vacant(CanonicalOwnerId owner,
            Map<CanonicalOwnerId, Set<ActorActivityKind>> permissions) {
        var sequences = new java.util.LinkedHashMap<CanonicalOwnerId, Long>();
        permissions.keySet().forEach(controller -> sequences.put(controller, 0L));
        return new ResidentAuthorityState(owner, Optional.empty(), sequences, permissions, 0, Optional.empty(), List.of(), Optional.empty(), Optional.empty());
    }
    public boolean permitsActuation(ActorExecutionId execution) {
        return alive() && pending.isEmpty()
                && current.map(Grant::execution).equals(Optional.of(execution));
    }
    /** Exact admitted requests remain acknowledged while their activity is paused. */
    public boolean acquired(ResidentAuthorityChange.Acquire request) {
        return current.filter(grant -> grant.request().equals(request)).isPresent()
                || continuations.stream().anyMatch(grant -> grant.request().equals(request));
    }
    /** Completion survives a later controller's resume overwriting lastCompleted.
     * An accepted-but-pending release or the same retained activity is not done. */
    public boolean released(ResidentAuthorityChange.Release release) {
        if (!release.target().equals(owner) || generation < release.expectedGeneration()
                || acceptedSequences.getOrDefault(release.operation().producer(), 0L) < release.operation().sequence()
                || pending.filter(value -> value.change().equals(release)).isPresent()) return false;
        var producer = release.operation().producer(); var activity = release.execution().activityOwnerId();
        return java.util.stream.Stream.concat(current.stream(), continuations.stream())
                .noneMatch(grant -> grant.controller().equals(producer) && grant.execution().activityOwnerId().equals(activity));
    }

    /** A retained RESUME request proves one exact successor, including while
     * handoff is pending or that successor has already been interrupted again.
     * This is reference adoption only: permitsActuation remains authoritative. */
    public Optional<Grant> resumptionSuccessor(CanonicalOwnerId controller, ActorExecutionId retained) {
        if (!alive() || !retained.actorId().equals(owner.subject())) return Optional.empty();
        var preparing = pending.stream().map(Pending::change).filter(ResidentAuthorityChange.Acquire.class::isInstance)
                .map(ResidentAuthorityChange.Acquire.class::cast).map(request -> new Grant(request, request.successor()));
        return java.util.stream.Stream.concat(preparing, java.util.stream.Stream.concat(current.stream(), continuations.stream()))
                .filter(grant -> grant.controller().equals(controller) && grant.request().admission() == ResidentAuthorityChange.Admission.RESUME
                        && grant.request().continuation().equals(Optional.of(retained))
                        && grant.execution().actorId().equals(retained.actorId()) && grant.execution().activityKind() == retained.activityKind()
                        && grant.execution().activityOwnerId().equals(retained.activityOwnerId()) && grant.execution().generation() > retained.generation())
                .findFirst();
    }

    /** A family may resume its exact top continuation after a temporary activity
     * releases the actor. This builds a request, not an admitted execution. */
    public Optional<ResidentAuthorityChange.Acquire> resumption(CanonicalOwnerId controller, ActorExecutionId retained) {
        if (!alive() || pending.isPresent() || current.isPresent() || continuations.isEmpty()) return Optional.empty();
        var top = continuations.getFirst();
        if (!top.controller().equals(controller) || !top.execution().equals(retained)) return Optional.empty();
        return Optional.of(new ResidentAuthorityChange.Acquire(owner, new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_RESUME,
                Math.incrementExact(acceptedSequences.get(controller))), generation, Optional.empty(), top.request().activity(), ResidentAuthorityChange.Admission.RESUME, Optional.of(retained)));
    }

    /** Replay validates event structure. Rule eligibility is decided before persistence. */
    public ResidentAuthorityState opened(ResidentAuthorityChange change) {
        var sequences = accept(change);
        return new ResidentAuthorityState(owner, death, sequences, permittedActivities, generation, current,
                continuations, Optional.of(Pending.opened(change)), lastCompleted, profile);
    }
    private Map<CanonicalOwnerId, Long> accept(ResidentAuthorityChange change) {
        if (pending.isPresent() || !change.target().equals(owner) || change.expectedGeneration() != generation
                || !change.predecessor().equals(current.map(Grant::execution)))
            throw new IllegalArgumentException("persisted handoff has a foreign local predecessor");
        if (change instanceof ResidentAuthorityChange.Acquire acquire
                && !permittedActivities.getOrDefault(change.operation().producer(), Set.of()).contains(acquire.activity().kind()))
            throw new IllegalArgumentException("activity producer lacks this declared family permission");
        var sequences = new java.util.LinkedHashMap<>(acceptedSequences);
        var previous = sequences.get(change.operation().producer());
        if (previous == null || change.operation().sequence() <= previous)
            throw new IllegalArgumentException("activity operation repeats or lacks its declared producer");
        sequences.put(change.operation().producer(), change.operation().sequence());
        return sequences;
    }
    public ResidentAuthorityState retired(ResidentAuthorityChange.Retire change) {
        var sequences = accept(change);
        var retained = continuations.stream().filter(grant -> grant.execution().equals(change.continuation())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("retirement lacks its exact paused execution"));
        if (!retained.controller().equals(change.operation().producer()))
            throw new IllegalArgumentException("continuation retired by a foreign controller");
        var chain = new ArrayList<>(continuations); chain.remove(retained);
        return new ResidentAuthorityState(owner, death, sequences, permittedActivities, generation, current,
                chain, Optional.empty(), Optional.of(change), profile);
    }
    public ResidentAuthorityState checkpointed(ResidentAuthorityChange.Checkpoint acknowledgement) {
        var retained = pending.orElseThrow(() -> new IllegalArgumentException("checkpoint without retained handoff"));
        if (!retained.change().equals(acknowledgement.change())) throw new IllegalArgumentException("foreign handoff checkpoint");
        return copy(generation, current, continuations,
                Optional.of(retained.acknowledged(acknowledgement.party())), lastCompleted);
    }
    public ResidentAuthorityState completed() {
        var retained = pending.orElseThrow(() -> new IllegalArgumentException("completion without retained handoff"));
        if (!retained.ready()) throw new IllegalArgumentException("handoff has unacknowledged obligations");
        var change = retained.change();
        if (change instanceof ResidentAuthorityChange.Release)
            return copy(generation, Optional.empty(), continuations, Optional.empty(), Optional.of(change));
        var acquire = (ResidentAuthorityChange.Acquire) change;
        var chain = new ArrayList<>(continuations);
        if (acquire.admission() == ResidentAuthorityChange.Admission.SUSPEND) chain.addFirst(current.orElseThrow());
        if (acquire.admission() == ResidentAuthorityChange.Admission.RESUME) {
            if (chain.isEmpty() || !acquire.continuation().equals(Optional.of(chain.getFirst().execution())))
                throw new IllegalArgumentException("resume lost its exact immediate continuation");
            chain.removeFirst();
        }
        var next = new Grant(acquire, acquire.successor());
        return copy(next.execution().generation(), Optional.of(next), chain, Optional.empty(), Optional.of(change));
    }
    public boolean alive() { return death.isEmpty(); }
    public ResidentAuthorityState died(ResidentDeathNotice notice) {
        if (!notice.target().equals(owner)) throw new IllegalArgumentException("death notice belongs to another resident authority");
        if (death.isPresent() && !death.equals(Optional.of(notice))) throw new IllegalArgumentException("resident already retains another terminal notice");
        return new ResidentAuthorityState(owner, Optional.of(notice), acceptedSequences, permittedActivities, generation,
                Optional.empty(), List.of(), Optional.empty(), lastCompleted, profile);
    }
    private ResidentAuthorityState copy(long nextGeneration, Optional<Grant> next, List<Grant> chain,
            Optional<Pending> waiting, Optional<ResidentAuthorityChange> completed) {
        return new ResidentAuthorityState(owner, death, acceptedSequences, permittedActivities, nextGeneration, next, chain, waiting, completed, profile);
    }
}
