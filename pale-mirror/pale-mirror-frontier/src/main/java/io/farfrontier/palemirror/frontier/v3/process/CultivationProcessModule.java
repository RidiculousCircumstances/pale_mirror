package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Periodic land-use owner, separate from market, plant biology and worker execution. */
final class CultivationProcessModule implements FrontierWorldProcessModule {
    static final String REVIEW = "frontier.cultivation.review";
    static final Set<String> TYPES = Set.of(CultivationReviewed.TYPE);
    static final DeterministicProcessDescriptor DESCRIPTOR = new DeterministicProcessDescriptor("cultivation", Set.of(),
            Set.of(REVIEW), TYPES, Set.of(CultivationReviewed.TYPE, "kernel.schedule_created", "kernel.schedule_rescheduled"), TYPES);
    static ScheduledAction next(SubjectId home, long atTick) {
        return new ScheduledAction(new ScheduleId("schedule:cultivation-" + home.value().replace(':', '-')),
                new SimInstant(atTick), 0, home, REVIEW, 1);
    }
    @Override public List<ScheduledAction> initialSchedules(FrontierBootstrap bootstrap) {
        if (bootstrap.ruleset().fields().cultivation().isEmpty()) return List.of();
        return bootstrap.settlements().stream().map(home -> next(home.id(), bootstrap.ruleset().goodsTrade().reviewInterval())).toList();
    }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action) {
                return CultivationProcessModule.plan(state,action,action.dueAt());
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action,SimInstant at) {
                return CultivationProcessModule.plan(state,action,at);
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
                requireAction(snapshot,action);
                if(at.compareTo(action.dueAt())<0)throw new IllegalArgumentException("cultivation preparation precedes its due instant");
                var owner=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,action.subject());
                return Optional.of(ScheduledAdvisory.sliced(owner,new java.util.function.Supplier<>() {
                    private CultivationPlanning.Preparation preparation;
                    @Override public Optional<ScheduledAdvisory.Completion<FrontierWorldState>> get() {
                        if(preparation==null)preparation=CultivationPlanning.prepare(snapshot,action.subject(),at.ticks());
                        return preparation.advance().map(prepared->new ScheduledAdvisory.Completion<FrontierWorldState>() {
                            private String rejection="NONE";
                            @Override public String rejectionReason() { return rejection; }
                            @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current,SimInstant now) {
                                if(current.bootstrap()!=snapshot.bootstrap()) { rejection="CULTIVATION_BOOTSTRAP";return Optional.empty(); }
                                if(now.compareTo(at)<0) { rejection="CULTIVATION_TIME";return Optional.empty(); }
                                // An incomplete survey keeps the existing exact
                                // owner; it is not a reusable negative proof.
                                if(!prepared.supportsConditionalAdmission()) {
                                    rejection="NONE";return Optional.of(()->()->CultivationProcessModule.plan(current,action,now));
                                }
                                var assessment=prepared.assess(current,action.subject(),now.ticks());
                                rejection=assessment.plan().isPresent()?"NONE":"CULTIVATION_"+assessment.refusal().name();
                                return assessment.plan().map(result->new ScheduledPreparation.Ready(()->events(current,action,now.ticks(),result)));
                            }
                        });
                    }
                }));
            }
        };
    }
    private static void requireAction(FrontierWorldState state,ScheduledAction action) {
        if (state.bootstrap().ruleset().fields().cultivation().isEmpty() || !REVIEW.equals(action.kind())
                || !action.id().equals(next(action.subject(), action.dueAt().ticks()).id())) throw new IllegalArgumentException("undeclared cultivation review");
        FrontierWorldStateSupport.settlement(state.bootstrap(),action.subject());
    }
    static List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, SimInstant instant) {
        requireAction(state,action);
        if(instant.compareTo(action.dueAt())<0)throw new IllegalArgumentException("cultivation review precedes its due instant");
        long now = instant.ticks();
        var result = CultivationPlanning.read(state, action.subject(), now);
        return events(state,action,now,result);
    }
    private static List<ProposedEvent> events(FrontierWorldState state,ScheduledAction action,long now,CultivationPlanning.Plan result) {
        var prior = state.resourceSites().cultivation().get(action.subject());
        var events = new ArrayList<ProposedEvent>();
        if (result.sites() != state.resourceSites()) {
            events.add(new ProposedEvent(action.subject(), new CultivationReviewed(prior == null ? -1 : prior.atTick(), now)));
            var projected = state.withChanges(FrontierWorldStateUpdate.begin().resourceSites(result.sites()).siteUses(result.rights()));
            for (var id : result.declared()) events.add(new ProposedEvent(id, new ScheduleEffect.Created(
                    ResourceFieldGrowthProcess.next(result.sites().site(id), Math.addExact(now, state.bootstrap().ruleset().cadence().resourceGrowthStageInterval())))));
            for (var id : result.sites().siteIdsIn(action.subject()).stream().sorted().toList()) {
                var declaration=result.sites().declarations().get(id);
                if (!result.sites().cycle(declaration.id()).hasAvailableWork()) continue;
                var before = state.resourceSites().cycles().get(declaration.id());
                var after = result.sites().cycle(declaration.id());
                if (before != null && before.sowing().equals(after.sowing()) && before.layout().equals(after.layout())) continue;
                events.add(new ProposedEvent(declaration.id(), new ScheduleEffect.Created(StrategicObjectiveProcess.resourceHarvestOpportunity(
                        projected, result.sites().site(declaration.id()), Math.addExact(now, 1), "cultivation|" + now))));
            }
        }
        events.add(new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(),
                next(action.subject(), Math.addExact(now, state.bootstrap().ruleset().goodsTrade().reviewInterval())))));
        return List.copyOf(events);
    }
    @Override public FrontierWorldState reduce(FrontierWorldState state, FrontierEvent event) {
        var reviewed = (CultivationReviewed) event.payload();
        var prior = state.resourceSites().cultivation().get(event.subject());
        if (reviewed.atTick() != event.instant().ticks() || reviewed.previousReviewTick() != (prior == null ? -1 : prior.atTick()))
            throw new IllegalArgumentException("cultivation review has a stale predecessor or clock");
        var plan=CultivationPlanning.read(state,event.subject(),reviewed.atTick());
        return state.withChanges(FrontierWorldStateUpdate.begin().resourceSites(plan.sites()).siteUses(plan.rights()));
    }
}
