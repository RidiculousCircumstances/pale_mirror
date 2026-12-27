package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.Objects;

/** Addressed peer outcomes advance the retained business operation, not an incidental callback generation. */
public sealed interface GuardRecruitmentEvent {
    GuardRecruitmentState apply(GuardRecruitmentState state);
    sealed interface Route extends GuardRecruitmentEvent { }
    record RouteSelecting(GuardPatrolSelection selection) implements Route {
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.routeSelecting(selection); }
    }
    record RouteSelectionFailed(GuardPatrolSelection expected, io.farfrontier.palemirror.frontier.v3.model.RoutePatrolBlockReason reason) implements Route {
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.routeSelectionFailed(expected, reason); }
    }
    record RouteObserved(io.farfrontier.palemirror.frontier.v3.model.TraversalTopology route,
            io.farfrontier.palemirror.frontier.v3.model.BlockPosition position, boolean blocked, long tick) implements Route {
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.routeObserved(route, position, blocked, tick); }
    }
    record RouteStarted(GuardRoutePatrol patrol) implements Route {
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.routeStarted(patrol); }
    }
    record RouteArrived(io.farfrontier.palemirror.frontier.v3.api.SubjectId id, long predecessor,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId actor, io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor observed) implements Route {
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.routeArrived(id, predecessor, actor, observed); }
    }
    record RouteMode(io.farfrontier.palemirror.frontier.v3.api.SubjectId id, long predecessor, GuardRoutePatrol.Mode mode) implements Route {
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.routeMode(id, predecessor, mode); }
    }
    record RouteEnded(io.farfrontier.palemirror.frontier.v3.api.SubjectId id, long predecessor,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> obstruction,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.RoutePatrolBlockReason> blocked) implements Route {
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.routeEnded(id, predecessor, obstruction, blocked); }
    }
    record SuspendedStock(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, ResidentAuthorityChange.Acquire suspension) implements Stock {
        public SuspendedStock { Objects.requireNonNull(duty); Objects.requireNonNull(suspension); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.suspendStock(duty, suspension); }
    }
    record Resumed(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, ResidentAuthorityState.Grant grant) implements GuardRecruitmentEvent {
        public Resumed { Objects.requireNonNull(duty); Objects.requireNonNull(grant); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.resumed(duty, grant); }
    }
    sealed interface Stock extends GuardRecruitmentEvent { io.farfrontier.palemirror.frontier.v3.api.SubjectId duty(); }
    record StockAccessObserved(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,ResourceStockChange.Borrow expected,boolean accepted) implements Stock {
        public StockAccessObserved {Objects.requireNonNull(duty);Objects.requireNonNull(expected);}
        public GuardRecruitmentState apply(GuardRecruitmentState state){return state.stockAccessObserved(duty,expected,accepted);}
    }
    record StockReleaseOpened(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,ResourceStockChange.Release request,java.util.Optional<ResidentDeathNotice> death) implements Stock {
        public StockReleaseOpened {Objects.requireNonNull(duty);Objects.requireNonNull(request);Objects.requireNonNull(death);}
        public GuardRecruitmentState apply(GuardRecruitmentState state){return state.stockReleaseOpened(duty,request,death);}
    }
    record StockReleaseObserved(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,ResourceStockChange.Release expected) implements Stock {
        public StockReleaseObserved {Objects.requireNonNull(duty);Objects.requireNonNull(expected);}
        public GuardRecruitmentState apply(GuardRecruitmentState state){return state.stockReleaseObserved(duty,expected);}
    }
    record SupplySelected(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,long dutyRevision,
            io.farfrontier.palemirror.frontier.v3.model.combat.RangedSupply supply,io.farfrontier.palemirror.frontier.v3.model.ShipmentEndpoint endpoint) implements Stock {
        public SupplySelected {Objects.requireNonNull(duty);Objects.requireNonNull(supply);Objects.requireNonNull(endpoint);}
        public GuardRecruitmentState apply(GuardRecruitmentState state){return state.supplySelected(duty,dutyRevision,supply,endpoint);}
    }
    record SupplyPrepared(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,long dutyRevision,ResourceStockChange.Transfer request) implements Stock {
        public SupplyPrepared {Objects.requireNonNull(duty);Objects.requireNonNull(request);}
        public GuardRecruitmentState apply(GuardRecruitmentState state){return state.supplyPrepared(duty,dutyRevision,request);}
    }
    record SupplyRefused(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,ResourceStockChange.Transfer request) implements Stock {
        public SupplyRefused {Objects.requireNonNull(duty);Objects.requireNonNull(request);}
        public GuardRecruitmentState apply(GuardRecruitmentState state){return state.supplyFinished(duty,request,java.util.Optional.empty());}
    }
    record SupplySettled(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,ResourceStockChange.Closed closed) implements Stock {
        public SupplySettled {
            Objects.requireNonNull(duty);Objects.requireNonNull(closed);
            if(!(closed.observed().request() instanceof ResourceStockChange.Transfer))throw new IllegalArgumentException("guard supply result is not a resource transfer");
        }
        public GuardRecruitmentState apply(GuardRecruitmentState state){return state.supplyFinished(duty,(ResourceStockChange.Transfer)closed.observed().request(),java.util.Optional.of(closed));}
    }
    record SupplyCancelled(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,long dutyRevision,io.farfrontier.palemirror.frontier.v3.model.combat.RangedSupply expected) implements Stock {
        public SupplyCancelled {Objects.requireNonNull(duty);Objects.requireNonNull(expected);}
        public GuardRecruitmentState apply(GuardRecruitmentState state){return state.supplyCancelled(duty,dutyRevision,expected);}
    }
    record ServiceExitPlanned(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, GuardRecruitmentState.Retirement expected, GuardRecruitmentState.ServiceExit exit) implements GuardRecruitmentEvent {
        public ServiceExitPlanned { Objects.requireNonNull(duty); Objects.requireNonNull(expected); Objects.requireNonNull(exit); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.serviceExitPlanned(duty, expected, exit); }
    }
    record ServiceExitCleared(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, GuardRecruitmentState.Retirement expected,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution, io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor observed) implements GuardRecruitmentEvent {
        public ServiceExitCleared { Objects.requireNonNull(duty); Objects.requireNonNull(expected); Objects.requireNonNull(execution); Objects.requireNonNull(observed); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.serviceExitCleared(duty, expected, execution, observed); }
    }
    record ReturnSelected(CanonicalOwnerId sponsor, long policyRevision, io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, long dutyRevision) implements GuardRecruitmentEvent {
        public ReturnSelected { Objects.requireNonNull(sponsor); Objects.requireNonNull(duty); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.returnSelected(sponsor, policyRevision, duty, dutyRevision); }
    }
    record StoredRecallOpened(CanonicalOwnerId sponsor, long policyRevision, io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,
            long dutyRevision, GuardRecruitmentState.StoredRecall waiting) implements GuardRecruitmentEvent {
        public StoredRecallOpened { Objects.requireNonNull(sponsor); Objects.requireNonNull(duty); Objects.requireNonNull(waiting); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.storedRecallOpened(sponsor, policyRevision, duty, dutyRevision, waiting); }
    }
    record StoredRecallAdvanced(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, GuardRecruitmentState.StoredRecall expected,
            GuardRecruitmentState.RetirementPhase phase) implements GuardRecruitmentEvent {
        public StoredRecallAdvanced { Objects.requireNonNull(duty); Objects.requireNonNull(expected); Objects.requireNonNull(phase); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.storedRecallAdvanced(duty, expected, phase); }
    }
    record StoredRecallRetired(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, GuardRecruitmentState.StoredRecall expected) implements GuardRecruitmentEvent {
        public StoredRecallRetired { Objects.requireNonNull(duty); Objects.requireNonNull(expected); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.storedRecallRetired(duty, expected); }
    }
    record StoredDeathOpened(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, long dutyRevision, GuardRecruitmentState.StoredDeath waiting) implements GuardRecruitmentEvent {
        public StoredDeathOpened { Objects.requireNonNull(duty); Objects.requireNonNull(waiting); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.storedDeathOpened(duty, dutyRevision, waiting); }
    }
    record StoredDeathFinished(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, GuardRecruitmentState.StoredDeath waiting) implements GuardRecruitmentEvent {
        public StoredDeathFinished { Objects.requireNonNull(duty); Objects.requireNonNull(waiting); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.storedDeathFinished(duty, waiting); }
    }
    record Died(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, ResidentDeathNotice death, EquipmentDeath.Closed equipment) implements GuardRecruitmentEvent {
        public Died { Objects.requireNonNull(duty); Objects.requireNonNull(death); Objects.requireNonNull(equipment); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.died(duty, death, equipment); }
    }
    record NativeObserved(GuardRecruitmentState.NativeFact observation) implements GuardRecruitmentEvent {
        public NativeObserved { Objects.requireNonNull(observation); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.nativeObserved(observation); }
    }
    record Sighted(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId observer,
            io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget target,
            io.farfrontier.palemirror.frontier.v3.model.BlockPosition position, io.farfrontier.palemirror.frontier.v3.model.BlockPosition observerPosition, long tick)
            implements GuardRecruitmentEvent {
        public Sighted { Objects.requireNonNull(observer); Objects.requireNonNull(target); Objects.requireNonNull(position); Objects.requireNonNull(observerPosition); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.sighted(observer, target, position, observerPosition, tick); }
    }

    record ResponsesAllocated(java.util.Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId,
            io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Response> responses,
            long observationRevision, long tick, long investigationTicks, long harmMemoryTicks) implements GuardRecruitmentEvent {
        public ResponsesAllocated {
            responses = java.util.Map.copyOf(responses);
            if (observationRevision < 0 || tick < 0 || investigationTicks < 1 || investigationTicks > 1200 || harmMemoryTicks < 1 || harmMemoryTicks > 1200)
                throw new IllegalArgumentException("invalid retained response review");
        }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.responsesAllocated(this); }
    }
    record MissionChanged(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, long expectedRevision,
            io.farfrontier.palemirror.frontier.v3.model.security.GuardMission mission,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Response> response, long tick) implements GuardRecruitmentEvent {
        public MissionChanged { Objects.requireNonNull(duty); Objects.requireNonNull(mission); Objects.requireNonNull(response); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.mission(duty, expectedRevision, mission, response, tick); }
    }
    record Opened(GuardRecruitmentOffer offer) implements GuardRecruitmentEvent {
        public Opened { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.opened(offer); }
    }
    record Reserved(OwnerOperationId offer) implements GuardRecruitmentEvent {
        public Reserved { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.reserved(offer); }
    }
    record Rejected(OwnerOperationId offer) implements GuardRecruitmentEvent {
        public Rejected { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.rejected(offer); }
    }
    record Compensating(OwnerOperationId offer) implements GuardRecruitmentEvent {
        public Compensating { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.compensating(offer); }
    }
    record Released(OwnerOperationId offer) implements GuardRecruitmentEvent {
        public Released { Objects.requireNonNull(offer); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.released(offer); }
    }
    record Appointed(OwnerOperationId offer, ActorExecutionId execution) implements GuardRecruitmentEvent {
        public Appointed { Objects.requireNonNull(offer); Objects.requireNonNull(execution); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.appointed(offer, execution); }
    }
    record ReturnDisposalOpened(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,long dutyRevision,EquipmentActorDrop.Prepared request) implements GuardRecruitmentEvent {
        public ReturnDisposalOpened {Objects.requireNonNull(duty);Objects.requireNonNull(request);}
        @Override public GuardRecruitmentState apply(GuardRecruitmentState state){return state.returnDisposalOpened(duty,dutyRevision,request);}
    }
    record ReturnDisposalFinished(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty,EquipmentActorDrop.Prepared request,
            java.util.Optional<EquipmentActorDrop.Closed> closed) implements GuardRecruitmentEvent {
        public ReturnDisposalFinished {Objects.requireNonNull(duty);Objects.requireNonNull(request);Objects.requireNonNull(closed);}
        @Override public GuardRecruitmentState apply(GuardRecruitmentState state){return state.returnDisposalFinished(duty,request,closed);}
    }
    record EquipmentOpened(long dutyRevision, ExactEquipmentChange.Transfer request) implements GuardRecruitmentEvent {
        public EquipmentOpened { Objects.requireNonNull(request); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.equipmentOpened(dutyRevision, request); }
    }
    record EquipmentRefused(ExactEquipmentChange.Transfer request) implements GuardRecruitmentEvent {
        public EquipmentRefused { Objects.requireNonNull(request); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.equipmentRefused(request); }
    }
    record EquipmentSettled(ExactEquipmentChange.Closed closed) implements GuardRecruitmentEvent {
        public EquipmentSettled { Objects.requireNonNull(closed); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.equipmentSettled(closed); }
    }
    record ColdHandled(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, ColdEquipmentUse.Closed closed) implements GuardRecruitmentEvent {
        public ColdHandled { Objects.requireNonNull(duty); Objects.requireNonNull(closed); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.coldHandled(duty, closed); }
    }
    record RetirementAdvanced(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, GuardRecruitmentState.Retirement expected,
            GuardRecruitmentState.RetirementPhase phase) implements GuardRecruitmentEvent {
        public RetirementAdvanced { Objects.requireNonNull(duty); Objects.requireNonNull(expected); Objects.requireNonNull(phase); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.retirementAdvanced(duty, expected, phase); }
    }
    record Retired(io.farfrontier.palemirror.frontier.v3.api.SubjectId duty, GuardRecruitmentState.Retirement expected) implements GuardRecruitmentEvent {
        public Retired { Objects.requireNonNull(duty); Objects.requireNonNull(expected); }
        public GuardRecruitmentState apply(GuardRecruitmentState state) { return state.retired(duty, expected); }
    }
}
