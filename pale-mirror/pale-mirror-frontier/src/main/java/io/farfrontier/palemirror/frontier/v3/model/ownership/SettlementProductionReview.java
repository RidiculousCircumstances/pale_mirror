package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** One household producer step. Transport uses the same short stock loan as
 * meals; waiting for a machine never retains inventory access or a thread. */
public final class SettlementProductionReview {
    private SettlementProductionReview() { }
    /** Attended work may yield to a meal only while it waits for supply or after its batch is transformed.
     * Leaving on arrival would abandon ready materials and let the same vacancy recruit the same person again. */
    public static boolean mealBoundary(HouseholdProductionJob job, Optional<ProductionStationOwnerState> station) {
        return job != null && job.output() instanceof HouseholdProductionJob.StationOutput
                && (job.awaitingSupply().isPresent() || job.phase() == HouseholdProductionJob.Phase.WAITING_ORDER
                    || station.flatMap(value -> value.machine().operation())
                        .filter(value -> value.id().equals(job.operation().id()) && value.transformed()).isPresent());
    }
    /** {@code needReady}: a prepared meal or a due sleep ends the attendance at its next safe boundary. */
    public record AttendancePlan(FrontierRuleset rules, boolean needReady, List<LogisticsJob> couriers, List<StationSupplyPlanning.Delivery> approaching) {
        public AttendancePlan(FrontierRuleset rules, boolean needReady, List<LogisticsJob> couriers) { this(rules, needReady, couriers, List.of()); }
        public AttendancePlan { Objects.requireNonNull(rules); couriers = List.copyOf(couriers); approaching = List.copyOf(approaching); }
    }
    public enum ContinuationOutcome { READY, AWAITING_STATION_PUBLICATION, MEAL_READY, PERMISSION_REVOKED, NO_SUCCESSOR, SUPPLY_NOT_READY }
    public record AttendanceContinuation(ContinuationOutcome outcome, Optional<StationSupplyOrder> order) {
        public AttendanceContinuation { Objects.requireNonNull(outcome); Objects.requireNonNull(order); }
    }
    public record ApproachRecovery(ActivityRouteRefusal refusal, Optional<SurfaceAnchor> alternative) {
        public ApproachRecovery { Objects.requireNonNull(refusal); Objects.requireNonNull(alternative); }
    }
    static Optional<ApproachRecovery> currentRecovery(Input input, HouseholdProductionJob job) {
        return input.approachRecovery().filter(value -> value.refusal().current(input.authority(), input.body(), job.movementOrder())
                && !arrived(input, job.target()));
    }
    public record Input(SettlementActivityState.Person expected, ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources,
            SettlementEconomyState economy, Optional<ProductionStationOwnerState> station, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival,
            Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction, Optional<HouseholdProductionJob> offer,
            Optional<ActorItemTransferStep> transfer, boolean unavailable, long tick,
            Optional<StationEquipmentOrigin> produced, Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected,
            Optional<AttendancePlan> attendancePlan, Optional<ApproachRecovery> approachRecovery,
            Optional<ActorContainerItemOrder> returnReceiver, Optional<ShipmentEndpoint> equipmentReceiver) {
        public Input(SettlementActivityState.Person expected, ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources,
                SettlementEconomyState economy, Optional<ProductionStationOwnerState> station, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival,
                Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction, Optional<HouseholdProductionJob> offer,
                Optional<ActorItemTransferStep> transfer, boolean unavailable, long tick,
                Optional<StationEquipmentOrigin> produced, Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected,
                Optional<AttendancePlan> attendancePlan, Optional<ApproachRecovery> approachRecovery, Optional<ActorContainerItemOrder> returnReceiver) {
            this(expected, authority, body, resources, economy, station, actuation, arrival, coldActor, coldAction, offer, transfer,
                    unavailable, tick, produced, equipment, equipmentAction, equipmentRejected, attendancePlan, approachRecovery, returnReceiver, Optional.empty());
        }
        public Input(SettlementActivityState.Person expected, ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources,
                SettlementEconomyState economy, Optional<ProductionStationOwnerState> station, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival,
                Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction, Optional<HouseholdProductionJob> offer,
                Optional<ActorItemTransferStep> transfer, boolean unavailable, long tick, Optional<StationEquipmentOrigin> produced,
                Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected,
                Optional<AttendancePlan> attendancePlan, Optional<ApproachRecovery> approachRecovery) {
            this(expected, authority, body, resources, economy, station, actuation, arrival, coldActor, coldAction, offer, transfer,
                    unavailable, tick, produced, equipment, equipmentAction, equipmentRejected, attendancePlan, approachRecovery, Optional.empty());
        }
        public Input(SettlementActivityState.Person expected, ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources,
                SettlementEconomyState economy, Optional<ProductionStationOwnerState> station, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival,
                Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction, Optional<HouseholdProductionJob> offer,
                Optional<ActorItemTransferStep> transfer, boolean unavailable, long tick, Optional<StationEquipmentOrigin> produced,
                Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected,
                Optional<AttendancePlan> attendancePlan) {
            this(expected, authority, body, resources, economy, station, actuation, arrival, coldActor, coldAction, offer,
                    transfer, unavailable, tick, produced, equipment, equipmentAction, equipmentRejected, attendancePlan, Optional.empty());
        }
        public Input(SettlementActivityState.Person expected, ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources,
                SettlementEconomyState economy, Optional<ProductionStationOwnerState> station, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival,
                Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction, Optional<HouseholdProductionJob> offer,
                Optional<ActorItemTransferStep> transfer, boolean unavailable, long tick,
                Optional<StationEquipmentOrigin> produced, Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected) {
            this(expected, authority, body, resources, economy, station, actuation, arrival, coldActor, coldAction, offer, transfer, unavailable, tick,
                    produced, equipment, equipmentAction, equipmentRejected, Optional.empty());
        }
        public Input(SettlementActivityState.Person expected, ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources,
                SettlementEconomyState economy, Optional<ProductionStationOwnerState> station, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival,
                Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction, Optional<HouseholdProductionJob> offer,
                Optional<ActorItemTransferStep> transfer, boolean unavailable, long tick) {
            this(expected, authority, body, resources, economy, station, actuation, arrival, coldActor, coldAction, offer, transfer, unavailable, tick, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        }
    }
    public static Optional<SettlementActivityState.Changed> review(SettlementActivityState state, Input input) {
        var actor = input.authority().owner().subject(); var person = state.people().get(actor);
        if (person == null || !person.equals(input.expected()) || !input.economy().owner().subject().equals(state.owner().subject())
                || !input.resources().owner().world().equals(state.owner().world()) || !input.resources().owner().subject().equals(state.owner().subject())
                || !input.authority().owner().world().equals(state.owner().world()) || input.tick() < 0) return Optional.empty();
        var job = person.production().orElse(null); var use = state.stock().filter(value -> value.resident().equals(actor)).orElse(null); var stock = input.resources();
        if (use != null && job != null) {
            var request = use.request();
            if (request instanceof ResourceStockChange.Release release && stock.accepted(release)) return changed(state, actor, person, Optional.empty());
            if (request instanceof ResourceStockColdChange.Transfer cold) {
                if (!stock.accepted(cold)) return Optional.empty();
                return changed(state, actor, person.withProduction(Optional.of(transferred(job, stock, input.tick()))), release(state, stock, use));
            }
            if (request instanceof ResourceStockChange.Transfer prepared) {
                var closed = Optional.ofNullable(stock.closed().get(state.owner())).filter(value -> value.observed().request().equals(prepared)).orElse(null);
                var unused = Optional.ofNullable(stock.unattempted().get(state.owner())).filter(value -> value.request().equals(prepared)).orElse(null);
                if (closed == null && unused == null) return Optional.empty();
                var next = closed != null && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED ? transferred(job, stock, input.tick())
                        : job.active(job.phase() == HouseholdProductionJob.Phase.TAKE ? HouseholdProductionJob.Phase.TO_SOURCE : HouseholdProductionJob.Phase.TO_DESTINATION, job.trip(), input.tick());
                return changed(state, actor, person.withProduction(Optional.of(next)), release(state, stock, use));
            }
            if (request instanceof ResourceStockChange.Borrow loan && stock.accepted(loan)) {
                if (!input.authority().permitsActuation(loan.activity().execution())) return changed(state, actor, person, release(state, stock, use));
                if (!arrived(input, job.target())) return changed(state, actor, person.withProduction(Optional.of(reapproach(job, input.tick()))), release(state, stock, use));
                if (input.actuation().isEmpty()) {
                    var cold = input.coldAction().filter(value -> value.access().equals(loan) && value.order().equals(job.interaction()) && value.target().equals(stock.owner())
                            && input.coldActor().equals(Optional.of(value.actor()))).orElse(null);
                    return cold == null ? changed(state, actor, person, release(state, stock, use))
                            : changed(state, actor, person, Optional.of(new SettlementActivityState.StockUse(actor, cold)));
                }
                if (input.unavailable()) {
                    var next = job.phase() == HouseholdProductionJob.Phase.TAKE
                            ? person.withProduction(Optional.of(job.refuelling().isPresent() ? job.refuelUnused(input.tick()) : job.clearing(input.tick())))
                            : job.phase() == HouseholdProductionJob.Phase.PLACE && job.materialTrip()
                                ? person.withProduction(Optional.of(job.waitingReturn(input.tick()))) : person;
                    return changed(state, actor, next, release(state, stock, use));
                }
                if (input.transfer().isEmpty() || !input.transfer().orElseThrow().observation().actuation().equals(input.actuation().orElseThrow())) return Optional.empty();
                var prepared = new ResourceStockChange.Transfer(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER,
                        stock.operationSequences().getOrDefault(new ResourceStockState.Requester(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                        loan, input.actuation().orElseThrow(), job.interaction(), input.transfer().orElseThrow());
                return changed(state, actor, person, Optional.of(new SettlementActivityState.StockUse(actor, prepared)));
            }
            return Optional.empty();
        }
        if (job == null) {
            var offered = input.offer().orElse(null);
            if (offered == null || person.meal().isPresent() || person.rest().isPresent() || input.attendancePlan().filter(AttendancePlan::needReady).isPresent() || !input.authority().alive() || input.authority().current().isPresent() || input.authority().pending().isPresent()
                    || !input.authority().continuations().isEmpty() || !input.economy().permissions().permits(ResidentWorkKind.PRODUCTION, actor)
                    || !offered.admission().target().equals(input.authority().owner()) || !offered.admission().operation().producer().equals(state.owner())
                    || offered.admission().expectedGeneration() != input.authority().generation() || offered.stage() != SettlementActivityState.Stage.ADMITTING
                    || !offered.returnTo().equals(input.body().body().location().supportingSurface()) || input.station().isEmpty()
                    || !input.station().orElseThrow().station().equals(offered.station())
                    || offered.awaitingSupply().isPresent() && (!input.station().orElseThrow().supply().equals(offered.awaitingSupply())
                        || input.attendancePlan().filter(plan -> attendanceReady(plan, input, input.station().orElseThrow())).isEmpty())
                    || offered.processing().isPresent() && input.station().orElseThrow().machine().operation()
                        .filter(value -> !value.transformed() || !value.equals(offered.operation()) || !offered.materials().isEmpty()).isPresent()
                        && input.attendancePlan().filter(plan -> input.station().orElseThrow().parkedOperation(plan.rules().production())
                            .filter(value -> value.samePlan(offered.operation()) && offered.output() instanceof HouseholdProductionJob.StationOutput).isPresent()).isEmpty()
                    || state.people().values().stream().flatMap(value -> value.production().stream()).filter(HouseholdProductionJob::occupiesStation)
                        .anyMatch(value -> value.station().id().equals(offered.station().id()))) return Optional.empty();
            return changed(state, actor, person.withProduction(Optional.of(offered)), state.stock());
        }
        var successor = input.authority().resumptionSuccessor(state.owner(), job.admission().successor());
        if (successor.isPresent() && job.maintenance().filter(value -> value.transport().request().isPresent()).isEmpty()
                && !(job.output() instanceof HouseholdProductionJob.EquipmentDelivery delivery && delivery.request().isPresent()))
            return changed(state, actor, person.withProduction(Optional.of(job.resumed(successor.orElseThrow(), input.tick()))), state.stock());
        if (job.stage() == SettlementActivityState.Stage.RELEASING) {
            if (job.release().filter(input.authority()::released).isPresent() || !input.authority().alive()) return changed(state, actor, person.withProduction(Optional.empty()), state.stock());
            return Optional.empty();
        }
        // A rejected Start clears the job at the station. Retire its exact
        // reservation through the equipment owner before releasing the worker.
        if (job.stage() == SettlementActivityState.Stage.CLEARING && job.maintenance()
                .filter(value -> value.delivered() && value.transport().reservation().isPresent()).isPresent())
            return ProductionMaintenanceReview.advance(job, input)
                    .map(next -> new SettlementActivityState.Changed(state.revision(), actor, person.withProduction(Optional.of(next)), state.stock()));
        if (job.maintenance().isPresent() && job.stage() == SettlementActivityState.Stage.ACTIVE) {
            var resumed = input.authority().current().filter(value -> value.controller().equals(state.owner())
                    && value.execution().activityOwnerId().equals(job.admission().successor().activityOwnerId())
                    && !value.execution().equals(job.admission().successor())).orElse(null);
            if (resumed != null) return changed(state, actor, person.withProduction(Optional.of(job.resumed(resumed, input.tick()))), state.stock());
            var next = job.maintenance().orElseThrow().delivered() ? ProductionMaintenanceReview.advance(job, input)
                    : ProductionEquipmentReview.advance(job, input, arrived(input, job.target()));
            if (next.isPresent()) return changed(state, actor, person.withProduction(next), state.stock());
            if (!job.maintenance().orElseThrow().delivered() || job.maintenance().orElseThrow().transport().request().isPresent()) return Optional.empty();
        }
        if (job.maintenance().isEmpty() && job.output() instanceof HouseholdProductionJob.EquipmentDelivery delivery && job.trip() == job.materials().size() && job.refuelling().isEmpty()
                && job.stage() == SettlementActivityState.Stage.ACTIVE) {
            var resumed = input.authority().current().filter(value -> value.controller().equals(state.owner())
                    && value.execution().activityOwnerId().equals(job.admission().successor().activityOwnerId())
                    && !value.execution().equals(job.admission().successor())).orElse(null);
            if (resumed != null) return changed(state, actor, person.withProduction(Optional.of(job.resumed(resumed, input.tick()))), state.stock());
            var next = ProductionEquipmentReview.advance(job, input, arrived(input, job.target()));
            if (next.isPresent()) return changed(state, actor, person.withProduction(next), state.stock());
            if (job.phase() != HouseholdProductionJob.Phase.WORK || delivery.reservation().isPresent()) return Optional.empty();
        }
        if (!input.authority().alive()) return changed(state, actor, person.withProduction(Optional.empty()), state.stock());
        var retained = job;
        var grant = input.authority().current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(retained.admission().successor().activityOwnerId())).orElse(null);
        if (job.stage() == SettlementActivityState.Stage.ADMITTING) {
            if (grant != null && input.authority().permitsActuation(grant.execution())) return changed(state, actor, person.withProduction(Optional.of(job.active(job.phase(), job.trip(), input.tick()))), state.stock());
            return Optional.empty();
        }
        if (grant == null || !input.authority().permitsActuation(grant.execution())) return Optional.empty();
        if (!grant.execution().equals(job.admission().successor())) return changed(state, actor, person.withProduction(Optional.of(job.resumed(grant, input.tick()))), state.stock());
        if (job.materialTrip() && !cargoCustodyCurrent(job, stock)) return Optional.empty();
        if (job.stage() == SettlementActivityState.Stage.CLEARING) {
            if (job.materialTrip() && !held(job, stock).isEmpty())
                return changed(state, actor, person.withProduction(Optional.of(job.waitingReturn(input.tick()))), state.stock());
            if (!arrived(input, job.returnTo()) && currentRecovery(input, job).isEmpty()) return Optional.empty();
            var request = new ResidentAuthorityChange.Release(input.authority().owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                    input.authority().acceptedSequences().getOrDefault(state.owner(), 0L) + 1), grant.execution().generation(), grant.execution());
            return changed(state, actor, person.withProduction(Optional.of(job.releasing(request, input.tick()))), state.stock());
        }
        if (job.phase() == HouseholdProductionJob.Phase.PARKING) {
            var machine = input.station().filter(value -> value.station().equals(retained.station())).orElse(null);
            if (machine != null && machine.pending().isEmpty() && machine.worker().filter(grant::equals).isEmpty())
                return releaseApproach(state, input, actor, person, job, grant);
            if (machine != null && machine.pending().isEmpty()
                    && machine.machine().operation().filter(value -> value.samePlan(retained.operation()) && value.transformed()).isPresent())
                return releaseApproach(state, input, actor, person, job, grant);
            return Optional.empty();
        }
        if (job.phase() == HouseholdProductionJob.Phase.WAITING_RETURN) {
            var carried = held(job, stock);
            if (carried.isEmpty()) return releaseApproach(state, input, actor, person, job, grant);
            var destination = input.returnReceiver().filter(order -> validReturn(job, stock, order, carried));
            return destination.flatMap(order -> changed(state, actor, person.withProduction(Optional.of(job.returningTo(order, input.tick()))), state.stock()));
        }
        if (job.materialTrip() && (job.phase() == HouseholdProductionJob.Phase.TO_DESTINATION || job.phase() == HouseholdProductionJob.Phase.PLACE)) {
            var carried = held(job, stock);
            var placement = job.phase() == HouseholdProductionJob.Phase.PLACE ? job.interaction() : job.movingMaterial();
            var portion = CargoTrip.material(placement);
            if (carried.isEmpty()) return releaseApproach(state, input, actor, person, job, grant);
            if (!carried.equals(portion.lotQuantities())) {
                if (!contained(job.originalPlacement(), carried)) return Optional.empty();
                return changed(state, actor, person.withProduction(Optional.of(job.revisePlacement(carried, input.tick()))), state.stock());
            }
        }
        var recovery = currentRecovery(input, job).orElse(null);
        if (recovery != null && job.maintenance().isEmpty()) {
            var alternative = recovery.alternative().filter(point -> !point.equals(retained.target()));
            if (job.materialTrip() && (job.phase() == HouseholdProductionJob.Phase.TO_SOURCE || job.phase() == HouseholdProductionJob.Phase.TO_DESTINATION)) {
                if (job.phase() == HouseholdProductionJob.Phase.TO_SOURCE && !held(job, stock).isEmpty())
                    return changed(state, actor, person.withProduction(Optional.of(job.active(HouseholdProductionJob.Phase.TO_DESTINATION, job.trip(), input.tick()))), state.stock());
                if (alternative.isPresent()) return changed(state, actor, person.withProduction(Optional.of(job.reapproachMaterial(alternative.orElseThrow(), input.tick()))), state.stock());
                if (job.phase() == HouseholdProductionJob.Phase.TO_SOURCE) return releaseApproach(state, input, actor, person, job, grant);
                return changed(state, actor, person.withProduction(Optional.of(job.waitingReturn(input.tick()))), state.stock());
            }
            if (job.phase() == HouseholdProductionJob.Phase.WORK && job.processing().isPresent()
                    && job.output() instanceof HouseholdProductionJob.StationOutput
                    && input.station().filter(value -> value.worker().filter(grant::equals).isPresent()
                        && value.machine().operation().filter(operation -> operation.samePlan(retained.operation())
                            && !operation.transformed() && !(operation.inputCustody() instanceof ProductionOperation.RepairInput)).isPresent()).isPresent())
                return changed(state, actor, person.withProduction(Optional.of(job.active(HouseholdProductionJob.Phase.PARKING, job.trip(), input.tick()))), state.stock());
            if ((job.phase() == HouseholdProductionJob.Phase.WORK || job.phase() == HouseholdProductionJob.Phase.WAITING_ORDER)
                    && job.output() instanceof HouseholdProductionJob.StationOutput && input.station().filter(value -> value.pending().isEmpty()
                        && value.machine().operation().filter(operation -> !operation.transformed()).isEmpty()).isPresent())
                return releaseApproach(state, input, actor, person, job, grant);
        }
        if (job.awaitingSupply().isPresent()) {
            var station = input.station().filter(value -> value.station().equals(retained.station())).orElse(null);
            var plan = input.attendancePlan().orElse(null);
            if (station == null || plan == null || !StationSupplyPlanning.promisedOrder(station, stock).equals(job.awaitingSupply()))
                return changed(state, actor, person.withProduction(Optional.of(job.clearing(input.tick()))), state.stock());
            if (!input.economy().permissions().permits(ResidentWorkKind.PRODUCTION, actor)
                    || !attendanceReady(plan, input, station, job.awaitingSupply().orElseThrow()))
                return changed(state, actor, person.withProduction(Optional.of(job.attendanceCompleted(input.tick()))), state.stock());
            // Whoever came to a loaded station sets it going first; a meal or a bed takes them away only from an idle wait.
            var leaves = plan.needReady() && arrived(input, job.station().workerStation())
                    ? changed(state, actor, person.withProduction(Optional.of(job.attendanceCompleted(input.tick()))), state.stock()) : Optional.<SettlementActivityState.Changed>empty();
            // Resource admission and station acknowledgement are independent
            // publications. Keep this exact backed appointment, but never bind
            // its material lots before the station has actually staged it.
            if (!station.supply().equals(job.awaitingSupply())) return leaves;
            int speed = StationSupplyPlanning.attendanceSpeed(plan.rules(), job.recipeId(), input.authority().profile().orElseThrow());
            if (!arrived(input, job.station().workerStation()) || station.pending().isPresent()
                    || station.machine().operation().filter(operation -> !operation.transformed()).isPresent()
                    || job.awaitingSupply().orElseThrow().maintenance().isPresent()) return leaves;
            var batch = StationSupplyPlanning.suppliedBatch(plan.rules().workCatalog(), plan.rules().production(), station, stock, speed,
                    input.tick(), plan.couriers());
            if (!stock.allocations().retains(station.owner(), job.outputId()))
                return changed(state, actor, person.withProduction(Optional.of(job.attendanceCompleted(input.tick()))), state.stock());
            if (batch.isEmpty()) return leaves;
            return changed(state, actor, person.withProduction(Optional.of(job.supplied(StationSupplyPlanning.bind(plan.rules().production(), station, stock,
                    job.admission().successor().activityOwnerId(), batch.orElseThrow()), input.tick()))), state.stock());
        }
        if (job.phase() == HouseholdProductionJob.Phase.WAITING_ORDER)
            return nextAttendance(state, actor, person, job, input);
        if (job.phase() == HouseholdProductionJob.Phase.WORK) {
            var machine = input.station().filter(value -> value.station().equals(retained.station())).map(ProductionStationOwnerState::machine).orElse(null);
            if (job.output() instanceof HouseholdProductionJob.StationOutput) {
                boolean complete = machine != null && (machine.operation().filter(value -> value.id().equals(retained.operation().id()) && value.transformed()).isPresent()
                        || machine.operation().isEmpty() && retained.operation().transformed()
                        || stock.resources().lots().containsKey(retained.operation().outputId())
                        || input.produced().filter(value -> value.operation().samePlan(retained.operation())).isPresent());
                if (complete && job.maintenance().isEmpty()) {
                    if (input.station().orElseThrow().pending().isPresent()) return Optional.empty();
                    return nextAttendance(state, actor, person, job, input);
                }
                if (!complete && machine != null && job.maintenance().isEmpty()
                        && machine.operation().filter(value -> value.id().equals(retained.operation().id())).isEmpty()
                        && input.station().orElseThrow().supply().filter(order -> order.output().equals(retained.outputId())).isEmpty()
                        && !stock.allocations().retains(input.station().orElseThrow().owner(), retained.outputId()))
                    return changed(state, actor, person.withProduction(Optional.of(job.clearing(input.tick()))), state.stock());
                return Optional.empty();
            }
            if (job.output() instanceof HouseholdProductionJob.Delivery && machine != null && machine.operation().filter(value -> value.id().equals(retained.operation().id()) && value.transformed()).isPresent())
                return changed(state, actor, person.withProduction(Optional.of(job.active(HouseholdProductionJob.Phase.TO_SOURCE, job.trip(), input.tick()))), state.stock());
            return Optional.empty();
        }
        if ((job.phase() == HouseholdProductionJob.Phase.TO_SOURCE || job.phase() == HouseholdProductionJob.Phase.TO_DESTINATION) && arrived(input, job.target()))
            return changed(state, actor, person.withProduction(Optional.of(job.active(job.phase() == HouseholdProductionJob.Phase.TO_SOURCE ? HouseholdProductionJob.Phase.TAKE
                    : HouseholdProductionJob.Phase.PLACE, job.trip(), input.tick()))), state.stock());
        if ((job.phase() == HouseholdProductionJob.Phase.TAKE || job.phase() == HouseholdProductionJob.Phase.PLACE) && !arrived(input, job.target()))
            return changed(state, actor, person.withProduction(Optional.of(reapproach(job, input.tick()))), state.stock());
        if ((job.phase() == HouseholdProductionJob.Phase.TAKE || job.phase() == HouseholdProductionJob.Phase.PLACE) && arrived(input, job.target()) && state.stock().isEmpty()
                && !stock.access().containsKey(state.owner()) && !stock.pending().containsKey(state.owner())
                && (input.actuation().isPresent() || input.coldActor().isPresent() && stock.sources().cold(job.interaction().containerEndpoint().containerId()))) {
            var interaction = job.interaction();
            var purpose = job.transports().stream().filter(trip -> trip.take().equals(interaction) || trip.place().equals(interaction))
                    .map(trip -> (ActorContainerItemOrder.Portion.Fungible) trip.place().portion())
                    .filter(portion -> portion.destinationCustody() instanceof ResourceCustody.Container container && !container.section().equals(ContainerSectionId.STOCK))
                    .map(portion -> new EconomicResourceUse(job.work() instanceof HouseholdProductionJob.AwaitingSupply waiting ? waiting.order().output() : job.operation().outputId(),
                            new CanonicalOwnerId(stock.owner().world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, job.station().id()),
                            (ResourceCustody.Container) portion.destinationCustody(), portion.itemKind())).findFirst();
            var loan = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_BORROW,
                    stock.accessSequences().getOrDefault(state.owner(), 0L) + 1), state.owner(), grant, purpose);
            return changed(state, actor, person, Optional.of(new SettlementActivityState.StockUse(actor, loan)));
        }
        return Optional.empty();
    }
    private static Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, Integer> held(HouseholdProductionJob job, ResourceStockState stock) {
        var planned = CargoTrip.material(job.originalPlacement());
        var account = stock.resources().accounts().get(planned.sourceAccountId());
        return account == null ? Map.of() : account.lotQuantities();
    }
    private static boolean cargoCustodyCurrent(HouseholdProductionJob job, ResourceStockState stock) {
        var planned = CargoTrip.material(job.originalPlacement());
        var account = stock.resources().accounts().get(planned.sourceAccountId());
        return account == null || account.custody().equals(planned.sourceCustody())
                && (!(account.custody() instanceof ResourceCustody.Actor)
                    || account.actorPresentation().equals(Optional.of(job.originalPlacement().actorSlot())));
    }
    private static boolean contained(ActorContainerItemOrder original, Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, Integer> carried) {
        var lots = CargoTrip.material(original).lotQuantities();
        return carried.entrySet().stream().allMatch(entry -> entry.getValue() > 0 && lots.getOrDefault(entry.getKey(), 0) >= entry.getValue());
    }
    private static boolean validReturn(HouseholdProductionJob job, ResourceStockState stock, ActorContainerItemOrder order,
            Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, Integer> carried) {
        var account = stock.resources().accounts().get(CargoTrip.material(job.originalPlacement()).sourceAccountId());
        if (account == null || !account.claimQuantities().isEmpty()
                || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer)
                || !contained(job.originalPlacement(), carried) || !portion.lotQuantities().equals(carried)
                || !stock.sources().containers().containsKey(order.containerEndpoint().containerId())) return false;
        try { job.returningTo(order, job.changedAt()); return true; }
        catch (IllegalArgumentException invalid) { return false; }
    }
    private static HouseholdProductionJob transferred(HouseholdProductionJob job, ResourceStockState stock, long tick) {
        if (job.phase() == HouseholdProductionJob.Phase.PLACE && job.materialTrip()) {
            if (!cargoCustodyCurrent(job, stock)) return job;
            var carried = held(job, stock);
            if (!carried.isEmpty()) {
                // The receipt belongs to the original operation. A legitimate
                // remaining part is planned only from actual current custody.
                return contained(job.originalPlacement(), carried) ? job.revisePlacement(carried, tick) : job;
            }
        }
        return job.transferred(tick);
    }

    private static Optional<SettlementActivityState.Changed> nextAttendance(SettlementActivityState state, io.farfrontier.palemirror.frontier.v3.api.SubjectId actor,
            SettlementActivityState.Person person, HouseholdProductionJob job, Input input) {
        var next = attendanceContinuation(input);
        if (next.order().isPresent())
            return changed(state, actor, person.withProduction(Optional.of(job.continuing(next.order().orElseThrow(), input.tick()))), state.stock());
        return changed(state, actor, person.withProduction(Optional.of(job.attendanceCompleted(input.tick()))), state.stock());
    }
    /** The same decision drives the transition and its diagnostic explanation.
     * A loaded delivery can support attendance without authorizing operation start. */
    public static AttendanceContinuation attendanceContinuation(Input input) {
        var plan = input.attendancePlan().orElse(null); var station = input.station().orElse(null);
        if (plan == null || station == null) return new AttendanceContinuation(ContinuationOutcome.NO_SUCCESSOR, Optional.empty());
        if (plan.needReady()) return new AttendanceContinuation(ContinuationOutcome.MEAL_READY, Optional.empty());
        if (!input.economy().permissions().permits(ResidentWorkKind.PRODUCTION, input.authority().owner().subject()))
            return new AttendanceContinuation(ContinuationOutcome.PERMISSION_REVOKED, Optional.empty());
        var order = StationSupplyPlanning.promisedOrder(station, input.resources()).orElse(null);
        if (order == null || order.maintenance().isPresent()) return new AttendanceContinuation(ContinuationOutcome.NO_SUCCESSOR, Optional.empty());
        if (!attendanceReady(plan, input, station, order)) return new AttendanceContinuation(ContinuationOutcome.SUPPLY_NOT_READY, Optional.empty());
        return new AttendanceContinuation(station.supply().equals(Optional.of(order)) ? ContinuationOutcome.READY
                : ContinuationOutcome.AWAITING_STATION_PUBLICATION, Optional.of(order));
    }
    private static boolean attendanceReady(AttendancePlan plan, Input input, ProductionStationOwnerState station) {
        return station.supply().filter(order -> attendanceReady(plan, input, station, order)).isPresent();
    }
    private static boolean attendanceReady(AttendancePlan plan, Input input, ProductionStationOwnerState station, StationSupplyOrder order) {
        var rules = plan.rules();
        if (order.maintenance().isPresent() || rules.production().require(order.recipe()).processingMode() != ProductionRecipe.ProcessingMode.ATTENDED) return false;
        int speed = StationSupplyPlanning.attendanceSpeed(rules, order.recipe(), input.authority().profile().orElseThrow());
        return StationSupplyPlanning.promisedOrder(station, input.resources()).equals(Optional.of(order))
                && StationSupplyPlanning.approachOrderAt(rules, station, input.resources(), List.of(), speed, input.tick(),
                        plan.couriers(), plan.approaching(), order).isPresent();
    }
    private static HouseholdProductionJob reapproach(HouseholdProductionJob job, long tick) {
        return job.active(job.phase() == HouseholdProductionJob.Phase.TAKE ? HouseholdProductionJob.Phase.TO_SOURCE : HouseholdProductionJob.Phase.TO_DESTINATION, job.trip(), tick);
    }
    private static Optional<SettlementActivityState.Changed> releaseApproach(SettlementActivityState state, Input input,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId actor, SettlementActivityState.Person person, HouseholdProductionJob job,
            ResidentAuthorityState.Grant grant) {
        var request = new ResidentAuthorityChange.Release(input.authority().owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                input.authority().acceptedSequences().getOrDefault(state.owner(), 0L) + 1), grant.execution().generation(), grant.execution());
        return changed(state, actor, person.withProduction(Optional.of(job.releasing(request, input.tick()))), state.stock());
    }
    private static boolean arrived(Input input, SurfaceAnchor target) {
        if (!input.body().body().owner().world().equals(input.authority().owner().world()) || !input.body().body().owner().subject().equals(input.authority().owner().subject())
                || input.body().travel().isPresent() || !input.body().body().location().supportingSurface().equals(target)) return false;
        return input.body().body().recovery().current().containsKey(ActorBodyId.recoveryBindingId(input.authority().owner().subject()))
                ? input.arrival().filter(value -> value.matches(input.body(), input.authority(), target)).isPresent() : input.coldActor().filter(value -> value.state().equals(input.body())).isPresent();
    }
    private static Optional<SettlementActivityState.StockUse> release(SettlementActivityState state, ResourceStockState stock, SettlementActivityState.StockUse use) {
        return Optional.of(new SettlementActivityState.StockUse(use.resident(), new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE,
                use.access().operation().sequence() + 1), use.access())));
    }
    private static Optional<SettlementActivityState.Changed> changed(SettlementActivityState state, io.farfrontier.palemirror.frontier.v3.api.SubjectId actor,
            SettlementActivityState.Person person, Optional<SettlementActivityState.StockUse> use) { return Optional.of(new SettlementActivityState.Changed(state.revision(), actor, person, use)); }
}
