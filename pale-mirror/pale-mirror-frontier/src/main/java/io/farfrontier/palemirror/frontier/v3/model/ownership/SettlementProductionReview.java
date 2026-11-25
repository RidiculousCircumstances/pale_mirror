package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** One household producer step. Transport uses the same short stock loan as
 * meals; waiting for a machine never retains inventory access or a thread. */
public final class SettlementProductionReview {
    private SettlementProductionReview() { }
    public record AttendancePlan(FrontierRuleset rules, Optional<ProductionOperation.Id> preparingSuccessor, boolean mealReady, boolean mealPreparing) {
        public AttendancePlan(FrontierRuleset rules, Optional<ProductionOperation.Id> preparingSuccessor, boolean mealReady) { this(rules, preparingSuccessor, mealReady, false); }
        public AttendancePlan { Objects.requireNonNull(rules); Objects.requireNonNull(preparingSuccessor); }
    }
    public record Input(SettlementActivityState.Person expected, ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources,
            SettlementEconomyState economy, Optional<ProductionStationOwnerState> station, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival,
            Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction, Optional<HouseholdProductionJob> offer,
            Optional<ActorItemTransferStep> transfer, boolean unavailable, long tick, Optional<HouseholdProductionJob.Trip> refuel,
            Optional<StationEquipmentOrigin> produced, Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected,
            Optional<AttendancePlan> attendancePlan) {
        public Input(SettlementActivityState.Person expected, ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources,
                SettlementEconomyState economy, Optional<ProductionStationOwnerState> station, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival,
                Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction, Optional<HouseholdProductionJob> offer,
                Optional<ActorItemTransferStep> transfer, boolean unavailable, long tick, Optional<HouseholdProductionJob.Trip> refuel,
                Optional<StationEquipmentOrigin> produced, Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected) {
            this(expected, authority, body, resources, economy, station, actuation, arrival, coldActor, coldAction, offer, transfer, unavailable, tick, refuel,
                    produced, equipment, equipmentAction, equipmentRejected, Optional.empty());
        }
        public Input(SettlementActivityState.Person expected, ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources,
                SettlementEconomyState economy, Optional<ProductionStationOwnerState> station, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival,
                Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction, Optional<HouseholdProductionJob> offer,
                Optional<ActorItemTransferStep> transfer, boolean unavailable, long tick, Optional<HouseholdProductionJob.Trip> refuel) {
            this(expected, authority, body, resources, economy, station, actuation, arrival, coldActor, coldAction, offer, transfer, unavailable, tick, refuel, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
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
                return changed(state, actor, person.withProduction(Optional.of(job.transferred(input.tick()))), release(state, stock, use));
            }
            if (request instanceof ResourceStockChange.Transfer prepared) {
                var closed = Optional.ofNullable(stock.closed().get(state.owner())).filter(value -> value.observed().request().equals(prepared)).orElse(null);
                var unused = Optional.ofNullable(stock.unattempted().get(state.owner())).filter(value -> value.request().equals(prepared)).orElse(null);
                if (closed == null && unused == null) return Optional.empty();
                var next = closed != null && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED ? job.transferred(input.tick())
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
                    var next = job.phase() == HouseholdProductionJob.Phase.TAKE ? person.withProduction(Optional.of(job.refuelling().isPresent() ? job.refuelUnused(input.tick()) : job.clearing(input.tick()))) : person;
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
            if (offered == null || person.meal().isPresent() || !input.authority().alive() || input.authority().current().isPresent() || input.authority().pending().isPresent()
                    || !input.authority().continuations().isEmpty() || !input.economy().permissions().permits(ResidentWorkKind.PRODUCTION, actor)
                    || !offered.admission().target().equals(input.authority().owner()) || !offered.admission().operation().producer().equals(state.owner())
                    || offered.admission().expectedGeneration() != input.authority().generation() || offered.stage() != SettlementActivityState.Stage.ADMITTING
                    || !offered.returnTo().equals(input.body().body().location().supportingSurface()) || input.station().isEmpty()
                    || !input.station().orElseThrow().station().equals(offered.station())
                    || offered.awaitingSupply().isPresent() && (!input.station().orElseThrow().supply().equals(offered.awaitingSupply())
                        || input.attendancePlan().filter(plan -> StationSupplyPlanning.approachable(plan.rules(), input.station().orElseThrow())).isEmpty())
                    || offered.processing().isPresent() && input.station().orElseThrow().machine().operation()
                        .filter(value -> !value.transformed() || !value.equals(offered.operation()) || !offered.materials().isEmpty()).isPresent()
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
        if (job.stage() == SettlementActivityState.Stage.CLEARING) {
            if (!arrived(input, job.returnTo())) return Optional.empty();
            var request = new ResidentAuthorityChange.Release(input.authority().owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                    input.authority().acceptedSequences().getOrDefault(state.owner(), 0L) + 1), grant.execution().generation(), grant.execution());
            return changed(state, actor, person.withProduction(Optional.of(job.releasing(request, input.tick()))), state.stock());
        }
        if (job.awaitingSupply().isPresent()) {
            var station = input.station().filter(value -> value.station().equals(retained.station())).orElse(null);
            var plan = input.attendancePlan().orElse(null);
            if (station == null || plan == null || !station.supply().equals(job.awaitingSupply()))
                return changed(state, actor, person.withProduction(Optional.of(job.clearing(input.tick()))), state.stock());
            if (plan.mealReady() && arrived(input, job.station().workerStation()))
                return changed(state, actor, person.withProduction(Optional.of(job.attendanceCompleted(input.tick()))), state.stock());
            int speed = ResidentWorkStatistics.speedPermille(input.authority().profile().orElseThrow(),
                    plan.rules().workCatalog().require(plan.rules().production().require(job.recipeId()).product().itemKind(), WorkOperation.PRODUCE), plan.rules().workCatalog());
            if (!arrived(input, job.station().workerStation()) || !StationSupplyPlanning.ready(plan.rules(), station, stock, List.of(), speed, input.tick())) return Optional.empty();
            return changed(state, actor, person.withProduction(Optional.of(job.supplied(StationSupplyPlanning.bind(plan.rules(), station, stock,
                    job.admission().successor().activityOwnerId()), input.tick()))), state.stock());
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
                return Optional.empty();
            }
            if (machine != null && machine.operation().filter(value -> value.id().equals(retained.operation().id()) && !value.transformed() && !value.complete()).isPresent()
                    && machine.burnRemaining(input.tick()) == 0 && input.station().orElseThrow().pending().isEmpty()
                    && input.refuel().isPresent() && state.stock().isEmpty() && !stock.access().containsKey(state.owner()) && !stock.pending().containsKey(state.owner()))
                try {
                    var take = input.refuel().orElseThrow().take(); var portion = (ActorContainerItemOrder.Portion.Fungible) take.portion();
                    var source = stock.resources().accounts().get(portion.sourceAccountId());
                    if (source == null || !source.custody().equals(portion.sourceCustody()) || portion.lotQuantities().keySet().stream().anyMatch(id -> {
                        var lot = stock.resources().lots().get(id); return lot == null || !lot.economicOwnerId().equals(state.owner().subject()) || !lot.itemKind().equals(portion.itemKind());
                    }) || !FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(), new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(), portion.lotQuantities()))) return Optional.empty();
                    return changed(state, actor, person.withProduction(Optional.of(job.refuel(input.refuel().orElseThrow(), input.tick()))), state.stock());
                } catch (IllegalArgumentException changed) { return Optional.empty(); }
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
    private static Optional<SettlementActivityState.Changed> nextAttendance(SettlementActivityState state, io.farfrontier.palemirror.frontier.v3.api.SubjectId actor,
            SettlementActivityState.Person person, HouseholdProductionJob job, Input input) {
        var plan = input.attendancePlan().orElse(null); var station = input.station().orElse(null);
        if (plan != null && !plan.mealReady() && input.economy().permissions().permits(ResidentWorkKind.PRODUCTION, actor) && station != null) {
            if (StationSupplyPlanning.approachable(plan.rules(), station))
                return changed(state, actor, person.withProduction(Optional.of(job.continuing(station.supply().orElseThrow(), input.tick()))), state.stock());
            if (plan.preparingSuccessor().filter(job.operation().id()::equals).isPresent())
                return job.phase() == HouseholdProductionJob.Phase.WAITING_ORDER ? Optional.empty()
                        : changed(state, actor, person.withProduction(Optional.of(job.waitingForOrder(input.tick()))), state.stock());
        }
        return changed(state, actor, person.withProduction(Optional.of(job.attendanceCompleted(input.tick()))), state.stock());
    }
    private static HouseholdProductionJob reapproach(HouseholdProductionJob job, long tick) {
        return job.active(job.phase() == HouseholdProductionJob.Phase.TAKE ? HouseholdProductionJob.Phase.TO_SOURCE : HouseholdProductionJob.Phase.TO_DESTINATION, job.trip(), tick);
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
