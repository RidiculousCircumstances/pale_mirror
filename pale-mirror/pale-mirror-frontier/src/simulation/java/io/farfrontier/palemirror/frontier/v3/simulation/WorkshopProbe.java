package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.FoodCatalog;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.SettlementActivityCodec;
import io.farfrontier.palemirror.frontier.v3.model.DecisionIdentifiers;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class WorkshopProbe {
    private WorkshopProbe() { }

    private record SourceOffer(String id, String producer, String product, long quantity) { }

    static final class Driver {
        private static final class Cost {
            int commands;
            long nanos;
        }

        final Map<String, Cost> endpoints = new TreeMap<>();
        long emptyTurns;

        void send(long at, TurnQueue.Lane lane, String endpoint, TurnQueue.Delivery command) {
            var cost = endpoints.computeIfAbsent(endpoint, key -> new Cost());
            queue.post(at, lane, endpoint, () -> {
                var start = System.nanoTime();
                try {
                    command.run();
                    if (shift != null) shift.reportTools(instruments, at);
                }
                finally {
                    cost.nanos += System.nanoTime() - start;
                    cost.commands++;
                }
            });
        }

        final PublicationJournal events;

        void publish(Object event) {
            events.append(queue.dispatch(), event);
        }
        final TurnQueue queue = new TurnQueue(0, 64);
        final WorkshopReview review;
        final WorkshopMap map;
        final WorkshopDays days;
        final ToolHistory instruments;
        QuarryShift shift;
        FieldVisit restingField;
        FieldVisit.Forecast blockedHarvest;
        FieldVisit currentField;
        FieldVisit retiredField;
        boolean harvesting;
        boolean cooking;
        TimberVisit foregroundTimber;
        boolean outputReady;
        int diningRounds;
        QuarryShift.StationDispatch bakeryPublication;
        CourierRun currentCourier;
        ForgeRun currentRun;
        MealVisit diner;
        String status = "WINDOW_ENDED";
        long stoppedAt = -1;
        int sent;
        int receipts;
        boolean serviceCompleted;

        private final long visitCap;
        private final int openingVisits;
        private final long checkpointInterval;

        Driver(WorkshopMap map, String profile, PublicationJournal events, int openingVisits, long checkpointInterval) {
            this.checkpointInterval = checkpointInterval;
            this.openingVisits = openingVisits;
            this.events = events;
            this.visitCap = switch (profile) {
                case "workshop-cycle", "workshop-carpentry" -> 2;
                case "workshop-continuous" -> Long.MAX_VALUE;
                default -> 1;
            };
            this.map = map;
            days = new WorkshopDays(map);
            instruments = new ToolHistory(map.tools, map.rules.tools());
            review = new WorkshopReview(map);
            send(0, TurnQueue.Lane.REVIEW, "economy", this::decide);
        }

        final StringBuilder decisions = new StringBuilder();

        void decide() {
            var task = review.opening();
            for (int remaining = openingVisits; remaining > 0; remaining--) {
                if (task.progress().visits() >= 256) throw new TurnQueue.Limit("opening search visits", 0, "economy");
                boolean ready = task.advance();
                var request = ready ? review.accept(task) : Optional.<OwnerMailbox.Receipt<ResourceStockChange>>empty();
                logVisit(task, !ready ? "YIELDED" : request.isPresent() ? "SUBMITTED" : "STALE");
                if (request.isPresent()) {
                    admit(request.orElseThrow());
                    return;
                }
                if (ready) break;
            }
            send(0, TurnQueue.Lane.CONTINUATION, "economy", this::decide);
        }

        void logVisit(WorkshopReview.Opening task, String outcome) {
            var entry = new TreeMap<String, Object>();
            entry.put("dispatch", queue.dispatch());
            entry.put("economyRevision", task.economyRevision());
            entry.put("stockRevision", task.stockRevision());
            entry.put("progress", task.progress());
            entry.put("outcome", outcome);
            entry.put("trials", task.trials());
            entry.put("searchWork", task.searchWork());
            entry.put("searchLimitByProbe", task.searchLimits());
            if (task.progress().visits() == 1) entry.put("miningLabourTicks", map.miningBudget());
            decisions.append(ScenarioRun.JSON.toJson(entry)).append((char) 10);
        }

        void admit(OwnerMailbox.Receipt<ResourceStockChange> request) {
            var plan = review.economy().production().orElseThrow();
            publish(Map.of("tick", 0, "command", "DECIDE", "generation", plan.sequence(),
                    "sources", plan.sourceRequests().stream().map(order -> new SourceOffer(
                            order.id().value(), order.witness().producer().subject().value(),
                            order.witness().item(), order.quantity())).toList()));
            send(0, TurnQueue.Lane.PUBLISH, "warehouse", () -> {
                review.publish(request);
                publish(Map.of("tick", 0, "command", "ADMIT", "revision", review.stock().revision()));
                send(0, TurnQueue.Lane.RECEIPT, "economy", () -> {
                    review.acknowledge(request);
                    review.staff();
                    var orders = MiningProductionRequests.read(review.stock(), map.mine);
                    if (orders.isEmpty()) {
                        stop("NO_EXTRACTION", 0);
                        return;
                    }
                    shift = new QuarryShift(map, review);
                    postNutrition();
                    post(shift.wake());
                });
            });
        }

        void stop(String state, long now) {
            status = state;
            stoppedAt = now;
        }

        void post(long now) {
            send(now, TurnQueue.Lane.REVIEW, "mine", () -> {
                var transition = shift.advance(now);
                publish(transition);
                if (transition.command().equals("RESOURCE_TRANSFER"))
                    receipts = Math.addExact(receipts, transition.warehouse());
                if (transition.phase().equals("RETIRED")) {
                    var publication = shift.resupply();
                    var next = publication.economy().production().orElseThrow();
                    var assignment = shift.proposeDelivery(publication);
                    publish(Map.of("tick", now, "command", "DELIVERY_NEEDS",
                            "courier", assignment.map(value -> value.logistics().jobs().keySet()
                                    .iterator().next().value()).orElse(""),
                            "requests", publication.needs().stream().map(value -> value.payload().toString()).toList()));
                    publish(Map.of("tick", now, "command", "REVIEW_STOCK", "sequence", next.sequence(),
                            "reservations", next.allocations().stream().map(Object::toString).toList(),
                            "sources", next.sourceRequests().size(),
                            "steps", next.steps().stream().map(step -> step.recipe().toString() + " " + step.phase()).toList()));
                    if (assignment.isEmpty()) stop("WAITING_FOR_COURIER", now);
                    else postDelivery(publication, shift.dispatch(publication, assignment.orElseThrow()), now);
                }
                else post(transition.wake());
            });
        }

        void postDelivery(QuarryShift.StationDispatch original, CourierRun run, long now) {
            currentCourier = run;
            send(now, TurnQueue.Lane.REVIEW, "logistics", () -> {
                var change = run.advance(now);
                publish(change);
                if (!change.phase().equals("RELEASED")) {
                    postDelivery(original, run, change.wake());
                    return;
                }
                var current = shift.after(run, original, now);
                currentCourier = null;
                var next = shift.proposeDelivery(current);
                publish(Map.of("tick", now, "command", "DELIVERY_RECHECK",
                        "requests", current.needs().stream().map(value -> value.payload().toString()).toList()));
                if (next.isPresent()) postDelivery(current, shift.dispatch(current, next.orElseThrow()), now);
                else if (outputReady) {
                    int bread = OwnedStockAvailability.stored(current.stock(), map.stores).getOrDefault("minecraft:bread", 0);
                    var boards = OwnedStockAvailability.stored(current.stock(), map.stores).getOrDefault("minecraft:oak_planks", 0);
                    publish(Map.of("tick", now, "command", "PRODUCTION_RECEIPT",
                            "storedBread", bread, "storedBoards", boards));
                    if (bread == 0) {
                        var food = retiredField.afterDelivery(current, now);
                        publish(food);
                        var revised = shift.afterCrops(retiredField, now);
                        var supply = shift.proposeDelivery(revised);
                        outputReady = false;
                        if (supply.isPresent()) postDelivery(revised, shift.dispatch(revised, supply.orElseThrow()), now);
                        else if (resumePrepared(revised, now)) return;
                        else if (revised.needs().isEmpty()) stop("NO_ACTIVITY_AFTER_OUTPUT", now);
                        else stop("KITCHEN_BLOCKED", now);
                        return;
                    }
                    publish(Map.of("tick", now, "command", "BAKERY_RECEIPT", "storedBread", bread));
                    var before = current.stock().allocations().available(FoodCatalog.BREAD, Optional.empty());
                    publish(retiredField.afterDelivery(current, now));
                    var publication = shift.afterCrops(retiredField, now);
                    var accessible = publication.stock().allocations().available(FoodCatalog.BREAD, Optional.empty());
                    publish(Map.of("tick", now, "command", "MEAL_AVAILABILITY", "previous", before, "now", accessible));
                    bakeryPublication = publication;
                    if (accessible > 0) postMeal(shift.readyMeal(publication, now), now);
                    else stop("FOOD_LOCKED", now);
                }
                else if (cooking && current.needs().isEmpty()) postForge(current, shift.repair(current, now), now);
                else if (cooking) stop("KITCHEN_BLOCKED", now);
                else if (serviceCompleted && current.needs().isEmpty()) postField(shift.farm(current, now), now);
                else if (current.needs().isEmpty()) postForge(current, shift.repair(current, now), now);
                else stop("WAITING_FOR_COURIER", now);
            });
        }

        boolean resumePrepared(QuarryShift.StationDispatch capture, long now) {
            var ready = shift.readyRun(capture, now);
            ready.ifPresent(operation -> postForge(capture, operation, now));
            return ready.isPresent();
        }

        void postForge(QuarryShift.StationDispatch capture, ForgeRun forge, long now) {
            currentRun = forge;
            send(now, TurnQueue.Lane.REVIEW, "station", () -> {
                var receipt = forge.step(now);
                publish(receipt);
                if (!receipt.discharged()) {
                    postForge(capture, forge, receipt.wake());
                    return;
                }
                serviceCompleted = true;
                var published = shift.after(forge, capture, now);
                currentRun = null;
                if (cooking) {
                    var product = published.stock().resources().totalQuantity(map.home, "minecraft:bread");
                    publish(Map.of("tick", now, "command", "STATION_RELEASE", "bread", product, "requests",
                            published.needs().stream().map(change -> change.payload().toString()).toList()));
                    outputReady = true;
                    var pickup = shift.proposeDelivery(published);
                    if (pickup.isPresent()) postDelivery(published, shift.dispatch(published, pickup.orElseThrow()), now);
                    else stop("WAITING_FOR_BREAD_PICKUP", now);
                    return;
                }
                var proposal = shift.proposeDelivery(published);
                publish(Map.of("command", "OUTPUT_REVIEW", "tick", now, "requests",
                        published.needs().stream().map(row -> row.payload().toString()).toList()));
                if (proposal.isPresent()) postDelivery(published, shift.dispatch(published, proposal.get()), now);
                else stop("WAITING_FOR_OUTPUT", now);
            });
        }

        void postMeal(MealVisit visit, long now) {
            diner = visit;
            send(now, TurnQueue.Lane.REVIEW, "meal", () -> {
                var observation = diner.step(now);
                postNutrition();
                publish(observation);
                if (observation.closed()) {
                    if (observation.meals() == 0) throw new IllegalStateException("empty dining visit");
                    diningRounds++;
                    if (diningRounds >= visitCap) {
                        stop("DINING_REVIEW_CLOSED", now);
                        return;
                    }
                    publish(retiredField.afterMeal(diner, bakeryPublication, now));
                    shift.afterCrops(retiredField, now);
                    publish(Map.of("tick", now, "command", "CYCLE_REVIEW", "visits", diningRounds,
                            "nutritionAt", shift.household.due(), "stockRevision", shift.ledger().revision()));
                    diner = null;
                    outputReady = false;
                    cooking = false;
                }
                else postMeal(visit, observation.wake());
            });
        }

        ResourceStockState stock() {
            if (foregroundTimber != null) return foregroundTimber.stock;
            if (diner != null) return diner.stock();
            if (currentRun != null) return currentRun.stock();
            if (currentCourier != null) return currentCourier.stock();
            return currentField == null ? shift.ledger() : currentField.stock();
        }

        long nutritionWake = Long.MAX_VALUE;
        long nutritionEpoch;

        void postNutrition() {
            var household = shift.household;
            long at = household.due();
            if (nutritionWake == at) return;
            nutritionWake = at;
            long planned = ++nutritionEpoch;
            send(at, TurnQueue.Lane.REVIEW, "nutrition", () -> {
                if (planned != nutritionEpoch) return;
                nutritionWake = Long.MAX_VALUE;
                if (household.due() != at) {
                    postNutrition();
                    return;
                }
                var receipt = household.propose(stock(), at);
                send(at, TurnQueue.Lane.PUBLISH, "nutrition", () -> {
                    household.publish(receipt);
                    send(at, TurnQueue.Lane.RECEIPT, "nutrition", () -> {
                        publish(household.confirm(receipt, at));
                        postNutrition();
                    });
                });
            });
        }

        void postTimber(TimberVisit visit, long now) {
            foregroundTimber = visit;
            send(now, TurnQueue.Lane.REVIEW, "forestry", () -> {
                var point = visit.step(now);
                publish(point);
                if (point.phase().equals("RETIRED")) {
                    foregroundTimber = null;
                    var food = retiredField.afterTimber(visit, now);
                    publish(food);
                    var next = shift.afterCrops(retiredField, now);
                    publish(Map.of("tick", now, "command", "TIMBER_RECHECK",
                            "requests", next.needs().stream().map(work -> work.payload().toString()).toList()));
                    var trip = shift.proposeDelivery(next);
                    if (trip.isPresent()) postDelivery(next, shift.dispatch(next, trip.orElseThrow()), now);
                    else if (resumePrepared(next, now)) return;
                    else stop("FORESTRY_REVIEW_DONE", now);
                }
                else postTimber(visit, point.wake());
            });
        }

        void postField(FieldVisit visit, long now) {
            currentField = visit;
            send(now, TurnQueue.Lane.REVIEW, "cultivation", () -> {
                var reading = visit.step(now);
                publish(reading);
                if (reading.stage().equals("RETIRED")) {
                    restingField = visit;
                    if (harvesting) {
                        var result = visit.reviewFood(now);
                        publish(result);
                        retiredField = visit;
                        var dispatched = shift.afterCrops(visit, now);
                        currentField = null;
                        cooking = true;
                        publish(Map.of("tick", now, "command", "CROP_STATION_REVIEW",
                                "requests", dispatched.needs().stream().map(work -> work.payload().toString()).toList()));
                        var offer = shift.proposeDelivery(dispatched);
                        if (offer.isPresent()) postDelivery(dispatched, shift.dispatch(dispatched, offer.orElseThrow()), now);
                        else if (resumePrepared(dispatched, now)) return;
                        else if (result.timberAdmitted() > 0) postTimber(shift.scheduleTimber(dispatched, visit.knownForest(), now), now);
                        else {
                            var stock = dispatched.stock();
                            var steps = stock.allocations().plan().stream().flatMap(plan -> plan.steps().stream());
                            publish(Map.of("tick", now, "command", "PRODUCTION_READINESS",
                                    "plans", steps.map(step -> step.producer().subject().value() + "/"
                                            + step.recipe().value() + "/" + step.phase().name() + "/staged=" + step.preparation().isPresent()).toList(),
                                    "ports", dispatched.stations().stream().map(port -> port.station().id().value()
                                            + "/free=" + port.canPrepare() + "/declared=" + port.supply().map(order -> order.recipe().value()).orElse("idle")).toList(),
                                    "stores", new TreeMap<>(OwnedStockAvailability.stored(stock, map.stores))));
                            stop("HARVEST_VISIT_DONE", now);
                        }
                    }
                }
                else postField(visit, reading.wake());
            });
        }

        RunCheckpoint checkpoint(long boundary, ScenarioRun.Scenario scenario, String revision) {
            return new RunCheckpoint(8, RunCheckpoint.METHOD, boundary, scenario, shift.miningDigests(), revision,
                    map.world.canonicalSha256(), map.rules.contentSha256(), openingVisits, events.hash(),
                    ScenarioRun.sha(decisions.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    ScenarioRun.sha(days.snapshot().getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    ScenarioRun.sha(shift.household.book.balance(stock()).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    ScenarioRun.sha(shift.household.book.receipts().getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    stock().revision(), ScenarioRun.sha(ResourceStockCodec.snapshot(stock())),
                    shift.household.view().revision(), ScenarioRun.sha(SettlementActivityCodec.snapshot(shift.household.view())),
                    ScenarioRun.sha(instruments.csv(boundary).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    shift.household.frontier(), queue.frontier());
        }

        long skipped;
        long candidates;
        long shadowBarrier;

        long idleBarrier(long now, long end, RunCheckpoint restore) {
            // Every physical owner retains tick visits while a worker holds authority.
            if (shift == null || !days.idle()) return now;
            long barrier = Math.min(end, Math.min(queue.due(), shift.household.due()));
            if (restore != null && restore.tick() > now) barrier = Math.min(barrier, restore.tick());
            long day = map.rules.residentLife().dayTicks();
            barrier = Math.min(barrier, (now / day + 1) * day);
            if (restingField != null) {
                long period = map.world.ruleset().cadence().resourceGrowthStageInterval();
                barrier = Math.min(barrier, Math.ceilDiv(now, period) * period);
            }
            if (barrier < now) throw new IllegalStateException("past-due source in workshop at " + now
                    + " queue=" + queue.due() + " meals=" + shift.household.due());
            return barrier;
        }

        void advanceIdle(VirtualClock clock, RunCheckpoint restore, String mode) {
            if (mode.equals("tick") || !clock.ready() || stoppedAt >= 0) return;
            long next = idleBarrier(clock.now(), clock.end(), restore);
            if (checkpointInterval > 0)
                next = Math.min(next, (clock.now() / checkpointInterval + 1) * checkpointInterval);
            if (clock.now() < shadowBarrier) {
                if (next < shadowBarrier) throw new IllegalStateException("unexpected wake before " + shadowBarrier);
                return;
            }
            if (next == clock.now()) return;
            long span = next - clock.now();
            candidates += span;
            if (mode.equals("shadow")) {
                shadowBarrier = next;
                return;
            }
            days.observeIdleUntil(next, shift.household);
            queue.skipEmptyUntil(next);
            clock.advanceTo(next);
            skipped += span;
            emptyTurns += span;
        }

        void run(long end, RunCheckpoint restore, ScenarioRun.Scenario scenario, String revision, String mode,
                java.util.function.Consumer<RunCheckpoint> save) {
            var clock = new VirtualClock(0, end);
            try {
                while (clock.ready() && stoppedAt < 0) {
                    if (restore != null && clock.now() == restore.tick()) {
                        shift.reopenMiningOwners();
                        restore.verify(checkpoint(clock.now(), scenario, revision));
                    }
                    if (checkpointInterval > 0 && clock.now() > (restore == null ? 0 : restore.tick())
                            && clock.now() % checkpointInterval == 0)
                        save.accept(checkpoint(clock.now(), scenario, revision));
                    if (restingField != null && clock.now() % map.world.ruleset().cadence().resourceGrowthStageInterval() == 0) {
                        long tick = clock.now();
                        send(tick, TurnQueue.Lane.INPUT, "growth", () -> restingField.grow(tick).ifPresent(point -> {
                            publish(point);
                            if (point.crop().equals("MATURE")) {
                                if (!map.world.ruleset().equals(map.rules)) {
                                    stop("MATURE", tick);
                                    return;
                                }
                                var field = restingField;
                                var plan = field.reviewFood(tick);
                                publish(plan);
                                if (!plan.harvestAdmitted()) {
                                    blockedHarvest = plan;
                                    stop("MATURE", tick);
                                    return;
                                }
                                harvesting = true;
                                long begin = field.nextShift(tick);
                                restingField = null;
                                send(begin, TurnQueue.Lane.REVIEW, "field-admission", () -> {
                                    field.revisit(begin);
                                    postField(field, begin);
                                });
                            }
                        }));
                    }
                    if (queue.due() > clock.now()) emptyTurns++;
                    sent = Math.addExact(sent, queue.closeTurn(clock.now(), 256));
                    if (shift != null) {
                        shift.verifyArrival(queue);
                        days.observe(clock.now(), shift.household, stock());
                    }
                    clock.finishTick();
                    advanceIdle(clock, restore, mode);
                }
                if (restore != null && stoppedAt >= 0 && stoppedAt < restore.tick())
                    throw new IllegalArgumentException("replay stopped before checkpoint");
            } finally {
                if (shift != null) shift.close();
            }
        }
    }

    private static final class CheckpointSeries {
        final Path target;
        final long dayTicks;
        final Path scenario;
        long last;

        CheckpointSeries(Path output, long dayTicks, Path scenario) {
            target = output.resolve("checkpoints");
            this.dayTicks = dayTicks;
            this.scenario = scenario;
        }

        void publish(RunCheckpoint state) {
            if (state.tick() <= last) throw new IllegalStateException("reversed checkpoint series");
            try {
                if (last == 0) Files.createDirectory(target);
                state.publish(target, dayTicks, scenario);
                last = state.tick();
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
    }

    static int run(WorkshopMap map, ScenarioRun.Scenario scenario, long end, Path target, PrintStream output,
            RunCheckpoint restore, Path scenarioFile, String mode, PublicationJournal.Mode export, int openingVisits, long checkpointInterval) throws IOException {
        String revision;
        try (var version = WorkshopProbe.class.getResourceAsStream("/pm-sim-source.txt")) {
            if (version == null) throw new IOException("missing simulation revision");
            revision = new String(version.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII).strip();
        }
        if (restore != null && !revision.equals(restore.revision()))
            throw new IllegalArgumentException("checkpoint revision differs from simulation build");
        var measurements = new RunCost();
        long start = System.nanoTime();
        var destination = target.resolve("events.jsonl");
        Driver driver;
        long initialized;
        var barriers = new CheckpointSeries(target, map.rules.residentLife().dayTicks(), scenarioFile);
        var staging = Files.createTempFile(target, ".publishing-", ".part");
        try {
            try (var journal = new PublicationJournal(staging, export)) {
                driver = new Driver(map, scenario.profile(), journal, openingVisits, checkpointInterval);
                initialized = System.nanoTime();
                var identities = new Random(scenario.seed());
                DecisionIdentifiers.withSource(() -> new UUID(identities.nextLong(), identities.nextLong()),
                        () -> driver.run(end, restore, scenario, revision, mode, barriers::publish));
            } catch (UncheckedIOException failure) {
                throw failure.getCause();
            }
            Files.move(staging, destination, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(staging);
        }
        long finished = System.nanoTime();
        long elapsed = finished - start;
        if (scenario.profile().equals("workshop-continuous") && driver.stoppedAt < 0) {
            var state = driver.checkpoint(end, scenario, revision);
            barriers.publish(state);
        }
        Files.writeString(target.resolve("decisions.jsonl"), driver.decisions, StandardOpenOption.CREATE_NEW);
        Files.writeString(target.resolve("daily.csv"), driver.days.snapshot(), StandardOpenOption.CREATE_NEW);
        var transfers = driver.shift == null ? new CustodyBook(map.stock) : driver.shift.household.book;
        Files.writeString(target.resolve("flows.csv"), transfers.balance(driver.shift == null ? map.stock : driver.stock()), StandardOpenOption.CREATE_NEW);
        Files.writeString(target.resolve("stock-receipts.jsonl"), transfers.receipts(), StandardOpenOption.CREATE_NEW);
        Files.writeString(target.resolve("tools.csv"), driver.instruments.csv(driver.stoppedAt < 0 ? end : driver.stoppedAt + 1),
                StandardOpenOption.CREATE_NEW);
        var manifest = new TreeMap<String, Object>();
        manifest.put("revision", revision);
        manifest.put("lastCheckpointTick", barriers.last);
        manifest.put("replayedPrefixTicks", restore == null ? 0 : restore.tick());
        manifest.put("scenario", scenario);
        manifest.put("schema", 1);
        manifest.put("policy", map.rules.id());
        manifest.put("policySha256", map.rules.contentSha256());
        manifest.put("geometry", map.world.canonicalSha256());
        manifest.put("bootstrap", map.world.ruleset().id());
        manifest.put("terrainInput", map.world.terrain().surveyedTerrain().isPresent()
                ? "synthetic plain, declared climate and mineral face, no game capture" : "uniform workshop control");
        manifest.put("biology", map.world.ruleset().id());
        manifest.put("livingClock", "per-person thresholds and COLD meal visits; no rest, illness or mortality owner");
        manifest.put("fieldCount", map.fieldCells);
        manifest.put("standingLogs", map.grove.stream().flatMap(owner -> owner.sources().values().stream())
                .mapToInt(site -> site.tree().remaining()).sum());
        manifest.put("openingBoards", OwnedStockAvailability.stored(map.stock, map.stores).getOrDefault("minecraft:oak_planks", 0));
        manifest.put("openingGrain", OwnedStockAvailability.stored(map.stock, map.stores).getOrDefault("minecraft:wheat", 0));
        boolean continuous = scenario.profile().equals("workshop-continuous");
        boolean incomplete = continuous && driver.stoppedAt >= 0 && driver.stoppedAt + 1 < end;
        manifest.put("status", incomplete ? "BLOCKED" : driver.status);
        manifest.put("requestedEndExclusive", end);
        if (incomplete) manifest.put("lastSupportedBoundary", driver.status);
        if (driver.blockedHarvest != null) manifest.put("blockedHarvest", driver.blockedHarvest);
        manifest.put("mealSignals", "serialized by settlement publication, one retained notification per waiting resident");
        manifest.put("flowCoverage", "fungible custody of this settlement including actors and stations; see tools.csv for exact implements");
        manifest.put("openingVisits", openingVisits);
        manifest.put("openingSearch", "native visits per dispatch at genesis; one home, no competing quotation");
        manifest.put("clock", mode);
        manifest.put("settlementId", map.home.value());
        manifest.put("isolation", "separate world and owner namespace per run, no inter-home traffic");
        manifest.put("calendarDayTicks", map.rules.residentLife().dayTicks());
        manifest.put("dailyBasis", "post-review [t,t+1), current authority grants, static six-person roster; no parallel settlements");
        manifest.put("scope", "authored workshop, one isolated settlement, no native projection");
        manifest.put("traceSha256", driver.events.hash());
        manifest.put("journal", export.name().toLowerCase(Locale.ROOT));
        manifest.put("publications", driver.events.count());
        manifest.put("retainedPublications", driver.events.retained());
        manifest.put("exportedSha256", ExperimentComparison.digest(destination));
        manifest.put("endExclusive", driver.stoppedAt < 0 ? end : driver.stoppedAt + 1);
        manifest.put("next", driver.queue.due() == Long.MAX_VALUE ? null : driver.queue.due());
        manifest.put("openingTools", map.tools.stream().map(tool -> tool.item().toString()).toList());
        manifest.put("openingLots", map.stock.resources().lots().values().stream().map(Object::toString).sorted().toList());
        manifest.put("openingWorkers", map.living.stream().map(worker -> worker.id().value()).toList());
        manifest.put("closedMeals", driver.diningRounds);
        manifest.put("initialToolDemand", map.openingField.isPresent()
                ? "HouseholdFoodDemand -> OwnedCropDemand -> CultivationWorkload"
                : "two-use equipment fixture");
        manifest.put("minimumScope", "six residents, one warehouse, detached source, no competing work");
        manifest.put("receipts", driver.receipts);
        manifest.put("warehouseBalance", driver.shift == null ? 0 : driver.shift.received());
        Files.writeString(target.resolve("manifest.json"), ScenarioRun.JSON.toJson(manifest), StandardOpenOption.CREATE_NEW);
        var counters = new TreeMap<String, Object>(Map.of(
                "setupNanos", initialized - start, "endpoints", driver.endpoints, "emptyTicks", driver.emptyTurns,
                "commands", driver.sent, "queuePeak", driver.queue.peak(), "hostNanos", elapsed, "skippedTicks", driver.skipped, "candidateTicks", driver.candidates));
        counters.put("journalNanos", driver.events.nanos());
        counters.putAll(measurements.read());
        counters.put("stepNanos", finished - initialized);
        counters.put("runTicks", manifest.get("endExclusive"));
        counters.put("exportNanos", System.nanoTime() - finished);
        Files.writeString(target.resolve("performance.json"), ScenarioRun.JSON.toJson(counters), StandardOpenOption.CREATE_NEW);
        output.println(manifest.get("status") + " " + scenario.profile() + " receipts=" + manifest.get("receipts"));
        if (incomplete) {
            output.println(driver.status + " at " + driver.stoppedAt + " before requested boundary " + end);
            return 3;
        }
        return driver.stoppedAt < 0 && !continuous ? 5 : 0;
    }
}
