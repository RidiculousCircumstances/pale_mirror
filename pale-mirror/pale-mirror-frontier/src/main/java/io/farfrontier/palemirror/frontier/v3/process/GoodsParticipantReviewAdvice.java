package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Economic owner of disposable forecasts. A private draft grants no reservation,
 * assignment or transaction authority; only a conditional choice crosses into the
 * exact admission, which starts from current state. */
final class GoodsParticipantReviewAdvice {
    static ScheduledAdvisory<FrontierWorldState> capture(FrontierWorldState state, ScheduledAction action, SimInstant at) {
        var participant = Objects.requireNonNull(state.companies().goodsTrade().participants().participants().get(action.subject()), "economic advice owner");
        var basis = GoodsParticipantPeers.read(state, participant); var bootstrap = state.bootstrap();
        var peerInputs = new HashMap<SubjectId, SettlementEconomicPlanningState>();
        basis.keySet().forEach(id -> peerInputs.put(id, state.companies().goodsTrade().participants().economicState(id)));
        var ownerInput = state.companies().goodsTrade().participants().economicState(action.subject());
        var navigation = state.navigationGeometry(); var physical = state.physicalDeltas();
        return new ScheduledAdvisory<>() {
            @Override public io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdviceService executionService() {
                return io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdviceService.ORDINARY;
            }
            @Override public ScheduledExecutionOwner executionOwner() {
                return new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, participant.settlementId());
            }
            private SettlementEconomicPlanPreparation.Preparation preparation;
            private Completion<FrontierWorldState> completed;
            @Override public Completion<FrontierWorldState> prepare() {
                for(;;) {
                    if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("economic advice interrupted");
                    var result=advance();if(result.isPresent())return result.orElseThrow();
                }
            }
            @Override public Optional<Completion<FrontierWorldState>> advance() {
                if(completed!=null)return Optional.of(completed);
                if(preparation==null)preparation=SettlementEconomicPlanPreparation.prepareReview(state,action,at);
                var review=preparation.advance();if(review.isEmpty())return Optional.empty();
                completed=completion(review.orElseThrow());preparation=null;return Optional.of(completed);
            }
            private Completion<FrontierWorldState> completion(SettlementEconomicPlanPreparation.Review prepared) {
                return new ScheduledAdvisory.Completion<FrontierWorldState>() {
                    private String rejection = "NONE";
                    @Override public String rejectionReason() { return rejection; }
                    private Optional<ScheduledPreparation> reject(String reason) { rejection = reason; return Optional.empty(); }
                    @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current, SimInstant executionAt) {
                        if (current.bootstrap() != bootstrap) return reject("BOOTSTRAP");
                        if (!participant.equals(current.companies().goodsTrade().participants().participants().get(action.subject())))
                            return reject("OWNER_TERMS");
                        var currentInput = current.companies().goodsTrade().participants().economicState(action.subject());
                        long inputShift = Math.subtractExact(currentInput.inputRevision(), ownerInput.inputRevision());
                        if (inputShift != 0 && !currentInput.onlyMarketChangesSince(ownerInput)) return reject("OWNER_INPUT");
                        if (current.navigationGeometry() != navigation || current.physicalDeltas() != physical)
                            return reject("GEOMETRY");
                        if (!basis.equals(GoodsParticipantPeers.read(current, participant))) return reject("PEER_IDENTITY");
                        if (executionAt.compareTo(at) < 0) return reject("EXECUTION_TIME");
                        if (prepared.publication().filter(plan -> !SettlementEconomicPublication.peerEnvelopesCurrent(
                                current.companies().goodsTrade().participants(), plan)).isPresent()) return reject("BUYER_PLAN");
                        if (prepared.publication().filter(plan -> plan.peerVersions().keySet().stream().anyMatch(id -> {
                            var captured = peerInputs.get(id);
                            var latest = current.companies().goodsTrade().participants().economicState(id);
                            return captured == null || latest.inputRevision() != captured.inputRevision()
                                    && !latest.onlyMarketChangesSince(captured);
                        })).isPresent()) return reject("BUYER_INPUT");
                        if (executionAt.ticks() >= prepared.publication().map(SettlementEconomicPlan::reviewAtTick)
                                .orElse(Math.addExact(at.ticks(), bootstrap.ruleset().goodsTrade().reviewInterval())))
                            return reject("EXPIRED");
                        rejection = "NONE";
                        var refreshed = inputShift == 0 ? prepared : new SettlementEconomicPlanPreparation.Review(prepared.atTick(),
                                prepared.prices(), prepared.publication().map(plan -> plan.withInputRevision(Math.addExact(plan.inputRevision(), inputShift))));
                        return Optional.of(() -> GoodsParticipantProcess.prepareDecision(current, action, executionAt, refreshed, Optional.empty()).completion());
                    }
                };
            }
        };
    }
    private GoodsParticipantReviewAdvice() { }
}
