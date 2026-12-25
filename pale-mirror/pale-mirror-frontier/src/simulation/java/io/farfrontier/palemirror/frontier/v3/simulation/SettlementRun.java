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
        var opening = new SettlementOpening(state);
        var owners = new SettlementAdmission(state.economy, state.stock);
        var queue = new TurnQueue(0, 1024);
        var turns = new ArrayList<TurnQueue.Wake>();
        var report = new TreeMap<String, Object>();
        report.put("transport", "one tick per preparation slice, server latency unverified");
        report.put("turns", turns);
        class Portfolio {
            final ProductionPlanningContinuation continuation = new ProductionPlanningContinuation();
            final SettlementManufacturing.Input input;
            final SettlementManufacturing.Market market;

            Portfolio(SettlementEconomyState publication) {
                long at = queue.dispatch().tick();
                input = opening.production(publication, at);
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
                        var receipt = owners.publishDecision(choice, input.stock().revision());
                        queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "stock/allocate", () -> {
                            turns.add(queue.dispatch());
                            owners.publish(receipt);
                            queue.post(queue.dispatch().tick(), TurnQueue.Lane.RECEIPT, "economy/admit", () -> {
                                turns.add(queue.dispatch());
                                owners.acknowledge(receipt);
                                var raw = owners.stock().allocations().rawRequirements();
                                report.put("admitted", owners.economy().productionAdmitted());
                                report.put("rawRequirements", raw);
                                report.put("knownForest", io.farfrontier.palemirror.frontier.v3.model.forestry.ForestKnowledge.knownBy(state.geography, state.home).size());
                                report.put("staffingDueUnlessChanged", Math.addExact(input.tick(), rules.cadence().strategicReviewInterval()));
                                report.put("productionAuditDueUnlessChanged", queue.dispatch().tick() + rules.cadence().strategicReviewInterval());
                                report.put("stockRevision", owners.stock().revision());
                                report.put("economyRevision", owners.economy().revision());
                            });
                        });
                    });
                    report.put("targets", demand.targets());
                    report.put("shortfalls", demand.rawShortfalls());
                    report.put("blocked", demand.blocked());
                    report.put("capacity", demand.sourceCapacity());
                    report.put("requests", demand.requests().stream().map(request -> Map.of("recipe", request.recipe().id().value(),
                            "batches", request.batches(), "ready", request.inputsReady())).toList());
                    report.put("steps", choice.steps().stream().map(step -> Map.of("id", step.id().value(),
                            "recipe", step.recipe().value(), "phase", step.phase().name())).toList());
                    report.put("sources", choice.sourceRequests().size());
                    report.put("capturedAt", input.tick());
                    report.put("horizon", input.resultHorizon(demand));
                });
            }
        }
        class Review {
            SettlementStaffingReview.Preparation plan;

            void begin() {
                turns.add(queue.dispatch());
                plan = new SettlementStaffingReview.Preparation(opening.capture(queue.dispatch().tick()));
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
                        report.put("staffedAt", queue.dispatch().tick());
                        new Portfolio(next).resumeLater();
                        report.put("revision", next.revision());
                        report.put("guardTarget", next.guardTarget());
                        report.put("demands", plan.demands().stream().map(demand -> Map.of(
                                "kind", demand.kind().name(), "target", demand.targetWorkers(),
                                "minimum", demand.minimumLocalStaff(), "retained", demand.retainedWorkers().size(),
                                "selected", next.permissions().workers(demand.kind()).stream().sorted().map(id -> id.value()).toList()
                        )).toList());
                    });
                });
            }
        }
        queue.post(0, TurnQueue.Lane.REVIEW, "staffing/capture", new Review()::begin);
        for (long tick = 0; tick < interval && queue.due() != Long.MAX_VALUE; tick++) queue.closeTurn(tick, 1024);
        report.put("frontier", queue.frontier());
        report.put("unsupportedAfter", "discovery, time progression and physical owner commands");
        Files.write(target.resolve("opening-plan.json"), SettlementPackage.encode(report), StandardOpenOption.CREATE_NEW);
        throw new UnsupportedOperationException("settlement physical actions pending");
    }
}
