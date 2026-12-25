package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

final class SettlementFields {
    private final SettlementFoundation state;
    private final SettlementOpening opening;
    private final SettlementAdmission owners;
    private final SettlementTimber forest;
    private final TurnQueue queue;
    private final List<TurnQueue.Wake> turns;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    private final TurnQueue.Delivery changed;
    private CultivationOwnerState owner;
    private int index;
    private boolean selecting;

    SettlementFields(SettlementOpening opening, SettlementAdmission owners, SettlementTimber forest,
            TurnQueue queue, List<TurnQueue.Wake> turns, TurnQueue.Delivery changed) {
        this.opening = opening;
        this.state = opening.state;
        this.owners = owners;
        this.forest = forest;
        this.queue = queue;
        this.turns = turns;
        this.changed = changed;
        owner = state.cultivation;
    }

    CultivationOwnerState state() { return owner; }
    Map<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region,
            io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain> surveys() {
        return forest.land().surveys();
    }

    void startGrowthClock() {
        long cadence = state.world.ruleset().cadence().resourceGrowthStageInterval();
        var due = Math.addExact(owner.plantTick(), cadence);
        queue.post(due, TurnQueue.Lane.INPUT, "cultivation/growth", () -> {
            turns.add(queue.dispatch());
            var next = CultivationGrowth.advance(state.world, owner, queue.dispatch().tick(), surveys());
            if (next.isPresent()) {
                var event = next.orElseThrow();
                publish(event);
                if (!event.cells().isEmpty()) {
                    audit.add(Map.of("tick", event.tick(), "growth", event.cells().size(), "revision", owner.revision()));
                    changed.run();
                }
            }
            startGrowthClock();
        });
    }

    void observeDetachedColumns() {
        for (var cycle : owner.fields().cycles().values()) {
            var site = cycle.siteId();
            for (var column : cycle.layout().occupiedChunks()) {
                var source = owner.surfaces().getOrDefault(site, CultivationSurface.empty(cycle));
                if (!source.needsObservation(cycle, column) || owner.jobs().values().stream().filter(job -> job.site().equals(site))
                        .flatMap(job -> job.work().stream()).anyMatch(work -> ResourceFieldPhysicalSurface.chunkOf(work.cell()).equals(column)
                                && (work.execution().isPresent() || work.progress().running()))) continue;
                // The land planner just surveyed the new cells. A captured cell still holds its
                // saved image: later biological time belongs to the owner.
                var observed = new HashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.CellState>();
                cycle.layout().cellsIn(column).forEach(cell -> {
                    var now = cycle.cell(cell.id());
                    var kept = source.saved().get(cell.id());
                    observed.put(cell.id(), kept == null ? now : new ResourceFieldCycle.CellState(kept.soil(), kept.crop(), kept.growthStage(),
                            now.accounted(), now.yielded(), now.workAccessBlocked()));
                });
                publish(CultivationOwnerState.SurfaceCaptured.from(owner, site, column, observed));
            }
        }
    }

    void publish(CultivationOwnerState.Change change) {
        var next = change.apply(owner);
        if (owner.fields() != next.fields()) state.publishCrops(next, forest.land(), queue.dispatch().tick());
        owner = next;
        opening.waits.published(queue);
    }
    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ResourceFieldLayout> layouts() {
        var layouts = new HashMap<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ResourceFieldLayout>();
        owner.fields().cycles().forEach((id, cycle) -> layouts.put(id, cycle.layout()));
        return Map.copyOf(layouts);
    }

    private FieldDevelopmentLand.Input capture() {
        var land = forest.land();
        return FieldDevelopmentLand.Input.owned(state.geography(), owner.fields(), land.rights(), layouts(), land.surveys());
    }

