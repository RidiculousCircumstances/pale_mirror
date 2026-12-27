package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** One worker's station appointment, retained by the household activity owner. */
final class SettlementCraft extends SettlementWork {
    private final SettlementWorkshops host;
    private boolean posted;

    SettlementCraft(SettlementWorkshops host, SubjectId resident) {
        super(host.queue, host.opening, host.owners, host.turns, host.audit);
        this.host = host;
        actor = resident;
        bindTool();
    }

    private Optional<HouseholdProductionJob> appointment() { return opening.population.view().people().get(actor).production(); }
    private HouseholdProductionJob job() { return appointment().orElseThrow(); }
    private ProductionStationOwnerState station() { return opening.stations.get(job().station().id()); }
    private void bindTool() {
        implement = appointment().flatMap(HouseholdProductionJob::maintenance).map(ignored -> job().outputId()).orElse(null);
    }
    private Optional<ExactEquipmentState> target() { return Optional.ofNullable(implement).map(opening.tools::get); }
    private Optional<SettlementActivityState.StockUse> stockUse() {
        return opening.population.view().stock().filter(value -> value.resident().equals(actor));
    }

    @Override String scope() { return "production/" + actor.value(); }
    @Override CanonicalOwnerId controller() { return opening.population.view().owner(); }
    @Override Optional<SurfaceAnchor> goal() { return appointment().map(HouseholdProductionJob::target); }
    @Override Optional<MovementOrder> movementOrder() { return appointment().map(HouseholdProductionJob::movementOrder); }
    @Override Optional<ShipmentEndpoint> toolSource() { return Optional.empty(); }
    @Override Optional<ResidentAuthorityState.Grant> grant() {
        return person().current().filter(active -> appointment().filter(job -> active.execution().equals(job.admission().successor())).isPresent()
                && person().permitsActuation(active.execution()));
    }
    @Override boolean openStock() { return stockUse().isPresent(); }
    @Override List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry) {
        var known = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, opening.state.home, job().returnTo()));
        known.addAll(PedestrianLocalDeparture.interiorPassages(geometry, opening.state.home, job().station().workerStation()));
        job().maintenance().ifPresent(visit -> {
            known.addAll(ShipmentEndpointComposition.passages(geometry, visit.transport().source()));
            known.addAll(ShipmentEndpointComposition.passages(geometry, visit.transport().destination()));
        });
        return known;
    }

    @Override void wake(String reason) {
        if (posted) return;
        posted = true;
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, reason, () -> {
            posted = false;
            advance();
        });
    }

    private Optional<ExactEquipmentChange> equipmentAction(HouseholdProductionJob job) {
        var visit = job.maintenance().orElse(null);
        if (visit == null || target().isEmpty()) return Optional.empty();
        var tool = item();
        if (visit.transport().request().isPresent() || tool.nativePending() || tool.maintenance().isPresent() || tool.reservation().isEmpty())
            return Optional.empty();
        if (!visit.delivered()) {
            boolean taking = job.phase() == HouseholdProductionJob.Phase.TAKE;
            if (!taking && job.phase() != HouseholdProductionJob.Phase.PLACE || body().travel().isPresent()
                    || !body().body().location().supportingSurface().equals(job.target()) || visit.transport().reservation().isEmpty()) return Optional.empty();
            var endpoint = taking ? visit.transport().source() : visit.transport().destination();
            var id = endpoint.containerId();
            var exact = image(id);
            return grant().flatMap(active -> ColdEquipmentUse.plan(owners.stock(), tool, visit.transport().reservation().orElseThrow(), active,
                    endpoint, taking, body(), vacancy(), opening.port(id).container(), capacity(id, exact), exact));
        }
        var operation = station().machine().operation().filter(value -> value.complete() && !value.transformed() && value.samePlan(job.operation())
                && value.inputCustody().maintenanceTarget().equals(tool.currentItem())).orElse(null);
        if (operation == null) return Optional.empty();
        var rules = opening.state.world.ruleset();
        var before = tool.item();
        var after = ProductionIndividualResult.resolve(rules.production().require(operation.recipeId()), rules.tools(), before.id(), before.economicOwnerId(),
                new InventoryCustody.ContainerSlot(station().station().containerId(), station().station().outputSlot()), tool.currentItem());
        return Optional.of(new EquipmentMaintenance.Prepared(tool.owner(), new OwnerOperationId(controller(),
                OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_PREPARE, tool.acceptedSequences().getOrDefault(controller(), 0L) + 1),
                tool.revision(), tool.reservation().orElseThrow(), station().station(), operation, after));
    }

    /** Applies one household transition, or the initial offer. */
    boolean review(Optional<HouseholdProductionJob> offer) {
        long now = queue.dispatch().tick();
        var household = opening.population.view();
        var home = household.people().get(actor);
        var job = home.production();
        var location = job.or(() -> offer).orElseThrow().station().id();
        var witness = body().travel().isEmpty() ? Optional.of(new ResourceStockColdChange.Actor(body(), vacancy()))
                : Optional.<ResourceStockColdChange.Actor>empty();
        var loan = stockUse().map(SettlementActivityState.StockUse::request).filter(ResourceStockChange.Borrow.class::isInstance)
                .map(ResourceStockChange.Borrow.class::cast).filter(owners.stock()::accepted);
        var cold = loan.isEmpty() ? Optional.<ResourceStockColdChange.Transfer>empty() : transfer(job.orElseThrow().interaction(), loan);
        var input = new SettlementProductionReview.Input(home, person(), body(), owners.stock(), owners.economy(),
                Optional.of(opening.stations.get(location)), Optional.empty(), Optional.empty(), witness, cold, offer, Optional.empty(), false, now,
                Optional.empty(), offer.isPresent() ? Optional.empty() : target(), job.flatMap(this::equipmentAction), Optional.empty(),
                Optional.of(new SettlementProductionReview.AttendancePlan(opening.state.world.ruleset(), job.filter(value -> SettlementProductionReview.mealBoundary(value, Optional.of(opening.stations.get(location))))
                                .isPresent() && host.mealReady(actor)
                                || OrdinaryWorkReadiness.needsRest(opening.state.world.ruleset(), household, person().profile().orElseThrow(), now),
                        opening.arrivedSupplies(), opening.approachingSupplies(now))), Optional.empty());
        var event = SettlementProductionReview.review(household, input);
        if (event.isEmpty()) return false;
        opening.population.settle(event.orElseThrow());
        bindTool();
        audit.add(Map.of("tick", now, "producer", actor.value(), "station", location.value(),
                "stage", appointment().map(value -> value.stage().name() + "/" + value.phase().name()).orElse("RETIRED")));
        host.published();
        return true;
    }

    Optional<ProductionStationReview.Attendance> attendance() {
        var job = appointment().orElse(null);
        if (job == null || person().profile().isEmpty()) return Optional.empty();
        int rested = StationSupplyPlanning.attendanceSpeed(opening.state.world.ruleset(), job.recipeId(), person().profile().orElseThrow());
        if (rested < 1) return Optional.empty();
        int speed = ResidentWorkStatistics.slowed(rested, OrdinaryWorkReadiness.fitnessPermille(opening.state.world.ruleset(), opening.population.view(), actor, queue.dispatch().tick()));
        return Optional.of(new ProductionStationReview.Attendance(person(), body(), body().travel().isEmpty()
                && body().body().location().supportingSurface().equals(job.station().workerStation()), speed));
    }

    void advance() {
        turns.add(queue.dispatch());
        long now = queue.dispatch().tick();
        if (body().travel().isPresent()) return;
        if (appointment().isEmpty()) {
            host.retired(this);
            return;
        }
        var job = job();
        var request = stockUse().map(SettlementActivityState.StockUse::request).filter(change -> !owners.stock().accepted(change));
        if (request.isPresent()) {
            owners.transfer(request.orElseThrow(), now);
            wake(scope() + "/stock");
            return;
        }
        if (job.stage() == SettlementActivityState.Stage.ADMITTING && grant().isEmpty()) {
            if (!admits(job.admission())) {
                var household = opening.population.view();
                opening.population.settle(new SettlementActivityState.Changed(household.revision(), actor,
                        household.people().get(actor).withProduction(Optional.empty()), household.stock()));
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
        var command = job.maintenance().flatMap(visit -> visit.transport().request());
        if (command.filter(change -> !item().lastAccepted().equals(Optional.of(change)) && !item().coldUse().accepted(change)).isPresent()) {
            deliver(command.orElseThrow());
            host.published();
            return;
        }
        if (review(Optional.empty())) {
            wake(scope() + "/review");
            return;
        }
        if (grant().isEmpty()) return;
        if (!body().body().location().supportingSurface().equals(job.target())) {
            travel();
            return;
        }
        var worker = grant().orElseThrow();
        var station = station();
        if (job.stage() != SettlementActivityState.Stage.ACTIVE || job.processing().isEmpty()) return;
        if (job.phase() == HouseholdProductionJob.Phase.PARKING) {
            if (station.canPark(worker, job.operation())) host.apply(station, station.parked(worker, job.operation(), now), "PARKED");
            return;
        }
        if (job.phase() != HouseholdProductionJob.Phase.WORK || job.operation().transformed() || stockUse().isPresent()) return;
        var prior = station.machine().operation().orElse(null);
        if (prior != null && prior.id().equals(job.operation().id()) && station.worker().filter(worker::equals).isPresent()) return;
        if (job.maintenance().isPresent() && !ProductionMaintenanceReview.canStart(job, station, owners.stock(), owners.economy().permissions())) return;
        if (prior != null && prior.samePlan(job.operation())) {
            host.apply(station, station.resumed(opening.state.world.ruleset().production(), job.operation(), worker,
                    OptionalLong.of(station.revision()), now), "RESUMED");
            return;
        }
        ProductionStationReview.attendedStart(station, owners.stock(), opening.state.world.ruleset().production(), job.operation(), worker, now)
                .ifPresent(change -> host.apply(station, change, "STARTED"));
    }
}
