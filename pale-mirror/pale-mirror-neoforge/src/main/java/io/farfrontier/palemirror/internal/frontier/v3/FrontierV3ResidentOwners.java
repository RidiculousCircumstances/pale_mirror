package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;

/** Local Pekko child addresses and read-only publications. PostgreSQL owners alone mutate the facts. */
final class FrontierV3ResidentOwners {
    sealed interface Command permits Open, Stop, ChildStopped, Continue, AuthorityPublished, BodyPublished, OwnerStopped, SubscribeController, ReplayController { }
    record Open(ActorRef<Map<SubjectId, ResidentHandle>> reply) implements Command { }
    record Stop() implements Command { }
    private record ChildStopped(ActorRef<?> child) implements Command { }
    record SubscribeController(CanonicalOwnerId controller, ActorRef<PersistentResidentAuthority.Projection> notifications) implements Command {
        SubscribeController { Objects.requireNonNull(controller); Objects.requireNonNull(notifications); }
    }
    private record ReplayController(CanonicalOwnerId controller, List<SubjectId> actors, int offset) implements Command { }
    private record Continue() implements Command { }
    private record AuthorityPublished(PersistentResidentAuthority.Projection value) implements Command { }
    private record BodyPublished(PersistentBodyOwner.Projection value) implements Command { }
    private record OwnerStopped(CanonicalOwnerId owner) implements Command { }

