package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class SettlementRun {
    private SettlementRun() { }

    static int execute(String action, Map<String, String> options, ScenarioRun.Scenario scenario, PrintStream out) throws IOException {
        var validate = action.equals("validate");
        var legal = validate ? Set.of("scenario", "foundation") : Set.of("scenario", "foundation", "out", "days", "ticks", "mode", "journal");
        if (!legal.containsAll(options.keySet()) || !options.containsKey("foundation"))
            throw new IllegalArgumentException("settlement requires --scenario and --foundation");
        var state = SettlementPackage.open(Path.of(options.get("foundation")));
        var rules = state.world.ruleset();
        if (!rules.id().equals(scenario.rules()) || state.world.seed() != scenario.seed()
                || scenario.startTick() != 0 || scenario.resident() != -1 || scenario.settlement() != 0)
            throw new IllegalArgumentException("different settlement, opening time, rules or seed");
        var summary = state.declaration();
        if (validate) {
            out.println(ScenarioRun.JSON.toJson(summary));
            return 0;
        }
        if (!action.equals("run") || !options.containsKey("out")
                || options.containsKey("days") == options.containsKey("ticks"))
            throw new IllegalArgumentException("run settlement expects --out and one interval");
        if (!options.getOrDefault("mode", "tick").equals("tick"))
            throw new UnsupportedOperationException("settlement requires tick until the full readiness proof");
        var interval = options.containsKey("days")
                ? Math.multiplyExact(rules.residentLife().dayTicks(), Long.parseLong(options.get("days")))
                : Long.parseLong(options.get("ticks"));
        if (interval < 1 || interval > 100_000_000L) throw new IllegalArgumentException("invalid interval");
        var target = Path.of(options.get("out")).toAbsolutePath().normalize();
        ScenarioRun.createOutput(target);
        Files.write(target.resolve("opening.json"), SettlementPackage.encode(summary), StandardOpenOption.CREATE_NEW);
        var owners = new SettlementAdmission(state.economy, state.stock);
        var opening = new SettlementOpening(state, owners.book());
        var queue = new TurnQueue(0, 1024);
        var turns = new ArrayList<TurnQueue.Wake>();
        var report = new TreeMap<String, Object>();
        report.put("transport", "one tick per preparation slice, server latency unverified");
        report.put("turns", turns);
        var allocations = new ArrayList<Map<String, Object>>();
        report.put("allocations", allocations);
        var decisions = new ArrayList<Map<String, Object>>();
        report.put("decisions", decisions);
        var council = new Object() {
            SettlementTimber forest;
            SettlementFields fields;
            SettlementMining mines;
            SettlementCut felling;
            SettlementDig extraction;
            SettlementSowing sowing;
            boolean reviewing;
            boolean updated;
            Runnable review;
            Runnable staff;
            void changed() {
                if (reviewing) {
                    updated = true;
                    return;
                }
                reviewing = true;
                review.run();
            }
        };

        class Portfolio {
            final Map<String, Object> facts = new TreeMap<>();
            final SettlementTimber trees;
            final ProductionPlanningContinuation continuation = new ProductionPlanningContinuation();
            final SettlementManufacturing.Input input;
            final SettlementManufacturing.Market market;

            Portfolio(SettlementEconomyState publication) {
                long at = queue.dispatch().tick();
                trees = council.forest;
                input = opening.production(publication, owners.stock(), trees.state(), council.fields.state(), council.mines.state(), at);
                decisions.add(facts);
                market = opening.market(at);
            }

            void resumeLater() {
                queue.post(queue.dispatch().tick() + 1, TurnQueue.Lane.CONTINUATION, "economy/domestic", this::prepare);
            }

            void prepare() {
                turns.add(queue.dispatch());
                var answer = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() ->
                        continuation.advance(() -> market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC))));
                if (answer.isEmpty()) {
                    resumeLater();
                    return;
                }
                queue.post(queue.dispatch().tick(), TurnQueue.Lane.RESUME, "economy/proposal", () -> {
                    turns.add(queue.dispatch());
                    var demand = answer.orElseThrow();
                    var choice = SettlementProductionPlanning.choose(input.rules(), input.economy(), input.stock(), input.stores(),
                            input.equipment(), input.living(), input.activities(), input.stations(), List.of(), demand, queue.dispatch().tick());
                    queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "economy/plan", () -> {
                        turns.add(queue.dispatch());
                        if (owners.stock().revision() != input.stock().revision()
                                || owners.economy().revision() != input.economy().revision()) {
                            facts.put("stale", Map.of("stockBasis", input.stock().revision(), "stockNow", owners.stock().revision(),
                                    "economyBasis", input.economy().revision(), "economyNow", owners.economy().revision()));
                            council.reviewing = false;
                            council.updated = false;
                            council.changed();
                            return;
                        }
                        var receipt = owners.publishDecision(choice, input.stock().revision(), queue.dispatch().tick());
                        queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "stock/allocate", () -> {
                            turns.add(queue.dispatch());
                            owners.publish(receipt);
                            queue.post(queue.dispatch().tick(), TurnQueue.Lane.RECEIPT, "economy/admit", () -> {
                                turns.add(queue.dispatch());
                                owners.acknowledge(receipt);
                                var raw = owners.stock().allocations().rawRequirements();
                                facts.put("admitted", owners.economy().productionAdmitted());
                                facts.put("rawRequirements", raw);
                                facts.put("knownForest", io.farfrontier.palemirror.frontier.v3.model.forestry.ForestKnowledge.knownBy(state.geography(), state.home).size());
                                facts.put("staffingDueUnlessChanged", Math.addExact(input.tick(), rules.cadence().strategicReviewInterval()));
                                facts.put("productionAuditDueUnlessChanged", queue.dispatch().tick() + rules.cadence().strategicReviewInterval());
                                facts.put("forestryOwner", trees.state().revision());
                                facts.put("trees", trees.state().sources().size());
                                facts.put("resolutions", choice.sourceRequests().stream().map(r -> Map.of(
                                        "id", r.id().value(), "type", r.witness().producer().kind().name(),
                                        "quantity", r.quantity())).toList());
                                queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "staffing/stock", council.staff);
                                council.reviewing = false;
                                if (council.updated) {
                                    council.updated = false;
                                    council.changed();
                                }
                                queue.post(Math.max(queue.dispatch().tick(), council.fields.state().nextReviewTick()),
                                        TurnQueue.Lane.REVIEW, "cultivation/demand", council.fields::review);
                                var heat = demand.foodOutlook().map(OwnedProductionDemand.FoodOutlook::fuelProspect)
                                        .orElse(OwnedProductionDemand.FuelProspect.NONE);
                                queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "mining/demand", () -> council.mines.begin(choice, heat));
                                if (choice.sourceRequests().isEmpty()) {
                                    queue.post(Math.max(queue.dispatch().tick(), trees.state().nextReviewTick()), TurnQueue.Lane.REVIEW, "forestry/demand",
                                            () -> trees.discover(heat));
                                }
                                facts.put("stockRevision", owners.stock().revision());
                                facts.put("economyRevision", owners.economy().revision());
                            });
                        });
                    });
                    facts.put("targets", demand.targets());
                    facts.put("shortfalls", demand.rawShortfalls());
                    facts.put("blocked", demand.blocked());
                    facts.put("capacity", demand.sourceCapacity());
                    facts.put("availableSources", demand.definition().stream().flatMap(definition -> definition.sources().stream())
                            .map(value -> value.id()).sorted().toList());
                    facts.put("selectedProcesses", demand.chain().stream().map(process -> process.process()).toList());
                    facts.put("pendingChecks", demand.pendingAssessments().stream().sorted().toList());
                    facts.put("requests", demand.requests().stream().map(request -> Map.of("recipe", request.recipe().id().value(),
                            "batches", request.batches(), "ready", request.inputsReady())).toList());
                    facts.put("steps", choice.steps().stream().map(step -> Map.of("id", step.id().value(),
                            "recipe", step.recipe().value(), "phase", step.phase().name())).toList());
                    facts.put("sources", choice.sourceRequests().size());
                    facts.put("capturedAt", input.tick());
                    facts.put("horizon", input.resultHorizon(demand));
                });
            }
        }
        class Review {
            SettlementStaffingReview.Preparation plan;

            void begin() {
                turns.add(queue.dispatch());
                plan = new SettlementStaffingReview.Preparation(opening.capture(queue.dispatch().tick(), owners.economy(), owners.stock(),
                        council.fields.state(), council.forest.state(), council.mines.state()));
                resumeLater();
            }

            void resumeLater() {
                queue.post(queue.dispatch().tick() + 1, TurnQueue.Lane.CONTINUATION, "staffing/prepare", this::prepare);
            }

            void prepare() {
                turns.add(queue.dispatch());
                var decision = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(plan::advance));
                if (decision.isEmpty()) {
                    resumeLater();
                    return;
                }
                queue.post(queue.dispatch().tick(), TurnQueue.Lane.RESUME, "staffing/result", () -> {
                    turns.add(queue.dispatch());
                    queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "economy/staffed", () -> {
                        turns.add(queue.dispatch());
                        var event = decision.orElseThrow();
                        owners.economicEvent(event);
                        var next = owners.economy();
                        var allocation = new TreeMap<String, Object>();
                        allocations.add(allocation);
                        allocation.put("stock", owners.stock().revision());
                        allocation.put("staffedAt", queue.dispatch().tick());
                        allocation.put("capturedAt", plan.capturedAt());
                        if (next.production().isEmpty()) council.changed();
                        else {
                            queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "forestry/allocation", council.felling::begin);
                            queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "cultivation/allocation", council.sowing::begin);
                            queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "extraction/allocation", council.extraction::begin);
                        }
                        allocation.put("revision", next.revision());
                        allocation.put("guardTarget", next.guardTarget());
                        allocation.put("demands", plan.demands().stream().map(demand -> Map.of(
                                "kind", demand.kind().name(), "target", demand.targetWorkers(),
                                "minimum", demand.minimumLocalStaff(), "retained", demand.retainedWorkers().size(),
                                "selected", next.permissions().workers(demand.kind()).stream().sorted().map(id -> id.value()).toList()
                        )).toList());
                    });
                });
            }
        }
        council.forest = new SettlementTimber(state, owners, queue, turns, forest -> council.changed());
        council.fields = new SettlementFields(opening, owners, council.forest, queue, turns, council::changed);
        council.fields.startGrowthClock();
        council.mines = new SettlementMining(state, queue, turns, council.forest, council.fields, council::changed);
        council.felling = new SettlementCut(queue, opening, owners, council.forest, turns);
        council.review = () -> new Portfolio(owners.economy()).resumeLater();
        council.extraction = new SettlementDig(queue, opening, owners, council.mines, turns, council::changed);
        council.sowing = new SettlementSowing(queue, opening, owners, council.forest, council.fields, council.mines, turns);
        council.staff = () -> new Review().begin();
        queue.post(0, TurnQueue.Lane.REVIEW, "staffing/capture", council.staff);
        try (var meals = new SettlementMeals(opening, owners, queue, turns, council::changed)) {
            meals.activate();
            for (long tick = 0; tick < interval; tick++) queue.closeTurn(tick, 1024);
            report.put("meals", meals.report());
        }
        report.put("spatialRevisions", state.geographyRevisions());
        report.put("forest", council.forest.audit());
        Files.writeString(target.resolve("stock.ndjson"), owners.book().receipts(), StandardOpenOption.CREATE_NEW);
        Files.writeString(target.resolve("balance.csv"), owners.book().balance(owners.stock()), StandardOpenOption.CREATE_NEW);
        report.put("fields", council.fields.audit());
        report.put("mines", council.mines.audit());
        report.put("extraction", council.extraction.audit());
        report.put("cultivation", council.sowing.audit());
        report.put("felling", council.felling.audit());
        report.put("frontier", queue.frontier());
        report.put("unsupportedAfter", "discovery, time progression and physical owner commands");
        Files.write(target.resolve("opening-plan.json"), SettlementPackage.encode(report), StandardOpenOption.CREATE_NEW);
        throw new UnsupportedOperationException("settlement physical actions pending");
    }
}
