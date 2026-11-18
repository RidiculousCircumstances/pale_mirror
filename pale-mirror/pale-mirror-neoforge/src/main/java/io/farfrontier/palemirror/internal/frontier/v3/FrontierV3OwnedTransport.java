package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Native continuation port of transport's independent owner. It observes all
 * exact participants and delegates movement and inventory to the common ports. */
final class FrontierV3OwnedTransport {
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    FrontierV3OwnedTransport(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.actors = actors; this.system = system; this.ready = ready;
        homes = bindings.transports().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).map(Home::new).toList();
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index, FrontierV3PhysicalTransitionBudget budget) { homes.get(index).advance(level, environment, budget); }
    private final class Home {
        final FrontierV3SecurityOwners.TransportHandle owner;
        final Map<CanonicalOwnerId, FrontierV3OwnedCargo> cargo = new HashMap<>();
        final Map<CanonicalOwnerId, ResourceStockColdChange.Transfer> pins = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final FrontierV3OwnedTransportPlanning planning = new FrontierV3OwnedTransportPlanning(ready);
        CompletableFuture<PersistentTransport.Receipt> reply;
        TransportOwnerState traced;
        int navigationCursor;
        List<SurfaceAnchor> indexing = List.of();
        CompletableFuture<io.farfrontier.palemirror.frontier.v3.model.navigation.RouteSpatialIndex> routeIndex;
        Home(FrontierV3SecurityOwners.TransportHandle owner) { this.owner = owner; }
        FrontierV3OwnedCargo cargo(CanonicalOwnerId resource) {
            var stock = bindings.resources().get(resource.subject());
            return cargo.computeIfAbsent(resource, ignored -> new FrontierV3OwnedCargo(owner.owner,
                    () -> owner.state().flatMap(TransportOwnerState::job).map(value -> value.admissions().keySet()).orElse(Set.of()),
                    this::admitted, stock, bindings, actors, system, ready));
        }
        boolean admitted(ResourceStockChange.Prepared request) {
            var job = owner.state().flatMap(TransportOwnerState::job).orElse(null); var input = owner.input;
            if (job == null || input == null || !(request instanceof ResourceStockChange.Transfer transfer)
                    || !job.admissions().containsKey(request.actuation().body().actorId()) || !job.grant(request.actuation().body().actorId()).execution().equals(request.actuation().execution())) return false;
            return FrontierV3TransportBody.inventory(job, input).filter(value -> value.equals(transfer.order())).isPresent()
                    && Optional.ofNullable(input.members().get(request.actuation().body().actorId())).filter(member -> member.arrived(((ActorContainerItemOrder) transfer.order()).station())).isPresent();
        }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
            if (owner.failed()) throw new IllegalStateException("transport owner stopped");
            var state = owner.state().orElse(null); if (state == null) return;
            cargo.values().forEach(value -> value.advance(level));
            var publication = owner.view().orElseThrow();
            pins.entrySet().removeIf(entry -> {
                var stock = bindings.resources().get(entry.getKey().subject()); var request = entry.getValue();
                boolean done = stock.state().orElseThrow().accepted(request) || publication.refused().equals(Optional.of(request)) || reply == null && state.resource().filter(request::equals).isEmpty();
                if (done) stock.completeCold(request); return done;
            });
            if (reply != null && reply.isDone()) { var receipt = reply.join(); reply = null; owner.published(new PersistentTransport.Projection(receipt.state().revision(), receipt.state(), publication.refused())); return; }
            var job = state.job().orElse(null); if (job == null) { owner.input = null; planning.clear(); return; }
            var stocks = new HashMap<CanonicalOwnerId, ResourceStockState>();
            var needed = new HashSet<CanonicalOwnerId>(); needed.add(new CanonicalOwnerId(owner.owner.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, owner.owner.subject()));
            job.cargo().forEach(permit -> { needed.add(permit.source()); needed.add(permit.destination()); });
            for (var address : needed) {
                var stock = bindings.resources().get(address.subject()); if (stock == null || stock.failed()) throw new IllegalStateException("transport's declared stock stopped");
                if (stock.state().isEmpty()) return; stocks.put(address, stock.state().orElseThrow()); cargo(address).advance(level);
            }
            var members = new LinkedHashMap<SubjectId, TransportReview.Member>(); var actuations = new HashMap<SubjectId, ActorActuationId>();
            for (var actor : job.admissions().keySet().stream().sorted().toList()) {
                var handle = actors.get(actor); if (handle == null || handle.failed()) throw new IllegalStateException("transport's declared body owner stopped");
                if (handle.authorityView().isEmpty() || handle.bodyView().isEmpty() || handle.actuationFacts().isEmpty()) return;
                var body = handle.bodyView().orElseThrow().state(); var authority = handle.authorityView().orElseThrow().state(); var facts = handle.actuationFacts().orElseThrow();
                var entity = level.getEntity(ActorBodyId.entityId(owner.owner.world(), actor));
                if (entity instanceof Mob nativeBody && facts.body().isPresent() && facts.executionAdmitted()) {
                    var actuation = new ActorActuationId(new ActorBodyId(actor, facts.body().orElseThrow().authorityEpoch()), facts.execution().orElseThrow());
                    if (FrontierV3ActorActuation.current(facts, actuation, nativeBody)) actuations.put(actor, actuation);
                }
                var cold = !actuations.containsKey(actor) && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(value -> new ResourceStockColdChange.Actor(body, value))
                        : Optional.<ResourceStockColdChange.Actor>empty();
                members.put(actor, new TransportReview.Member(authority, body, Optional.empty(), cold));
            }
            var base = new TransportReview.Input(members, stocks, Optional.empty(), TransportReview.Inventory.waiting(), publication.refused(), level.getGameTime());
            var inventoryOrder = FrontierV3TransportBody.inventory(job, base);
            for (var actor : new ArrayList<>(members.keySet())) {
                var member = members.get(actor); var hot = actuations.get(actor); if (hot == null) continue;
                var target = job.travelling() ? job.target(actor) : inventoryOrder.filter(value -> value.actorId().equals(actor)).map(ActorContainerItemOrder::station);
                var entity = level.getEntity(ActorBodyId.entityId(owner.owner.world(), actor));
                if (target.isPresent() && entity instanceof Mob nativeBody && FrontierV3SemanticMovement.arrived(level, nativeBody, target.orElseThrow()))
                    members.put(actor, new TransportReview.Member(member.authority(), member.body(), Optional.of(new ActorStationArrival(new ActorHotObservation(hot, member.body().sequence()), target.orElseThrow())), member.cold()));
            }
            base = new TransportReview.Input(members, stocks, Optional.empty(), TransportReview.Inventory.waiting(), publication.refused(), level.getGameTime());
            owner.input = base; owner.nativeTick = level.getGameTime();
            var route = job.group().journey().map(UnitGroup.Journey::route).orElseGet(List::of);
            if (!route.equals(indexing)) {
                if (routeIndex != null) routeIndex.cancel(false); routeIndex = null; indexing = route; owner.routeGeometry = null; owner.route = List.of(); owner.spacing.clear();
            }
            if (routeIndex != null && routeIndex.isDone()) { owner.routeGeometry = routeIndex.join(); owner.route = indexing; routeIndex = null; }
            if (!route.isEmpty() && owner.routeGeometry == null && routeIndex == null) {
                environment.<io.farfrontier.palemirror.frontier.v3.model.navigation.RouteSpatialIndex>prepareOwnerSlices(
                        new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner.subject()),
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.ORDINARY,
                        () -> Optional.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.RouteSpatialIndex(route)))
                        .ifPresent(value -> { routeIndex = value; value.whenComplete((ignored, failure) -> ready.run()); });
            }
            var ordered = job.admissions().keySet().stream().sorted().toList();
            // Retain a member cursor if one native portion consumes the shared
            // main-thread allowance; the next visit continues with that member.
            while (navigationCursor < ordered.size() && budget.tryStart()) {
                var actor = ordered.get(navigationCursor++); navigation.computeIfAbsent(actor, ignored -> new FrontierV3OwnedActivityNavigation(actors.get(actor), owner.owner,
                        new FrontierV3ResidentBodyActivities(() -> bindings), ready)).advance(level, environment);
            }
            if (navigationCursor < ordered.size()) return; navigationCursor = 0;
            if (reply != null) return;
            var journey = Optional.<UnitGroup.Journey>empty();
            boolean settled = job.group().journey().map(value -> value.stations().entrySet().stream().allMatch(entry -> !members.get(entry.getKey()).authority().alive()
                    || members.get(entry.getKey()).arrived(entry.getValue()))).orElse(true);
            if (job.travelling() && settled && members.values().stream().anyMatch(value -> value.authority().alive())
                    && job.group().journey().filter(value -> value.route().getLast().equals(value.destination())).isEmpty()) journey = planning.advance(environment, job, members);
            else planning.clear();
            var inventory = TransportReview.Inventory.waiting();
            if (state.resource().orElse(null) instanceof ResourceStockChange.Borrow access && stocks.get(access.target()).accepted(access) && inventoryOrder.isPresent()) {
                var stock = bindings.resources().get(access.target().subject()); var order = inventoryOrder.orElseThrow(); var member = members.get(order.actorId());
                var hot = Optional.ofNullable(actuations.get(order.actorId())); var step = Optional.<ActorItemTransferStep>empty(); var cold = Optional.<ResourceStockColdChange.Transfer>empty(); boolean unavailable = false;
                if (hot.isPresent() && member.arrived(order.station())) { step = cargo(stock.owner).step(level, order, hot.orElseThrow(), member.body().sequence()); unavailable = step.isEmpty(); }
                else if (member.cold().isPresent() && member.arrived(order.station())) {
                    var pinned = pins.get(stock.owner);
                    if (pinned != null) cold = Optional.of(pinned);
                    else {
                        var source = stock.state().orElseThrow().sources().containers().get(order.containerEndpoint().containerId());
                        if (source != null && source.permitsCold()) {
                            var capacity = order.direction() == ActorContainerItemOrder.Direction.PLACE ? FrontierV3ColdStorageCapacity.capture(bindings, stock, source, order.portion().itemKind()) : Optional.<ColdContainerCapacity>empty();
                            if (order.direction() == ActorContainerItemOrder.Direction.TAKE || capacity.isPresent()) {
                                var change = new ResourceStockColdChange.Transfer(stock.owner, new OwnerOperationId(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                                        stocks.get(stock.owner).operationSequences().getOrDefault(new ResourceStockState.Requester(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                                        access, member.cold().orElseThrow(), order, source, capacity);
                                stock.prepareCold(change); pins.put(stock.owner, change); cold = Optional.of(change);
                            } else unavailable = true;
                        }
                    }
                }
                inventory = new TransportReview.Inventory(hot, step, cold, unavailable);
            }
            var input = new TransportReview.Input(members, stocks, journey, inventory, publication.refused(), level.getGameTime()); owner.input = input;
            trace(level, state);
            reply = AskPattern.<PersistentTransport.Command, PersistentTransport.Receipt>ask(owner.actor,
                    answer -> new PersistentTransport.Review(state.revision(), input, answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            reply.whenComplete((ignored, failure) -> ready.run());
        }
        void trace(ServerLevel level, TransportOwnerState state) {
            if (traced == state) return; var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (ActivityTrace.enabled(scope)) state.job().ifPresent(job -> ActivityTrace.record(scope, job.grant(job.group().members().getFirst().actorId()).execution(), "group-transport", ActivityTrace.Kind.STATE,
                    job.phase().name(), "", job.id().value(), level.getGameTime(), state.revision(), "OWNER_CURSOR", Map.of("request", job.requestId().value(), "members", job.admissions().size(),
                        "parcels", job.cargo().size(), "item", job.item(), "itinerary", job.itinerary().name(), "group", job.group().phase().name(), "inventoryPending", state.resource().isPresent())));
            traced = state;
        }
    }
}
