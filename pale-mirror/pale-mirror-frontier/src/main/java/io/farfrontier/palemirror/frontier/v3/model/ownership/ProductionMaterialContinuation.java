package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Rechecks the chosen material edges, without selecting another recipe or
 * spending a resource. Expected output is conditional on a real current
 * producer continuation; neither a quota nor an old receipt is inventory. */
public final class ProductionMaterialContinuation {
    private ProductionMaterialContinuation() { }
    /** Diagnostic quantities for one witnessed event. Material readiness is
     * not a worker, station permission, or physical output guarantee. Bound
     * order quantities are reported separately inside the same remainder. */
    public record EventCoverage(String event, String process, Optional<SubjectId> station,
            long outputPerBatch, long fulfilledUnits, long completedBatches, long remainingBatches, long checkedBatches, long boundOrderBatches,
            long availableNow, long confirmedWaiting, long unknown, long lost,
            String reason, Set<String> dependencies, long reviewAtTick) {
        public EventCoverage {
            dependencies = Set.copyOf(dependencies);
            if (outputPerBatch < 1 || fulfilledUnits < 0 || dependencies.size() > 64 || completedBatches < 0 || remainingBatches < 0 || checkedBatches < 0 || checkedBatches > remainingBatches || boundOrderBatches < 0 || boundOrderBatches > checkedBatches
                    || availableNow < 0 || confirmedWaiting < 0 || unknown < 0 || lost < 0
                    || Math.addExact(Math.addExact(availableNow, confirmedWaiting), lost) > checkedBatches
                    || Math.addExact(Math.addExact(availableNow, confirmedWaiting), Math.addExact(unknown, lost)) != remainingBatches)
                throw new IllegalArgumentException("unbalanced material coverage for " + event);
        }
    }
    public record CoverageBalance(long remaining, long checked, long boundOrders, long availableNow, long confirmedWaiting, long unknown, long lost) {
        private CoverageBalance add(EventCoverage event) {
            return new CoverageBalance(Math.addExact(remaining, event.remainingBatches()), Math.addExact(checked, event.checkedBatches()), Math.addExact(boundOrders, event.boundOrderBatches()),
                    Math.addExact(availableNow, event.availableNow()), Math.addExact(confirmedWaiting, event.confirmedWaiting()),
                    Math.addExact(unknown, event.unknown()), Math.addExact(lost, event.lost()));
        }
    }
    public record Assessment(Map<String, Long> awaiting, Set<SubjectId> stations,
            Set<String> results, Map<String, String> unknown, long reviewAtTick, List<EventCoverage> coverage,
            Map<String, CoverageBalance> coverageByProcess) {
        public static final Assessment UNKNOWN = new Assessment(Map.of(), Set.of(), Set.of(), Map.of(), Long.MAX_VALUE);
        public Assessment(Map<String, Long> awaiting, Set<SubjectId> stations, Set<String> results, Map<String, String> unknown, long reviewAtTick) {
            this(awaiting, stations, results, unknown, reviewAtTick, List.of(), Map.of());
        }
        public Assessment(Map<String, Long> awaiting, Set<SubjectId> stations, Set<String> results, Map<String, String> unknown,
                long reviewAtTick, List<EventCoverage> coverage) {
            this(awaiting, stations, results, unknown, reviewAtTick, coverage, Map.of());
        }
        public Assessment {
            awaiting = Map.copyOf(awaiting); stations = Set.copyOf(stations);
            results = Set.copyOf(results); unknown = Map.copyOf(unknown); coverage = coverage == null ? List.of() : List.copyOf(coverage);
            var totals = new TreeMap<String, CoverageBalance>();
            for (var event : coverage) totals.compute(event.process(), (key, before) ->
                    (before == null ? new CoverageBalance(0, 0, 0, 0, 0, 0, 0) : before).add(event));
            coverageByProcess = Map.copyOf(totals);
        }
        public boolean covers(String process, long batches) { return awaiting.getOrDefault(process, 0L) >= batches; }
        public boolean current(long tick) { return tick < reviewAtTick; }
    }
    private record Pool(String item, Optional<String> scope, boolean fuel, Optional<String> event, boolean expected) { }