    void review() {
        turns.add(queue.dispatch());
        long now = queue.dispatch().tick();
        if (selecting || now < owner.nextReviewTick() || owner.pending().isPresent()) return;
        var rules = state.world.ruleset();
        var crops = rules.fields().cultivationCrops();
        if (crops.isEmpty() || owners.economy().production().isEmpty()) return;
        var crop = crops.get(Math.floorMod(index++, crops.size()));
        var definition = rules.workCatalog().require(crop.resourceKind(), WorkOperation.HARVEST);
        var labour = state.people.stream().filter(person -> person.capability(definition.capability()) > 0).toList();
        var stores = SettlementManufacturing.storageContacts(state.home, state.storage, owners.stock(), crop.resourceKind());
        if (stores.isEmpty()) return;
        var food = HouseholdFoodDemand.calculate(rules, state.people, opening.population.view(), owners.stock(), now);
        var production = owners.economy().production().orElseThrow();
        var missing = OwnedCropDemand.read(rules, food, production.shortfalls(), production.supply());
        var preparation = new CultivationLandPlanning(capture(), owner, crop, missing.getOrDefault(crop, 0L),
                OwnedCropDemand.consumption(rules, food, production.supply()).get(crop), labour,
                SettlementDailySchedule.from(rules.residentLife()), stores);
        selecting = true;
        advance(preparation, owner.fields(), now);
    }

    private void advance(CultivationLandPlanning preparation, ResourceSiteState predecessor, long now) {
        queue.resume("cultivation/selection", () -> {
            turns.add(queue.dispatch());
            long at = queue.dispatch().tick();
            var answer = preparation.advance(128);
            if (answer.isEmpty()) {
                advance(preparation, predecessor, at);
                return;
            }
            var result = answer.orElseThrow();
            var advice = result.observation();
            audit.add(Map.of("tick", at, "kind", advice.crop(), "uncovered", advice.missingOutput(),
                    "parcels", advice.surveyedCells(), "candidates", advice.candidateCells(), "outcome", advice.outcome(),
                    "needsSurvey", advice.needsProspecting(), "proposed", advice.sowCells()));
            if (result.request().isEmpty() && CultivationOwnerState.sameLand(result.fields(), owner.fields())) {
                selecting = false;
                return;
            }
            queue.post(at + 1, TurnQueue.Lane.PUBLISH, "cultivation/validate", () -> {
                turns.add(queue.dispatch());
                selecting = false;
                boolean valid = preparation.current(capture());
                boolean overlap = valid && owner.jobs().values().stream().anyMatch(job ->
                        !predecessor.cycle(job.site()).layout().equals(result.fields().cycle(job.site()).layout()));
                if (!valid || overlap) {
                    audit.add(Map.of("tick", queue.dispatch().tick(), "kind", advice.crop(), "retry",
                            overlap ? "ACTIVE_LAYOUT" : "STALE_SURVEY_OR_RIGHTS",
                            "spatialRevision", state.geography().navigationGeometry().revision()));
                    queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "cultivation/retry", this::review);
                    return;
                }
                var next = queue.dispatch().tick() + state.world.ruleset().cadence().strategicReviewInterval();
                publish(result.request().map(request -> owner.propose(predecessor, result.fields(), request, next))
                        .orElseGet(() -> owner.select(predecessor, result.fields(), next)));
                result.request().ifPresentOrElse(this::admit, changed);
            });
        });
    }

    private void admit(LandUseOwnerState.Admit request) {
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "land/cultivation", () -> {
            turns.add(queue.dispatch());
            var prior = forest.land();
            var publication = request.apply(prior);
            forest.publishLand(prior, publication);
            queue.post(queue.dispatch().tick(), TurnQueue.Lane.RECEIPT, "cultivation/land", () -> {
                turns.add(queue.dispatch());
                publish(owner.landAnswered(true, publication));
                audit.add(Map.of("tick", queue.dispatch().tick(), "declarations", owner.fields().declarations().size(),
                        "grants", owner.grants().size(), "revision", owner.revision()));
                observeDetachedColumns();
                changed.run();
            });
        });
    }
}
