package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.supply.EquipmentTimeline;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExchangePlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExportPlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPortfolioValue;
import io.farfrontier.palemirror.frontier.v3.model.economy.HouseholdServiceValuation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPortfolioChoice;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionRequirement;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionLayout;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentWearValuation;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeFelling;

/** Composition of domain work needs, over immutable independent-owner publications.
 * Called by existing preparation slices, never by a native mutation callback. */
final class FrontierV3OwnedManufacturing {
    private record StorageContactScope(SubjectId home, String item) { }
    // Each home has at most two registered declaration lists and 32 forestry harvest kinds.
    private static final ImmutableSnapshotView<StorageContactScope, List<ContainerRecord>> STORAGE_CONTACTS =
            new ImmutableSnapshotView<>(2 * SimulationCapacity.MAX_SETTLEMENTS, 32);
    static List<ContainerRecord> storageCandidates(SubjectId home, List<ContainerRecord> stores, String item) {
        var captured = List.copyOf(stores);
        if (captured != stores || ProductionCaptureParity.reference()) return readStorageCandidates(home, captured, item);
        return STORAGE_CONTACTS.get(captured, new StorageContactScope(home, item), () -> readStorageCandidates(home, captured, item));
    }
    private static List<ContainerRecord> readStorageCandidates(SubjectId home, List<ContainerRecord> stores, String item) {
        return stores.stream().filter(store -> ResourceStorageSelection.permits(store, home, item,
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))).toList();
    }
    static List<BlockPosition> storageContacts(SubjectId home, List<ContainerRecord> stores, ResourceStockState stock, String item) {
        return storageCandidates(home, stores, item).stream()
                .filter(store -> Optional.ofNullable(stock.sources().containers().get(store.id())).filter(ResourceStockSource::available).isPresent())
                .map(store -> store.storage().orElseThrow().endpoint().station().support()).toList();
    }
    /** Derived facts of one immutable owner snapshot, never another allowance.
     * Policies decide whether unknown progress protects work or prevents comparison. */
    record CanonicalProduction(Input input, SettlementProductionPlan plan) {
        record SourceProgress(boolean producerMatches, Optional<Long> remaining) { }
        SourceProgress sourceProgress(SourceProductionRequest request) {
            var producer = request.witness().producer(); var stock = input.stock();
            return switch (request.witness()) {
                case CultivationProductionWitness ignored -> new SourceProgress(
                        input.field().filter(owner -> owner.owner().equals(producer)).isPresent(),
                        input.field().map(owner -> CultivationProductionRequests.remaining(request, owner, stock)));
                case TimberProductionWitness ignored -> new SourceProgress(
                        input.forest().filter(owner -> owner.owner().equals(producer)).isPresent(),
                        input.forest().map(owner -> TimberProductionRequests.progress(request, stock, owner).remaining()));
                case MiningProductionWitness ignored -> new SourceProgress(
                        input.mining().filter(owner -> owner.owner().equals(producer)).isPresent(),
                        input.mining().map(owner -> MiningProductionRequests.progress(request, stock, owner).remainingBatches()));
            };
        }
        Optional<ProductionRemainder> remainder() {
            var remaining = new LinkedHashMap<SourceProductionRequest.Use, Long>();
            for (var request : plan.sourceRequests()) {
                var progress = sourceProgress(request);
                if (!progress.producerMatches() || progress.remaining().isEmpty()) return Optional.empty();
                remaining.put(request.use(), progress.remaining().orElseThrow());
            }
            return ProductionRemainder.capture(plan, input.stock(), remaining);
        }
    }
    static List<ResourceConsumptionCommitment> activeConsumptions(FrontierV3SecurityOwners.Bindings bindings, SubjectId home) {
        var transport = bindings.transports().get(home).state().flatMap(TransportOwnerState::job);
        if (transport.isPresent()) return switch (transport.orElseThrow().phase()) {
            case CANCELLING, RELEASING, COMPLETE, LOST -> List.of();
            default -> transport.orElseThrow().consumption().stream().toList();
        };
        // Preserve the same intent between the buyer's accepted contract and
        // publication by transport. Neither publication grants stock or crew.
        return bindings.trades().values().stream().flatMap(value -> value.state().stream()).flatMap(value -> value.group().stream())
                .filter(value -> value.proposal().controller().subject().equals(home)
                    && (value.phase() == GroupTradeJob.Phase.RESERVING_TRANSPORT || value.phase() == GroupTradeJob.Phase.FUNDING
                        || value.phase() == GroupTradeJob.Phase.CONSENT || value.phase() == GroupTradeJob.Phase.DISPATCHING))
                .flatMap(value -> value.proposal().consumption().stream()).distinct().toList();
    }
    static List<TransportJob> activeOperations(FrontierV3SecurityOwners.Bindings bindings, SubjectId home) {
        var job = bindings.transports().get(home).state().flatMap(TransportOwnerState::job);
        if (job.isPresent()) return job.stream().filter(value -> value.phase() != TransportJob.Phase.COMPLETE
                && value.phase() != TransportJob.Phase.LOST).toList();
        return bindings.trades().values().stream().flatMap(value -> value.state().stream()).flatMap(value -> value.group().stream())
                .filter(value -> value.proposal().controller().subject().equals(home)
                        && (value.phase() == GroupTradeJob.Phase.RESERVING_TRANSPORT || value.phase() == GroupTradeJob.Phase.FUNDING
                            || value.phase() == GroupTradeJob.Phase.CONSENT || value.phase() == GroupTradeJob.Phase.DISPATCHING))
                .map(GroupTradeJob::proposal).toList();
    }
    record PeerSelectionRead(Map<SubjectId, List<SourcingMarket.Selection>> selections, int examined, int refreshed) { }
    static PeerSelectionRead peerSelections(FrontierV3SecurityOwners.Bindings bindings, SubjectId organizer, List<TradeMarketPricing.Offer> offers, long tick) {
        var result = new TreeMap<SubjectId, List<SourcingMarket.Selection>>();
        int examined = 0, refreshed = 0;
        for (var entry : bindings.economies().entrySet()) {
            var buyer = entry.getKey();
            if (buyer.equals(organizer)) continue;
            examined++;
            var assessment = entry.getValue().productionAssessmentForOrganizer(organizer);
            if (assessment.isEmpty()) continue;
            refreshed++;
            long cash = bindings.finance().state().map(value -> value.ledger().availableToReserve(buyer).raw()).orElse(0L);
            // A qualifying organizer still competes for the buyer's full cash ceiling.
            var selected = TradeMarketPricing.refreshForeignIntents(buyer, assessment.orElseThrow().sourcingSelections(), offers, cash, tick).stream()
                    .filter(value -> value.preparationGroup().filter(organizer::equals).isPresent()).toList();
            if (!selected.isEmpty()) result.put(buyer, selected);
        }
        return new PeerSelectionRead(Map.copyOf(result), examined, refreshed);
    }
    /** Immutable market publications captured on the native thread. Offer
     * qualification remains in the existing off-thread preparation. */
    record Market(long cash, long receivables, List<Long> revisions, List<java.util.function.Supplier<List<TradeMarketPricing.Offer>>> prices,
            List<java.util.function.Supplier<List<TradeMarketPricing.ProspectiveExport>>> prospective,
            long tick, int switchingSavings, long labour, List<ResourceConsumptionCommitment> activeConsumptions,
            Map<SubjectId, List<SourcingMarket.Selection>> peerSelections, List<TransportJob> activeOperations, Optional<TradeExchangeIntent> exchange,
            Optional<Publications> publications) {
        record QuoteKey(SubjectId reference, boolean prospective) { }
        enum DomesticCheckpoint { URGENT, COMPATIBLE, LOCAL_RENEWAL, SUPPLY, COMPLETE }
        record DomesticWitness(ProductionPortfolioChoice.Alternative basis, Map<String, Long> values,
                ProductionPortfolioChoice.Evaluation evaluation) { }
        record DomesticPrefix(OwnedProductionDemand.Result demand, DomesticCheckpoint checkpoint,
                Optional<DomesticWitness> quality) {
            boolean improves(DomesticPrefix previous) {
                return quality.isPresent() && previous.quality().isPresent()
                        && quality.orElseThrow().basis().equals(previous.quality().orElseThrow().basis())
                        && quality.orElseThrow().values().equals(previous.quality().orElseThrow().values())
                        && ProductionPortfolioChoice.compare(quality.orElseThrow().evaluation(), previous.quality().orElseThrow().evaluation()) > 0;
            }
        }
        record QuoteCapacity(int quantity, String gate) {
            static QuoteCapacity available(int quantity) { return new QuoteCapacity(quantity, quantity > 0 ? "AVAILABLE" : "UNAVAILABLE"); }
            static QuoteCapacity refused(String gate) { return new QuoteCapacity(0, gate); }
        }
        record Publications(List<TradeMarketPricing.Offer> purchases, List<TradeMarketPricing.ProspectiveExport> exports,
                Optional<Map<QuoteKey, java.util.function.Supplier<QuoteCapacity>>> qualifications,
                java.util.concurrent.ConcurrentMap<OwnedProductionDemand.Purpose, Map<String, Object>> assessments,
                Map<QuoteKey, String> refusals) {
            Publications(List<TradeMarketPricing.Offer> purchases, List<TradeMarketPricing.ProspectiveExport> exports,
                    Optional<Map<QuoteKey, java.util.function.Supplier<QuoteCapacity>>> qualifications) {
                this(purchases, exports, qualifications, new java.util.concurrent.ConcurrentHashMap<>(), Map.of());
            }
            Publications(List<TradeMarketPricing.Offer> purchases, List<TradeMarketPricing.ProspectiveExport> exports) { this(purchases, exports, Optional.empty()); }
            Publications { purchases = List.copyOf(purchases); exports = List.copyOf(exports); qualifications = qualifications.map(Map::copyOf); refusals = Map.copyOf(refusals); }
            Publications qualified(Set<QuoteKey> selected) {
                var accepted = new HashMap<QuoteKey, Integer>();
                var checks = qualifications.orElseThrow();
                var declined = new HashMap<QuoteKey, String>();
                for (var key : selected) if (checks.containsKey(key)) {
                    var capacity = checks.get(key).get();
                    if (capacity.quantity() > 0) accepted.put(key, capacity.quantity());
                    else declined.put(key, capacity.gate());
                }
                return new Publications(purchases.stream().filter(value -> accepted.containsKey(new QuoteKey(value.reference(), false)))
                                .map(value -> value.lot(Math.min(value.quantity(), accepted.get(new QuoteKey(value.reference(), false))))).toList(),
                        exports.stream().filter(value -> accepted.containsKey(new QuoteKey(value.lane().reference(), true)))
                                .map(value -> new TradeMarketPricing.ProspectiveExport(value.lane().lot(Math.min(value.lane().quantity(),
                                        accepted.get(new QuoteKey(value.lane().reference(), true)))), value.deliveredCeiling(), value.buyerCash(),
                                        value.requiredByTick(), value.returnTicks())).toList(), Optional.empty(), new java.util.concurrent.ConcurrentHashMap<>(), declined);
            }
        }
        Market(long cash, long receivables, List<Long> revisions, List<java.util.function.Supplier<List<TradeMarketPricing.Offer>>> prices,
                List<java.util.function.Supplier<List<TradeMarketPricing.ProspectiveExport>>> prospective,
                long tick, int switchingSavings, long labour, List<ResourceConsumptionCommitment> activeConsumptions,
                Map<SubjectId, List<SourcingMarket.Selection>> peerSelections, List<TransportJob> activeOperations, Optional<TradeExchangeIntent> exchange) {
            this(cash, receivables, revisions, prices, prospective, tick, switchingSavings, labour, activeConsumptions, peerSelections, activeOperations, exchange, Optional.empty());
        }
        Market(long cash, long receivables, List<Long> revisions, List<java.util.function.Supplier<List<TradeMarketPricing.Offer>>> prices,
                List<java.util.function.Supplier<List<TradeMarketPricing.ProspectiveExport>>> prospective, long tick, int switchingSavings, long labour,
                List<ResourceConsumptionCommitment> activeConsumptions, Map<SubjectId, List<SourcingMarket.Selection>> peerSelections, List<TransportJob> activeOperations) {
            this(cash, receivables, revisions, prices, prospective, tick, switchingSavings, labour, activeConsumptions, peerSelections, activeOperations, Optional.empty());
        }
        Market(long cash, long receivables, List<Long> revisions, List<java.util.function.Supplier<List<TradeMarketPricing.Offer>>> prices,
                List<java.util.function.Supplier<List<TradeMarketPricing.ProspectiveExport>>> prospective, long tick, int switchingSavings, long labour,
                List<ResourceConsumptionCommitment> activeConsumptions, Map<SubjectId, List<SourcingMarket.Selection>> peerSelections) {
            this(cash, receivables, revisions, prices, prospective, tick, switchingSavings, labour, activeConsumptions, peerSelections, List.of());
        }
        Market { Objects.requireNonNull(exchange); Objects.requireNonNull(publications); activeOperations = List.copyOf(activeOperations); peerSelections = Map.copyOf(peerSelections); revisions = List.copyOf(revisions); prices =
            List.copyOf(prices); prospective = List.copyOf(prospective); activeConsumptions = List.copyOf(activeConsumptions); }
        private Object operationBasis() { return activeOperations.stream().map(job -> List.of(job.id(), job.provisions(), job.asset(), job.consumption())).toList(); }
        Object basis() { return List.of(cash, receivables, revisions, activeConsumptions, peerSelections, exchange, operationBasis()); }
        private Publications qualified() {
            if (publications.filter(value -> value.qualifications().isPresent()).isPresent()) {
                var declared = publications.orElseThrow();
                var keys = new HashSet<QuoteKey>();
                declared.purchases().forEach(value -> keys.add(new QuoteKey(value.reference(), false)));
                declared.exports().forEach(value -> keys.add(new QuoteKey(value.lane().reference(), true)));
                return declared.qualified(keys);
            }
            return new Publications(prices.stream().flatMap(value -> value.get().stream()).toList(),
                    prospective.stream().flatMap(value -> value.get().stream()).toList());
        }
        /** Only the worker may qualify selected keys; published reads retain their old fallback. */
        private Publications publicationsFor(Set<QuoteKey> selected, boolean qualify) {
            return qualify ? publications.filter(value -> value.qualifications().isPresent())
                    .map(value -> value.qualified(selected)).orElseGet(this::qualified)
                    : publications.orElseGet(this::qualified);
        }
        /** Validate only dependencies chosen by this proposal. Qualification runs
         * on the existing worker; the native drain reads immutable publications. */
        String selectedGate(Market current, OwnedProductionDemand.Result decision, boolean qualify) {
            if (!exchange.equals(current.exchange)) return "EXCHANGE_INTENT_CHANGED";
            if (!operationBasis().equals(current.operationBasis())) return "ACTIVE_TRANSPORT_CHANGED";
            var transport = decision.definition().flatMap(OwnedProductionDemand.Definition::transport);
            if (decision.sourcingSelections().isEmpty() && decision.exportOrders().isEmpty() && transport.isEmpty()) return "READY";
            var before = publications.orElseGet(this::qualified);
            var keys = new HashSet<QuoteKey>();
            decision.sourcingSelections().stream().filter(value -> !foreignIntent(value, before))
                    .forEach(value -> keys.add(new QuoteKey(new SubjectId(value.offer()), false)));
            decision.exportOrders().forEach(value -> keys.add(new QuoteKey(value.order().lane().reference(), true)));
            transport.ifPresent(value -> { keys.add(new QuoteKey(value.reference(), false)); keys.add(new QuoteKey(value.reference(), true)); });
            var now = current.publicationsFor(keys, qualify);
            long spending = 0;
            for (var selected : decision.sourcingSelections()) {
                if (foreignIntent(selected, before)) continue;
                var original = before.purchases().stream().filter(value -> value.reference().value().equals(selected.offer()) && value.item().equals(selected.item())).findFirst();
                var latest = now.purchases().stream().filter(value -> value.reference().value().equals(selected.offer()) && value.item().equals(selected.item())).findFirst();
                if (original.isEmpty() || latest.isEmpty() || !sameSelected(original.orElseThrow(), latest.orElseThrow(), selected.quantity(), current.tick, true)) {
                    String gate = original.isEmpty() ? "ORIGINAL_QUOTE_ABSENT" : latest.isEmpty()
                            ? now.refusals().getOrDefault(new QuoteKey(new SubjectId(selected.offer()), false), "CURRENT_QUOTE_ABSENT")
                            : selectedDifference(original.orElseThrow(), latest.orElseThrow(), selected.quantity(), current.tick);
                    return "SELECTED_PURCHASE_CHANGED/" + selected.offer() + "/" + gate;
                }
                spending = Math.addExact(spending, selected.cash());
            }
            if (spending > current.cash) return "SELECTED_BUDGET_CHANGED";
            for (var sale : decision.exportOrders()) {
                if (now.exports().stream().noneMatch(value -> sameSelected(sale.order().lane(), value.lane(), sale.quantity(), current.tick, false)
                        && value.requiredByTick() == sale.order().requiredByTick() && value.returnTicks() == sale.order().returnTicks()
                        && value.supports(sale.quantity(), current.labour))) return "SELECTED_EXPORT_CHANGED/" + sale.order().lane().reference().value();
            }
            if (transport.isPresent()) {
                var selected = transport.orElseThrow();
                boolean selectedPeer = peerSelections.getOrDefault(selected.buyer(), List.of()).stream()
                        .anyMatch(value -> value.offer().equals(selected.reference().value()));
                if (!selected.buyer().equals(selected.organizer()) && selectedPeer
                        && current.peerSelections.getOrDefault(selected.buyer(), List.of()).stream().noneMatch(value ->
                            value.quantity() >= selected.quantity() && now.purchases().stream().anyMatch(lane ->
                                lane.reference().equals(selected.reference()) && TradeMarketPricing.matchesSelection(lane, value))))
                    return "SELECTED_BUYER_INTENT_CHANGED/" + selected.reference().value();
                if (java.util.stream.Stream.concat(now.purchases().stream(), now.exports().stream().map(TradeMarketPricing.ProspectiveExport::lane))
                        .noneMatch(value -> sameSelected(selected, value, selected.quantity(), current.tick, selected.organizer().equals(selected.buyer()))))
                    return "SELECTED_TRANSPORT_CHANGED/" + selected.reference().value();
            }
            return "READY";
        }
        private static boolean foreignIntent(SourcingMarket.Selection selected, Publications offers) {
            return selected.departure() == ProcurementSelection.Departure.DEFERRED && offers.purchases().stream()
                    .anyMatch(offer -> offer.reference().value().equals(selected.offer()) && offer.item().equals(selected.item())
                            && !offer.organizer().equals(offer.buyer()) && selected.preparationGroup().filter(offer.organizer()::equals).isPresent());
        }
        OwnedProductionDemand.Result refreshForeignIntents(SubjectId home, Market current, OwnedProductionDemand.Result decision, boolean qualify) {
            var keys = decision.sourcingSelections().stream().filter(value -> value.departure() == ProcurementSelection.Departure.DEFERRED
                    && value.preparationGroup().filter(home::equals).isEmpty()).map(value -> new QuoteKey(new SubjectId(value.offer()), false))
                    .collect(java.util.stream.Collectors.toSet());
            if (keys.isEmpty()) return decision;
            var latest = current.publicationsFor(keys, qualify);
            var refreshed = TradeMarketPricing.refreshForeignIntents(home, decision.sourcingSelections(), latest.purchases(), current.cash, current.tick);
            return refreshed.equals(decision.sourcingSelections()) ? decision : decision.withSources(refreshed).withPendingAssessment("FOREIGN_INTENT_REQUOTED");
        }
        private static String selectedDifference(TradeMarketPricing.Offer before, TradeMarketPricing.Offer now, long quantity, long tick) {
            if (quantity > now.quantity()) return "SELECTED_QUANTITY_SHORTFALL";
            if (before.expires() <= tick || now.expires() <= tick) return "QUOTE_EXPIRED";
            if (!now.purchasePriceCoveredBy(before)) return "GOODS_PRICE_CHANGED";
            if (!before.delivery().equals(now.delivery()) || before.deliveryTicks() != now.deliveryTicks()) return "JOURNEY_COST_OR_DURATION_CHANGED";
            if (before.departure() != now.departure()) return "DEPARTURE_READINESS_CHANGED";
            if (!before.requirements().equals(now.requirements())) return "CREW_OR_PROVISION_REQUIREMENTS_CHANGED";
            if (before.goods().equals(now.goods()) && before.organizerApproved() != now.organizerApproved()) return "ORGANIZER_APPROVAL_CHANGED";
            return "QUOTE_TERMS_CHANGED";
        }
        private static boolean sameSelected(TradeMarketPricing.Offer before, TradeMarketPricing.Offer now, long quantity, long tick, boolean purchase) {
            // A cheaper local collection preserves its already funded plan. A
            // sale or a foreign organizer's margin cannot inherit this rule.
            boolean discount = purchase && !now.goods().equals(before.goods()) && now.purchasePriceCoveredBy(before);
            return quantity <= before.quantity() && quantity <= now.quantity() && before.expires() > tick && now.atTick() <= tick && now.expires() > tick
                    && before.reference().equals(now.reference()) && before.buyer().equals(now.buyer()) && before.seller().equals(now.seller())
                    && before.organizer().equals(now.organizer()) && before.item().equals(now.item()) && (before.goods().equals(now.goods()) || discount)
                    && before.delivery().equals(now.delivery()) && before.collection() == now.collection() && before.deliveryTicks() == now.deliveryTicks()
                    && before.departure() == now.departure() && before.requirements().equals(now.requirements())
                    && (before.organizerApproved() == now.organizerApproved() || discount)
                    && before.preparation().map(value -> List.of(value.consumption(), Math.addExact(before.atTick(), value.deadline())))
                        .equals(now.preparation().map(value -> List.of(value.consumption(), Math.addExact(now.atTick(), value.deadline()))));
        }
        /** Time is not an invalidation revision. Only the selected, still
         * hypothetical intents impose a quote deadline on this proposal. */
        long validUntil(OwnedProductionDemand.Result decision) {
            long until = Long.MAX_VALUE;
            var offers = prices.stream().flatMap(value -> value.get().stream()).toList();
            for (var selected : decision.sourcingSelections()) {
                var offer = offers.stream().filter(value -> value.reference().value().equals(selected.offer())
                        && value.item().equals(selected.item())).findFirst();
                if (selected.departure() == ProcurementSelection.Departure.DEFERRED && offer.filter(value -> !value.organizer().equals(value.buyer())).isPresent()) continue;
                if (offer.isEmpty()) return tick;
                until = Math.min(until, offer.orElseThrow().expires());
            }
            for (var use : decision.consumptions()) if (!activeConsumptions.contains(use)) {
                var offer = offers.stream().filter(value -> value.requirements().consumption().filter(use::equals).isPresent())
                        .findFirst();
                if (offer.isEmpty()) return tick;
                until = Math.min(until, offer.orElseThrow().expires());
            }
            if (decision.definition().flatMap(OwnedProductionDemand.Definition::transport).isPresent())
                until = Math.min(until, decision.definition().orElseThrow().transport().orElseThrow().expires());
            for (var sale : decision.exportOrders()) until = Math.min(until, sale.order().lane().expires());
            if (decision.definition().flatMap(OwnedProductionDemand.Definition::exchange).isPresent())
                until = Math.min(until, decision.definition().orElseThrow().exchange().orElseThrow().sale().receiptTick().orElseThrow());
            return until;
        }
        OwnedProductionDemand.Execution projectExecution(Input input, OwnedProductionDemand.Result decision) {
            return projectExecution(input, decision, ProductionExecutionProgramme.limits(decision));
        }
        /** An accepted group also protects the handoff before TransportJob is
         * published. Only advisory preparation can be withdrawn here. */
        boolean canWithdrawTradePreparation(OwnedProductionDemand.Result decision) {
            return activeOperations.isEmpty() && activeConsumptions.isEmpty()
                    && decision.definition().flatMap(OwnedProductionDemand.Definition::transport).isPresent()
                    && decision.definition().flatMap(OwnedProductionDemand.Definition::exchange).isEmpty();
        }
        OwnedProductionDemand.Execution projectExecution(Input input, OwnedProductionDemand.Result decision, Map<String, Long> remainingBatches) {
            long provisions = decision.consumptions().stream().mapToLong(value -> uncovered(input.stock(), value)).sum();
            var dated = input.withWindow(new SupplyPlanningWindow(input.resultHorizon(decision)));
            var operations = activeRequirements(dated);
            var selected = activeOperations.isEmpty() ? decision.definition().flatMap(OwnedProductionDemand.Definition::transport) : Optional.<TradeMarketPricing.Offer>empty();
            if (selected.isPresent()) operations = List.of(selected.orElseThrow().requirements());
            long deadline = selected.map(lane -> lane.preparationTicks(input.tick())).orElse(dated.window().ticks());
            var commitments = dated.commitments(decision.consumptions(), operations, deadline, !activeOperations.isEmpty());
            var minimumUrgent = decision.definition().map(value -> value.commitments().minimumUrgent()).orElse(List.of());
            commitments = commitments.protectUrgent(minimumUrgent);
            if (selected.isPresent() && selected.orElseThrow().seller().equals(input.home())) {
                var original = decision.definition().orElseThrow().commitments();
                long originalFood = original.addedTargets().getOrDefault(selected.orElseThrow().item(), 0L);
                long cargo = Math.max(0, original.inputs().getOrDefault(selected.orElseThrow().item(), 0L) - originalFood);
                if (cargo > 0) {
                    commitments = commitments.cargo(selected.orElseThrow().item(), cargo,
                            original.deadlines().getOrDefault(selected.orElseThrow().item(), deadline));
                }
            }
            if (canWithdrawTradePreparation(decision) && !dated.retainedTimber().commitments().compatibleWith(commitments))
                return projectExecution(input, decision.withoutTradeAdvice(), remainingBatches);
            return dated.projectExecution(decision, provisions, commitments, remainingBatches).consumptions(decision.consumptions());
        }
        OwnedProductionDemand.Result calculate(Input input) { return calculate(input, OwnedProductionDemand.Purpose.PORTFOLIO); }
        OwnedProductionDemand.Result calculate(Input captured, OwnedProductionDemand.Purpose purpose) {
            return calculatePortfolio(captured, purpose).withoutPortfolio();
        }
        /** Capacity discovery has its own result type. It does not select
         * speculative purchases, voyages or commercial exchanges. */
        record ForecastAssessment(ProductionForecast forecast, Map<String, Object> evidence) { }
        ProductionForecast forecast(Input input) { return forecastAssessment(input).forecast(); }
        ForecastAssessment forecastAssessment(Input input) {
            var resources = input.commitments(activeConsumptions, activeRequirements(input), input.window().ticks(), true);
            long load = activeConsumptions.stream().mapToLong(use -> uncovered(input.stock(), use)).sum();
            var result = input.calculateFixed(SourcingMarket.none(), List.of(), load, OptionalLong.of(receivables), OwnedProductionDemand.Purpose.PORTFOLIO, resources);
            var forecast = ProductionForecast.read(input.tick(), input.resultHorizon(result), result);
            Map<String,Object> evidence = Map.of();
            if (Boolean.getBoolean("pale_mirror.frontier_v3.economy_analytics")) {
                try { evidence = FrontierV3ForecastEvidence.read(input, result, forecast); }
                catch (RuntimeException failure) {
                    io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_OBSERVATORY forecast evidence unavailable", failure);
                }
            }
            return new ForecastAssessment(forecast, evidence);
        }
        record CurrentSupplyTerms(SubjectId reference, SubjectId buyer, SubjectId seller, SubjectId organizer,
                String item, int quantity, FixedScalar goods, io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost delivery,
                long deliveryTicks, ProcurementSelection.Departure departure, boolean organizerApproved,
                TradeMarketPricing.Requirements requirements, Optional<CurrentPreparation> preparation) { }
        record CurrentPreparation(ResourceConsumptionCommitment consumption, long requiredBy) { }
        record CurrentSupply(List<CurrentSupplyTerms> terms, Map<SubjectId, List<SourcingMarket.Selection>> peerRequests,
                long cash, List<ResourceConsumptionCommitment> commitments, Object activeOperations) {
            boolean readyIncomingFor(SubjectId home) {
                return terms.stream().anyMatch(term -> term.buyer().equals(home) && !term.organizer().equals(home)
                        && term.organizerApproved() && term.departure() == ProcurementSelection.Departure.READY);
            }
            /** A new executable supplier delivery can overtake preparation.
             * A provisional offer is still discoverable, but does not cancel
             * an unfinished local decision or its accepted refinements. */
            boolean newlyReadyIncomingFor(SubjectId home, Optional<CurrentSupply> before) {
                return readyIncomingFor(home) && before.map(prior -> !prior.readyIncomingFor(home)).orElse(true);
            }
        }
        /** Native-thread invalidation image, excluding review clocks and optional
         * future production. Qualification still runs on the worker. */
        Optional<CurrentSupply> currentSupply(SubjectId home) {
            var relevant = publications.stream().flatMap(value -> value.purchases().stream())
                    .filter(lane -> lane.expires() > tick && (lane.buyer().equals(home)
                        || lane.organizer().equals(home) && peerSelections.getOrDefault(lane.buyer(), List.of()).stream()
                            .anyMatch(selection -> selection.offer().equals(lane.reference().value()))))
                    .sorted(Comparator.comparing(TradeMarketPricing.Offer::reference))
                    .map(lane -> new CurrentSupplyTerms(lane.reference(), lane.buyer(), lane.seller(), lane.organizer(),
                            lane.item(), lane.quantity(), lane.goods(), lane.delivery(), lane.deliveryTicks(), lane.departure(), lane.organizerApproved(),
                            lane.requirements(), lane.preparation().map(value -> new CurrentPreparation(value.consumption(), Math.addExact(lane.atTick(), value.deadline()))))).toList();
            var references = relevant.stream().map(term -> term.reference().value()).collect(java.util.stream.Collectors.toSet());
            var requests = new TreeMap<SubjectId, List<SourcingMarket.Selection>>();
            peerSelections.forEach((buyer, selections) -> {
                var matching = selections.stream().filter(selection -> references.contains(selection.offer())).toList();
                if (!matching.isEmpty()) requests.put(buyer, matching);
            });
            return relevant.isEmpty() ? Optional.empty() : Optional.of(new CurrentSupply(relevant, Map.copyOf(requests), cash, activeConsumptions, operationBasis()));
        }
        /** An anytime current-window decision before optional future-export
         * search. Same finite allocator, commitments and admission as the tail. */
        OwnedProductionDemand.Result calculateCurrentSupply(Input input) {
            var captured = publications.orElseGet(() -> new Publications(prices.stream().flatMap(value -> value.get().stream()).toList(), List.of()));
            var keys = captured.purchases().stream().map(lane -> new QuoteKey(lane.reference(), false))
                    .collect(java.util.stream.Collectors.toSet());
            var stock = captured.qualifications().isPresent() ? captured.qualified(keys) : captured;
            return restricted(stock.purchases(), List.of()).calculateSingle(input, OwnedProductionDemand.Purpose.DOMESTIC, true, true);
        }
        /** Renew local work without enumerating optional journeys. Existing
         * contracts and actual incoming supplies remain physical commitments. */
        OwnedProductionDemand.Result calculateLocalRenewal(Input input) {
            var resources = input.commitments(activeConsumptions, activeRequirements(input), input.window().ticks(), true);
            long load = activeConsumptions.stream().mapToLong(use -> uncovered(input.stock(), use)).sum();
            return domesticBaseline(input, List.of(), load, OwnedProductionDemand.Purpose.DOMESTIC, resources, DomesticCheckpoint.LOCAL_RENEWAL)
                    .decision().consumptions(activeConsumptions).withoutPortfolio();
        }
        private OwnedProductionDemand.Result calculatePortfolio(Input captured, OwnedProductionDemand.Purpose purpose) {
            var single = calculateSingle(captured, purpose, true);
            if (purpose == OwnedProductionDemand.Purpose.DOMESTIC || !activeOperations.isEmpty() || !activeConsumptions.isEmpty()) return single;
            var retained = exchange.filter(value -> !value.complete() && value.sale().isPresent());
            if (retained.isPresent()) {
                var goal = retained.orElseThrow();
                if (!goal.settled()) return single;
                int remaining = goal.purchaseQuantity() - goal.received();
                var offers = prices.stream().flatMap(value -> value.get().stream())
                        .filter(value -> value.buyer().equals(captured.home()) && value.item().equals(goal.purchaseItem()))
                        .map(value -> value.lot(Math.min(value.quantity(), remaining))).toList();
                if (offers.isEmpty()) return single;
                // Resume the same commercial objective using today's quotes,
                // cash and normal physical admissions. Changed circumstances
                // may still make another domestic plan strictly better.
                var resuming = new Market(cash, receivables, revisions, List.of(() -> offers), List.of(), tick, switchingSavings, labour,
                        activeConsumptions, peerSelections, activeOperations);
                var next = resuming.calculateSingle(captured, purpose, true);
                if (next.sourcingSelections().stream().noneMatch(value -> value.item().equals(goal.purchaseItem()))) return single;
                var common = captured.withWindow(new SupplyPlanningWindow(Math.max(next.coverage().orElseThrow().horizon(), single.coverage().orElseThrow().horizon())));
                next = resuming.calculateSingle(common, purpose, false);
                var alternative = calculateSingle(common, purpose, false);
                var values = HouseholdServiceValuation.read(common.rules(), alternative.definition().orElseThrow().processes(), alternative.coverage().orElseThrow());
                var trial = compare(common, alternative, next, values, cashValue(common, alternative), cashValue(common, next));
                observeChoice(purpose, common, "resumedExchangeChoice", trial.choice());
                return trial.selected() ? trial.proposed() : trial.domestic();
            }
            var quotes = TradeMarketPricing.preferredProspective(prospective.stream().flatMap(value -> value.get().stream()).toList(), labour, tick)
                    .stream().filter(value -> value.lane().seller().equals(captured.home())).toList();
            var offered = prices.stream().flatMap(value -> value.get().stream()).filter(value -> value.buyer().equals(captured.home())).toList();
            if (quotes.isEmpty() || offered.isEmpty()) return single;
            var inquiries = single.quotingSupply();
            if (offered.stream().noneMatch(offer -> offer.affordableQuantity(offer.quantity(), cash)
                    < Math.min(offer.quantity(), inquiries.require(offer.item()).purchase()))) return single;
            long travel = quotes.stream().mapToLong(quote -> Math.max(quote.lane().deliveryTicks() + quote.returnTicks(),
                    quote.lane().requirements().crewBusyTicks().values().stream().mapToLong(Long::longValue).max().orElse(0))).max().orElse(0);
            long onward = offered.stream().mapToLong(offer -> Math.max(offer.deliveryTicks(),
                    offer.requirements().crewBusyTicks().values().stream().mapToLong(Long::longValue).max().orElse(0))).max().orElse(0);
            // Every alternative, including staying home, uses the same window.
            long horizon = Math.addExact(Math.multiplyExact(captured.window().ticks(), 2), Math.addExact(travel, onward));
            var input = captured.withWindow(new SupplyPlanningWindow(horizon));
            var best = calculateSingle(input, purpose, false);
            try {
                var sales = input.exchangeSales(quotes, labour);
                for (var cycle : EconomicExchangePlanning.cycles(input.home(), best.quotingSupply(), sales, offered, cash, tick)) {
                    var sale = cycle.sale(); var lane = sale.order().lane();
                    long loading = sale.receiptTick().orElseThrow() - lane.deliveryTicks() - tick;
                    if (loading < 0 || cycle.arrivalTick() - tick >= horizon) continue;
                    var firstUses = lane.organizer().equals(input.home()) ? lane.requirements().consumption().stream().toList() : List.<ResourceConsumptionCommitment>of();
                    var first = input.commitments(firstUses, lane.organizer().equals(input.home()) ? List.of(lane.requirements()) : List.of(), loading)
                            .cargo(lane.item(), sale.quantity(), loading);
                    var full = first;
                    if (cycle.purchase().organizer().equals(input.home())) full = full.plus(input.following(cycle.purchase(), cycle.purchaseDeparture() - tick));
                    if (!input.retainedTimber().commitments().compatibleWith(full)) continue;
                    // Protect food attainable before either receipt in the
                    // SAME dated programme, not in independent prefix witnesses
                    // that might spend the same inputs differently.
                    var dates = new TreeSet<Long>();
                    best.supply().economy().ifPresent(plan -> plan.checkpoints().stream().mapToLong(value -> value.afterTicks())
                            .filter(date -> date < cycle.arrivalTick() - tick).forEach(dates::add));
                    if (loading > 0) dates.add(loading);
                    if (cycle.purchaseDeparture() > tick) dates.add(cycle.purchaseDeparture() - tick);
                    dates.add(cycle.arrivalTick() - tick - 1);
                    var floors = new ArrayList<>(urgentFloors(input, best));
                    for (long date : dates) {
                        if (date < 1) continue;
                        var prefix = input.withWindow(new SupplyPlanningWindow(date));
                        var domestic = calculateSingle(prefix, OwnedProductionDemand.Purpose.DOMESTIC, false);
                        long food = domestic.coverage().orElseThrow().quantities().getOrDefault(FoodCatalog.BREAD, 0L);
                        if (food > 0) floors.add(new EconomicCoverageFloor(FoodCatalog.BREAD, food, Math.addExact(input.tick(), date),
                                input.stock().allocations().householdConsumed().getOrDefault(FoodCatalog.BREAD, 0L)));
                    }
                    full = full.protectUrgent(floors);
                    var conditional = new OwnedProductionDemand.TimedSupply(Set.of(), Map.of(), Map.of(cycle.purchase().item(),
                            List.of(new SupplyPlanner.Arrival(cycle.quantity(), cycle.arrivalTick() - tick))));
                    var future = input.calculateFixed(SourcingMarket.none(), List.of(), full.addedTargets().values().stream().mapToLong(Long::longValue).sum(),
                            OptionalLong.of(receivables), OwnedProductionDemand.Purpose.DOMESTIC, full, conditional);
                    var values = HouseholdServiceValuation.read(input.rules(), best.definition().orElseThrow().processes(), best.coverage().orElseThrow());
                    // Prospective purchase provenance excludes raw input value
                    // from production expense; its invoice is charged once here.
                    long cycleCash = Math.subtractExact(cycle.expectedProceeds(), cycle.invoice());
                    var choice = evaluate(input, best, future, values, cashValue(input, best), cycleCash);
                    observeChoice(purpose, input, "linkedExchangeChoice", choice);
                    if (!choice.commonWitness() || choice.selected() != 1
                            || ProductionPortfolioChoice.compare(choice.alternatives().get(1), choice.alternatives().get(0)) <= 0) continue;
                    first = first.protectUrgent(floors);
                    // Publish only the first executable obligation. Conditional
                    // imported cargo never enters today's stock or allocations.
                    var current = input.calculateFixed(SourcingMarket.none(), List.of(), first.addedTargets().values().stream().mapToLong(Long::longValue).sum(),
                            OptionalLong.of(receivables), purpose, first).consumptions(firstUses).withExchange(cycle);
                    if (lane.organizer().equals(input.home())) current = current.withTransport(lane.lot(sale.quantity()));
                    return current;
                }
                return best;
            } catch (ProductionPlanningIncomplete incomplete) { return best.withPendingAssessment("LINKED_EXCHANGE"); }
        }
        private OwnedProductionDemand.Result calculateSingle(Input captured, OwnedProductionDemand.Purpose purpose, boolean extendWindow) {
            return calculateSingle(captured, purpose, extendWindow, false);
        }
        private OwnedProductionDemand.Result calculateSingle(Input captured, OwnedProductionDemand.Purpose purpose, boolean extendWindow, boolean currentSupply) {
            var publication = qualified();
            var all = publication.purchases();
            if (extendWindow && activeOperations.isEmpty() && activeConsumptions.isEmpty()) {
                var own = new LinkedHashMap<SubjectId, TradeMarketPricing.Offer>();
                TradeMarketPricing.portfolioLanes(captured.home(), all.stream().filter(lane -> lane.buyer().equals(captured.home())).toList(), tick, cash)
                        .stream().filter(lane -> lane.organizer().equals(captured.home())).forEach(lane -> own.put(lane.reference(), lane));
                TradeMarketPricing.requestedOperations(captured.home(), all, peerSelections, List.of(), labour, tick)
                        .forEach(lane -> own.putIfAbsent(lane.reference(), lane));
                publication.exports().stream().filter(quote -> quote.productionWindow(tick) > 0 && quote.affordable(labour) > 0)
                        .map(TradeMarketPricing.ProspectiveExport::lane).filter(lane -> lane.organizer().equals(captured.home())).forEach(lane -> own.putIfAbsent(lane.reference(), lane));
                if (!own.isEmpty()) return currentSupply ? calculateAlternatives(captured, purpose, publication, own.values(), false, true)
                        : calculateAlternatives(captured, purpose, publication, own.values());
            }
            var offered = all.stream().filter(offer -> offer.buyer().equals(captured.home())).toList();
            var allExports = publication.exports();
            var exportAlternatives = allExports.stream()
                    .filter(quote -> quote.lane().seller().equals(captured.home()) && quote.productionWindow(tick) > 0 && quote.affordable(labour) > 0)
                    .sorted(Comparator.comparing(quote -> quote.lane().reference())).toList();
            var quotes = TradeMarketPricing.preferredProspective(allExports, labour, tick)
                    .stream().filter(value -> value.lane().seller().equals(captured.home())).toList();
            // Fix the horizon before either trial. A distant offer cannot win
            // merely by giving its domestic production more simulated time.
            // Preparation precedes transit: leave the same base replenishment
            // window after the trial's conservatively dated arrival as well.
            long horizon = captured.window().ticks();
            if (extendWindow && !currentSupply) for (var offer : offered) horizon = Math.max(horizon,
                    Math.addExact(captured.window().ticks(), Math.addExact(offer.preparationTicks(captured.tick()), offer.deliveryTicks())));
            if (extendWindow && !currentSupply) for (var lane : java.util.stream.Stream.concat(all.stream(), allExports.stream().map(TradeMarketPricing.ProspectiveExport::lane))
                    .filter(lane -> lane.organizer().equals(captured.home())).toList()) {
                long busy = lane.requirements().crewBusyTicks().values().stream().mapToLong(Long::longValue).max().orElse(lane.deliveryTicks());
                horizon = Math.max(horizon, Math.addExact(captured.window().ticks(),
                        Math.addExact(lane.preparationTicks(captured.tick()), Math.max(busy, lane.deliveryTicks()))));
            }
            var input = captured.withWindow(new SupplyPlanningWindow(horizon));
            var fixed = activeRequirements(input);
            var fixedResources = input.commitments(activeConsumptions, fixed, input.window().ticks(), true);
            long fixedLoad = activeConsumptions.stream().mapToLong(use -> uncovered(input.stock(), use)).sum();
            boolean occupied = !activeOperations.isEmpty() || !activeConsumptions.isEmpty();
            var foreign = offered.stream().filter(offer -> !offer.organizer().equals(input.home())).toList();
            var foreignExports = quotes.stream().filter(quote -> !quote.lane().organizer().equals(input.home())).toList();
            var assessment = new LinkedHashMap<String, Object>();
            assessment.put("capturedTick", input.tick()); assessment.put("horizonTicks", horizon);
            assessment.put("purpose", purpose.name()); assessment.put("cashRaw", cash);
            assessment.put("decisionScope", currentSupply ? "CURRENT_SUPPLY" : "FULL_PORTFOLIO");
            assessment.put("labourValuePerTickRaw", labour);
            assessment.put("offers", offered.stream().map(Market::offerFacts).toList());
            assessment.put("withdrawnOffers", publications.stream().flatMap(value -> value.purchases().stream())
                    .filter(offer -> offer.buyer().equals(captured.home()) && publication.refusals().containsKey(new QuoteKey(offer.reference(), false)))
                    .limit(64).map(offer -> Map.of("quote", offer.reference().value(), "item", offer.item(), "seller", offer.seller().value(),
                            "expires", offer.expires(), "atTick", offer.atTick(), "gate", publication.refusals().get(new QuoteKey(offer.reference(), false)))).toList());
            assessment.put("stage", "DOMESTIC_BASELINE"); observe(assessment);
            var baselineAdvice = domesticBaseline(input, foreignExports, fixedLoad, purpose, fixedResources);
            var baseline = baselineAdvice.decision();
            if (baselineAdvice.choice().isPresent()) assessment.put("baselineChoice", choiceFacts(baselineAdvice.choice().orElseThrow()));
            var sources = TradeMarketPricing.portfolioOffers(input.home(), occupied ? foreign : offered, labour, tick, cash, horizon);
            assessment.put("qualifiedSources", sources.stream().map(SourcingMarket.Offer::id).toList());
            assessment.put("baselineCoverage", baseline.coverage().orElseThrow());
            assessment.put("foodReplenishment", ProductionPlanningContinuation.prepared(input).foodRisk());
            assessment.put("retainedTimberArrivals", input.retainedTimber().deliveries().arrivals());
            assessment.put("retainedTimberWorkerTicks", input.retainedTimber().commitments().workerTicks());
            var serviceValues = baselineAdvice.values();
            var foreignSources = sources.stream().filter(source -> source.preparationGroup().filter(input.home()::equals).isEmpty()).toList();
            // Compare executable supplier deliveries before price discovery can
            // collapse them into a slightly cheaper unapproved alternative from
            // the same seller. Each trial still has one lane per seller/item;
            // ready and conditional stock are never added together.
            var readySources = TradeMarketPricing.portfolioOffers(input.home(), foreign.stream()
                    .filter(lane -> lane.organizerApproved() && lane.departure() == ProcurementSelection.Departure.READY).toList(),
                    labour, tick, cash, horizon);
            assessment.put("readySources", readySources.stream().map(SourcingMarket.Offer::id).toList());
            OwnedProductionDemand.Result withoutOwnTrip = baseline;
            if (!readySources.isEmpty()) {
                var protection = fixedResources.protectUrgent(urgentFloors(input, baseline));
                var ready = input.fixedPlan(new SourcingMarket(cash, switchingSavings, Map.of(), readySources), foreignExports,
                        fixedLoad, OptionalLong.of(receivables), purpose, protection, OwnedProductionDemand.TimedSupply.EMPTY, currentSupply);
                var trial = compare(input, baseline, ready, serviceValues, cashValue(input, baseline), cashValue(input, ready));
                withoutOwnTrip = trial.selected() ? trial.proposed() : trial.domestic();
                assessment.put("foreignReadyChoice", choiceFacts(trial.choice()));
            }
            // Independent local work and confirmed supplier deliveries can
            // hand off their finite programme before optional trade searches.
            if (purpose == OwnedProductionDemand.Purpose.DOMESTIC)
                publishDomesticPrefix(withoutOwnTrip, DomesticCheckpoint.SUPPLY, "TRANSPORT_ALTERNATIVES");
            assessment.put("stage", "INITIAL_SELECTION"); observe(assessment);
            assessment.put("initialSelections", selectionFacts(withoutOwnTrip.sourcingSelections()));
            var foreignContext = new ForeignContext(input, all, foreignSources, serviceValues, currentSupply);
            if (occupied) {
                assessment.put("stage", "TRANSPORT_OCCUPIED");
                return finishSingle(foreignContext, withoutOwnTrip.consumptions(activeConsumptions), assessment);
            }
            var selected = new HashMap<>(peerSelections); selected.put(input.home(), withoutOwnTrip.sourcingSelections());
            var previous = input.economy().production().stream().flatMap(plan -> plan.consumptions().stream())
                    .map(ResourceConsumptionCommitment::use).toList();
            var alternatives = new LinkedHashMap<SubjectId, TradeMarketPricing.Offer>();
            TradeMarketPricing.requestedOperations(input.home(), all, selected, previous, labour, tick)
                    .forEach(lane -> alternatives.put(lane.reference(), lane));
            TradeMarketPricing.portfolioLanes(input.home(), offered, tick, cash).stream()
                    .filter(lane -> lane.organizer().equals(input.home())).forEach(lane -> alternatives.putIfAbsent(lane.reference(), lane));
            // Future source production can also require the seller's own crew.
            exportAlternatives.stream().map(TradeMarketPricing.ProspectiveExport::lane).filter(lane -> lane.organizer().equals(input.home()))
                    .forEach(lane -> alternatives.putIfAbsent(lane.reference(), lane));
            if (alternatives.isEmpty()) {
                assessment.put("stage", "NO_SELECTED_OPERATION");
                return finishSingle(foreignContext, withoutOwnTrip.consumptions(activeConsumptions), assessment);
            }
            var withoutTripValue = portfolioValue(input, withoutOwnTrip, null, Optional.empty());
            var minimumUrgent = urgentFloors(input, withoutOwnTrip);
            var sharedAssessment = Map.copyOf(assessment);
            var attempts = new ArrayList<Map<String, Object>>();
            boolean unresolvedAlternatives = false;
            for (var lane : alternatives.values()) {
                assessment = new LinkedHashMap<>(sharedAssessment);
                assessment.put("attempts", List.copyOf(attempts));
                var uses = lane.requirements().consumption().stream().toList();
                var requirements = List.of(lane.requirements());
                long deadline = lane.preparationTicks(input.tick());
                var resources = input.commitments(uses, requirements, deadline).protectUrgent(minimumUrgent);
                if (!input.retainedTimber().commitments().compatibleWith(resources)) {
                    attempts.add(Map.of("operation", offerFacts(lane), "reason", "CREW_ALREADY_COMMITTED"));
                    continue;
                }
                // One buyer/item denotes one request. Trying another departure
                // replaces its competing pickup, rather than selling it twice.
                var exportSelected = new ArrayList<>(foreignExports.stream().filter(quote ->
                        !quote.lane().buyer().equals(lane.buyer()) || !quote.lane().item().equals(lane.item())).toList());
                exportAlternatives.stream().filter(quote -> quote.lane().reference().equals(lane.reference())).findFirst().ifPresent(exportSelected::add);
                var competingDepartures = all.stream().filter(other -> other.buyer().equals(lane.buyer())
                        && other.seller().equals(lane.seller()) && other.item().equals(lane.item()))
                        .map(other -> other.reference().value()).collect(java.util.stream.Collectors.toSet());
                // Collection and seller delivery are alternatives over the same
                // finite seller/item lot, even though their organizers differ.
                var restricted = new ArrayList<>(readySources.stream().filter(source ->
                        !lane.buyer().equals(input.home()) || !competingDepartures.contains(source.id())).toList());
                if (lane.buyer().equals(input.home())) restricted.add(lane.sourcing(labour));
                // Stock-backed seller deliveries also remove their finite cargo
                // from the same domestic stock, before household roots are solved.
                var peerSale = selected.getOrDefault(lane.buyer(), List.of()).stream()
                        .filter(value -> value.offer().equals(lane.reference().value()) && !lane.buyer().equals(input.home())
                                && value.item().equals(lane.item()) && all.stream().anyMatch(stockOffer ->
                                    stockOffer.reference().equals(lane.reference()) && stockOffer.item().equals(value.item())
                                            && stockOffer.seller().equals(input.home()) && stockOffer.buyer().equals(lane.buyer())
                                            && value.quantity() <= stockOffer.quantity())).findFirst();
                if (peerSale.isPresent()) {
                    resources = resources.cargo(lane.item(), peerSale.orElseThrow().quantity(), 0);
                    exportSelected.removeIf(quote -> quote.lane().reference().equals(lane.reference()));
                }
                long provisionTarget = uses.stream().mapToLong(use -> uncovered(input.stock(), use)).sum();
                assessment.put("operation", offerFacts(lane)); assessment.put("provisionsRequired", provisionTarget);
                assessment.put("provisionBalance", Map.of("loading", resources.loading(), "householdMealCoverage", resources.coveredDemand(),
                        "urgentMealCoverage", resources.urgentCoverage(), "confirmedReturnSupply", Map.of()));
                assessment.put("loadWithinTicks", deadline); assessment.put("commitments", resources);
                assessment.put("stage", "PREPARATION_TRIAL"); observe(assessment);
                try {
                    assessment.put("commitments", resources); assessment.put("withoutTripCoverage", withoutOwnTrip.coverage().orElseThrow()); observe(assessment);
                    // Only this trial may assume departure after the mandatory
                    // local load has been proved. A deferred offer elsewhere is
                    // still not an arrival, and execution retains its real phase.
                    var trialSources = restricted.stream().map(source -> {
                        if (!source.id().equals(lane.reference().value())) return source;
                        // This own journey's preparation and absence are in the
                        // same physical allocation below, rather than charged
                        // again as a fixed per-trip production estimate.
                        return new SourcingMarket.Offer(source.id(), source.item(), source.quantity(), source.cashPerItem(), source.deliveredCostPerItem(),
                                Math.addExact(source.deliveryTicks(), lane.departure() == ProcurementSelection.Departure.DEFERRED ? deadline : 0),
                                io.farfrontier.palemirror.frontier.v3.model.supply.LotTransportCost.fixed(source.quantity(), 0, 0),
                                ProcurementSelection.Departure.READY, source.preparationGroup(), source.exactQuantity());
                    }).toList();
                    assessment.put("candidatePreparation", exportSelected.isEmpty() ? "COMMON_OBJECTIVE_FRAME" : "DATED_EXPORT_PLAN");
                    observe(assessment);
                    var candidate = input.prepareComparisonFixed(new SourcingMarket(cash, switchingSavings, Map.of(), trialSources), exportSelected,
                            provisionTarget, OptionalLong.of(receivables), purpose, resources);
                    assessment.put("candidateProcesses", candidate.chain()); assessment.put("candidateWorkplaces", candidate.workplaces());
                    assessment.put("withoutTripProcesses", withoutOwnTrip.chain());
                    // All participating stocks and workers must actually cover the
                    // operation; a price quote alone is never a physical witness.
                    var coverage = candidate.coverage().orElseThrow();
                    var candidateValue = portfolioValue(input, candidate, lane, peerSale);
                    Optional<ProductionPortfolioChoice.Result> jointChoice = Optional.empty();
                    var trial = compare(input, withoutOwnTrip, candidate, serviceValues,
                            withoutTripValue.receipts(), candidateValue.receipts());
                    var comparison = trial.choice(); jointChoice = Optional.of(comparison);
                    withoutOwnTrip = trial.domestic(); candidate = trial.proposed();
                    coverage = candidate.coverage().orElseThrow();
                    withoutTripValue = portfolioValue(input, withoutOwnTrip, null, Optional.empty());
                    candidateValue = portfolioValue(input, candidate, lane, peerSale);
                    assessment.put("jointChoice", choiceFacts(comparison));
                    assessment.put("serviceValuation", serviceValues);
                    assessment.put("candidateProcesses", candidate.chain()); assessment.put("candidateWorkplaces", candidate.workplaces());
                    assessment.put("withoutTripProcesses", withoutOwnTrip.chain());
                    int benefit = coverage.compareBenefit(withoutOwnTrip.coverage().orElseThrow());
                    var valueDifference = candidateValue.difference(withoutTripValue);

                    boolean retained = lane.buyer().equals(input.home())
                            ? candidate.sourcingSelections().stream().anyMatch(selection -> selection.offer().equals(lane.reference().value()))
                            : peerSale.isPresent() || candidate.exportOrders().stream().anyMatch(sale -> sale.order().lane().reference().equals(lane.reference()));
                    boolean chosen = retained && coverage.obligationsCovered() && jointChoice
                            .filter(choice -> choice.commonWitness() && choice.selected() == 1 && ProductionPortfolioChoice.compare(choice.alternatives().get(1), choice.alternatives().get(0)) > 0).isPresent();
                    assessment.put("candidateCoverage", coverage); assessment.put("withoutTripCoverage", withoutOwnTrip.coverage().orElseThrow());
                    assessment.put("benefit", benefit); assessment.put("retained", retained);
                    assessment.put("candidateValueRaw", candidateValue.contribution());
                    assessment.put("withoutTripValueRaw", withoutTripValue.contribution());
                    assessment.put("candidateValue", candidateValue); assessment.put("withoutTripValue", withoutTripValue);
                    assessment.put("valueDifference", valueDifference);
                    assessment.put("nominalTripLabourRaw", Math.multiplyExact(lane.delivery().workerTicks(), labour));
                    assessment.put("quotedTripResourceExpenseRaw", lane.delivery().resourceExpense().raw());
                    assessment.put("candidateSelections", selectionFacts(candidate.sourcingSelections()));
                    boolean unresolved = coverage.constraints() == DomesticProductionCoverage.ConstraintStatus.UNKNOWN
                            && !coverage.obligationsCovered();
                    assessment.put("stage", chosen ? "SELECTED" : coverage.constraints() == DomesticProductionCoverage.ConstraintStatus.INFEASIBLE ? "PREPARATION_INFEASIBLE"
                            : comparison.assessment() == ProductionPortfolioChoice.Assessment.WORK_LIMIT ? "COMPARISON_WORK_LIMIT"
                            : unresolved ? "PREPARATION_UNRESOLVED" : !retained ? "CARGO_NOT_SELECTED" : "NO_PORTFOLIO_BENEFIT");
                    observe(assessment);
                    if (!chosen) {
                        attempts.add(attempt(assessment)); unresolvedAlternatives |= unresolved;
                        continue;
                    }
                    if (lane.departure() == ProcurementSelection.Departure.DEFERRED) candidate = candidate.withSources(candidate.sourcingSelections().stream()
                            .map(selection -> !selection.offer().equals(lane.reference().value()) ? selection : new SourcingMarket.Selection(selection.offer(),
                                selection.item(), selection.quantity(), selection.cash(), lane.deliveryTicks(), lane.departure(), selection.preparationGroup())).toList());
                    var chosenCandidate = candidate;
                    long approvedQuantity = lane.buyer().equals(input.home())
                            ? candidate.sourcingSelections().stream().filter(selection -> selection.offer().equals(lane.reference().value()))
                                .mapToLong(SourcingMarket.Selection::quantity).sum()
                            : peerSale.map(SourcingMarket.Selection::quantity).orElseGet(() -> chosenCandidate.exportOrders().stream()
                                .filter(sale -> sale.order().lane().reference().equals(lane.reference())).mapToLong(EconomicExportPlanning.SourceSale::quantity).sum());
                    var accepted = candidate.consumptions(uses).withTransport(lane.lot(Math.toIntExact(approvedQuantity)));
                    return finishSingle(foreignContext, unresolvedAlternatives ? accepted.withPendingAssessment("TRANSPORT_ALTERNATIVES") : accepted, assessment);
                } catch (ProductionPlanningIncomplete incomplete) {
                    assessment.put("stage", "PREPARATION_UNRESOLVED"); assessment.put("reason", Objects.toString(incomplete.getMessage(), "")); observe(assessment);
                    attempts.add(attempt(assessment)); unresolvedAlternatives = true;
                }
            }
            assessment.put("attempts", List.copyOf(attempts)); observe(assessment);
            // An unresolved alternative remains pending even if another trial
            // proved its own constraints infeasible. Neither grants a trip.
            return finishSingle(foreignContext, unresolvedAlternatives ? withoutOwnTrip.consumptions(activeConsumptions).withPendingAssessment("TRANSPORT_CONSTRAINTS")
                    : withoutOwnTrip.consumptions(activeConsumptions), assessment);
        }
        /** A quotation extends only its own counterfactual pair. Unrelated
         * journeys cannot enlarge every household problem or hide nearby work.
         * Each pair retains equal capture/window, and uses the existing bounded
         * continuation; no new scheduler or speculative spending authority. */
        private OwnedProductionDemand.Result calculateAlternatives(Input captured, OwnedProductionDemand.Purpose purpose,
                Publications publication, Collection<TradeMarketPricing.Offer> lanes) {
            var near = calculateAlternatives(captured, purpose, publication, lanes, false);
            if (near.definition().flatMap(OwnedProductionDemand.Definition::transport).isPresent()) return near;
            boolean laterForeign = publication.purchases().stream().filter(lane -> lane.buyer().equals(captured.home())
                    && !lane.organizer().equals(captured.home())).anyMatch(lane -> lane.preparationTicks(captured.tick()) > 0
                        || lane.deliveryTicks() > 0);
            // A short-window refusal is not a global refusal. Retain the full
            // later mixed-import trial when no nearer operation was accepted.
            return laterForeign ? calculateAlternatives(captured, purpose, publication, lanes, true) : near;
        }
        private OwnedProductionDemand.Result calculateAlternatives(Input captured, OwnedProductionDemand.Purpose purpose,
                Publications publication, Collection<TradeMarketPricing.Offer> lanes, boolean extendForeign) {
            return calculateAlternatives(captured, purpose, publication, lanes, extendForeign, false);
        }
        private OwnedProductionDemand.Result calculateAlternatives(Input captured, OwnedProductionDemand.Purpose purpose,
                Publications publication, Collection<TradeMarketPricing.Offer> lanes, boolean extendForeign, boolean currentSupply) {
            var foreign = publication.purchases().stream().filter(lane -> !lane.organizer().equals(captured.home())).toList();
            var foreignExports = publication.exports().stream().filter(quote -> !quote.lane().organizer().equals(captured.home())).toList();
            var domestic = restricted(foreign, foreignExports).calculateSingle(captured, purpose, extendForeign, currentSupply);
            boolean unresolved = false;
            for (var lane : lanes.stream().sorted(Comparator.<TradeMarketPricing.Offer>comparingLong(value -> pairHorizon(captured, value))
                    .thenComparing(value -> value.reference().value())).toList()) {
                var purchases = new ArrayList<>(foreign);
                publication.purchases().stream().filter(value -> value.reference().equals(lane.reference())).forEach(purchases::add);
                var exports = new ArrayList<>(foreignExports);
                publication.exports().stream().filter(quote -> quote.lane().reference().equals(lane.reference())).forEach(exports::add);
                long horizon = extendForeign ? Math.max(captured.resultHorizon(domestic), pairHorizon(captured, lane)) : pairHorizon(captured, lane);
                var input = captured.withWindow(new SupplyPlanningWindow(horizon));
                // Standalone export-capacity discovery belongs to the one
                // background outlook, not every physical trade alternative.
                var trial = restricted(purchases, exports).calculateSingle(input, OwnedProductionDemand.Purpose.DOMESTIC, false, currentSupply);
                if (purpose != OwnedProductionDemand.Purpose.DOMESTIC) publications.ifPresent(value -> {
                    var facts = new LinkedHashMap<>(value.assessments().getOrDefault(OwnedProductionDemand.Purpose.DOMESTIC, Map.of()));
                    if (!facts.isEmpty()) {
                        facts.put("purpose", purpose.name()); facts.put("evaluationPurpose", OwnedProductionDemand.Purpose.DOMESTIC.name());
                        value.assessments().put(purpose, Map.copyOf(facts));
                    }
                });
                if (trial.definition().flatMap(OwnedProductionDemand.Definition::transport)
                        .filter(value -> value.reference().equals(lane.reference())).isPresent()) return trial;
                unresolved |= trial.pendingAssessments().stream().anyMatch(value -> value.startsWith("TRANSPORT_") || value.startsWith("FOREIGN_"));
            }
            return unresolved ? domestic.withPendingAssessment("TRANSPORT_ALTERNATIVES") : domestic;
        }
        private static long pairHorizon(Input captured, TradeMarketPricing.Offer lane) {
            long busy = lane.requirements().crewBusyTicks().values().stream().mapToLong(Long::longValue).max().orElse(lane.deliveryTicks());
            return Math.addExact(captured.window().ticks(), Math.addExact(lane.preparationTicks(captured.tick()), Math.max(busy, lane.deliveryTicks())));
        }
        private Market restricted(List<TradeMarketPricing.Offer> purchases, List<TradeMarketPricing.ProspectiveExport> exports) {
            var captured = new Publications(purchases, exports, Optional.empty(),
                    publications.map(Publications::assessments).orElseGet(java.util.concurrent.ConcurrentHashMap::new), Map.of());
            return new Market(cash, receivables, revisions, List.of(() -> purchases), List.of(() -> exports), tick, switchingSavings, labour,
                    activeConsumptions, peerSelections, activeOperations, exchange, Optional.of(captured));
        }
        private static List<EconomicCoverageFloor> urgentFloors(Input input, OwnedProductionDemand.Result decision) {
            long deadline = Math.addExact(input.tick(), Math.min(input.window().ticks(), input.rules().goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks()));
            return decision.coverage().orElseThrow().urgent().entrySet().stream().filter(value -> value.getValue() > 0)
                    .map(value -> new EconomicCoverageFloor(value.getKey(), value.getValue(), deadline,
                            input.stock().allocations().householdConsumed().getOrDefault(value.getKey(), 0L))).toList();
        }
        private record DomesticBaseline(OwnedProductionDemand.Result decision, HouseholdServiceValuation values,
                Optional<ProductionPortfolioChoice.Result> choice) { }
        private void publishDomesticPrefix(OwnedProductionDemand.Result decision, DomesticCheckpoint checkpoint, String pending) {
            publishDomesticPrefix(decision, checkpoint, pending, Optional.empty());
        }
        void publishDomesticPrefix(OwnedProductionDemand.Result decision, DomesticCheckpoint checkpoint, String pending,
                Optional<DomesticWitness> quality) {
            boolean localWork = decision.sourcingSelections().isEmpty() && decision.exportOrders().isEmpty()
                    && (!decision.requests().isEmpty() || !decision.chain().isEmpty());
            if (decision.coverage().orElseThrow().obligationsCovered()
                    && (localWork || decision.sourcingSelections().stream().anyMatch(selection -> selection.departure() == ProcurementSelection.Departure.READY)))
                // Ordered checkpoints suppress replay, but a later confirmed
                // supplier or improved local witness can supersede this one.
                ProductionPlanningContinuation.publishStage(DomesticPrefix.class, checkpoint.ordinal(), new DomesticPrefix(
                        decision.consumptions(activeConsumptions).withPendingAssessment(pending).withoutPortfolio(), checkpoint, quality),
                        (previous, next) -> next.improves(previous));
        }
        private DomesticBaseline domesticBaseline(Input input, List<TradeMarketPricing.ProspectiveExport> exports,
                long load, OwnedProductionDemand.Purpose purpose, ProductionCommitments resources) {
            return domesticBaseline(input, exports, load, purpose, resources, DomesticCheckpoint.URGENT);
        }
        private DomesticBaseline domesticBaseline(Input input, List<TradeMarketPricing.ProspectiveExport> exports,
                long load, OwnedProductionDemand.Purpose purpose, ProductionCommitments resources, DomesticCheckpoint checkpointScope) {
            if (purpose != OwnedProductionDemand.Purpose.DOMESTIC || !exports.isEmpty()) {
                var decision = input.calculateFixed(SourcingMarket.none(), exports, load, OptionalLong.of(receivables), purpose, resources);
                return new DomesticBaseline(decision, HouseholdServiceValuation.read(input.rules(),
                        decision.definition().orElseThrow().processes(), decision.coverage().orElseThrow()), Optional.empty());
            }
            if (checkpointScope == DomesticCheckpoint.URGENT) publishCompatibleBaseline(input, load, purpose, resources);
            var frame = input.prepareComparisonFixed(SourcingMarket.none(), exports, load, OptionalLong.of(receivables), purpose, resources);
            // Scarcity is captured before solving, not recalculated from the
            // optimizer's output. The same values govern the later trip pair.
            var values = HouseholdServiceValuation.read(input.rules(), frame.definition().orElseThrow().processes(), frame.coverage().orElseThrow());
            var advice = frame.portfolio().orElseThrow();
            var alternative = advice.alternative(cashValue(input, frame));
            var choice = ProductionPortfolioChoice.optimize(alternative, values.unitValues(), checkpoint -> {
                if (checkpoint.commonWitness()) publishDomesticPrefix(advice.project(checkpoint.alternatives().getFirst().allocation()),
                        checkpointScope, "DOMESTIC_EVENT_REFINEMENT", Optional.of(new DomesticWitness(alternative, values.unitValues(), checkpoint.alternatives().getFirst())));
            });
            if (choice.commonWitness()) {
                var decision = advice.project(choice.alternatives().getFirst().allocation());
                publishDomesticPrefix(decision, checkpointScope, checkpointScope == DomesticCheckpoint.LOCAL_RENEWAL
                        ? "DOMESTIC_EVENT_REFINEMENT" : "TRANSPORT_ALTERNATIVES", Optional.of(new DomesticWitness(alternative, values.unitValues(), choice.alternatives().getFirst())));
                return new DomesticBaseline(decision, values, Optional.of(choice));
            }
            return new DomesticBaseline(frame.withoutPlanningWitness(choice.alternatives().getFirst().feasibility())
                    .withPendingAssessment("DOMESTIC_COMMON_OBJECTIVE"), values, Optional.of(choice));
        }
        private void publishCompatibleBaseline(Input input, long load, OwnedProductionDemand.Purpose purpose, ProductionCommitments resources) {
            var remainder = input.canonicalRemainder(); if (remainder.isEmpty()) return;
            try {
                var frame = input.prepareComparisonFixed(SourcingMarket.none(), List.of(), load, OptionalLong.of(receivables), purpose,
                        resources.preserving(remainder.orElseThrow()));
                var values = HouseholdServiceValuation.read(input.rules(), frame.definition().orElseThrow().processes(), frame.coverage().orElseThrow());
                var advice = frame.portfolio().orElseThrow(); var alternative = advice.alternative(cashValue(input, frame));
                var choice = ProductionPortfolioChoice.optimize(alternative, values.unitValues(), checkpoint -> {
                    if (checkpoint.commonWitness()) publishDomesticPrefix(advice.project(checkpoint.alternatives().getFirst().allocation()),
                            DomesticCheckpoint.COMPATIBLE, "CANONICAL_REMAINDER_PRESERVED",
                            Optional.of(new DomesticWitness(alternative, values.unitValues(), checkpoint.alternatives().getFirst())));
                });
                observeChoice(purpose, input, "canonicalContinuation", choice);
                if (choice.commonWitness()) publishDomesticPrefix(advice.project(choice.alternatives().getFirst().allocation()),
                        DomesticCheckpoint.COMPATIBLE, "CANONICAL_REMAINDER_PRESERVED",
                        Optional.of(new DomesticWitness(alternative, values.unitValues(), choice.alternatives().getFirst())));
            } catch (ProductionPlanningIncomplete unavailable) {
                // A missing compatible mapping is not failure of the ordinary
                // replacement calculation below, nor permission to omit a floor.
                observe(Map.of("purpose", purpose.name(), "stage", "CANONICAL_REMAINDER_UNAVAILABLE", "reason", unavailable.getMessage()));
            }
        }
        private record ForeignContext(Input input, List<TradeMarketPricing.Offer> lanes, List<SourcingMarket.Offer> offers,
                HouseholdServiceValuation values, boolean currentSupply) { }
        private OwnedProductionDemand.Result finishSingle(ForeignContext context, OwnedProductionDemand.Result physical, Map<String, Object> assessment) {
            var input = context.input();
            long spent = physical.sourcingSelections().stream().mapToLong(SourcingMarket.Selection::cash).reduce(0, Math::addExact);
            long budget = Math.max(0, cash - spent);
            var usedFleet = physical.sourcingSelections().stream().flatMap(selection -> selection.preparationGroup().stream())
                    .collect(java.util.stream.Collectors.toSet());
            var offered = new ArrayList<SourcingMarket.Offer>();
            for (var source : context.offers()) {
                if (source.departure() != ProcurementSelection.Departure.DEFERRED || source.preparationGroup().filter(input.home()::equals).isPresent()
                        || source.preparationGroup().filter(usedFleet::contains).isPresent()) continue;
                var lane = context.lanes().stream().filter(value -> value.reference().value().equals(source.id())).findFirst().orElse(null);
                if (lane == null) continue;
                // Explicit price/preparation counterfactual only. No quantity or
                // cash is pre-funded; the same joint model chooses the full set.
                offered.add(new SourcingMarket.Offer(source.id(), source.item(), source.quantity(), source.cashPerItem(), source.deliveredCostPerItem(),
                        Math.addExact(source.deliveryTicks(), lane.preparationTicks(input.tick())), source.transport(),
                        ProcurementSelection.Departure.READY, source.preparationGroup(), source.exactQuantity()));
            }
            if (offered.isEmpty()) { observe(assessment); return physical; }
            var assumed = new TreeMap<String, List<SupplyPlanner.Arrival>>();
            for (var selected : physical.sourcingSelections()) {
                long delay = selected.deliveryTicks();
                if (selected.departure() == ProcurementSelection.Departure.DEFERRED) delay = Math.addExact(delay,
                        physical.definition().flatMap(OwnedProductionDemand.Definition::transport)
                            .filter(lane -> lane.reference().value().equals(selected.offer())).map(lane -> lane.preparationTicks(input.tick())).orElse(0L));
                var lots = new ArrayList<>(assumed.getOrDefault(selected.item(), List.of())); lots.add(new SupplyPlanner.Arrival(selected.quantity(), delay));
                assumed.put(selected.item(), List.copyOf(lots));
            }
            var commitments = physical.definition().orElseThrow().commitments().protectUrgent(urgentFloors(input, physical));
            long load = commitments.addedTargets().values().stream().reduce(0L, Math::addExact);
            var hypothetical = input.fixedPlan(new SourcingMarket(budget, switchingSavings, Map.of(), offered),
                    physical.exportOrders().stream().map(sale -> new TradeMarketPricing.ProspectiveExport(
                            sale.order().lane().lot(sale.quantity()), sale.order().deliveredCeiling(), sale.order().buyerCash(),
                            sale.order().requiredByTick(), sale.order().returnTicks())).toList(), load,
                    OptionalLong.of(receivables), OwnedProductionDemand.Purpose.DOMESTIC, commitments,
                    new OwnedProductionDemand.TimedSupply(Set.of(), assumed), context.currentSupply() && physical.exportOrders().isEmpty());
            var trial = compare(input, physical, hypothetical, context.values(), cashValue(input, physical),
                    Math.subtractExact(cashValue(input, physical), spent));
            var comparison = trial.choice(); physical = trial.domestic(); hypothetical = trial.proposed();
            assessment.put("foreignIntentChoice", choiceFacts(comparison));
            assessment.put("foreignIntentConditionalOnly", true);
            if (!trial.selected()) {
                observe(assessment);
                return comparison.commonWitness() ? physical : physical.withPendingAssessment("FOREIGN_ORGANIZER_ASSESSMENT");
            }
            // Only selected intent crosses this boundary. Hypothetical goods,
            // production and future payments never enter the physical programme.
            var intents = hypothetical.sourcingSelections();
            var combined = new ArrayList<>(physical.sourcingSelections());
            intents.forEach(selection -> combined.add(new SourcingMarket.Selection(selection.offer(), selection.item(), selection.quantity(),
                    selection.cash(), context.offers().stream().filter(source -> source.id().equals(selection.offer())).findFirst().orElseThrow().deliveryTicks(),
                    ProcurementSelection.Departure.DEFERRED, selection.preparationGroup())));
            assessment.put("foreignIntents", selectionFacts(combined.stream().filter(value -> value.departure() == ProcurementSelection.Departure.DEFERRED).toList()));
            observe(assessment);
            return physical.withSources(combined).withPendingAssessment("FOREIGN_ORGANIZER_CONFIRMATION");
        }
        private static long cashValue(Input input, OwnedProductionDemand.Result result) {
            var value = portfolioValue(input, result, null, Optional.empty());
            return value.receipts(); // Optional purchase invoices are charged inside the same CP witness.
        }
        private record PortfolioComparison(OwnedProductionDemand.Result domestic, OwnedProductionDemand.Result proposed,
                ProductionPortfolioChoice.Result choice) {
            boolean selected() { return choice.commonWitness() && choice.selected() == 1
                    && ProductionPortfolioChoice.compare(choice.alternatives().get(1), choice.alternatives().get(0)) > 0; }
        }
        private static PortfolioComparison compare(Input input, OwnedProductionDemand.Result domestic, OwnedProductionDemand.Result proposed,
                HouseholdServiceValuation values, long domesticCash, long proposedCash) {
            var result = evaluate(input, domestic, proposed, values, domesticCash, proposedCash);
            var home = domestic.portfolio().orElseThrow(); var candidate = proposed.portfolio().orElseThrow();
            return new PortfolioComparison(result.alternatives().get(0).witness().map(home::project)
                            .orElseGet(() -> domestic.withoutPlanningWitness(result.alternatives().get(0).feasibility())),
                    result.alternatives().get(1).witness().map(candidate::project)
                            .orElseGet(() -> proposed.withoutPlanningWitness(result.alternatives().get(1).feasibility())), result);
        }
        private static ProductionPortfolioChoice.Result evaluate(Input input, OwnedProductionDemand.Result domestic, OwnedProductionDemand.Result proposed,
                HouseholdServiceValuation values, long domesticCash, long proposedCash) {
            var a = domestic.coverage().orElseThrow(); var b = proposed.coverage().orElseThrow();
            if (a.capturedTick() != b.capturedTick() || a.horizon() != b.horizon() || a.capturedTick() != input.tick())
                throw new IllegalArgumentException("economic alternatives have different captured windows");
            var home = domestic.portfolio().orElseThrow(); var candidate = proposed.portfolio().orElseThrow();
            return ProductionPortfolioChoice.choose(
                    home.alternative(domesticCash), candidate.alternative(proposedCash), values.unitValues());
        }
        private static Map<String, Object> choiceFacts(ProductionPortfolioChoice.Result choice) {
            return Map.of("selected", choice.selected(), "commonWitness", choice.commonWitness(), "assessment", choice.assessment(), "query", choice.query(),
                    "alternatives", choice.alternatives().stream().map(Market::evaluationFacts).toList());
        }
        private static Map<String, Object> evaluationFacts(ProductionPortfolioChoice.Evaluation value) {
            return Map.ofEntries(Map.entry("feasibility", value.feasibility()), Map.entry("serviceValueRaw", value.service()), Map.entry("cashRaw", value.cash()),
                    Map.entry("productionExpenseRaw", value.expenditure()), Map.entry("serviceUseExpenseRaw", value.useExpense()),
                    Map.entry("purchaseOpportunityExpenseRaw", value.purchaseExpense()), Map.entry("scoreRaw", value.score()),
                    Map.entry("minimumCapability", Map.of("units", value.capabilityService(), "continuityWear", value.continuityService())),
                    Map.entry("materials", value.materials()), Map.entry("essentialTargets", value.essentialTargets()), Map.entry("essentialCoverage", value.essentialCoverage()), Map.entry("earlyCoverage", value.earlyCoverage()));
        }
        private static Map<String, Object> attempt(Map<String, Object> assessment) {
            var result = new LinkedHashMap<String, Object>();
            for (var key : List.of("operation", "stage", "provisionsRequired", "candidateCoverage", "benefit", "retained", "reason"))
                if (assessment.containsKey(key)) result.put(key, assessment.get(key));
            return Map.copyOf(result);
        }
        private void observe(Map<String, Object> assessment) {
            publications.ifPresent(value -> value.assessments().put(OwnedProductionDemand.Purpose.valueOf((String) assessment.get("purpose")), Map.copyOf(assessment)));
        }
        private void observeChoice(OwnedProductionDemand.Purpose purpose, Input input, String kind, ProductionPortfolioChoice.Result choice) {
            publications.ifPresent(value -> {
                var assessment = new LinkedHashMap<>(value.assessments().getOrDefault(purpose, Map.of()));
                assessment.put("capturedTick", input.tick()); assessment.put("horizonTicks", input.window().ticks());
                assessment.put("purpose", purpose.name()); assessment.put(kind, choiceFacts(choice));
                value.assessments().put(purpose, Map.copyOf(assessment));
            });
        }
        private static List<Map<String, Object>> selectionFacts(List<SourcingMarket.Selection> selections) {
            return selections.stream().<Map<String, Object>>map(value -> Map.of("quote", value.offer(), "item", value.item(),
                    "quantity", value.quantity(), "cashRaw", value.cash(), "departure", value.departure().name())).toList();
        }
        static Map<String, Object> offerFacts(TradeMarketPricing.Offer value) {
            var facts = new LinkedHashMap<String, Object>();
            facts.put("quote", value.reference().value()); facts.put("buyer", value.buyer().value()); facts.put("seller", value.seller().value());
            facts.put("organizer", value.organizer().value()); facts.put("item", value.item()); facts.put("quantity", value.quantity());
            facts.put("goodsUnitPriceRaw", value.goods().raw()); facts.put("invoiceRaw", value.invoice(value.quantity()));
            facts.put("resourceExpenseRaw", value.delivery().resourceExpense().raw()); facts.put("workerTicks", value.delivery().workerTicks());
            facts.put("deliveryTicks", value.deliveryTicks()); facts.put("atTick", value.atTick()); facts.put("expires", value.expires());
            facts.put("departure", value.departure().name()); facts.put("organizerApproved", value.organizerApproved());
            facts.put("rations", value.requirements().consumption().map(ResourceConsumptionCommitment::quantity).orElse(0));
            value.preparation().ifPresent(preparation -> facts.put("preparationDeadline", preparation.deadline()));
            return Map.copyOf(facts);
        }
        private List<TradeMarketPricing.Requirements> activeRequirements(Input input) {
            return activeOperations.stream().map(job -> {
                var workers = new TreeMap<SubjectId, Long>(); var loads = new TreeMap<SubjectId, Integer>();
                job.provisions().members().forEach((person, supply) -> { workers.put(person, input.window().ticks()); loads.put(person, supply.loadFoodItems()); });
                return new TradeMarketPricing.Requirements(job.consumption(), workers, loads,
                        job.asset().map(asset -> ContainerResourceAccounts.id(new ResourceCustody.Container(asset.containerId()))),
                        job.provisions().sharedFoodItems());
            }).toList();
        }
        private static EconomicPortfolioValue portfolioValue(Input input, OwnedProductionDemand.Result decision,
                TradeMarketPricing.Offer operation, Optional<SourcingMarket.Selection> stockSale) {
            var cash = new ArrayList<EconomicPortfolioValue.CashFlow>();
            for (var purchase : decision.sourcingSelections()) {
                if (purchase.departure() == ProcurementSelection.Departure.DEFERRED && purchase.preparationGroup().filter(group -> !group.equals(input.home())).isPresent()) continue;
                cash.add(new EconomicPortfolioValue.CashFlow(purchase.offer(),
                    EconomicPortfolioValue.Direction.PAYMENT, purchase.cash(), Optional.of(Math.addExact(input.tick(), purchase.deliveryTicks())),
                    EconomicPortfolioValue.Timing.QUOTED_ARRIVAL));
            }
            for (var sale : decision.exportOrders()) cash.add(new EconomicPortfolioValue.CashFlow(sale.order().lane().reference().value(),
                    EconomicPortfolioValue.Direction.RECEIPT, sale.order().lane().invoice(sale.quantity()),
                    sale.receiptTick().isPresent() ? Optional.of(sale.receiptTick().orElseThrow()) : Optional.empty(),
                    sale.receiptTick().isPresent() ? EconomicPortfolioValue.Timing.PRODUCTION_RELEASE : EconomicPortfolioValue.Timing.UNRESOLVED));
            if (stockSale.isPresent()) cash.add(new EconomicPortfolioValue.CashFlow(operation.reference().value(), EconomicPortfolioValue.Direction.RECEIPT,
                    operation.invoice(Math.toIntExact(stockSale.orElseThrow().quantity())),
                    operation.departure() == ProcurementSelection.Departure.READY ? Optional.of(Math.addExact(input.tick(), operation.deliveryTicks())) : Optional.empty(),
                    operation.departure() == ProcurementSelection.Departure.READY ? EconomicPortfolioValue.Timing.QUOTED_ARRIVAL : EconomicPortfolioValue.Timing.UNRESOLVED));
            var coverage = decision.coverage().orElseThrow();
            return new EconomicPortfolioValue(coverage.capturedTick(), coverage.horizon(), coverage.expenditure().orElseThrow(), cash);
        }
        private static int uncovered(ResourceStockState stock, ResourceConsumptionCommitment value) {
            var receipt = stock.allocations().consumptions().get(value.consumer());
            if (receipt == null || !receipt.use().equals(value.use())) return value.quantity();
            int held = receipt.reservations().keySet().stream().map(stock.resources().claims()::get).filter(Objects::nonNull).mapToInt(ClaimAllocation::quantity).sum();
            return Math.max(0, value.quantity() - receipt.covered() - held);
        }
    }
    record Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
            List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
            List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
            Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick, Map<String, Long> incoming,
            Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment, List<MiningSourceOpportunity> mineralOpportunities,
            SupplyPlanningWindow window, Map<SubjectId, ActorBodyOwnerState> sourceBodies,
            List<SourceProductionPursuit> sourcePursuits, List<ProductionMaterialTransit> materialTransits, Map<SubjectId, LogisticsJob> courierJobs,
            Set<SubjectId> mealBlocked) implements ProductionPlanningContinuation.Preparation<Input.Prepared> {
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick, Map<String, Long> incoming,
                Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment, List<MiningSourceOpportunity> mineralOpportunities,
                SupplyPlanningWindow window, Map<SubjectId, ActorBodyOwnerState> sourceBodies,
                List<SourceProductionPursuit> sourcePursuits, List<ProductionMaterialTransit> materialTransits, Map<SubjectId, LogisticsJob> courierJobs) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security, field, forest, mining,
                    tick, incoming, surveys, shipment, mineralOpportunities, window, sourceBodies, sourcePursuits, materialTransits, courierJobs,
                    mealObligations(activities, Map.of()));
        }
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
            List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
            List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
            Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick, Map<String, Long> incoming,
            Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment, List<MiningSourceOpportunity> mineralOpportunities,
            SupplyPlanningWindow window, Map<SubjectId, ActorBodyOwnerState> sourceBodies,
            List<SourceProductionPursuit> sourcePursuits, List<ProductionMaterialTransit> materialTransits) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security, field, forest, mining,
                    tick, incoming, surveys, shipment, mineralOpportunities, window, sourceBodies, sourcePursuits, materialTransits, Map.of());
        }
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick, Map<String, Long> incoming,
                Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment, List<MiningSourceOpportunity> mineralOpportunities,
                SupplyPlanningWindow window, Map<SubjectId, ActorBodyOwnerState> sourceBodies, List<SourceProductionPursuit> sourcePursuits) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security, field, forest, mining,
                    tick, incoming, surveys, shipment, mineralOpportunities, window, sourceBodies, sourcePursuits, List.of());
        }
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick, Map<String, Long> incoming,
                Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment, List<MiningSourceOpportunity> mineralOpportunities,
                SupplyPlanningWindow window, Map<SubjectId, ActorBodyOwnerState> sourceBodies) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security, field, forest, mining,
                    tick, incoming, surveys, shipment, mineralOpportunities, window, sourceBodies, List.of());
        }
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick, Map<String, Long> incoming,
                Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment, List<MiningSourceOpportunity> mineralOpportunities, SupplyPlanningWindow window) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security, field, forest, mining,
                    tick, incoming, surveys, shipment, mineralOpportunities, window, Map.of());
        }
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick,
                Map<String, Long> incoming, Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment,
                List<MiningSourceOpportunity> mineralOpportunities) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security,
                    field, forest, mining, tick, incoming, surveys, shipment, mineralOpportunities, baseWindow(bootstrap.ruleset()));
        }
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining, long tick,
                Map<String, Long> incoming, Map<Region, SurveyedTerrain> surveys, TradeOwnerState.ShipmentOutlook shipment) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security,
                    field, forest, mining, tick, incoming, surveys, shipment, List.of());
        }
        Input(FrontierBootstrap bootstrap, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
                List<ExactEquipmentState> equipment, SettlementActivityState activities, List<ProductionStationOwnerState> stations,
                List<ResidentProfile> living, ClinicalOwnerState clinical, SettlementEconomyState economy, GuardRecruitmentState security,
                Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest, Optional<ExtractionOwnerState> mining,
                long tick, Map<String, Long> incoming) {
            this(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical, economy, security, field, forest, mining, tick, incoming, Map.of(), TradeOwnerState.ShipmentOutlook.EMPTY);
        }
        Input {
            Objects.requireNonNull(window); mealBlocked = Set.copyOf(mealBlocked); sourceBodies = Map.copyOf(sourceBodies); sourcePursuits = List.copyOf(sourcePursuits); materialTransits = List.copyOf(materialTransits); courierJobs = Map.copyOf(courierJobs);
            surveys = Map.copyOf(surveys); mineralOpportunities = List.copyOf(mineralOpportunities);
            incoming = Map.copyOf(incoming); stores = List.copyOf(stores); equipment = List.copyOf(equipment); stations = List.copyOf(stations); living = List.copyOf(living);
        }
        record EconomicBasis(Input facts, HouseholdFoodDemand.Demand food) { }
        EconomicBasis economicBasis() {
            var facts = new Input(bootstrap, home, stock, stores, equipment, activities, stations, living, clinical,
                    economy, security, field, forest, mining, 0, incoming, surveys, shipment, mineralOpportunities, window,
                    Map.of(), List.of(), List.of(), Map.of(), mealBlocked);
            return new EconomicBasis(facts, HouseholdFoodDemand.calculate(rules(), living, activities, stock, tick));
        }
        Map<String, Long> anticipatedPurchases() {
            if (shipment.quantities().isEmpty()) return incoming;
            var result = new HashMap<>(incoming);
            shipment.quantities().forEach((kind, quantity) -> result.merge(kind, quantity, Math::addExact));
            return Map.copyOf(result);
        }
        FrontierRuleset rules() { return bootstrap.ruleset(); }
        private static SupplyPlanningWindow baseWindow(FrontierRuleset rules) {
            return new SupplyPlanningWindow(Math.multiplyExact(rules.residentLife().dayTicks(),
                    rules.goodsTrade().supplyPlanning().economics().map(value -> value.horizonDays()).orElse(1)));
        }
        Input forMarket(SourcingMarket market) { return withWindow(market.planningWindow(baseWindow(rules()))); }
        private record WindowKey(Input captured, SupplyPlanningWindow window) implements ProductionPlanningContinuation.ValueKey<Input> {
            @Override public boolean equals(Object other) { return other instanceof WindowKey key && captured == key.captured && window.equals(key.window); }
            @Override public int hashCode() { return 31 * System.identityHashCode(captured) + window.hashCode(); }
        }
        private Input withWindow(SupplyPlanningWindow next) {
            return window.equals(next) ? this : ProductionPlanningContinuation.prepared(new WindowKey(this, next), () ->
                    new Input(bootstrap, home, stock, stores, equipment, activities, stations, living,
                            clinical, economy, security, field, forest, mining, tick, incoming, surveys, shipment, mineralOpportunities, next, sourceBodies, sourcePursuits, materialTransits, courierJobs, mealBlocked));
        }
        long resultHorizon(OwnedProductionDemand.Result result) {
            return result.definition().map(value -> value.window().ticks()).orElseGet(() -> result.supply().economy().map(value -> value.horizonTicks())
                    .orElseGet(() -> result.foodOutlook().map(value -> value.horizonTicks()).orElse(window.ticks())));
        }
        ProductionSourceCatalog.SourceUse sourceUse(OwnedProductionDemand.Result result) {
            var dated = withWindow(new SupplyPlanningWindow(resultHorizon(result)));
            return ProductionPlanningContinuation.prepared(dated).sourceUse(result);
        }
        long workTicks() { return window().workTicks(SettlementDailySchedule.from(rules().residentLife())); }
        List<EconomicExportPlanning.SourceSale> exchangeSales(List<TradeMarketPricing.ProspectiveExport> quotes, long labour) {
            var prepared = ProductionPlanningContinuation.prepared(this);
            var input = new OwnedProductionDemand.Input(rules(), home, stock, stores, prepared.initialNeeds(), equipment, activities, stations,
                    living, consumableTargets(breadTarget(prepared.food(), 0)), prepared.sources(), tick, window, prepared.expenses(), retainedTimber().commitments());
            return OwnedProductionDemand.exchangeSales(input, prepared.supplies().incoming(), prepared.supplies().timed(), quotes, labour);
        }
        /** A later mission reloads its own future rations; the first mission's
         * consumption receipt cannot satisfy a second use of the same owner. */
        ProductionCommitments following(TradeMarketPricing.Offer operation, long departure) {
            var workers = new TreeMap<String, Long>();
            var absences = new TreeMap<String, List<io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Absence>>();
            var schedule = SettlementDailySchedule.from(rules().residentLife());
            long from = Math.min(window.ticks(), departure);
            for (var entry : operation.requirements().crewBusyTicks().entrySet()) {
                long until = Math.min(window.ticks(), Math.addExact(from, entry.getValue()));
                workers.put(entry.getKey().value(), schedule.workTicksBetween(Math.addExact(tick, from), until - from));
                if (until > from) absences.put(entry.getKey().value(), List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Absence(from, until)));
            }
            long load = operation.requirements().consumption().map(use -> (long) use.quantity()).orElse(0L);
            long served = operation.requirements().crewBusyTicks().entrySet().stream().mapToLong(entry ->
                    HouseholdFoodDemand.breadConsumption(rules(), living.stream().filter(person -> person.id().equals(entry.getKey())).toList(), Math.addExact(tick, from))
                            .over(Math.min(window.ticks() - from, entry.getValue()))).sum();
            var inputs = load == 0 ? Map.<String, Long>of() : Map.of(FoodCatalog.BREAD, load);
            return new ProductionCommitments(inputs, workers, Set.of(), load == 0 ? Map.of() : Map.of(FoodCatalog.BREAD, from),
                    served == 0 || load == 0 ? Map.of() : Map.of(FoodCatalog.BREAD, Math.min(load, served)), Map.of(), inputs).away(absences);
        }
        SupplyPlanner.Plan sourceChoice(OwnedProductionDemand.Result projection) { return economy.production().map(SettlementProductionPlan::supply).orElse(projection.supply()); }
        OwnedProductionDemand.Result calculate(SourcingMarket market) { return calculate(market, List.of(), 0); }
        private OwnedProductionDemand.Result calculate(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget) {
            return calculate(market, exports, provisionTarget, OptionalLong.empty());
        }
        private OwnedProductionDemand.Result calculate(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables) {
            return calculate(market, exports, provisionTarget, portfolioReceivables, OwnedProductionDemand.Purpose.PORTFOLIO);
        }
        /** Physical requirements share the domestic solver's real stock and worker keys. */
        ProductionCommitments commitments(List<ResourceConsumptionCommitment> uses,
                List<TradeMarketPricing.Requirements> operations, long loadDeadline) {
            return commitments(uses, operations, loadDeadline, false);
        }
        ProductionCommitments commitments(List<ResourceConsumptionCommitment> uses,
                List<TradeMarketPricing.Requirements> operations, long loadDeadline, boolean committed) {
            var workers = new TreeMap<String, Long>(); var accounts = new HashSet<SubjectId>();
            var schedule = SettlementDailySchedule.from(rules().residentLife());
            long served = 0, urgentServed = 0;
            long urgentTicks = Math.min(window.ticks(), rules().goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks());
            for (var operation : operations) {
                var personal = new TreeMap<SubjectId, Long>();
                var actualPersonal = new TreeMap<SubjectId, Long>();
                for (var person : operation.crewBusyTicks().keySet()) {
                    long food = 0;
                    for (var account : ActorCarriedResources.accounts(stock.resources(), person)) {
                        int quantity = stock.resources().unclaimedQuantity(account.id(), home, FoodCatalog.BREAD);
                        if (quantity > 0) { accounts.add(account.id()); food += quantity; }
                    }
                    personal.put(person, food); actualPersonal.put(person, food);
                    long offset = committed ? 0 : Math.min(window.ticks(), loadDeadline);
                    long duration = Math.min(window.ticks() - offset, operation.crewBusyTicks().get(person));
                    workers.merge(person.value(), schedule.workTicksBetween(Math.addExact(tick, offset), duration), Math::max);
                }
                long shared = operation.sharedAccount().map(account -> {
                    if (!stock.resources().accounts().containsKey(account)) return 0L;
                    long quantity = stock.resources().unclaimedQuantity(account, home, FoodCatalog.BREAD);
                    if (quantity > 0) accounts.add(account);
                    return quantity;
                }).orElse(0L);
                // A receipt's historical loaded count prevents a second load;
                // current food comes only from actual personal/shared accounts.
                var receipt = operation.consumption().map(use -> stock.allocations().consumptions().get(use.consumer()))
                        .filter(value -> operation.consumption().orElseThrow().use().equals(value.use()));
                long remainingLoad = operation.consumption().map(use -> (long) use.quantity()
                        - receipt.map(ResourceConsumptionReceipt::covered).orElse(0)).orElse(0L);
                long personalBudget = remainingLoad;
                for (var load : operation.personalLoads().entrySet()) {
                    long loaded = receipt.stream().flatMap(value -> value.loadedAccounts().entrySet().stream())
                            .filter(entry -> Optional.ofNullable(stock.resources().accounts().get(entry.getKey()))
                                .filter(account -> account.custody() instanceof ResourceCustody.Actor actor && actor.actorId().equals(load.getKey())).isPresent())
                            .mapToLong(entry -> entry.getValue()).sum();
                    long additional = Math.min(personalBudget, Math.max(0, load.getValue() - loaded));
                    personal.merge(load.getKey(), additional, Math::addExact); personalBudget -= additional;
                }
                shared += personalBudget;
                // For a deferred departure only current stock can cover hunger
                // before the load deadline. New rations count after that date.
                long actualShared = operation.sharedAccount().filter(stock.resources().accounts()::containsKey)
                        .map(account -> (long) stock.resources().unclaimedQuantity(account, home, FoodCatalog.BREAD)).orElse(0L);
                long newShared = shared - actualShared;
                long actualSharedUrgent = actualShared, newSharedUrgent = newShared;
                for (var person : operation.crewBusyTicks().keySet().stream().sorted().toList()) {
                    var resident = living.stream().filter(value -> value.id().equals(person)).findFirst().orElseThrow();
                    var life = rules().residentLife(); var food = life.foods().require(FoodCatalog.BREAD);
                    int rate = resident.characteristics().effectiveMetabolismPermille(tick);
                    int satiety = activities.people().get(person).nutrition().accrueThrough(tick, life, rate).satietyUnits();
                    long duration = Math.min(window.ticks(), operation.crewBusyTicks().get(person));
                    long need = FoodConsumptionForecast.requiredFoodItems(duration, satiety, rate, food, life);
                    long nearNeed = Math.min(FoodConsumptionForecast.requiredFoodItems(Math.min(urgentTicks, duration), satiety, rate, food, life),
                            Math.ceilDiv(Math.max(0, life.mealTargetUnits() - satiety), food.nutritionPerItem()));
                    long ownActual = actualPersonal.getOrDefault(person, 0L);
                    long newOwn = personal.getOrDefault(person, 0L) - ownActual;
                    long afterLoad = loadDeadline == 0 ? need : HouseholdFoodDemand.breadConsumption(rules(), List.of(resident), tick)
                            .over(Math.min(duration, Math.max(0, window.ticks() - loadDeadline)));
                    long afterNearLoad = loadDeadline == 0 ? nearNeed : 0;
                    long ownCredit = Math.min(need, ownActual);
                    long sharedCredit = Math.min(actualShared, need - ownCredit); actualShared -= sharedCredit;
                    long newCredit = Math.min(Math.max(0, need - ownCredit - sharedCredit), Math.min(newOwn, afterLoad));
                    long newSharedCredit = Math.min(newShared, Math.min(Math.max(0, afterLoad - newCredit), Math.max(0, need - ownCredit - sharedCredit - newCredit)));
                    newShared -= newSharedCredit;
                    served += ownCredit + sharedCredit + newCredit + newSharedCredit;
                    long nearOwn = Math.min(nearNeed, ownActual);
                    long nearShared = Math.min(actualSharedUrgent, nearNeed - nearOwn); actualSharedUrgent -= nearShared;
                    long nearNew = Math.min(Math.max(0, nearNeed - nearOwn - nearShared), Math.min(newOwn, afterNearLoad));
                    long nearNewShared = Math.min(newSharedUrgent, Math.min(Math.max(0, afterNearLoad - nearNew), Math.max(0, nearNeed - nearOwn - nearShared - nearNew)));
                    newSharedUrgent -= nearNewShared;
                    urgentServed += nearOwn + nearShared + nearNew + nearNewShared;
                }
            }
            var base = ProductionCommitments.capture(stock, uses, workers); accounts.addAll(base.earmarkedAccounts());
            var deadlines = new TreeMap<String, Long>(); uses.forEach(use -> deadlines.merge(use.item(), loadDeadline, Math::min));
            var absence = new TreeMap<String, List<io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Absence>>();
            for (var operation : operations) operation.crewBusyTicks().forEach((person, duration) -> {
                long from = committed ? 0 : Math.min(window.ticks(), loadDeadline);
                long until = Math.min(window.ticks(), Math.addExact(from, duration));
                if (until > from) absence.put(person.value(), List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Absence(from, until)));
            });
            return new ProductionCommitments(base.inputs(), workers, accounts, deadlines,
                    served == 0 ? Map.of() : Map.of(FoodCatalog.BREAD, served),
                    urgentServed == 0 ? Map.of() : Map.of(FoodCatalog.BREAD, urgentServed), base.addedTargets()).away(absence);
        }
        record Prepared(HouseholdFoodDemand.Demand food, List<EquipmentDemand> initialNeeds,
                List<EquipmentDemand> weapons, List<SupplyPlanner.Process> sources, Map<String, Long> expenses,
                long fuel, long burn, boolean continuingTimber, Supplies supplies,
                Map<String, ProductionSourceCatalog.SourceUse> sourceUses, Map<String, ProductionSourceWitness> sourceWitnesses,
                List<EquipmentTimeline.Expansion> expansions, Optional<HouseholdFoodDemand.ReplenishmentRisk> foodRisk) {
            Prepared {
                initialNeeds = List.copyOf(initialNeeds); weapons = List.copyOf(weapons);
                sources = List.copyOf(sources); expenses = Map.copyOf(expenses); sourceUses = Map.copyOf(sourceUses); sourceWitnesses = Map.copyOf(sourceWitnesses); expansions = List.copyOf(expansions);
            }
            ProductionSourceCatalog.SourceUse sourceUse(OwnedProductionDemand.Result result) {
                var selected = result.chain().stream().map(value -> value.process()).collect(java.util.stream.Collectors.toSet());
                var use = ProductionSourceCatalog.SourceUse.NONE;
                for (var source : result.definition().orElseThrow().sources()) if (selected.contains(source.id())) {
                    var dependency = sourceUses.get(source.id());
                    use = use.plus(dependency == null ? ProductionSourceCatalog.SourceUse.all(selected) : dependency);
                }
                return use;
            }
        }
        /** Pure prefix over this exact captured input, including its real tick.
         * Market alternatives and route-read receipts remain outside it. */
        @Override public Prepared prepare() {
            var rules = rules();
            var food = HouseholdFoodDemand.calculate(rules, living, activities, stock, tick);
            var initialCrops = OwnedCropDemand.read(rules, food, Map.of());
            var cultivation = cultivationWorkload(initialCrops);
            var fields = cultivation.map(CultivationWorkload::equipmentNeeds).orElse(List.of());
            var wearCosts = EquipmentWearValuation.read(rules, stations.stream().map(ProductionStationOwnerState::station).distinct().toList());
            var expenses = new HashMap<String, Long>();
            var timber = forest.map(value -> timberCapacity(value, wearCosts)).orElseGet(() -> new OwnedForestrySupplyCapacity.Capacity(List.of(), Map.of(), Map.of()));
            var sources = new ArrayList<>(timber.processes()); expenses.putAll(timber.wearExpenses());
            var sourceUses = new HashMap<String, ProductionSourceCatalog.SourceUse>();
            var mineralWitnesses = new HashMap<String, ProductionSourceWitness>();
            // A virtual timber worker's itinerary can cross product kinds;
            // preserve the contributing domain, not just the final log species.
            sources.forEach(source -> sourceUses.put(source.id(), new ProductionSourceCatalog.SourceUse(Set.of(), true, false, Set.of())));
            mining.ifPresent(value -> {
                var capacity = mineralCapacity(value, wearCosts);
                sources.addAll(capacity.processes());
                expenses.putAll(capacity.wearExpenses()); mineralWitnesses.putAll(capacity.witnesses());
                var proposals = mineralOpportunities.stream().map(MiningSourceOpportunity::processId).collect(java.util.stream.Collectors.toSet());
                capacity.processes().forEach(source -> sourceUses.put(source.id(), new ProductionSourceCatalog.SourceUse(Set.of(), false, true,
                        proposals.contains(source.id()) ? Set.of(source.id()) : Set.of())));
            });
            var fieldSources = cultivationSources(cultivation);
            sources.addAll(fieldSources.processes());
            // Refined demand can admit a previously absent field capacity option.
            // Its source dependency must be known even when the initial pool had no usable holder.
            rules.fields().crops().forEach(crop -> sourceUses.put(FieldSupplyCapacity.processId(home, crop.kind()),
                    new ProductionSourceCatalog.SourceUse(Set.of(crop.kind()), false, false, Set.of())));
            long fuel = HouseholdFuelDemand.missingBurnTicks(rules, living, activities, stock, stations, stores, materialTransits, tick);
            long burn = rules.forestry().harvests().stream().mapToLong(profile -> rules.production().requireFuel(profile.outputItem()).burnTicks()).min().orElseThrow();
            boolean continuingTimber = food.breadTarget() > 0 && rules.production().require(BakeryRecipes.BREAD).requiresCombustion()
                    && stations.stream().anyMatch(station -> station.station().capability() == ProductionStationSpec.Capability.BAKING);
            var weapons = OwnedGuardEquipmentDemand.read(economy, security);
            var needs = new ArrayList<>(fields); needs.addAll(weapons);
            needs.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, Math.ceilDiv(fuel, burn), continuingTimber)).orElse(List.of()).stream()
                    .map(need -> continuingTimber ? need.supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY) : need).toList());
            var witnesses = new HashMap<String, ProductionSourceWitness>(timber.witnesses()); witnesses.putAll(mineralWitnesses);
            field.ifPresent(value -> witnesses.putAll(CultivationProductionRequests.witnesses(value, stock, fieldSources, tick)));
            var supplies = supplies();
            return new Prepared(food, needs, weapons, sources, expenses, fuel, burn, continuingTimber, supplies, sourceUses, witnesses,
                    fieldSources.expansions(), replenishmentRisk(food, supplies));
        }
        List<ResidentProfile> productiveWorkers() {
            return living.stream().filter(worker -> !mealBlocked.contains(worker.id())).toList();
        }
        private Optional<CultivationWorkload> cultivationWorkload(Map<ResourceSiteKind, Long> cropNeeds) {
            return field.map(value -> ProductionPlanningContinuation.prepared(new CultivationKey(this, cropNeeds),
                    () -> CultivationWorkload.assess(bootstrap, SettlementDailySchedule.from(rules().residentLife()),
                    value.fields(), home, productiveWorkers(), cropNeeds, economy.permissions(),
                    CultivationWorkload.receivingStores(rules(), home, stores), surveys)));
        }
        private FieldSupplyCapacity.Capacity cultivationSources(Optional<CultivationWorkload> cultivation) {
            if (field.isEmpty()) return FieldSupplyCapacity.Capacity.EMPTY;
            var crew = new LinkedHashMap<SubjectId, ResidentProfile>();
            cultivation.map(CultivationWorkload::potentialWorkers).orElse(List.of()).forEach(worker -> crew.put(worker.id(), worker));
            // Retained physical farmers are real productive candidates. Their
            // slower rate must enter the next quote instead of perpetually
            // comparing them with a faster hypothetical replacement crew.
            var active = field.orElseThrow().jobs().values().stream().filter(CultivationJob::retainsToolClaim)
                    .map(CultivationJob::actor).collect(java.util.stream.Collectors.toSet());
            productiveWorkers().stream().filter(worker -> active.contains(worker.id()) && worker.capability(HumanCapability.AGRICULTURE) > 0
                    && economy.permissions().permits(ResidentWorkKind.AGRICULTURE, worker.id())).forEach(worker -> crew.put(worker.id(), worker));
            var workers = List.copyOf(crew.values());
            if (workers.isEmpty()) return FieldSupplyCapacity.Capacity.EMPTY;
            var key = new FieldCapacityKey(this, workers.stream().map(ResidentProfile::id).toList());
            return ProductionPlanningContinuation.prepared(key, () -> {
                var tools = equipment.stream().filter(value -> !value.nativePending() && value.reservation()
                                .map(reservation -> reservation.operation().producer().kind() == CanonicalOwnerId.Kind.CULTIVATION
                                        && !mealBlocked.contains(reservation.activity().successor().actorId())).orElse(true))
                        .flatMap(value -> value.currentItem().stream())
                        .filter(item -> EquipmentSourceAccess.workPortAvailable(item, stations))
                        .filter(item -> item.custody() instanceof InventoryCustody.Actor
                                || item.custody() instanceof InventoryCustody.ContainerSlot slot && stores.stream().anyMatch(store -> store.id().equals(slot.containerId()))
                                    && Optional.ofNullable(stock.sources().containers().get(slot.containerId())).filter(ResourceStockSource::available).isPresent())
                        .toList();
                var owner = field.orElseThrow();
                var occupied = owner.jobs().values().stream()
                        .flatMap(job -> job.work().flatMap(work -> owner.fields().cycle(job.site()).layout()
                                .cell(work.target().cellId())).stream())
                        .map(cell -> cell.crop()).collect(java.util.stream.Collectors.toSet());
                return FieldSupplyCapacity.quote(bootstrap, home, CultivationProductionRequests.forecastFields(owner, stock), workers,
                        CultivationProductionRequests.forecastTools(owner, tools),
                        CultivationWorkload.receivingStores(rules(), home, stores), Map.of(), window(), surveys, OptionalLong.of(tick), occupied);
            });
        }
        private record FieldCapacityKey(Input captured, List<SubjectId> workers)
                implements ProductionPlanningContinuation.ValueKey<FieldSupplyCapacity.Capacity> {
            FieldCapacityKey { workers = List.copyOf(workers); }
            @Override public int hashCode() { return 31 * System.identityHashCode(captured) + workers.hashCode(); }
            @Override public boolean equals(Object other) {
                return other instanceof FieldCapacityKey key && captured == key.captured && workers.equals(key.workers);
            }
        }
        private record CultivationKey(Input captured, Map<ResourceSiteKind, Long> needs)
                implements ProductionPlanningContinuation.ValueKey<CultivationWorkload> {
            CultivationKey { needs = Map.copyOf(needs); }
            @Override public int hashCode() { return 31 * System.identityHashCode(captured) + needs.hashCode(); }
            @Override public boolean equals(Object other) {
                return other instanceof CultivationKey key && captured == key.captured && needs.equals(key.needs);
            }
        }
        private OwnedProductionDemand.Result calculate(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables,
                OwnedProductionDemand.Purpose purpose) {
            var dated = forMarket(market);
            return dated.calculateFixed(market, exports, provisionTarget, portfolioReceivables, purpose, ProductionCommitments.NONE);
        }
        private OwnedProductionDemand.Result calculateFixed(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables, OwnedProductionDemand.Purpose purpose, ProductionCommitments commitments) {
            return calculateFixed(market, exports, provisionTarget, portfolioReceivables, purpose, commitments, OwnedProductionDemand.TimedSupply.EMPTY);
        }
        private OwnedProductionDemand.Result calculateFixed(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables, OwnedProductionDemand.Purpose purpose, ProductionCommitments commitments,
                OwnedProductionDemand.TimedSupply conditional) {
            return fixedPlan(market, exports, provisionTarget, portfolioReceivables, purpose, commitments, conditional, false);
        }
        private OwnedProductionDemand.Result prepareComparisonFixed(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables, OwnedProductionDemand.Purpose purpose, ProductionCommitments commitments) {
            // Source-production exports still need their dated production extension.
            return fixedPlan(market, exports, provisionTarget, portfolioReceivables, purpose, commitments,
                    OwnedProductionDemand.TimedSupply.EMPTY, exports.isEmpty());
        }
        private OwnedProductionDemand.Result fixedPlan(SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, long provisionTarget, OptionalLong portfolioReceivables, OwnedProductionDemand.Purpose purpose, ProductionCommitments commitments,
                OwnedProductionDemand.TimedSupply conditional, boolean comparisonFrame) {
            return ProductionPlanningContinuation.prepared(new FixedPlanKey(this, market, List.copyOf(exports), provisionTarget,
                    portfolioReceivables, purpose, commitments, conditional, comparisonFrame), () ->
                    calculatePrepared(market, exports, provisionTarget, portfolioReceivables, purpose, commitments, conditional, comparisonFrame));
        }
        private record FixedPlanKey(Input captured, SourcingMarket market, List<TradeMarketPricing.ProspectiveExport> exports,
                long provisions, OptionalLong receivables,
                OwnedProductionDemand.Purpose purpose, ProductionCommitments commitments, OwnedProductionDemand.TimedSupply conditional, boolean comparisonFrame)
                implements ProductionPlanningContinuation.ValueKey<OwnedProductionDemand.Result> {
            @Override public int hashCode() { return 31 * System.identityHashCode(captured) + Objects.hash(market, exports, provisions, receivables, purpose, commitments, conditional, comparisonFrame); }
            @Override public boolean equals(Object other) { return other instanceof FixedPlanKey key && captured == key.captured
                    && provisions == key.provisions && market.equals(key.market) && exports.equals(key.exports) && receivables.equals(key.receivables)
                    && purpose == key.purpose && commitments.equals(key.commitments) && conditional.equals(key.conditional) && comparisonFrame == key.comparisonFrame; }
        }
        private OwnedProductionDemand.Result calculatePrepared(SourcingMarket market, List<TradeMarketPricing.ProspectiveExport> exports,
                long provisionTarget, OptionalLong portfolioReceivables,
                OwnedProductionDemand.Purpose purpose, ProductionCommitments commitments, OwnedProductionDemand.TimedSupply conditional, boolean comparisonFrame) {
            var rules = rules();
            var prepared = ProductionPlanningContinuation.prepared(this);
            var food = prepared.food(); var needs = prepared.initialNeeds();
            var weapons = prepared.weapons(); var sources = prepared.sources(); var expenses = prepared.expenses();
            long fuel = prepared.fuel(), burn = prepared.burn(); boolean continuingTimber = prepared.continuingTimber();
            // Supply and labour compete over the same window. The shorter
            // replenishment reserve alone is not this window's consumption.
            // Provisioning is a separate one-time root, added exactly once.
            long breadTarget = breadTarget(food, provisionTarget);
            var result = plan(prepared, prepared.sourceWitnesses(), prepared.expansions(), breadTarget, needs, sources, expenses, market, exports, portfolioReceivables, purpose, commitments, conditional, comparisonFrame);
            var cropNeeds = OwnedCropDemand.read(rules, food, result.rawShortfalls(), result.supply());
            var refinedCultivation = cultivationWorkload(cropNeeds);
            var fields = refinedCultivation.map(CultivationWorkload::equipmentNeeds).orElse(List.of());
            var fieldIds = rules.fields().crops().stream().map(crop -> FieldSupplyCapacity.processId(home, crop.kind()))
                    .collect(java.util.stream.Collectors.toSet());
            var refinedSources = new ArrayList<>(sources.stream().filter(source -> !fieldIds.contains(source.id())).toList());
            var refinedFields = cultivationSources(refinedCultivation);
            refinedSources.addAll(refinedFields.processes());
            var refinedWitnesses = new HashMap<>(prepared.sourceWitnesses());
            fieldIds.forEach(refinedWitnesses::remove);
            field.ifPresent(value -> refinedWitnesses.putAll(CultivationProductionRequests.witnesses(value, stock, refinedFields, tick)));
            long logs = Math.max(Math.ceilDiv(fuel, burn), timberMissing(result));
            var withTimber = new ArrayList<>(fields); withTimber.addAll(weapons);
            withTimber.addAll(forest.map(value -> OwnedForestryEquipmentDemand.read(rules, value, living, logs, continuingTimber)).orElse(List.of()).stream()
                    .map(need -> continuingTimber ? need.supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY) : need).toList());
            withTimber.addAll(mining.map(value -> OwnedMiningEquipmentDemand.read(rules, value, living, result.rawShortfalls())).orElse(List.of()));
            if (withTimber.equals(needs) && refinedSources.equals(sources) && refinedFields.expansions().equals(prepared.expansions())) return result;
            try { return plan(prepared, refinedWitnesses, refinedFields.expansions(), breadTarget, withTimber, refinedSources, expenses, market, exports, portfolioReceivables, purpose, commitments, conditional, comparisonFrame); }
            catch (ProductionPlanningIncomplete incomplete) {
                // Additional tool demand refines the already feasible plan; a
                // terminal search timeout cannot revoke that plan. Source wear
                // and actual equipment still bound its original capacities.
                return result.withPendingAssessment("EQUIPMENT_REFINEMENT");
            }
        }
        long timberMissing(OwnedProductionDemand.Result result) {
            var rules = rules();
            return rules.forestry().harvests().stream().mapToLong(profile -> result.rawShortfalls().getOrDefault(profile.outputItem(), 0L)).sum();
        }
        private OwnedProductionDemand.Result plan(Prepared prepared, Map<String, ProductionSourceWitness> witnesses,
                List<EquipmentTimeline.Expansion> expansions, long breadTarget, List<EquipmentDemand> needs, List<SupplyPlanner.Process> sources, Map<String, Long> expenses,
            SourcingMarket market,
                List<TradeMarketPricing.ProspectiveExport> exports, OptionalLong portfolioReceivables, OwnedProductionDemand.Purpose purpose, ProductionCommitments commitments,
                OwnedProductionDemand.TimedSupply conditional, boolean comparisonFrame) {
            var rules = rules();
            var input = new OwnedProductionDemand.Input(rules, home, stock, stores, needs, equipment, activities, stations,
                    living, consumableTargets(breadTarget), sources, tick, window(), expenses, planningCommitments(commitments)).withSourceWitnesses(witnesses).withExpansions(expansions)
                    .withNearTermNeeds(nearTermNeeds(prepared));
            var supplies = prepared.supplies(); var undated = supplies.incoming(); var timber = supplies.timed();
            if (!conditional.allArrivals().isEmpty()) {
                // These are explicit prospective paid supplies. They are not
                // already-owned cargo and never enter an actual stock ledger.
                var purchases = new TreeMap<>(timber.purchases());
                conditional.allArrivals().forEach((item, lots) -> {
                    var combined = new ArrayList<>(purchases.getOrDefault(item, List.of())); combined.addAll(lots); purchases.put(item, List.copyOf(combined));
                });
                timber = new OwnedProductionDemand.TimedSupply(timber.accounts(), timber.arrivals(), purchases, timber.haul());
            }
            if (comparisonFrame) return OwnedProductionDemand.prepareComparison(input, market, undated, timber);
            if (purpose == OwnedProductionDemand.Purpose.DOMESTIC)
                return OwnedProductionDemand.calculateDomestic(input, market, undated, timber, exports);
            if (portfolioReceivables.isPresent())
                return OwnedProductionDemand.calculatePortfolio(input, market, undated, timber, exports, portfolioReceivables.getAsLong());
            return OwnedProductionDemand.calculate(input, market, undated, timber, exports);
        }
        private record Supplies(Map<String, Long> incoming, OwnedProductionDemand.TimedSupply timed) { }
        private static LocalHaul.Point point(SurfaceAnchor anchor) {
            var p = anchor.support();
            return new LocalHaul.Point(p.x(), p.y(), p.z());
        }

        private Optional<MiningJob.Handoff> miningHandoff(MiningJob job, ResidentProfile worker, ActorBodyOwnerState body, double speed) {
            var output = new HashSet<String>();
            var cargo = stock.resources().accounts().get(job.cargoAccount());
            if (cargo != null) cargo.lotQuantities().keySet().stream().map(stock.resources().lots()::get)
                    .map(ResourceLot::itemKind).forEach(output::add);
            boolean cutting = switch (job.phase()) {
                case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL, TO_FACE, WORK, EFFECT, ACKNOWLEDGE -> true;
                default -> false;
            };
            if (cutting) job.work().ifPresent(work -> work.extraction().output().forEach(value -> output.add(value.itemKind())));
            if (output.size() > 1) return Optional.empty();
            var receivers = output.stream().findFirst().map(this::storageContacts).orElse(List.of());
            var remaining = OptionalLong.empty();
            if (job.work().isPresent()) {
                var work = job.work().orElseThrow();
                var progress = work.progress();
                long unpaid = progress.requiredMilliWork() - progress.completedAt(Math.max(tick, progress.evaluatedAtTick()));
                int rate = progress.ratePermille();
                if (rate == 0 && unpaid > 0) {
                    var tool = equipment.stream().filter(value -> value.owner().equals(job.toolClaim().target()) && !value.nativePending())
                            .flatMap(value -> value.currentItem().stream()).findFirst().orElse(null);
                    if (tool != null) {
                        var definition = rules().workCatalog().require(work.extraction().definition().before().kind(), WorkOperation.EXTRACT);
                        rate = io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate.speedPermille(
                                ResidentWorkStatistics.speedPermille(worker, definition, rules().workCatalog()), rules().tools(), tool,
                                work.extraction().definition().toolRequirement());
                    }
                }
                if (unpaid == 0 || rate > 0) remaining = OptionalLong.of(unpaid == 0 ? 0 : Math.ceilDiv(unpaid, rate));
            }
            return job.forecastHandoff(body.body().location().supportingSurface(), body.travel(), tick, speed, remaining, !output.isEmpty(), receivers,
                    SettlementDailySchedule.from(rules().residentLife()));
        }

        private Optional<LocalHaul> localHaul() {
            if (sourceBodies.isEmpty() || stations.isEmpty()) return Optional.empty();
            var depot = stores.stream().filter(c -> c.ownerId().equals(home)).flatMap(c -> c.storage().stream())
                    .filter(s -> s.role() == ResourceStorageRole.WAREHOUSE).map(s -> s.endpoint().station())
                    .findFirst().orElse(null);
            if (depot == null) return Optional.empty();
            var endpoints = new TreeMap<String, LocalHaul.Point>();
            stations.forEach(state -> endpoints.put(state.station().id().value(), point(state.station().workerStation())));
            var lots = new TreeMap<String, List<LocalHaul.Lot>>();
            for (String item : OwnedStockAvailability.stored(stock, stores).keySet()) {
                var sources = OwnedStockAvailability.withdrawable(bootstrap, home, stock.resources(), stores, item, true);
                lots.put(item, sources.stream().sorted(Comparator.comparing(ResourceStorageSelection.Source::accountId))
                        .map(s -> new LocalHaul.Lot(s.accountId().value(), point(s.contact()), s.quantity())).toList());
            }
            var loads = new TreeMap<String, Integer>();
            rules().goodsTrade().supplyPlanning().commodities().keySet().forEach(item -> loads.put(item, 64));
            lots.keySet().forEach(item -> loads.put(item, 64));
            var couriers = new TreeMap<String, LocalHaul.Courier>();
            var busyUntil = new TreeMap<String, Long>();
            var occupations = new TreeMap<String, LocalHaul.SourceOccupation>();
            var inbound = new ArrayList<LocalHaul.Inbound>();
            long work = io.farfrontier.palemirror.frontier.v3.model.supply.LabourCalendar.flexibleBudget(
                    SettlementDailySchedule.from(rules().residentLife()), window.ticks());
            for (var worker : living) {
                var member = activities.people().get(worker.id());
                if (member != null) member.meal().ifPresent(meal -> {
                    long duration = rules().residentLife().routines().eatingTicks();
                    long remaining = meal.activity().phase() == ResidentMeal.Phase.CONSUME
                            && meal.stage() == SettlementActivityState.Stage.ACTIVE ? Math.max(1, meal.phaseAt() + duration - tick) : window.ticks();
                    busyUntil.put(worker.id().value(), remaining);
                });
                if (mealBlocked.contains(worker.id())) busyUntil.putIfAbsent(worker.id().value(), window.ticks());
                var body = sourceBodies.get(worker.id());
                if (body == null || worker.capability(HumanCapability.LOGISTICS) <= 0) continue;
                var position = body.body().location().supportingSurface();
                double speed = ResidentWalkingPace.read(rules(), worker,
                        io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode.WALK).blocksPerTick();
                long delay = busyUntil.getOrDefault(worker.id().value(), 0L);
                var job = mealBlocked.contains(worker.id()) ? null : courierJobs.get(worker.id());
                if (job != null) {
                    delay = job.forecastRemainingTicks(body, tick, speed);
                    if (job.phase() != LogisticsJob.Phase.RELEASING)
                        position = job.pendingPickup() ? job.cargo().destination() : job.target();
                }
                if (job != null && (job.phase() == LogisticsJob.Phase.TO_DESTINATION || job.phase() == LogisticsJob.Phase.PLACE)
                        && job.cargo() instanceof LogisticsJob.Materials materials
                        && job.economicUse().filter(stock.allocations()::retainsDelivery).isPresent()) {
                    var transit = new ProductionMaterialTransit(job.admission().successor(), materials.trip().place());
                    var portion = transit.portion();
                    long held = transit.heldQuantity(stock.resources(), home);
                    if (held == portion.quantity()) for (var state : stations) {
                        if (!state.owner().equals(job.requester())) continue;
                        var station = state.station();
                        boolean fuel = station.fuelSlot().isPresent() && portion.destinationCustody().equals(station.custody(ActorContainerItemOrder.StationPort.FUEL));
                        if (!fuel && !portion.destinationCustody().equals(station.custody(ActorContainerItemOrder.StationPort.INPUT))) continue;
                        inbound.add(new LocalHaul.Inbound(portion.sourceAccountId().value(), portion.itemKind(), held, station.id().value(), fuel, delay));
                    }
                }
                if (job == null && !mealBlocked.contains(worker.id())) {
                    var miningJob = mining.map(value -> value.jobs().get(worker.id())).orElse(null);
                    if (miningJob != null) {
                        var handoff = miningHandoff(miningJob, worker, body, speed);
                        String process = miningJob.work().flatMap(MiningJob.Work::sourceUse).map(SourceProductionRequest.Use::process)
                                .orElse(miningJob.id().value());
                        long release = handoff.map(MiningJob.Handoff::afterTicks).orElse(window.ticks());
                        occupations.put(worker.id().value(), new LocalHaul.SourceOccupation(process, Math.max(1, release), handoff.isPresent()));
                        if (handoff.isPresent()) position = handoff.orElseThrow().position();
                    }
                }
                if (delay > 0) busyUntil.merge(worker.id().value(), delay, Math::max);
                couriers.put(worker.id().value(), new LocalHaul.Courier(point(position), delay, speed, Math.max(0, work - delay)));
            }
            return Optional.of(new LocalHaul(point(depot), endpoints, lots, couriers, loads, busyUntil, inbound, occupations));
        }

        private Supplies supplies() {
            var timber = retainedTimber().deliveries();
            var undated = incoming;
            if (!shipment.quantities().isEmpty()) {
                var accounts = new HashSet<>(timber.accounts());
                accounts.addAll(shipment.cargoAccounts());
                var arrivals = new HashMap<>(timber.arrivals());
                if (shipment.expectedAt().isPresent()) {
                    long delay = shipment.expectedAt().getAsLong() - tick;
                    shipment.quantities().forEach((item, count) -> {
                        var entries = new ArrayList<>(arrivals.getOrDefault(item, List.of()));
                        entries.add(new SupplyPlanner.Arrival(count, delay));
                        arrivals.put(item, entries);
                    });
                } else undated = anticipatedPurchases();
                timber = new OwnedProductionDemand.TimedSupply(accounts, arrivals);
            }
            return new Supplies(undated, new OwnedProductionDemand.TimedSupply(timber.accounts(), timber.arrivals(), timber.purchases(), localHaul()));
        }
        private Optional<HouseholdFoodDemand.ReplenishmentRisk> replenishmentRisk(HouseholdFoodDemand.Demand food, Supplies supplies) {
            // A dated replenishment requirement needs the same real logistics
            // facts in every comparison alternative. In their absence only
            // the existing immediate metabolic service is justified.
            if (supplies.timed().haul().isEmpty()) return Optional.empty();
            var recipe = rules().production().require(BakeryRecipes.BREAD);
            long lead = Math.max(rules().goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks(),
                    rules().workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits() / recipe.product().quantity());
            var pantries = stores.stream().filter(store -> ResourceStorageSelection.permitsWithdrawal(store, home,
                    Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                    .filter(store -> Optional.ofNullable(stock.sources().containers().get(store.id())).map(ResourceStockSource::available).orElse(false))
                    .map(ContainerRecord::id).collect(java.util.stream.Collectors.toSet());
            long ready = stock.resources().accounts().values().stream()
                    .filter(account -> account.custody() instanceof ResourceCustody.Container container
                            && container.section().equals(ContainerSectionId.STOCK) && pantries.contains(container.containerId()))
                    .mapToLong(account -> stock.resources().unclaimedQuantity(account.id(), home, FoodCatalog.BREAD)).sum();
            var mealClaims = activities.people().values().stream().flatMap(person -> person.meal().stream())
                    .filter(meal -> meal.stage() == SettlementActivityState.Stage.ACTIVE)
                    .map(meal -> meal.activity().claimId()).collect(java.util.stream.Collectors.toSet());
            long assigned = stock.resources().claims().values().stream().filter(claim -> claim.economicOwnerId().equals(home)
                    && claim.itemKind().equals(FoodCatalog.BREAD) && claim.purpose() == ClaimPurpose.RESIDENT_MEAL
                    && mealClaims.contains(claim.id())).mapToLong(ClaimAllocation::quantity).sum();
            var receipts = new TreeMap<Long, Long>();
            var supplied = supplies.timed();
            supplied.arrivals().getOrDefault(FoodCatalog.BREAD, List.of()).stream()
                    .filter(arrival -> arrival.afterTicks() <= lead)
                    .forEach(arrival -> receipts.merge(arrival.afterTicks(), arrival.quantity(), Math::addExact));
            var counted = new HashSet<>(supplied.accounts());
            for (var entry : courierJobs.entrySet()) {
                var job = entry.getValue();
                if (job.phase() != LogisticsJob.Phase.TO_DESTINATION && job.phase() != LogisticsJob.Phase.PLACE
                        || !(job.cargo() instanceof LogisticsJob.Materials material)) continue;
                var transit = new ProductionMaterialTransit(job.admission().successor(), material.trip().place());
                var portion = transit.portion();
                if (!portion.itemKind().equals(FoodCatalog.BREAD)
                        || !(portion.destinationCustody() instanceof ResourceCustody.Container container)
                        || !pantries.contains(container.containerId()) || !container.section().equals(ContainerSectionId.STOCK)
                        || !counted.add(portion.sourceAccountId())) continue;
                var courier = supplied.haul().orElseThrow().couriers().get(entry.getKey().value());
                if (courier == null || courier.freeAt() > lead) continue;
                long held = transit.heldQuantity(stock.resources(), home);
                if (held > 0) receipts.merge(courier.freeAt(), held, Math::addExact);
            }
            long output = stock.resources().accounts().values().stream()
                    .filter(account -> account.custody() instanceof ResourceCustody.Container container && container.section().equals(ContainerSectionId.OUTPUT))
                    .flatMap(account -> account.lotQuantities().entrySet().stream())
                    .filter(entry -> {
                        var lot = stock.resources().lots().get(entry.getKey());
                        return lot.economicOwnerId().equals(home) && lot.itemKind().equals(FoodCatalog.BREAD);
                    }).mapToLong(Map.Entry::getValue).sum();
            return Optional.of(HouseholdFoodDemand.risk(food, HouseholdFoodDemand.breadConsumption(rules(), living, tick),
                    ready, assigned, output, receipts, lead));
        }
        private Map<String, ProductionRequirement> nearTermNeeds(Prepared prepared) {
            return prepared.foodRisk().filter(risk -> risk.minimumBalance() < 0 && risk.required() > 0)
                    .map(risk -> Map.of(FoodCatalog.BREAD, new ProductionRequirement(risk.required(), risk.horizon()))).orElse(Map.of());
        }
        private long breadTarget(HouseholdFoodDemand.Demand food, long provisions) {
            long continuing = Math.addExact(food.breadImmediate(), HouseholdFoodDemand.breadConsumption(rules(), living, tick).over(window().ticks()));
            // Restore the current replenishment target and retain the policy's
            // protected safety stock after the forecast's dated consumption.
            return Math.addExact(Math.max(food.breadTarget(), Math.addExact(continuing, food.breadSafety())), provisions);
        }
        private Map<String, Long> consumableTargets(long bread) {
            return Map.of(FoodCatalog.BREAD, bread,
                    rules().clinical().bandage(), OwnedClinicalDemand.bandages(rules().clinical(), clinical, living, stock),
                    GuardAmmunition.ARROW, OwnedGuardAmmunitionDemand.read(rules(), economy, security).target());
        }
        private OwnedProductionDemand.Execution projectExecution(OwnedProductionDemand.Result decision, long provisions, ProductionCommitments commitments,
                Map<String, Long> remainingBatches) {
            var dated = withWindow(new SupplyPlanningWindow(resultHorizon(decision)));
            if (dated != this) return dated.projectExecution(decision, provisions, commitments, remainingBatches);
            var definition = decision.definition().orElseThrow(() -> new IllegalArgumentException("execution proposal has no compiled definition"));
            var food = HouseholdFoodDemand.calculate(rules(), living, activities, stock, tick);
            var current = new OwnedProductionDemand.Input(rules(), home, stock, stores, decision.equipmentNeeds(), equipment, activities,
                    stations, living, consumableTargets(breadTarget(food, provisions)), definition.sources(), tick, window(), definition.sourceExpenses(),
                        planningCommitments(commitments)).withSourcePursuits(sourcePursuits).withMaterialTransits(materialTransits);
            var supplies = supplies();
            var sourceRemainder = forest.map(value -> TimberProductionRequests.constrain(definition.sourceRequests(), stock, value, remainingBatches))
                    .orElse(remainingBatches);
            var remainingSources = field.map(value -> CultivationProductionRequests.constrain(definition.sourceRequests(), stock, value, sourceRemainder))
                    .orElse(sourceRemainder);
            var mineralRemainder = mining.map(value -> MiningProductionRequests.constrain(definition.sourceRequests(), stock, value, remainingSources)).orElse(remainingSources);
            return OwnedProductionDemand.projectExecution(current, decision, supplies.incoming(), supplies.timed(), mineralRemainder);
        }
        private OwnedMiningWork.Capacity mineralCapacity(ExtractionOwnerState input, Map<String, Long> wearCosts) {
            var labour = new TreeMap<String, Long>();
            // Mining demand itself can create the staffing mandate. Current
            // authorizations apply only to worker admission.
            Long workBudget = null;
            for (var worker : productiveWorkers()) if (worker.capability(HumanCapability.EXTRACTION) > 0) {
                if (workBudget == null) workBudget = workTicks();
                labour.put(worker.id().value(), workBudget);
            }
            var workers = living.stream().filter(worker -> labour.containsKey(worker.id().value())).map(ResidentProfile::id)
                    .collect(java.util.stream.Collectors.toSet());
            var tools = equipment.stream().filter(value -> !value.nativePending())
                    .filter(value -> value.reservation().map(reservation -> reservation.operation().producer().equals(input.owner())).orElse(true))
                    .flatMap(value -> value.currentItem().stream())
                    .filter(item -> EquipmentSourceAccess.workPortAvailable(item, stations))
                    .filter(item -> item.economicOwnerId().equals(home))
                    .filter(item -> item.custody() instanceof InventoryCustody.Actor actor && workers.contains(actor.actorId())
                            || item.custody() instanceof InventoryCustody.ContainerSlot slot && Optional.ofNullable(stock.sources().containers().get(slot.containerId()))
                                    .filter(ResourceStockSource::available).isPresent()).toList();
            var origin = FrontierWorldStateSupport.settlement(bootstrap, home).anchor();
            var travel = OwnedMiningWork.travelEstimate(rules(), home, origin, stock, stores);
            java.util.function.ToLongFunction<ToolRequirement> wear = requirement ->
                    rules().tools().definitions().values().stream().filter(tool -> tool.supports(requirement))
                    .filter(tool -> wearCosts.containsKey(tool.itemKind()))
                    .mapToLong(tool -> wearCosts.get(tool.itemKind())).min().orElse(0);
            var profiles = living.stream().filter(worker -> labour.containsKey(worker.id().value())).toList();
            tools = MiningProductionRequests.forecastTools(input, tools);
            var projected = MiningProductionRequests.forecastSources(input, stock);
            var known = OwnedMiningWork.planningCapacity(rules(), projected, labour, travel, wear, tools, profiles, tick);
            var processes = new ArrayList<>(known.processes()); var expenses = new HashMap<>(known.wearExpenses());
            var witnesses = new HashMap<>(known.witnesses());
            for (var opportunity : mineralOpportunities) {
                var candidate = OwnedMiningWork.opportunityCapacity(rules(), projected, opportunity, labour, travel, wear, tools, profiles, tick);
                processes.addAll(candidate.processes()); expenses.putAll(candidate.wearExpenses()); witnesses.putAll(candidate.witnesses());
            }
            return new OwnedMiningWork.Capacity(processes, expenses, witnesses);
        }

        private List<BlockPosition> storageContacts(String item) {
            return FrontierV3OwnedManufacturing.storageContacts(home, stores, stock, item);
        }

        Map<SubjectId, String> sourceWorkerBasis() {
            var occupied = new HashMap<SubjectId, String>();
            field.ifPresent(value -> value.jobs().keySet().forEach(actor -> occupied.put(actor, "cultivation")));
            mining.ifPresent(value -> value.jobs().forEach((actor, job) -> occupied.put(actor,
                    job.id().value() + "/" + job.work().flatMap(MiningJob.Work::sourceUse).map(SourceProductionRequest.Use::process).orElse(""))));
            mealBlocked.forEach(actor -> occupied.put(actor, "meal"));
            return Map.copyOf(occupied);
        }
        private OwnedForestrySupplyCapacity.Capacity timberCapacity(ForestryOwnerState forest, Map<String, Long> wearCosts) {
            var rules = rules();
            var tools = equipment.stream().filter(value -> !value.nativePending())
                    .filter(value -> value.reservation().map(reservation -> reservation.operation().producer().equals(forest.owner())).orElse(true))
                    .flatMap(value -> value.currentItem().stream())
                    .filter(item -> EquipmentSourceAccess.workPortAvailable(item, stations))
                    .filter(item -> item.custody() instanceof InventoryCustody.Actor
                            || item.custody() instanceof InventoryCustody.ContainerSlot slot && Optional.ofNullable(stock.sources().containers().get(slot.containerId()))
                                    .filter(ResourceStockSource::available).isPresent())
                    .filter(item -> rules.tools().serviceable(item, rules.forestry().tool())).toList();
            var receivers = new HashMap<String, List<BlockPosition>>();
            for (var harvest : rules.forestry().harvests()) receivers.put(harvest.outputItem(), storageContacts(harvest.outputItem()));
            var occupiedElsewhere = sourceWorkerBasis().keySet();
            var capacity = OwnedForestrySupplyCapacity.planningCapacity(rules, forest, FrontierWorldStateSupport.settlement(bootstrap, home).anchor(),
                    productiveWorkers(), tools, receivers, window(), tick, wearCosts, retainedTimber().visits(), occupiedElsewhere);
            return capacity;
        }
        Optional<CanonicalProduction> canonicalProduction() {
            return economy.production().filter(plan -> economy.productionAdmitted() == plan.sequence()
                    && stock.allocations().plan().filter(plan::equals).isPresent())
                    .map(plan -> new CanonicalProduction(this, plan));
        }
        Optional<ProductionRemainder> canonicalRemainder() {
            return canonicalProduction().flatMap(CanonicalProduction::remainder);
        }
        private ProductionCommitments planningCommitments(ProductionCommitments proposed) {
            var physical = retainedTimber().commitments();
            if (!physical.compatibleWith(proposed)) throw new ProductionPlanningIncomplete(ProductionPlanningIncomplete.Reason.NO_WITNESS, "CREW_ALREADY_COMMITTED");
            return proposed.withRetainedWork(physical.retainedWork());
        }
        private record RetainedTimberKey(Input input) implements ProductionPlanningContinuation.ValueKey<ForestrySupplyContinuation.Snapshot> {
            @Override public boolean equals(Object other) { return other instanceof RetainedTimberKey key && input == key.input; }
            @Override public int hashCode() { return System.identityHashCode(input); }
        }
        private ForestrySupplyContinuation.Snapshot retainedTimber() {
            return ProductionPlanningContinuation.prepared(new RetainedTimberKey(this), () -> {
                if (forest.isEmpty()) return ForestrySupplyContinuation.Snapshot.EMPTY;
                var trees = forest.orElseThrow();
                var tools = equipment.stream().filter(value -> !value.nativePending())
                        .filter(value -> value.reservation().map(reservation -> reservation.operation().producer().equals(trees.owner())).orElse(true))
                        .flatMap(value -> value.currentItem().stream())
                        .filter(item -> EquipmentSourceAccess.workPortAvailable(item, stations)).toList();
                var receivers = new HashMap<String, List<BlockPosition>>();
                for (var harvest : rules().forestry().harvests()) receivers.put(harvest.outputItem(), storageContacts(harvest.outputItem()));
                var availableBodies = new HashMap<>(sourceBodies); mealBlocked.forEach(availableBodies::remove);
                return ForestrySupplyContinuation.capture(rules(), trees, stock, productiveWorkers(), tools, availableBodies, receivers, tick);
            });
        }

    }
    static Set<SubjectId> mealObligations(SettlementActivityState activities, Map<SubjectId, ResidentAuthorityState> authorities) {
        var blocked = new HashSet<SubjectId>();
        if (activities != null) activities.people().forEach((actor, person) -> { if (person.meal().isPresent()) blocked.add(actor); });
        authorities.forEach((actor, authority) -> {
            if (authority.current().filter(grant -> grant.execution().activityKind() == ActorActivityKind.MEAL).isPresent()
                    || authority.pending().filter(value -> value.change() instanceof ResidentAuthorityChange.Acquire acquire
                            && acquire.activity().kind() == ActorActivityKind.MEAL).isPresent()) blocked.add(actor);
        });
        return Set.copyOf(blocked);
    }
    static Input capture(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings, SubjectId home, ResourceStockState stock,
            List<ContainerRecord> stores, SettlementActivityState activities, List<ProductionStationOwnerState> stations, List<ResidentProfile> living, long tick,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents) {
        var bodies = new HashMap<SubjectId, ActorBodyOwnerState>();
        var authorities = new HashMap<SubjectId, ResidentAuthorityState>();
        for (var worker : living) {
            var resident = residents.get(worker.id());
            if (resident == null) continue;
            resident.bodyView().ifPresent(view -> bodies.put(worker.id(), view.state()));
            resident.authorityView().ifPresent(view -> authorities.put(worker.id(), view.state()));
        }
        var blocked = mealObligations(activities, authorities);
        var pursuits = bindings.sourcePursuits(home, tick).stream().map(value -> value.execution().filter(execution -> blocked.contains(execution.actorId())).isPresent()
                ? new SourceProductionPursuit(value.source(), value.quantity(), value.execution(), value.actualUse(), value.preparation(), "SUSPENDED_MEAL") : value).toList();
        var courier = bindings.logistics().get(home);
        var trade = bindings.trades().get(home).state();
        var shipment = trade.flatMap(TradeOwnerState::group).flatMap(order -> bindings.transports()
                .get(order.proposal().controller().subject()).state()).flatMap(TransportOwnerState::job);
        return new Input(bootstrap, home, stock, stores, bindings.homeEquipment(home).stream().flatMap(value -> value.state().stream()).toList(), activities, stations, living, bindings.clinicals().get(home).state().orElseThrow(),
                bindings.economies().get(home).state().orElseThrow(), bindings.homes().get(home).view().orElseThrow().state(),
                Optional.ofNullable(bindings.cultivations().get(home)).flatMap(FrontierV3SecurityOwners.CultivationHandle::state),
                Optional.ofNullable(bindings.forestries().get(home)).flatMap(FrontierV3SecurityOwners.ForestryHandle::state),
                Optional.ofNullable(bindings.extractions().get(home)).flatMap(FrontierV3SecurityOwners.ExtractionHandle::state), tick,
                            trade.map(TradeOwnerState::incoming).orElse(Map.of()), bindings.landSurveys(),
                trade.map(state -> state.shipment(shipment, stock, tick)).orElse(TradeOwnerState.ShipmentOutlook.EMPTY),
                mineralOpportunities(bindings, home, tick), Input.baseWindow(bootstrap.ruleset()), bodies, pursuits, bindings.materialTransits(home),
                courier == null ? Map.of() : courier.state().map(state -> state.jobs()).orElse(Map.of()), blocked);
    }
    private static List<MiningSourceOpportunity> mineralOpportunities(FrontierV3SecurityOwners.Bindings bindings, SubjectId home, long tick) {
        var mine = bindings.extractions().get(home);
        if (mine == null || mine.state().isEmpty()) return List.of();
        return bindings.land().flatMap(land -> land.state()).map(land ->
                mine.opportunities.read(mine.state().orElseThrow(), land.rights(), bindings.managedFields(), land.surveys(), tick)).orElse(List.of());
    }
    private FrontierV3OwnedManufacturing() { }
}
