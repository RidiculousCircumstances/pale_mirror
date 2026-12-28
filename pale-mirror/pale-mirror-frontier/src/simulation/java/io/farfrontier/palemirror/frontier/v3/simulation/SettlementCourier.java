package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** One admitted delivery. The logistics owner retains the job; this visit only
 * supplies its COLD movement, stock and exact-item witnesses. */
final class SettlementCourier extends SettlementWork {
    private final SettlementWorkshops host;
    private boolean posted;
    /** The leg for which cargo on the way was already looked for. */
    private long asked = -1;
    /** Another contact of the same container after the nominated one had no route. */
    private SurfaceAnchor reachable;

    SettlementCourier(SettlementWorkshops host, SubjectId resident) {
        super(host.queue, host.opening, host.owners, host.turns, host.audit);
        this.host = host;
        actor = resident;
    }

    private LogisticsJob job() { return opening.logistics.jobs().get(actor); }
    private Optional<ResourceStockChange> stockRequest() {
        return opening.logistics.stock()
                .filter(request -> LogisticsOwnerState.access(request).activity().execution().actorId().equals(actor));
    }

    @Override String scope() { return "courier/" + actor.value(); }
    @Override CanonicalOwnerId controller() { return opening.logistics.owner(); }
    @Override Optional<SurfaceAnchor> goal() { return Optional.of(job().target()); }
    @Override Optional<MovementOrder> movementOrder() {
        return Optional.of(new MovementOrder(job().id(), actor, job().phase().tag(), job().transition(), List.of(job().target()),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION));
    }
    @Override Optional<ShipmentEndpoint> toolSource() { return Optional.empty(); }
    @Override Optional<ResidentAuthorityState.Grant> grant() {
        return person().current().filter(active -> job() != null && active.execution().equals(job().admission().successor())
                && person().permitsActuation(active.execution()));
    }
    @Override boolean openStock() { return stockRequest().isPresent(); }
    @Override List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry) {
        var known = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, opening.state.home, job().returnTo()));
        known.addAll(PedestrianLocalDeparture.interiorPassages(geometry, opening.state.home, job().target()));
        switch (job().cargo()) {
            case LogisticsJob.Equipment exact -> {
                known.addAll(ShipmentEndpointComposition.passages(geometry, exact.pickup()));
                known.addAll(ShipmentEndpointComposition.passages(geometry, exact.receiving()));
            }
            case LogisticsJob.Materials material -> {
                for (var order : List.of(material.trip().take(), material.trip().place()))
                    if (order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station)
                        known.addAll(PedestrianLocalDeparture.interiorPassages(geometry, opening.state.home, station.spec().workerStation()));
                    else opening.port(order.containerEndpoint().containerId()).container().storage()
                            .ifPresent(store -> known.addAll(ShipmentEndpointComposition.passages(geometry, store.endpoint())));
            }
        }
        return known;
    }

    /** The offer names one contact of a container, and that one may be walled in. As on the server
     * the courier then takes any other contact it can reach; with none left the run still stops. */
    @Override protected boolean refused(SurfaceAnchor station) {
        var job = job();
        boolean taking = job.phase() == LogisticsJob.Phase.TO_SOURCE;
        if (!(job.cargo() instanceof LogisticsJob.Materials material) || !taking && job.phase() != LogisticsJob.Phase.TO_DESTINATION) return false;
        var order = taking ? material.trip().take() : material.trip().place();
        var port = opening.port(order.containerEndpoint().containerId());
        var profile = body().body().location().navigationProfile();
        var others = OnwardApproach.contacts(order, port.container().storage().map(storage ->
                new OnwardApproach.ResourceStorageAccess(port.surface().position(), storage.endpoint().station())), profile).stream()
                .filter(contact -> !contact.equals(station)).toList();
        if (others.isEmpty()) return false;
        try {
            reachable = OnwardApproach.search(opening.state.home, OnwardApproach.knowledge(opening.state.geography(), passages(opening.state.geography()), profile),
                    body().body().location().supportingSurface(), others, profile, PedestrianRouteExtent.COMPLETE).map(OnwardApproach.Reached::contact).orElse(null);
        } catch (KnownPedestrianNavigation.RouteUnavailable closed) {
            return false;
        }
        if (reachable == null) return false;
        wake(scope() + "/contact-refused");
        return true;
    }

    private Optional<Receiving> refused(LogisticsJob job) {
        if (reachable == null) return Optional.empty();
        boolean taking = job.phase() == LogisticsJob.Phase.TO_SOURCE;
        if (job.target().equals(reachable) || !taking && job.phase() != LogisticsJob.Phase.TO_DESTINATION
                || !(job.cargo() instanceof LogisticsJob.Materials material)) {
            reachable = null;
            return Optional.empty();
        }
        var trip = taking ? material.trip().withTake(material.trip().take().withStation(reachable))
                : material.trip().withPlace(material.trip().place().withStation(reachable));
        return Optional.of(new Receiving(LogisticsReview.Receiving.READY, false, Optional.of(new LogisticsJob.Materials(trip))));
    }

    @Override void wake(String reason) {
        if (posted) return;
        posted = true;
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, reason, () -> {
            posted = false;
            advance();
        });
    }

    private record Receiving(LogisticsReview.Receiving waiting, boolean unavailable, Optional<LogisticsJob.Cargo> rerouting) {
        static final Receiving READY = new Receiving(LogisticsReview.Receiving.READY, false, Optional.empty());
    }

    /** The offer only nominated a contact. Before taking cargo the courier proves the
     * onward leg to any contact of the same receiver, exactly as a loaded server courier. */
    private Optional<Receiving> onward(LogisticsJob job) {
        if (job.phase() != LogisticsJob.Phase.TAKE || !(job.cargo() instanceof LogisticsJob.Materials material)
                || grant().isEmpty()) return Optional.empty();
        var id = material.trip().place().containerEndpoint().containerId();
        var profile = body().body().location().navigationProfile();
        var port = opening.port(id);
        var contacts = OnwardApproach.contacts(job, port.container().storage().map(storage ->
                new OnwardApproach.ResourceStorageAccess(port.surface().position(), storage.endpoint().station())), profile);
        Optional<OnwardApproach.Reached> reached;
        try {
            reached = OnwardApproach.search(opening.state.home, OnwardApproach.knowledge(opening.state.geography(), passages(opening.state.geography()), profile),
                    job.cargo().source(), contacts, profile, PedestrianRouteExtent.COMPLETE);
        } catch (KnownPedestrianNavigation.RouteUnavailable closed) {
            if (closed.awaitable()) throw new IllegalStateException("complete map left an onward route unresolved for " + job.request(), closed);
            reached = Optional.empty();
        }
        if (reached.isEmpty()) return Optional.of(new Receiving(LogisticsReview.Receiving.READY, true, Optional.empty()));
        var contact = reached.orElseThrow().contact();
        if (contact.equals(job.cargo().destination())) return Optional.empty();
        return Optional.of(new Receiving(LogisticsReview.Receiving.CONTACT_ADOPTION, false,
                Optional.of(new LogisticsJob.Materials(material.trip().withPlace(material.trip().place().withStation(contact))))));
    }

    private static java.util.stream.Stream<SubjectId> containers(LogisticsJob.Cargo cargo) {
        return switch (cargo) {
            case LogisticsJob.Materials material -> java.util.stream.Stream.of(material.trip().take().containerEndpoint().containerId(),
                    material.trip().place().containerEndpoint().containerId());
            case LogisticsJob.Equipment tool -> java.util.stream.Stream.of(tool.pickup().containerId(), tool.receiving().containerId());
        };
    }

    private Receiving receiving(LogisticsJob job) {
        var other = refused(job);
        if (other.isPresent()) return other.orElseThrow();
        var proved = stockRequest().isPresent() ? Optional.<Receiving>empty() : onward(job);
        if (proved.isPresent()) return proved.orElseThrow();
        if (job.cargo() instanceof LogisticsJob.Equipment tool) return receiving(job, tool);
        if (!(job.cargo() instanceof LogisticsJob.Materials material) || job.phase() != LogisticsJob.Phase.TAKE
                && job.phase() != LogisticsJob.Phase.TO_DESTINATION && job.phase() != LogisticsJob.Phase.PLACE) return Receiving.READY;
        var place = material.trip().place();
        var portion = (ActorContainerItemOrder.Portion.Fungible) place.portion();
        var id = place.containerEndpoint().containerId();
        var stock = owners.stock();
        if (capacity(id, image(id)).remaining(stock.resources(), (ResourceCustody.Container) portion.destinationCustody(), portion.itemKind())
                >= portion.quantity()) return Receiving.READY;
        var fuel = StationFuelReceiving.Decision.ORDINARY;
        if (place.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation port) {
            var station = opening.stations.get(port.spec().id()); var required = Optional.ofNullable(host.fuelRequirements.get(port.spec().id()));
            var catalog = opening.state.world.ruleset().production(); long tick = queue.dispatch().tick();
            fuel = job.phase() == LogisticsJob.Phase.TAKE ? StationFuelReceiving.beforePickup(station, stock.resources(), place, required, catalog, tick)
                    : StationFuelReceiving.decide(station, stock.resources(), place, required, catalog, tick);
        }
        if (fuel == StationFuelReceiving.Decision.WAIT_FOR_CAPACITY)
            return new Receiving(LogisticsReview.Receiving.CAPACITY, false, Optional.empty());
        if (job.phase() == LogisticsJob.Phase.TAKE) return new Receiving(LogisticsReview.Receiving.READY, true, Optional.empty());
        var alternative = destination(job.id(), portion.sourceAccountId(), job.admission().operation().sequence())
                .<LogisticsJob.Cargo>map(order -> new LogisticsJob.Materials(material.trip().withPlace(order)));
        if (alternative.isEmpty()) return new Receiving(LogisticsReview.Receiving.CAPACITY, false, Optional.empty());
        return new Receiving(LogisticsReview.Receiving.READY, true, alternative);
    }

    /** A full store sends the courier to another one with room, as on the server. */
    private Receiving receiving(LogisticsJob job, LogisticsJob.Equipment tool) {
        boolean arrived = job.phase() == LogisticsJob.Phase.PLACE;
        if (!arrived && job.phase() != LogisticsJob.Phase.TO_DESTINATION || grant().isEmpty() || tool.reservation().isEmpty()
                || tool.pending().isPresent() || item().nativePending() || toolFits(tool.receiving())) return Receiving.READY;
        if (arrived) return new Receiving(LogisticsReview.Receiving.READY, true, Optional.empty());
        return new Receiving(LogisticsReview.Receiving.EQUIPMENT_RECEIVER, false, toolReceiver(tool.receiving())
                .map(store -> new LogisticsJob.Equipment(tool.item(), tool.pickup(), store, tool.reservation(), tool.pending())));
    }

    /** One look at the open requests before each leg, as on the server. */
    private Optional<CourierTrips.Offer> along(LogisticsJob job) {
        if (asked == job.transition() || job.phase() != LogisticsJob.Phase.TO_SOURCE && job.phase() != LogisticsJob.Phase.TO_DESTINATION
                || opening.logistics.stock().isPresent() || grant().isEmpty()) return Optional.empty();
        asked = job.transition();
        return CourierTrips.along(host.deliveryInput(), job, body().body().location().supportingSurface(), body().body().location().navigationProfile());
    }

    private Optional<ExactEquipmentChange> exactVisit(LogisticsJob.Equipment cargo) {
        if (cargo.pending().isPresent() || cargo.reservation().isEmpty() || item().nativePending() || body().travel().isPresent()
                || !body().body().location().supportingSurface().equals(job().target())
                || job().phase() != LogisticsJob.Phase.TAKE && job().phase() != LogisticsJob.Phase.PLACE) return Optional.empty();
        boolean taking = job().phase() == LogisticsJob.Phase.TAKE;
        var endpoint = taking ? cargo.pickup() : cargo.receiving();
        var id = endpoint.containerId();
        var exact = image(id);
        return grant().flatMap(active -> ColdEquipmentUse.plan(owners.stock(), item(), cargo.reservation().orElseThrow(), active,
                endpoint, taking, body(), vacancy(), opening.port(id).container(), capacity(id, exact), exact));
    }

    void advance() {
        turns.add(queue.dispatch());
        long now = queue.dispatch().tick();
        var job = job();
        if (job == null || body().travel().isPresent()) return;
        implement = job.cargo() instanceof LogisticsJob.Equipment tool ? tool.item().subject() : null;
        var request = stockRequest().filter(change -> !owners.stock().accepted(change));
        if (request.isPresent()) {
            owners.transfer(request.orElseThrow(), now);
            wake(scope() + "/stock");
            return;
        }
        if (job.phase() == LogisticsJob.Phase.ADMITTING && grant().isEmpty()) {
            if (!admits(job.admission())) {
                opening.logistics = opening.logistics.removed(actor);
                host.retired(this);
                return;
            }
            approve(job.admission());
            wake(scope() + "/grant");
            return;
        }
        if (job.release().isPresent() && person().current().isPresent()) {
            approve(job.release().orElseThrow());
            wake(scope() + "/release");
            return;
        }
        var exact = job.cargo() instanceof LogisticsJob.Equipment cargo ? cargo : null;
        var pending = exact == null ? Optional.<ExactEquipmentChange>empty() : exact.pending();
        if (pending.filter(change -> !item().lastAccepted().equals(Optional.of(change)) && !item().coldUse().accepted(change)).isPresent()) {
            deliver(pending.orElseThrow());
            return;
        }
        if (containers(job.cargo()).anyMatch(this::settling)) {
            queue.post(now + 1, TurnQueue.Lane.REVIEW, scope() + "/settling", () -> wake(scope() + "/settled"));
            return;
        }
        var witness = new ResourceStockColdChange.Actor(body(), vacancy());
        var interaction = exact != null || job.phase() != LogisticsJob.Phase.TAKE && job.phase() != LogisticsJob.Phase.PLACE
                ? Optional.<ResourceStockColdChange.Transfer>empty()
                : transfer(job.interaction(), stockRequest().filter(ResourceStockChange.Borrow.class::isInstance)
                        .map(ResourceStockChange.Borrow.class::cast).filter(owners.stock()::accepted));
        var receiving = receiving(job);
        var along = along(job);
        var need = along.map(CourierTrips.Offer::need).filter(value -> value.materialDestination().isPresent() || value.fungibleCollection())
                .or(() -> opening.deliveries.stream().filter(value -> exact == null && value.materialDestination().isPresent()
                && value.requester().equals(job.requester()) && value.id().equals(job.request())).findFirst());
        var result = LogisticsReview.review(opening.logistics, new LogisticsReview.Input(person(), body(), owners.stock(), owners.economy(),
                Optional.empty(), Optional.empty(), Optional.of(witness), interaction, Optional.empty(), Optional.empty(), Optional.empty(),
                along.map(CourierTrips.Offer::job), receiving.rerouting(), exact == null ? Optional.empty() : Optional.of(item()),
                exact == null ? Optional.empty() : exactVisit(exact), Optional.empty(), Optional.empty(), receiving.unavailable(), need, now,
                receiving.waiting(), Optional.empty(), true));
        if (result.change().isPresent()) {
            opening.logistics = result.change().orElseThrow().apply(opening.logistics);
            var next = job();
            if (next != null && next.others().size() > job.others().size())
                audit.add(Map.of("tick", now, "courier", actor.value(), "joined", along.orElseThrow().need().id().value(),
                        "deliveries", next.others().size() + 1, "revision", opening.logistics.revision()));
            if (next == null || next.phase() != job.phase() || !next.stop().equals(job.stop())) {
                audit.add(Map.of("tick", now, "courier", actor.value(), "request", job.request().value(),
                        "phase", next == null ? "RETIRED" : next.phase().name(), "revision", opening.logistics.revision(),
                        "serving", next == null ? "" : next.request().value(),
                        "abandoned", next != null && next.phase() == LogisticsJob.Phase.CLEARING && job.pendingPickup() ? abandoned(job, receiving) : ""));
                reachable = null;
            }
            if (next == null) host.retired(this);
            else wake(scope() + "/review");
            host.published();
            return;
        }
        var dependency = result.dependency().orElse(null);
        if (dependency == null) throw new IllegalStateException("courier review superseded " + result + " in " + job.phase());
        if (dependency.reason() == LogisticsReview.WaitReason.MOVEMENT) {
            travel();
            host.published();
        }
    }
    /** What the plan still holds for a pickup that was given up at the source. */
    private String abandoned(LogisticsJob job, Receiving receiving) {
        if (!(job.cargo() instanceof LogisticsJob.Materials material)) return "EXACT";
        var portion = (ActorContainerItemOrder.Portion.Fungible) material.trip().take().portion(); var allocations = owners.stock().allocations(); var use = job.economicUse();
        String mandate = use.map(value -> allocations.retainsDelivery(value) ? "HELD" : "ENDED").orElse("NONE");
        String current = use.flatMap(value -> allocations.plan().flatMap(plan -> plan.step(value.producer())).map(step -> step.phase() + ":"
                + allocations.available(portion.itemKind(), Optional.of(new EconomicResourceUse(step.id(), value.producer(), value.destination(), value.item()))))).orElse("-");
        return mandate + " wanted=" + portion.quantity() + " allowed=" + allocations.pickupLimit(portion.sourceCustody(), portion.itemKind(), use)
                + " free=" + allocations.available(portion.itemKind(), Optional.empty())
                + " atSource=" + (owners.stock().resources().accounts().containsKey(portion.sourceAccountId())
                    ? owners.stock().resources().unclaimedQuantity(portion.sourceAccountId(), opening.state.home, portion.itemKind()) : 0) + " current=" + current
                + " refusedByReceiver=" + receiving.unavailable() + " lotsThere=" + FungibleResourceCustodySupport.canUseUnclaimed(owners.stock().resources(),
                    new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(), portion.lotQuantities()))
                + (material.trip().place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint port ? " room=" + capacity(port.containerId(), image(port.containerId()))
                    .remaining(owners.stock().resources(), (ResourceCustody.Container) ((ActorContainerItemOrder.Portion.Fungible) material.trip().place().portion()).destinationCustody(), portion.itemKind()) : "");
    }
}
