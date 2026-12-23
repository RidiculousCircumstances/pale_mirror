package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.util.*;

/** Read-only rendering of independently published trade and production facts. */
final class FrontierV3TradeDiagnostic {
    private static final int REQUEST_LIMIT = 32;
    private static final int JOB_LIMIT = 8;
    private FrontierV3TradeDiagnostic() { }

    static void sourceHeader(com.google.gson.JsonObject result, FrontierV3SecurityOwners.Bindings bindings, SubjectId home,
            Optional<SettlementProductionPlan> production, FrontierRuleset rules, List<ResidentProfile> workers) {
        result.addProperty("productionPlanSequence", production.map(SettlementProductionPlan::sequence).orElse(0L));
        result.addProperty("productionPlanKnown", production.isPresent());
        result.addProperty("sourceRequestCount", production.map(plan -> plan.sourceRequests().size()).orElse(0));
        result.addProperty("sourceRequestsTruncated", production.map(plan -> plan.sourceRequests().size() > REQUEST_LIMIT).orElse(false));
        result.add("sourceRequests", sourceRequests(bindings, home, production, rules, workers));
    }

    private static com.google.gson.JsonArray sourceRequests(FrontierV3SecurityOwners.Bindings bindings, SubjectId home,
            Optional<SettlementProductionPlan> production, FrontierRuleset rules, List<ResidentProfile> workers) {
        var rows = new com.google.gson.JsonArray();
        var stock = Optional.ofNullable(bindings.resources().get(home)).flatMap(handle -> handle.state());
        var forest = Optional.ofNullable(bindings.forestries().get(home)).flatMap(handle -> handle.state());
        var fields = Optional.ofNullable(bindings.cultivations().get(home)).flatMap(handle -> handle.state());
        var mines = Optional.ofNullable(bindings.extractions().get(home)).flatMap(handle -> handle.state());
        var equipment = bindings.homeEquipment(home).stream().flatMap(handle -> handle.state().stream()).toList();
        production.stream().flatMap(plan -> plan.sourceRequests().stream()).limit(REQUEST_LIMIT).forEach(request ->
                rows.add(FrontierV3ServerDiagnostic.jsonTree(SourceProductionView.describe(request, stock, fields, forest, mines, rules, equipment, workers).facts())));
        return rows;
    }
    static com.google.gson.JsonObject diagnostic(FrontierV3SecurityOwners.Bindings bindings, SubjectId home, long tick, FrontierRuleset rules) {
        var result = new com.google.gson.JsonObject(); var handle = bindings.trades().get(home);
        if (handle == null) { result.addProperty("status", "unknown_settlement"); return result; }
        var state = handle.state().orElse(null); var finance = bindings.finance().state().orElse(null);
        if (state == null || finance == null) { result.addProperty("status", "pending"); return result; }
        result.addProperty("status", "ok"); result.addProperty("ownership", "PEKKO_PERSISTENT"); result.addProperty("revision", state.revision());
        var economic = bindings.economies().get(home);
        var production = economic == null ? Optional.<SettlementProductionPlan>empty() : economic.state().flatMap(SettlementEconomyState::production);
        sourceHeader(result, bindings, home, production, rules, List.of());
        if (economic != null) result.add("productionPreparation", FrontierV3ServerDiagnostic.jsonTree(economic.productionPreparation));
        result.addProperty("productionAssessmentReady", economic != null && production.flatMap(economic::productionAssessment).isPresent());
        result.addProperty("productionForecastReady", economic != null && economic.forecast(tick).isPresent());
        if (economic != null) economic.forecast(tick).ifPresent(forecast -> {
            result.addProperty("productionForecastAsOfTick", forecast.asOfTick());
            result.addProperty("productionForecastValidUntilTick", forecast.validUntilTick());
            result.add("pendingForecastAssessments", new com.google.gson.Gson().toJsonTree(forecast.pendingAssessments()));
            result.add("potentialSourceLots", new com.google.gson.Gson().toJsonTree(forecast.sourceCapacity()));
            forecast.outlook().ifPresent(outlook -> result.add("foodOutlook", new com.google.gson.Gson().toJsonTree(outlook)));
        });
        result.addProperty("productionFoodForecastReady", economic != null && economic.foodCapacity(tick).isPresent());
        if (economic != null) economic.foodCapacity(tick).ifPresent(food -> {
            result.addProperty("independentFoodAsOfTick", food.asOfTick());
            result.addProperty("independentFoodValidUntilTick", food.validUntilTick());
            result.add("independentFoodCapacity", new com.google.gson.Gson().toJsonTree(food.supply().capacity()));
        });
        var selections = new com.google.gson.JsonArray();
        (economic == null ? Optional.<OwnedProductionDemand.Result>empty() : production.flatMap(economic::productionAssessment)).ifPresent(assessment -> {
            var json = new com.google.gson.Gson();
            result.add("productionRequests", json.toJsonTree(assessment.requests().stream().map(request -> Map.of(
                    "recipe", request.recipe().id().value(), "batches", request.batches(), "inputsReady", request.inputsReady(), "maintenance", request.maintenance().isPresent())).toList()));
            result.add("productionWorkplaces", json.toJsonTree(assessment.workplaces().stream().map(workplace -> {
                var row = new LinkedHashMap<String, Object>();
                row.put("station", workplace.station()); row.put("recipe", workplace.recipe()); row.put("batches", workplace.batches());
                row.put("materials", workplace.materials()); row.put("fuels", workplace.fuels());
                workplace.maintenanceTarget().ifPresent(target -> row.put("maintenanceTarget", target.value()));
                row.put("nextOperationBatches", workplace.nextOperationBatches()); row.put("releaseCount", workplace.releases().size());
                workplace.releases().stream().min(Comparator.comparingLong(ProductionWorkplace.Release::releasedAtTick)
                        .thenComparingLong(ProductionWorkplace.Release::startsAtTick)).ifPresent(release -> row.put("firstReleaseWitness", release));
                return row;
            }).toList()));
            var resources = bindings.resources().get(home).state();
            resources.ifPresent(stock -> {
                result.addProperty("resourcePlanSequence", stock.allocations().sequence());
                result.add("resourceUnassigned", json.toJsonTree(stock.allocations().unassigned()));
            });
            var breadCost = assessment.valuation().opportunities().get(FoodCatalog.BREAD);
            if (breadCost != null) result.addProperty("breadLocalUnitCostRaw", breadCost.raw());
            var breadQuote = state.participant().prices().get(FoodCatalog.BREAD);
            if (breadQuote != null) result.addProperty("breadAskRaw", breadQuote.ask().raw());
            result.add("pendingProductionAssessments", new com.google.gson.Gson().toJsonTree(assessment.pendingAssessments()));
            var orders = new com.google.gson.JsonArray();
            for (var sale : assessment.exportOrders()) {
                var planned = new com.google.gson.JsonObject();
                planned.addProperty("buyer", sale.order().lane().buyer().value());
                planned.addProperty("item", sale.order().lane().item());
                planned.addProperty("quantity", sale.quantity());
                planned.addProperty("timingKnown",sale.receiptTick().isPresent());
                sale.receiptTick().ifPresent(receipt->planned.addProperty("receiptTick",receipt));
                orders.add(planned);
            }
            result.add("conditionalSales", orders);
            for (var selected : assessment.sourcingSelections()) {
                var value = new com.google.gson.JsonObject();
                value.addProperty("offer", selected.offer()); value.addProperty("item", selected.item());
                value.addProperty("quantity", selected.quantity()); value.addProperty("cash", selected.cash());
                value.addProperty("departure", selected.departure().name());
                selected.preparationGroup().ifPresent(group -> value.addProperty("organizer", group.value()));
                selections.add(value);
            }
        });
        result.add("selectedSources", selections);
        state.exchange().ifPresent(exchange -> result.add("exchange", new com.google.gson.Gson().toJsonTree(FrontierV3OwnedTrade.exchangeFacts(exchange))));
        result.addProperty("active", state.job().isPresent() || state.group().isPresent()); result.addProperty("opportunity", handle.opportunity); result.addProperty("quoteExpires", state.quoteExpires());
        result.add("knownMarketPeers", FrontierV3ServerDiagnostic.jsonTree(state.participant().known().stream()
                .map(peer -> peer.settlementId().value()).distinct().sorted().toList()));
        result.addProperty("buyInterests", state.intents().stream().filter(value -> value.side() == GoodsTradeOrder.Side.BUY).count());
        result.addProperty("saleInterests", state.intents().stream().filter(value -> value.side() == GoodsTradeOrder.Side.SELL).count());
        var priceQuotes = new TreeMap<String, Object>();
        state.participant().prices().forEach((item, price) -> priceQuotes.put(item, Map.of(
                "askRaw", price.ask().raw(), "bidRaw", price.bid().raw(), "referenceRaw", price.reference().raw(),
                "reviewedAtTick", price.reviewedAt(), "releasableAtReview", price.surplus(), "salePurpose", price.salePlan().kind().name())));
        result.add("priceQuotes", new com.google.gson.Gson().toJsonTree(priceQuotes));
        var account = finance.ledger().require(home); result.addProperty("balanceRaw", account.balance().raw()); result.addProperty("availableRaw", finance.ledger().availableToReserve(home).raw());
        result.addProperty("hasPaidTrade", account.turnover().paid().raw() > 0); result.addProperty("paidRaw", account.turnover().paid().raw());
        result.addProperty("receivedRaw", account.turnover().received().raw());
        var receipt = finance.receipts().get(handle.owner); result.addProperty("moneyHeld", receipt instanceof FinanceChange.Hold);
        if (receipt != null) { result.addProperty("lastMoney", receipt.operation().kind().name()); result.addProperty("lastTrade", receipt.reservation().reasonId().value()); }
        state.group().ifPresent(job -> {
            result.addProperty("trade", job.agreement().id().value()); result.addProperty("phase", job.phase().name()); result.addProperty("fulfillment", "GROUP");
            result.addProperty("dispatcher", job.proposal().controller().subject().value()); result.addProperty("mission", job.proposal().id().value());
            result.addProperty("quantity", job.agreement().quantity()); result.addProperty("acquired", job.acquired());
            result.addProperty("seller", job.agreement().seller().subject().value()); result.addProperty("item", job.agreement().item());
            result.addProperty("priceRaw", job.agreement().price().raw()); result.addProperty("transportCostRaw", job.agreement().transportCost().raw());
            result.add("home", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(job.proposal().home().standingBody())));
            result.add("source", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(job.proposal().source().standingBody())));
            result.add("destination", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(job.proposal().destination().standingBody())));
            job.proposal().asset().ifPresent(asset -> result.addProperty("packActor", asset.actorId().value()));
            var members = new com.google.gson.JsonArray(); job.proposal().group().members().forEach(member -> members.add(member.actorId().value())); result.add("members", members);
            var transport = bindings.transports().get(job.proposal().controller().subject());
            if (transport != null) transport.state().ifPresent(current -> current.job().filter(mission -> mission.id().equals(job.proposal().id())).ifPresent(mission -> {
                result.addProperty("transportPhase", mission.phase().name()); result.addProperty("transportItem", mission.item()); result.addProperty("transportRest", mission.rest().isPresent());
                result.addProperty("resourcePending", current.resource().map(value -> value.operation().kind().name()).orElse(""));
                result.add("routePreparation", new com.google.gson.Gson().toJsonTree(transport.routePreparation));
                result.addProperty("groupPhase", mission.group().phase().name());
                result.addProperty("groupJourney", mission.group().journey().isPresent());
                result.add("supplies", new com.google.gson.Gson().toJsonTree(mission.supplyOrders().stream()
                        .map(order -> Map.of("actor", order.actorId().value(), "item", order.portion().itemKind(),
                                "quantity", order.portion().quantity(), "station", order.station(),
                                "container", order.containerEndpoint().containerId().value())).toList()));
            }));
        });
        state.job().ifPresent(job -> {
            result.addProperty("trade", job.id().value()); result.addProperty("actor", job.actor().value()); result.addProperty("phase", job.phase().name()); result.addProperty("seller", job.agreement().seller().subject().value());
            result.addProperty("item", job.agreement().item()); result.addProperty("quantity", job.agreement().quantity()); result.addProperty("priceRaw", job.agreement().price().raw()); result.addProperty("transportCostRaw",
                    job.agreement().transportCost().raw());
            result.add("target", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(job.target().standingBody())));
            result.addProperty("resourcePending", state.resource().map(value -> value.operation().kind().name()).orElse(""));
            result.addProperty("moneyPending", state.money().map(value -> value.operation().kind().name()).orElse(""));
            for (var stock : List.of(job.cargo().source(), job.cargo().destination())) {
                var entry = bindings.resources().get(stock.subject()).state().map(value -> value.cargo().entry(handle.owner, job.agreement().id())).orElse(null);
                result.addProperty(stock.equals(job.cargo().source()) ? "sourceCargo" : "destinationCargo", entry == null ? "NONE" : entry.phase().name());
            }
        });
        return result;
    }
    /** Already admitted planning facts; inspecting never starts a forecast or changes a plan. */
    static com.google.gson.JsonObject productionModel(FrontierV3SecurityOwners.Bindings bindings, SubjectId home, FrontierRuleset rules, List<ResidentProfile> workers) {
        var result = new com.google.gson.JsonObject();
        var economic = bindings.economies().get(home);
        if (economic == null) { result.addProperty("status", "unknown_settlement"); return result; }
        var production = economic.state().flatMap(SettlementEconomyState::production);
        sourceHeader(result, bindings, home, production, rules, workers);
        var current = production.flatMap(economic::productionAssessment);
        result.add("acceptedExecution", FrontierV3ServerDiagnostic.jsonTree(economic.productionExecution));
        result.add("stockExecution", stockExecution(bindings, home));
        var cultivation = new com.google.gson.JsonObject();
        Optional.ofNullable(bindings.cultivations().get(home)).flatMap(handle -> handle.state()).ifPresent(fields -> {
            cultivation.addProperty("revision", fields.revision());
            cultivation.add("cumulativeOutput", FrontierV3ServerDiagnostic.jsonTree(fields.produced()));
            cultivation.add("cumulativeHarvests", FrontierV3ServerDiagnostic.jsonTree(fields.harvests()));
            cultivation.addProperty("jobs", fields.jobs().size());
        });
        result.add("cultivationExecution", cultivation);
        var equipment = new TreeMap<String, long[]>();
        bindings.homeEquipment(home).stream().flatMap(handle -> handle.state().stream()).forEach(item -> item.currentItem()
                .filter(value -> value.economicOwnerId().equals(home) && value.condition().durable()).ifPresent(value -> {
                    var totals = equipment.computeIfAbsent(value.itemKind(), ignored -> new long[7]);
                    totals[0]++; if (value.condition().usable()) totals[1]++;
                    totals[2] += value.condition().remaining(); if (item.nativePending()) totals[3]++;
                    // Keep the older physical integrity figures for consumers.
                    // Unit wear is a condition metric, not a custody or route grant.
                    rules.tools().find(value.itemKind()).ifPresent(tool -> {
                        int useful = tool.usableWear(value.condition(), 1);
                        if (value.count() == 1 && useful > 0) {
                            totals[4]++;
                            totals[5] += useful;
                            if (!item.nativePending() && item.maintenance().isEmpty()) totals[6]++;
                        }
                    });
                }));
        var wear = new com.google.gson.JsonObject();
        equipment.entrySet().stream().limit(REQUEST_LIMIT).forEach(entry -> wear.add(entry.getKey(), FrontierV3ServerDiagnostic.jsonTree(Map.of(
                "items", entry.getValue()[0], "usableItems", entry.getValue()[1], "remainingWear", entry.getValue()[2], "nativePending", entry.getValue()[3],
                "unitWearServiceableItems", entry.getValue()[4], "wearAboveReserve", entry.getValue()[5],
                "unitWearUnpendingItems", entry.getValue()[6]))));
        result.add("equipmentWear", wear); result.addProperty("equipmentKindsTruncated", equipment.size() > REQUEST_LIMIT);
        result.addProperty("status", current.flatMap(OwnedProductionDemand.Result::definition).isPresent() ? "ok" : "pending");
        // Keep the latest same-capture pair accessible independently of the
        // large discovery/offer lists in the ordinary trade diagnostic.
        var preparation = FrontierV3ServerDiagnostic.jsonTree(economic.productionPreparation).getAsJsonObject();
        var valuations = new com.google.gson.JsonObject();
        var externalChoices = new com.google.gson.JsonObject();
        for (String source : List.of("completedMarketAssessments", "marketAssessments")) {
            var assessments = preparation.getAsJsonObject(source);
            if (assessments == null) continue;
            for (var entry : assessments.entrySet()) {
                var assessment = entry.getValue().getAsJsonObject();
                // A newly started/background preparation has no captured
                // market assessment yet. It must not hide the completed view.
                if (!assessment.has("capturedTick")) continue;
                var priorChoice = externalChoices.getAsJsonObject(entry.getKey());
                if (priorChoice == null || priorChoice.get("capturedTick").getAsLong() <= assessment.get("capturedTick").getAsLong()) {
                    var choices = new com.google.gson.JsonObject();
                    for (String key : List.of("capturedTick", "horizonTicks", "stage", "foreignReadyChoice", "foreignIntentChoice", "foreignIntents",
                            "foreignIntentConditionalOnly", "foreignIntentStatus", "linkedExchangeChoice", "resumedExchangeChoice"))
                        if (assessment.has(key)) choices.add(key, assessment.get(key));
                    externalChoices.add(entry.getKey(), choices);
                }
                var candidate = assessment.getAsJsonObject("candidateCoverage");
                var baseline = assessment.getAsJsonObject("withoutTripCoverage");
                if (candidate == null || baseline == null || !assessment.has("candidateValue") || !assessment.has("withoutTripValue")) continue;
                var prior = valuations.getAsJsonObject(entry.getKey());
                if (prior != null && prior.get("capturedTick").getAsLong() > assessment.get("capturedTick").getAsLong()) continue;
                var pair = new com.google.gson.JsonObject();
                for (String key : List.of("capturedTick", "stage", "operation", "benefit", "retained", "candidateValueRaw", "withoutTripValueRaw",
                        "candidateCoverage", "withoutTripCoverage", "candidateProcesses", "withoutTripProcesses", "candidateValue", "withoutTripValue", "valueDifference", "candidateSelections",
                        "nominalTripLabourRaw", "quotedTripResourceExpenseRaw", "jointChoice", "serviceValuation", "provisionBalance"))
                    if (assessment.has(key)) pair.add(key, assessment.get(key));
                valuations.add(entry.getKey(), pair);
            }
        }
        result.add("tradeValuations", valuations);
        result.add("externalSupplyChoices", externalChoices);
        current.ifPresent(assessment -> {
            var json = new com.google.gson.Gson();
            result.addProperty("equipmentNeedCount", assessment.equipmentNeeds().size());
            result.addProperty("equipmentNeedsTruncated", assessment.equipmentNeeds().size() > REQUEST_LIMIT);
            result.add("decisionEquipmentNeeds", json.toJsonTree(assessment.equipmentNeeds().stream().limit(REQUEST_LIMIT).map(need -> Map.of(
                    "pool", need.pool(), "concurrentUnits", need.concurrentUnits(), "plannedWear", need.plannedWear(),
                    "capacityConsumers", need.capacityConsumers())).toList()));
            result.add("projectedEquipmentDeficits", json.toJsonTree(assessment.toolDeficits().stream().limit(REQUEST_LIMIT).map(deficit -> Map.of(
                    "pool", deficit.demand().pool(), "missingUnits", deficit.missingUnits(), "missingWear", deficit.missingWear())).toList()));
            assessment.definition().ifPresent(definition -> {
                result.addProperty("productionDecisionWindow", definition.window().ticks());
                result.addProperty("productionDecisionStage", definition.stage().name());
                result.addProperty("productionCompletionCount", definition.completions().size());
                result.addProperty("productionCompletionsTruncated", definition.completions().size() > 64);
                result.add("productionCompletions", FrontierV3ServerDiagnostic.jsonTree(definition.completions().stream().limit(64).toList()));
                result.add("productionDecisionProcesses", FrontierV3ServerDiagnostic.jsonTree(assessment.chain()));
                assessment.coverage().ifPresent(coverage -> result.add("productionDecisionCoverage", FrontierV3ServerDiagnostic.jsonTree(coverage)));
                result.addProperty("productionSourceOptionCount", definition.sources().size());
                result.addProperty("productionSourceOptionsTruncated", definition.sources().size() > 64);
                result.add("productionSourceOptions", json.toJsonTree(definition.sources().stream().limit(64).map(option -> {
                    var row = new LinkedHashMap<String, Object>();
                    row.put("id", option.id()); row.put("product", option.product()); row.put("outputPerBatch", option.outputPerBatch());
                    row.put("maximumBatches", option.maximumBatches()); row.put("firstOutputDelayTicks", option.firstOutputDelayTicks());
                    row.put("operationTicks", option.operationTicks()); row.put("releaseCount", option.releases().size());
                    option.releases().stream().findFirst().ifPresent(release -> row.put("firstRelease", release));
                    row.put("labourTicksPerOperation", option.labourTicksPerOperation());
                    row.put("eligibleWorkers", option.labourCapacity().size());
                    row.put("minimumWorkerCapacity", option.labourCapacity().values().stream().mapToLong(Long::longValue).min().orElse(0));
                    row.put("maximumWorkerCapacity", option.labourCapacity().values().stream().mapToLong(Long::longValue).max().orElse(0));
                    option.labourLimits().stream().findFirst().ifPresent(limit -> row.put("firstLabourLimit", limit));
                    row.put("expensePerOperation", definition.sourceExpenses().getOrDefault(option.id(), 0L));
                    option.finite().ifPresent(capacity -> row.put("finite", Map.of("maximumRecipes", capacity.maximumRecipes(),
                            "requirementCount", capacity.requirements().size(), "requirementsTruncated", capacity.requirements().size() > 4,
                            "requirements", capacity.requirements().stream().limit(4).map(requirement -> Map.of(
                                    "availableUnits", requirement.available().values().stream().mapToLong(Long::longValue).sum(),
                                    "resourceCount", requirement.available().size(), "firstLimit", requirement.cumulative().getFirst())).toList())));
                    return row;
                }).toList()));
            });
        });
        return result;
    }
    /** Independent published images, not a synthesized globally consistent state. */
    private static com.google.gson.JsonObject stockExecution(FrontierV3SecurityOwners.Bindings bindings, SubjectId home) {
        var result = new com.google.gson.JsonObject();
        var stock = Optional.ofNullable(bindings.resources().get(home)).flatMap(value -> value.state());
        if (stock.isEmpty()) { result.addProperty("status", "PENDING_STOCK_PUBLICATION"); return result; }
        var read = stock.orElseThrow(); var allocations = read.allocations();
        result.addProperty("stockRevision", read.revision());
        result.addProperty("admittedPlanSequence", allocations.sequence());
        result.addProperty("consistency", "INDEPENDENT_OWNER_PUBLICATIONS");
        var steps = allocations.plan().map(SettlementProductionPlan::steps).orElse(List.of());
        result.addProperty("stepCount", steps.size()); result.addProperty("stepsTruncated", steps.size() > 16);
        var rows = new com.google.gson.JsonArray();
        for (var step : steps.stream().limit(16).toList()) {
            var row = new com.google.gson.JsonObject();
            row.addProperty("id", step.id().value()); row.addProperty("producer", step.producer().subject().value());
            row.addProperty("recipe", step.recipe().value()); row.addProperty("phase", step.phase().name());
            row.addProperty("shortfall", allocations.shortfalls().contains(step.id()));
            row.addProperty("preparationAdmitted", step.preparation().filter(allocations::acceptsPreparation).isPresent());
            row.addProperty("currentHeat", step.currentHeat()); row.addProperty("targetHeat", step.heat());
            row.add("materials", FrontierV3ServerDiagnostic.jsonTree(step.materials()));
            row.addProperty("preferredFuel", step.preferredFuel().orElse(""));
            var granted = allocations.remaining().entrySet().stream().filter(entry -> entry.getKey().step().equals(step.id())
                    && entry.getKey().producer().equals(step.producer())).sorted(Comparator.comparing(entry -> entry.getKey().toString())).toList();
            row.addProperty("grantCount", granted.size()); row.addProperty("grantsTruncated", granted.size() > JOB_LIMIT);
            row.add("grants", FrontierV3ServerDiagnostic.jsonTree(granted.stream().limit(JOB_LIMIT).map(entry -> Map.of(
                    "item", entry.getKey().item(), "destination", entry.getKey().destination(), "remaining", entry.getValue())).toList()));
            var groups = allocations.plan().orElseThrow().allocations().stream().filter(group -> group.step().equals(step.id())).toList();
            row.addProperty("groupCount", groups.size()); row.addProperty("groupsTruncated", groups.size() > 4);
            row.add("groups", FrontierV3ServerDiagnostic.jsonTree(groups.stream().limit(4).toList()));
            rows.add(row);
        }
        result.add("steps", rows);
        var courier = bindings.logistics().get(home);
        if (courier != null) {
            var demands = courier.demands;
            result.addProperty("deliveryNeedCount", demands.size()); result.addProperty("deliveryNeedsTruncated", demands.size() > JOB_LIMIT);
            result.add("deliveryNeeds", FrontierV3ServerDiagnostic.jsonTree(demands.stream().limit(JOB_LIMIT).map(need -> Map.of(
                    "id", need.id().value(), "requester", need.requester().subject().value(), "payload", need.payload(),
                    "route", need.route(), "priority", need.priority().name())).toList()));
            courier.state().ifPresent(state -> {
                result.addProperty("logisticsRevision", state.revision());
                result.addProperty("jobCount", state.jobs().size()); result.addProperty("jobsTruncated", state.jobs().size() > JOB_LIMIT);
                result.add("jobs", FrontierV3ServerDiagnostic.jsonTree(state.jobs().values().stream().sorted(Comparator.comparing(LogisticsJob::id)).limit(JOB_LIMIT)
                        .map(job -> Map.of("id", job.id().value(), "actor", job.actor().value(), "phase", job.phase().name(),
                                "request", job.request().value(), "economicUse", job.economicUse(), "target", job.target())).toList()));
            });
        }
        return result;
    }
}
