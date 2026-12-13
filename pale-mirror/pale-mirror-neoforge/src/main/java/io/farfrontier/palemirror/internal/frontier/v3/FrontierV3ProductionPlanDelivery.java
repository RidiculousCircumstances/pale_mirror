package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementEconomy;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

/** One submitted economic intention. A lost reply retains its exact witness;
 * reconciliation never allocates stock or constructs a replacement plan. */
final class FrontierV3ProductionPlanDelivery {
    enum Disposition { CONFIRMED, REFUSED, SUPERSEDED }
    record Resolution(Disposition disposition, SettlementEconomyState state) { }
    record Observation(OwnerWait condition, String phase, String failure, boolean replyReady, boolean uncertain) { }
    private final SettlementProductionPlan plan;
    private final Function<SettlementEconomyEvent.ProductionPlanned, CompletableFuture<PersistentSettlementEconomy.Receipt>> send;
    private final Supplier<CompletableFuture<PersistentSettlementEconomy.Receipt>> read;
    private final Runnable wake;
    private final OwnerWait condition;
    private volatile CompletableFuture<PersistentSettlementEconomy.Receipt> pending;
    private boolean reading;
    private volatile boolean retired;
    private PersistentSettlementEconomy.Projection reconciledPublication;
    private boolean reconciled;
    private String phase = "PLAN_REPLY", failure = "";
    private Resolution resolution;

    FrontierV3ProductionPlanDelivery(SettlementProductionPlan plan, long tick,
            Function<SettlementEconomyEvent.ProductionPlanned, CompletableFuture<PersistentSettlementEconomy.Receipt>> send,
            Supplier<CompletableFuture<PersistentSettlementEconomy.Receipt>> read, Runnable wake) {
        this.plan = plan; this.send = send; this.read = read; this.wake = wake;
        condition = new OwnerWait(new OwnerProductionPlanDependency(plan), OwnerWait.ExpectedResult.OWNER_RESPONSE, "PRODUCTION_PLAN_CONFIRMATION", tick);
        issue(false);
    }
    private void issue(boolean reconciliation) {
        reading = reconciliation; phase = reading ? "OWNER_READ" : "PLAN_REPLY";
        var future = request(reconciliation);
        pending = future;
        future.whenComplete((value, error) -> { if (!retired && pending == future) wake.run(); });
    }
    private CompletableFuture<PersistentSettlementEconomy.Receipt> request(boolean reconciliation) {
        try { return reconciliation ? read.get() : send.apply(new SettlementEconomyEvent.ProductionPlanned(plan.sequence() - 1, plan)); }
        catch (RuntimeException | LinkageError failure) { return CompletableFuture.failedFuture(failure); }
    }
    Optional<Resolution> advance(Optional<PersistentSettlementEconomy.Projection> publication, boolean unavailable) {
        if (retired) return Optional.empty();
        if (resolution != null) return Optional.of(resolution);
        if (publication.isPresent()) {
            var observed = settle(publication.orElseThrow().state());
            if (observed.isPresent()) return observed;
        }
        var future = pending;
        if (future != null && future.isDone()) {
            var outcome = FrontierV3PreparationContinuation.readCompleted(future, condition);
            pending = null;
            if (outcome instanceof FrontierV3PreparationContinuation.Result.Completed<PersistentSettlementEconomy.Receipt> completed) {
                var receipt = completed.value();
                var observed = settle(receipt.state());
                if (observed.isPresent()) return observed;
                if (!reading && !receipt.accepted()) return resolve(Disposition.REFUSED, receipt.state());
                if (reading && ProductionPlanResponses.observe(plan, receipt.state()) == ProductionPlanResponses.Status.NOT_CONFIRMED) {
                    issue(false); // The same idempotent intention, never the next sequence.
                    return Optional.empty();
                }
                failure = ProductionPlanResponses.observe(plan, receipt.state()) == ProductionPlanResponses.Status.IDENTITY_CONFLICT
                        ? "PLAN_IDENTITY_CONFLICT" : "REPLY_DOES_NOT_CONFIRM_EXACT_PLAN";
            } else failure = ((FrontierV3PreparationContinuation.Result.Failed<PersistentSettlementEconomy.Receipt>) outcome).failure().description();
            phase = "ACKNOWLEDGEMENT_UNKNOWN";
        }
        var published = publication.orElse(null);
        // Recovery can publish the SAME canonical revision from a live owner.
        // Use the actual retained publication, not a per-inspection wrapper or
        // a clock, to authorize one new reconciliation.
        if (pending == null && !unavailable && (!reconciled || published != reconciledPublication)) {
            reconciled = true; reconciledPublication = published; issue(true);
        }
        return Optional.empty();
    }
    private Optional<Resolution> settle(SettlementEconomyState state) {
        return switch (ProductionPlanResponses.observe(plan, state)) {
            case CONFIRMED -> resolve(Disposition.CONFIRMED, state);
            case SUPERSEDED -> resolve(Disposition.SUPERSEDED, state);
            case IDENTITY_CONFLICT -> { failure = "PLAN_IDENTITY_CONFLICT"; yield Optional.empty(); }
            case NOT_CONFIRMED -> Optional.empty();
        };
    }
    private Optional<Resolution> resolve(Disposition disposition, SettlementEconomyState state) {
        resolution = new Resolution(disposition, state); phase = disposition.name();
        var future = pending; pending = null;
        if (future != null) future.cancel(false);
        return Optional.of(resolution);
    }
    Observation observation() {
        var future = pending;
        return new Observation(condition, future != null && future.isDone() ? phase + "_READY" : phase, failure,
                future != null && future.isDone(), phase.equals("ACKNOWLEDGEMENT_UNKNOWN"));
    }
    void retire() {
        retired = true; var future = pending; pending = null; if (future != null) future.cancel(false);
    }
}
