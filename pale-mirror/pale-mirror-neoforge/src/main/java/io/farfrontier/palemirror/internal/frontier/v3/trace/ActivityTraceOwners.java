package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Shared authority, equipment and custody observations. No consumer's job state is inspected. */
public final class ActivityTraceOwners {
    private ActivityTraceOwners() { }
    /** Committed station transitions, rather than a planner's proposed release.
     * Recovery publications do not call this and cannot invent a new admission. */
    public static void stationTransition(ActivityTrace.Scope scope, ProductionStationOwnerState before,
            ProductionStationOwnerState after, ResourceStockState stock, long tick) {
        if (!ActivityTrace.enabled(scope)) return;
        if (!before.supply().equals(after.supply())) after.supply().ifPresent(order -> {
            var facts = new TreeMap<String, Object>();
            facts.put("station", after.station().id().value()); facts.put("output", order.output().value());
            facts.put("orderSequence", order.sequence()); facts.put("recipe", order.recipe().value());
            facts.put("batches", order.batches()); facts.put("materials", order.materials());
            facts.put("intentKey", order.intent().resultKey());
            facts.put("stockRevision", stock == null ? -1L : stock.revision());
            var plan = stock == null ? Optional.<SettlementProductionPlan>empty() : stock.allocations().plan();
            facts.put("observedPlanSequence", plan.map(SettlementProductionPlan::sequence).orElse(-1L));
            facts.put("observedPlanStep", plan.flatMap(value -> value.step(after.owner())).map(value -> value.id().value()).orElse(""));
            facts.put("stockAdmitsOrder", stock == null ? "UNKNOWN" : stock.allocations().acceptsPreparation(order));
            ActivityTrace.record(scope, null, "station-order", ActivityTrace.Kind.EVENT, "ADMITTED", "OWNER_COMMITTED",
                    order.intent().resultKey(), tick, after.revision(), "CANONICAL", facts);
        });
        after.machine().operation().filter(operation -> before.machine().operation()
                .filter(previous -> previous.id().equals(operation.id())).isEmpty()).ifPresent(operation -> {
            var facts = new TreeMap<String, Object>();
            facts.put("station", after.station().id().value()); facts.put("output", operation.outputId().value());
            facts.put("operation", operation.id().value().value()); facts.put("recipe", operation.recipeId().value());
            operation.intent().ifPresent(value -> facts.put("intentKey", value.resultKey()));
            facts.put("inputQuantity", operation.inputQuantity()); facts.put("outputQuantity", operation.outputQuantity());
            facts.put("orderSequence", before.supply().filter(order -> order.output().equals(operation.outputId()))
                    .map(StationSupplyOrder::sequence).orElse(-1L));
            ActivityTrace.record(scope, after.worker().map(ResidentAuthorityState.Grant::execution).orElse(null),
                    "station-operation", ActivityTrace.Kind.EVENT, "STARTED", "OWNER_COMMITTED", operation.id().value().value(),
                    tick, after.revision(), "CANONICAL", facts);
        });
    }
    /** Called only after committing the actual stock-driven order withdrawal.
     * The stock publication carries no game clock; wall time is recorded normally. */
    public static void stationOrderWithdrawn(ActivityTrace.Scope scope, StationSupplyOrder order,
            CanonicalOwnerId producer, long revision, ResourceStockState stock) {
        if (!ActivityTrace.enabled(scope)) return;
        var facts = new TreeMap<String, Object>();
        facts.put("station", producer.subject().value()); facts.put("output", order.output().value());
        facts.put("orderSequence", order.sequence()); facts.put("recipe", order.recipe().value());
        facts.put("intentKey", order.intent().resultKey());
        facts.put("stockRevision", stock.revision());
        facts.put("observedPlanSequence", stock.allocations().plan().map(SettlementProductionPlan::sequence).orElse(-1L));
        facts.put("gameClock", "NOT_CARRIED_BY_STOCK_PUBLICATION");
        ActivityTrace.record(scope, null, "station-order", ActivityTrace.Kind.EVENT, "WITHDRAWN", "STOCK_ALLOCATION_WITHDRAWN",
                order.intent().resultKey(), -1, revision, "CANONICAL", facts);
    }
    public static void allocation(ActivityTrace.Scope scope, ResourceStockState state) {
        if (!ActivityTrace.enabled(scope) || state.allocations().plan().isEmpty()) return;
        var plan = state.allocations().plan().orElseThrow();
        allocation(scope, state.revision(), plan.sequence(), "ADMITTED", "decision", Map.of(
                "sequence", plan.sequence(), "steps", plan.steps().size(), "processes", plan.chain().size(),
                "assignments", state.allocations().remaining().values().stream().filter(count -> count > 0).count(),
                "stockShortfalls", state.allocations().shortfalls().size()));
        for (var request : plan.sourceRequests()) {
            ActivityTrace.record(scope, null, "labour-request", ActivityTrace.Kind.EVENT, "ADMITTED", "STOCK_PLAN_ADMISSION",
                    plan.sequence() + "/" + request.id().value(), -1, state.revision(), "BOOKKEEPING",
                    Map.of("requestKey", request.id().value(), "quantity", request.quantity(), "item", request.witness().item(),
                            "producer", request.witness().producer().subject().value(), "plan", plan.sequence(),
                            "capturedTick", request.witness().capturedAtTick()));
        }
        // Keep each semantic fact bounded. A whole multi-station plan exceeds
        // the recorder's4KiB event limit even for ordinary settlements.
        for (var step : plan.steps()) {
            String id = "step/" + step.id().value();
            allocation(scope, state.revision(), plan.sequence(), "STEP", id, Map.of(
                    "id", step.id().value(), "producer", step.producer().subject().value(), "recipe", step.recipe().value(),
                    "phase", step.phase().name(), "preferredFuel", step.preferredFuel().orElse(""), "heat", step.heat(), "currentHeat", step.currentHeat(),
                    "stockShortfall", state.allocations().shortfalls().contains(step.id())));
            step.materials().forEach((item, count) -> allocation(scope, state.revision(), plan.sequence(), "MATERIAL", id + "/" + item, Map.of("item", item, "quantity", count)));
            step.dependencies().forEach((item, count) -> allocation(scope, state.revision(), plan.sequence(), "DEPENDENCY", id + "/" + item, Map.of("item", item, "quantity", count)));
        }
        for (var process : plan.chain()) {
            String id = "process/" + process.process();
            allocation(scope, state.revision(), plan.sequence(), "PROCESS", id, Map.of("process", process.process(), "product", process.product(), "batches", process.batches()));
            process.inputs().forEach((item, count) -> allocation(scope, state.revision(), plan.sequence(), "PROCESS_INPUT", id + "/" + item, Map.of("item", item, "quantity", count)));
            process.fuels().forEach((item, count) -> allocation(scope, state.revision(), plan.sequence(), "PROCESS_FUEL", id + "/" + item, Map.of("item", item, "quantity", count)));
        }
        state.allocations().remaining().forEach((use, count) -> {
            if (count > 0) allocation(scope, state.revision(), plan.sequence(), "ASSIGNMENT", "assignment/" + use, Map.of(
                    "step", use.step().value(), "producer", use.producer().subject().value(), "destination", use.destination().toString(), "item", use.item(), "quantity", count));
        });
        state.allocations().unassigned().forEach((item, count) -> {
            if (count > 0) allocation(scope, state.revision(), plan.sequence(), "FREE", "free/" + item, Map.of("item", item, "quantity", count));
        });
    }
    private static void allocation(ActivityTrace.Scope scope, long revision, long sequence, String phase, String reference, Map<String, ?> facts) {
        ActivityTrace.record(scope, null, "economic-allocation", ActivityTrace.Kind.EVENT, phase, "STOCK_CONFIRMED", sequence + "/" + reference,
                -1, revision, "BOOKKEEPING", facts);
    }
    public static void consumptions(ActivityTrace.Scope scope, ResourceStockState before, ResourceStockState after) {
        if (!ActivityTrace.enabled(scope)) return;
        var consumers = new HashSet<>(before.allocations().consumptions().keySet()); consumers.addAll(after.allocations().consumptions().keySet());
        for (var consumer : consumers) {
            var previous = before.allocations().consumptions().get(consumer); var current = after.allocations().consumptions().get(consumer);
            int heldBefore = reserved(before, previous), held = reserved(after, current);
            if (Objects.equals(previous, current) && heldBefore == held) continue;
            var receipt = current == null ? previous : current;
            ActivityTrace.record(scope, receipt.pending().map(ResourceConsumptionReceipt.Pending::execution).orElse(null), "economic-consumption", ActivityTrace.Kind.EVENT,
                    current == null ? "WITHDRAWN" : receipt.pending().map(value -> value.applied() ? "LOADED" : "BORROWED").orElse("RESERVED"),
                    // Reservation amounts change across canonical stock revisions;
                    // the mission ID alone is not an individual mutation ID.
                    "STOCK_CONFIRMED", receipt.use().id().value() + "/" + after.revision(), -1, after.revision(), "BOOKKEEPING",
                    Map.of("use", receipt.use().id().value(), "quote", receipt.use().justification().value(), "consumer", consumer.toString(), "reserved", held,
                        "loaded", receipt.loaded(), "pending", receipt.pending().isPresent()));
        }
    }
    private static int reserved(ResourceStockState stock, ResourceConsumptionReceipt receipt) {
        return receipt == null ? 0 : receipt.reservations().keySet().stream().map(stock.resources().claims()::get).filter(Objects::nonNull).mapToInt(ClaimAllocation::quantity).sum();
    }
    public static void authority(UUID incarnation, ResidentAuthorityState state) {
        if (!ActivityTrace.enabled(incarnation) || state.profile().isEmpty()) return;
        var scope = new ActivityTrace.Scope(incarnation, state.owner().world(), state.profile().orElseThrow().settlementId());
        var execution = state.current().map(ResidentAuthorityState.Grant::execution).orElseGet(() -> state.lastCompleted()
                .filter(ResidentAuthorityChange.Release.class::isInstance).map(ResidentAuthorityChange.Release.class::cast).map(ResidentAuthorityChange.Release::execution).orElse(null));
        var facts = new TreeMap<String, Object>();
        facts.put("continuations", state.continuations().size());
        facts.put("continuationGrants", state.continuations().stream().map(value -> value.controller() + "/" + value.execution()).toList());
        facts.put("continuationExecutions", state.continuations().stream().map(value -> Map.of(
                "obligation", value.execution().activityOwnerId().value(), "generation", value.execution().generation())).toList());
        state.lastCompleted().ifPresent(change -> {
            facts.put("transitionKey", change.operation().toString());
            if (change instanceof ResidentAuthorityChange.Release release) {
                facts.put("releasedObligation", release.execution().activityOwnerId().value());
                facts.put("releasedGeneration", release.execution().generation());
            }
            facts.put("transitionKind", change instanceof ResidentAuthorityChange.Acquire acquire
                    ? acquire.predecessor().isPresent() ? "INTERRUPT" : "START"
                    : change instanceof ResidentAuthorityChange.Release ? "COMPLETE" : "OTHER");
        });
        ActivityTrace.record(scope, execution, "authority", ActivityTrace.Kind.STATE, !state.alive() ? "DEAD" : state.pending().isPresent() ? "HANDOFF" : state.current().isPresent() ? "ACTIVE" : "RELEASED",
                "", state.owner().subject().value(), -1, state.generation(), "", facts);
    }
    public static String workMode(OwnedWorkEffect effect) {
        return effect.hotActor().isPresent() ? "HOT" : effect.nativeResult().isPresent() ? "COLD_ACTOR_NATIVE_SOURCE" : "COLD";
    }
    public static void equipment(UUID incarnation, ExactEquipmentState state) {
        if (!ActivityTrace.enabled(incarnation)) return;
        var scope = new ActivityTrace.Scope(incarnation, state.owner().world(), state.lastItem().economicOwnerId());
        var execution = state.reservation().map(value -> value.activity().successor()).orElse(null);
        var transfer = state.transfer().map(ExactEquipmentState.PendingTransfer::request).or(() -> state.lastAccepted()
                .filter(ExactEquipmentChange.Closed.class::isInstance).map(ExactEquipmentChange.Closed.class::cast).map(value -> value.observed().transfer()));
        String executor = transfer.map(value -> value instanceof ExactEquipmentChange.SourceTransfer ? "NATIVE_SOURCE_CANONICAL_ACTOR" : "NATIVE_ACTOR_AND_SOURCE").orElse("");
        var facts = new TreeMap<String, Object>();
        facts.put("custody", state.lastItem().custody().toString()); facts.put("item", state.lastItem().itemKind());
        facts.put("condition", state.lastItem().condition().toString()); facts.put("reserved", state.reservation().isPresent());
        facts.put("nativePending", state.nativePending());
        if (state.lastItem().custody() instanceof InventoryCustody.Actor holder) facts.put("holder", holder.actorId().value());
        state.lastWork().ifPresent(work -> {
            facts.put("lastWorkResultKey", OwnerWorkResultDependency.resultKey(work.effect()));
            facts.put("lastWorkOperation", new OwnerOperationDependency(work.target(), work.operation()).resultKey());
        });
        ActivityTrace.record(scope, execution, "equipment", ActivityTrace.Kind.STATE, state.nativePending() ? "PENDING" : state.retired() ? "RETIRED" : "SETTLED",
                "", state.owner().subject().value(), -1, state.revision(), executor, facts);
    }
    /** Called only after a new accepted stock event was persisted, never on replay or duplicate receipt. */
    public static void stock(ActivityTrace.Scope scope, ResourceStockChange change, long revision) {
        var producer = change instanceof ResourceStockChange.Closed closed ? closed.observed().request().access().client()
                : change instanceof ResourceStockChange.Release release ? release.access().client() : change.operation().producer();
        if (producer.kind() == CanonicalOwnerId.Kind.TRADE) scope = new ActivityTrace.Scope(scope.incarnation(), scope.world(), producer.subject());
        if (!ActivityTrace.enabled(scope)) return;
        if (change instanceof ResourceStockOperatorWithdrawal withdrawal)
            ActivityTrace.record(scope, null, "operator-preparation", ActivityTrace.Kind.EVENT, "STOCK_WITHDRAWN", "EXPLICIT_OPERATOR_REQUEST",
                    addressedOperation(withdrawal), -1, revision, "COLD", Map.of("quantity",withdrawal.quantity(),"container",withdrawal.source().container().value()));
        else if (change instanceof ResourceCargoChange cargo)
            ActivityTrace.record(scope, cargo.permit().carrier().execution(), "cargo-handoff", ActivityTrace.Kind.EVENT, cargo.operation().kind().name(), "ACCEPTED",
                    addressedOperation(cargo), -1, revision, "BOOKKEEPING", Map.of("role", cargo.role().name(), "stock", cargo.target().subject().value(), "item", cargo.permit().claim().itemKind(), "quantity",
                            cargo.permit().claim().quantity()));
        else if (change instanceof ResourceStockChange.Closed closed && closed.observed().request() instanceof ResourceStockChange.Transfer transfer
                && transfer.order() instanceof ActorContainerItemOrder order)
            transfer(scope, transfer.access().activity().execution(), order, "OWNER_CLOSED", closed.observed().outcome().name(), "HOT", revision,
                    closed.operation().toString(), transfer, transfer.access().economicUse());
        else if(change instanceof ResourceStockChange.Closed closed && closed.observed().request() instanceof ResourceStockSourceTransfer transfer)
            transfer(scope,transfer.access().activity().execution(),transfer.order(),"OWNER_CLOSED",closed.observed().outcome().name(),"COLD_ACTOR_NATIVE_SOURCE",revision,closed.operation().toString(), transfer, transfer.access().economicUse());
        else if (change instanceof ResourceStockColdChange.Transfer cold)
            transfer(scope, cold.access().activity().execution(), cold.order(), "OWNER_CLOSED", "APPLIED", "COLD", revision, addressedOperation(cold), cold, cold.access().economicUse());
        else if (change instanceof ResourceExtractionAccrued extraction) {
            var facts = new TreeMap<String, Object>();
            facts.putAll(Map.of("item", extraction.part().itemKind(), "quantity", extraction.output().quantity(), "carriedQuantity", extraction.part().quantity(), "lot", extraction.part().id().value(), "account", extraction.account().value(),
                    "workResultKey", OwnerWorkResultDependency.resultKey(extraction.effect()), "resultKey", new OwnerOperationDependency(extraction.target(), extraction.operation()).resultKey()));
            extraction.sourceUse().ifPresent(use -> facts.put("sourceRequest", use.id().value()));
            ActivityTrace.record(scope, extraction.access().activity().execution(), "resource", ActivityTrace.Kind.EVENT, "EXTRACTION_ACCRUED", "APPLIED",
                    extraction.operation().toString(), -1, revision, workMode(extraction.effect()), facts);
        }
        else if (change instanceof StationStockCold cold) station(scope, cold.use(), "APPLIED", "COLD", revision,
                new OwnerOperationDependency(cold.target(), cold.operation()).resultKey(), Optional.empty(), Optional.of(cold.operation()));
        else if (change instanceof ResourceStockNativeChange.Closed closed && closed.observed().request().effect() instanceof StationStockNative nativeUse)
            station(scope, nativeUse.use(), closed.observed().outcome().name(), "HOT", revision,
                    new OwnerNativeEffectDependency(closed.target(), closed.request().intentId(), nativeUse, OwnerNativeEffectDependency.Phase.TERMINAL).resultKey(),
                    Optional.of(closed.request().intentId()), Optional.of(closed.request().operation()));
        else if (change instanceof ResourceStockNativeChange.UnusedBeforeNative unused && unused.request().effect() instanceof StationStockNative nativeUse)
            station(scope, nativeUse.use(), "UNUSED", "HOT", revision,
                    new OwnerNativeEffectDependency(unused.target(), unused.request().intentId(), nativeUse, OwnerNativeEffectDependency.Phase.TERMINAL).resultKey(),
                    Optional.of(unused.request().intentId()), Optional.of(unused.request().operation()));
        else if (change instanceof ResourceStockChange.Borrow borrow)
            ActivityTrace.record(scope, borrow.activity().execution(), "stock-access", ActivityTrace.Kind.STATE, "BORROWED", "", borrow.client().toString(), -1, revision, "",
                    Map.of("resultKey", new OwnerOperationDependency(borrow.target(), borrow.operation()).resultKey(), "stockOperation", borrow.operation().toString()));
        else if (change instanceof ResourceStockChange.Release release)
            ActivityTrace.record(scope, release.access().activity().execution(), "stock-access", ActivityTrace.Kind.STATE, "RELEASED", "", release.access().client().toString(), -1, revision, "",
                    Map.of("resultKey", new OwnerOperationDependency(release.target(), release.operation()).resultKey(), "stockOperation", release.operation().toString()));
    }
    public static void stockRefused(ActivityTrace.Scope scope, ResourceStockChange request, long stockRevision, String reason) {
        if (!ActivityTrace.enabled(scope)) return;
        String key = new OwnerOperationDependency(request.target(), request.operation()).resultKey();
        ActivityTrace.record(scope, null, "resource-result", ActivityTrace.Kind.EVENT, "REFUSED", reason, key, -1, stockRevision, "OWNER_RESPONSE",
                Map.of("resultKey", key, "producer", request.target().toString(), "stockOperation", request.operation().toString()));
    }
    private static String addressedOperation(ResourceStockChange change) { return change.target() + "/" + change.operation(); }
    public static void finance(UUID incarnation, FinanceChange change, long revision) {
        var scope = new ActivityTrace.Scope(incarnation, change.target().world(), change.operation().producer().subject());
        if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, null, "finance", ActivityTrace.Kind.EVENT, change.operation().kind().name(), "ACCEPTED",
                change.reservation().reasonId().value(), -1, revision, "MONEY", Map.of("payer", change.reservation().payerId().value(), "payee", change.reservation().payeeId().value(), "amount", change.reservation().amount().raw()));
    }
    public static void stationRefused(ActivityTrace.Scope scope, ProductionStationOwnerState.Effect effect, CanonicalOwnerId stock, long revision, String reason) {
        if (!ActivityTrace.enabled(scope)) return;
        String key = effect.cold().map(request -> new OwnerOperationDependency(stock, request.operation()).resultKey()).orElseGet(() ->
                new OwnerNativeEffectDependency(stock, effect.intent(), effect.hot().orElseThrow(), OwnerNativeEffectDependency.Phase.TERMINAL).resultKey());
        var facts = new TreeMap<String, Object>(); facts.put("resultKey", key); facts.put("station", effect.use().station().id().value());
        effect.cold().ifPresent(request -> facts.put("stockOperation", request.operation().toString()));
        effect.hot().ifPresent(ignored -> facts.put("nativeIntent", effect.intent().toString()));
        ActivityTrace.record(scope, null, "resource-result", ActivityTrace.Kind.EVENT, "REFUSED", reason, key,
                -1, revision, effect.cold().isPresent() ? "COLD" : "HOT", facts);
    }
    private static void station(ActivityTrace.Scope scope, StationStockUse use, String outcome, String mode, long revision,
            String resultKey, Optional<java.util.UUID> intention, Optional<OwnerOperationId> request) {
        var facts = new TreeMap<String, Object>(); facts.put("station", use.station().id().value());
        facts.put("resultKey", resultKey); intention.ifPresent(id -> facts.put("nativeIntent", id.toString()));
        request.ifPresent(operation -> facts.put("stockOperation", operation.toString()));
        var lots = new TreeMap<String, Integer>(); use.lots().forEach((id, quantity) -> lots.put(id.value(), quantity)); facts.put("inputs", lots);
        io.farfrontier.palemirror.frontier.v3.model.ProductionOperation operation = null; String phase;
        switch (use) {
            case StationStockUse.Fuel fuel -> {
                phase = "STATION_FUEL"; facts.put("fuel", fuel.burn().itemKind()); facts.put("burnTicks", fuel.burn().durationTicks());
                fuel.intent().ifPresent(value -> facts.put("intentKey", value.resultKey()));
            }
            case StationStockUse.Recipe recipe -> { phase = "STATION_RECIPE"; operation = recipe.operation(); facts.put("item", recipe.output().itemKind()); facts.put("quantity", recipe.output().quantity()); }
            case StationStockUse.Manufacture manufacture -> { phase = "STATION_MANUFACTURE"; operation = manufacture.operation(); facts.put("item", manufacture.output().itemKind()); facts.put("quantity", 1); }
            case StationStockUse.Repair repair -> {
                phase = "STATION_REPAIR"; operation = repair.operation(); facts.put("item", repair.maintenance().after().itemKind());
                facts.put("beforeDamage", repair.maintenance().before().condition().damage()); facts.put("afterDamage", repair.maintenance().after().condition().damage());
            }
        }
        long tick = -1;
        if (operation != null) { facts.put("recipe", operation.recipeId().value()); facts.put("output", operation.outputId().value());
            operation.intent().ifPresent(value -> facts.put("intentKey", value.resultKey()));
            facts.put("operation", operation.id().value().value()); tick = operation.progress().orElseThrow().evaluatedAtTick(); }
        String reference = use instanceof StationStockUse.Fuel fuel ? use.producer() + "/burn/" + fuel.burn().machineRevision() : operation.id().value().value();
        ActivityTrace.record(scope, null, "resource", ActivityTrace.Kind.EVENT, phase, outcome, reference, tick, revision, mode, facts);
    }

    private static void transfer(ActivityTrace.Scope scope, ActorExecutionId execution, ActorContainerItemOrder order,
            String phase, String outcome, String mode, long revision, String reference, ResourceStockChange request, Optional<EconomicResourceUse> use) {
        int quantity = order.portion() instanceof ActorContainerItemOrder.Portion.Fungible value ? value.lotQuantities().values().stream().mapToInt(Integer::intValue).sum() : 0;
        var facts = new TreeMap<String, Object>();
        facts.put("direction", order.direction().name()); facts.put("item", order.portion().itemKind()); facts.put("quantity", quantity);
        facts.put("container", order.containerEndpoint().containerId().value());
        facts.put("resultKey", new OwnerOperationDependency(request.target(), request.operation()).resultKey());
        facts.put("stockOperation", request.operation().toString());
        if (order.portion() instanceof ActorContainerItemOrder.Portion.Fungible material) {
            facts.put("lots", ActivityTraceConsumption.lots(material.lotQuantities())); facts.put("sourceCustody", material.sourceCustody().toString());
            facts.put("destinationCustody", material.destinationCustody().toString());
        }
        var access = request instanceof ResourceStockChange.Prepared prepared ? prepared.access()
                : request instanceof ResourceStockColdChange cold ? cold.access() : null;
        if (access != null) access.obligation().ifPresent(value -> {
            facts.put("intentKey", value.consumer().resultKey()); facts.put("obligation", value);
            facts.put("meaning", "TRANSFER_RESULT_NOT_CONSUMER_COMPLETION");
        });
        use.ifPresent(purpose -> facts.put("economicUse", Map.of("producer", purpose.producer().toString(), "step", purpose.step().value(),
                "destination", purpose.destination().toString(), "item", purpose.item())));
        ActivityTrace.record(scope, execution, "transfer", ActivityTrace.Kind.EVENT, phase, outcome, reference, -1, revision, mode,
                facts);
    }
}
