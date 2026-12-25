package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.CultivationSourceView;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.SourceProductionView;
import java.util.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.OwnerAdmissionTrace;

/** Read-only dependency projection. Recipes retain AND inputs and OR alternatives;
 * retained phases are observations, never proof of progress or successful execution. */
final class FrontierV3EconomyGraph {
    record Node(String id, String kind, String label, String connection, String observation,
            List<String> reasons, Map<String, Object> facts) { }
    record Edge(String from, String to, String relation, long quantity, String unit) { }
    record Graph(Map<String, Object> metadata, List<Node> nodes, List<Edge> edges) { }
    private final FrontierV3EconomyGraphSnapshot snapshot;
    // Exact request identity and one immutable snapshot; bounded by the two captured plans.
    private final Map<SourceProductionRequest, SourceProductionView.Observation> sourceViews = new HashMap<>();
    private final Map<String, Node> nodes = new TreeMap<>();
    private final List<Edge> edges = new ArrayList<>();
    private record Retained(String consumer, OwnerWait condition, String phase, boolean reviewReady, boolean uncertain) { }
    private final Map<String, Retained> retained = new TreeMap<>();
    private final Map<String, Map<String, Object>> queuedServices = new TreeMap<>();
    private final Map<String, Integer> available = new TreeMap<>();
    private final boolean complete;
    private HouseholdFoodDemand.Demand food;
    private String demandProblem = "";
    private List<String> economicPreparationNodes = List.of();

