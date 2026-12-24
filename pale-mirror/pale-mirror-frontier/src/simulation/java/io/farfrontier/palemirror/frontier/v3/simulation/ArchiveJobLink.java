package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Read-only closure for archived COLD jobs. Explicit private contacts
 * must come from the retained job. No receipt or access is created here. */
final class ArchiveJobLink {
    private final Map<CanonicalOwnerId, Object> controllers = new HashMap<>();
    private final FrontierWorldState carrier;

    ArchiveJobLink(Collection<Object> recovered, FrontierWorldState carrier) {
        this.carrier = carrier;
        for (var projection : recovered) {
            if (projection instanceof ResourceStockState stock) controllers.put(stock.owner(), stock);
            if (projection instanceof LogisticsOwnerState logistics)
                controllers.put(logistics.owner(), logistics);
            if (projection instanceof CultivationOwnerState fields) controllers.put(fields.owner(), fields);
            if (projection instanceof ForestryOwnerState woods) controllers.put(woods.owner(), woods);
            if (projection instanceof ExtractionOwnerState mine) controllers.put(mine.owner(), mine);
            if (projection instanceof SettlementActivityState home) controllers.put(home.owner(), home);
        }
    }

    Map<String, Object> read(ActorBodyOwnerState body, ResidentAuthorityState person, TimedKnownRoute path, long date) {
        var grant = body.travel().orElseThrow().grant();
        var controller = grant.controller();
        var worker = grant.execution().actorId();
        var scope = new ArrayList<KnownPedestrianRouteKnowledge.SettlementPassage>();
        var row = new TreeMap<String, Object>();
        MovementOrder requested;
        var domain = controllers.get(controller);
        if (domain instanceof LogisticsOwnerState logistics) {
            var job = logistics.jobs().get(worker);
            if (job == null || !job.grant().equals(grant)) return Map.of("status", "UNMATCHED_COURIER");
            row.put("phase", job.phase().name());
            row.put("request", job.request().value());
            row.put("requestOwner", job.requester().subject().value());
            row.put("pickupPending", job.pendingPickup());
            requested = new MovementOrder(job.id(), job.actor(), job.phase().tag(), job.transition(),
                    List.of(job.target()), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
            scope.addAll(PedestrianLocalDeparture.interiorPassages(carrier, controller.subject(), job.returnTo()));
            scope.addAll(PedestrianLocalDeparture.interiorPassages(carrier, controller.subject(), job.target()));
            if (job.cargo() instanceof LogisticsJob.Equipment equipment) {
                scope.addAll(ShipmentEndpointComposition.passages(carrier, equipment.pickup()));
                scope.addAll(ShipmentEndpointComposition.passages(carrier, equipment.receiving()));
            } else if (job.cargo() instanceof LogisticsJob.Materials material) {
                row.put("cargoReceipt", stockWitness(job, material));
                store(scope, material.trip().take());
                store(scope, material.trip().place());
            }
        } else if (domain instanceof CultivationOwnerState field) {
            var job = field.jobs().get(worker);
            if (job == null || job.activeGrant(person).filter(grant::equals).isEmpty())
                return Map.of("status", "UNMATCHED_FARMER");
            row.put("phase", job.phase().name());
            row.put("field", job.site().value());
            if (job.movementOrder().isEmpty() || job.toolRequest().isPresent())
                return Map.of("status", "FIELD_CURSOR_CHANGED", "phase", job.phase().name());
            requested = job.movementOrder().orElseThrow();
            scope.addAll(PedestrianLocalDeparture.interiorPassages(carrier, controller.subject(), job.returnTo()));
            job.equipment().ifPresent(tool -> {
                scope.addAll(ShipmentEndpointComposition.passages(carrier, tool.claim().source()));
                scope.addAll(ShipmentEndpointComposition.passages(carrier, tool.returning().endpoint()));
            });
            job.delivery().ifPresent(drop -> store(scope, drop));
        } else if (domain instanceof ForestryOwnerState woods) {
            var job = woods.jobs().get(worker);
            if (job == null || job.activeGrant(person).filter(grant::equals).isEmpty())
                return Map.of("status", "UNMATCHED_FORESTRY");
            row.put("phase", job.phase().name());
            if (job.movementOrder().isEmpty() || job.toolRequest().isPresent())
                return Map.of("status", "FORESTRY_CURSOR_CHANGED", "phase", job.phase().name());
            requested = job.movementOrder().orElseThrow();
            source(scope, controller, job.returnTo(), job.toolClaim().source(), job.toolReturn(), job.delivery());
        } else if (domain instanceof ExtractionOwnerState mine) {
            var job = mine.jobs().get(worker);
            if (job == null || job.activeGrant(person).filter(grant::equals).isEmpty())
                return Map.of("status", "UNMATCHED_EXTRACTION");
            row.put("phase", job.phase().name());
            if (job.movementOrder().isEmpty() || job.toolRequest().isPresent())
                return Map.of("status", "EXTRACTION_CURSOR_CHANGED", "phase", job.phase().name());
            requested = job.movementOrder().orElseThrow();
            source(scope, controller, job.returnTo(), job.toolClaim().source(), job.toolReturn(), job.delivery());
        } else if (domain instanceof SettlementActivityState household) {
            var resident = household.people().get(worker);
            var task = resident == null ? null : resident.meal().orElse(null);
            if (task == null || !task.seatSettled() || !task.activity().executionId().equals(grant.execution()))
                return Map.of("status", "UNMATCHED_HOUSEHOLD");
            row.put("phase", task.activity().phase().name());
            row.put("stage", task.stage().name());
            if (task.stage() == SettlementActivityState.Stage.ACTIVE && task.activity().phase() == ResidentMeal.Phase.MOVE)
                requested = task.pickupMovement();
            else if (task.stage() == SettlementActivityState.Stage.CLEARING) {
                // Host movement cursor for departure after the meal visit. An
                // observed transfer into this stage does not prove consumption.
                requested = new MovementOrder(task.activity().claimId(), worker, 100, task.routeRevision(),
                        List.of(task.returnTo()), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
            } else {
                row.put("status", "MEAL_OTHER_PHASE");
                return row;
            }
            scope.addAll(ResidentDiningPlaces.passages(carrier, task.activity().settlementId(), task.activity().destination()));
            scope.addAll(PedestrianLocalDeparture.interiorPassages(carrier, controller.subject(), task.returnTo()));
            task.storageSupply().ifPresent(drop -> store(scope, drop));
        } else return Map.of("status", "UNSUPPORTED_TASK_PROJECTION");
        // The issued order identifies the current local segment. Compare the
        // host's actual segment key, retaining the activity's final destination.
        var segment = ActorMovement.segmentOrder(requested, path.route().getLast());
        row.put("activityGoal", requested.legalStations());
        row.put("segmentEndsAtGoal", requested.arrivedAt(path.route().getLast()));
        if (!segment.equals(path.order())) {
            row.put("status", "SEGMENT_KEY_MISMATCH");
            row.put("issued", path.order());
            row.put("expected", segment);
            return row;
        }
        if (person.profile().isEmpty()) return Map.of("status", "MISSING_RESIDENT_DECLARATION");
        var physical = body.body();
        var actor = ActorActuationFacts.owned(physical.owner(), physical.location(),
                Optional.ofNullable(physical.recovery().current().get(ActorBodyId.recoveryBindingId(worker))), person);
        if (!actor.executionAdmitted()) return Map.of("status", "ACTUATION_FENCED");
        var knowledge = PedestrianLocalDeparture.forOwnedResident(carrier, person.profile().orElseThrow(), actor, scope);
        row.put("status", "ORDER_AND_GRANT_PAIRED");
        row.put("profiledRoute", ArchiveRouteCoverage.contacts(knowledge, actor.location().navigationProfile(), path, date));
        return row;
    }

    private Map<String, Object> stockWitness(LogisticsJob job, LogisticsJob.Materials cargo) {
        var controller = job.admission().operation().producer();
        var key = new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, controller.subject());
        if (!(controllers.get(key) instanceof ResourceStockState stock))
            return Map.of("status", "RESOURCE_OWNER_NOT_CAPTURED");
        if (job.phase() != LogisticsJob.Phase.TO_SOURCE && job.phase() != LogisticsJob.Phase.TO_DESTINATION)
            return Map.of("status", "NO_CAPTURED_CARRY_LEG");
        var transfer = job.pendingPickup() ? cargo.trip().take() : cargo.trip().place();
        var debit = (ActorContainerItemOrder.Portion.Fungible) transfer.portion();
        var accounts = stock.resources();
        var balance = accounts.accounts().get(debit.sourceAccountId());
        int proven = 0;
        boolean custodyMatches = balance != null && balance.custody().equals(debit.sourceCustody());
        if (custodyMatches) {
            for (var part : debit.lotQuantities().entrySet()) {
                var lot = accounts.lots().get(part.getKey());
                if (lot != null && lot.itemKind().equals(debit.itemKind()))
                    proven = Math.addExact(proven, Math.min(balance.lotQuantities().getOrDefault(part.getKey(), 0), part.getValue()));
            }
        }
        int asked = debit.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        return Map.of("status", custodyMatches && proven == asked ? "QUANTITY_IN_CUSTODY" : "NEEDS_RECONCILIATION",
                "custody", job.pendingPickup() ? "SOURCE" : "COURIER", "kind", debit.itemKind(), "expected", asked,
                "matched", proven, "resourceRevision", stock.revision(), "account", debit.sourceAccountId().value());
    }

    private void source(List<KnownPedestrianRouteKnowledge.SettlementPassage> scope, CanonicalOwnerId owner, SurfaceAnchor departure,
            ShipmentEndpoint toolSource, ShipmentEndpoint toolReturn, Optional<ActorContainerItemOrder> output) {
        scope.addAll(PedestrianLocalDeparture.interiorPassages(carrier, owner.subject(), departure));
        scope.addAll(ShipmentEndpointComposition.passages(carrier, toolSource));
        scope.addAll(ShipmentEndpointComposition.passages(carrier, toolReturn));
        output.ifPresent(delivery -> store(scope, delivery));
    }

    private void store(List<KnownPedestrianRouteKnowledge.SettlementPassage> scope, ActorContainerItemOrder order) {
        var port = carrier.inventory().containers().get(order.containerEndpoint().containerId());
        if (port != null) port.storage().ifPresent(storage -> scope.addAll(ShipmentEndpointComposition.passages(carrier, storage.endpoint())));
    }
}