    static final class ResidentHandle {
        private final OwnedActorDeclaration declaration;
        private final CanonicalOwnerId authorityId, bodyId;
        private final ActorRef<PersistentResidentAuthority.Command> authority;
        private final ActorRef<PersistentBodyOwner.Command> body;
        // The registry actor is the sole writer. Native readers never synthesize a newer publication.
        private volatile PersistentResidentAuthority.Projection authorityView;
        private volatile PersistentBodyOwner.Projection bodyView;
        private volatile boolean failed;
        private FrontierV3OwnedRouteRejection routeRejection;
        private long refusalAt = -1;
        private long refusals;
        private final Set<io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder> refusedOrders = new HashSet<>();
        private boolean refusalOrdersTruncated;
        boolean rejectedRoute(FrontierV3OwnedRouteRejection value, long tick) {
            if (value.equals(routeRejection)) return false;
            if (routeRejection == null || !value.grant().equals(routeRejection.grant())) {
                refusals = 0; refusedOrders.clear(); refusalOrdersTruncated = false;
            }
            routeRejection = value;
            refusals++; refusalAt = tick;
            if (refusedOrders.size() < 32) refusedOrders.add(value.order());
            else if (!refusedOrders.contains(value.order())) refusalOrdersTruncated = true;
            var listener = bodyListeners.get(value.grant().controller());
            if (listener != null) listener.run();
            return true;
        }
        Map<String, Object> routeRefusalDiagnostic() {
            var value = routeRejection;
            if (value == null) return Map.of("observed", false);
            var facts = new java.util.TreeMap<String, Object>();
            facts.put("observed", true);
            facts.put("execution", value.grant().execution().toString());
            facts.put("order", value.order().toString());
            facts.put("goalRevision", value.order().goalRevision());
            facts.put("goalOrdinal", value.order().goalOrdinal());
            facts.put("targets", value.order().legalStations().stream().map(Object::toString).sorted().toList());
            facts.put("origin", value.origin().toString());
            facts.put("profile", value.profile().toString());
            facts.put("failure", value.failure().name());
            facts.put("geometryRevision", value.geometry().navigationGeometry().revision());
            facts.put("lastTick", refusalAt);
            facts.put("publications", refusals);
            facts.put("differentOrders", refusedOrders.size());
            facts.put("truncated", refusalOrdersTruncated);
            return Map.copyOf(facts);
        }
        boolean rejectedRoute(ResidentAuthorityState.Grant grant, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order,
                io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState geometry) {
            return movementFailure(grant, order, geometry, Optional.empty())
                    .filter(status -> status == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH).isPresent();
        }
        Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status> movementFailure(ResidentAuthorityState.Grant grant,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order,
                io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState geometry,
                Optional<java.util.function.Supplier<io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge>> knowledge) {
            return routeRefusal(grant, order, geometry, knowledge).map(ActivityRouteRefusal::failure);
        }
        Optional<ActivityRouteRefusal> routeRefusal(ResidentAuthorityState.Grant grant,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order, FrontierWorldState geometry,
                Optional<java.util.function.Supplier<KnownPedestrianRouteKnowledge>> knowledge) {
            if (routeRejection == null || bodyView == null || authorityView == null
                    || !routeRejection.matches(grant, order, bodyView.state().body().location().supportingSurface(), bodyView.state().body().location().navigationProfile(), geometry, knowledge))
                return Optional.empty();
            var refusal = new ActivityRouteRefusal(routeRejection.grant(), routeRejection.order(), routeRejection.origin(), routeRejection.failure());
            return refusal.current(authorityView.state(), bodyView.state(), order) ? Optional.of(refusal) : Optional.empty();
        }
        private final Map<CanonicalOwnerId, Runnable> bodyListeners = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<CanonicalOwnerId, Runnable> authorityListeners = new java.util.concurrent.ConcurrentHashMap<>();
        private final java.util.concurrent.CompletableFuture<Void> recovered = new java.util.concurrent.CompletableFuture<>();
        private ResidentHandle(OwnedActorDeclaration declaration, CanonicalOwnerId authorityId, CanonicalOwnerId bodyId,
                ActorRef<PersistentResidentAuthority.Command> authority, ActorRef<PersistentBodyOwner.Command> body) {
            this.declaration = declaration;
            this.authorityId = authorityId; this.bodyId = bodyId; this.authority = authority; this.body = body;
        }
        OwnedActorDeclaration declaration() { return declaration; }
        CanonicalOwnerId authorityId() { return authorityId; }
        CanonicalOwnerId bodyId() { return bodyId; }
        ActorRef<PersistentResidentAuthority.Command> authority() { return authority; }
        ActorRef<PersistentBodyOwner.Command> body() { return body; }
        Optional<PersistentResidentAuthority.Projection> authorityView() { return Optional.ofNullable(authorityView); }
        Optional<PersistentBodyOwner.Projection> bodyView() { return Optional.ofNullable(bodyView); }
        /** Rebuildable addressed readiness only; a callback grants no activity or physical authority. */
        void onBodyChange(CanonicalOwnerId controller, Runnable callback) {
            if (!controller.world().equals(bodyId.world()) || !controller.subject().equals(declaration.settlementId()))
                throw new IllegalArgumentException("body readiness listener belongs to another home");
            if (bodyListeners.size() >= ResidentAuthorityState.MAX_CONTROLLERS || bodyListeners.putIfAbsent(controller, Objects.requireNonNull(callback)) != null)
                throw new IllegalStateException("duplicate or excessive body readiness listener");
        }
        void onAuthorityChange(CanonicalOwnerId controller, Runnable callback) {
            if (!controller.world().equals(authorityId.world()) || !controller.subject().equals(declaration.settlementId()))
                throw new IllegalArgumentException("authority readiness listener belongs to another home");
            if (authorityListeners.size() >= ResidentAuthorityState.MAX_CONTROLLERS
                    || authorityListeners.putIfAbsent(controller, Objects.requireNonNull(callback)) != null)
                throw new IllegalStateException("duplicate or excessive authority readiness listener");
        }
        /** Native steering changed without another canonical body position publication.
         * Existing registered consumers recheck their own facts; this grants no authority. */
        private final Map<CanonicalOwnerId, Runnable> supportReaders = new java.util.concurrent.ConcurrentHashMap<>();
        void onSupportChange(CanonicalOwnerId consumer, Runnable callback) {
            if (!consumer.world().equals(bodyId.world())) throw new IllegalArgumentException("foreign support reader");
            // Readers are the sealed source-owner addresses, not this person's
            // activity controllers. Their count is bounded by that world registry.
            supportReaders.putIfAbsent(consumer, Objects.requireNonNull(callback));
        }
        private void supportChanged() {
            for (var entry : Map.copyOf(supportReaders).entrySet())
                if (supportReaders.remove(entry.getKey(), entry.getValue())) entry.getValue().run();
        }
        void nativeMovementChanged() { bodyListeners.values().forEach(Runnable::run); supportChanged(); }
        Optional<ActorActuationFacts> actuationFacts() {
            var physical = bodyView; var activity = authorityView;
            if (failed || physical == null || activity == null) return Optional.empty();
            var current = physical.state().body();
            return Optional.of(ActorActuationFacts.owned(current.owner(), current.location(),
                    Optional.ofNullable(current.recovery().current().get(ActorBodyId.recoveryBindingId(declaration.id()))), activity.state()));
        }
        boolean failed() { return failed; }
        java.util.concurrent.CompletableFuture<Void> recovered() { return recovered; }
        private void accept(PersistentResidentAuthority.Projection next) {
            if (!next.state().owner().equals(authorityId)) throw new IllegalArgumentException("foreign resident authority publication");
            var prior = authorityView;
            if (prior != null && prior.sequence() > next.sequence()) return;
            if (prior != null && prior.sequence() == next.sequence() && !prior.equals(next)) {
                failed = true; return;
            }
            authorityView = next;
            if (bodyView != null) recovered.complete(null);
            if (prior == null || prior.sequence() < next.sequence()) authorityListeners.values().forEach(Runnable::run);
        }
        private void accept(PersistentBodyOwner.Projection next) {
            if (!next.state().body().owner().equals(bodyId)) throw new IllegalArgumentException("foreign resident body publication");
            var prior = bodyView;
            if (prior != null && prior.sequence() > next.sequence()) return;
            if (prior != null && prior.sequence() == next.sequence() && !prior.equals(next)) {
                failed = true; return;
            }
            bodyView = next;
            if (authorityView != null) recovered.complete(null);
            if (prior == null || prior.sequence() < next.sequence()) { bodyListeners.values().forEach(Runnable::run); supportChanged(); }
        }
    }