    private FrontierV3EconomyGraph(FrontierV3EconomyGraphSnapshot snapshot) {
        this.snapshot = snapshot;
        complete = snapshot.stock().isPresent() && snapshot.household().isPresent() && snapshot.staffing().isPresent()
                && snapshot.publications().stream().allMatch(value -> value.status().equals("PUBLISHED"));
    }
    static Graph build(FrontierV3EconomyGraphSnapshot snapshot) { return new FrontierV3EconomyGraph(snapshot).build(); }
    private Graph build() {
        storedInputs();
        var economic = new CanonicalOwnerId(snapshot.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, snapshot.home());
        economicPreparationNodes = economicPreparations(owner(economic, snapshot.staffing().map(SettlementEconomyState::revision).orElse(-1L)));
        if (complete) {
            try { food = HouseholdFoodDemand.calculate(snapshot.rules(), snapshot.living(), snapshot.household().orElseThrow(),
                    snapshot.stock().orElseThrow(), snapshot.tick()); }
            catch (IllegalArgumentException gap) { demandProblem = gap.getMessage(); }
        }
        for (var recipe : snapshot.rules().production().recipes().stream().sorted(Comparator.comparing(value -> value.id().value())).toList()) recipe(recipe);
        nutrition(); clinical(); logistics(); trade(); ammunition(); weapons(); fields(); forest(); mining();
        commitments();
        sourceCommitments();
        sourceExecutionPursuits();
        materialTransits();
        materialCommitments();
        deliveryDependencies();
        deliveryPreparations();
        workerPreparations();
        fieldSelections();
        continuationDependencies();
        sourceWorkResults();
        economicPlanDelivery();
        bodyJourneys();
        for (var item : snapshot.rules().tools().definitions().keySet().stream().sorted().toList()) item(item);
        annotateProducers();
        var executionFrontier = executionFrontier();
        var metadata = row("schema", 1, "incarnation", snapshot.incarnation().toString(), "world", snapshot.world().value(),
                "settlement", snapshot.home().value(), "worldTick", snapshot.tick(), "ruleset", snapshot.rules().id(),
                "consistency", "INDEPENDENT_OWNER_PUBLICATIONS", "allCapturedPublicationsReady", complete,
                "publications", snapshot.publications(), "registeredServices", snapshot.bindings(),
                "executionFrontier", executionFrontier,
                "commitmentFrontier", commitmentFrontier(executionFrontier),
                "queuedServiceReadiness", List.copyOf(queuedServices.values()),
                "miningFirstRevocations", FrontierV3ServerDiagnostic.jsonTree(snapshot.productionPreparation().getOrDefault("miningFirstRevocations", Map.of())),
                "firstProductionSourceInvalidation", FrontierV3ServerDiagnostic.jsonTree(snapshot.productionPreparation().getOrDefault("firstProductionSourceInvalidation", Map.of())),
                "limits", List.of("No route or native reachability checks", "Retained jobs do not prove forward progress",
                        "No historical success inferred; correlate execution with activity_trace", "Missing publications remain unknown",
                        "A supported wait is not proof of technical stagnation; frontier covers actual retained waits, not every admission gate",
                        "Source adapters in this export: cultivation, forestry and native mining; other source/consumer domains remain outside observation scope"));
        return new Graph(metadata, List.copyOf(nodes.values()), edges.stream().distinct().sorted(Comparator.comparing(Edge::from)
                .thenComparing(Edge::to).thenComparing(Edge::relation)).toList());
    }
    /** Positive flows and actual receipts share the selected execution contract.
     * Acknowledged output is deliberately not labelled present or allocated. */
    private void materialTransits() {
        snapshot.stock().ifPresent(stock -> snapshot.materialTransits().forEach(transit -> {
            long quantity = transit.heldQuantity(stock.resources(), snapshot.home());
            var portion = transit.portion(); String cargo = "material-cargo:" + portion.sourceAccountId();
            String id = transit.continuationKey();
            node(cargo, "ACTUAL_CARRIED_MATERIAL", portion.itemKind(), "CONNECTED", "CANONICAL_ACTOR_CUSTODY", List.of(),
                    row("account", portion.sourceAccountId().value(), "quantity", quantity, "item", portion.itemKind(),
                            "actor", transit.execution().actorId().value(), "evidenceTick", snapshot.tick(), "readyWarehouseStock", false));
            node(id, "MATERIAL_DELIVERY_CONTINUATION", portion.itemKind(), "CONNECTED", "RETAINED_PLACE", List.of(),
                    row("execution", transit.execution().toString(), "continuationKey", id, "destination", portion.destinationCustody().toString(),
                            "quantity", quantity, "retainedOrderQuantity", portion.quantity(), "physicalPlacementAcknowledged", false));
            edge(cargo, id, "ACTUAL_CARGO_AWAITING_PLACE", quantity, portion.itemKind());
        }));
    }
    private void sourceExecutionPursuits() {
        for (var pursuit : snapshot.sourcePursuits()) {
            String source = "source-request:" + pursuit.source().id().value();
            String id = source + "/pursuit/" + pursuit.resultKey();
            node(id, "SOURCE_EXECUTION_PURSUIT", pursuit.source().process(), "CONNECTED", pursuit.phase(), List.of(),
                    row("sourceUse", pursuit.source().toString(), "selectedQuantity", pursuit.quantity(),
                            "actualUse", pursuit.actualUse().map(Object::toString).orElse(""),
                            "execution", pursuit.execution().map(Object::toString).orElse(""), "resultKey", pursuit.resultKey(),
                            "statusSource", "ACTUAL_PRODUCER_CONTINUATION", "guaranteesWholeQuota", false, "evidenceTick", snapshot.tick()));
            edge(source, id, "PRODUCER_PURSUING_SELECTED_SOURCE", pursuit.quantity(), "conditional_selected_quantity_not_inventory");
            pursuit.preparation().ifPresent(condition -> preparationWait(id, condition, pursuit.phase()));
        }
    }
    private void materialCommitments() {
        snapshot.stock().ifPresent(stock -> stock.allocations().plan().flatMap(SettlementProductionPlan::materialProgramme).ifPresent(programme -> {
            var progress = stock.allocations().materialProgress();
            boolean matching = progress.programme().filter(programme::equals).isPresent();
            var fulfillment = matching ? progress.fulfillment() : List.<ProductionMaterialProgress.Fulfillment>of();
            var fulfilled = new TreeMap<String, Long>();
            fulfillment.forEach(value -> fulfilled.merge(value.event(), value.quantity(), Math::addExact));
            var unboundArrivals = programme.unboundArrivals();
            String root = "production-plan:" + stock.allocations().sequence();
            String prefix = root + "/material/";
            String witness = prefix + "witness";
            var flows = programme.witness();
            node(witness, "SELECTED_MATERIAL_PROGRAMME", flows.invocation(), "CONNECTED", "SELECTED_NOT_PHYSICAL_STOCK", List.of(),
                    row("statusSource", "ADMITTED_EXECUTION_MATERIAL_WITNESS", "invocation", flows.invocation(), "query", programme.query().orElse(""),
                            "capturedAtTick", programme.capturedAtTick(), "receiptCaptureComplete", matching && progress.complete(),
                            "unboundArrivals", unboundArrivals, "evidenceTick", snapshot.tick()));
            edge(root, witness, "SELECTED_MATERIAL_PROGRAMME", 0, "identity");
            for (var event : flows.events()) {
                var producer = programme.producers().get(event.id());
                long produced = fulfilled.getOrDefault(event.id(), 0L);
                var facts = row("event", event.id(), "process", event.process(), "product", event.product(), "selectedOutput", event.output(),
                        "acknowledgedOutput", produced, "startsAfterCaptureTicks", event.startsAt(), "releaseAfterCaptureTicks", event.releasedAt(),
                        "binding", producer.toString(), "statusSource", "SELECTED_FLOW_AND_STOCK_APPLIED_EFFECTS", "receiptIsInventory", false);
                String state = producer instanceof ProductionMaterialProgramme.Unbound ? "PRODUCER_UNBOUND"
                        : produced >= event.output() ? "OUTPUT_ACKNOWLEDGED" : produced > 0 ? "PARTIAL_OUTPUT_ACKNOWLEDGED" : "SELECTED_OUTPUT_UNACKNOWLEDGED";
                node(prefix + event.id(), "MATERIAL_EVENT", event.process(), producer instanceof ProductionMaterialProgramme.Unbound ? "UNKNOWN" : "CONNECTED", state, List.of(), facts);
                edge(witness, prefix + event.id(), "SELECTED_EVENT", event.output(), "items");
            }
            int shown = 0;
            for (var transfer : flows.transfers()) {
                if (shown++ == 4096) break;
                var source = flows.supplies().get(transfer.source()); var need = flows.requirements().get(transfer.consumer());
                String from = source.event().map(id -> prefix + id).orElse(prefix + "supply/" + transfer.source());
                String to = need.event().map(id -> prefix + id).orElse(prefix + "consumer/" + transfer.consumer());
                if (source.event().isEmpty()) node(from, "MATERIAL_SOURCE", source.item(), unboundArrivals.contains(transfer.source()) ? "UNKNOWN" : "CONNECTED", "CAPTURED_" + source.origin(), List.of(),
                        row("item", source.item(), "capturedQuantity", source.capturedQuantity(), "availableAfterCaptureTicks", source.availableAt(),
                                "scope", source.scope().orElse(""), "statusSource", "SELECTED_FLOW_NOT_CURRENT_AVAILABILITY"));
                if (need.event().isEmpty()) node(to, "MATERIAL_CONSUMER", need.item(), "CONNECTED", "SELECTED_REQUIREMENT", List.of(),
                        row("item", need.item(), "quantity", need.quantity(), "neededAfterCaptureTicks", need.neededAt()));
                edge(from, to, "SELECTED_" + need.use(), transfer.quantity(), source.item());
            }
            for (var heat : flows.heat()) {
                String from = heat.predecessor().map(id -> prefix + id).orElse(prefix + "heat/" + heat.scope());
                if (heat.predecessor().isEmpty()) node(from, "MATERIAL_HEAT", heat.scope(), "CONNECTED", "CAPTURED_STATION_HEAT", List.of(),
                        row("sourceHeat", heat.sourceHeat(), "availableAfterCaptureTicks", heat.availableAt()));
                edge(from, prefix + heat.consumer(), "SELECTED_DATED_HEAT", heat.quantity(), "burn_ticks");
            }
            if (matching) for (var receipt : progress.receipts().values()) {
                String id = prefix + "effect/" + receipt.identity();
                node(id, "MATERIAL_FULFILLMENT", receipt.item(), "CONNECTED", "STOCK_EFFECT_APPLIED", List.of(),
                        row("identity", receipt.identity(), "operation", receipt.effect().toString(), "quantity", receipt.quantity(), "actualMaterials", receipt.materials(),
                                "sourceUse", receipt.source().map(Object::toString).orElse(""), "physicalOutput", receipt.output().map(SubjectId::value).orElse(""),
                                "statusSource", "STOCK_OWNER_APPLIED_EFFECT", "receiptIsInventory", false));
                edge(witness, id, "ACKNOWLEDGED_PREDECESSOR_EFFECT", receipt.quantity(), receipt.item());
            }
            if (matching) for (var assignment : fulfillment)
                edge(prefix + "effect/" + assignment.receipt(), prefix + assignment.event(), "FULFILLS_SELECTED_EVENT", assignment.quantity(), "items_not_inventory");
            if (flows.transfers().size() > 4096) node(prefix + "truncated", "OBSERVATION_LIMIT", "material flows", "UNKNOWN", "EXPORT_TRUNCATED", List.of("MATERIAL_FLOW_EXPORT_LIMIT"),
                    row("total", flows.transfers().size(), "shown", 4096));
        }));
    }
    private void storedInputs() {
        snapshot.stock().ifPresent(stock -> available.putAll(OwnedStockAvailability.stored(stock, snapshot.stores())));
    }
    private String owner(CanonicalOwnerId id, long revision) {
        String key = "owner:" + id.kind() + "/" + id.subject().value();
        node(key, "OWNER", id.kind() + ": " + id.subject().value(), revision < 0 ? "UNKNOWN" : "CONNECTED",
                revision < 0 ? "UNKNOWN" : "PUBLISHED", List.of(), row("owner", id.toString(), "revision", revision));
        return key;
    }
    /** The same immutable body publication supplies the retained clock and pose.
     * A segment deadline is neither final delivery nor physical HOT contact. */
    private void bodyJourneys() {
        snapshot.bodies().forEach((producer, state) -> {
            String physicalOwner = publishedOwner(producer);
            String id = "body-journey:" + producer.subject().value();
            var facts = row("producer", producer.toString(), "bodySequence", state.sequence(), "evidenceTick", snapshot.tick(),
                    "statusSource", "CAPTURED_BODY_OWNER_PUBLICATION", "pose", state.poseAt(snapshot.tick()).toString(),
                    "clock", "WORLD_GAME_TIME", "arrivalMeaning", "CURRENT_SEGMENT_CLOCK_NOT_SERVICE_OR_PHYSICAL_HOT_ARRIVAL");
            String phase = "NO_RETAINED_JOURNEY";
            if (state.travel().isPresent()) {
                var retained = state.travel().orElseThrow(); var journey = retained.journey();
                facts.put("execution", retained.grant().execution().toString());
                facts.put("departedAtTick", journey.departedAtTick()); facts.put("arrivalTick", journey.arrivalTick());
                facts.put("remainingTicks", Math.max(0, journey.arrivalTick() - snapshot.tick()));
                facts.put("waypoints", journey.waypointCount()); facts.put("movementOrder", journey.order().toString());
                facts.put("coldClockAuthority", retained.coldAuthority().isPresent());
                phase = journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney geographic && geographic.paused()
                        ? "JOURNEY_CLOCK_PAUSED" : retained.coldAuthority().isEmpty() ? "NATIVE_DRIVEN_JOURNEY"
                        : journey.arrivedBy(snapshot.tick()) ? "SEGMENT_CLOCK_DUE" : "SEGMENT_CLOCK_PENDING";
                String execution = deliveryExecutionId(retained.grant().execution());
                if (nodes.containsKey(execution)) edge(execution, id, "EXACT_EXECUTION_JOURNEY", 0, "identity_not_delivery_receipt");
            }
            node(id, "BODY_JOURNEY", producer.subject().value(), "CONNECTED", phase, List.of(), facts);
            edge(physicalOwner, id, "RETAINED_BODY_PUBLICATION", 0, "identity");
        });
    }
    private List<String> economicPreparations(String economicOwner) {
        var result = new ArrayList<String>();
        for (var preparation : snapshot.economicExecution().preparations()) {
            var calculation = (OwnerCalculationDependency) preparation.condition().dependency();
            String id = economicOwner + "/preparation/" + calculation.process() + "/" + calculation.sequence();
            boolean publishes = !preparation.scope().equals("PORTFOLIO");
            var facts = row("capturedTick", preparation.capturedTick(), "choiceGeneration", preparation.generation(), "current", preparation.current(),
                    "canPublishDomesticChoice", publishes, "wakeTarget", economicOwner, "wakeEvent", "ECONOMIC_COMPLETION_READY",
                    "statusSource", "ACTUAL_ECONOMIC_RESULT_CONTINUATION", "retry", preparation.retry(), "evidenceTick", snapshot.tick());
            if (!preparation.failure().isEmpty()) facts.put("failure", preparation.failure());
            preparation.service().ifPresent(service -> facts.put("calculationService", service));
            node(id, "PREPARATION", preparation.scope(), "CONNECTED", preparation.phase(), List.of(), facts);
            edge(economicOwner, id, "ACTIVE_PREPARATION", 0, "identity");
            if (preparation.current()) {
                preparationWait(id, preparation.condition(), preparation.phase());
                if (publishes) result.add(id);
            }
        }
        return List.copyOf(result);
    }
    private void economicPlanDelivery() {
        snapshot.economicExecution().delivery().ifPresent(observation -> {
            var request = (OwnerProductionPlanDependency) observation.condition().dependency();
            String id = request.resultKey() + "/delivery";
            node(id, "ECONOMIC_PLAN_DELIVERY", Long.toString(request.plan().sequence()), "CONNECTED", observation.phase(), List.of(),
                    row("owner", request.plan().owner().toString(), "planSequence", request.plan().sequence(), "failure", observation.failure(),
                            "replyReady", observation.replyReady(), "statusSource", "ACTUAL_RETAINED_PLAN_DELIVERY", "evidenceTick", snapshot.tick()));
            edge(publishedOwner(request.plan().owner()), id, "SUBMITTED_PLAN", 0, "exact_witness_not_stock_admission");
            retainedWait(id, observation.condition(), observation.phase(), observation.replyReady(), observation.uncertain());
        });
    }
    private SourceProductionView.Observation sourceView(SourceProductionRequest request) {
        return sourceViews.computeIfAbsent(request, selected -> SourceProductionView.describe(selected,
                snapshot.stock(), snapshot.fields(), snapshot.forest(), snapshot.mining(),
                snapshot.rules(), snapshot.equipment(), snapshot.living()));
    }
    /** Completed source work is not an unlimited extraction permit. Relate the
     * exact admitted quota to the next decision/admission, not to station charges. */
    private void sourceCommitments() {
        snapshot.stock().ifPresent(stock -> stock.allocations().plan().ifPresent(plan -> {
            String root = "production-plan:" + plan.sequence();
            var economic = snapshot.staffing();
            String economicOwner = owner(plan.owner(), economic.map(SettlementEconomyState::revision).orElse(-1L));
            String stockOwner = owner(stock.owner(), stock.revision());
            var preparations = economicPreparationNodes;
            var byItem = new TreeMap<String, List<SourceProductionView.Observation>>();
            for (var request : plan.sourceRequests()) {
                var observation = sourceView(request); var witness = request.witness();
                byItem.computeIfAbsent(witness.item(), ignored -> new ArrayList<>()).add(observation);
                String id = "source-request:" + request.id().value();
                long revision = ((Number) observation.facts().getOrDefault("producerRevision", -1L)).longValue();
                String producer = owner(witness.producer(), revision);
                node(id, "SOURCE_COMMITMENT", witness.process(), "CONNECTED", observation.state().name(),
                        observation.remainingItems().isEmpty() ? List.of("OWNER_PUBLICATION_REQUIRED") : List.of(), observation.facts());
                edge(root, id, "ACCEPTED_SOURCE", request.quantity(), "selected_source_batches");
                edge(id, producer, "EXECUTED_BY", 0, "identity");
                if (witness instanceof CultivationProductionWitness crop)
                    edge(id, "source:field:" + crop.crop().name(), "EXECUTION_SOURCE", 0, "identity");
                edge(id, item(witness.item()), "QUOTED_OUTPUT", ((Number) observation.facts().get("quotedOutputItems")).longValue(), "items");
            }
            byItem.forEach((kind, observations) -> {
                if (observations.stream().anyMatch(value -> value.remainingItems().isEmpty() || value.remainingItems().getAsLong() > 0)) return;
                long rawNeed = stock.allocations().rawRequirements().getOrDefault(kind, 0L);
                long householdNeed = kind.equals("minecraft:wheat") && food != null
                        ? OwnedCropDemand.read(snapshot.rules(), food, Map.of(), plan.supply()).getOrDefault(ResourceSiteKind.WHEAT_FIELD, 0L) : 0;
                long needed = Math.max(rawNeed, householdNeed); if (needed == 0) return;
                var economicPlan = economic.flatMap(SettlementEconomyState::production);
                boolean unknown = economicPlan.isEmpty() || economicPlan.orElseThrow().sequence() < plan.sequence();
                var pending = economicPlan.filter(value -> value.sequence() > plan.sequence()).stream()
                        .flatMap(value -> value.sourceRequests().stream()).filter(request -> request.witness().item().equals(kind))
                        .map(this::sourceView).anyMatch(value -> value.remainingItems().orElse(0) > 0);
                String id = root + "/source-renewal/" + kind;
                var facts = row("condition", "ADDITIONAL_SOURCE_OUTPUT_NOT_ADMITTED", "requiredItems", needed,
                        "rawInputNeed", rawNeed, "householdNeedAfterSelectedImports", householdNeed, "remainingAdmittedOutput", 0,
                        "requestIds", observations.stream().map(value -> value.facts().get("id")).toList(),
                        "wakeEvent", "STOCK_ADMITTED_SOURCE_REQUEST_CHANGED", "waitAgeKnown", false,
                        "evidenceTick", snapshot.tick(), "consistency", "INDEPENDENT_OWNER_PUBLICATIONS");
                if (!unknown) facts.put("awaitedOwner", pending ? stockOwner : economicOwner);
                node(id, "DEPENDENCY_WAIT", "new " + kind + " source admission", unknown ? "UNKNOWN" : "CONNECTED",
                        unknown ? "UNKNOWN" : pending ? "WAITING_STOCK_ADMISSION" : "WAITING_ECONOMIC_DECISION",
                        unknown ? List.of("ECONOMIC_PUBLICATION_REQUIRED") : List.of("ADMITTED_SOURCE_QUOTA_EXHAUSTED"), facts);
                edge(root, id, "UNCOVERED_SOURCE_NEED", needed, "items");
                if (!unknown) edge(id, pending ? stockOwner : economicOwner, "AWAITED_OWNER", 0, "identity");
                if (!pending && !unknown) for (var preparation : preparations) edge(id, preparation, "PENDING_DECISION_PREPARATION", 0, "identity");
                for (var observation : observations) edge(id, "source-request:" + observation.facts().get("id"), "EXHAUSTED_ADMISSION", 0, "identity");
            });
        }));
    }
    /** Join actual stock admission to independent station publications. Missing
     * correspondence is unknown: a snapshot alone cannot prove a lost wake. */
    private void commitments() {
        snapshot.stock().ifPresent(stock -> stock.allocations().plan().ifPresent(plan -> {
            String root = "production-plan:" + plan.sequence();
            node(root, "ACCEPTED_PRODUCTION_PLAN", "stock-admitted plan " + plan.sequence(), "CONNECTED", "ADMITTED", List.of(),
                    row("owner", plan.owner().toString(), "sequence", plan.sequence(), "stockRevision", stock.revision(),
                        "economicPublicationSequence", snapshot.staffing().flatMap(SettlementEconomyState::production)
                                .map(SettlementProductionPlan::sequence).orElse(-1L),
                        "consistency", "INDEPENDENT_OWNER_PUBLICATIONS", "scope", "STOCK_ADMISSION_AND_STATION_CORRESPONDENCE"));
            plan.targets().forEach((kind, quantity) -> edge(root, item(kind), "TARGET", quantity, "items_over_plan_horizon"));
            for (var step : plan.steps()) {
                String id = root + "/" + step.producer().subject().value() + "/" + step.id().value();
                var station = snapshot.stations().stream().filter(value -> value.owner().equals(step.producer())).findFirst();
                var operation = station.flatMap(value -> value.machine().operation())
                        .filter(value -> value.outputId().equals(step.id()) && value.recipeId().equals(step.recipe())
                                && step.preparation().map(order -> value.intent().filter(order.intent()::equals).isPresent()).orElse(true));
                var preparation = step.preparation();
                boolean published = preparation.isPresent() && station.flatMap(ProductionStationOwnerState::supply).equals(preparation);
                boolean authorized = preparation.filter(stock.allocations()::acceptsPreparation).isPresent();
                String observed = operation.map(value -> value.transformed() ? "OUTPUT_TRANSFORMED" : "OPERATION_BOUND")
                        .orElse(published ? "PREPARATION_PUBLISHED" : authorized ? "PREPARATION_AUTHORIZED_AWAITING_PUBLICATION" : "UNKNOWN");
                var reasons = new ArrayList<String>();
                if (station.isEmpty()) { observed = "UNKNOWN"; reasons.add("STATION_PUBLICATION_UNAVAILABLE"); }
                else if (operation.isEmpty() && !published) reasons.add("OWNER_PUBLICATIONS_REQUIRE_CORRELATION");
                var facts = row("producer", step.producer().toString(), "step", step.id().value(), "phase", step.phase().name(),
                        "recipe", step.recipe().value(), "materials", step.materials(), "fuels", step.fuels(),
                        "requiredHeat", step.heat(), "admittedPreparation", authorized,
                        "stationRevision", station.map(ProductionStationOwnerState::revision).orElse(-1L),
                        "historicalProgressProven", false);
                preparation.ifPresent(value -> facts.put("preparationSequence", value.sequence()));
                operation.ifPresent(value -> facts.put("operation", value.id().value().value()));
                node(id, "PRODUCTION_COMMITMENT", step.recipe().value() + ": " + step.phase(), "CONNECTED", observed, reasons, facts);
                edge(root, id, "ACCEPTED_STEP", 0, "identity");
                preparation.ifPresent(order -> edge(id, intent(order.intent()), "EXACT_ACCEPTED_INTENT", order.batches(), "recipe_batches"));
                operation.flatMap(ProductionOperation::intent).ifPresent(value -> edge(id, intent(value), "EXACT_ACCEPTED_INTENT", 0, "identity"));
                edge(id, "recipe:" + step.recipe().value(), "USES_RECIPE", 0, "identity");
                if (station.isPresent()) edge(id, "station:" + step.producer().subject().value(), "EXECUTED_BY", 0, "identity");
                if (operation.isPresent()) edge(id, "station:" + step.producer().subject().value(), "SAME_OUTPUT_OPERATION", 0, "exact_output_and_recipe");
                step.materials().forEach((kind, quantity) -> edge(item(kind), id, "STEP_INPUT", quantity, "items"));
                step.fuels().forEach((kind, quantity) -> edge(item(kind), id, "STEP_FUEL", quantity, "items"));
            }
        }));
    }
    private String item(String kind) {
        String id = "item:" + kind;
        if (!nodes.containsKey(id)) {
            var facts = row("item", kind, "stockObserved", snapshot.stock().isPresent(), "storedUnclaimed", available.getOrDefault(kind, 0));
            snapshot.stock().ifPresent(stock -> facts.put("totalOwned", stock.resources().totalQuantity(snapshot.home(), kind)));
            facts.put("exactItems", snapshot.equipment().stream().filter(state -> state.currentItem().filter(value -> value.itemKind().equals(kind)).isPresent()).count());
            node(id, "ITEM", kind, "NOT_APPLICABLE", snapshot.stock().isPresent() ? "OBSERVED" : "UNKNOWN", List.of(), facts);
        }
        return id;
    }
    private void recipe(ProductionRecipe recipe) {
        String id = "recipe:" + recipe.id().value(); var reasons = new ArrayList<String>();
        boolean planner = snapshot.bindings().stream().anyMatch(binding -> binding.plannedRecipes().contains(recipe.id()));
        var stations = snapshot.stations().stream().filter(value -> value.station().capability() == recipe.capability()).toList();
        boolean executor = stations.stream().anyMatch(station -> registered(station.owner()));
        if (!planner) reasons.add("NO_REGISTERED_RECIPE_PLANNER");
        if (stations.isEmpty()) reasons.add("NO_PUBLISHED_COMPATIBLE_STATION");
        else if (!executor) reasons.add("NO_REGISTERED_STATION_EXECUTOR");
        if (!complete) reasons.add("OWNER_PUBLICATION_INCOMPLETE_OR_FAILED");
        boolean connected = planner && executor;
        var jobs = new ArrayList<Map<String, Object>>();
        snapshot.household().ifPresent(household -> household.people().forEach((actor, person) -> person.production()
                .filter(job -> job.recipeId().equals(recipe.id())).ifPresent(job -> jobs.add(row("actor", actor.value(),
                        "execution", job.admission().successor().toString(), "phase", job.phase().name(), "stage", job.stage().name(),
                        "changedAt", job.changedAt(), "phaseAgeTicks", Math.max(0, snapshot.tick() - job.changedAt()), "station", job.station().id().value())))));
        var machines = stations.stream().filter(station -> station.machine().operation().filter(value -> value.recipeId().equals(recipe.id())).isPresent())
                .map(station -> row("station", station.station().id().value(), "revision", station.revision(),
                        "transformed", station.machine().operation().orElseThrow().transformed(), "burnRemaining", station.machine().burnRemaining(snapshot.tick()))).toList();
        String observed = !jobs.isEmpty() || !machines.isEmpty() ? "RETAINED_WORK" : !complete ? "UNKNOWN" : "IDLE";
        if (connected && complete && jobs.isEmpty() && machines.isEmpty()) {
            if (recipe.id().equals(FrontierV3OwnedProductionPlanning.RECIPE) && food == null) {
                reasons.add("DEMAND_PUBLICATION_UNKNOWN"); observed = "UNKNOWN";
            } else if (recipe.id().equals(FrontierV3OwnedProductionPlanning.RECIPE) && food.breadMissing() == 0) {
                reasons.add("FOOD_TARGET_SATISFIED"); observed = "SATISFIED";
            } else {
                if (recipe.allocate(available, 1).isEmpty()) reasons.add("INSUFFICIENT_UNCLAIMED_STORED_INPUTS");
                boolean fuel = snapshot.rules().production().fuels().stream().anyMatch(value -> available.getOrDefault(value.itemKind(), 0) > 0)
                        || stations.stream().anyMatch(value -> value.machine().burnRemaining(snapshot.tick()) > 0);
                if (recipe.requiresCombustion() && !fuel) reasons.add("NO_STORED_FUEL_OR_REMAINING_BURN");
                if (snapshot.staffing().orElseThrow().permissions().workers().getOrDefault(ResidentWorkKind.PRODUCTION, Set.of()).isEmpty()) reasons.add("NO_CURRENT_PRODUCTION_STAFF");
                if (!reasons.isEmpty()) observed = "WAITING";
            }
        }
        var facts = row("recipe", recipe.id().value(), "capability", recipe.capability().name(), "processingMode", recipe.processingMode().name(),
                "jobs", jobs, "machines", machines, "outputPerBatch", recipe.product().quantity(), "ingredientRule", "ALL_GROUPS; ACCEPTED_ITEM_MIX_WITHIN_GROUP",
                "nativeCraftingRecipes", recipe.nativeCraftingRecipe().map(value -> value.candidates().stream().map(ProductionRecipe.Id::value).toList()).orElse(List.of()));
        if (recipe.processingMode() == ProductionRecipe.ProcessingMode.ATTENDED) snapshot.rules().workCatalog().definitions().stream()
                .filter(definition -> definition.resourceKind().equals(recipe.product().itemKind()) && definition.operation() == WorkOperation.PRODUCE)
                .findFirst().ifPresent(definition -> {
                    var capable = snapshot.living().stream().filter(person -> person.capability(definition.capability()) > 0).toList();
                    int fastest = capable.stream().mapToInt(person -> StationSupplyPlanning.attendanceSpeed(snapshot.rules(), recipe.id(), person)).max().orElse(0);
                    var permitted = capable.stream().filter(person -> snapshot.staffing()
                            .filter(economy -> economy.permissions().permits(ResidentWorkKind.PRODUCTION, person.id())).isPresent()).toList();
                    int permittedSpeed = permitted.stream().mapToInt(person -> StationSupplyPlanning.attendanceSpeed(snapshot.rules(), recipe.id(), person)).max().orElse(0);
                    facts.put("workCapacity", row("workUnitsPerBatch", definition.workUnits(), "workWindowTicks", snapshot.rules().residentLife().workTicks(),
                            "capableResidents", capable.size(), "fastestResidentSpeedPermille", fastest, "permittedWorkers", permitted.size(),
                            "fastestPermittedSpeedPermille", permittedSpeed, "singleWorkerFullWindowBatchUpperBound",
                            Math.multiplyExact((long) snapshot.rules().residentLife().workTicks(), fastest) / Math.multiplyExact(definition.workUnits(), 1000L),
                            "scope", "LABOUR_UPPER_BOUND_EXCLUDES_SUPPLY_TRAVEL_MEALS_AND_COMPETING_WORK"));
                });
        node(id, "RECIPE", recipe.id().value(), connected ? "CONNECTED" : !complete && planner ? "UNKNOWN" : "NOT_CONNECTED", observed, reasons, facts);
        String capability = "capability:" + recipe.capability().name();
        node(capability, "CAPABILITY", recipe.capability().name(), "NOT_APPLICABLE", "DESCRIBED", List.of(), Map.of());
        edge(capability, id, "REQUIRES_CAPABILITY", 0, "capability");
        for (var input : recipe.ingredients()) {
            String group = id + "/input/" + input.id().value();
            node(group, "INPUT_CHOICE", "accepted mix: " + input.id().value(), "NOT_APPLICABLE", "DESCRIBED", List.of(), row("quantityPerBatch", input.quantity()));
            for (var kind : input.acceptedItems().stream().sorted().toList()) edge(item(kind), group, "ACCEPTED_INPUT", 0, "contributes_to_group_quantity");
            edge(group, id, "REQUIRED_INPUT", input.quantity(), "items_per_batch");
        }
        if (recipe.requiresCombustion()) {
            String group = id + "/fuel";
            node(group, "FUEL_CHOICE", "fuel alternatives", "NOT_APPLICABLE", "DESCRIBED", List.of(), row("burnTicksPerBatch", recipe.nominalBurnTicksPerBatch(snapshot.rules().workCatalog())));
            for (var fuel : snapshot.rules().production().fuels().stream().sorted(Comparator.comparing(ProductionCatalog.Fuel::itemKind)).toList()) edge(item(fuel.itemKind()), group, "FUEL_ALTERNATIVE", fuel.burnTicks(), "burn_ticks_per_item");
            edge(group, id, "REQUIRES_HEAT", recipe.nominalBurnTicksPerBatch(snapshot.rules().workCatalog()), "baseline_burn_ticks_per_batch");
        }
        for (var station : stations) {
            String stationId = "station:" + station.station().id().value();
            var stationFacts = row("revision", station.revision(), "capability", station.station().capability().name(),
                    "hasSupply", station.supply().isPresent(), "worker", station.worker().map(value -> value.execution().actorId().value()).orElse(""),
                    "hasOperation", station.machine().operation().isPresent(), "pendingEffect", station.pending().isPresent(),
                    "nextReviewTick", station.nextReviewTick(), "burnRemaining", station.machine().burnRemaining(snapshot.tick()));
            station.supply().ifPresent(value -> stationFacts.put("supply", row("recipe", value.recipe().value(), "sequence", value.sequence(),
                    "batches", value.batches(), "materials", value.materials(), "output", value.output().value(),
                    "maintenanceTarget", value.maintenance().map(item -> item.id().value()).orElse(""))));
            station.machine().operation().ifPresent(value -> {
                var operationFacts = row("id", value.id().toString(), "recipe", value.recipeId().value(),
                        "output", value.outputId().value(), "outputQuantity", value.outputQuantity(),
                        "transformed", value.transformed(), "complete", value.complete());
                value.progress().ifPresent(clock -> operationFacts.put("clock", row("requiredMilliWork", clock.requiredMilliWork(),
                        "completedMilliWork", clock.completedMilliWork(), "completedAtSnapshot", clock.completedAt(Math.max(snapshot.tick(), clock.evaluatedAtTick())),
                        "evaluatedAtTick", clock.evaluatedAtTick(), "ratePermille", clock.ratePermille(), "activeUntilTick", clock.activeUntilTick())));
                value.attendance().ifPresent(attendance -> operationFacts.put("attendance", row("speedPermille", attendance.speedPermille(),
                        "permittedUntilTick", attendance.permittedUntilTick())));
                stationFacts.put("operation", operationFacts);
            });
            snapshot.stock().ifPresent(stock -> {
                var ports = new TreeMap<String, Map<String, Integer>>();
                for (var port : List.of(ActorContainerItemOrder.StationPort.INPUT, ActorContainerItemOrder.StationPort.FUEL, ActorContainerItemOrder.StationPort.OUTPUT)) {
                    if (port == ActorContainerItemOrder.StationPort.FUEL && station.station().fuelSlot().isEmpty()) continue;
                    var account = stock.resources().accounts().get(ContainerResourceAccounts.id(station.station().custody(port)));
                    var contents = new TreeMap<String, Integer>();
                    if (account != null) account.lotQuantities().forEach((lot, quantity) -> contents.merge(stock.resources().lots().get(lot).itemKind(), quantity, Math::addExact));
                    ports.put(port.name(), Map.copyOf(contents));
                }
                stationFacts.put("ports", ports);
            });
            node(stationId, "STATION", station.station().id().value(), registered(station.owner()) ? "CONNECTED" : "NOT_CONNECTED", "OBSERVED", List.of(), stationFacts);
            edge(stationId, id, "COMPATIBLE_STATION_ALTERNATIVE", 0, "capability");
        }
        edge(id, item(recipe.product().itemKind()), "PRODUCES", recipe.product().quantity(), "items_per_batch");
    }
    private void nutrition() {
        var facts = row("livingResidents", snapshot.living().size(), "demandKnown", food != null);
        if (food != null) facts.putAll(row("breadTarget", food.breadTarget(), "breadImmediate", food.breadImmediate(), "breadMissing", food.breadMissing(), "wheatTarget", food.wheatTarget(), "wheatMissing", food.wheatMissing(),
                "bakingWorkplaces", HouseholdFoodDemand.attendedBakeries(snapshot.rules(), snapshot.stations()),
                "dailyBreadMaintenance", HouseholdFoodDemand.breadConsumption(snapshot.rules(), snapshot.living(), snapshot.tick()).over(snapshot.rules().residentLife().dayTicks())));
        if (!demandProblem.isEmpty()) facts.put("demandReadFailure", demandProblem);
        node("need:nutrition", "CONSUMER", "resident nutrition", service(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY) ? "CONNECTED" : "NOT_CONNECTED",
                food == null ? "UNKNOWN" : food.breadMissing() > 0 ? "DEMAND" : "SATISFIED", food == null ? List.of("DEMAND_PUBLICATION_UNKNOWN") : List.of(), facts);
        edge(item(FoodCatalog.BREAD), "need:nutrition", "CONSUMED_BY", 0, "metabolism");
    }
    private void clinical() {
        var state = snapshot.clinical().orElse(null); var facts = row("livingResidents", snapshot.living().size());
        if (state != null) {
            facts.put("wounds", state.wounds().values().stream().sorted(Comparator.comparing(io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalWound::actor))
                    .map(wound -> row("actor", wound.actor().value(), "untreated", wound.untreated(), "dressed", wound.dressed(), "harmRevision", wound.harmRevision())).toList());
            facts.put("dressings", state.dressings()); facts.put("recoveryPending", state.recovery().keySet().stream().sorted().map(SubjectId::value).toList());
            state.session().ifPresent(session -> facts.put("session", row("id", session.id().value(), "phase", session.phase().name(), "stockPending", session.stock().isPresent(),
                    "participants", session.participants().values().stream().sorted(Comparator.comparing(ClinicalOwnerState.Participant::actor))
                        .map(person -> row("actor", person.actor().value(), "role", person.role().name(), "execution", person.admission().successor().toString())).toList())));
            snapshot.stock().ifPresent(stock -> facts.put("bandageTarget", OwnedClinicalDemand.bandages(snapshot.rules().clinical(), state, snapshot.living(), stock)));
        }
        node("need:clinical", "CONSUMER", "first aid and treatment", service(CanonicalOwnerId.Kind.CLINICAL) ? "CONNECTED" : "NOT_CONNECTED",
                state == null ? "UNKNOWN" : state.session().isPresent() ? "RETAINED_WORK" : state.wounds().isEmpty() ? "IDLE" : "DEMAND",
                state == null ? List.of("CLINICAL_PUBLICATION_UNKNOWN") : List.of(), facts);
        edge(item(snapshot.rules().clinical().bandage()), "need:clinical", "CONSUMED_BY", 1, "bandage_per_attended_dressing");
    }
    private void trade() {
        var view = snapshot.deliveries(); var facts = row("carrierSlots", snapshot.rules().goodsTrade().supplyPlanning().workCargoSlots());
        view.trade().ifPresent(state -> {
            facts.put("revision", state.revision()); facts.put("quoteExpires", state.quoteExpires());
            state.exchange().ifPresent(value -> facts.put("exchange", FrontierV3OwnedTrade.exchangeFacts(value)));
            facts.put("intents", state.intents().stream().map(value -> row("side", value.side().name(), "item", value.itemKind(), "quantity", value.quantity(), "unitPrice", value.limit().raw())).toList());
            facts.put("sales", state.sales().values().stream().map(value -> row("buyer", value.agreement().buyer().subject().value(), "item", value.agreement().item(), "quantity", value.agreement().quantity(), "action",
                    value.action().name())).toList());
            facts.put("incoming", state.incoming()); facts.put("resourcePending", state.resource().map(value -> value.operation().kind().name()).orElse(""));
            facts.put("moneyPending", state.money().map(value -> value.operation().kind().name()).orElse(""));
            state.job().ifPresent(job -> {
                facts.put("job", row("id", job.id().value(), "actor", job.actor().value(), "seller", job.agreement().seller().subject().value(), "phase", job.phase().name(),
                        "item", job.agreement().item(), "quantity", job.agreement().quantity(), "price", job.agreement().price().raw(), "transportCost", job.agreement().transportCost().raw(), "source",
                                job.cargo().pickup().containerId().value(), "receiver", job.cargo().receiving().containerId().value()));
                edge(item(job.agreement().item()), "need:intersettlement-trade", "PURCHASED_FOR", job.agreement().quantity(), "actual_committed_cargo");
            });
        });
        view.money().ifPresent(state -> {
            facts.put("availableMoney", state.ledger().availableToReserve(snapshot.home()).raw());
            facts.put("balance", state.ledger().require(snapshot.home()).balance().raw());
            var receipt = state.receipts().get(new CanonicalOwnerId(snapshot.world(), CanonicalOwnerId.Kind.TRADE, snapshot.home()));
            if (receipt != null) facts.put("lastMoney", row("action", receipt.operation().kind().name(), "reason", receipt.reservation().reasonId().value(), "amount", receipt.reservation().amount().raw()));
        });
        node("need:intersettlement-trade", "CONSUMER", "economically selected intersettlement collection", service(CanonicalOwnerId.Kind.TRADE) ? "CONNECTED" : "NOT_CONNECTED",
                view.trade().isEmpty() ? "UNKNOWN" : view.trade().orElseThrow().job().isPresent() ? "RETAINED_WORK" : "IDLE", view.trade().isEmpty() ? List.of("TRADE_PUBLICATION_UNKNOWN") : List.of(), facts);
    }
    private void logistics() {
        var view = snapshot.deliveries(); var facts = row("workCargoSlots", snapshot.rules().goodsTrade().supplyPlanning().workCargoSlots());
        facts.put("requests", view.needs().stream().map(need -> row("id", need.id().value(), "requester", need.requester().subject().value(),
                "route", need.route().toString(), "payload", need.payload().toString(), "priority", need.priority().name(),
                "timing", need.timing().map(dates -> row("basis", dates.basis(), "usefulByTick", dates.usefulByTick(),
                        "milestones", dates.milestones())).orElse(Map.of()))).toList());
        view.state().ifPresent(state -> {
            facts.put("revision", state.revision()); facts.put("stockPending", state.stock().isPresent());
            facts.put("jobs", state.jobs().values().stream().sorted(Comparator.comparing(LogisticsJob::actor)).map(job -> row("actor", job.actor().value(),
                    "execution", job.admission().successor().toString(), "requester", job.requester().subject().value(), "request", job.request().value(),
                    "phase", job.phase().name(), "cargo", cargo(job.cargo()), "target", job.target().toString())).toList());
        });
        facts.put("stationOrders", snapshot.stations().stream().flatMap(station -> station.supply().stream()).map(order -> row("station", order.producer().subject().value(),
                "sequence", order.sequence(), "recipe", order.recipe().value(), "batches", order.batches(), "materials", order.materials(),
                "maintenance", order.maintenance().map(item -> item.id().value()).orElse(""), "output", order.output().value())).toList());
        node("need:internal-delivery", "CONSUMER", "internal material and equipment delivery", service(CanonicalOwnerId.Kind.LOGISTICS) ? "CONNECTED" : "NOT_CONNECTED",
                view.state().isEmpty() ? "UNKNOWN" : !view.state().orElseThrow().jobs().isEmpty() ? "RETAINED_WORK" : view.needs().isEmpty() ? "IDLE" : "DEMAND",
                view.state().isEmpty() ? List.of("LOGISTICS_PUBLICATION_UNKNOWN") : List.of(), facts);
    }
    /** Request identity survives changing station orders. It is not proof that
     * an old manifest still covers the current port's economic assignment. */
    private void deliveryDependencies() {
        var view = snapshot.deliveries();
        var state = view.state();
        var logistics = new CanonicalOwnerId(snapshot.world(), CanonicalOwnerId.Kind.LOGISTICS, snapshot.home());
        String executor = owner(logistics, state.map(LogisticsOwnerState::revision).orElse(-1L));
        var jobs = state.map(value -> value.jobs().values()).orElse(List.of());
        var active = jobs.stream().filter(job -> job.phase() != LogisticsJob.Phase.CLEARING && job.phase() != LogisticsJob.Phase.RELEASING).toList();
        for (var need : view.needs()) {
            String id = deliveryRequestId(need.requester(), need.id());
            var facts = row("requester", need.requester().toString(), "request", need.id().value(),
                    "priority", need.priority().name(), "route", need.route().toString(), "payload", need.payload().toString(),
                    "logisticsRevision", state.map(LogisticsOwnerState::revision).orElse(-1L),
                    "evidenceTick", snapshot.tick(), "waitAgeKnown", false,
                    "consistency", "INDEPENDENT_OWNER_PUBLICATIONS");
            need.timing().ifPresent(dates -> facts.put("timing", row("basis", dates.basis(), "milestones", dates.milestones())));
            facts.put("causalCoverage", need.obligation().isPresent() ? "DECLARED_INTENT" : "UNDECLARED_INTENT");
            need.obligation().ifPresent(value -> facts.put("obligation", value));
            boolean known = state.isPresent() && snapshot.stock().isPresent();
            String observed = "UNKNOWN";
            if (known) {
                var remaining = need.remainingAfter(active, snapshot.stock().orElseThrow().allocations());
                observed = remaining.isEmpty() ? "COVERED_BY_RETAINED_EXECUTION"
                        : remaining.orElseThrow().equals(need) ? "AWAITING_ADMISSION" : "PARTIALLY_COMMITTED";
                facts.put("remainingPayload", remaining.map(value -> value.payload().toString()).orElse(""));
                facts.put("coverageMeaning", "RETAINED_MANIFEST_NOT_ARRIVAL_OR_DELIVERY_RECEIPT");
            }
            node(id, "DELIVERY_REQUEST", need.id().value(), "CONNECTED", observed,
                    known ? List.of() : List.of("DELIVERY_OR_STOCK_PUBLICATION_UNKNOWN"), facts);
            edge("need:internal-delivery", id, "CURRENT_DELIVERY_REQUEST", 0, "identity");
            edge(id, executor, "EXECUTED_BY", 0, "identity");
            need.obligation().ifPresent(value -> edge(intent(value.consumer()), id, "REQUIRES_DELIVERY", value.quantity(), value.item()));
            switch (need.route()) {
                case CargoDeliveryNeed.Supply supply -> deliveryPort(id, supply.receiving(), "DECLARED_RECEIVING_PORT");
                case CargoDeliveryNeed.Collect collect -> deliveryPort(id, collect.pickup(), "DECLARED_PICKUP_PORT");
                case CargoDeliveryNeed.Drain drain -> deliveryPort(id, drain.pickup(), "DECLARED_PICKUP_PORT");
                case CargoDeliveryNeed.Relocate move -> {
                    deliveryPort(id, move.pickup(), "DECLARED_PICKUP_PORT");
                    deliveryPort(id, move.receiving(), "DECLARED_RECEIVING_PORT");
                }
            }
            if (need.obligation().isEmpty() && need.payload() instanceof CargoDeliveryNeed.Material material) snapshot.stock().ifPresent(stock ->
                    need.materialDestination().flatMap(destination -> stock.allocations().purpose(need.requester(), destination, material.kind()))
                            .ifPresent(use -> deliveryPurpose(id, use, "CURRENT_PORT_ALLOCATION")));
        }
        for (var job : jobs.stream().sorted(Comparator.comparing(LogisticsJob::actor)).toList()) {
            var execution = job.admission().successor();
            String id = deliveryExecutionId(execution);
            boolean cleanup = job.phase() == LogisticsJob.Phase.CLEARING || job.phase() == LogisticsJob.Phase.RELEASING;
            var facts = row("actor", job.actor().value(), "execution", execution.toString(), "requester", job.requester().toString(),
                    "request", job.request().value(), "phase", job.phase().name(), "transition", job.transition(),
                    "cargo", cargo(job.cargo()), "target", job.target().toString(), "historicalProgressProven", false,
                    "deliveryReceiptKnown", false, "cleanupOnly", cleanup, "evidenceTick", snapshot.tick());
            job.economicUse().ifPresent(use -> {
                facts.put("economicUse", row("step", use.step().value(), "producer", use.producer().toString(),
                        "destination", use.destination().toString(), "item", use.item()));
                snapshot.stock().ifPresent(stock -> facts.put("retainedByCurrentAllocation", stock.allocations().retainsDelivery(use)));
            });
            job.obligation().ifPresent(value -> facts.put("obligation", value));
            state.orElseThrow().stock().filter(request -> LogisticsOwnerState.access(request).activity().execution().equals(execution))
                    .ifPresent(request -> facts.put("pendingStockOperation", request.operation().toString()));
            node(id, "DELIVERY_EXECUTION", job.id().value(), "CONNECTED", cleanup ? "CLEANUP" : "RETAINED_WORK", List.of(), facts);
            edge(id, executor, "EXECUTED_BY", 0, "identity");
            job.obligation().ifPresent(value -> edge(intent(value.consumer()), id,
                    cleanup ? "CLEANUP_OF_INTENT_DELIVERY" : "CAUSED_DELIVERY_EXECUTION", 0, "manifest_not_fulfillment"));
            view.needs().stream().filter(need -> need.requester().equals(job.requester()) && need.id().equals(job.request()))
                    .forEach(need -> edge(deliveryRequestId(need.requester(), need.id()), id, "SAME_REQUEST_IDENTITY", 0, "identity_not_coverage"));
            if (!cleanup) snapshot.stock().ifPresent(stock -> view.needs().stream()
                    .filter(need -> !need.remainingAfter(List.of(job), stock.allocations()).equals(Optional.of(need)))
                    .forEach(need -> {
                        String request = deliveryRequestId(need.requester(), need.id());
                        edge(id, request, "CONTRIBUTES_TO_CURRENT_REQUEST", 0, "manifest_not_delivery_receipt");
                        edge(request, id, "CURRENT_REQUEST_COVERAGE", 0, "manifest_not_delivery_receipt");
                    }));
            job.economicUse().ifPresent(use -> deliveryPurpose(id, use, "RETAINED_ECONOMIC_PURPOSE"));
        }
    }
    private static String deliveryRequestId(CanonicalOwnerId requester, SubjectId request) {
        return "delivery-request:" + requester.kind() + "/" + requester.subject().value() + "/" + request.value();
    }
    private static String deliveryExecutionId(io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution) {
        return "delivery-execution:" + execution.actorId().value() + "/" + execution.activityOwnerId().value() + "/" + execution.generation();
    }
    private void deliveryPreparations() {
        snapshot.deliveries().demandPreparation().ifPresent(preparation -> {
            String id = "delivery-demand-preparation:" + snapshot.home().value();
            var facts = row("capturedAllocationSequence", preparation.allocationSequence(), "plannedAtTick", preparation.plannedAtTick(),
                    "evidenceTick", snapshot.tick(), "statusSource", "ACTUAL_RETAINED_DEMAND_PREPARATION",
                    "outcomeMeaning", "CALCULATION_NOT_A_DELIVERY_OR_RESOURCE_ADMISSION");
            if (!preparation.failure().isEmpty()) facts.put("failure", preparation.failure());
            node(id, "DELIVERY_DEMAND_PREPARATION", "delivery requests", "CONNECTED", preparation.phase(), List.of(), facts);
            edge(publishedOwner(new CanonicalOwnerId(snapshot.world(), CanonicalOwnerId.Kind.LOGISTICS, snapshot.home())),
                    id, "RETAINED_DEMAND_PREPARATION", 0, "actual_owner_calculation");
            preparation.condition().ifPresent(condition -> preparationWait(id, condition, preparation.phase()));
        });
        var currentRemainders = new HashSet<CargoDeliveryNeed>();
        snapshot.stock().ifPresent(stock -> snapshot.deliveries().state().ifPresent(state -> {
            var active = state.jobs().values().stream().filter(job -> job.phase() != LogisticsJob.Phase.CLEARING && job.phase() != LogisticsJob.Phase.RELEASING).toList();
            snapshot.deliveries().needs().forEach(need -> need.remainingAfter(active, stock.allocations()).ifPresent(currentRemainders::add));
        }));
        for (var preparation : snapshot.deliveries().preparations()) {
            var need = preparation.need();
            String request = deliveryRequestId(need.requester(), need.id());
            if (!nodes.containsKey(request)) node(request, "DELIVERY_REQUEST", need.id().value(), "UNKNOWN", "UNKNOWN",
                    List.of("NEED_PUBLICATION_NOT_CORRELATED"), row("requester", need.requester().toString(), "request", need.id().value()));
            String id = "delivery-preparation:" + preparation.key().command().value() + "/" + preparation.lifetime();
            var facts = row("requester", need.requester().toString(), "request", need.id().value(), "profile", preparation.profile().toString(),
                    "lifetime", preparation.lifetime(), "executor", preparation.key().owner().toString(), "command", preparation.key().command().value(),
                    "evidenceTick", snapshot.tick(), "statusSource", "ACTUAL_RETAINED_PREPARATION_CURSOR",
                    "outcomeMeaning", "PREPARATION_NOT_WORKER_OR_RESOURCE_ADMISSION");
            facts.put("capturedRoute", need.route().toString()); facts.put("capturedPayload", need.payload().toString());
            boolean matchesRemainder = currentRemainders.contains(need);
            facts.put("matchesCurrentRemainder", matchesRemainder);
            if (!preparation.failure().isEmpty()) facts.put("failure", preparation.failure());
            preparation.retryAtTick().ifPresent(tick -> facts.put("retryAtGameTick", tick));
            var reasons = preparation.condition().isPresent() ? List.<String>of()
                    : List.of("DOMAIN_GATE_WITHOUT_COMMON_WAIT_CONTRACT");
            node(id, "DELIVERY_PREPARATION", need.id().value(), "CONNECTED", preparation.phase(), reasons, facts);
            edge(request, id, "RETAINED_PREPARATION", 0, "identity_not_confirmation_of_current_payload");
            if (matchesRemainder) edge(request, id, "CURRENT_REMAINDER_PREPARATION", 0, "exact_captured_remaining_request");
            preparation.condition().ifPresent(condition -> preparationWait(id, condition, preparation.phase()));
        }
        for (var preparation : snapshot.deliveries().followingApproaches()) {
            String consumer = deliveryExecutionId(preparation.execution());
            if (!nodes.containsKey(consumer)) node(consumer, "DELIVERY_EXECUTION", preparation.execution().activityOwnerId().value(), "UNKNOWN", "UNKNOWN",
                    List.of("EXECUTION_PUBLICATION_NOT_CORRELATED"), row("execution", preparation.execution().toString()));
            String id = "receiving-approach:" + consumer;
            var facts = row("execution", preparation.execution().toString(), "evidenceTick", snapshot.tick(),
                    "statusSource", "ACTUAL_RETAINED_RECEIVING_APPROACH", "outcomeMeaning", "PREPARATION_NOT_TRANSFER_OR_CAPACITY_ADMISSION");
            if (!preparation.failure().isEmpty()) facts.put("failure", preparation.failure());
            node(id, "RECEIVING_APPROACH_PREPARATION", preparation.execution().actorId().value(), "CONNECTED", preparation.phase(), List.of(), facts);
            edge(consumer, id, "RETAINED_RECEIVING_APPROACH", 0, "exact_execution_identity");
            preparationWait(id, preparation.condition(), preparation.phase());
        }
    }
    private void workerPreparations() {
        for (var preparation : snapshot.workerPreparations()) {
            String id = "worker-preparation:" + preparation.command().value();
            var facts = row("actor", preparation.actor().value(), "command", preparation.command().value(),
                    "evidenceTick", snapshot.tick(), "statusSource", "ACTUAL_RETAINED_PRODUCTION_PREPARATION",
                    "outcomeMeaning", "PREPARATION_NOT_STATION_OR_WORKER_ADMISSION");
            if (!preparation.failure().isEmpty()) facts.put("failure", preparation.failure());
            node(id, "WORKER_PREPARATION", preparation.actor().value(), "CONNECTED", preparation.phase(),
                    preparation.condition().isPresent() ? List.of() : List.of("DOMAIN_GATE_WITHOUT_COMMON_WAIT_CONTRACT"), facts);
            var controller = new CanonicalOwnerId(snapshot.world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, snapshot.home());
            edge(publishedOwner(controller), id, "RETAINED_WORKER_PREPARATION", 0, "identity_not_admission");
            preparation.condition().ifPresent(condition -> preparationWait(id, condition, preparation.phase()));
        }
    }
    private void fieldSelections() {
        var controller = new CanonicalOwnerId(snapshot.world(), CanonicalOwnerId.Kind.CULTIVATION, snapshot.home());
        snapshot.cultivationPreparations().worker().ifPresent(preparation -> {
            String id = "field-worker-preparation:" + snapshot.home().value();
            node(id, "FIELD_WORKER_PREPARATION", snapshot.home().value(), "CONNECTED", preparation.phase(), List.of(),
                    row("failure", preparation.failure(), "statusSource", "ACTUAL_FIELD_ADMISSION_DECISION", "meaning", "NEW_WORKER_GATE_NOT_ALL_CURRENT_WORK",
                            "decision", OwnerAdmissionTrace.facts(preparation.decision()), "fieldRevision", preparation.fieldRevision(), "stockRevision", preparation.stockRevision(),
                            "sources", preparation.sources(), "evidence", preparation.evidence(), "calculation", preparation.calculation(), "lastPreparationOutcome", preparation.lastPreparation().map(OwnerAdmissionTrace::facts).orElse(Map.of()),
                            "lastOwnerReviews", preparation.lastOwnerReviews().stream().map(value -> row("actor", value.actor().value(), "execution", value.execution().toString(),
                                    "decision", OwnerAdmissionTrace.facts(value.decision()))).toList(), "routes", preparation.routes().map(value -> row("next", value.next(), "discovered", value.discovered(), "pending", value.pending(),
                                            "inspected", value.inspected(), "lastStatus", value.lastStatus(), "lastReason", value.lastReason())).orElse(Map.of())));
            edge(publishedOwner(controller), id, "RETAINED_WORKER_PREPARATION", 0, "identity_not_admission");
            for (var source : preparation.sources()) edge("source-request:" + source.id().value(), id, "SOURCE_WORKER_ADMISSION_DECISION", 0, "exact_captured_source_use_not_all_current_work");
            preparation.condition().ifPresent(condition -> preparationWait(id, condition, preparation.phase()));
            for (var reviewed : preparation.lastOwnerReviews()) {
                String result = "field-admission-review:" + reviewed.execution();
                node(result, "FIELD_ADMISSION_REVIEW", reviewed.actor().value(), "CONNECTED", reviewed.decision().state().name(),
                        List.of(reviewed.decision().reason()), row("execution", reviewed.execution().toString(), "decision", OwnerAdmissionTrace.facts(reviewed.decision()),
                                "origin", reviewed.origin().map(value -> Map.of("selectionKey", value.selectionKey(), "resultKey", value.attempt().resultKey())).orElse(Map.of()),
                                "statusSource", "ACTUAL_ADOPTED_OWNER_REPLY", "meaning", "PREVIOUS_OFFER_REVIEW_NOT_CURRENT_GATE"));
                edge(id, result, "PREVIOUS_OWNER_ADMISSION_RESULT", 0, "same_adapter_not_current_blocker");
                edge(result, publishedOwner(controller), "REVIEWED_BY", 0, "identity_not_current_ownership");
            }
        });
        for (var selection : snapshot.cultivationPreparations().cells()) {
            var part = (OwnerCalculationPartDependency) selection.condition().dependency();
            String id = "field-selection:" + part.resultKey();
            node(id, "FIELD_CELL_SELECTION", selection.actor().value(), "CONNECTED", selection.phase(), List.of(),
                    row("actor", selection.actor().value(), "execution", selection.execution().toString(), "failure", selection.failure(),
                            "statusSource", "ACTUAL_FIELD_SELECTION_ATTEMPT", "meaning", "ADVICE_NOT_CELL_ADMISSION_OR_WORK"));
            edge(publishedOwner(controller), id, "RETAINED_CELL_SELECTION", 0, "identity_not_admission");
            preparationWait(id, selection.condition(), selection.phase());
            var parent = nodes.get(part.calculation().resultKey());
            nodes.put(parent.id(), new Node(parent.id(), parent.kind(), parent.label(), parent.connection(), selection.parentPhase(), parent.reasons(), parent.facts()));
        }
    }
    private void preparationWait(String id, OwnerWait condition, String phase) {
        retainedWait(id, condition, phase);
        if (condition.dependency() instanceof OwnerCalculationDependency || condition.dependency() instanceof OwnerCalculationPartDependency
                || condition.dependency() instanceof OwnerReplyDependency) {
            String key = condition.dependency() instanceof OwnerCalculationDependency calculation ? calculation.resultKey()
                    : condition.dependency() instanceof OwnerCalculationPartDependency part ? part.resultKey()
                    : ((OwnerReplyDependency) condition.dependency()).resultKey();
            var result = nodes.get(key);
            nodes.put(key, new Node(result.id(), result.kind(), result.label(), result.connection(), phase, result.reasons(), result.facts()));
        }
    }
    /** These edges describe the scheduler's actual retained condition. No
     * readiness predicate, native read or business-policy inference runs here. */
    private void sourceWorkResults() {
        snapshot.fields().ifPresent(state -> state.jobs().values().stream().filter(job -> job.phase() == CultivationJob.Phase.EFFECT)
                .forEach(job -> job.work().flatMap(CultivationJob.CellWork::completed).ifPresent(completed -> sourceWorkResult(state.owner(), job.changedAt(), completed.result()))));
        snapshot.forest().ifPresent(state -> state.jobs().values().stream().filter(job -> job.phase() == ForestryJob.Phase.EFFECT)
                .forEach(job -> job.work().flatMap(ForestryJob.Work::completed).ifPresent(completed -> sourceWorkResult(state.owner(), job.changedAt(), completed.result()))));
        snapshot.mining().ifPresent(state -> state.jobs().values().stream().filter(job -> job.phase() == MiningJob.Phase.EFFECT)
                .forEach(job -> job.work().flatMap(MiningJob.Work::completed).ifPresent(completed -> sourceWorkResult(state.owner(), job.changedAt(), completed.result()))));
    }
    private void sourceWorkResult(CanonicalOwnerId producer, long since, OwnerWorkResultDependency result) {
        String consumer = result.resultKey() + "/source-adoption";
        node(consumer, "SOURCE_WORK", result.effect().activity().execution().activityOwnerId().value(), "CONNECTED", "AWAITING_ADOPTION", List.of(),
                row("producer", producer.toString(), "execution", result.effect().activity().execution().toString(), "intent", result.effect().intent().toString(),
                        "statusSource", "ACTUAL_RETAINED_COMPLETION", "evidenceTick", snapshot.tick()));
        edge(publishedOwner(producer), consumer, "RETAINED_WORK_RESULT", 0, "current_effect_phase");
        retainedWait(consumer, new OwnerWait(result, OwnerWait.ExpectedResult.EFFECT_TERMINAL, "WORK_CONSEQUENCES", since), "RETAINED_FOR_SOURCE_ADOPTION");
    }
    private OwnerWorkResultDependency.Observation workObservation(OwnerWorkResultDependency result) {
        var tool = result.tool().flatMap(request -> snapshot.equipment().stream().filter(value -> value.owner().equals(request.target())).findFirst());
        return result.observe(snapshot.stock(), tool);
    }
    private void continuationDependencies() {
        for (var continuation : snapshot.deliveries().continuations()) {
            String consumer = deliveryExecutionId(continuation.execution());
            if (!nodes.containsKey(consumer)) node(consumer, "CONTINUATION", continuation.execution().activityOwnerId().value(), "UNKNOWN", "UNKNOWN",
                    List.of("EXECUTION_PUBLICATION_NOT_CORRELATED"), row("execution", continuation.execution().toString()));
            if (continuation.condition().isPresent()) retainedWait(consumer, continuation.condition().orElseThrow(), continuation.phase().name());
            else {
                String id = consumer + "/service-ready";
                var facts = row("consumer", consumer, "service", id, "execution", continuation.execution().toString(),
                        "status", "READY_FOR_REVIEW", "outcome", "SERVICE_ALREADY_QUEUED", "phase", continuation.phase().name(),
                        "reason", "OWNER_SERVICE_QUEUED", "expectedWake", "SERVICE_ALREADY_QUEUED", "producers", List.of(),
                        "statusSource", "ACTUAL_CONTINUATION_QUEUE", "evidenceTick", snapshot.tick(),
                        "readyMeaning", "BOUNDED_REVIEW_NOT_SUCCESS", "prerequisiteCaptured", false);
                queuedServices.put(id, Collections.unmodifiableMap(facts));
                node(id, "OWNER_SERVICE", continuation.execution().activityOwnerId().value(), "CONNECTED", "READY_FOR_REVIEW", List.of(), facts);
                edge(consumer, id, "ACTUAL_QUEUED_REVIEW", 0, "exact_execution_in_pending_queue");
            }
        }
        snapshot.stationContinuations().forEach((station, condition) -> {
            String consumer = "station:" + station.subject().value();
            if (!nodes.containsKey(consumer)) node(consumer, "STATION", station.subject().value(), "UNKNOWN", "UNKNOWN",
                    List.of("STATION_PUBLICATION_UNAVAILABLE"), row("owner", station.toString()));
            retainedWait(consumer, condition, "RETAINED_FOR_REVIEW");
        });
    }
    private void retainedWait(String consumer, OwnerWait condition, String phase) {
        retainedWait(consumer, condition, phase, false, false);
    }
    private void retainedWait(String consumer, OwnerWait condition, String phase, boolean reviewReady, boolean uncertain) {
        String id = consumer + "/wait";
        retained.put(id, new Retained(consumer, condition, phase, reviewReady, uncertain));
        var facts = row("reason", condition.reason(), "expectedResult", condition.expectedResult().name(),
                "sinceTick", condition.sinceTick(), "ageTicks", Math.max(0, snapshot.tick() - condition.sinceTick()),
                "evidenceTick", snapshot.tick(), "statusSource", "ACTUAL_CONTINUATION_REGISTRY",
                "wakeMeaning", "BOUNDED_REVIEW_NOT_SUCCESS_OR_RESOURCE_AUTHORITY");
        var observedVersions = condition.dependency() instanceof OwnerReviewDependency review ? review.publications()
                : condition.dependency() instanceof OwnerVersionDependency versions ? versions
                : condition.dependency() instanceof OwnerResultDependency result ? result.reconsideration() : null;
        if (observedVersions != null) facts.put("observedVersions", observedVersions.observed().entrySet().stream()
                .sorted(Comparator.comparing(entry -> entry.getKey().toString())).map(entry -> row("producer", entry.getKey().toString(), "sequence", entry.getValue())).toList());
        if (condition.dependency() instanceof OwnerReviewDependency) facts.put("wakeMode", "ANY_CHANGED_PUBLICATION_OR_DEADLINE");
        if (condition.dependency() instanceof OwnerResultDependency) facts.put("wakeMode", "EXACT_RESULT_OR_CHANGED_CONSUMER");
        node(id, "CONTINUATION_WAIT", condition.reason(), "CONNECTED", phase, List.of(), facts);
        edge(consumer, id, "ACTUAL_CONTINUATION", 0, "identity");
        var dependency = condition.dependency() instanceof OwnerResultDependency awaited ? awaited.result() : condition.dependency();
        if (condition.dependency() instanceof OwnerResultDependency awaited)
            for (var producer : awaited.reconsideration().producers()) edge(id, publishedOwner(producer), "CHANGED_CONSUMER_CONTEXT", 0, "review_not_result");
        if (dependency instanceof OwnerProductionPlanDependency result) {
            var state = snapshot.staffing().filter(value -> value.owner().equals(result.plan().owner()));
            node(result.resultKey(), "OWNER_RESULT", "production plan", "CONNECTED", state.map(value -> ProductionPlanResponses.observe(result.plan(), value).name()).orElse("OWNER_PUBLICATION_UNAVAILABLE"), List.of(),
                    row("producer", result.plan().owner().toString(), "planSequence", result.plan().sequence(), "resultKey", result.resultKey(),
                            "confirmationMeaning", "EXACT_CANONICAL_PLAN_NOT_STOCK_ADMISSION", "expectedResult", condition.expectedResult().name()));
            edge(id, result.resultKey(), "AWAITS_EXACT_RESULT", 0, "identity");
            edge(result.resultKey(), publishedOwner(result.plan().owner()), "PRODUCED_BY", 0, "identity");
        } else if (dependency instanceof OwnerStockRequestDependency result) {
            String key = result.resultKey();
            var request = result.request();
            var response = snapshot.stock().filter(stock -> stock.owner().equals(request.target()));
            var consumerState = snapshot.deliveries().state().filter(state -> state.owner().equals(result.replyOwner()));
            // Only the captured forwarding owner can certify its refusal.
            var refused = consumerState.flatMap(ignored -> snapshot.deliveries().refusedStock());
            String observation = response.map(stock -> ResourceStockResponses.observe(stock, request, refused).name()).orElse("STOCK_PUBLICATION_UNAVAILABLE");
            node(key, "OWNER_RESULT", request.operation().kind().name(), "CONNECTED", observation, List.of(),
                    row("producer", request.target().toString(), "replyOwner", result.replyOwner().toString(), "request", request.operation().toString(),
                            "requestType", request.getClass().getSimpleName(), "expectedResult", condition.expectedResult().name(),
                            "resultKey", key, "consumerContext", consumerState.map(state -> result.retainedBy(state.stock()) ? "REQUEST_RETAINED" : "REVIEW_REQUIRED").orElse("UNKNOWN"),
                            "evidence", "EXACT_REQUEST_AND_CAPTURED_OWNER_PUBLICATIONS"));
            edge(id, key, "AWAITS_EXACT_RESULT", 0, "identity");
            edge(key, publishedOwner(request.target()), "PRODUCED_BY", 0, "identity");
            edge(key, publishedOwner(result.replyOwner()), "REFUSAL_FORWARDED_BY", 0, "identity");
        } else if (dependency instanceof OwnerWorkResultDependency result) {
            var observed = workObservation(result);
            String key = result.resultKey();
            node(key, "WORK_EFFECT_RESULT", result.effect().intent().toString(), "CONNECTED",
                    observed.ready() ? "READY_FOR_SOURCE_ADOPTION" : observed.completeEvidence() ? "AWAITING_PEERS" : "UNKNOWN", List.of(),
                    row("resultKey", key, "execution", result.effect().activity().execution().toString(),
                            "material", observed.material().status().name(), "tool", observed.tool().status().name(),
                            "meaning", "ALL_REQUIRED_CONSEQUENCES_NOT_SOURCE_ADOPTION", "evidence", "SAME_EXECUTION_DEPENDENCY_OBSERVATION"));
            edge(id, key, "AWAITS_ALL_RESULTS", 0, "all_declared_parts");
            for (var part : List.of(observed.material(), observed.tool())) part.result().ifPresent(operation -> {
                node(operation.resultKey(), "OWNER_RESULT", operation.operation().kind().name(), "CONNECTED", part.status().name(), List.of(),
                        row("resultKey", operation.resultKey(), "producer", operation.producer().toString(), "request", operation.operation().toString(),
                                "evidence", part.status() == OwnerWorkResultDependency.Status.CONFIRMED ? "EXACT_CANONICAL_WORK_RECEIPT"
                                        : part.status() == OwnerWorkResultDependency.Status.PUBLICATION_UNKNOWN ? "PEER_PUBLICATION_NOT_CAPTURED" : "EXACT_RECEIPT_NOT_CONFIRMED"));
                edge(key, operation.resultKey(), "REQUIRED_RESULT", 0, "all");
                edge(operation.resultKey(), publishedOwner(operation.producer()), "PRODUCED_BY", 0, "identity");
            });
        } else if (dependency instanceof OwnerReplyDependency reply) {
            String key = reply.resultKey();
            node(key, "OWNER_REPLY_RESULT", reply.phase(), "CONNECTED", "REPLY_NOT_CAPTURED", List.of(),
                    row("producer", reply.producer().toString(), "origin", reply.origin().map(OwnerCalculationDependency::resultKey).orElse("DIRECT_OWNER_REQUEST"), "replyAddress", reply.replyAddress(),
                            "resultKey", key, "meaning", "REPLY_REQUIRES_DOMAIN_INTERPRETATION"));
            edge(id, key, "AWAITS_EXACT_REPLY", 0, "actual_retained_ask");
            edge(key, publishedOwner(reply.producer()), "REPLIED_BY", 0, "identity");
        } else if (dependency instanceof OwnerOperationDependency result) {
            var operation = result.operation();
            String key = result.resultKey();
            var cold = snapshot.stock().filter(stock -> stock.owner().equals(result.producer()))
                    .map(stock -> stock.stationUses().get(operation.producer())).filter(receipt -> receipt.operation().equals(operation));
            String observation = cold.isPresent() ? "APPLIED" : "RECEIPT_NOT_CAPTURED";
            node(key, "OWNER_RESULT", operation.kind().name(), "CONNECTED", observation, List.of(),
                    row("producer", result.producer().toString(), "request", operation.toString(), "expectedResult", condition.expectedResult().name(),
                            "resultKey", key, "evidence", cold.isPresent() ? "EXACT_CANONICAL_STATION_RECEIPT" : "NO_TERMINAL_RECEIPT_IN_SNAPSHOT"));
            edge(id, key, "AWAITS_EXACT_RESULT", 0, "identity");
            edge(key, publishedOwner(result.producer()), "PRODUCED_BY", 0, "identity");
        } else if (dependency instanceof OwnerNativeEffectDependency result) {
            String key = result.resultKey();
            var nativeFacts = row("producer", result.producer().toString(), "intent", result.intent().toString(), "phase", result.phase().name(),
                    "resultKey", key, "releaseMeaning", "REPLY_REMOVAL_NOT_RESOURCE_OUTCOME");
            String observation = "STOCK_PUBLICATION_UNAVAILABLE";
            var stock = snapshot.stock().filter(value -> value.owner().equals(result.producer()));
            if (stock.isPresent()) {
                try { observation = ResourceStockNativeResponses.observe(result, stock.orElseThrow()).name(); }
                catch (IllegalArgumentException inconsistent) { observation = "IDENTITY_CONFLICT"; nativeFacts.put("conflict", inconsistent.getMessage()); }
                stock.orElseThrow().nativeEffects().intention(result.intent()).ifPresent(request -> nativeFacts.put("admittedOperation", request.operation().toString()));
            }
            node(key, "NATIVE_EFFECT_RESULT", result.phase().name(), "CONNECTED", observation, List.of(), nativeFacts);
            edge(id, key, "AWAITS_EXACT_RESULT", 0, "identity");
            edge(key, publishedOwner(result.producer()), "PRODUCED_BY", 0, "identity");
        } else if (dependency instanceof OwnerCalculationPartDependency part) {
            String parent = calculationResult(part.calculation(), OwnerWait.ExpectedResult.CALCULATION_COMPLETION);
            node(part.resultKey(), "CALCULATION_PART_RESULT", part.part(), "CONNECTED", "RESULT_NOT_CAPTURED", List.of(),
                    row("parentResult", parent, "resultKey", part.resultKey(), "expectedResult", condition.expectedResult().name(),
                            "meaning", "ONE_CHILD_NOT_PARENT_COMPLETION"));
            edge(id, part.resultKey(), "AWAITS_CALCULATION_PART", 0, "identity");
            edge(part.resultKey(), parent, "COMPUTED_IN", 0, "identity_not_completion_barrier");
        } else if (dependency instanceof OwnerCalculationDependency result) {
            edge(id, calculationResult(result, condition.expectedResult()), "AWAITS_CALCULATION", 0, "identity");
        } else if (dependency instanceof OwnerNavigationDependency inputs) {
            String attempt = calculationResult(inputs.calculation(), condition.expectedResult());
            edge(id, attempt, "PREPARATION_ATTEMPT", 0, "identity_not_pending_future");
            int index = 0;
            for (var request : inputs.requests()) {
                String read = attempt + "/route-read/" + index++;
                node(read, "NAVIGATION_READ", inputs.consumer().command().value(), "CONNECTED", "READ_NOT_CAPTURED", List.of(),
                        row("start", request.start().toString(), "targets", request.targets().stream().map(Object::toString).toList(),
                                "extent", request.extent().toString(), "waitOwner", inputs.consumer().owner().toString(),
                                "statusSource", "ACTUAL_RETAINED_NAVIGATION_SUBSCRIPTION", "producer", "NATIVE_NAVIGATION_READ_DELIVERY",
                                "readMeaning", "REQUESTED_READ_NOT_ROUTE_OR_ARRIVAL_PROOF"));
                edge(id, read, "AWAITS_NAVIGATION_READ", 0, "exact_retained_request");
            }
        } else if (dependency instanceof OwnerReviewDependency review) {
            for (var producer : review.producers()) edge(id, publishedOwner(producer), "ALTERNATIVE_PUBLICATION", 0, "identity");
            review.deadline().ifPresent(at -> {
                String clock = id + "/clock";
                node(clock, "GAME_CLOCK_DEADLINE", Long.toString(at), "CONNECTED", snapshot.tick() >= at ? "DUE" : "PENDING", List.of(),
                        row("atTick", at, "snapshotTick", snapshot.tick(), "clock", "WORLD_GAME_TIME", "wakeMeaning", "BOUNDED_REVALIDATION"));
                edge(id, clock, "ALTERNATIVE_CLOCK", at, "game_tick");
            });
        } else for (var producer : condition.dependency().producers()) edge(id, publishedOwner(producer), "OBSERVES_PUBLICATION", 0, "identity");
    }
    private record Evidence(String status, String outcome, List<String> references, List<String> missing) {
        static Evidence known(String status, String outcome, String reference) { return new Evidence(status, outcome, List.of(reference), List.of()); }
        static Evidence unknown(String missing) { return new Evidence("UNKNOWN", "EVIDENCE_NOT_CAPTURED", List.of(), List.of(missing)); }
        Evidence or(Evidence alternative) {
            var references = new ArrayList<>(this.references); references.addAll(alternative.references);
            var missing = new ArrayList<>(this.missing); missing.addAll(alternative.missing);
            var selected = status.equals("READY_FOR_REVIEW") ? this : alternative.status.equals("READY_FOR_REVIEW") ? alternative
                    : status.equals("UNKNOWN") ? this : alternative.status.equals("UNKNOWN") ? alternative : this;
            return new Evidence(selected.status, selected.outcome, List.copyOf(references), List.copyOf(missing));
        }
    }
    /** First supported dependency at each actual execution wait, not a guessed
     * root cause obtained by walking the recipe catalogue. Pure captured facts
     * reuse the consumer contracts; live readiness suppliers are never invoked. */
    private List<Map<String, Object>> executionFrontier() {
        var result = new ArrayList<Map<String, Object>>();
        retained.forEach((id, wait) -> {
            var condition = wait.condition();
            var evidence = wait.phase().equals("QUEUED_FOR_REVIEW") ? Evidence.known("READY_FOR_REVIEW", "SERVICE_ALREADY_QUEUED", id)
                    : wait.reviewReady() ? Evidence.known("READY_FOR_REVIEW", "OWNER_REPLY_READY", id) : dependencyEvidence(condition.dependency());
            if (wait.uncertain() && !evidence.status().equals("READY_FOR_REVIEW")) evidence = Evidence.unknown("exact-request-confirmation:" + id);
            var facts = row("consumer", wait.consumer(), "wait", id, "reason", condition.reason(), "phase", wait.phase(),
                    "status", evidence.status(), "outcome", evidence.outcome(), "evidence", evidence.references(), "missing", evidence.missing(),
                    "sinceTick", condition.sinceTick(), "ageTicks", Math.max(0, snapshot.tick() - condition.sinceTick()), "evidenceTick", snapshot.tick(),
                    "expectedWake", condition.expectedResult().name(), "producers", condition.dependency().producers().stream().map(Object::toString).sorted().toList(),
                    "scope", "FIRST_RETAINED_EXECUTION_DEPENDENCY_NOT_FULL_BUSINESS_ROOT", "readyMeaning", "BOUNDED_REVIEW_NOT_SUCCESS");
            if (condition.dependency() instanceof OwnerReviewDependency review) review.deadline().ifPresent(at -> facts.put("deadlineGameTick", at));
            var consumer = nodes.get(wait.consumer());
            if (consumer != null) for (var producer : condition.dependency().producers()) {
                var body = snapshot.bodies().get(producer);
                if (body == null || body.travel().isEmpty()) continue;
                var execution = body.travel().orElseThrow().grant().execution();
                if (execution.toString().equals(consumer.facts().get("execution"))) facts.put("matchingBodyJourney", "body-journey:" + producer.subject().value());
            }
            result.add(Collections.unmodifiableMap(facts));
        });
        return List.copyOf(result);
    }
    /** Follow only captured execution identities. Catalogue compatibility and a
     * reused request ID cannot attribute an old operation to a new commitment. */
    private List<Map<String, Object>> commitmentFrontier(List<Map<String, Object>> executionFrontier) {
        var frontier = new HashMap<String, Map<String, Object>>();
        executionFrontier.forEach(value -> frontier.put((String) value.get("wait"), value));
        frontier.putAll(queuedServices);
        var links = new HashMap<String, List<Edge>>();
        var responsible = new HashMap<String, List<String>>();
        edges.stream().filter(edge -> edge.relation().equals("EXECUTED_BY")).distinct()
                .forEach(edge -> responsible.computeIfAbsent(edge.from(), ignored -> new ArrayList<>()).add(edge.to()));
        var allowed = Set.of("SAME_OUTPUT_OPERATION", "EXACT_ACCEPTED_INTENT", "CURRENT_INTENT_EXECUTOR", "REQUIRES_DELIVERY", "CAUSED_DELIVERY_EXECUTION", "CURRENT_PORT_DEMAND", "CURRENT_COMMITTED_DELIVERY",
                "CURRENT_REQUEST_COVERAGE", "CURRENT_REMAINDER_PREPARATION", "RETAINED_RECEIVING_APPROACH", "ACTUAL_CONTINUATION", "ACTUAL_QUEUED_REVIEW");
        edges.stream().filter(edge -> allowed.contains(edge.relation())).distinct()
                .sorted(Comparator.comparing(Edge::from).thenComparing(Edge::to).thenComparing(Edge::relation))
                .forEach(edge -> links.computeIfAbsent(edge.from(), ignored -> new ArrayList<>()).add(edge));
        record Path(String node, List<String> nodes) { }
        var result = new ArrayList<Map<String, Object>>();
        for (var root : nodes.values().stream().filter(node -> node.kind().equals("PRODUCTION_COMMITMENT")).toList()) {
            var work = new ArrayDeque<Path>();
            work.add(new Path(root.id(), List.of(root.id())));
            var visited = new HashSet<String>();
            var dependencies = new ArrayList<Map<String, Object>>();
            var gaps = new ArrayList<Map<String, Object>>();
            boolean operationBound = links.getOrDefault(root.id(), List.of()).stream().anyMatch(edge -> edge.relation().equals("SAME_OUTPUT_OPERATION"));
            while (!work.isEmpty()) {
                var path = work.removeFirst();
                if (!visited.add(path.node())) continue;
                var wait = frontier.get(path.node());
                if (wait != null) {
                    var attributed = new LinkedHashMap<>(wait);
                    attributed.put("commitmentPath", path.nodes());
                    dependencies.add(Collections.unmodifiableMap(attributed));
                    continue;
                }
                var next = links.getOrDefault(path.node(), List.of()).stream()
                        // Once current work is bound, replenishment may prepare a
                        // successor. It is not proof of blocking this operation.
                        .filter(edge -> !path.node().equals(root.id()) || !operationBound
                                || edge.relation().equals("SAME_OUTPUT_OPERATION") || edge.relation().equals("EXACT_ACCEPTED_INTENT"))
                        .toList();
                if (next.isEmpty()) {
                    var node = nodes.get(path.node());
                    var owners = responsible.getOrDefault(path.node(), List.of()).stream().sorted().toList();
                    gaps.add(row("reference", path.node(), "status", "UNKNOWN", "reason", "NO_RETAINED_CONTINUATION_JOIN",
                            "observedPhase", node == null ? "UNKNOWN" : node.observation(), "responsibleReferences", owners,
                            "expectedWake", "NOT_CAPTURED", "commitmentPath", path.nodes()));
                    continue;
                }
                for (var edge : next) {
                    if (path.nodes().contains(edge.to())) {
                        gaps.add(row("reference", edge.to(), "status", "UNKNOWN", "reason", "CAPTURED_DEPENDENCY_CYCLE",
                                "expectedWake", "NOT_ESTABLISHED", "commitmentPath", path.nodes()));
                        continue;
                    }
                    var sequence = new ArrayList<>(path.nodes()); sequence.add(edge.to());
                    work.addLast(new Path(edge.to(), List.copyOf(sequence)));
                }
                // Partial/unassigned requests still need admission even if a
                // sibling cargo has a real continuation. Do not hide that gap.
                var node = nodes.get(path.node());
                if (node != null && node.kind().equals("DELIVERY_REQUEST")
                        && !node.observation().equals("COVERED_BY_RETAINED_EXECUTION")
                        && next.stream().noneMatch(edge -> edge.relation().equals("CURRENT_REMAINDER_PREPARATION")))
                    gaps.add(row("reference", path.node(), "status", "UNKNOWN", "reason", "UNCOMMITTED_REQUEST_REMAINDER",
                            "remainingPayload", node.facts().getOrDefault("remainingPayload", "UNKNOWN"),
                            "expectedWake", "NOT_CAPTURED", "commitmentPath", path.nodes()));
            }
            result.add(row("commitment", root.id(), "output", root.facts().get("step"), "producer", root.facts().get("producer"),
                    "operationBound", operationBound, "dependencies", dependencies, "missingJoins", gaps,
                    "capturedBranchesAttributed", !dependencies.isEmpty() && gaps.isEmpty(), "evidenceTick", snapshot.tick(),
                    "scope", "EXACT_COMMITTED_OUTPUT_TO_RETAINED_EXECUTION",
                    "limits", "RECORDED_BRANCHES_ONLY_NOT_COMPLETE_ADMISSION_OR_TECHNICAL_STAGNATION_PROOF"));
        }
        return List.copyOf(result);
    }
    private Evidence versionsEvidence(OwnerVersionDependency versions) {
        var captured = new HashMap<CanonicalOwnerId, Long>();
        snapshot.publications().stream().filter(value -> value.status().equals("PUBLISHED")).forEach(value -> captured.put(value.owner(), value.revision()));
        var missing = versions.producers().stream().filter(owner -> !captured.containsKey(owner)
                || captured.get(owner) < versions.observed().get(owner)).map(Object::toString).sorted().toList();
        boolean changed = versions.changed(owner -> captured.getOrDefault(owner, -1L));
        return new Evidence(changed ? "READY_FOR_REVIEW" : !missing.isEmpty() ? "UNKNOWN" : "WAITING_SUPPORTED",
                changed ? "OBSERVED_PUBLICATION_CHANGED" : !missing.isEmpty() ? "PUBLICATION_NOT_CAPTURED" : "OBSERVED_VERSIONS_UNCHANGED",
                versions.producers().stream().filter(captured::containsKey).map(owner -> "owner:" + owner.kind() + "/" + owner.subject().value()).sorted().toList(), missing);
    }
    private Evidence dependencyEvidence(OwnerDependency dependency) {
        if (dependency instanceof OwnerReplyDependency reply) {
            var observed = nodes.get(reply.resultKey());
            if (observed == null || observed.observation().equals("REPLY_NOT_CAPTURED")) return Evidence.unknown("actor-reply:" + reply.resultKey());
            if (observed.observation().equals("OWNER_REPLY_READY")) return Evidence.known("READY_FOR_REVIEW", "REPLY_READY_NOT_ACCEPTANCE", reply.resultKey());
            if (observed.observation().equals("WAITING_OWNER_REPLY")) return Evidence.known("WAITING_SUPPORTED", "ACTUAL_RETAINED_REPLY", reply.resultKey());
            return Evidence.unknown("actor-reply-technical-outcome:" + observed.observation() + ":" + reply.resultKey());
        }
        if (dependency instanceof OwnerWorkResultDependency result) {
            var observed = workObservation(result);
            var missing = List.of(observed.material(), observed.tool()).stream().filter(part -> part.status() == OwnerWorkResultDependency.Status.PUBLICATION_UNKNOWN)
                    .flatMap(part -> part.result().stream()).map(part -> part.producer().toString()).toList();
            return new Evidence(observed.ready() ? "READY_FOR_REVIEW" : missing.isEmpty() ? "WAITING_SUPPORTED" : "UNKNOWN",
                    observed.ready() ? "EXACT_WORK_CONSEQUENCES_CONFIRMED" : missing.isEmpty() ? "EXACT_WORK_CONSEQUENCES_PENDING" : "WORK_PEER_PUBLICATION_NOT_CAPTURED",
                    List.of(result.resultKey()), missing);
        }
        if (dependency instanceof OwnerProductionPlanDependency result) {
            var state = snapshot.staffing().filter(value -> value.owner().equals(result.plan().owner()));
            if (state.isEmpty()) return Evidence.unknown("plan-owner:" + result.plan().owner());
            var status = ProductionPlanResponses.observe(result.plan(), state.orElseThrow());
            return status == ProductionPlanResponses.Status.IDENTITY_CONFLICT ? Evidence.unknown("exact-plan-identity:" + result.resultKey())
                    : Evidence.known(status == ProductionPlanResponses.Status.CONFIRMED || status == ProductionPlanResponses.Status.SUPERSEDED ? "READY_FOR_REVIEW" : "WAITING_SUPPORTED", status.name(), result.resultKey());
        }
        if (dependency instanceof OwnerVersionDependency versions) return versionsEvidence(versions);
        if (dependency instanceof OwnerReviewDependency review) {
            var versions = versionsEvidence(review.publications());
            return review.deadline().isPresent() && snapshot.tick() >= review.deadline().getAsLong()
                    ? versions.or(Evidence.known("READY_FOR_REVIEW", "REVIEW_CLOCK_DUE", "game-tick:" + review.deadline().getAsLong())) : versions;
        }
        if (dependency instanceof OwnerResultDependency result) return dependencyEvidence(result.result()).or(versionsEvidence(result.reconsideration()));
        if (dependency instanceof OwnerStockRequestDependency result) {
            var request = result.request();
            var consumer = snapshot.deliveries().state().filter(state -> state.owner().equals(result.replyOwner()));
            if (consumer.filter(state -> !result.retainedBy(state.stock())).isPresent())
                return Evidence.known("READY_FOR_REVIEW", "CONSUMER_REQUEST_REPLACED", result.resultKey());
            var stock = snapshot.stock().filter(state -> state.owner().equals(request.target()));
            if (stock.isEmpty()) return Evidence.unknown("stock:" + request.target());
            var observation = ResourceStockResponses.observe(stock.orElseThrow(), request, consumer.flatMap(ignored -> snapshot.deliveries().refusedStock()));
            // A forwarded refusal requires its forwarding publication; absence
            // in the stock receipt alone cannot establish that it is still waiting.
            if (!observation.ready() && consumer.isEmpty()) return Evidence.unknown("reply-owner:" + result.replyOwner());
            return Evidence.known(observation.ready() ? "READY_FOR_REVIEW" : "WAITING_SUPPORTED", observation.name(), result.resultKey());
        }
        if (dependency instanceof OwnerOperationDependency result) {
            var receipt = snapshot.stock().filter(stock -> stock.owner().equals(result.producer()))
                    .map(stock -> stock.stationUses().get(result.operation().producer())).filter(value -> value.operation().equals(result.operation()));
            return receipt.isPresent() ? Evidence.known("READY_FOR_REVIEW", "EXACT_APPLIED_RECEIPT", result.resultKey())
                    : Evidence.unknown("exact-receipt:" + result.resultKey());
        }
        if (dependency instanceof OwnerNativeEffectDependency result) {
            var stock = snapshot.stock().filter(state -> state.owner().equals(result.producer()));
            if (stock.isEmpty()) return Evidence.unknown("stock:" + result.producer());
            try {
                var observation = ResourceStockNativeResponses.observe(result, stock.orElseThrow());
                return Evidence.known(ResourceStockNativeResponses.ready(observation) ? "READY_FOR_REVIEW" : "WAITING_SUPPORTED", observation.name(), result.resultKey());
            } catch (IllegalArgumentException conflict) { return Evidence.unknown("native-identity-conflict:" + result.resultKey()); }
        }
        if (dependency instanceof OwnerCalculationPartDependency part) {
            var node = nodes.get(part.resultKey()); String state = node == null ? "RESULT_NOT_CAPTURED" : node.observation();
            return switch (state) {
                case "FAILED", "CANCELLED", "MISSING_OUTPUT" -> Evidence.known("FAILED", state, part.resultKey());
                case "PART_READY", "ADVICE_READY" -> Evidence.known("READY_FOR_REVIEW", state, part.resultKey());
                case "QUEUED_OR_COMPUTING", "QUEUED", "RUNNING" -> Evidence.known("WAITING_SUPPORTED", state, part.resultKey());
                default -> Evidence.unknown(part.resultKey());
            };
        }
        if (dependency instanceof OwnerCalculationDependency calculation) {
            String key = calculation.resultKey();
            var node = nodes.get(key); String state = node == null ? "RESULT_NOT_CAPTURED" : node.observation();
            return switch (state) {
                case "FAILED", "CANCELLED" -> Evidence.known("FAILED", state, key);
                case "RESULT_READY" -> Evidence.known("READY_FOR_REVIEW", state, key);
                case "QUEUED_OR_COMPUTING", "QUEUED", "RUNNING" -> Evidence.known("WAITING_SUPPORTED", state, key);
                default -> Evidence.unknown(key);
            };
        }
        return Evidence.unknown(dependency instanceof OwnerNavigationDependency inputs ? "exact-navigation-reads:" + inputs.consumer().command().value() : dependency.toString());
    }
    private String calculationResult(OwnerCalculationDependency result, OwnerWait.ExpectedResult expected) {
        String key = result.resultKey();
        if (nodes.containsKey(key)) return key; // Do not erase an actually captured future outcome.
        node(key, "CALCULATION_RESULT", result.command().map(value -> value.value()).orElse("OWNER_PREPARATION"), "CONNECTED",
                "RESULT_NOT_CAPTURED", List.of(), row("process", result.process(), "sequence", result.sequence(),
                        "executor", result.executor().toString(), "command", result.command().map(value -> value.value()).orElse(""),
                        "expectedResult", expected.name(), "authority", "CALCULATION_FUTURE_AND_RETAINED_INPUTS"));
        return key;
    }
    private String publishedOwner(CanonicalOwnerId producer) {
        var publication = snapshot.publications().stream().filter(value -> value.owner().equals(producer)).findFirst();
        return owner(producer, publication.filter(value -> value.status().equals("PUBLISHED")).map(FrontierV3EconomyGraphSnapshot.Publication::revision).orElse(-1L));
    }
    private String intent(OwnerIntentReference value) {
        String key = value.resultKey();
        if (!nodes.containsKey(key)) node(key, "OWNER_INTENT", value.subject().value(), "CONNECTED", "ACCEPTED_IDENTITY", List.of(),
                row("owner", value.owner().toString(), "subject", value.subject().value(), "generation", value.generation(),
                        "authority", "RETAINED_REQUEST_OR_OPERATION", "isResourcePermission", false));
        snapshot.stations().stream().filter(station -> station.owner().equals(value.owner())
                && (station.supply().map(StationSupplyOrder::intent).filter(value::equals).isPresent()
                    || station.machine().operation().flatMap(ProductionOperation::intent).filter(value::equals).isPresent()))
                .findFirst().ifPresent(station -> edge(key, "station:" + station.station().id().value(), "CURRENT_INTENT_EXECUTOR", 0, "exact_retained_intent"));
        return key;
    }
    private void deliveryPort(String request, ShipmentEndpoint endpoint, String relation) {
        if (!(endpoint instanceof ShipmentEndpoint.ProductionPort port)) return;
        String id = "station:" + port.spec().id().value();
        if (!nodes.containsKey(id)) node(id, "STATION", port.spec().id().value(), "UNKNOWN", "UNKNOWN",
                List.of("STATION_PUBLICATION_UNAVAILABLE"), row("declarationSource", "DELIVERY_REQUEST"));
        edge(request, id, relation, 0, port.port().name());
    }
    private void deliveryPurpose(String source, EconomicResourceUse use, String relation) {
        snapshot.stock().flatMap(stock -> stock.allocations().plan()).ifPresent(plan -> plan.steps().stream()
                .filter(step -> step.id().equals(use.step()) && step.producer().equals(use.producer())
                        && (step.input().equals(use.destination()) || step.fuelPort().filter(use.destination()::equals).isPresent()))
                .findFirst().ifPresent(step -> {
                    String commitment = "production-plan:" + plan.sequence() + "/" + step.producer().subject().value() + "/" + step.id().value();
                    edge(source, commitment, relation, 0, "identity");
                    if (relation.equals("CURRENT_PORT_ALLOCATION")) edge(commitment, source, "CURRENT_PORT_DEMAND", 0, "identity_not_confirmation_of_request_basis");
                    if (relation.equals("RETAINED_ECONOMIC_PURPOSE") && Boolean.FALSE.equals(nodes.get(source).facts().get("cleanupOnly"))
                            && Boolean.TRUE.equals(nodes.get(source).facts().get("retainedByCurrentAllocation")))
                        edge(commitment, source, "CURRENT_COMMITTED_DELIVERY", 0, "retained_manifest_not_delivery_receipt");
                }));
    }
    private static Map<String, Object> cargo(LogisticsJob.Cargo cargo) {
        return switch (cargo) {
            case LogisticsJob.Materials material -> {
                var trip = material.trip();
                var pickup = (ActorContainerItemOrder.Portion.Fungible) trip.take().portion();
                var delivery = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
                yield row("kind", "MATERIAL", "item", delivery.itemKind(), "quantity", delivery.quantity(), "lots", cargoLots(delivery.lotQuantities()),
                        "quantityScope", "DECLARED_DELIVERY_MANIFEST_NOT_CURRENT_CUSTODY", "currentPickupQuantity", pickup.quantity(),
                        "currentPickupLots", cargoLots(pickup.lotQuantities()), "gatheredLots", cargoLots(trip.gathered()),
                        "followingPickup", trip.following().isPresent(), "source", trip.take().containerEndpoint().containerId().value(),
                        "receiver", trip.place().containerEndpoint().containerId().value());
            }
            case LogisticsJob.Equipment exact -> row("kind", "EQUIPMENT", "item", exact.item().subject().value(), "source", exact.pickup().containerId().value(),
                    "receiver", exact.receiving().containerId().value(), "reserved", exact.reservation().isPresent(), "pending", exact.pending().map(value -> value.operation().kind().name()).orElse(""));
        };
    }
    private static List<Map<String, Object>> cargoLots(Map<SubjectId, Integer> lots) {
        return lots.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(value -> row("id", value.getKey().value(), "quantity", value.getValue())).toList();
    }
    private void ammunition() {
        var facts = row("reservePerGuard", snapshot.rules().ranged().reservePerGuard(), "loadSize", snapshot.rules().ranged().loadSize());
        boolean published = snapshot.security().isPresent() && snapshot.staffing().isPresent();
        if (published) {
            var demand = OwnedGuardAmmunitionDemand.read(snapshot.rules(), snapshot.staffing().orElseThrow(), snapshot.security().orElseThrow());
            facts.put("rangedGuards", demand.rangedGuards()); facts.put("target", demand.target());
            facts.put("appointments", snapshot.security().orElseThrow().appointments().size());
            facts.put("stockAccounting", "SHARED_STORED_CARRIED_AND_PROMISED_ONCE");
        }
        boolean planner = snapshot.bindings().stream().anyMatch(value -> value.owner().kind() == CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                && value.plannedRecipes().contains(new ProductionRecipe.Id("pale_mirror:cloth_arrows")));
        node("need:ammunition", "CONSUMER", "guard ammunition reserve", planner && published ? "CONNECTED" : published ? "NOT_CONNECTED" : "UNKNOWN",
                published ? "OBSERVED" : "UNKNOWN", published ? List.of() : List.of("GUARD_DEMAND_PUBLICATION_UNKNOWN"), facts);
        edge(item(GuardAmmunition.ARROW), "need:ammunition", "CONSUMED_BY", 1, "items_per_shot");
    }
    private void weapons() {
        boolean published = snapshot.security().isPresent() && snapshot.staffing().isPresent();
        var needs = published ? OwnedGuardEquipmentDemand.read(snapshot.staffing().orElseThrow(), snapshot.security().orElseThrow()) : List.<EquipmentDemand>of();
        boolean planner = snapshot.bindings().stream().anyMatch(value -> value.owner().kind() == CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY);
        var demands = needs.stream().map(need -> row("pool", need.pool(), "concurrentUnits", need.concurrentUnits(),
                "requirements", need.requirements().stream().map(Object::toString).toList(), "acquisition", need.acquisition().name())).toList();
        var facts = row("coverageAccounting", "SHARED_EXACT_ITEMS_AND_PRODUCTION_PROMISES_ONCE", "demands", demands);
        node("need:guard-weapons", "CONSUMER", "funded guard weapons", planner && published ? "CONNECTED" : published ? "NOT_CONNECTED" : "UNKNOWN",
                published ? "OBSERVED" : "UNKNOWN", published ? List.of() : List.of("GUARD_DEMAND_PUBLICATION_UNKNOWN"), facts);
        for (var definition : snapshot.rules().tools().definitions().values())
            if (needs.stream().anyMatch(need -> need.supports(definition)))
                edge(item(definition.itemKind()), "need:guard-weapons", "EQUIPS", 1, "weapon_per_guard");
    }
    private void fields() {
        for (var policy : snapshot.rules().fields().crops()) {
            var kind = policy.kind(); String id = "source:field:" + kind.name();
            var state = snapshot.fields().orElse(null); var reasons = new ArrayList<String>(); var jobs = new ArrayList<Map<String, Object>>();
            long cells = 0, pendingCells = 0, blockedCells = 0, sowingCells = 0;
            var crops = new TreeMap<String, Long>();
            var growthStages = new TreeMap<Integer, Long>();
            if (state != null) {
                var sites = state.fields().declarations().values().stream().filter(value -> value.kind() == kind).map(value -> value.id()).collect(java.util.stream.Collectors.toSet());
                cells = sites.stream().mapToLong(site -> state.fields().cycle(site).layout().cells().size()).sum();
                for (var site : sites) {
                    var cycle = state.fields().cycle(site); sowingCells += cycle.sowing().cells().size();
                    for (var cell : cycle.layout().cells()) {
                        var condition = cycle.cell(cell.id()); crops.merge(condition.crop().name(), 1L, Long::sum);
                        if (condition.crop() == ResourceFieldCycle.Crop.GROWING || condition.crop() == ResourceFieldCycle.Crop.MATURE)
                            growthStages.merge(condition.growthStage(), 1L, Long::sum);
                        if (condition.workAccessBlocked()) blockedCells++;
                        if (state.fields().hasPendingCellMutation(site, cell.id())) pendingCells++;
                    }
                }

                state.jobs().forEach((actor, job) -> { if (sites.contains(job.site())) jobs.add(row("actor", actor.value(), "execution", job.admission().successor().toString(), "phase", job.phase().name(), "changedAt", job.changedAt())); });
                if (cells == 0) reasons.add("NO_ADMITTED_FIELD");
                if (state.pending().isPresent()) reasons.add("LAND_REPLY_PENDING");
            } else reasons.add("FIELD_PUBLICATION_UNKNOWN");
            var requirements = FieldEquipment.requirements(kind);
            tool(id, requirements, "field tool", reasons);
            var facts = row("crop", kind.name(), "cells", cells, "jobs", jobs, "economicAreaCrop", policy.marketArea(),
                    "cropStates", crops, "plantGrowthStages", growthStages, "pendingMutationCells", pendingCells, "workAccessBlockedCells", blockedCells, "sowingCells", sowingCells);
            if (state != null) facts.put("lastBiologicalTick", state.plantTick());
            if (food != null && kind.resourceKind().equals("minecraft:wheat")) facts.put("missingOutput", food.wheatMissing());
            node(id, "EXTRACTION", kind.name(), service(CanonicalOwnerId.Kind.CULTIVATION) ? "CONNECTED" : "NOT_CONNECTED",
                    state == null ? "UNKNOWN" : jobs.isEmpty() ? "IDLE" : "RETAINED_WORK", reasons, facts);
            edge(id, item(kind.resourceKind()), "HARVESTS", 0, "crop_policy");
            if (kind.resourceKind().equals("minecraft:wheat")) edge(id, "need:nutrition", "FOOD_DEMAND_PROVIDER", 0, "policy");
        }
    }
    private void forest() {
        String id = "source:forestry"; var reasons = new ArrayList<String>(); var facts = row("jobs", List.of());
        snapshot.forest().ifPresentOrElse(state -> {
            facts.put("admittedTrees", state.sources().size()); facts.put("remainingLogs", state.sources().values().stream().mapToLong(value -> value.tree().remaining()).sum());
            facts.put("jobs", state.jobs().values().stream().map(job -> row("actor", job.actor().value(), "execution", job.admission().successor().toString(), "phase", job.phase().name(), "changedAt", job.changedAt())).toList());
            if (state.sources().isEmpty()) reasons.add("NO_ADMITTED_TREE");
            if (state.pending().isPresent()) reasons.add("LAND_REPLY_PENDING");
        }, () -> reasons.add("FORESTRY_PUBLICATION_UNKNOWN"));
        tool(id, EquipmentRequirements.allOf(Set.of(snapshot.rules().forestry().tool())), "felling tool", reasons);
        if (complete && food != null) {
            long heat = HouseholdFuelDemand.missingBurnTicks(snapshot.rules(), snapshot.living(), snapshot.household().orElseThrow(),
                    snapshot.stock().orElseThrow(), snapshot.stations(), snapshot.stores(), snapshot.tick());
            facts.put("foodFuelMissingBurnTicks", heat);
        }
        node(id, "EXTRACTION", "forestry", service(CanonicalOwnerId.Kind.FORESTRY) ? "CONNECTED" : "NOT_CONNECTED",
                snapshot.forest().isEmpty() ? "UNKNOWN" : snapshot.forest().orElseThrow().jobs().isEmpty() ? "IDLE" : "RETAINED_WORK", reasons, facts);
        for (var harvest : snapshot.rules().forestry().harvests()) edge(id, item(harvest.outputItem()), "HARVEST_ALTERNATIVE", 1, "item_per_log");
    }
    private void mining() {
        var policy = snapshot.rules().extraction().nativeSources(); if (policy.isEmpty()) return;
        for (var material : policy.orElseThrow().materials()) {
            String id = "source:mining/" + material.id(); var reasons = new ArrayList<String>();
            var facts = row("definition", material.id(), "sourceBlock", material.before(), "forecastIsInventory", false);
            snapshot.mining().ifPresentOrElse(state -> {
                var sources = state.sources().values().stream().filter(source -> source.deposit().site().layout().cells().stream()
                        .anyMatch(cell -> cell.definition().equals(material))).toList();
                facts.put("admittedCuts", sources.size());
                facts.put("sourceAvailability", sources.stream().limit(8).map(source -> {
                    var deposit = source.deposit(); var cells = deposit.site().layout();
                    var accessible = deposit.accessibleSources(Set.of());
                    var available = accessible.stream().filter(cell -> deposit.development().openedCells().contains(cell.id())).toList();
                    return row("site", deposit.site().id().value(), "opened", deposit.development().openedCells().size(),
                            "available", available.size(), "accessible", accessible.size(),
                            "availableMaterial", available.stream().filter(cell -> cell.definition().equals(material)).count(),
                            "firstPresent", cells.cells().stream().filter(cell -> cell.definition().equals(material)
                                    && deposit.cells().get(cell.id()).disposition() == io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionDeposit.Disposition.PRESENT)
                                    .findFirst().map(cell -> row("cell", cell.id(), "position", cell.source(),
                                            "prerequisiteCount", cell.prerequisites().size(), "prerequisites", cell.prerequisites().stream().sorted().limit(8)
                                                    .map(id2 -> row("cell", id2, "disposition", deposit.cells().get(id2).disposition().name(),
                                                            "known", deposit.cells().get(id2).knownBlock().kind(), "after", cells.require(id2).definition().after().kind())).toList()))
                                    .orElse(Map.of()));
                }).toList());
                facts.put("sourceAvailabilityTruncated", sources.size() > 8);
                facts.put("remainingBlocks", sources.stream().mapToLong(source -> source.deposit().site().layout().cells().stream()
                        .filter(cell -> cell.definition().equals(material) && source.deposit().cells().get(cell.id()).disposition()
                            == io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionDeposit.Disposition.PRESENT).count()).sum());
                facts.put("jobs", state.jobs().values().stream().map(job -> row("actor", job.actor().value(), "execution", job.admission().successor().toString(),
                        "phase", job.phase().name(), "source", job.work().map(work -> work.site().value()).orElse(""), "changedAt", job.changedAt())).toList());
                if (sources.isEmpty()) reasons.add("NO_ADMITTED_CUT");
                if (state.pending().isPresent()) reasons.add("LAND_REPLY_PENDING");
            }, () -> reasons.add("MINING_PUBLICATION_UNKNOWN"));
            tool(id, EquipmentRequirements.allOf(Set.of(material.toolRequirement())), "mining tool", reasons);
            node(id, "EXTRACTION", material.id(), service(CanonicalOwnerId.Kind.EXTRACTION) ? "CONNECTED" : "NOT_CONNECTED",
                    snapshot.mining().isEmpty() ? "UNKNOWN" : snapshot.mining().orElseThrow().jobs().isEmpty() ? "IDLE" : "RETAINED_WORK", reasons, facts);
            for (var output : material.coldOutput()) edge(id, item(output.itemKind()), "HARVESTS", output.quantity(), "item_per_block");
        }
    }
    private void tool(String consumer, EquipmentRequirements requirements, String label, List<String> reasons) {
        String group = consumer + "/tool";
        var candidates = snapshot.rules().tools().definitions().values().stream().filter(requirements::supports).sorted(Comparator.comparing(ToolDefinition::itemKind)).toList();
        long serviceableCount = snapshot.equipment().stream().flatMap(state -> state.currentItem().stream())
                .filter(value -> requirements.serviceable(snapshot.rules().tools(), value)).count();
        boolean serviceable = serviceableCount > 0;
        var observed = snapshot.equipment().stream().flatMap(state -> state.currentItem().stream()
                .filter(item -> Optional.ofNullable(snapshot.rules().tools().definitions().get(item.itemKind())).filter(requirements::supports).isPresent())
                .map(item -> {
                    var definition = snapshot.rules().tools().require(item.itemKind());
                    return row("id", item.id().value(), "item", item.itemKind(), "remaining", item.condition().remaining(),
                            "maintenanceReserve", definition.maintenanceReserve(), "usableWear", Math.max(0, item.condition().remaining() - definition.maintenanceReserve()),
                            "nativePending", state.nativePending(), "reservedBy", state.reservation().map(value -> value.operation().producer().toString()).orElse(""),
                            "custody", item.custody().toString());
                })).sorted(Comparator.comparing(value -> value.get("id").toString())).toList();
        node(group, "TOOL_CHOICE", label, "NOT_APPLICABLE", complete ? serviceable ? "OBSERVED" : "WAITING" : "UNKNOWN", List.of(),
                row("serviceableItemObserved", serviceable, "availability", "Home item condition only; custody, loans and reachability are not admission", "renewalDemand", "UNKNOWN", "requirements", requirements,
                        "observedTools", observed.stream().limit(32).toList(), "observedToolCount", observed.size(), "observedToolsTruncated", observed.size() > 32,
                        "serviceableObservedToolCount", serviceableCount,
                        "observedUsableWear", observed.stream().mapToLong(value -> ((Number) value.get("usableWear")).longValue()).sum()));
        if (complete && !serviceable) reasons.add("NO_SERVICEABLE_TOOL_IN_HOME_PUBLICATIONS");
        for (var candidate : candidates) edge(item(candidate.itemKind()), group, "TOOL_ALTERNATIVE", 0, "equipment");
        edge(group, consumer, "REQUIRES_TOOL", 1, "serviceable_tool");
        // Wear creates a dependency on renewal, not an assertion that a replacement order exists.
        for (var candidate : candidates) edge(consumer, item(candidate.itemKind()), "WEAR_REQUIRES_RENEWAL", 0, "definition_only");
    }
    private void annotateProducers() {
        var incoming = new HashMap<String, List<Node>>();
        for (var edge : edges) if (Set.of("PRODUCES", "HARVESTS", "HARVEST_ALTERNATIVE").contains(edge.relation()))
            incoming.computeIfAbsent(edge.to(), ignored -> new ArrayList<>()).add(nodes.get(edge.from()));
        for (var node : List.copyOf(nodes.values())) if (node.kind().equals("ITEM")) {
            var producers = incoming.getOrDefault(node.id(), List.of());
            var facts = new LinkedHashMap<>(node.facts());
            facts.put("describedProducers", producers.stream().map(Node::id).distinct().sorted().toList());
            facts.put("connectedProducers", producers.stream().filter(value -> value.connection().equals("CONNECTED")).map(Node::id).distinct().sorted().toList());
            facts.put("sourceCoverage", producers.isEmpty() ? "NO_PRODUCER_IN_EXPORT_SCOPE" : "DESCRIBED");
            nodes.put(node.id(), new Node(node.id(), node.kind(), node.label(), node.connection(), node.observation(), node.reasons(), Map.copyOf(facts)));
        }
    }
    private boolean registered(CanonicalOwnerId owner) { return snapshot.bindings().stream().anyMatch(value -> value.owner().equals(owner)); }
    private boolean service(CanonicalOwnerId.Kind kind) { return snapshot.bindings().stream().anyMatch(value -> value.owner().kind() == kind); }
    private void node(String id, String kind, String label, String connection, String observation, List<String> reasons, Map<String, Object> facts) {
        nodes.put(id, new Node(id, kind, label, connection, observation, List.copyOf(reasons), Map.copyOf(facts)));
    }
    private void edge(String from, String to, String relation, long quantity, String unit) { edges.add(new Edge(from, to, relation, quantity, unit)); }
    static Map<String, Object> row(Object... entries) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < entries.length; i += 2) result.put((String) entries[i], entries[i + 1]);
        return result;
    }
    private static String escape(String value) { return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", " ").replace("\r", " "); }
    static String mermaid(Graph graph) {
        var text = new StringBuilder("flowchart LR\n"); var ids = new HashMap<String, String>();
        for (var node : graph.nodes()) {
            String id = "n" + ids.size(); ids.put(node.id(), id);
            text.append("  ").append(id).append("[\"").append(escape(node.label() + " | " + node.connection() + " | " + node.observation())).append("\"]\n");
        }
        for (var edge : graph.edges()) text.append("  ").append(ids.get(edge.from())).append(" -->|\"").append(edge.relation()).append(edge.quantity() > 0 ? " " + edge.quantity() : "").append("\"| ").append(ids.get(edge.to())).append('\n');
        return text.toString();
    }
}
