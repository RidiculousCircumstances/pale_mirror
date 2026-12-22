package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionProvisioning;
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
        final Runnable ready;
        final FrontierV3SecurityOwners.TransportHandle owner;
        final Map<CanonicalOwnerId, FrontierV3OwnedCargo> cargo = new HashMap<>();
        final Map<CanonicalOwnerId, ResourceStockColdChange> pins = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final FrontierV3OwnedTransportPlanning planning;
        CompletableFuture<PersistentTransport.Receipt> reply;
        TransportOwnerState traced;
        final FrontierV3OwnedSupplyPlanning supplies;
        final FrontierV3OwnedTransportSupplies replenishment;
        final FrontierV3TransportPurchases purchases;
        final Map<SurfaceAnchor, Long> unavailableSupplies = new HashMap<>();
        final Map<SubjectId, ShipmentEndpoint> rejectedReceivers = new HashMap<>();
        SubjectId recoveryJob;
        int navigationCursor;
        List<SurfaceAnchor> indexing = List.of();
        CompletableFuture<io.farfrontier.palemirror.frontier.v3.model.navigation.RouteSpatialIndex> routeIndex;
        Home(FrontierV3SecurityOwners.TransportHandle owner) {
            this.owner = owner; ready = bindings.economicContinuation(owner.owner, FrontierV3OwnedTransport.this.ready);
            planning = new FrontierV3OwnedTransportPlanning(ready); supplies = new FrontierV3OwnedSupplyPlanning(ready);
            replenishment = new FrontierV3OwnedTransportSupplies(ready); purchases = new FrontierV3TransportPurchases(bindings, actors, system, ready);
        }
        FrontierV3OwnedCargo cargo(CanonicalOwnerId resource) {
            var stock = bindings.resources().get(resource.subject());
            return cargo.computeIfAbsent(resource, ignored -> new FrontierV3OwnedCargo(owner.owner,
                    () -> owner.state().flatMap(TransportOwnerState::job).map(value -> value.admissions().keySet()).orElse(Set.of()),
                    this::admitted, stock, bindings, actors, system, ready, actor -> ready.run()));
        }
        boolean admitted(ResourceStockChange.Prepared request) {
            var job = owner.state().flatMap(TransportOwnerState::job).orElse(null); var input = owner.input;
            if (job == null || input == null || !(request instanceof ResourceStockChange.Transfer transfer)
                    || !job.admissions().containsKey(request.actorId()) || !job.grant(request.actorId()).execution().equals(request.access().activity().execution())) return false;
            return FrontierV3TransportBody.inventory(job, input).filter(value -> value.equals(transfer.order())).isPresent()
                    && Optional.ofNullable(input.members().get(request.actorId())).filter(member -> member.arrived(((ActorContainerItemOrder) transfer.order()).station())).isPresent();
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
            if (reply != null && reply.isDone()) {
                var receipt = reply.join(); reply = null; owner.published(new PersistentTransport.Projection(receipt.state().revision(), receipt.state(), publication.refused()));
                if (receipt.accepted()) ready.run(); return;
            }
            var job = state.job().orElse(null); if (job == null) { owner.input = null; planning.newMission(); supplies.clear(); replenishment.clear(); return; }
            if (!job.id().equals(recoveryJob)) { recoveryJob = job.id(); planning.newMission(); unavailableSupplies.clear(); rejectedReceivers.clear(); supplies.clear(); replenishment.clear(); }
            var stocks = new HashMap<CanonicalOwnerId, ResourceStockState>();
            var needed = new HashSet<CanonicalOwnerId>(); needed.add(new CanonicalOwnerId(owner.owner.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, owner.owner.subject()));
            job.allCargo().forEach(permit -> { needed.add(permit.source()); needed.add(permit.destination()); });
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
                var target = job.travelling() && job.rest().isEmpty() && !job.purchasing() ? job.target(actor) : inventoryOrder.filter(value -> value.actorId().equals(actor)).map(ActorContainerItemOrder::station);
                var entity = level.getEntity(ActorBodyId.entityId(owner.owner.world(), actor));
                if (target.isPresent() && entity instanceof Mob nativeBody && FrontierV3SemanticMovement.arrived(level, nativeBody, target.orElseThrow()))
                    members.put(actor, new TransportReview.Member(member.authority(), member.body(), Optional.of(new ActorStationArrival(new ActorHotObservation(hot, member.body().sequence()), target.orElseThrow())), member.cold()));
            }
            base = new TransportReview.Input(members, stocks, Optional.empty(), TransportReview.Inventory.waiting(), publication.refused(), level.getGameTime());
            owner.input = base; owner.nativeTick = level.getGameTime();
            var route = job.group().journey().filter(value -> value.corridor().isEmpty()).map(UnitGroup.Journey::route).orElseGet(List::of);
            if (!route.equals(indexing)) {
                if (routeIndex != null) routeIndex.cancel(false); routeIndex = null; indexing = route; owner.routeGeometry = null; owner.route = List.of(); owner.spacing.clear();
            }
            if (routeIndex != null && routeIndex.isDone()) {
                owner.routeGeometry = routeIndex.join(); owner.route = indexing; routeIndex = null;
                job.admissions().keySet().forEach(bindings::nativeBodyReady);
            }
            if (!route.isEmpty() && owner.routeGeometry == null && routeIndex == null) {
                environment.<io.farfrontier.palemirror.frontier.v3.model.navigation.RouteSpatialIndex>prepareAssignedSlices(
                        new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner.subject()),
                        new io.farfrontier.palemirror.frontier.v3.api.CommandId("transport:index/" + job.id().value().replace(':', '/')),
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
            if (job.travelling() && job.rest().isEmpty() && !job.purchasing() && settled && members.values().stream().anyMatch(value -> value.authority().alive())
                    && job.group().journey().filter(UnitGroup.Journey::terminal).isEmpty()
                    && (job.group().journey().isPresent() || members.values().stream().filter(value -> value.authority().alive()).noneMatch(value -> value.body().travel().isPresent())))
                journey = planning.advance(environment, job, members, level.getGameTime());
            else planning.clear();
            owner.routePreparation = planning.diagnostic();
            var inventory = TransportReview.Inventory.waiting();
            if (state.resource().orElse(null) instanceof ResourceStockChange.Borrow access && stocks.get(access.target()).accepted(access) && inventoryOrder.isPresent()) {
                var stock = bindings.resources().get(access.target().subject()); var order = inventoryOrder.orElseThrow(); var member = members.get(order.actorId());
                var hot = Optional.ofNullable(actuations.get(order.actorId())); var step = Optional.<ActorItemTransferStep>empty(); var cold = Optional.<ResourceStockColdChange>empty(); boolean unavailable = false;
                var mobile = Optional.<ResourceStockMobileAccess>empty();
                if (job.rest().isPresent()) {
                    var rest = job.rest().orElseThrow(); var donor = members.get(rest.donor()); var donorHot = actuations.get(rest.donor());
                    boolean bothKnown = (hot.isPresent() || member.cold().isPresent()) && (donorHot != null || donor.cold().isPresent());
                    if (bothKnown && !mobileReady(job, members, actuations)) unavailable = true;
                    boolean admitted = member.authority().permitsActuation(job.grant(rest.recipient()).execution())
                            && donor.authority().permitsActuation(job.grant(rest.donor()).execution())
                            && MobileContainerAccess.reachable(order.station().standingBody(), donor.body().body().location().body());
                    if (!admitted) unavailable = true;
                    else if (hot.isPresent() && donorHot != null && member.arrived(order.station()) && donor.body().travel().isEmpty()) {
                        var source = new ResourceStockLayout.Attached(new ResourceStockLayout.Actor(donorHot.body(), donor.body()),
                                new ResourceCustody.Container(job.asset().orElseThrow().containerId()), job.asset().orElseThrow().stackSlots());
                        mobile = Optional.of(new ResourceStockMobileAccess(source, job.grant(rest.donor())));
                        var layout = stock.read().orElseThrow().bindings().getOrDefault(rest.sourceAccount(), List.of());
                        // A newly admitted body can precede its stock observation.
                        // Keep the same Borrow and await that publication instead of
                        // turning a known pending layout into repeated failed takes.
                        if (!layout.isEmpty() && layout.stream().allMatch(binding -> binding.authorityEpoch() == donorHot.body().physicalEpoch())) {
                            step = cargo(stock.owner).mobileStep(order, hot.orElseThrow(), member.body().sequence(), mobile.orElseThrow()); unavailable = step.isEmpty();
                        }
                    } else if (member.cold().isPresent() && donor.cold().isPresent() && member.arrived(order.station())) {
                        var pinned = pins.get(stock.owner);
                        if (pinned != null) cold = Optional.of(pinned);
                        else {
                            var change = new ResourceStockColdChange.MobileTransfer(stock.owner, new OwnerOperationId(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                                    stocks.get(stock.owner).operationSequences().getOrDefault(new ResourceStockState.Requester(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                                    access, member.cold().orElseThrow(), donor.cold().orElseThrow(), job.asset().orElseThrow().release(job.id()), job.grant(rest.donor()), order);
                            stock.prepareCold(change); pins.put(stock.owner, change); cold = Optional.of(change);
                        }
                    }
                } else if (hot.isPresent() && member.arrived(order.station())) { step = cargo(stock.owner).step(level, order, hot.orElseThrow(), member.body().sequence()); unavailable = step.isEmpty(); }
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
                        } else if (source == null) unavailable = true;
                    }
                }
                if (unavailable) {
                    if (job.phase() == TransportJob.Phase.PROVISIONING) unavailableSupplies.put(order.station(), level.getGameTime() + Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval()));
                    if (job.phase() == TransportJob.Phase.PLACE) {
                        var permit = job.cargo().get(job.item()); rejectedReceivers.put(permit.delivery(), permit.receiving());
                        cargo(stock.owner).rejected(order, level.getGameTime(), bootstrap.ruleset());
                    }
                }
                inventory = new TransportReview.Inventory(hot, step, cold, unavailable, mobile);
            }
            // A refused contact can precede Borrow admission. Report the exact
            // current proposal's refusal without treating route preparation as failure.
            // Retained resource effects still drain first in TransportReview.
            if (job.purchasing() && job.purchase().orElseThrow().phase() == TransportPurchase.Phase.TAKE) {
                var order = job.purchase().orElseThrow().take();
                if (!members.get(order.actorId()).arrived(order.station())
                        && rejectedContact(job, order.actorId(), order.movementOrder(), environment.geometry()))
                    inventory = new TransportReview.Inventory(inventory.actuation(), inventory.transfer(), inventory.cold(), true, inventory.mobile());
            }
            var provision = Optional.<ActorContainerItemOrder>empty(); var receiving = Optional.<ShipmentEndpoint>empty();
            if (state.resource().isEmpty()) {
                provision = replacementSupply(level, environment, job, base);
                if ((job.phase() == TransportJob.Phase.PLACE || job.phase() == TransportJob.Phase.TO_DESTINATION) && job.item() < job.cargo().size()) {
                    var permit = job.cargo().get(job.item()); var destination = bindings.resources().get(permit.destination().subject());
                    var source = stocks.get(permit.destination()).sources().containers().get(permit.receiving().containerId());
                    var rejected = rejectedReceivers.get(permit.delivery());
                    var currentOrder = TransportReview.order(job, base);
                    boolean unreachable = rejectedContact(job, permit.actor(), currentOrder.movementOrder(), environment.geometry());
                    if (job.phase() == TransportJob.Phase.TO_DESTINATION) {
                        unreachable |= planning.unavailable(job, members, environment.geometry());
                    }
                    if (unreachable) {
                        rejected = permit.receiving(); rejectedReceivers.put(permit.delivery(), rejected);
                        cargo(destination.owner).rejectedContact(currentOrder, environment.geometry());
                    }
                    if (rejected != null && !rejected.equals(permit.receiving())) { rejectedReceivers.remove(permit.delivery()); rejected = null; }
                    if (rejected != null || source == null) {
                        var actor = actors.get(permit.actor());
                        if (actor.authorityView().orElseThrow().state().permitsActuation(job.grant(permit.actor()).execution())) {
                            var replacement = cargo(destination.owner).destination(level, environment,
                                    new FrontierV3OwnedCargo.Job(job.admissions().get(permit.actor()), permit.cargoAccount(), List.of(job.home(), job.source(), job.destination())).withGeographicTravel(),
                                        !actuations.containsKey(permit.actor())).order();
                            receiving = replacement.map(order -> destination.sources.get(order.containerEndpoint().containerId()).container().storage().orElseThrow().endpoint().withStation(order.station()));
                            if (receiving.equals(Optional.of(permit.receiving()))) rejectedReceivers.remove(permit.delivery());
                        }
                    }
                }
            }
            var rest = Optional.<TransportRest>empty(); boolean noContact = false;
            if (state.resource().isEmpty()) {
                if (job.rest().isPresent() && job.rest().orElseThrow().contact().isEmpty()) {
                    var result = replenishment.advance(environment, job, job.rest().orElseThrow(), stocks.get(new CanonicalOwnerId(owner.owner.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, owner.owner.subject())),
                            members, level.getGameTime(), point -> FrontierV3SceneDemand.observe(level, new BlockPosition(point.standingBody().x(), point.standingBody().y(), point.standingBody().z())).active()
                                == FrontierV3SceneDemand.observe(level, members.get(job.rest().orElseThrow().donor()).body().body().location()).active());
                    rest = result.rest(); noContact = result.unavailable();
                } else {
                    replenishment.clear();
                    if (job.rest().flatMap(TransportRest::contact).isPresent()) {
                        var demand = job.rest().orElseThrow(); var contact = demand.contact().orElseThrow();
                        boolean modeChanged = FrontierV3SceneDemand.observe(level, new BlockPosition(contact.station().standingBody().x(), contact.station().standingBody().y(), contact.station().standingBody().z())).active()
                                != FrontierV3SceneDemand.observe(level, members.get(demand.donor()).body().body().location()).active();
                        if (modeChanged || rejectedContact(job, demand.recipient(), contact.movementOrder(), environment.geometry()))
                            rest = Optional.of(new TransportRest(demand.recipient(), demand.donor(), demand.sourceAccount(), demand.personalAccount(), demand.food(), demand.lots(), Optional.empty()));
                    }
                    var household = bindings.activities().get(owner.owner.subject());
                    if (!job.purchasing() && job.rest().isEmpty() && job.travelling() && job.phase() != TransportJob.Phase.ASSEMBLING && household != null && household.state().isPresent())
                        rest = replenishment.demand(job, stocks.get(new CanonicalOwnerId(owner.owner.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, owner.owner.subject())),
                                household.state().orElseThrow(), members, bootstrap.ruleset(), level.getGameTime());
                }
            }
            var input = new TransportReview.Input(members, stocks, journey, inventory, publication.refused(), level.getGameTime(), provision, receiving, rest, noContact, mobileReady(job, members, actuations));
            if (job.purchasing() || job.phase() == TransportJob.Phase.REPLENISHING) {
                var commercial = purchases.advance(environment, state, input, level.getGameTime()); if (commercial.isEmpty()) return;
                input = new TransportReview.Input(members, stocks, journey, inventory, publication.refused(), level.getGameTime(), provision, receiving, rest, noContact,
                        mobileReady(job, members, actuations), commercial);
            }
            boolean rejectedJourney = false;
            if (job.travelling() && job.group().journey().isPresent()) {
                for (var entry : members.entrySet()) {
                    if (!entry.getValue().authority().alive()) continue;
                    var actor = entry.getKey();
                    var station = job.target(actor).orElse(null);
                    if (station == null || entry.getValue().arrived(station)) continue;
                    var order = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(job.id(), actor,
                            job.group().goalOrdinal(), job.group().revision(), List.of(station), TraversalCapability.PEDESTRIAN,
                            io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
                    if (!rejectedContact(job, actor, order, environment.geometry())) continue;
                    planning.reject(actor, entry.getValue().body().body().location().supportingSurface(), station, environment.geometry(), level.getGameTime());
                    rejectedJourney = true;
                }
            }
            if (job.travelling() && (rejectedJourney || job.group().journey().isEmpty() && planning.unavailable(job, members, environment.geometry())))
                input = input.withUnavailableJourney();
            if (job.phase() == TransportJob.Phase.ASSEMBLING) {
                var household = bindings.activities().get(owner.owner.subject()).state();
                if (household.isPresent()) {
                    var required = new HashMap<SubjectId, Integer>(); var life = bootstrap.ruleset().residentLife();
                    for (var actor : job.provisions().members().keySet()) if (members.get(actor).authority().alive()) {
                        var nutrition = household.orElseThrow().people().get(actor).nutrition();
                        var profile = members.get(actor).authority().profile().orElseThrow();
                        int metabolism = profile.characteristics().effectiveMetabolismPermille(level.getGameTime());
                        int satiety = nutrition.accrueThrough(Math.max(level.getGameTime(), nutrition.lastEvaluatedTick()), life, metabolism).satietyUnits();
                        required.put(actor, ExpeditionProvisioning.requiredFoodItems(job.provisions().durationTicks(), satiety, metabolism, life.foods().require(job.provisions().foodKind()), life));
                    }
                    input = input.withDeparture(new TransportReview.Departure(job.id(), required));
                }
            }
            owner.input = input;
            trace(level, state);
            var submitted = input;
            reply = AskPattern.<PersistentTransport.Command, PersistentTransport.Receipt>ask(owner.actor,
                    answer -> new PersistentTransport.Review(state.revision(), submitted, answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            reply.whenComplete((ignored, failure) -> ready.run());
        }
        boolean mobileReady(TransportJob job, Map<SubjectId, TransportReview.Member> members, Map<SubjectId, ActorActuationId> hot) {
            if (job.rest().isEmpty()) return true;
            var rest = job.rest().orElseThrow();
            return hot.containsKey(rest.recipient()) && hot.containsKey(rest.donor())
                    || members.get(rest.recipient()).cold().isPresent() && members.get(rest.donor()).cold().isPresent();
        }
        private boolean rejectedContact(TransportJob job, SubjectId actor,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order, FrontierWorldState geometry) {
            var navigator = navigation.get(actor);
            return navigator != null && navigator.goalRejected(order, geometry)
                    || actors.get(actor).rejectedRoute(job.grant(actor), order, geometry)
                    || actors.get(actor).movementFailure(job.grant(actor), order, geometry, Optional.empty())
                        .filter(status -> status == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.FORECAST_EXHAUSTED).isPresent();
        }

        Optional<ActorContainerItemOrder> replacementSupply(ServerLevel level, FrontierV3ResidentEnvironment environment, TransportJob job, TransportReview.Input input) {
            if (job.phase() != TransportJob.Phase.PROVISIONING || job.item() >= job.supplyOrders().size()) { supplies.clear(); return Optional.empty(); }
            unavailableSupplies.entrySet().removeIf(entry -> entry.getValue() <= level.getGameTime());
            var order = job.supplyOrders().get(job.item()); var stock = bindings.resources().get(owner.owner.subject());
            int remaining = TransportReview.provisionRemaining(job, stock.state().orElseThrow());
            if (remaining == 0) return Optional.empty();
            boolean contactRejected = rejectedContact(job, order.actorId(), order.movementOrder(), environment.geometry());
            if (contactRejected) unavailableSupplies.put(order.station(), level.getGameTime() + Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval()));
            if (TransportReview.currentProvision(job, stock.state().orElseThrow(), order) && !unavailableSupplies.containsKey(order.station())) { supplies.clear(); return Optional.empty(); }
            var member = input.members().get(order.actorId()); var person = actors.get(order.actorId());
            if (!member.authority().permitsActuation(job.grant(order.actorId()).execution()) || member.body().travel().isPresent()) return Optional.empty();
            var facts = person.actuationFacts().orElseThrow(); var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
            var attached = order.actorSlot() instanceof ActorItemSlot.AttachedStorage value ? Optional.of(value) : Optional.<ActorItemSlot.AttachedStorage>empty();
            var read = stock.read().orElseThrow();
            var availableSources = OwnedStockAvailability.withdrawable(bootstrap, owner.owner.subject(), read.state().resources(),
                    stock.sources.values().stream().map(ResourceStockGenesis.Source::container).toList(), portion.itemKind(), true);
            var result = supplies.advanceAssigned(environment, new FrontierV3OwnedSupplyPlanning.Input(environment.geometry(), owner.owner.subject(), job.grant(order.actorId()).execution(),
                    job.transition(), 1, portion.destinationAccountId(), portion.itemKind(), facts, read, stock.sources, geometry -> {
                        var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, owner.owner.subject(), facts.location().supportingSurface()));
                        for (var source : availableSources)
                            passages.addAll(ShipmentEndpointComposition.passages(geometry, source.endpoint()));
                        return member.authority().profile().map(profile -> PedestrianLocalDeparture.forOwnedResident(geometry, profile, facts, passages))
                                .orElseGet(() -> PedestrianLocalDeparture.departure(geometry, facts.location().supportingSurface(), passages).forOwnedActor(facts));
                    }, remaining, attached.isPresent() ? remaining : 1, unavailableSupplies.keySet(), List.of(), attached,
                        Map.of(), true, attached.isEmpty()), level.getGameTime());
            return result.selected().map(FrontierV3OwnedSupplyPlanning.Selection::order);
        }
        void trace(ServerLevel level, TransportOwnerState state) {
            if (traced == state) return;
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (ActivityTrace.enabled(scope)) state.job().ifPresent(job -> {
                var execution = job.grant(job.group().members().getFirst().actorId()).execution();
                var input = owner.input;
                ActivityTrace.record(scope, execution, "group-transport", ActivityTrace.Kind.STATE,
                        job.phase().name(), "", job.id().value(), level.getGameTime(), state.revision(), "OWNER_CURSOR",
                        Map.of("request", job.requestId().value(), "members", job.admissions().size(), "parcels", job.cargo().size(),
                                "item", job.item(), "itinerary", job.itinerary().name(), "group", job.group().phase().name(),
                                "inventoryPending", state.resource().isPresent(), "routeUnavailable", input != null && input.journeyUnavailable(),
                                "plannedFood", job.provisions().foodToLoad(), "plannedDuration", job.provisions().durationTicks()));
                if (input == null) return;
                for (var member : job.group().members()) {
                    var current = input.members().get(member.actorId());
                    if (current == null) continue;
                    var grant = job.grant(member.actorId());
                    var target = job.target(member.actorId());
                    ActivityTrace.record(scope, grant.execution(), "transport-participant", ActivityTrace.Kind.STATE,
                            job.phase().name(), member.role().name(), job.id().value(), level.getGameTime(), state.revision(),
                            current.arrival().isPresent() ? "HOT" : current.cold().isPresent() ? "COLD" : "TRANSITION",
                            Map.of("grantCurrent", current.authority().permitsActuation(grant.execution()), "alive", current.authority().alive(),
                                    "generation", current.authority().generation(), "bodyRevision", current.body().sequence(),
                                    "origin", current.body().body().location().supportingSurface().toString(),
                                    "target", target.map(SurfaceAnchor::toString).orElse(""), "arrived", target.filter(current::arrived).isPresent(),
                                    "releaseRequested", job.releases().containsKey(member.actorId())));
                }
                for (var permit : job.allCargo()) {
                    var source = input.stock(permit.source());
                    var destination = input.stock(permit.destination());
                    var exported = source.cargo().entry(state.owner(), permit.delivery());
                    var received = destination.cargo().entry(state.owner(), permit.delivery());
                    ActivityTrace.record(scope, permit.carrier().execution(), "transport-parcel", ActivityTrace.Kind.STATE,
                            job.phase().name(), "", permit.delivery().value(), level.getGameTime(), state.revision(), "OWNER_RECEIPTS",
                            Map.of("mission", job.id().value(), "quantity", permit.claim().quantity(), "item", permit.claim().itemKind(),
                                    "source", source.owner().toString(), "destination", destination.owner().toString(),
                                    "sourceRevision", source.revision(), "destinationRevision", destination.revision(),
                                    "sourcePhase", exported == null ? "ABSENT" : exported.phase().name(),
                                    "destinationPhase", received == null ? "ABSENT" : received.phase().name(),
                                    "cargoAccount", permit.cargoAccount().value()));
                }
            });
            traced = state;
        }
    }
}
