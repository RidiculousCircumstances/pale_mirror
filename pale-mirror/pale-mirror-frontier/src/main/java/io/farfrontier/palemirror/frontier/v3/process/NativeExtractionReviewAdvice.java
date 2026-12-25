package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import java.util.*;

/** Independent native-site exploration; worker allocation and existing source
 * development still enter the exact extraction owner after current validation. */
final class NativeExtractionReviewAdvice {
    private NativeExtractionReviewAdvice() { }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action) {
                return ExtractionWorkProcess.review(state,action,action.dueAt().ticks());
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action,SimInstant at) {
                return ExtractionWorkProcess.review(state,action,at.ticks());
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
                if(!action.kind().equals(ExtractionContinuation.REVIEW)
                        || !action.id().equals(ExtractionContinuation.review(action.subject(),action.dueAt().ticks()).id()))
                    throw new IllegalArgumentException("undeclared extraction review");
                FrontierWorldStateSupport.settlement(snapshot.bootstrap(),action.subject());
                if(at.compareTo(action.dueAt())<0)throw new IllegalArgumentException("extraction preparation precedes its due instant");
                if(snapshot.bootstrap().ruleset().extraction().nativeSources().isEmpty())return Optional.empty();
                return Optional.of(ScheduledAdvisory.sliced(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,action.subject()),
                        new java.util.function.Supplier<>() {
                            private NativeExtractionAdmission.Preparation preparation;
                            @Override public Optional<ScheduledAdvisory.Completion<FrontierWorldState>> get() {
                                try {
                                    if(preparation==null)preparation=NativeExtractionAdmission.prepare(snapshot,action.subject(),at.ticks());
                                    return preparation.advance().map(value->complete(Optional.of(value)));
                                } catch(KnownPedestrianNavigation.RouteUnavailable pending) {
                                    // Missing geometry/planning is not an empty-site proof.
                                    return Optional.of(complete(Optional.empty()));
                                }
                            }
                            private ScheduledAdvisory.Completion<FrontierWorldState> complete(Optional<NativeExtractionAdmission.Prepared> selected) {
                                preparation=null;
                                return new ScheduledAdvisory.Completion<>() {
                                    private String rejection="NONE";
                                    @Override public String rejectionReason() { return rejection; }
                                    @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current,SimInstant now) {
                                        if(current.bootstrap()!=snapshot.bootstrap() || now.compareTo(at)<0) {
                                            rejection="EXTRACTION_IDENTITY_TIME";return Optional.empty();
                                        }
                                        var opening=selected.flatMap(value->value.select(current,action.subject(),now.ticks()));
                                        if(selected.isPresent() && opening.isEmpty()) {
                                            rejection="EXTRACTION_OPENING_INPUT";return Optional.empty();
                                        }
                                        rejection="NONE";
                                        // The exact immutable predecessor is retained by the kernel.
                                        // Economic policy belongs on its worker; owner completion only publishes.
                                        return Optional.of(()->{
                                            var idle=opening.flatMap(value->ExtractionWorkProcess.idleReview(current,action,now.ticks(),value));
                                            var events=idle.orElseGet(()->ExtractionWorkProcess.review(current,action,now.ticks(),selected));
                                            return ()->events;
                                        });
                                    }
                                };
                            }
                        }));
            }
        };
    }
}
