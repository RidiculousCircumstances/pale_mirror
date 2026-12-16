package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.EvasionDestinations;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof;
import io.farfrontier.palemirror.frontier.v3.model.routine.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.network.ResidentRoutinePresentationPayload;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentBehaviourState.*;

/** Native evidence/planning adapter. The personal owner decides; shared body/navigation owns all movement. */
final class FrontierV3OwnedResidentBehaviour {
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    private final FrontierV3ResidentBodyActivities motions;
    private final FrontierV3ResponsiveWork responsive = new FrontierV3ResponsiveWork();
    private ServerLevel urgentLevel;
    private FrontierV3ResidentEnvironment urgentEnvironment;
    private volatile long observedTick;
    /** Empty means unknown delivery outcome; the caller must recapture inputs. */
    static Optional<PersistentResidentBehaviour.Receipt> reviewReceipt(CompletableFuture<PersistentResidentBehaviour.Receipt> delivery) {
        try { return Optional.of(delivery.join()); }
        catch (java.util.concurrent.CompletionException unavailable) {
            if (!(unavailable.getCause() instanceof java.util.concurrent.TimeoutException)) throw unavailable;
            return Optional.empty();
        }
    }
    FrontierV3OwnedResidentBehaviour(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        motions = new FrontierV3ResidentBodyActivities(() -> bindings);
        homes = bindings.behaviours().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).map(Home::new).toList();
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) { homes.get(index).advance(level, environment, false); }
    /** Ready safety continuations do not wait for a complete economic round.
     * Repeated worker callbacks spend the same native tick's bounded allowance. */
    void resumeUrgent(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        urgentLevel = level; urgentEnvironment = environment; observedTick = level.getGameTime();
        responsive.drain(observedTick, 500_000L, System::nanoTime, () -> true);
    }
    String diagnostic(SubjectId actor) {
        var handle = bindings.behaviours().get(bindings.residentHome(actor));
        var state = handle == null ? null : handle.state().orElse(null); var job = state == null ? null : state.jobs().get(actor);
        return ",\"personalPurpose\":\"" + (job == null ? "NONE" : job.purpose()) + "\",\"personalPhase\":\"" + (job == null ? "NONE" : job.phase())
                + "\",\"personalRoutine\":\"" + (job == null ? "NONE" : job.routine().map(Enum::name).orElse("NONE"))
                + "\",\"personalSeat\":\"" + (job == null ? "NONE" : job.seat().map(value -> value.phase().name()).orElse("NONE")) + "\"";
    }
    private record Delivery(long revision, boolean urgent, Optional<ResidentSeatProgress> seat,
            CompletableFuture<PersistentResidentBehaviour.Receipt> receipt) { }
    private final class Home {
        final FrontierV3SecurityOwners.BehaviourHandle owner;
        final FrontierV3DueQueue<SubjectId> due = new FrontierV3DueQueue<>(Comparator.naturalOrder());
        final Map<SubjectId, FrontierV3OwnedBehaviourPlanning> planning = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final Map<SubjectId, FrontierV3SeatAttempt> seatAttempts = new HashMap<>();
        final Map<SubjectId, Delivery> deliveries = new HashMap<>();
        ServerLevel nativeLevel;
        Home(FrontierV3SecurityOwners.BehaviourHandle owner) {
            this.owner = owner;
            owner.onContinuationReady(this::continuationReady);
            residents.values().stream().filter(value -> value.declaration().settlementId().equals(owner.owner.subject())).forEach(resident -> {
                var actor = resident.declaration().id();
                resident.onBodyChange(owner.owner, () -> {
                    if (owner.state().filter(value -> value.jobs().containsKey(actor)).isPresent()) wake(actor);
                });
                resident.onAuthorityChange(owner.owner, () -> {
                    if (owner.state().filter(state -> Optional.ofNullable(state.threats().get(actor))
                                    .filter(threat -> observedTick < threat.quietUntil()).isPresent()
                            || state.jobs().containsKey(actor))
                            .isPresent()) wake(actor);
                });
            });
        }
        boolean urgent(long tick) {
            return owner.state().filter(state -> state.jobs().values().stream().anyMatch(job -> job.purpose() == Purpose.SAFETY)
                    || state.threats().values().stream().anyMatch(threat -> tick < threat.quietUntil())).isPresent();
        }
        void urgentReady() {
            if (urgent(observedTick)) responsive.offer(owner.owner, () -> {
                if (urgentLevel == null) return false;
                advance(urgentLevel, urgentEnvironment, true);
                return !urgent(urgentLevel.getGameTime());
            });
        }
        void continuationReady() { bindings.economyReady(owner.owner); urgentReady(); ready.run(); }
        void wake(SubjectId actor) { owner.readyActors.add(actor); continuationReady(); }
        void schedule(SubjectId actor, long tick) { due.schedule(actor, tick); }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, boolean urgentOnly) {
            nativeLevel = level;
            if (owner.failed()) throw new IllegalStateException("personal behaviour owner stopped");
            var state = owner.state().orElse(null);
            if (state == null) return;
            long tick = level.getGameTime();
            // Publications arrive on the actor dispatcher. Keep native attempt mutation on the server thread.
            seatAttempts.keySet().removeIf(actor -> residents.get(actor).authorityView().filter(value -> !value.state().alive()).isPresent());
            for (var actor : owner.readyActors) if (owner.readyActors.remove(actor)) schedule(actor, tick);
            deliveries.entrySet().removeIf(entry -> {
                var delivery = entry.getValue();
                if (!delivery.receipt().isDone()) return false;
                var receipt = reviewReceipt(delivery.receipt());
                delivery.seat().filter(ignored -> residents.get(entry.getKey()).authorityView()
                        .filter(value -> value.state().alive()).isPresent()).ifPresent(preparation -> receipt.flatMap(value -> FrontierV3SeatAttempt.accepted(
                        preparation.expected(), preparation.next(), value.accepted(),
                        Optional.ofNullable(value.state().jobs().get(entry.getKey())).flatMap(Job::seat)))
                        .ifPresent(attempt -> seatAttempts.putIfAbsent(entry.getKey(), attempt)));
                if (receipt.isEmpty()) io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn(
                        "PMV3_BEHAVIOUR_REVIEW_TIMEOUT owner={} actor={} revision={} result=UNKNOWN recapture=true", owner.owner, entry.getKey(), delivery.revision());
                if (receipt.isEmpty() || !receipt.orElseThrow().accepted() && receipt.orElseThrow().state().revision() != delivery.revision())
                    schedule(entry.getKey(), tick);
                return true;
            });
            boolean ordinaryInFlight = deliveries.values().stream().anyMatch(delivery -> !delivery.urgent());
            due.poll(tick, actor -> safetyDue(state, actor, tick),
                    actor -> !deliveries.containsKey(actor) && (safetyDue(state, actor, tick) || !urgentOnly && !ordinaryInFlight))
                    .ifPresent(actor -> review(level, environment, actor, safetyDue(state, actor, tick)));
        }
        private boolean safetyDue(ResidentBehaviourState state, SubjectId actor, long tick) {
            var job = state.jobs().get(actor);
            var threat = state.threats().get(actor);
            return job != null && job.purpose() == Purpose.SAFETY || threat != null && tick < threat.quietUntil();
        }
        void review(ServerLevel level, FrontierV3ResidentEnvironment environment, SubjectId actor, boolean urgent) {
            var state = owner.state().orElseThrow(); var resident = residents.get(actor);
            var authority = resident.authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null);
            var body = resident.bodyView().map(PersistentBodyOwner.Projection::state).orElse(null); var facts = resident.actuationFacts().orElse(null);
            var household = bindings.activities().get(owner.owner.subject()).state().orElse(null);
            var economy = bindings.economies().get(owner.owner.subject()).state().orElse(null);
            if (authority == null || body == null || facts == null || household == null || economy == null) { schedule(actor, level.getGameTime() + 1); return; }
            var job = state.jobs().get(actor); var rules = bootstrap.ruleset().residentLife().routines(); long tick = level.getGameTime();
            if (job != null && authority.permitsActuation(job.admission().successor()))
                navigation.computeIfAbsent(actor, key -> new FrontierV3OwnedActivityNavigation(resident, owner.owner, motions, () -> wake(actor))).advance(level, environment);
            var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor)); var nativeBody = entity instanceof Mob mob ? mob : null;
            var hot = hot(facts, nativeBody); var arrival = hot.map(value -> new ActorStationArrival(new ActorHotObservation(value, body.sequence()), body.body().location().supportingSurface()))
                    .filter(value -> FrontierV3SemanticMovement.arrived(level, nativeBody, value.station()));
            var person = new ResidentBehaviourReview.Person(authority, body, arrival,
                    hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body) : Optional.empty());
            int metabolism = authority.profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick);
            var householdPerson = household.people().get(actor);
            boolean food = householdPerson.nutrition().accrueThrough(tick, bootstrap.ruleset().residentLife(), metabolism).wantsFood(bootstrap.ruleset().residentLife());
            boolean work = economy.permissions().priorities().values().stream().anyMatch(people -> people.containsKey(actor));
            boolean preparedWalk = job != null && job.purpose() == Purpose.OPERATOR_WALK
                    || job == null && FrontierV3WalkPreparation.preferred(level.getServer(), actor).isPresent();
            // An explicit free-body scenario does not depend on optional leisure's
            // economic priority eligibility. Concrete needs and authority still apply.
            boolean ordinaryNeed = food || !preparedWalk && work || householdPerson.meal().isPresent() || householdPerson.production().isPresent();
            FrontierV3WalkPreparation.observe(level.getServer(),actor,job,ordinaryNeed,()->wake(actor));
            var offer = Optional.<Job>empty(); var target = Optional.<SurfaceAnchor>empty(); var settledSeat = Optional.<ResidentSeatProgress>empty();
            var saferRoute = Optional.<PedestrianPathProof>empty();
            var escapeStep = Optional.<PedestrianPathProof>empty();
            var threat = Optional.ofNullable(state.threats().get(actor));
            var sight = threat.flatMap(value -> hot.flatMap(observation -> {
                var attacker = level.getEntity(value.target().entity());
                int radius = bootstrap.ruleset().security().observationRadius();
                if (attacker == null || !attacker.isAlive() || !value.target().dimension().equals(level.dimension().location().toString())
                        || nativeBody.distanceToSqr(attacker) > radius * (double) radius || !nativeBody.hasLineOfSight(attacker)) return Optional.empty();
                return Optional.of(new ResidentBehaviourReview.Sight(new ActorHotObservation(observation, body.sequence()), value.observation(),
                        SurfaceAnchor.at(attacker.getBlockX(), attacker.getBlockY() - 1, attacker.getBlockZ()),
                        nativeBody.distanceToSqr(attacker) <= Math.pow(bootstrap.ruleset().evasion().dangerRadius(), 2), tick));
            }));
            boolean danger = ResidentBehaviourReview.danger(state, person, bootstrap.ruleset().evasion(), tick);
            boolean free = authority.pending().isEmpty() && (authority.current().isEmpty() && authority.continuations().isEmpty()
                    || authority.current().filter(value -> value.execution().activityKind() == ActorActivityKind.PRESENCE).isPresent());
            if (job == null && danger && authority.pending().isEmpty() && authority.current().filter(value -> value.execution().activityKind() == ActorActivityKind.GUARD
                    || value.request().activity().interruption() == ActorActivityCapability.Interruption.TERMINAL_ONLY).isEmpty()) {
                // Admit safety before discovery: the former owner checkpoints motion once;
                // route preparation cannot endlessly chase a still-moving work origin.
                offer = Optional.of(offer(state, authority, facts.location().supportingSurface(), Purpose.SAFETY, Optional.empty(), Optional.empty(), Optional.empty(), tick));
            } else if (job == null && free && preparedWalk && !ordinaryNeed && !danger) {
                // The operator has already chosen the semantic goal. Acquire
                // its free activity before the common movement owner prepares
                // geometry and a route; do not race another preparatory planner.
                offer = FrontierV3WalkPreparation.preferred(level.getServer(), actor).map(destination ->
                        offer(state, authority, destination, Purpose.OPERATOR_WALK, Optional.of(ResidentRoutine.Kind.STROLL),
                                Optional.empty(), Optional.empty(), tick));
            } else if (job == null && free && !preparedWalk && !ordinaryNeed && !danger && tick >= state.cooldowns().getOrDefault(actor,
                    new Cooldown(0, rules.admissionInterval() * (1 + Math.floorMod(actor.hashCode(), 40)))).eligibleAt()
                    && state.jobs().values().stream().filter(value -> value.purpose() == Purpose.LEISURE).count() < rules.activeLimit()) {
                long ordinal = state.cooldowns().getOrDefault(actor, new Cooldown(0, 0)).completedSequence() + 1;
                var kind = ResidentRoutines.selectKind(actor, ordinal, rules.seatedRest());
                // Choosing a seat needs a real body, not a pre-existing activity grant.
                // A vacant resident acquires LEISURE before movement or ENTER is permitted.
                boolean nativeSeatCandidate = facts.body().filter(value -> value.phase() == FencedRecoveryPhase.RUNNING)
                        .filter(value -> FrontierV3ActorActuation.currentBody(facts, new ActorBodyId(actor, value.authorityEpoch()), nativeBody)).isPresent();
                if (kind == ResidentRoutine.Kind.SIT && (!nativeSeatCandidate || ResidentRoutines.authoredSeats(bootstrap, owner.owner.subject()).isEmpty()))
                    kind = ResidentRoutine.Kind.LOOK_AROUND;
                var selected = plan(environment, state, authority, facts, Purpose.LEISURE, kind, threat, nativeBody, tick);
                if (selected.isPresent()) {
                    var value = selected.orElseThrow();
                    if (value.seat().filter(place -> FrontierV3SeatProvider.find(place.kind()).flatMap(provider -> provider.available(level, place, nativeBody)).filter(Boolean::booleanValue).isEmpty()).isEmpty())
                        offer = Optional.of(offer(state, authority, value.target(), Purpose.LEISURE, value.routine(), value.seat(),
                                Optional.of(value.routeHint()).filter(path->path.destination().equals(value.target())), tick));
                }
            } else if (job != null && job.purpose() == Purpose.SAFETY && danger && authority.permitsActuation(job.admission().successor())
                    && (job.phase() == Phase.SELECTING || job.phase() == Phase.ESCAPING || job.phase() == Phase.PAUSING && threat.flatMap(Threat::visibleTarget)
                        .filter(point -> EvasionDestinations.distance(facts.location().supportingSurface(), point) < bootstrap.ruleset().evasion().safeRadius()).isPresent())) {
                if (hot.isPresent() && (job.phase() == Phase.SELECTING && job.goalRevision() == 1 || job.phase() == Phase.PAUSING)) {
                    var observedThreat = sight.map(ResidentBehaviourReview.Sight::target).or(() -> threat.flatMap(Threat::visibleTarget));
                    escapeStep = observedThreat.flatMap(point -> firstEscapeStep(level, nativeBody, facts.location(), point));
                }
                if (escapeStep.isEmpty()) {
                    var selected = plan(environment, state, authority, facts, Purpose.SAFETY, null, threat, nativeBody, tick);
                    target = selected.map(FrontierV3OwnedBehaviourPlanning.Selection::target);
                    saferRoute = selected.map(FrontierV3OwnedBehaviourPlanning.Selection::routeHint);
                }
            }
            if (job != null && job.seat().isPresent()) settledSeat = seat(level, environment.geometry(), nativeBody, facts, person, job, seatAttempts);
            else seatAttempts.remove(actor);
            if (job != null && hot.isPresent()) present(level, nativeBody, job, hot.orElseThrow(), tick);
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (scope != null && job != null) ActivityTrace.record(scope, job.admission().successor(), "personal-behaviour", ActivityTrace.Kind.STATE,
                    job.phase().name(), job.purpose().name(), job.admission().activity().owner().value(), tick, state.revision(), hot.isPresent() ? "HOT" : "COLD",
                    Map.of("routine", job.routine().map(Enum::name).orElse(""), "target", job.target().toString(), "danger", danger, "ordinaryNeed", ordinaryNeed,
                            "routeHintSurfaces", job.routeHint().map(path -> path.edges() + 1).orElse(0L)));
            var input = new ResidentBehaviourReview.Input(person, offer, target, ordinaryNeed, settledSeat, sight, Set.of(), tick, saferRoute, escapeStep);
            var receipt = AskPattern.<PersistentResidentBehaviour.Command, PersistentResidentBehaviour.Receipt>ask(owner.actor,
                    reply -> new PersistentResidentBehaviour.Review(state, input, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            deliveries.put(actor, new Delivery(state.revision(), urgent, settledSeat, receipt));
            receipt.whenComplete((ignored, failure) -> continuationReady());
            schedule(actor, tick + (danger ? bootstrap.ruleset().evasion().reviewTicks() : rules.admissionInterval()));
        }
        Optional<FrontierV3OwnedBehaviourPlanning.Selection> plan(FrontierV3ResidentEnvironment environment, ResidentBehaviourState state, ResidentAuthorityState authority,
                ActorActuationFacts facts, Purpose purpose, ResidentRoutine.Kind kind, Optional<Threat> threat, Mob nativeBody, long tick) {
            var reserved = state.jobs().values().stream().flatMap(value -> value.seat().stream()).map(value -> value.place().id()).collect(java.util.stream.Collectors.toSet());
            if (kind == ResidentRoutine.Kind.SIT) for (var place : ResidentRoutines.authoredSeats(bootstrap, owner.owner.subject())) {
                if (EvasionDestinations.distance(facts.location().supportingSurface(), place.approach()) <= bootstrap.ruleset().residentLife().routines().strollRadius()
                        && FrontierV3SeatProvider.find(place.kind()).flatMap(provider -> provider.available(nativeLevel, place, nativeBody))
                            .filter(Boolean.FALSE::equals).isPresent()) reserved.add(place.id());
            }
            var protection = bindings.homes().get(owner.owner.subject()).view().stream().flatMap(value -> value.state().appointments().values().stream())
                    .map(value -> residents.get(value.duty().execution().actorId())).filter(Objects::nonNull).flatMap(value -> value.bodyView().stream())
                    .map(value -> value.state().body().location().supportingSurface()).toList();
            var calculator = planning.computeIfAbsent(authority.owner().subject(), actor -> new FrontierV3OwnedBehaviourPlanning(() -> wake(actor)));
            var selected = calculator.advance(environment, new FrontierV3OwnedBehaviourPlanning.Input(environment.geometry(), owner.owner, authority, facts, purpose, kind, threat,
                    purpose == Purpose.SAFETY ? Set.of() : reserved, protection), tick);
            var scope = FrontierV3ActivityTrace.scope(nativeLevel, owner.owner.subject());
            if (scope != null) {
                var diagnostic = new HashMap<>(calculator.diagnostic()); diagnostic.put("requestedRoutine", kind == null ? "" : kind.name());
                diagnostic.put("selectedRoutine", selected.flatMap(FrontierV3OwnedBehaviourPlanning.Selection::routine).map(Enum::name).orElse(""));
                diagnostic.put("reusedCompletedRead", selected.map(FrontierV3OwnedBehaviourPlanning.Selection::reusedCompletedRead).orElse(false));
                ActivityTrace.record(scope, authority.current().map(ResidentAuthorityState.Grant::execution).orElse(null), "personal-destination", ActivityTrace.Kind.DECISION,
                        selected.isPresent() ? "READY" : "PREPARING", purpose.name(), authority.owner().subject().value(), tick, state.revision(), "OWNER_CURSOR", diagnostic);
            }
            return selected;
        }
        Job offer(ResidentBehaviourState state, ResidentAuthorityState authority, SurfaceAnchor target, Purpose purpose, Optional<ResidentRoutine.Kind> kind, Optional<SeatPlace> seat,
                Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof> routeHint, long tick) {
            var actor = authority.owner().subject(); long sequence = state.sequence() + 1;
            var id = new SubjectId("personal:" + actor.value().replace(':', '-') + "-" + sequence);
            var admission = authority.current().isEmpty() ? ResidentAuthorityChange.Admission.VACANT
                    : authority.current().orElseThrow().request().activity().interruption() == ActorActivityCapability.Interruption.RETAIN_CONTINUATION
                        ? ResidentAuthorityChange.Admission.SUSPEND : ResidentAuthorityChange.Admission.REPLACE;
            var request = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(owner.owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence), authority.generation(),
                    authority.current().map(ResidentAuthorityState.Grant::execution), new ResidentAuthorityChange.Activity(purpose.activity(), id,
                            ActorExecutionComposition.CAPABILITIES.require(purpose.activity()).interruption()), admission, Optional.empty());
            return new Job(purpose, kind, request, target, residents.get(actor).bodyView().orElseThrow().state().body().location().supportingSurface(), Phase.ADMITTING,
                    tick, tick, 1, seat.map(place -> SeatUse.reserve(request.successor(), place, tick)), Optional.empty(), routeHint);
        }
    }
    private Optional<PedestrianPathProof> firstEscapeStep(ServerLevel level, Mob body, ActorLocation location, SurfaceAnchor threat) {
        var origin = location.supportingSurface();
        if (!FrontierV3SurfaceObservation.at(body, origin)) return Optional.empty();
        var profile = location.navigationProfile();
        var path = new ArrayList<SurfaceAnchor>();
        path.add(origin);
        var collision = new FrontierV3PathClearance.Query(level, body);
        var from = body.position();
        for (int edge = 0; edge < EvasionDestinations.MAX_INITIAL_EDGES; edge++) {
            var here = path.getLast();
            var currentFeet = from;
            var next = Arrays.stream(FacilityFacing.values())
                    .flatMap(direction -> java.util.stream.IntStream.rangeClosed(-Math.min(1, profile.dropBlocks()), Math.min(1, profile.stepUpBlocks()))
                        .mapToObj(grade -> SurfaceAnchor.at(here.x() + direction.x(), here.y() + grade, here.z() + direction.z())))
                    .filter(point -> bootstrap.bounds().contains(point.support()) && EvasionDestinations.startsAway(here, point, threat))
                    .sorted(Comparator.comparingDouble((SurfaceAnchor point) -> EvasionDestinations.distance(point, threat)).reversed())
                    .filter(point -> FrontierV3LoadedWorld.ready(level, new net.minecraft.core.BlockPos(point.x(), point.y() + 1, point.z())))
                    .filter(point -> FrontierV3SemanticMovement.targetIsNavigable(level, body, point))
                    .filter(point -> collision.move(currentFeet, FrontierV3SemanticMovement.point(level, point, body.getBbWidth())))
                    .findFirst();
            if (next.isEmpty()) break;
            path.add(next.orElseThrow());
            from = FrontierV3SemanticMovement.point(level, path.getLast(), body.getBbWidth());
        }
        return path.size() == 1 ? Optional.empty() : Optional.of(PedestrianPathProof.from(path));
    }
    private static Optional<ActorActuationId> hot(ActorActuationFacts facts, Mob actor) {
        if (actor == null || !actor.isAlive() || !facts.executionAdmitted()) return Optional.empty();
        return facts.body().filter(value -> value.phase() == FencedRecoveryPhase.RUNNING).flatMap(body -> facts.execution().map(execution ->
                new ActorActuationId(new ActorBodyId(facts.actorId(), body.authorityEpoch()), execution))).filter(value -> FrontierV3ActorActuation.current(facts, value, actor));
    }
    /** Cleanup is limited to this exact retained predecessor. It grants neither navigation nor a new activity. */
    private static Optional<ActorActuationId> seatBody(ActorActuationFacts facts, Mob actor, ResidentBehaviourReview.Person person, Job job) {
        if (!person.authority().current().equals(Optional.of(job.grant()))) return Optional.empty();
        return facts.body().filter(value -> value.phase() == FencedRecoveryPhase.RUNNING)
                .map(value -> new ActorActuationId(new ActorBodyId(job.actor(), value.authorityEpoch()), job.admission().successor()))
                .filter(value -> FrontierV3ActorActuation.currentBody(facts, value.body(), actor));
    }
    private static Optional<ResidentSeatProgress> seat(ServerLevel level, FrontierWorldState geometry, Mob actor, ActorActuationFacts facts,
            ResidentBehaviourReview.Person person, Job job, Map<SubjectId, FrontierV3SeatAttempt> attempts) {
        var use = job.seat().orElseThrow(); var actuation = seatBody(facts, actor, person, job);
        var provider = FrontierV3SeatProvider.find(use.place().kind()).orElse(null); if (provider == null) return Optional.empty();
        var proof = actuation.filter(value -> FrontierV3SupportedBodyCapture.observe(level, actor)
                .filter(person.body().body().location().body()::equals).isPresent()).map(value -> new ActorHotObservation(value, person.body().sequence()));
        var pose = proof.isEmpty() ? ResidentSeatProgress.Pose.UNKNOWN : provider.seated(geometry, use, actor)
                ? ResidentSeatProgress.Pose.SEATED : !actor.isPassenger() ? ResidentSeatProgress.Pose.STANDING : ResidentSeatProgress.Pose.UNKNOWN;
        if (use.pendingBody().isEmpty()) {
            var acknowledged = attempts.get(job.actor());
            if (acknowledged != null && acknowledged.awaitingPublication(use)) return Optional.empty();
            attempts.remove(job.actor());
            if (person.vacancy().isPresent() && person.body().lastAccepted().map(ActorBodyOwnerEvent::change)
                    .filter(value -> value instanceof ActorBodyOwnerEvent.SeatExited exited && exited.contact().seat().equals(use)).isPresent())
                return Optional.of(new ResidentSeatProgress(use, use.changed(SeatUse.Action.EXIT, true, level.getGameTime()), Optional.empty(), ResidentSeatProgress.Pose.UNKNOWN));
            if (actuation.isEmpty() || proof.isEmpty()) return Optional.empty();
            var action = job.phase() == Phase.SEATING ? SeatUse.Action.ENTER : job.phase() == Phase.EXITING ? SeatUse.Action.EXIT : null;
            if (action == null || action == SeatUse.Action.ENTER && !person.authority().permitsActuation(use.execution())) return Optional.empty();
            return Optional.of(new ResidentSeatProgress(use, use.prepared(actuation.orElseThrow(), action, SeatUse.ExecutionMode.LOCAL), proof, pose));
        }
        var action = use.pendingAction().orElseThrow(); var surface = person.body().body().location().supportingSurface();
        boolean seated = actuation.isPresent() ? provider.seated(geometry, use, actor) : person.vacancy().isPresent() && surface.equals(use.place().contact());
        boolean applied = action == SeatUse.Action.EXIT
                ? pose == ResidentSeatProgress.Pose.STANDING || !seated && !surface.equals(use.place().contact())
                : seated && surface.equals(use.place().contact());
        var attempted = attempts.get(job.actor());
        if (applied || person.vacancy().isPresent() || attempted != null && attempted.addresses(use) && attempted.outcome().isPresent()
                && (attempted.outcome().filter(value -> value == FrontierV3NativeEffect.Outcome.REFUSED_WITHOUT_EFFECT).isPresent()
                    || pose == ResidentSeatProgress.Pose.STANDING))
            return Optional.of(new ResidentSeatProgress(use, use.changed(action, applied, level.getGameTime()), proof, pose));
        if (actuation.isEmpty() || proof.isEmpty() || !use.pendingBody().equals(actuation)) return Optional.empty();
        if (attempted == null || !attempted.addresses(use)) {
            // A joint checkpoint can retain ENTER after mounting and subsequent displacement.
            // Positive standing evidence abandons that intent; it never grants another ENTER.
            if (pose == ResidentSeatProgress.Pose.STANDING && (action == SeatUse.Action.ENTER || !surface.equals(use.place().contact())))
                return Optional.of(new ResidentSeatProgress(use, use.changed(action, false, level.getGameTime()), proof, pose));
            return Optional.empty();
        }
        if (attempted.outcome().isPresent()) return Optional.empty();
        // An ENTER prepared just before another owner requested the body is cancelled without insertion.
        if (action == SeatUse.Action.ENTER && (job.phase() != Phase.SEATING || !person.authority().permitsActuation(use.execution()))) {
            attempted.invoke(use, () -> FrontierV3NativeEffect.Outcome.REFUSED_WITHOUT_EFFECT); return Optional.empty();
        }
        provider.contact(level, geometry, use, actor, actuation.orElseThrow(), action).ifPresent(contact -> {
            if (contact.ready().getAsBoolean()) attempted.invoke(use, contact.change());
        });
        return Optional.empty();
    }
    private static void present(ServerLevel level, Mob actor, Job job, ActorActuationId actuation, long tick) {
        if (job.purpose() != Purpose.LEISURE || job.phase() != Phase.PAUSING || !actuation.execution().equals(job.admission().successor())) return;
        if (job.routine().filter(kind -> kind == ResidentRoutine.Kind.LOOK_AROUND).isPresent()) {
            double yaw = Math.toRadians(actor.getYRot() + 55 * Math.sin((tick - job.phaseAt()) / 35.0));
            actor.getLookControl().setLookAt(actor.getX() - 3 * Math.sin(yaw), actor.getEyeY(), actor.getZ() + 3 * Math.cos(yaw));
        } else if (job.routine().filter(kind -> kind == ResidentRoutine.Kind.GREET).isPresent()) {
            level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, actor.getBoundingBox().inflate(6),
                    other -> other != actor && other.isAlive() && (other instanceof net.minecraft.server.level.ServerPlayer
                        || FrontierV3ActorCarrierComposition.declaredBy(other).filter(value -> value.kind() == ActorKind.RESIDENT).isPresent()))
                .stream().filter(actor::hasLineOfSight).min(Comparator.comparingDouble(actor::distanceToSqr)).ifPresent(other -> actor.getLookControl().setLookAt(other, 30, 30));
        }
        int age = (int) Math.min(2400, Math.max(0, tick - job.phaseAt()));
        var payload = new ResidentRoutinePresentationPayload(actor.getId(), actor.getUUID(), actuation.body().physicalEpoch(), actuation.execution().generation(),
                Math.max(1, tick), job.routine(), age, 40);
        for (var player : level.players()) if (player.distanceToSqr(actor) <= 128 * 128 && NetworkRegistry.hasChannel(player.connection, ResidentRoutinePresentationPayload.TYPE.id()))
            PacketDistributor.sendToPlayer(player, payload);
    }
}
