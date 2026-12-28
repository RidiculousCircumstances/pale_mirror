package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class SettlementRun {
    private static List<String> repairOrders(Collection<ProductionStationOwnerState> stations) {
        return stations.stream().flatMap(station -> station.supply().stream()).filter(order -> order.maintenance().isPresent())
                .map(order -> order.output().value() + "/" + order.maintenance().orElseThrow().condition() + "/" + order.materials()).sorted().toList();
    }
    private static List<String> repairTargets(OwnedProductionDemand.Result demand) {
        return demand.requests().stream().flatMap(request -> request.maintenance().stream())
                .map(item -> item.id().value() + "/" + item.condition()).sorted().toList();
    }
    private static List<String> completions(OwnedProductionDemand.Result demand) {
        return demand.definition().stream().flatMap(definition -> definition.completions().stream())
                .map(value -> value.output().value()).sorted().toList();
    }

    /** The running host of one settlement. */
    private static final class Council {
        SettlementTimber forest;
        SettlementFields fields;
        SettlementMining mines;
        SettlementForecast forecast;
        SettlementFelling felling;
        SettlementDigging extraction;
        SettlementSowing sowing;
        SettlementWorkshops workshops;
        SettlementMeals meals;
        SettlementNights nights;
        SettlementBoard board;
        boolean staffing;
        boolean restaff;
        boolean reviewing;
        boolean updated;
        boolean gathering;
        TurnQueue.Delivery gather;
        long began;
        TurnQueue.Delivery review;
        TurnQueue.Delivery staff;
        /** The accepted plan is missing, refused or no longer fits: the next review starts now. */
        void review() {
            if (reviewing) {
                updated = true;
                return;
            }
            reviewing = true;
            gathering = false;
            review.run();
        }
        /** The facts moved on but the accepted plan stays valid: the shared rule sets when it is reviewed. */
        void changed() {
            if (reviewing) updated = true;
            else if (!gathering) gather.run();
        }
    }

    /** One run between two ticks: everything a later process needs to continue it. */
    private record Session(long next, SettlementFoundation state, SettlementAdmission owners, SettlementOpening opening, TurnQueue queue,
            SettlementDays days, Map<String, Object> report, Council council) { }

    private record Sealed(io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec.Image image, FrontierWorldState origin) { }

    private static void save(Path file, Session session) throws IOException {
        try (var out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
            SavedState.write(out, session.state().world.canonicalSha256(), new Sealed(session.state().image, session.state().origin), session);
        }
    }

    private static Session restore(Path file, SettlementFoundation state) throws IOException {
        SavedState.Host rules = () -> new io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules(1);
        try (var in = Files.newInputStream(file)) {
            return (Session) SavedState.read(in, state.world.canonicalSha256(), new Sealed(state.image, state.origin),
                    Map.of(io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules.class, rules));
        }
    }

    private SettlementRun() { }

    static int execute(String action, Map<String, String> options, ScenarioRun.Scenario scenario, PrintStream out) throws IOException {
        var validate = action.equals("validate");
        var legal = validate ? Set.of("scenario", "foundation") : Set.of("scenario", "foundation", "out", "days", "ticks", "mode", "journal", "slices", "from", "save-at");
        if (!legal.containsAll(options.keySet()) || !options.containsKey("foundation"))
            throw new IllegalArgumentException("settlement requires --scenario and --foundation");
        var state = SettlementPackage.open(Path.of(options.get("foundation")), scenario.rules());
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
        long saveAt = Long.parseLong(options.getOrDefault("save-at", "-1"));
        var session = options.containsKey("from") ? restore(Path.of(options.get("from")), state)
                : open(state, Integer.parseInt(options.getOrDefault("slices", "16")));
        if (options.containsKey("from") && options.containsKey("slices"))
            throw new IllegalArgumentException("a restored run keeps its slices");
        if (session.next() >= interval || saveAt != -1 && (saveAt < session.next() || saveAt >= interval))
            throw new IllegalArgumentException("nothing to run after tick " + session.next());
        return finish(session, interval, saveAt, target, out);
    }

    private static int finish(Session session, long interval, long saveAt, Path target, PrintStream out) throws IOException {
        var state = session.state();
        var owners = session.owners();
        var opening = session.opening();
        var queue = session.queue();
        var days = session.days();
        var report = session.report();
        var council = session.council();
        long day = state.world.ruleset().residentLife().dayTicks();
        RuntimeException stopped = null;
        try (var meals = council.meals) {
            try {
                for (long tick = session.next(); tick < interval; tick++) {
                    queue.closeTurn(tick, 16384);
                    council.board.observe(tick);
                    if ((tick + 1) % day == 0) {
                        days.close(tick + 1, (tick + 1) / day);
                        // A long run that is stopped from outside keeps its finished days.
                        Files.writeString(target.resolve("days.csv"), days.table());
                        opening.waits.requireProgress(tick + 1, day);
                    }
                    if (saveAt >= 0 && tick + 1 >= saveAt && queue.quiet()) {
                        save(target.resolve("state.bin"), new Session(tick + 1, state, owners, opening, queue, days, report, council));
                        out.println("settlement saved tick=" + (tick + 1));
                        saveAt = -1;
                    }
                    if (queue.size() == 0) throw new IllegalStateException("living residents have no scheduled deadline after " + tick);
                }
            } catch (RuntimeException failure) {
                stopped = failure;
                report.put("stopped", Map.of("reason", failure.toString(), "at", Arrays.stream(failure.getStackTrace()).limit(24)
                        .map(StackTraceElement::toString).toList()));
            }
            report.put("meals", meals.report());
        }
        report.put("spatialRevisions", state.geographyRevisions());
        report.put("forest", council.forest.audit());
        report.put("fields", council.fields.audit());
        report.put("mines", council.mines.audit());
        report.put("forecasts", council.forecast.audit());
        report.put("extraction", council.extraction.audit());
        report.put("cultivation", council.sowing.audit());
        report.put("workshops", council.workshops.report());
        report.put("felling", council.felling.audit());
        if (state.world.ruleset().residentLife().rest().isPresent()) report.put("nights", council.nights.audit());
        report.put("board", council.board.audit());
        report.put("commands", days.commands());
        report.put("frontier", queue.frontier());
        report.put("complete", stopped == null);
        Files.writeString(target.resolve("stock.ndjson"), owners.book().receipts(), StandardOpenOption.CREATE_NEW);
        Files.writeString(target.resolve("days.csv"), days.table());
        Files.write(target.resolve("opening-plan.json"), SettlementPackage.encode(report), StandardOpenOption.CREATE_NEW);
        if (stopped != null) throw stopped;
        Files.writeString(target.resolve("balance.csv"), owners.book().balance(owners.stock()), StandardOpenOption.CREATE_NEW);
        if (saveAt >= 0) throw new IllegalStateException("no quiet tick for a saved state after " + saveAt);
        out.println("settlement completed ticks=" + interval + " bread=" + owners.book().produced("minecraft:bread"));
        return 0;
    }

    private static Session open(SettlementFoundation state, int slices) {
        var rules = state.world.ruleset();
        var owners = new SettlementAdmission(state.economy, state.stock);
        var opening = new SettlementOpening(state, owners.book());
        // The isolated server published its first production plan within 19 ticks and its first field by t478.
        // One slice per tick needed about 246 and 2830 ticks for the same work, so 13 slices is the observed floor.
        var queue = new TurnQueue(0, 1024, slices);
        var days = new SettlementDays(opening, owners);
        var turns = new RecentTurns(20_000);
        var report = new TreeMap<String, Object>();
        report.put("transport", slices + " preparation slices per calculation and tick; floor taken from server observations");
        report.put("turns", turns);
        var allocations = new ArrayList<Map<String, Object>>();
        report.put("allocations", allocations);
        var decisions = new ArrayList<Map<String, Object>>();
        report.put("decisions", decisions);
        var council = new Council();

        class Portfolio {
            final Map<String, Object> facts = new TreeMap<>();
            final SettlementTimber trees;
            final PlanningSlices<OwnedProductionDemand.Result> calculation = new PlanningSlices<>();
            final SettlementManufacturing.Input input;
            final SettlementManufacturing.Market market;
            final List<LogisticsJob> couriers = opening.logistics.deliveries();

            Portfolio(SettlementEconomyState publication) {
                long at = queue.dispatch().tick();
                trees = council.forest;
                input = opening.planning.apply(publication, owners.stock());
                decisions.add(facts);
                market = opening.market(at);
            }

            void resumeLater() {
                queue.resume("economy/domestic", this::prepare);
            }

            void prepare() {
                turns.add(queue.dispatch());
                Optional<OwnedProductionDemand.Result> answer;
                try {
                    answer = calculation.advance(() -> market.calculate(input, OwnedProductionDemand.Purpose.DOMESTIC));
                } catch (ProductionPlanningIncomplete refused) {
                    // As on the server: the accepted plan stays in force and the review is repeated later.
                    facts.put("incomplete", Map.of("reason", Objects.toString(refused.getMessage(), ""), "capturedAt", input.tick(),
                            "tick", queue.dispatch().tick()));
                    facts.put("calculation", calculation.progress());
                    council.reviewing = false;
                    if (council.updated) {
                        council.updated = false;
                        council.changed();
                    } else queue.post(Math.addExact(queue.dispatch().tick(), rules.cadence().strategicReviewInterval()),
                            TurnQueue.Lane.REVIEW, "economy/incomplete", council::review);
                    return;
                }
                if (answer.isEmpty()) {
                    resumeLater();
                    return;
                }
                queue.post(queue.dispatch().tick(), TurnQueue.Lane.RESUME, "economy/proposal", () -> {
                    turns.add(queue.dispatch());
                    var demand = answer.orElseThrow();
                    long at = queue.dispatch().tick();
                    var current = opening.planning.apply(owners.economy(), owners.stock());
                    var gate = ProductionAdoption.gate(input, current, market, demand);
                    if (!gate.equals(ProductionAdmissionFacts.READY)) {
                        facts.put("stale", Map.of("gate", gate, "capturedAt", input.tick(), "tick", at));
                        council.reviewing = false;
                        council.updated = false;
                        council.review();
                        return;
                    }
                    var execution = ProductionAdoption.project(input, couriers, current, opening.logistics.deliveries(), market, demand);
                    var funding = new ArrayList<String>();
                    var choice = SettlementProductionPlanning.choose(current.rules(), current.economy(), current.stock(), current.stores(),
                            current.equipment(), current.living(), current.activities(), current.stations(), opening.logistics.deliveries(), execution, at,
                            decision -> funding.add(decision.station() + " " + decision.recipe() + " " + decision.reason() + " " + new TreeMap<>(decision.facts())));
                    days.admitted(choice, demand, at);
                    var receipt = owners.publishDecision(choice, current.stock().revision(), at);
                    owners.publish(receipt);
                    owners.acknowledge(receipt);
                    council.meals.request();
                    queue.post(at, TurnQueue.Lane.RECEIPT, "economy/admit", () -> {
                                turns.add(queue.dispatch());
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
                                council.workshops.published();
                                queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "staffing/stock", council.staff);
                                council.reviewing = false;
                                if (council.updated) {
                                    council.updated = false;
                                    council.changed();
                                }
                                queue.post(Math.max(queue.dispatch().tick(), council.fields.state().nextReviewTick()),
                                        TurnQueue.Lane.REVIEW, "cultivation/demand", council.fields::review);
                                queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "mining/demand", () -> council.mines.begin(choice));
                                trees.demand();
                                facts.put("stockRevision", owners.stock().revision());
                                facts.put("economyRevision", owners.economy().revision());
                    });
                    facts.put("calculation", calculation.progress());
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
                    facts.put("repairs", Map.of(
                            "ordered", repairOrders(input.stations()), "orderedAtAdoption", repairOrders(current.stations()),
                            "requested", repairTargets(demand), "requestedAtAdoption", repairTargets(execution.demand()),
                            "continued", completions(demand), "continuedAtAdoption", completions(execution.demand()),
                            "continuing", execution.continuing().stream().map(SubjectId::value).sorted().toList(),
                            "deficits", demand.toolDeficits().stream().map(gap -> gap.demand().pool() + " units=" + gap.missingUnits()
                                    + " wear=" + gap.missingWear()).sorted().toList(),
                            "workplaces", demand.workplaces().stream().filter(place -> place.maintenanceTarget().isPresent()).map(Object::toString).sorted().toList()));
                    facts.put("funding", funding);
                    facts.put("chain", demand.chain().stream().map(process -> process.process() + " x" + process.batches() + " in=" + new TreeMap<>(process.inputs())
                            + " fuel=" + new TreeMap<>(process.fuels())).toList());
                    facts.put("places", demand.workplaces().stream().map(place -> place.station().value() + " " + place.recipe() + " x" + place.batches()
                            + " fuel=" + new TreeMap<>(place.fuels())).sorted().toList());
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
                queue.resume("staffing/prepare", this::prepare);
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
                        council.staffing = false;
                        if (!event.current(owners.economy()) || plan.overtaken(event, new SettlementStaffingReview.Working(opening.population.view(),
                                Optional.of(council.fields.state()), Optional.of(council.forest.state()), Optional.of(council.mines.state()), opening.logistics))) {
                            council.staff.run();
                            return;
                        }
                        owners.economicEvent(event);
                        council.workshops.permitted();
                        if (council.restaff) council.staff.run();
                        var next = owners.economy();
                        var allocation = new TreeMap<String, Object>();
                        allocations.add(allocation);
                        allocation.put("stock", owners.stock().revision());
                        allocation.put("staffedAt", queue.dispatch().tick());
                        allocation.put("capturedAt", plan.capturedAt());
                        if (next.production().isEmpty()) council.review();
                        else {
                            queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "forestry/allocation", council.felling::begin);
                            queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "cultivation/allocation", council.sowing::begin);
                            queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "extraction/allocation", council.extraction::begin);
                        }
                        allocation.put("revision", next.revision());
                        allocation.put("guardTarget", next.guardTarget());
                        // Two runs that part here show whether the expected completion times or only their use differed.
                        allocation.put("completion", plan.demands().stream().filter(demand -> demand.timeToOutput().isPresent()).collect(
                                java.util.stream.Collectors.toMap(demand -> demand.kind().name(), demand -> new TreeMap<>(demand.timeToOutput().orElseThrow()).toString().hashCode())));
                        allocation.put("demands", plan.demands().stream().map(demand -> Map.of(
                                "kind", demand.kind().name(), "target", demand.targetWorkers(),
                                "minimum", demand.minimumLocalStaff(), "retained", demand.retainedWorkers().size(),
                                "selected", next.permissions().workers(demand.kind()).stream().sorted().map(id -> id.value()).toList()
                        )).toList());
                    });
                });
            }
        }
        council.forecast = new SettlementForecast(opening, owners, queue, turns);
        council.forest = new SettlementTimber(state, owners, queue, turns, council.forecast, forest -> council.changed());
        council.fields = new SettlementFields(opening, owners, council.forest, queue, turns, council::changed);
        council.fields.startGrowthClock();
        council.mines = new SettlementMining(state, queue, turns, council.forest, council.fields, council.forecast, council::changed);
        opening.planning = (publication, stock) -> opening.production(publication, stock, council.forest.state(), council.fields.state(),
                council.mines.state(), queue.dispatch().tick());
        council.board = new SettlementBoard(opening, owners, council.fields, council.forest, council.mines);
        council.felling = new SettlementFelling(queue, opening, owners, council.forest, turns);
        council.began = -rules.goodsTrade().supplyPlanning().planSpacingTicks();
        council.review = () -> {
            council.began = queue.dispatch().tick();
            new Portfolio(owners.economy()).resumeLater();
        };
        council.gather = () -> {
            long now = queue.dispatch().tick();
            long due = rules.goodsTrade().supplyPlanning().nextPlanAt(council.began, now);
            if (due <= now) {
                council.review();
                return;
            }
            council.gathering = true;
            queue.post(due, TurnQueue.Lane.REVIEW, "economy/gathered", () -> {
                if (!council.gathering) return;
                council.gathering = false;
                council.changed();
            });
        };
        council.extraction = new SettlementDigging(queue, opening, owners, council.mines, turns, council::changed);
        council.sowing = new SettlementSowing(queue, opening, owners, council.forest, council.fields, council.mines, turns);
        council.staff = () -> {
            if (council.staffing) {
                council.restaff = true;
                return;
            }
            council.staffing = true;
            council.restaff = false;
            new Review().begin();
        };
        council.workshops = new SettlementWorkshops(queue, opening, owners, turns, council.fields.state(), council.staff, council::changed,
                new SettlementWorkshops.Meals() {
                    @Override public boolean ready(SubjectId resident) { return council.meals.ready(resident); }
                    @Override public void request() { council.meals.request(); }
                    @Override public void resume(SubjectId resident) { council.meals.resume(resident); council.nights.vacated(resident); }
                });
        owners.stockPublished = () -> {
            council.workshops.published();
            opening.waits.published(queue);
        };
        opening.released = council.workshops::published;
        queue.post(0, TurnQueue.Lane.REVIEW, "staffing/capture", council.staff);
        council.meals = new SettlementMeals(opening, owners, queue, turns, council::changed);
        council.meals.activate();
        council.nights = new SettlementNights(queue, opening, owners, turns, council.meals::request);
        opening.vacated = council.nights::vacated;
        opening.table = (resident, resume) -> council.meals.interrupts(resident, resume) || council.nights.interrupts(resident, resume);
        council.nights.activate();
        queue.post(0, TurnQueue.Lane.REVIEW, "economy/forecast-due", council.forecast::begin);
        return new Session(0, state, owners, opening, queue, days, report, council);
    }
}
