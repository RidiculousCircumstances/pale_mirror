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
            if (projection instanceof ExactEquipmentOwnerRecord.State unit)
                unit.equipment().ifPresent(tool -> controllers.put(tool.owner(), tool));
            if (projection instanceof ResourceStockState stock) controllers.put(stock.owner(), stock);
            if (projection instanceof LogisticsOwnerState logistics)
                controllers.put(logistics.owner(), logistics);
            if (projection instanceof CultivationOwnerState fields) controllers.put(fields.owner(), fields);
            if (projection instanceof ForestryOwnerState woods) controllers.put(woods.owner(), woods);
            if (projection instanceof ExtractionOwnerState mine) controllers.put(mine.owner(), mine);
            if (projection instanceof ResidentBehaviourState individual) controllers.put(individual.owner(), individual);
            if (projection instanceof SettlementActivityState home) controllers.put(home.owner(), home);
        }
    }

    Map<String, Object> stationary(ActorBodyOwnerState body, ResidentAuthorityState person, long tick) {
        var grant = person.current().orElseThrow();
        var worker = grant.execution().actorId();
        var domain = controllers.get(grant.controller());
        var reading = new TreeMap<String, Object>();
        reading.put("activity", grant.execution().activityKind().name());
        reading.put("generation", grant.execution().generation());
        reading.put("task", grant.execution().activityOwnerId().value());
        reading.put("domain", grant.controller().kind().name());
        reading.put("position", body.body().location().supportingSurface());
        reading.put("permitted", person.permitsActuation(grant.execution()));
        var physical = body.body();
        var actuator = ActorActuationFacts.owned(physical.owner(), physical.location(),
                Optional.ofNullable(physical.recovery().current().get(ActorBodyId.recoveryBindingId(worker))), person);
        reading.put("actuation", actuator.executionAdmitted());
        reading.put("nativeBinding", !physical.recovery().current().isEmpty());
        Optional<String> phase = switch (domain) {
            case ResidentBehaviourState individual -> Optional.ofNullable(individual.jobs().get(worker))
                    .filter(job -> job.admission().equals(grant.request())).map(job -> job.phase().name());
            case LogisticsOwnerState couriers -> Optional.ofNullable(couriers.jobs().get(worker))
                    .filter(job -> grant.equals(job.grant())).map(job -> job.phase().name());
            case CultivationOwnerState fields -> Optional.ofNullable(fields.jobs().get(worker))
                    .filter(job -> job.activeGrant(person).filter(grant::equals).isPresent()).map(job -> {
                        job.work().ifPresent(work -> {
                            var field = fields.fields().cycle(job.site());
                            var key = work.target().cellId();
                            var source = fields.surfaces().get(job.site());
                            reading.put("outcome", work.outcome().name());
                            reading.put("site", job.site().value());
                            reading.put("cell", key);
                            reading.put("atCell", physical.location().supportingSurface().equals(work.cell().workstation()));
                            reading.put("coldSource", source != null && source.permitsCold(field, key));
                            reading.put("observedCellMatches", work.target().current(field)
                                    && work.before().equals(field.cell(key)) && field.workAvailable(key));
                            var tool = job.equipment().map(value -> controllers.get(value.claim().target()))
                                    .filter(ExactEquipmentState.class::isInstance).map(ExactEquipmentState.class::cast);
                            reading.put("toolReady", CultivationWorkReview.toolReady(job, tool.orElse(null)));
                            reading.put("labour", ArchiveFrontier.labour(work.progress(), tick));
                        });
                        return job.phase().name();
                    });
            case ExtractionOwnerState mine -> Optional.ofNullable(mine.jobs().get(worker))
                    .filter(job -> job.activeGrant(person).filter(grant::equals).isPresent()).map(job -> job.phase().name());
            case ForestryOwnerState woods -> Optional.ofNullable(woods.jobs().get(worker))
                    .filter(job -> job.activeGrant(person).filter(grant::equals).isPresent()).map(job -> job.phase().name());
            case SettlementActivityState home -> Optional.ofNullable(home.people().get(worker)).flatMap(row ->
                    row.production().filter(job -> job.admission().equals(grant.request())).map(job -> job.phase().name())
                            .or(() -> row.meal().filter(job -> job.admission().equals(grant.request()))
                                    .map(job -> job.activity().phase().name())));
            case null, default -> Optional.empty();
        };
        phase.ifPresent(value -> reading.put("phase", value));
        reading.put("taskPaired", phase.isPresent());
        return reading;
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
