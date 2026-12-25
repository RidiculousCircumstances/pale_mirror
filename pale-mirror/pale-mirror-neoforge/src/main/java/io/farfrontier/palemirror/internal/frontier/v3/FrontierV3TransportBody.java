package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.group.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Transport's body capability. Shared navigation receives an admitted semantic
 * goal and advisory itinerary; it never reads the mission's business phases. */
final class FrontierV3TransportBody {
    private FrontierV3TransportBody() { }
    private static FrontierV3SecurityOwners.TransportHandle handle(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.TRANSPORT) return null;
        var handle = addresses.transports().get(grant.controller().subject());
        return handle == null || handle.failed() || !handle.owner.equals(grant.controller()) ? null : handle;
    }
    static TransportJob job(FrontierV3SecurityOwners.TransportHandle handle, ResidentAuthorityState.Grant grant) {
        return handle == null ? null : handle.state().flatMap(TransportOwnerState::job).filter(value -> value.admissions().containsKey(grant.execution().actorId())
                && value.grant(grant.execution().actorId()).equals(grant)).orElse(null);
    }
    static boolean permitsHomeFood(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var job = addresses == null ? null : job(handle(addresses, grant), grant);
        return job != null && job.permitsHomeFood(grant);
    }
    static boolean birth(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var handle = handle(addresses, grant); var job = job(handle, grant);
        if (job == null || job.handingOff()) return false;
        for (var permit : job.allCargo()) for (var owner : List.of(permit.source(), permit.destination())) {
            var stock = addresses.resources().get(owner.subject());
            if (stock == null || stock.failed() || stock.state().isEmpty() || !stock.owner.equals(owner)) return false;
            if (stock.state().orElseThrow().cargo().carriers().contains(grant.execution().actorId()) && !addresses.stockInputs(grant.execution().actorId()).contains(stock)) return false;
        }
        return handle.state().orElseThrow().resource().filter(ResourceStockColdChange.class::isInstance).isEmpty();
    }
    static boolean departure(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var handle = handle(addresses, grant); return birth(addresses, grant) && handle.state().orElseThrow().resource().isEmpty();
    }
    static Optional<ActorContainerItemOrder> inventory(TransportJob job, TransportReview.Input input) {
        if (job.purchasing()) return job.purchase().filter(value -> value.phase() == TransportPurchase.Phase.TAKE).map(TransportPurchase::take);
        if (job.rest().isPresent()) return job.rest().orElseThrow().contact();
        return (job.phase() == TransportJob.Phase.PROVISIONING && job.item() < job.supplyOrders().size()
                || (job.phase() == TransportJob.Phase.TAKE || job.phase() == TransportJob.Phase.PLACE) && job.item() < job.cargo().size())
                ? Optional.of(TransportReview.order(job, input)) : Optional.empty();
    }
    static Optional<FrontierV3OwnedBodyTravel.Goal> goal(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState authority, ActorBodyState body,
            FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        if (!FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var handle = handle(addresses, grant); var job = job(handle, grant); if (job == null || handle.input == null) return Optional.empty();
        var input = handle.input; var actor = grant.execution().actorId(); SurfaceAnchor target; List<SurfaceAnchor> hint = List.of(); long ordinal, revision;
        Optional<TravelPace> pace = Optional.empty();
        Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor> corridor = Optional.empty();
        if (job.travelling() && job.rest().isEmpty() && !job.purchasing()) {
            if (job.group().journey().isEmpty() || input.members().keySet().stream().filter(job.admissions()::containsKey)
                    .anyMatch(member -> input.members().get(member).authority().alive() && !input.members().get(member).authority().permitsActuation(job.grant(member).execution()))) return Optional.empty();
            target = job.target(actor).orElse(null); if (target == null) return Optional.empty();
            var journey = job.group().journey().orElseThrow();
            if (journey.corridor().isPresent()) {
                corridor = journey.corridor(); ordinal = job.group().goalOrdinal(); revision = job.group().revision();
            } else {
            var route = journey.route();
            if (handle.routeGeometry == null || !handle.route.equals(route)) return Optional.empty();
            var living = job.group().members().stream().filter(member -> input.members().get(member.actorId()).authority().alive()).toList();
            var positions = (ActorPositionView) member -> projected(input.members().get(member).body(), handle.nativeTick).standingBody();
            double width = living.stream().mapToDouble(member -> input.members().get(member.actorId()).body().body().location().navigationProfile().width()).max().orElseThrow();
            var policy = geometry.bootstrap().ruleset().expedition();
            var permission = GroupTravelCohesion.assess(job.group(), actor, positions.pointAt(actor), positions, handle.spacing.getOrDefault(actor, MovementPermission.allow()),
                    new GroupTravelPolicy(policy.formationSpacing(), policy.maxFormationStretch(), policy.ticksPerRouteEdge()), living, width, handle.routeGeometry);
            handle.spacing.put(actor, permission); if (!permission.allowed()) return Optional.empty(); pace = permission.pace();
            // A port trip's final route may use only the cargo actor's envelope.
            // Companions navigate to their public staging goal with their own
            // profile rather than inheriting a low/wide animal's terminal path.
            boolean portTrip = job.phase() == TransportJob.Phase.TO_SOURCE || job.phase() == TransportJob.Phase.TO_DESTINATION;
            hint = portTrip && job.cargo().stream().noneMatch(permit -> permit.actor().equals(actor))
                    ? List.of() : GroupFormation.routeHint(journey, actor);
            ordinal = job.group().goalOrdinal(); revision = job.group().revision();
            }
        } else {
            var order = inventory(job, input).filter(value -> value.actorId().equals(actor)).orElse(null); if (order == null) return Optional.empty();
            target = order.station(); ordinal = order.goalOrdinal(); revision = order.goalRevision();
        }
        var order = new MovementOrder(job.id(), actor, ordinal, revision, List.of(target), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        long ticks = geometry.bootstrap().ruleset().expedition().ticksPerRouteEdge();
        var passages = new ArrayList<KnownPedestrianRouteKnowledge.SettlementPassage>();
        job.allCargo().forEach(permit -> {
            passages.addAll(ShipmentEndpointComposition.passages(geometry, permit.pickup()));
            if (permit.receipt() instanceof ResourceCargoPermit.Stored stored) passages.addAll(ShipmentEndpointComposition.passages(geometry, stored.endpoint()));
        });
        passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, handle.owner.subject(), body.location().supportingSurface()));
        // Supplies use their own declared home storage ports, including an
        // interior source which is not the merchandise warehouse.
        for (var supply : job.supplyOrders()) {
            var source = addresses.resources().get(handle.owner.subject()).sources.get(supply.containerEndpoint().containerId());
            if (source != null) ShipmentEndpointComposition.withdrawal(geometry.bootstrap(), source.container(), handle.owner.subject(),
                    ((ActorContainerItemOrder.Portion.Fungible) supply.portion()).sourceCustody(), true)
                    .ifPresent(endpoint -> passages.addAll(ShipmentEndpointComposition.passages(geometry, endpoint)));
        }
        var goal = new FrontierV3OwnedBodyTravel.Goal(grant, order, ticks, LocomotionMode.WALK, ScheduledExecutionUrgency.ORDINARY, geometry, () -> {
            var facts = ActorActuationFacts.owned(body.owner(), body.location(), Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority);
            return authority.profile().map(profile -> PedestrianLocalDeparture.forOwnedResident(geometry, profile, facts, passages))
                    .orElseGet(() -> PedestrianLocalDeparture.departure(geometry, body.location().supportingSurface(), passages).forOwnedActor(facts));
        }, hint, pace);
        var contact = body.location().contact();
        boolean local = Math.hypot(contact.x() - target.x() - .5, contact.z() - target.z() - .5) <= 96;
        if (!local && corridor.isPresent()) {
            var approach = corridor.orElseThrow().points().getLast();
            local = Math.hypot(contact.x() - approach.x(), contact.z() - approach.z()) <= 32;
        }
        return Optional.of(local ? goal : corridor.map(goal::along).orElse(goal));
    }
    private static SurfaceAnchor projected(ActorBodyOwnerState body, long tick) {
        // Coarse cohesion projection only; a transit point never grants a station arrival.
        var point = body.poseAt(tick).point();
        return SurfaceAnchor.at((int) Math.floor(point.x()), (int) Math.floor(point.y()) - 1, (int) Math.floor(point.z()));
    }
}
