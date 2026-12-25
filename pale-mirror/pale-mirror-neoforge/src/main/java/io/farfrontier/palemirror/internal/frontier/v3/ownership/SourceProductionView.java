package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** One read-only interpretation of the admitted source/result contract for
 * model diagnostics and dependency graphs. No source work or discovery runs. */
public final class SourceProductionView {
    private SourceProductionView() { }
    public enum State { OWNER_PUBLICATION_PENDING, PENDING_STOCK_ADOPTION, SELECTED, PRODUCED,
        WAITING_PROJECT_ADMISSION, SOURCE_REVIEW_REQUIRED, SOURCE_SCOPE_UNAVAILABLE }
    public record Observation(State state, OptionalLong remainingItems, Map<String, Object> facts) {
        public Observation { facts = Map.copyOf(facts); }
    }
    public static Observation describe(SourceProductionRequest request, Optional<ResourceStockState> stock,
            Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mines,
            FrontierRuleset rules, List<ExactEquipmentState> equipment) {
        return describe(request, stock, fields, forest, mines, rules, equipment, List.of());
    }
    public static Observation describe(SourceProductionRequest request, Optional<ResourceStockState> stock,
            Optional<CultivationOwnerState> fields, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mines,
            FrontierRuleset rules, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers) {
        var witness = request.witness(); var facts = new TreeMap<String, Object>();
        boolean admitted = stock.flatMap(value -> value.allocations().plan()).stream()
                .flatMap(plan -> plan.sourceRequests().stream()).anyMatch(request::equals);
        facts.put("id", request.id().value()); facts.put("producer", witness.producer().subject().value());
        facts.put("producerKind", witness.producer().kind().name()); facts.put("process", witness.process());
        facts.put("item", witness.item()); facts.put("quantity", request.quantity()); facts.put("capturedAtTick", witness.capturedAtTick());
        facts.put("selectedBatches", request.quantity());
        facts.put("quotedOutputItems", witness instanceof MiningProductionWitness mining
                ? Math.multiplyExact(request.quantity(), mining.outputPerBatch()) : request.quantity());
        facts.put("stockOwnerAdmitted", admitted); facts.put("stockPlanSequence", stock.map(value -> value.allocations().sequence()).orElse(0L));
        facts.put("stockRevision", stock.map(ResourceStockState::revision).orElse(-1L));
        facts.put("consistency", "INDEPENDENT_OWNER_PUBLICATIONS");
        State state = State.OWNER_PUBLICATION_PENDING; OptionalLong remaining = OptionalLong.empty();
        switch (witness) {
            case MiningProductionWitness mining -> {
                facts.put("outputPerBatch", mining.outputPerBatch()); facts.put("selectedTargetCount", mining.prefix(request.quantity()).size());
                facts.put("cutCount", mining.cuts().size());
                var owner = mines.filter(value -> value.owner().equals(witness.producer()));
                if (stock.isPresent() && owner.isPresent()) {
                    var progress = MiningProductionRequests.progress(request, stock.orElseThrow(), owner.orElseThrow());
                    remaining = OptionalLong.of(Math.multiplyExact(progress.remainingBatches(), mining.outputPerBatch()));
                    facts.put("producerRevision", owner.orElseThrow().revision());
                    facts.put("remainingBatches", progress.remainingBatches()); facts.put("availableBatches", progress.availableBatches());
                    facts.put("producedQuotedItems", progress.outputItems());
                    performance(facts, MiningProductionRequests.performance(request, owner.orElseThrow(), rules, equipment, workers), workers);
                    state = !admitted ? State.PENDING_STOCK_ADOPTION : progress.remainingBatches() == 0 ? State.PRODUCED
                            : progress.awaitingAdmission() > 0 ? State.WAITING_PROJECT_ADMISSION
                            : progress.availableBatches() < progress.remainingBatches() ? State.SOURCE_REVIEW_REQUIRED : State.SELECTED;
                }
            }
            case CultivationProductionWitness crop -> {
                facts.put("producedBefore", crop.producedBefore()); facts.put("workerCount", crop.labourCapacity().size());
                facts.put("toolCount", crop.tools().available().size()); facts.put("fieldCount", crop.layouts().size());
                facts.put("continuedSourceRequests", crop.continuations().stream().map(use -> use.id().value()).toList());
                var owner = fields.filter(value -> value.owner().equals(witness.producer()));
                if (stock.isPresent() && owner.isPresent()) {
                    facts.putAll(CultivationSourceView.describe(request, owner.orElseThrow(), stock.orElseThrow(), rules, equipment, workers));
                    remaining = OptionalLong.of(CultivationProductionRequests.remaining(request, owner.orElseThrow(), stock.orElseThrow()));
                    facts.put("producerRevision", owner.orElseThrow().revision());
                    state = State.valueOf((String) facts.get("status"));
                }
            }
            case TimberProductionWitness timber -> {
                facts.put("worker", timber.worker().value()); facts.put("tool", timber.tool().value());
                facts.put("selectedVisitCount", timber.prefix(request.quantity()).size());
                facts.put("continuedSourceRequests", timber.prefix(request.quantity()).stream().flatMap(visit -> visit.continuation().stream())
                        .map(use -> use.id().value()).distinct().toList());
                var owner = forest.filter(value -> value.owner().equals(witness.producer()));
                if (stock.isPresent() && owner.isPresent()) {
                    var progress = TimberProductionRequests.progress(request, stock.orElseThrow(), owner.orElseThrow());
                    remaining = OptionalLong.of(progress.remaining()); facts.put("remaining", progress.remaining());
                    facts.put("producerRevision", owner.orElseThrow().revision()); facts.put("available", progress.available());
                    performance(facts, TimberProductionRequests.performance(request, owner.orElseThrow(), rules, equipment, workers), workers);
                    state = !admitted ? State.PENDING_STOCK_ADOPTION : progress.remaining() == 0 ? State.PRODUCED
                            : progress.available() < progress.remaining() ? State.SOURCE_REVIEW_REQUIRED : State.SELECTED;
                }
            }
        }
        remaining.ifPresent(value -> facts.put("remainingOutputItems", value));
        facts.put("remainingOutputItemsKnown", remaining.isPresent());
        facts.put("remainingOutputItemsOrigin", "PRODUCER_PROGRESS_AGAINST_SELECTED_REQUEST");
        facts.put("remainingOutputItemsUnit", "ITEMS");
        facts.put("status", state.name());
        return new Observation(state, remaining, facts);
    }
    private static void performance(Map<String, Object> facts, List<SourceWorkPerformance> observations, Collection<ResidentProfile> workers) {
        facts.put("performanceFactsCaptured", !workers.isEmpty());
        facts.put("activeWorkRates", observations.stream().limit(32).map(value -> Map.of(
                "actor", value.actor().value(), "tool", value.tool().value(), "actualRatePermille", value.actualRatePermille(),
                "quotedRatePermille", value.quotedRatePermille(), "slower", value.slower())).toList());
        facts.put("activeWorkRatesTruncated", observations.size() > 32);
        boolean slower = observations.stream().anyMatch(SourceWorkPerformance::slower);
        facts.put("portfolioReviewReason", slower ? "PRODUCTIVE_RATE_CHANGED" : "NONE");
        facts.put("forecastReadiness", slower ? "REVIEW_REQUIRED" : workers.isEmpty() ? "PERFORMANCE_NOT_CAPTURED" : "CONDITIONAL_CAPTURE");
    }
}
