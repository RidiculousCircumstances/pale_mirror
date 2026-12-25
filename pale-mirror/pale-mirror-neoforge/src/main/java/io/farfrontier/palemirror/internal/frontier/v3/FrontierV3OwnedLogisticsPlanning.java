package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.DeliveryWorkSelection.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** One request-owned calculation per transfer/profile, followed by worker
 * matching. It owns neither resident authority nor stock reservations. */
final class FrontierV3OwnedLogisticsPlanning {
    record PreparationEvent(String phase, String reason, java.util.function.Supplier<Map<String, Object>> facts) { }
    record PreparationState(CargoDeliveryNeed need, UnitNavigationProfile profile, PedestrianPreparationWaitIndex.Key key,
            long lifetime, String phase, Optional<OwnerWait> condition, OptionalLong retryAtTick, String failure) { }
    private record Completion(Object future, long atNanos) { }
    private static final java.util.concurrent.atomic.AtomicLong LIFETIMES = new java.util.concurrent.atomic.AtomicLong();
    private static final class Planning extends DeliveryWorkSelection.Preparation {
        final long lifetime = LIFETIMES.incrementAndGet();
        final PedestrianPreparationWaitIndex.Key key;
        FrontierV3DelayTrace.Task trace = FrontierV3DelayTrace.Task.OFF;
        volatile Completion completed;
        boolean waitingForWorker;
        PreparedJob offer;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        final FrontierV3PreparationContinuation continuation = new FrontierV3PreparationContinuation();
        long readyWaitMillis = -1;
        Planning(Input input, Need selected) {
            super(input, selected);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.owner().owner().subject()),
                    new CommandId("executor:delivery-plan/" + UUID.nameUUIDFromBytes(selected.key().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        }
    }
    private final Runnable ready, preparedReady;
    private final java.util.function.Consumer<PreparationEvent> observer;
    private final Map<Key, Planning> tasks = new LinkedHashMap<>();
    private final Map<Key, PreparationState> failures = new LinkedHashMap<>();
    private final Map<Key, Long> retryAfter = new HashMap<>();
    private final DeliveryTurns discovery = new DeliveryTurns();
    private final DeliveryTurns completions = new DeliveryTurns();
    private Input witness;
    private Set<UnitNavigationProfile> readyProfiles = Set.of();
    private Planning observed;
    FrontierV3OwnedLogisticsPlanning(Runnable ready, Runnable preparedReady, java.util.function.Consumer<PreparationEvent> observer) {
        this.ready = ready; this.preparedReady = preparedReady; this.observer = observer;
    }
    private List<Need> currentNeeds(Input input) {
        if (witness != null && witness.geometry().bootstrap() != input.geometry().bootstrap()) clear("WITNESS_BOOTSTRAP");
        if (witness != null && (witness.stock().revision() != input.stock().revision() || !witness.needs().equals(input.needs())
                || !witness.workers().equals(input.workers()) || !KnownPedestrianRouteKnowledge.sameGeometryInputs(witness.geometry(), input.geometry()))) retryAfter.clear();
        witness = input;
        readyProfiles = input.workers().stream().filter(worker -> DeliveryWorkSelection.eligibleWorker(input, worker.body().location().navigationProfile(), worker))
                .map(worker -> worker.body().location().navigationProfile()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        var profiles = input.workers().stream().filter(worker -> worker.authority().alive()).map(worker -> worker.body().location().navigationProfile()).distinct().toList();
        var needs = input.needs().stream().flatMap(value -> value.remainingAfter(input.owner().jobs().values(), input.stock().allocations()).stream()).distinct()
                .flatMap(need -> profiles.stream().map(profile -> new Need(need, profile))).toList();
        var keys = needs.stream().map(Need::key).collect(java.util.stream.Collectors.toSet());
        tasks.entrySet().removeIf(entry -> { if (keys.contains(entry.getKey())) return false; event("RETIRED", "REQUEST_OR_PROFILE_WITHDRAWN", entry.getValue()); retire(entry.getValue()); return true; });
        retryAfter.keySet().retainAll(keys);
        failures.keySet().retainAll(keys);
        return needs;
    }
    Optional<LogisticsJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick, boolean canAdmit) {
        var needs = currentNeeds(input);
        var candidates = discovery.preferred(needs.stream().filter(need -> runnable(need, tick, canAdmit)).toList());
        var selected = candidates.isEmpty() ? Optional.<Need>empty() : discovery.turn(candidates).nextReady(candidates,
                Need::key, need -> continuation(tasks.get(need.key()), canAdmit));
        return selected.flatMap(need -> advanceSelected(environment, input, tick, canAdmit, need, needs));
    }
    Optional<LogisticsJob> advanceCompleted(FrontierV3ResidentEnvironment environment, Input input, long tick, boolean canAdmit) {
        var needs = currentNeeds(input);
        var candidates = completions.preferred(needs.stream().filter(need -> continuation(tasks.get(need.key()), canAdmit)).toList());
        var selected = candidates.isEmpty() ? Optional.<Need>empty() : completions.turn(candidates).next(candidates, Need::key);
        return selected.flatMap(need -> advanceSelected(environment, input, tick, canAdmit, need, needs));
    }
    // Discovery and ready-result admission run independently. Sharing the alternation
    // lets a regular sequence of calls repeatedly spend one lane's turn in the other.
    private static final class DeliveryTurns {
        private final EnumMap<CargoDeliveryNeed.Priority, FrontierV3FairTurn<Key>> turns = new EnumMap<>(CargoDeliveryNeed.Priority.class);
        private boolean ordinaryNext;
        private boolean partialNext;
        private boolean laterNext;
        FrontierV3FairTurn<Key> turn(List<Need> needs) {
            return turns.computeIfAbsent(needs.getFirst().value().priority(), ignored -> new FrontierV3FairTurn<>());
        }
        List<Need> preferred(List<Need> runnable) {
            return dated(preferredPriority(runnable));
        }
        private List<Need> dated(List<Need> candidates) {
            long first = candidates.stream().flatMap(need -> need.value().timing().stream()).mapToLong(CargoDeliveryNeed.Timing::usefulByTick).min().orElse(Long.MAX_VALUE);
            var earliest = candidates.stream().filter(need -> need.value().timing().map(dates -> dates.usefulByTick() == first).orElse(false)).toList();
            if (earliest.isEmpty() || earliest.size() == candidates.size()) return candidates;
            boolean later = laterNext; laterNext = !laterNext;
            return later ? candidates.stream().filter(need -> !earliest.contains(need)).toList() : earliest;
        }
        private List<Need> preferredPriority(List<Need> runnable) {
            var blocking = runnable.stream().filter(need -> need.value().unblocksWork()).toList();
            if (blocking.isEmpty()) return runnable;
            if (blocking.size() < runnable.size()) {
                boolean ordinary = ordinaryNext;
                ordinaryNext = !ordinaryNext;
                if (ordinary) return runnable.stream().filter(need -> !need.value().unblocksWork()).toList();
            }
            var last = blocking.stream().filter(need -> need.value().priority() == CargoDeliveryNeed.Priority.LAST_INPUT).toList();
            if (last.isEmpty() || last.size() == blocking.size()) return blocking;
            boolean partial = partialNext;
            partialNext = !partialNext;
            return partial ? blocking.stream().filter(need -> need.value().priority() == CargoDeliveryNeed.Priority.BLOCKING).toList() : last;
        }
    }
    private Optional<LogisticsJob> advanceSelected(FrontierV3ResidentEnvironment environment, Input input, long tick,
            boolean canAdmit, Need need, List<Need> needs) {
        if (!tasks.containsKey(need.key())) {
            // Different navigation profiles try the same order in succession.
            // A parked profile with no worker gives way to an available one.
            tasks.entrySet().removeIf(entry -> {
                if (!entry.getKey().request().equals(need.key().request())) return false;
                var displaced = entry.getValue();
                event("RETIRED", "WORKER_PROFILE_UNAVAILABLE", displaced);
                retire(displaced);
                return true;
            });
        }
        var cursor = tasks.computeIfAbsent(need.key(), ignored -> new Planning(input, need)); observed = cursor;
        try { return advance(environment, input, tick, cursor, canAdmit); }
        finally {
            // Offers parked on stock. A stock/review publication wakes admission.
            // Ready route dependencies and computation grants use addresses.
            if (needs.stream().anyMatch(other -> !other.key().equals(need.key())
                    && continuation(tasks.get(other.key()), canAdmit))) preparedReady.run();
            if (needs.stream().anyMatch(value -> runnable(value, tick, canAdmit))) ready.run();
        }
    }
    private static boolean completed(Planning cursor) { return cursor != null && cursor.future != null && cursor.continuation.completed(cursor.future); }
    private static boolean continuation(Planning cursor, boolean canAdmit) {
        return cursor != null && (completed(cursor) || cursor.continuation.inputsReady()
                || canAdmit && cursor.offer != null);
    }
    boolean readyContinuation(boolean canAdmit) { return tasks.values().stream().anyMatch(cursor -> continuation(cursor, canAdmit)); }
    private void signalCompleted() { preparedReady.run(); ready.run(); }
    private boolean runnable(Need need, long tick, boolean canAdmit) {
        if (failures.containsKey(need.key())) return false;
        if (tick < retryAfter.getOrDefault(need.key(), Long.MIN_VALUE)) return false;
        var cursor = tasks.get(need.key());
        if (cursor == null) {
            if (!hasEligibleWorker(need.profile())) return false;
            return tasks.values().stream().noneMatch(other -> other.selected.key().request().equals(need.key().request())
                    && (!other.waitingForWorker || hasEligibleWorker(other.selected.profile())));
        }
        if (cursor.offer != null) return canAdmit;
        if (completed(cursor)) return true;
        if (cursor.waitingForWorker) return hasEligibleWorker(need.profile());
        boolean poolChanged = !cursor.latest.workers().equals(witness.workers()) || cursor.latest.stock().revision() != witness.stock().revision();
        return cursor.future == null && (!cursor.continuation.awaitingInputs() || cursor.continuation.inputsReady()
                || poolChanged || !KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, witness.geometry()));
    }
    private boolean hasEligibleWorker(UnitNavigationProfile profile) {
        return readyProfiles.contains(profile);
    }
    private Optional<LogisticsJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick, Planning cursor, boolean canAdmit) {
        if (!FrontierV3DelayTrace.pointsEnabled()) return advancePreparation(environment, input, tick, cursor, canAdmit);
        var request = cursor.selected.value();
        try (var scope = FrontierV3DelayTrace.operation(request.requester(), request.id(), tick, input.owner().revision())) {
            if (cursor.trace.id == 0) {
                cursor.trace = FrontierV3DelayTrace.task("DELIVERY_PREPARATION", request.requester().world().value(), cursor.key.owner());
                cursor.trace.mark("OBSERVED_PREPARATION", cursor.key.command().value(), cursor.lifetime);
            }
            return cursor.trace.call(() -> {
                try (var current = FrontierV3DelayTrace.operation(request.requester(), request.id(), tick, input.owner().revision())) {
                    return advancePreparation(environment, input, tick, cursor, canAdmit);
                }
            });
        }
    }
    private Optional<LogisticsJob> advancePreparation(FrontierV3ResidentEnvironment environment, Input input, long tick, Planning cursor, boolean canAdmit) {
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty();
            harvest(input, tick, cursor, canAdmit);
        }
        if (cursor.offer != null) {
            if (!canAdmit) return Optional.empty();
            var offer = takeOffer(input, tick, cursor);
            if (offer.isPresent()) return offer;
        }
        if (tasks.get(cursor.selected.key()) != cursor || !runnable(cursor.selected, tick, canAdmit)) return Optional.empty();
        cursor.plannedAtTick = tick;
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareAssignedSlices(cursor.key.owner(), cursor.key.command(), ScheduledExecutionUrgency.ORDINARY,
                () -> PedestrianRoutePlanning.forLocalActivityPreparation(() -> FrontierV3ResidentNavigation.captureStep(view, reads,
                        () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> { cursor.latest = input; return cursor.advance(); })))))
                .ifPresent(future -> {
                    cursor.trace.mark("PORTION_GRANTED");
                    if (cursor.waitingForWorker) cursor.trace.mark("WORKER_WAIT_RESUMED");
                    cursor.waitingForWorker = false; cursor.future = future;
                    cursor.continuation.submitted(future, "DELIVERY_PREPARATION", tick,
                            () -> { cursor.completed = new Completion(future, System.nanoTime()); signalCompleted(); });
                });
        return Optional.empty();
    }
    private void harvest(Input input, long tick, Planning cursor, boolean canAdmit) {
        var result = cursor.continuation.read(cursor.future);
        if (result instanceof FrontierV3PreparationContinuation.Result.Failed<PedestrianRoutePlanning.Prepared<Optional<Step>>> failed) {
            var failure = failed.failure();
            failures.put(cursor.selected.key(), new PreparationState(cursor.selected.value(), cursor.selected.profile(), cursor.key, cursor.lifetime,
                    failure.state(), Optional.of(failure.condition()), OptionalLong.empty(), failure.description()));
            event(failure.state(), "CALCULATION_NOT_A_ROUTE_RESULT", cursor);
            tasks.remove(cursor.selected.key()); retire(cursor);
            return;
        }
        var prepared = ((FrontierV3PreparationContinuation.Result.Completed<PedestrianRoutePlanning.Prepared<Optional<Step>>>) result).value();
        var attempt = cursor.continuation.consume(cursor.future); var completion = cursor.completed;
        FrontierV3DelayTrace.observed(cursor.future);
        cursor.readyWaitMillis = completion != null && completion.future() == cursor.future ? Math.max(0, (System.nanoTime() - completion.atNanos()) / 1_000_000) : -1;
        cursor.future = null; event("COMPLETED", "RESULT_READY", cursor);
        if (prepared.observation().result().isPresent()) {
            FrontierV3ResidentNavigation.retainNativeReads(cursor.key, prepared);
            var step = prepared.observation().result().orElseThrow();
            if (step.waitingForWorker()) {
                cursor.waitingForWorker = true;
                cursor.trace.mark("WAITING_FOR_WORKER");
                event("WAITING", "NO_ELIGIBLE_WORKER", cursor);
                return;
            }
            if (step.job().isEmpty()) {
                if (cursor.exhausted) retry(cursor, input, tick, "EXHAUSTED");
                return;
            }
            cursor.offer = step.job().orElseThrow();
            cursor.trace.mark("OFFER_PREPARED");
            String gate = canAdmit ? "READY" : input.owner().stock().isPresent() ? "WAIT_STOCK" : "WAIT_OWNER_REVIEW";
            event("OFFER_PREPARED", gate, cursor);
            return;
        }
        cursor.continuation.awaitInputs(attempt, cursor.key, prepared, "DELIVERY_NAVIGATION_INPUT", tick, this::signalCompleted);
    }
    private Optional<LogisticsJob> takeOffer(Input input, long tick, Planning cursor) {
        var prepared = cursor.offer;
        cursor.offer = null;
        var offered = prepared.job();
        if (!(prepared.regions().size() <= PedestrianGeometryRevision.MAX_REGIONS
                ? KnownPedestrianRouteKnowledge.sameGeometryInputs(prepared.geometry(), input.geometry(), prepared.regions())
                : KnownPedestrianRouteKnowledge.sameGeometryInputs(prepared.geometry(), input.geometry()))) {
            event("RECONSIDERED", "ROUTE_GEOMETRY_CHANGED", cursor);
            return Optional.empty();
        }
        var worker = input.workers().stream().filter(value -> value.body().actorId().equals(offered.actor()) && value.available()
                && value.body().location().supportingSurface().equals(offered.returnTo()) && value.body().location().navigationProfile().equals(cursor.selected.profile())
                && value.authority().generation() == offered.admission().expectedGeneration()).findFirst();
        if (worker.isEmpty()) { event("RECONSIDERED", "WORKER_CHANGED", cursor); return Optional.empty(); }
        var need = input.needs().stream().flatMap(value -> value.remainingAfter(input.owner().jobs().values(), input.stock().allocations()).stream())
                .filter(value -> RequestKey.of(value).equals(cursor.selected.key().request())).findFirst();
        var current = need.flatMap(value -> DeliveryWorkSelection.forCurrentNeed(cursor.selected.value(), value, offered));
        if (current.isPresent() && current.orElseThrow().cargo() instanceof LogisticsJob.Materials material
                && material.trip().following().isPresent() && !DeliveryWorkSelection.sourceCurrent(current.orElseThrow(), input.stock())) {
            var job = current.orElseThrow();
            current = Optional.of(job.cargo(new LogisticsJob.Materials(material.trip().firstOnly()), job.phase()));
        }
        if (current.isEmpty() || !DeliveryWorkSelection.sourceCurrent(current.orElseThrow(), input.stock())) { retry(cursor, input, tick, "NEED_OR_SOURCE_CHANGED"); return Optional.empty(); }
        if (current.orElseThrow().cargo() instanceof LogisticsJob.Materials materials)
            cursor.acceptedQuantity = materials.trip().place().portion().quantity();
        cursor.trace.mark("OFFERED", offered.id().value(), 0);
        event("OFFER", "WORKER_MATCHED", cursor);
        return current;
    }
    private void retry(Planning cursor, Input input, long tick, String reason) {
        event("RETIRED", reason, cursor); tasks.remove(cursor.selected.key()); retire(cursor);
        retryAfter.put(cursor.selected.key(), tick + Math.max(1, input.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval()));
    }
    Map<String, Object> observation() { return observed == null ? Map.of("gate", "NO_RETAINED_SELECTION", "requests", tasks.size()) : boundedObservation(observation(observed)); }
    /** Copies actual retained gates, not only the last cursor selected for a visit.
     * No readiness predicate, native query, matching or new admission runs here. */
    List<PreparationState> preparationStates() {
        var result = new ArrayList<PreparationState>(failures.values());
        for (var cursor : tasks.values()) {
            var wait = cursor.continuation.observation();
            String phase = wait.map(FrontierV3PreparationContinuation.Observation::state).orElse(cursor.offer != null
                    ? "OFFER_PREPARED" : cursor.waitingForWorker ? "WAITING_FOR_WORKER" : "CALCULATION_NOT_ADMITTED");
            result.add(new PreparationState(cursor.selected.value(), cursor.selected.profile(), cursor.key, cursor.lifetime, phase,
                    wait.map(FrontierV3PreparationContinuation.Observation::condition), OptionalLong.empty(), ""));
        }
        if (witness != null) retryAfter.forEach((key, tick) -> witness.needs().stream().filter(need -> RequestKey.of(need).equals(key.request())).findFirst()
                .ifPresent(need -> result.add(new PreparationState(need, key.profile(),
                        new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, witness.owner().owner().subject()),
                                new CommandId("executor:delivery-plan/" + UUID.nameUUIDFromBytes(key.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)))),
                        -1, "RETRY_SCHEDULED", Optional.empty(), OptionalLong.of(tick), ""))));
        return List.copyOf(result);
    }
    private Map<String, Object> observation(Planning cursor) {
        var view = cursor.observation; var facts = new LinkedHashMap<String, Object>();
        facts.put("lifetime", cursor.lifetime); facts.put("completionWaitMillis", cursor.readyWaitMillis); facts.put("gate", view.phase());
        facts.put("requests", tasks.size()); facts.put("requester", cursor.selected.value().requester()); facts.put("request", cursor.selected.value().id());
        cursor.selected.value().obligation().ifPresent(value -> facts.put("intentKey", value.consumer().resultKey()));
        if (cursor.future instanceof FrontierV3CalculationFuture<?> calculation) {
            facts.put("resultKey", calculation.identity().resultKey()); facts.put("service", calculation.service());
        }
        facts.put("profile", cursor.selected.profile()); facts.put("sources", view.sources()); facts.put("receivers", view.receivers());
        facts.put("contactChoices", view.choices()); facts.put("contactRanges", view.ranges()); facts.put("catalogRebuilds", view.catalogRebuilds()); facts.put("catalogReviews", view.catalogReviews());
        facts.put("catalogProgress", view.catalog());
        facts.put("waiting", cursor.continuation.awaitingInputs()); facts.put("preparationPending", cursor.future != null && !cursor.future.isDone());
        facts.put("deadlineRejectedDetours", cursor.deadlineRejectedDetours);
        facts.put("effortRejectedDetours", cursor.effortRejectedDetours);
        facts.put("directTicks", cursor.directTicks);
        facts.put("pickupTicks", cursor.selectedPickupTicks);
        if (cursor.selected.value().payload() instanceof CargoDeliveryNeed.Material material) {
            facts.put("item", material.kind()); facts.put("remainingAfter", material.quantity());
            facts.put("usefulQuantity", material.usefulQuantity());
            cursor.selected.value().timing().ifPresent(t -> facts.put("usefulByTick", t.usefulByTick()));
        }
        if (cursor.pickupAccount != null) {
            facts.put("pickupAccount", cursor.pickupAccount.value()); facts.put("courierJob", cursor.courierJob.value());
            facts.put("availableAtPickup", cursor.availableAtPickup); facts.put("excludedLotCount", cursor.excludedAtPickup);
            facts.put("allocationLimit", cursor.permittedAtPickup); facts.put("receivingRoomApplies", cursor.capacityApplies);
            facts.put("offeredQuantity", cursor.offeredQuantity); facts.put("acceptedQuantity", cursor.acceptedQuantity);
        }
        facts.put("workerWaitProven", cursor.waitingForWorker);
        facts.put("routeWait", FrontierV3ResidentNavigation.diagnostic(cursor.key, 1));
        var current = witness;
        if (current != null) {
            current.needs().stream().filter(need -> RequestKey.of(need).equals(cursor.selected.key().request())).findFirst()
                    .flatMap(CargoDeliveryNeed::timing).ifPresent(dates -> facts.put("milestones", dates.milestones()));
            facts.put("workerPoolSize", current.workers().size());
            facts.put("workerPool", current.workers().stream().limit(3).map(worker -> {
                var actor = worker.body().actorId();
                boolean pocket = ActorConsumables.freePocket(current.stock().resources(), actor).isPresent();
                var carried = pocket ? List.of() : ActorCarriedResources.accounts(current.stock().resources(), actor).stream().limit(2).map(account -> Map.of(
                        "account", account.id().value(), "slot", account.actorPresentation().map(Object::toString).orElse("NONE"),
                        "items", account.lotQuantities().entrySet().stream().limit(4).map(lot ->
                                current.stock().resources().lots().get(lot.getKey()).itemKind() + " x" + lot.getValue()).toList())).toList();
                return Map.of("actor", actor.value(), "vacant", worker.available(),
                        "current", worker.authority().current().map(value -> value.execution().activityKind().name()).orElse("NONE"),
                        "handoff", worker.authority().pending().isPresent(), "continuations", worker.authority().continuations().size(),
                        "job", current.owner().jobs().containsKey(actor),
                        "profileMatches", worker.body().location().navigationProfile().equals(cursor.selected.profile()),
                        "freePocket", pocket, "blockedPockets", carried);
            }).toList());
        }
        view.transfer().ifPresent(value -> facts.put("transferProgress", value)); view.approach().ifPresent(value -> facts.put("workerProgress", value));
        return facts;
    }
    static Map<String, Object> preparationObservation(Map<String, Object> facts, long economyRevision) {
        var complete = new TreeMap<>(facts);
        complete.put("economyRevision", economyRevision);
        return boundedObservation(complete);
    }
    static Map<String, Object> boundedObservation(Map<String, Object> facts) {
        return io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.boundedSamples(
                facts, "workerPool", "milestones", "routeWait", "workerProgress", "transferProgress", "catalogProgress");
    }
    private void retire(Planning cursor) {
        if (observed == cursor) observed = null;
        cursor.trace.mark("PREPARATION_RETIRED");
        cursor.continuation.clear();
        if (cursor.future != null) cursor.future.cancel(false);
        FrontierV3ResidentNavigation.releaseNative(cursor.key);
    }
    private void event(String phase, String reason, Planning cursor) { observer.accept(new PreparationEvent(phase, reason, () -> observation(cursor))); }
    void clear() { clear("OWNER_RELEASED"); }
    void clear(String reason) { tasks.values().forEach(cursor -> { event("RETIRED", reason, cursor); retire(cursor); }); tasks.clear(); failures.clear(); retryAfter.clear(); witness = null; observed = null; }
}