    static Behavior<Command> create(UUID incarnation, FrontierBootstrap bootstrap, ResidentAuthorityRules rules, Runnable ready) {
        return Behaviors.setup(context -> new Directory(context, incarnation, bootstrap, rules, ready));
    }
    private static final class Directory extends AbstractBehavior<Command> {
        private final UUID incarnation;
        private final FrontierBootstrap bootstrap;
        private final ResidentAuthorityRules rules;
        private final Runnable ready;
        private final List<OwnedActorDeclaration> residents;
        private final Map<SubjectId, ResidentHandle> handles = new LinkedHashMap<>();
        private final ActorRef<PersistentResidentAuthority.Projection> authorities;
        private final ActorRef<PersistentBodyOwner.Projection> bodies;
        private final Map<CanonicalOwnerId, ActorRef<PersistentResidentAuthority.Projection>> listeners = new LinkedHashMap<>();
        private ActorRef<Map<SubjectId, ResidentHandle>> reply;
        private int next;
        private Directory(ActorContext<Command> context, UUID incarnation, FrontierBootstrap bootstrap, ResidentAuthorityRules rules, Runnable ready) {
            super(context); this.incarnation = incarnation; this.bootstrap = bootstrap; this.rules = rules; this.ready = ready;
            residents = OwnedActorDeclaration.of(bootstrap).values().stream().sorted(Comparator.comparing(OwnedActorDeclaration::id)).toList();
            // One adapter per message class: each publication carries its own exact owner.
            // Registering a closure for every person would replace Pekko's previous adapter.
            authorities = context.messageAdapter(PersistentResidentAuthority.Projection.class, AuthorityPublished::new);
            bodies = context.messageAdapter(PersistentBodyOwner.Projection.class, BodyPublished::new);
        }
        @Override public Receive<Command> createReceive() {
            return newReceiveBuilder().onMessage(Stop.class, ignored -> stopOwners()).onMessage(Open.class, message -> {
                if (reply != null) throw new IllegalStateException("resident owner directory opened twice");
                reply = message.reply(); getContext().getSelf().tell(new Continue()); return this;
            }).onMessage(Continue.class, ignored -> {
                int end = Math.min(residents.size(), next + 16);
                while (next < end) { spawn(residents.get(next)); next++; }
                if (next < residents.size()) getContext().getSelf().tell(new Continue());
                else reply.tell(Map.copyOf(handles));
                return this;
            }).onMessage(AuthorityPublished.class, message -> {
                var handle = require(message.value().state().owner()); handle.accept(message.value());
                if (!handle.failed) handle.authorityView().ifPresent(value -> value.state().permittedActivities().keySet().stream()
                        .map(listeners::get).filter(Objects::nonNull).distinct().forEach(listener -> listener.tell(value)));
                ready.run(); return this;
            }).onMessage(SubscribeController.class, message -> {
                if (!message.controller().world().equals(bootstrap.worldId()) || message.controller().kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY
                        && message.controller().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                        && message.controller().kind() != CanonicalOwnerId.Kind.CULTIVATION && message.controller().kind() != CanonicalOwnerId.Kind.FORESTRY && message.controller().kind() != CanonicalOwnerId.Kind.EXTRACTION
                                && message.controller().kind() != CanonicalOwnerId.Kind.CLINICAL && message.controller().kind() != CanonicalOwnerId.Kind.LOGISTICS && message.controller().kind() != CanonicalOwnerId.Kind.TRADE
                                    && message.controller().kind() != CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR && message.controller().kind() != CanonicalOwnerId.Kind.TRANSPORT)
                    throw new IllegalArgumentException("resident controller subscription has a foreign owner");
                var home = bootstrap.settlements().stream().filter(value -> value.id().equals(message.controller().subject())).findFirst().orElseThrow();
                var old = listeners.putIfAbsent(message.controller(), message.notifications());
                if (old != null && !old.equals(message.notifications())) throw new IllegalStateException("resident controller has competing publication consumers");
                getContext().getSelf().tell(new ReplayController(message.controller(), residents.stream().filter(actor -> actor.settlementId().equals(home.id()))
                        .map(OwnedActorDeclaration::id).toList(), 0)); return this;
            }).onMessage(ReplayController.class, message -> {
                int end = Math.min(message.actors().size(), message.offset() + 16); var listener = listeners.get(message.controller());
                for (int index = message.offset(); index < end; index++) {
                    var handle = handles.get(message.actors().get(index));
                    if (handle != null && !handle.failed) handle.authorityView().filter(value -> value.state().permittedActivities().containsKey(message.controller())).ifPresent(listener::tell);
                }
                if (end < message.actors().size()) getContext().getSelf().tell(new ReplayController(message.controller(), message.actors(), end)); return this;
            }).onMessage(BodyPublished.class, message -> {
                require(message.value().state().body().owner()).accept(message.value()); ready.run(); return this;
            }).onMessage(OwnerStopped.class, message -> {
                var handle = require(message.owner()); handle.failed = true;
                handle.recovered.completeExceptionally(new IllegalStateException("resident owner stopped during recovery"));
                ready.run(); return this;
            }).build();
        }
        private Behavior<Command> stopOwners() {
            var remaining = new HashSet<ActorRef<?>>();
            getContext().getChildren().forEach(remaining::add);
            if (remaining.isEmpty()) return Behaviors.stopped();
            for (var child : remaining) {
                getContext().unwatch(child);
                getContext().watchWith(child, new ChildStopped(child));
                child.<OwnerStop>unsafeUpcast().tell(OwnerStop.INSTANCE);
            }
            // Stop forwarding/replaying publications. Durable peer obligations
            // recover from their owners, not an attempted global mailbox drain.
            return Behaviors.receive(Command.class).onMessage(ChildStopped.class, stopped -> {
                remaining.remove(stopped.child());
                return remaining.isEmpty() ? Behaviors.stopped() : Behaviors.same();
            }).onAnyMessage(ignored -> Behaviors.same()).build();
        }
        private ResidentHandle require(CanonicalOwnerId owner) {
            var handle = handles.get(owner.subject());
            if (handle == null || !owner.equals(handle.authorityId()) && !owner.equals(handle.bodyId()))
                throw new IllegalArgumentException("unbound resident owner publication");
            return handle;
        }
        private void spawn(OwnedActorDeclaration resident) {
            var authorityId = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, resident.id());
            var bodyId = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, resident.id());
            var behaviourOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR, resident.settlementId());
            var activityOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, resident.settlementId());
            var securityOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, resident.settlementId());
            var cultivationOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.CULTIVATION, resident.settlementId());
            var extractionOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.EXTRACTION, resident.settlementId());
            var tradeOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.TRADE, resident.settlementId());
            var logisticsOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.LOGISTICS, resident.settlementId());
            var clinicalOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.CLINICAL, resident.settlementId());
            var forestryOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.FORESTRY, resident.settlementId());
            var transportOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.TRANSPORT, resident.settlementId());
            var permissions = resident.profile().isEmpty()
                    ? Map.of(transportOwner, Set.of(ActorActivityKind.GROUP_MEMBER))
                    : Map.of(activityOwner, Set.of(ActorActivityKind.PRESENCE, ActorActivityKind.MEAL, ActorActivityKind.PRODUCTION),
                    securityOwner, Set.of(ActorActivityKind.GUARD), cultivationOwner, Set.of(ActorActivityKind.FIELD_HARVEST), forestryOwner, Set.of(ActorActivityKind.FORESTRY), extractionOwner,
                            Set.of(ActorActivityKind.EXTRACTION), clinicalOwner, Set.of(ActorActivityKind.CLINICAL_CARE), logisticsOwner, Set.of(ActorActivityKind.COURIER), tradeOwner,
                                Set.of(ActorActivityKind.TRADE_TRANSPORT), behaviourOwner, Set.of(ActorActivityKind.LEISURE, ActorActivityKind.SAFETY), transportOwner, Set.of(ActorActivityKind.GROUP_MEMBER));
            var initialAuthority = ResidentAuthorityState.vacant(authorityId, permissions);
            if (resident.profile().isPresent()) initialAuthority = initialAuthority.withInitialProfile(resident.profile().orElseThrow());
            var name = ActorBodyId.entityId(bootstrap.worldId(), resident.id()).toString();
            var authority = getContext().spawn(PersistentResidentAuthority.create(incarnation, initialAuthority, rules, authorities), "authority-" + name);
            var initialBody = new ActorBodyOwnerState(new ActorBodyState(bodyId,
                    resident.initialLocation(),
                    FencedRecoveryState.empty()), Optional.empty());
            var body = getContext().spawn(PersistentBodyOwner.create(incarnation, initialBody, bootstrap.bounds(), authority, bodies), "body-" + name);
            handles.put(resident.id(), new ResidentHandle(resident, authorityId, bodyId, authority, body));
            getContext().watchWith(authority, new OwnerStopped(authorityId)); getContext().watchWith(body, new OwnerStopped(bodyId));
        }
    }
}