    static Assessment assess(OwnedProductionDemand.Input input, OwnedProductionDemand.Result selected,
            Map<String, Long> remaining, Map<CanonicalOwnerId, ProductionCompletion> completions) {
        var programme = selected.definition().flatMap(OwnedProductionDemand.Definition::materialProgramme).orElse(null);
        return programme == null ? Assessment.UNKNOWN : assess(input, programme,
                selected.definition().orElseThrow().sourceRequests(), remaining, completions);
    }
    static Assessment assess(OwnedProductionDemand.Input input, ProductionMaterialProgramme programme,
            List<SourceProductionRequest> sourceRequests, Map<String, Long> remaining,
            Map<CanonicalOwnerId, ProductionCompletion> completions) {
        var progress = input.stock().allocations().materialProgress();
        if (programme == null || !progress.complete() || progress.programme().filter(current -> current.equals(programme)).isEmpty())
            return Assessment.UNKNOWN;
        var witness = programme.witness(); var fulfilled = progress.fulfilled();
        var capacities = new HashMap<String, Long>(); var pools = new HashMap<String, Pool>();
        var poolContinuations = new HashMap<String, String>();
        var free = new TreeMap<>(OwnedStockAvailability.stored(input.stock(), input.stores()));
        // Cargo earmarked for an unrelated commitment is not free shared input.
        for (var account : input.stock().resources().accounts().values()) if (input.commitments().earmarkedAccounts().contains(account.id()))
            account.lotQuantities().forEach((lot, count) -> free.computeIfPresent(input.stock().resources().lots().get(lot).itemKind(),
                    (item, quantity) -> Math.max(0, quantity - count)));
        input.commitments().inputs().forEach((item, count) -> free.computeIfPresent(item, (ignored, quantity) -> (int) Math.max(0, quantity - count)));
        free.forEach((item, count) -> add(capacities, pools, "stock:" + item, count, new Pool(item, Optional.empty(), false, Optional.empty(), false)));
        var stations = new HashMap<SubjectId, ProductionStationOwnerState>();
        for (var station : input.stations()) {
            stations.put(station.owner().subject(), station);
            for (var port : List.of(ActorContainerItemOrder.StationPort.INPUT, ActorContainerItemOrder.StationPort.FUEL)) {
                if (port == ActorContainerItemOrder.StationPort.FUEL && station.station().fuelSlot().isEmpty()) continue;
                var account = input.stock().resources().accounts().get(ContainerResourceAccounts.id(station.station().custody(port)));
                if (account == null) continue;
                for (var lot : account.lotQuantities().keySet()) {
                    String item = input.stock().resources().lots().get(lot).itemKind();
                    String id = "port:" + account.id() + "/" + item;
                    if (!pools.containsKey(id)) {
                        long quantity = input.stock().resources().unclaimedQuantity(account.id(), input.home(), item);
                        if (port == ActorContainerItemOrder.StationPort.INPUT) {
                            var bound = station.machine().operation().filter(operation -> !operation.transformed()
                                    && operation.materialsPresent(input.stock().resources())).flatMap(operation -> operation.inputCustody().materials());
                            if (bound.isPresent()) for (var part : bound.orElseThrow().lots().entrySet())
                                if (input.stock().resources().lots().get(part.getKey()).itemKind().equals(item)) quantity = Math.max(0, quantity - part.getValue());
                        }
                        add(capacities, pools, id, quantity,
                                new Pool(item, Optional.of(station.owner().subject().value()), port == ActorContainerItemOrder.StationPort.FUEL, Optional.empty(), false));
                    }
                }
            }
        }
        var held = new HashMap<SubjectId, ProductionMaterialTransit>(); var ambiguous = new HashSet<SubjectId>();
        for (var transit : input.materialTransits()) {
            var account = transit.portion().sourceAccountId();
            var previous = held.putIfAbsent(account, transit);
            if (previous != null && !previous.equals(transit)) ambiguous.add(account);
        }
        var storage = OwnedStockAvailability.supplyCustodies(input.home(), input.stores());
        for (var transit : held.values()) {
            var portion = transit.portion();
            if (ambiguous.contains(portion.sourceAccountId()) || input.commitments().earmarkedAccounts().contains(portion.sourceAccountId())) continue;
            long quantity = transit.heldQuantity(input.stock().resources(), input.home());
            Optional<String> scope = Optional.empty(); boolean fuel = false;
            if (transit.order().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation destination) {
                if (!stations.containsKey(destination.spec().id()) || destination.port() == ActorContainerItemOrder.StationPort.OUTPUT) continue;
                scope = Optional.of(destination.spec().id().value()); fuel = destination.port() == ActorContainerItemOrder.StationPort.FUEL;
            } else if (!storage.contains(portion.destinationCustody())) continue;
            // Attached cargo may also be in the general storage projection.
            // Move its declared held portion between these hypothetical pools;
            // do not count another copy of those same canonical units.
            if (portion.sourceCustody() instanceof ResourceCustody.Container container && storage.contains(container)) {
                String shared = "stock:" + portion.itemKind();
                capacities.computeIfPresent(shared, (ignored, count) -> Math.max(0, count - quantity));
            }
            String id = "transit:" + portion.sourceAccountId();
            add(capacities, pools, id, quantity, new Pool(portion.itemKind(), scope, fuel, Optional.empty(), true));
            poolContinuations.put(id, transit.continuationKey());
        }
        var requests = new HashMap<SourceProductionRequest.Use, SourceProductionRequest>();
        sourceRequests.forEach(request -> requests.put(request.use(), request));
        var pursued = new HashMap<SourceProductionRequest.Use, Set<String>>();
        var sourceReviews = new HashMap<SourceProductionRequest.Use, Long>();
        for (var pursuit : input.sourcePursuits()) {
            var request = requests.get(pursuit.source());
            if (request == null || pursuit.quantity() != request.quantity()
                    || pursuit.actualUse().filter(use -> !ProductionMaterialProgramme.Source.of(request).accepts(use)).isPresent()) continue;
            pursued.computeIfAbsent(request.use(), ignored -> new TreeSet<>()).add(pursuit.resultKey());
            if (pursuit.preparation().isPresent() && pursuit.preparation().orElseThrow().dependency() instanceof OwnerReviewDependency review
                    && review.deadline().isPresent()) sourceReviews.merge(request.use(), review.deadline().getAsLong(), Math::min);
        }
        var demanded = new TreeMap<String, Long>(); var eligibility = new HashMap<String, Map<String, Long>>();
        var allowed = new HashMap<>(remaining); var supported = new TreeMap<String, Long>();
        var failed = new HashSet<String>(); var unknown = new TreeMap<String, String>();
        var results = new TreeSet<String>();
        var supportedStations = new HashSet<SubjectId>(); var failedStations = new HashSet<SubjectId>();
        var boundOutputs = new HashSet<SubjectId>(); var supportedEvents = new HashSet<String>();
        var currentHeat = new HashMap<String, Long>();
        var coverage = new ArrayList<EventCoverage>();
        var confirmedProducers = new HashMap<String, Set<String>>();
        var producerReviews = new HashMap<String, Long>();
        long reviewAtTick = Long.MAX_VALUE;
        for (var pursuit : input.sourcePursuits()) if (pursuit.preparation().isPresent()
                && pursuit.preparation().orElseThrow().dependency() instanceof OwnerReviewDependency review
                && review.deadline().isPresent() && review.deadline().getAsLong() > input.tick())
            reviewAtTick = Math.min(reviewAtTick, review.deadline().getAsLong());
        stations.values().forEach(station -> currentHeat.put(station.owner().subject().value(), station.machine().burnRemaining(input.tick())));
        var requirements = new HashMap<String, List<Integer>>();
        for (int i = 0; i < witness.requirements().size(); i++) {
            final int index = i;
            witness.requirements().get(i).event().ifPresent(event -> requirements.computeIfAbsent(event, ignored -> new ArrayList<>()).add(index));
        }
        var transfers = new HashMap<Integer, List<ProductionMaterialWitness.Transfer>>();
        witness.transfers().forEach(flow -> transfers.computeIfAbsent(flow.consumer(), ignored -> new ArrayList<>()).add(flow));
        var heat = new HashMap<String, ProductionMaterialWitness.HeatTransfer>(); witness.heat().forEach(flow -> heat.put(flow.consumer(), flow));
        for (var event : witness.events().stream().sorted(Comparator.comparingInt(ProductionMaterialWitness.Event::rank)
                .thenComparingLong(ProductionMaterialWitness.Event::startsAt).thenComparing(ProductionMaterialWitness.Event::id)).toList()) {
            var producer = programme.producers().get(event.id());
            String process = producer instanceof ProductionMaterialProgramme.Source source ? source.use().process()
                    : producer instanceof ProductionMaterialProgramme.Station station ? station.recipe() : event.process();
            long completed = Math.min(event.batches(), fulfilled.getOrDefault(event.id(), 0L) / (event.output() / event.batches()));
            Optional<ProductionCompletion> completion = Optional.empty();
            if (producer instanceof ProductionMaterialProgramme.Station binding && stations.containsKey(binding.station())) {
                var station = stations.get(binding.station());
                completion = Optional.ofNullable(completions.get(station.owner())).filter(value -> value.recipe().value().equals(binding.recipe())
                        && !boundOutputs.contains(value.output()) && value.matches(station, input.stock())
                        && progress.orders().containsKey(value.output()));
            }
            Optional<StationSupplyOrder> order = completion.flatMap(ProductionCompletion::preparation);
            if (completion.isEmpty() && producer instanceof ProductionMaterialProgramme.Station binding && stations.containsKey(binding.station()))
                order = StationSupplyPlanning.promisedOrder(stations.get(binding.station()), input.stock())
                        .filter(value -> value.recipe().value().equals(binding.recipe()) && !boundOutputs.contains(value.output())
                                && progress.orders().containsKey(value.output()));
            long batches = Math.min(event.batches() - completed, completion.map(value -> value.outputQuantity() / (event.output() / event.batches()))
                    .orElse(order.map(value -> (long) value.batches()).orElse(allowed.getOrDefault(process, 0L))));
            var area = producer instanceof ProductionMaterialProgramme.Station binding ? Optional.of(binding.station()) : Optional.<SubjectId>empty();
            long eventRemaining = event.batches() - completed;
            long perBatch = event.output() / event.batches();
            long fulfilledUnits = Math.min(event.output(), fulfilled.getOrDefault(event.id(), 0L));
            boolean exactUnits = event.output() % event.batches() == 0 && fulfilledUnits % perBatch == 0;
            long bound = completion.isPresent() || order.isPresent() ? batches : 0;
            if (batches == 0) {
                coverage.add(new EventCoverage(event.id(), process, area, perBatch, fulfilledUnits, completed, eventRemaining, 0, 0,
                        0, 0, eventRemaining, 0, eventRemaining == 0 ? "COMPLETE" : "REMAINDER_NOT_BOUND", Set.of(), Long.MAX_VALUE));
                continue;
            }
            if (completion.isPresent()) boundOutputs.add(completion.orElseThrow().output());
            else if (order.isPresent()) boundOutputs.add(order.orElseThrow().output());
            else allowed.merge(process, -batches, Math::addExact);
            String failure = null; boolean waiting = false; long heatDraw = 0;
            boolean unboundExpected = false;
            long eventReview = Long.MAX_VALUE;
            var dependencies = new TreeSet<String>();
            var currentFuels = new HashMap<Integer, Long>();
            boolean running = completion.flatMap(ProductionCompletion::operation).isPresent();
            if (producer instanceof ProductionMaterialProgramme.Source source) {
                if (!pursued.containsKey(source.use())) failure = "SOURCE_CONTINUATION_UNKNOWN";
                else {
                    waiting = true; results.addAll(pursued.get(source.use()));
                    unboundExpected |= !retainDependencies(dependencies, pursued.get(source.use()));
                    eventReview = Math.min(eventReview, sourceReviews.getOrDefault(source.use(), Long.MAX_VALUE));
                }
            } else if (producer instanceof ProductionMaterialProgramme.Station binding) {
                var station = stations.get(binding.station());
                if (station == null) failure = "STATION_MISSING";
                else if (!StationSupplyPlanning.accepts(input.rules(), station) && completion.isEmpty() && (order.isEmpty() || station.machine().operation().filter(value -> !value.transformed()).isPresent()))
                    failure = "CURRENT_COMPLETION_REQUIRES_RECONCILIATION";
                else if (running && station.machine().operation().filter(value -> value.materialsPresent(input.stock().resources())).isEmpty())
                    failure = "CURRENT_COMPLETION_INPUT_LOST";
                else if (input.rules().production().recipes().stream().noneMatch(recipe -> recipe.id().value().equals(binding.recipe())
                        && input.rules().production().supports(station.station(), recipe))) failure = "STATION_RECIPE_CHANGED";
            } else failure = "PRODUCER_UNKNOWN";
            if (failure == null && (completion.isPresent() || order.isPresent()) && producer instanceof ProductionMaterialProgramme.Station binding) {
                var station = stations.get(binding.station()); var recipe = input.rules().production().require(new ProductionRecipe.Id(binding.recipe()));
                int speed = StationSupplyPlanning.provisioningSpeed(input.rules(), recipe, input.workers());
                if (speed == 0 && recipe.processingMode() != ProductionRecipe.ProcessingMode.AUTOMATIC) failure = "COMPLETION_WORKER_UNAVAILABLE";
                if (recipe.requiresCombustion() && failure == null) {
                    long neededHeat = running ? ProductionFuelPolicy.remainingBurnTicks(input.rules().workCatalog(), recipe, station.machine(), speed > 0 ? speed : 1000, input.tick())
                            : Math.multiplyExact(batches, ProductionFuelPolicy.batchBurnTicks(input.rules().workCatalog(), recipe, speed > 0 ? speed : 1000));
                    heatDraw = Math.min(neededHeat, currentHeat.getOrDefault(binding.station().value(), 0L));
                    neededHeat -= heatDraw;
                    for (int index : requirements.getOrDefault(event.id(), List.of())) {
                        var need = witness.requirements().get(index);
                        if (need.use() != ProductionMaterialWitness.Use.FUEL) continue;
                        long burn = input.rules().production().requireFuel(need.item()).burnTicks();
                        long count = Math.min(need.quantity(), Math.ceilDiv(neededHeat, burn));
                        currentFuels.put(index, count); neededHeat = Math.max(0, neededHeat - Math.multiplyExact(count, burn));
                    }
                    if (neededHeat > 0) failure = "COMPLETION_EXCEEDS_SELECTED_HEAT";
                }
            }
            var additions = new TreeMap<String, Long>(); var candidates = new HashMap<String, Map<String, Long>>();
            if (failure == null) for (int index : requirements.getOrDefault(event.id(), List.of())) {
                var need = witness.requirements().get(index);
                if (running && need.use() == ProductionMaterialWitness.Use.INPUT) continue;
                long quantity = currentFuels.getOrDefault(index, Math.ceilDiv(Math.multiplyExact(need.quantity(), batches), event.batches()));
                if (quantity == 0) continue;
                var ids = new HashMap<String, Long>();
                // Past effects can consume any of the originally assigned
                // inputs. The residual is not the prefix of that old list.
                for (var transfer : transfers.getOrDefault(index, List.of())) {
                    var source = witness.supplies().get(transfer.source());
                    for (var pool : pools.entrySet()) {
                        var value = pool.getValue();
                        if (!value.item().equals(need.item())) continue;
                        if (value.event().isPresent()) {
                            if (!value.event().equals(source.event())) continue;
                            ids.merge(pool.getKey(), transfer.quantity(), Math::addExact);
                        } else {
                            if (value.scope().isPresent() && (!value.scope().equals(need.scope()) || value.fuel() != (need.use() == ProductionMaterialWitness.Use.FUEL))) continue;
                            ids.put(pool.getKey(), quantity);
                        }
                        waiting |= value.expected();
                        if (poolContinuations.containsKey(pool.getKey())) {
                            String continuation = poolContinuations.get(pool.getKey());
                            results.add(continuation); unboundExpected |= !retainDependencies(dependencies, Set.of(continuation));
                        } else if (value.event().isPresent()) {
                            var proof = confirmedProducers.get(value.event().orElseThrow());
                            if (proof == null) unboundExpected = true;
                            else {
                                unboundExpected |= !retainDependencies(dependencies, proof);
                                eventReview = Math.min(eventReview, producerReviews.getOrDefault(value.event().orElseThrow(), Long.MAX_VALUE));
                            }
                        } else if (value.expected()) unboundExpected = true;
                    }
                }
                String id = event.id() + "/" + index;
                additions.put(id, quantity); candidates.put(id, Map.copyOf(ids));

            }
            if (failure == null && completion.isEmpty() && order.isEmpty() && heat.containsKey(event.id())) {
                var flow = heat.get(event.id());
                boolean expectedHeat = flow.predecessor().filter(supportedEvents::contains).isPresent();
                boolean presentHeat = currentHeat.getOrDefault(flow.scope(), 0L) >= flow.quantity();
                if (!expectedHeat && !presentHeat) failure = "DATED_HEAT_NO_LONGER_SUPPORTED";
                if (!expectedHeat && presentHeat) heatDraw = flow.quantity();
                waiting |= expectedHeat;
                if (expectedHeat) {
                    var predecessor = flow.predecessor().orElseThrow();
                    var proof = confirmedProducers.get(predecessor);
                    if (proof == null) unboundExpected = true;
                    else {
                        unboundExpected |= !retainDependencies(dependencies, proof);
                        eventReview = Math.min(eventReview, producerReviews.getOrDefault(predecessor, Long.MAX_VALUE));
                    }
                }
            }
            if (failure == null) {
                var total = new TreeMap<>(demanded); total.putAll(additions);
                var edges = new HashMap<>(eligibility); edges.putAll(candidates);
                if (SharedCapacityAllocation.boundedDeficit(capacities, edges, total) != 0) failure = "SELECTED_INPUT_UNAVAILABLE";
                else { demanded = total; eligibility = edges; }
            }
            if (failure != null) {
                failed.add(process); unknown.put(event.id(), failure);
                if (producer instanceof ProductionMaterialProgramme.Station station) failedStations.add(station.station());
                // A known broken running input or changed declared recipe is
                // stronger than the absence of a confirmed future producer.
                boolean lost = exactUnits && (failure.equals("CURRENT_COMPLETION_INPUT_LOST") || failure.equals("STATION_RECIPE_CHANGED"));
                coverage.add(new EventCoverage(event.id(), process, area, perBatch, fulfilledUnits, completed, eventRemaining, batches, bound,
                        0, 0, eventRemaining - (lost ? batches : 0), lost ? batches : 0, failure, dependencies, eventReview));
                continue;
            }
            if (heatDraw > 0 && producer instanceof ProductionMaterialProgramme.Station station) {
                long heatReview = Math.addExact(input.tick(),
                        Math.max(1, currentHeat.getOrDefault(station.station().value(), 0L) - heatDraw + 1));
                reviewAtTick = Math.min(reviewAtTick, heatReview);
                eventReview = Math.min(eventReview, heatReview);
                currentHeat.merge(station.station().value(), -heatDraw, Math::addExact);
            }
            if (waiting) {
                supported.merge(process, batches, Math::addExact);
                if (producer instanceof ProductionMaterialProgramme.Station station) supportedStations.add(station.station());
            }
            long available = exactUnits && !waiting ? batches : 0;
            long conditional = exactUnits && waiting && !unboundExpected && !dependencies.isEmpty() ? batches : 0;
            coverage.add(new EventCoverage(event.id(), process, area, perBatch, fulfilledUnits, completed, eventRemaining, batches, bound,
                    available, conditional, eventRemaining - available - conditional, 0,
                    !exactUnits ? "NONEXACT_OUTPUT_UNIT"
                            : waiting ? conditional > 0 ? "BOUND_MATERIAL_WAIT" : "CONDITIONAL_MATERIAL_UNRESOLVED" : "MATERIAL_FEASIBLE_NOW",
                    dependencies, eventReview));
            // Only actual bound activity may support the dependency identity
            // of a later event. A feasible hypothetical event is not an
            // admitted producer, and its output date remains unconfirmed.
            if (exactUnits && !unboundExpected && (producer instanceof ProductionMaterialProgramme.Source || bound > 0)) {
                var proof = new TreeSet<>(dependencies);
                completion.ifPresent(value -> proof.add("station-completion:" + value.producer() + "/" + value.output()));
                order.ifPresent(value -> proof.add("station-order:" + value.intent()));
                if (!proof.isEmpty() && proof.size() <= 64) { confirmedProducers.put(event.id(), Set.copyOf(proof)); producerReviews.put(event.id(), eventReview); }
            }
            // Original leftover heat is not the remainder after some of this
            // event has already completed and its combustion may have cooled.
            if (completed == 0 && batches == event.batches() && !running) supportedEvents.add(event.id());
            add(capacities, pools, "event:" + event.id(), Math.multiplyExact(event.output() / event.batches(), batches),
                    new Pool(event.product(), Optional.empty(), false, Optional.of(event.id()), true));
        }
        failed.forEach(supported::remove); supportedStations.removeAll(failedStations);
        return new Assessment(supported, supportedStations, results, unknown, reviewAtTick, coverage);
    }
    private static boolean retainDependencies(TreeSet<String> retained, Collection<String> evidence) {
        boolean complete = true;
        for (String key : evidence) if (retained.add(key) && retained.size() > 64) {
            retained.pollLast(); complete = false;
        }
        return complete;
    }
    private static void add(Map<String, Long> capacities, Map<String, Pool> pools, String id, long quantity, Pool pool) {
        if (quantity > 0) { capacities.put(id, quantity); pools.put(id, pool); }
    }
}
