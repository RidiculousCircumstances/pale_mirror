package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.DecisionIdentifiers;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate;
import java.util.*;

/** Ordinary farmer transitions over actual owner views. No route search,
 * inventory mutation or Minecraft block write occurs inside this decision. */
public final class CultivationWorkReview {
    private CultivationWorkReview() { }
    public record Input(SubjectId actor, Optional<CultivationJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
            SettlementEconomyState economy, Optional<ExactEquipmentState> equipment, ResourceStockState stock, Optional<ActorStationArrival> arrival, Optional<OwnedWorkEffect.ColdResult> coldActor,
            Optional<CultivationJob> offer, Optional<ResourceFieldWorkTarget> selection, Optional<ExactEquipmentChange> toolAction,
            Optional<CultivationJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer, Optional<ResourceStockColdChange.Transfer> coldTransfer,
            Optional<ResourceStockSourceTransfer> sourceTransfer, boolean transferUnavailable,
                    boolean ordinaryWork, boolean harvestDemand, int harvestDeliveryQuantity, long tick, Optional<CultivationJob.ToolReturn> toolReturn,
                    Optional<ResourceFieldWorkTarget> unreachableTarget, int selectedHarvestYield, List<ExactEquipmentState> tools, Optional<ActivityRouteRefusal> routeRefusal, int fitnessPermille) {
        /** A rested worker. */
        public Input(SubjectId actor, Optional<CultivationJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
            SettlementEconomyState economy, Optional<ExactEquipmentState> equipment, ResourceStockState stock, Optional<ActorStationArrival> arrival, Optional<OwnedWorkEffect.ColdResult> coldActor,
            Optional<CultivationJob> offer, Optional<ResourceFieldWorkTarget> selection, Optional<ExactEquipmentChange> toolAction,
            Optional<CultivationJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer, Optional<ResourceStockColdChange.Transfer> coldTransfer,
            Optional<ResourceStockSourceTransfer> sourceTransfer, boolean transferUnavailable,
                    boolean ordinaryWork, boolean harvestDemand, int harvestDeliveryQuantity, long tick, Optional<CultivationJob.ToolReturn> toolReturn,
                    Optional<ResourceFieldWorkTarget> unreachableTarget, int selectedHarvestYield, List<ExactEquipmentState> tools, Optional<ActivityRouteRefusal> routeRefusal) {
            this(actor, expected, authority, body, economy, equipment, stock, arrival, coldActor, offer, selection, toolAction, effect, deposit, transfer, coldTransfer, sourceTransfer, transferUnavailable, ordinaryWork, harvestDemand, harvestDeliveryQuantity, tick, toolReturn, unreachableTarget, selectedHarvestYield, tools, routeRefusal, OrdinaryWorkReadiness.RESTED_PERMILLE);
        }
        /** The same facts for somebody working slower than when rested. */
        public Input fit(int permille) {
            return new Input(actor, expected, authority, body, economy, equipment, stock, arrival, coldActor, offer, selection, toolAction, effect, deposit, transfer, coldTransfer, sourceTransfer, transferUnavailable, ordinaryWork, harvestDemand, harvestDeliveryQuantity, tick, toolReturn, unreachableTarget, selectedHarvestYield, tools, routeRefusal, permille);
        }
        public Input(SubjectId actor, Optional<CultivationJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
                SettlementEconomyState economy, Optional<ExactEquipmentState> equipment, ResourceStockState stock, Optional<ActorStationArrival> arrival, Optional<OwnedWorkEffect.ColdResult> coldActor,
                Optional<CultivationJob> offer, Optional<ResourceFieldWorkTarget> selection, Optional<ExactEquipmentChange> toolAction,
                Optional<CultivationJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer, Optional<ResourceStockColdChange.Transfer> coldTransfer,
                Optional<ResourceStockSourceTransfer> sourceTransfer, boolean transferUnavailable, boolean ordinaryWork, boolean harvestDemand, int harvestDeliveryQuantity,
                long tick, Optional<CultivationJob.ToolReturn> toolReturn, Optional<ResourceFieldWorkTarget> unreachableTarget, int selectedHarvestYield, List<ExactEquipmentState> tools) {
            this(actor, expected, authority, body, economy, equipment, stock, arrival, coldActor, offer, selection, toolAction, effect, deposit, transfer, coldTransfer,
                    sourceTransfer, transferUnavailable, ordinaryWork, harvestDemand, harvestDeliveryQuantity, tick, toolReturn, unreachableTarget, selectedHarvestYield, tools, Optional.empty());
        }
        public Input(SubjectId actor, Optional<CultivationJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
                SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival, Optional<OwnedWorkEffect.ColdResult> coldActor,
                Optional<CultivationJob> offer, Optional<ResourceFieldWorkTarget> selection, Optional<ExactEquipmentChange> toolAction,
                Optional<CultivationJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer, Optional<ResourceStockColdChange.Transfer> coldTransfer,
                Optional<ResourceStockSourceTransfer> sourceTransfer, boolean transferUnavailable, boolean ordinaryWork, boolean harvestDemand, int harvestDeliveryQuantity,
                long tick, Optional<CultivationJob.ToolReturn> toolReturn, Optional<ResourceFieldWorkTarget> unreachableTarget, int selectedHarvestYield, List<ExactEquipmentState> tools) {
            this(actor, expected, authority, body, economy, Optional.of(tool), stock, arrival, coldActor, offer, selection, toolAction,
                    effect, deposit, transfer, coldTransfer, sourceTransfer, transferUnavailable, ordinaryWork, harvestDemand, harvestDeliveryQuantity,
                    tick, toolReturn, unreachableTarget, selectedHarvestYield, tools);
        }
        public ExactEquipmentState tool() { return equipment.orElseThrow(); }
        public Input(SubjectId actor, Optional<CultivationJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
                SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival, Optional<OwnedWorkEffect.ColdResult> coldActor,
                Optional<CultivationJob> offer, Optional<ResourceFieldWorkTarget> selection, Optional<ExactEquipmentChange> toolAction,
                Optional<CultivationJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer, Optional<ResourceStockColdChange.Transfer> coldTransfer,
                Optional<ResourceStockSourceTransfer> sourceTransfer, boolean transferUnavailable, boolean ordinaryWork, boolean harvestDemand, int harvestDeliveryQuantity,
                long tick, Optional<CultivationJob.ToolReturn> toolReturn, Optional<ResourceFieldWorkTarget> unreachableTarget, int selectedHarvestYield) {
            this(actor, expected, authority, body, economy, tool, stock, arrival, coldActor, offer, selection, toolAction, effect, deposit,
                    transfer, coldTransfer, sourceTransfer, transferUnavailable, ordinaryWork, harvestDemand, harvestDeliveryQuantity, tick, toolReturn, unreachableTarget, selectedHarvestYield, List.of(tool));
        }
        public Input(SubjectId actor, Optional<CultivationJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
                SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival, Optional<OwnedWorkEffect.ColdResult> coldActor,
                Optional<CultivationJob> offer, Optional<ResourceFieldWorkTarget> selection, Optional<ExactEquipmentChange> toolAction,
                Optional<CultivationJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer, Optional<ResourceStockColdChange.Transfer> coldTransfer,
                Optional<ResourceStockSourceTransfer> sourceTransfer, boolean transferUnavailable, boolean ordinaryWork, boolean harvestDemand, int harvestDeliveryQuantity,
                long tick, Optional<CultivationJob.ToolReturn> toolReturn, Optional<ResourceFieldWorkTarget> unreachableTarget) {
            this(actor, expected, authority, body, economy, tool, stock, arrival, coldActor, offer, selection, toolAction, effect, deposit,
                    transfer, coldTransfer, sourceTransfer, transferUnavailable, ordinaryWork, harvestDemand, harvestDeliveryQuantity, tick, toolReturn, unreachableTarget, 0);
        }
        public Input {
            if (fitnessPermille < 1 || fitnessPermille > OrdinaryWorkReadiness.RESTED_PERMILLE) throw new IllegalArgumentException("invalid work fitness");
            Objects.requireNonNull(equipment); Objects.requireNonNull(routeRefusal);
            tools = List.copyOf(tools);
            Objects.requireNonNull(toolReturn); Objects.requireNonNull(unreachableTarget);
            if (harvestDeliveryQuantity < 1 || harvestDeliveryQuantity > 64) throw new IllegalArgumentException("invalid harvest delivery batch");
            if (selectedHarvestYield < 0 || selectedHarvestYield > 64) throw new IllegalArgumentException("invalid selected whole-cell yield");
        }
    }
    public enum Disposition { ACCEPTED, NO_CHANGE, OVERTAKEN }
    public record Decision(Input input, CultivationOwnerState before,
            Optional<CultivationOwnerState.JobChanged> change, Disposition disposition, Optional<OwnerAdmissionDecision> admission) { }
    /** Different workers share preparation cost, never an obsolete predecessor.
     * A rejected input cannot discard another worker's independent progress. */
    public static List<Decision> batch(CultivationOwnerState state, FrontierRuleset rules, List<Input> inputs) {
        inputs = List.copyOf(inputs);
        if (inputs.isEmpty() || inputs.stream().map(Input::actor).distinct().count() != inputs.size())
            throw new IllegalArgumentException("field review cohort requires distinct current workers");
        var decisions = new ArrayList<Decision>();
        for (var input : inputs) {
            var before = state;
            try {
                var admission = before.jobs().containsKey(input.actor()) ? Optional.<OwnerAdmissionDecision>empty()
                        : Optional.of(admission(before, rules, input));
                var changed = admission.isPresent() ? admission.orElseThrow().permitted() ? change(input, input.offer())
                        : Optional.<CultivationOwnerState.JobChanged>empty() : review(before, rules, input);
                if (changed.isPresent()) state = changed.orElseThrow().apply(before);
                decisions.add(new Decision(input, before, changed, changed.isPresent() ? Disposition.ACCEPTED : Disposition.NO_CHANGE, admission));
            } catch (IllegalArgumentException overtaken) {
                decisions.add(new Decision(input, before, Optional.empty(), Disposition.OVERTAKEN, Optional.of(OwnerAdmissionDecision.declined("OVERTAKEN_INPUT", Math.max(0, input.tick())))));
            }
        }
        return List.copyOf(decisions);
    }
    private static String basisReason(CultivationOwnerState state, Input input) {
        if (!Optional.ofNullable(state.jobs().get(input.actor())).equals(input.expected())) return "EXPECTED_JOB_CHANGED";
        if (!input.authority().owner().subject().equals(input.actor()) || !input.authority().owner().world().equals(state.owner().world())) return "FOREIGN_RESIDENT";
        if (!input.body().body().owner().subject().equals(input.actor()) || !input.body().body().owner().world().equals(state.owner().world())) return "FOREIGN_BODY";
        if (!input.economy().owner().subject().equals(state.owner().subject()) || !input.economy().owner().world().equals(state.owner().world())) return "FOREIGN_ECONOMY";
        return input.tick() < 0 ? "INVALID_TICK" : null;
    }
    /** The same first refusal controls actual admission and its explanation.
     * Batch calls this against each sequential authoritative preimage. */
    public static OwnerAdmissionDecision admission(CultivationOwnerState state, FrontierRuleset rules, Input input) {
        String reason = basisReason(state, input);
        if (reason != null) return OwnerAdmissionDecision.declined(reason, Math.max(0, input.tick())).withEvidence(List.of(
                new OwnerAdmissionEvidence(state.owner(), state.revision(), reason, Map.of("actor", input.actor().value(),
                        "authorityActor", input.authority().owner().subject().value(), "authorityWorld", input.authority().owner().world().value(),
                        "bodyActor", input.body().body().owner().subject().value(), "bodyWorld", input.body().body().owner().world().value(),
                        "economyOwner", input.economy().owner().subject().value(), "inputTick", "" + input.tick()))));
        var offered = input.offer().orElse(null); var authority = input.authority(); var tool = input.equipment().orElse(null);
        if (state.jobs().containsKey(input.actor())) reason = "WORKER_ALREADY_ASSIGNED";
        else if (offered == null) reason = "NO_OFFER";
        else if (!offered.actor().equals(input.actor())) reason = "OFFER_ACTOR_CHANGED";
        else if (!authority.alive()) reason = "WORKER_NOT_ALIVE";
        else if (authority.current().isPresent()) reason = "WORKER_BUSY";
        else if (authority.pending().isPresent()) reason = "AUTHORITY_PENDING";
        else if (!authority.continuations().isEmpty()) reason = "WORKER_HAS_CONTINUATION";
        else if (!input.ordinaryWork()) reason = "ORDINARY_WORK_NOT_PERMITTED";
        else if (!input.economy().permissions().permits(ResidentWorkKind.AGRICULTURE, input.actor())) reason = "NO_STAFFING_PERMISSION";
        else if (!offered.admission().operation().producer().equals(state.owner())) reason = "OFFER_PRODUCER_CHANGED";
        else if (offered.admission().expectedGeneration() != authority.generation()) reason = "OFFER_GENERATION_CHANGED";
        else if (offered.phase() != CultivationJob.Phase.ADMITTING) reason = "OFFER_PHASE_CHANGED";
        else if (!offered.returnTo().equals(input.body().body().location().supportingSurface())) reason = "WORKER_ORIGIN_CHANGED";
        else if (!state.fields().declarations().containsKey(offered.site())) reason = "FIELD_REMOVED";
        else if (offered.equipment().isEmpty()) {
            var sow = offered.work().orElse(null);
            if (tool != null || sow == null || !currentCell(state, sow)
                    || sow.progress().running() || sow.progress().completedMilliWork() != 0 || sow.execution().isPresent()
                    || sow.progress().evaluatedAtTick() > input.tick()
                    || sow.progress().requiredMilliWork() != Math.multiplyExact(sowingUnits(state, rules, offered.site()), 1000L)
                    || !CultivationStart.sowingAllowed(state, offered.site(), sow.target().cellId())
                    || state.jobs().values().stream().flatMap(job -> job.work().stream()).anyMatch(work -> work.target().siteId().equals(offered.site())
                        && work.target().cellId().equals(sow.target().cellId()))) reason = "NO_UNCLAIMED_SOWING";
        }
        else if (tool == null || !offered.toolClaim().target().equals(tool.owner())) reason = "OFFER_TOOL_CHANGED";
        else if (offered.toolClaim().expectedRevision() != tool.revision()) reason = "TOOL_REVISION_CHANGED";
        else if (!offered.toolClaim().expectedItem().equals(tool.lastItem())) reason = "TOOL_ITEM_CHANGED";
        else if (tool.retired()) reason = "TOOL_RETIRED";
        else if (tool.nativePending()) reason = "TOOL_NATIVE_PENDING";
        else if (tool.reservation().isPresent()) reason = "TOOL_RESERVED";
        else if (StationSupplyPlanning.maintenanceBacked(input.stock(), tool)) reason = "TOOL_MAINTENANCE_READY";
        else if (state.jobs().values().stream().anyMatch(job -> job.retainsToolClaim() && job.toolClaim().target().equals(tool.owner()))) reason = "TOOL_RETAINED_BY_ANOTHER_JOB";
        else if (!FieldWorkDemand.available(state.fields().cycle(offered.site()), input.harvestDemand())) reason = "NO_AVAILABLE_FIELD_WORK";
        else {
            var checked = FieldEquipment.requirements(state.fields().declarations().get(offered.site()).kind()).admission(rules.tools(), tool.item());
            if (!checked.permitted()) return OwnerAdmissionDecision.declined("TOOL_UNSERVICEABLE", input.tick()).withEvidence(List.of(
                    new OwnerAdmissionEvidence(tool.owner(), tool.revision(), checked.reason(), checked.facts())));
            var source = authority.profile().map(worker -> CultivationProductionRequests.admission(input.stock(), state, offered.site(),
                    worker, tool.item(), rules, input.tools()));
            if (!FieldWorkDemand.available(state.fields().cycle(offered.site()), false)) {
                if (source.flatMap(CultivationProductionRequests.Admission::use).isEmpty())
                    return OwnerAdmissionDecision.declined("NO_ADMITTED_HARVEST_WORK", input.tick()).withEvidence(List.of(
                            new OwnerAdmissionEvidence(input.stock().owner(), input.stock().revision(),
                                    source.map(value -> value.reason().name()).orElse("PROFILE_NOT_OBSERVED"),
                                    Map.of("site", offered.site().value(), "fieldRevision", "" + state.revision(),
                                            "tool", tool.owner().subject().value(), "toolRevision", "" + tool.revision()))));
            }
            if (!CultivationStart.available(state, input.stock(), offered.site(), input.actor(), input.harvestDemand(), source.orElse(null)))
                reason = "NO_UNCLAIMED_FIELD_WORK";
        }
        return reason == null ? OwnerAdmissionDecision.permitted(input.tick()) : OwnerAdmissionDecision.declined(reason, input.tick()).withEvidence(List.of(
                new OwnerAdmissionEvidence(authority.owner(), -1, reason, Map.of("generation", "" + authority.generation(),
                        "expectedGeneration", "" + (offered == null ? -1 : offered.admission().expectedGeneration()),
                        "tool", tool == null ? "" : tool.owner().subject().value(), "toolRevision", "" + (tool == null ? -1 : tool.revision()), "bodySequence", "" + input.body().sequence(),
                        "fieldRevision", "" + state.revision(), "stockRevision", "" + input.stock().revision()))));
    }
    private static boolean canDepart(CultivationOwnerState state, FrontierRuleset rules, Input input, CultivationJob job) {
        var tool = input.tool();
        if (!input.ordinaryWork() || tool.retired() || StationSupplyPlanning.maintenanceBacked(input.stock(), tool)
                || !FieldEquipment.requirements(state.fields().declarations().get(job.site()).kind()).serviceable(rules.tools(), tool.item()))
            return false;
        var admission = input.authority().profile().map(worker -> CultivationProductionRequests.admission(
                input.stock(), state, job.site(), worker, tool.item(), rules, input.tools()));
        return CultivationStart.available(state, input.stock(), job.site(), input.actor(), input.harvestDemand(), admission.orElse(null));
    }

    public static Optional<CultivationOwnerState.JobChanged> review(CultivationOwnerState state, FrontierRuleset rules, Input input) {
        var job = state.jobs().get(input.actor()); var authority = input.authority(); var tool = input.equipment().orElse(null); long tick = input.tick();
        if (job == null) return admission(state, rules, input).permitted() ? change(input, input.offer()) : Optional.empty();
        if (basisReason(state, input) != null) return Optional.empty();
        if (!matchesTool(job, tool)) return Optional.empty();
        // Completed effects settle before responding to a later suspension/death.
        if (job.phase() == CultivationJob.Phase.EFFECT || job.phase() == CultivationJob.Phase.ACKNOWLEDGE) return Optional.empty();
        if (job.stock().isPresent()) {
            var use = job.stock().orElseThrow(); var stock = input.stock(); var request = use.request();
            if (request instanceof ResourceStockChange.Release)
                return settlePeers(state, job, authority, tool, stock, tick);
            if (request instanceof ResourceStockChange.Transfer transferred) {
                var closed = Optional.ofNullable(stock.closed().get(state.owner())).filter(value -> value.observed().request().equals(transferred)).orElse(null);
                var unused = Optional.ofNullable(stock.unattempted().get(state.owner())).filter(value -> value.request().equals(transferred)).orElse(null);
                if (closed == null && unused == null) return Optional.empty();
                boolean applied = closed != null && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED;
                return change(input, Optional.of(job.transition(applied ? CultivationJob.Phase.SELECT_CELL : CultivationJob.Phase.TO_STORE,
                        job.toolRequest(), job.work(), release(use), applied ? Optional.empty() : job.delivery(), job.release(), tick)));
            }
            if(request instanceof ResourceStockSourceTransfer transferred) {
                var closed=Optional.ofNullable(stock.closed().get(state.owner())).filter(value -> value.observed().request().equals(transferred)).orElse(null);
                var unused=Optional.ofNullable(stock.unattempted().get(state.owner())).filter(value -> value.request().equals(transferred)).orElse(null);
                if(closed==null && unused==null)return Optional.empty();
                boolean applied=closed!=null && closed.observed().outcome()==ResourceStockChange.Outcome.APPLIED;
                return change(input,Optional.of(job.transition(applied?CultivationJob.Phase.SELECT_CELL:CultivationJob.Phase.TO_STORE,
                        job.toolRequest(),job.work(),release(use),applied?Optional.empty():job.delivery(),job.release(),tick)));
            }
            if (request instanceof ResourceStockColdChange.Transfer transferred) {
                if (!stock.accepted(transferred)) return Optional.empty();
                return change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_CELL, job.toolRequest(), job.work(), release(use), Optional.empty(), job.release(), tick)));
            }
            if (request instanceof ResourceStockChange.Borrow loan && stock.accepted(loan)) {
                boolean harvest = job.phase() == CultivationJob.Phase.WORK && job.work().filter(value -> value.outcome() == ResourceFieldCycle.WorkOutcome.HARVESTED).isPresent();
                boolean placing = job.phase() == CultivationJob.Phase.DEPOSIT && job.delivery().isPresent();
                // Loss of native contact must release an unused loan before
                // the body's resource checkpoint can admit COLD continuation.
                if (!input.authority().permitsActuation(loan.activity().execution()) || !harvest && !placing
                        || job.goal().filter(target -> arrived(input, target)).isEmpty()
                        || harvest && (!sourceAvailable(state, job) || !input.ordinaryWork()
                            && job.work().orElseThrow().progress().completedAt(tick) < job.work().orElseThrow().progress().requiredMilliWork()))
                    return change(input, Optional.of(job.transition(job.phase(), job.toolRequest(), job.work(), release(use), job.delivery(), job.release(), tick)));
                if (placing && input.transferUnavailable())
                    return change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_STORE, job.toolRequest(), job.work(), release(use), Optional.empty(), job.release(), tick)));
                if(placing && input.sourceTransfer().filter(value -> value.access().equals(loan) && value.order().equals(job.delivery().orElseThrow())
                        && input.coldActor().filter(actor -> actor.actor().equals(value.actor().state()) && actor.vacancy().equals(value.actor().vacancy())).isPresent()).isPresent()
                        && arrived(input,job.delivery().orElseThrow().station()))
                    return change(input,Optional.of(job.transition(job.phase(),job.toolRequest(),job.work(),Optional.of(new CultivationJob.Stock(input.sourceTransfer().orElseThrow())),job.delivery(),job.release(),tick)));
                if (placing && input.coldTransfer().filter(value -> value.access().equals(loan) && value.order().equals(job.delivery().orElseThrow())
                        && input.coldActor().filter(actor -> actor.actor().equals(value.actor().state()) && actor.vacancy().equals(value.actor().vacancy())).isPresent()).isPresent()
                        && arrived(input, job.delivery().orElseThrow().station()))
                    return change(input, Optional.of(job.transition(job.phase(), job.toolRequest(), job.work(), Optional.of(new CultivationJob.Stock(input.coldTransfer().orElseThrow())), job.delivery(), job.release(), tick)));
                if (placing && input.transfer().isPresent() && arrived(input, job.delivery().orElseThrow().station())) {
                    var step = input.transfer().orElseThrow();
                    var prepared = new ResourceStockChange.Transfer(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER,
                            stock.operationSequences().getOrDefault(new ResourceStockState.Requester(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                            loan, step.observation().actuation(), job.delivery().orElseThrow(), step);
                    return change(input, Optional.of(job.transition(job.phase(), job.toolRequest(), job.work(), Optional.of(new CultivationJob.Stock(prepared)), job.delivery(), job.release(), tick)));
                }
            }
            if (!(request instanceof ResourceStockChange.Borrow loan) || !stock.accepted(loan)) return Optional.empty();
        }
        var settled = settlePeers(state, job, authority, tool, input.stock(), tick);
        if (settled.isPresent() || job.phase() == CultivationJob.Phase.RELEASING || job.phase() == CultivationJob.Phase.RELEASE_TOOL
                || job.toolRequest().orElse(null) instanceof ColdEquipmentUse.Prepared && !tool.nativePending()) return settled;
        if (!authority.alive()) {
            if (job.equipment().isEmpty()) return change(input, Optional.empty());
            if (!tool.nativePending() && tool.bodyCustodyReleased(input.actor()) && job.stock().isEmpty()) {
                if (tool.reservation().equals(Optional.of(job.toolClaim()))) {
                    if (job.toolRequest().isPresent()) return Optional.empty();
                    var release = new ExactEquipmentChange.Release(tool.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.EQUIPMENT_RELEASE,
                            tool.acceptedSequences().getOrDefault(state.owner(), 0L) + 1), job.toolClaim().operation());
                    return change(input, Optional.of(job.transition(CultivationJob.Phase.RELEASE_TOOL, Optional.of(release), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), tick)));
                }
                return change(input, Optional.empty());
            }
            return Optional.empty();
        }
        var retained = job;
        var grant = authority.current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(retained.id())).orElse(null);
        boolean assigned = input.economy().permissions().permits(ResidentWorkKind.AGRICULTURE, input.actor());
        if (job.phase() == CultivationJob.Phase.ADMITTING) {
            if (!assigned && grant != null && authority.permitsActuation(grant.execution()))
                return change(input, Optional.of(job.transition(CultivationJob.Phase.CLEARING, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), tick)));
            if (job.equipment().isEmpty() && grant != null && authority.permitsActuation(grant.execution()))
                return change(input, Optional.of(job.phase(job.work().isPresent() ? CultivationJob.Phase.TO_CELL : CultivationJob.Phase.SELECT_CELL, tick)));
            if (grant != null && authority.permitsActuation(grant.execution())) return change(input, Optional.of(job.transition(CultivationJob.Phase.RESERVING_TOOL,
                    Optional.of(job.toolClaim()), job.work(), job.stock(), job.delivery(), Optional.empty(), tick)));
            return Optional.empty();
        }
        if (grant == null || !authority.permitsActuation(grant.execution())) {
            if (job.work().filter(value -> value.progress().running()).isPresent()) {
                var cell = job.work().orElseThrow(); return change(input, Optional.of(job.transition(job.phase(), job.toolRequest(), Optional.of(cell.labour(cell.progress().pause(tick))), job.stock(), job.delivery(), job.release(), tick)));
            }
            return Optional.empty();
        }
        if (!grant.execution().equals(job.admission().successor())) return change(input, Optional.of(job.resumed(grant, tick)));
        boolean refusedTool = job.phase() == CultivationJob.Phase.TO_TOOL && job.movementOrder()
                .filter(order -> input.routeRefusal().filter(refusal -> refusal.current(authority, input.body(), order)).isPresent())
                .filter(order -> !arrived(input, order.legalStations().getFirst())).isPresent();
        // Staffing can withdraw an expandable field offer while the hoe
        // is still in storage. Close that reservation before another trip.
        if ((job.phase() == CultivationJob.Phase.TO_TOOL || job.phase() == CultivationJob.Phase.TAKE_TOOL)
                && job.toolRequest().isEmpty() && job.stock().isEmpty() && !tool.nativePending()
                && (refusedTool || !assigned || tool.bodyCustodyReleased(input.actor()) && !canDepart(state, rules, input, job))) {
            if (!tool.bodyCustodyReleased(input.actor())) return returnTool(input, job);
            if (tool.reservation().equals(Optional.of(job.toolClaim()))) return releaseToolClaim(state, input, job, tool);
            return change(input, Optional.of(job.phase(CultivationJob.Phase.CLEARING, tick)));
        }
        if ((job.phase() == CultivationJob.Phase.TO_RETURN_TOOL || job.phase() == CultivationJob.Phase.RETURN_TOOL)
                && job.toolRequest().isEmpty() && job.stock().isEmpty() && !tool.nativePending()
                && tool.item().custody().equals(new InventoryCustody.Actor(input.actor())) && input.toolReturn().isPresent()) {
            var destination = input.toolReturn().orElseThrow();
            if (!destination.equals(job.toolReturn()) && destination.endpoint() instanceof ShipmentEndpoint.Storage
                    && destination.endpoint().settlementId().equals(state.owner().subject())
                    && input.stock().sources().containers().containsKey(destination.endpoint().containerId()))
                return change(input, Optional.of(job.returning(destination, tick)));
        }
        if (job.phase() == CultivationJob.Phase.RESERVING_TOOL) {
            if (!tool.reservation().equals(Optional.of(job.toolClaim()))) return Optional.empty();
            return change(input, Optional.of(job.transition(CultivationJob.Phase.TO_TOOL, Optional.empty(), job.work(), job.stock(), job.delivery(), Optional.empty(), tick)));
        }
        // A source can be invalidated before this job borrows its tool. There
        // is then no return visit to perform; submitted transfers still settle
        // above, and an owned reservation must still be released normally.
        if ((job.phase() == CultivationJob.Phase.TO_RETURN_TOOL || job.phase() == CultivationJob.Phase.RETURN_TOOL)
                && job.toolRequest().isEmpty() && job.stock().isEmpty() && !tool.nativePending()
                && tool.bodyCustodyReleased(input.actor())
                && tool.reservation().filter(value -> value.operation().equals(job.toolClaim().operation())).isEmpty())
            return change(input, Optional.of(job.transition(CultivationJob.Phase.CLEARING, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick)));
        if (job.phase() == CultivationJob.Phase.CLEARING) {
            if (input.body().travel().isPresent()) return Optional.empty();
            var release = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                    authority.acceptedSequences().getOrDefault(state.owner(), 0L) + 1), grant.execution().generation(), grant.execution());
            return change(input, Optional.of(job.transition(CultivationJob.Phase.RELEASING, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(release), tick)));
        }
        if (job.phase() == CultivationJob.Phase.TO_TOOL || job.phase() == CultivationJob.Phase.TO_RETURN_TOOL) {
            if (!arrived(input, job.goal().orElseThrow())) return Optional.empty();
            return change(input, Optional.of(job.phase(job.phase() == CultivationJob.Phase.TO_TOOL ? CultivationJob.Phase.TAKE_TOOL : CultivationJob.Phase.RETURN_TOOL, tick)));
        }
        if (job.phase() == CultivationJob.Phase.TAKE_TOOL || job.phase() == CultivationJob.Phase.RETURN_TOOL) {
            if (tool.nativePending()) return Optional.empty();
            boolean taking = job.phase() == CultivationJob.Phase.TAKE_TOOL;
            boolean held = !tool.retired() && tool.item().custody().equals(new InventoryCustody.Actor(input.actor()));
            if (taking && held) return change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick)));
            if (!taking && !held && tool.reservation().equals(Optional.of(job.toolClaim())))
                return releaseToolClaim(state, input, job, tool);
            var endpoint = taking ? job.toolClaim().source() : job.toolReturn().endpoint();
            var offered = input.toolAction().orElse(null);
            if (job.toolRequest().isPresent()) return Optional.empty();
            if (offered instanceof ExactEquipmentChange.Transfer action && action.endpoint().equals(endpoint) && action.target().equals(tool.owner()) && action.expectedRevision() == tool.revision()
                    && action.expectedItem().equals(tool.lastItem()) && action.reservation().equals(job.toolClaim().operation())
                    && action.actuation().execution().equals(grant.execution()) && arrived(input, action.endpoint().station())
                    && action.visit().direction() == (taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE))
                return change(input, Optional.of(job.transition(job.phase(), Optional.of(action), job.work(), job.stock(), job.delivery(), job.release(), tick)));
            if (offered instanceof ExactEquipmentChange.SourceTransfer action && action.endpoint().equals(endpoint) && action.target().equals(tool.owner())
                    && action.expectedRevision() == tool.revision() && action.expectedItem().equals(tool.item()) && action.reservation().equals(job.toolClaim().operation())
                    && action.activity().equals(grant) && action.actor().state().equals(input.body())
                    && input.coldActor().filter(actor -> actor.actor().equals(action.actor().state()) && actor.vacancy().equals(action.actor().vacancy())).isPresent()
                    && action.source().equals(input.stock().sources().containers().get(endpoint.containerId()))
                    && action.visit().direction() == (taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE)
                    && arrived(input, endpoint.station()))
                return change(input, Optional.of(job.transition(job.phase(), Optional.of(action), job.work(), job.stock(), job.delivery(), job.release(), tick)));
            if (offered instanceof ColdEquipmentUse.Prepared action && action.source().endpoint().equals(endpoint) && action.current(tool) && action.reservation().equals(job.toolClaim().operation()) && action.activity().equals(grant)
                    && input.coldActor().filter(actor -> actor.actor().equals(action.actor()) && actor.vacancy().equals(action.vacancy())).isPresent()
                    && action.source().direction() == (taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE)
                    && arrived(input, action.source().endpoint().station()))
                return change(input, Optional.of(job.transition(job.phase(), Optional.of(action), job.work(), job.stock(), job.delivery(), job.release(), tick)));
            return Optional.empty();
        }
        if (job.phase() == CultivationJob.Phase.TO_STORE) {
            // A conclusive receiving-approach refusal returns the same held
            // cargo to receiver selection. PLANNING is never such a refusal.
            if (input.transferUnavailable()) return change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_STORE,
                    job.toolRequest(), job.work(), job.stock(), Optional.empty(), job.release(), tick)));
            return arrived(input, job.delivery().orElseThrow().station()) ? change(input, Optional.of(job.phase(CultivationJob.Phase.DEPOSIT, tick))) : Optional.empty();
        }
        if (job.phase() == CultivationJob.Phase.DEPOSIT) {
            if (!arrived(input, job.delivery().orElseThrow().station())) return change(input, Optional.of(job.phase(CultivationJob.Phase.TO_STORE, tick)));
            return borrow(state, input, job, grant);
        }
        if (job.phase() == CultivationJob.Phase.SELECT_STORE) return prepareDeposit(input, job);
        if (job.phase() == CultivationJob.Phase.SELECT_CELL) return selectCell(state, rules, input, job, tool, tick);
        if (job.phase() == CultivationJob.Phase.TO_CELL || job.phase() == CultivationJob.Phase.WORK) {
            var work = job.work().orElseThrow();
            // Ending the labour window prevents new work, not adoption of its
            // already earned result. The clock caps accrual at its own boundary.
            boolean completedLabour = job.phase() == CultivationJob.Phase.WORK
                    && work.progress().completedAt(tick) == work.progress().requiredMilliWork();
            if (job.equipment().isEmpty() && !assigned && !completedLabour) return returnTool(input, job);
            // Keep the exact partially worked cell through a calendar pause.
            // The ordinary attendance branch below pauses its sparse clock;
            // FREE time awards no labour and source changes still invalidate it.
            boolean earnedLabour = assigned && job.phase() == CultivationJob.Phase.WORK
                    && work.progress().completedAt(tick) > 0;
            if (!input.ordinaryWork() && !completedLabour && earnedLabour && hasCargo(input.stock(), job))
                return change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_STORE, job.toolRequest(),
                        Optional.of(work.labour(work.progress().pause(tick))), job.stock(), Optional.empty(), job.release(), tick)));
            if (!input.ordinaryWork() && !completedLabour && !earnedLabour) return depositBeforeReturn(input, job);
            var cycle = state.fields().cycle(job.site());
            // An exact final navigation rejection retires only this unstarted
            // cell visit. It neither marks the soil unusable nor drops cargo,
            // the hoe, a prepared effect or already performed labour.
            if (job.phase() == CultivationJob.Phase.TO_CELL && input.unreachableTarget().filter(work.target()::equals).isPresent()
                    && !arrived(input, work.cell().workstation())
                    && input.body().travel().isEmpty() && job.stock().isEmpty() && job.toolRequest().isEmpty()
                    && work.execution().isEmpty() && work.completed().isEmpty() && !work.progress().running()
                    && work.progress().completedMilliWork() == 0)
                return change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(),
                        job.stock(), Optional.empty(), Optional.empty(), tick)));
            if (!work.target().current(cycle) || !work.before().equals(cycle.cell(work.target().cellId())) || !cycle.workAvailable(work.target().cellId()))
                return change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick)));
            boolean attending = arrived(input, work.cell().workstation()) && (input.ordinaryWork() || completedLabour)
                    && sourceAvailable(state, job);
            if (job.phase() == CultivationJob.Phase.TO_CELL && !attending) return Optional.empty();
            var progress = work.progress();
            if (!attending) return progress.running() ? change(input, Optional.of(job.transition(job.phase(), job.toolRequest(), Optional.of(work.labour(progress.pause(tick))), job.stock(), job.delivery(), job.release(), tick))) : Optional.empty();
            var profile = authority.profile().orElseThrow(); var kind = state.fields().declarations().get(job.site()).kind();
            var definition = rules.workCatalog().require(kind.resourceKind(), operation(work.outcome(), work.before()));
            var requirement = FieldEquipment.requirement(kind, cycle, work.target().cellId());
            if (!toolReady(job, tool)) return Optional.empty();
            if (requirement.filter(value -> tool == null || !rules.tools().serviceable(tool.item(), value)).isPresent()) return depositBeforeReturn(input, job);
            if (progress.running() && tick < progress.activeUntilTick()) return Optional.empty();
            if (progress.running()) progress = progress.pause(tick);
            if (progress.complete()) {
                boolean accrued = !progress.equals(work.progress());
                work = work.labour(progress);
                var completedJob = job.transition(job.phase(), job.toolRequest(), Optional.of(work), job.stock(), job.delivery(), job.release(), tick);
                if (work.outcome() == ResourceFieldCycle.WorkOutcome.HARVESTED && job.stock().isEmpty()) {
                    var loan = borrow(state, input, completedJob, grant);
                    return loan.isPresent() ? loan : accrued ? change(input, Optional.of(completedJob)) : Optional.empty();
                }
                var prepared = input.effect().orElse(null);
                if (prepared != null && prepared.hot().isPresent() && prepared.worker().equals(grant)
                        && prepared.tool().isPresent() == requirement.isPresent()
                        && prepared.tool().filter(value -> tool == null || !value.owner().equals(tool.owner()) || !value.reservation().equals(job.toolClaim().operation())
                            || !value.use().before().equals(tool.item()) || requirement.filter(required -> required.wear() != value.use().wear()).isPresent()).isEmpty()
                                    && input.arrival().filter(value -> value.observation().actuation().equals(prepared.hot().orElseThrow())).isPresent())
                    return change(input, Optional.of(job.transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(work.prepare(prepared)), job.stock(), job.delivery(), job.release(), tick)));
                if (prepared != null && prepared.cold().isPresent() && prepared.worker().equals(grant)
                        && input.coldActor().equals(prepared.cold()) && prepared.source().site().equals(job.site())
                        && prepared.source().available(state.surfaces().get(job.site()),cycle,work.target().cellId())
                        && prepared.tool().isPresent() == requirement.isPresent()
                        && prepared.tool().filter(value -> tool == null || !value.owner().equals(tool.owner()) || !value.reservation().equals(job.toolClaim().operation())
                            || !value.use().before().equals(tool.item()) || requirement.filter(required -> required.wear() != value.use().wear()).isPresent()).isEmpty()) {
                    var completed = work.prepare(prepared);
                    if (prepared.source().access()==CultivationJob.Source.Access.DETACHED)
                        completed = completed.finish(OwnedFieldColdWork.completion(completedJob, prepared, tool, input.stock()));
                    return change(input, Optional.of(job.transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(completed), job.stock(), job.delivery(), job.release(), tick)));
                }
                return accrued ? change(input, Optional.of(completedJob)) : Optional.empty();
            }
            int speed = ResidentWorkStatistics.slowed(ResidentWorkStatistics.speedPermille(profile, definition, rules.workCatalog()), input.fitnessPermille());
            if (requirement.isPresent()) speed = ToolWorkRate.speedPermille(speed, rules.tools(), tool.item(), requirement.orElseThrow());
            long until = SettlementDailySchedule.from(rules.residentLife()).nextWindowBoundaryAfter(tick);
            progress = progress.resume(tick, speed, until);
            return change(input, Optional.of(job.transition(CultivationJob.Phase.WORK, job.toolRequest(), Optional.of(work.labour(progress)), job.stock(), job.delivery(), job.release(), tick)));
        }
        return Optional.empty();
    }
    /** Confirmed peer consequences progress without a Minecraft/body poll.
     * Transfer adoption remains in ordinary review for its exact deposit evidence. */
    public static Optional<CultivationOwnerState.JobChanged> settlePeers(CultivationOwnerState state, CultivationJob job,
            ResidentAuthorityState authority, ExactEquipmentState tool, ResourceStockState stock, long tick) {
        if (!job.equals(state.jobs().get(job.actor())) || !authority.owner().subject().equals(job.actor())
                || !authority.owner().world().equals(state.owner().world()) || !matchesTool(job, tool)
                || !stock.owner().subject().equals(state.owner().subject()) || !stock.owner().world().equals(state.owner().world())
                || tick < job.changedAt() || job.phase() == CultivationJob.Phase.EFFECT || job.phase() == CultivationJob.Phase.ACKNOWLEDGE) return Optional.empty();
        if (job.stock().isPresent()) {
            var request = job.stock().orElseThrow().request();
            if (request instanceof ResourceStockChange.Release released && stock.accepted(released))
                return peerChange(job, Optional.of(job.transition(job.phase(), job.toolRequest(), job.work(), Optional.empty(), job.delivery(), job.release(), tick)));
            // No fallthrough past an unresolved or not-yet-adopted transfer.
            if (!(request instanceof ResourceStockChange.Borrow loan) || !stock.accepted(loan)) return Optional.empty();
        }
        // Reference adoption is part of the resume handoff, before actuation
        // becomes available; settle old physical/stock work first.
        var successor = authority.resumptionSuccessor(state.owner(), job.admission().successor());
        if (successor.isPresent() && job.stock().isEmpty() && job.toolRequest().isEmpty()
                && job.work().filter(value -> value.execution().isPresent() || value.progress().running()).isEmpty())
            return peerChange(job, Optional.of(job.resumed(successor.orElseThrow(), tick)));
        if (job.phase() == CultivationJob.Phase.RELEASING) {
            return job.release().filter(authority::released).isPresent() || !authority.alive() ? peerChange(job, Optional.empty()) : Optional.empty();
        }
        if (job.equipment().isEmpty()) return Optional.empty();
        // A revoked grant does not prevent an already submitted item operation
        // from reaching its terminal/unused result and releasing the checkpoint.
        if (job.toolRequest().orElse(null) instanceof ExactEquipmentChange.TransferRequest transfer && !tool.nativePending()) {
            var outcome = tool.transferOutcome(transfer);
            if (outcome.isPresent()) {
                boolean applied = outcome.orElseThrow() == ExactEquipmentChange.Outcome.APPLIED;
                var next = transfer.visit().direction() == ActorContainerItemOrder.Direction.TAKE
                        ? applied ? CultivationJob.Phase.SELECT_CELL : CultivationJob.Phase.TO_TOOL
                        : applied ? CultivationJob.Phase.RETURN_TOOL : CultivationJob.Phase.TO_RETURN_TOOL;
                return peerChange(job, Optional.of(job.transition(next, Optional.empty(), job.work(), job.stock(), job.delivery(), job.release(), tick)));
            }
        }
        if (job.toolRequest().orElse(null) instanceof ColdEquipmentUse.Prepared request && !tool.nativePending()) {
            var closed = tool.coldUse().last().filter(value -> value.request().equals(request)).orElse(null);
            if (closed == null) return Optional.empty();
            var next = request.source().direction() == ActorContainerItemOrder.Direction.TAKE
                    ? closed.applied() ? CultivationJob.Phase.SELECT_CELL : CultivationJob.Phase.TO_TOOL
                    : closed.applied() ? CultivationJob.Phase.RETURN_TOOL : CultivationJob.Phase.TO_RETURN_TOOL;
            return peerChange(job, Optional.of(job.transition(next, Optional.empty(), job.work(), job.stock(), job.delivery(), job.release(), tick)));
        }
        if (job.phase() == CultivationJob.Phase.RESERVING_TOOL && tool.reservation().equals(Optional.of(job.toolClaim())))
            return peerChange(job, Optional.of(job.transition(CultivationJob.Phase.TO_TOOL, Optional.empty(), job.work(), job.stock(), job.delivery(), Optional.empty(), tick)));
        if (job.phase() == CultivationJob.Phase.RESERVING_TOOL && tool.claimLost(job.toolClaim()))
            return peerChange(job, Optional.of(job.transition(CultivationJob.Phase.CLEARING, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick)));
        if (job.phase() == CultivationJob.Phase.RELEASE_TOOL && job.toolRequest().orElse(null) instanceof ExactEquipmentChange.Release released
                && tool.acceptedSequences().getOrDefault(state.owner(), 0L) >= released.operation().sequence()
                && tool.reservation().filter(value -> value.operation().equals(job.toolClaim().operation())).isEmpty())
            return peerChange(job, Optional.of(job.transition(CultivationJob.Phase.CLEARING, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick)));
        return Optional.empty();
    }
    private static Optional<CultivationOwnerState.JobChanged> peerChange(CultivationJob job, Optional<CultivationJob> next) {
        return Optional.of(new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), next));
    }
    private static boolean matchesTool(CultivationJob job, ExactEquipmentState tool) {
        return job.equipment().map(value -> tool != null && value.claim().target().equals(tool.owner())).orElse(tool == null);
    }
    public static boolean toolReady(CultivationJob job, ExactEquipmentState tool) {
        return matchesTool(job, tool) && (tool == null || tool.reservation().equals(Optional.of(job.toolClaim()))
                && !tool.retired() && !tool.nativePending() && tool.item().custody().equals(new InventoryCustody.Actor(job.actor())));
    }
    private static boolean sourceAvailable(CultivationOwnerState state, CultivationJob job) {
        var work=job.work().orElseThrow(); var cycle=state.fields().cycle(job.site());var source=state.surfaces().get(job.site());
        return source!=null && (source.permitsCold(cycle,work.target().cellId()) || source.permitsNative(cycle,work.target().cellId()));
    }
    public static boolean stockVisitAvailable(CultivationOwnerState state, ResourceStockState stock) {
        return !stock.access().containsKey(state.owner()) && !stock.pending().containsKey(state.owner())
                && state.jobs().values().stream().noneMatch(job -> job.stock().isPresent());
    }
    public static boolean awaitsStockVisit(CultivationJob job) {
        return job.stock().isEmpty() && (job.phase() == CultivationJob.Phase.DEPOSIT
                || job.phase() == CultivationJob.Phase.WORK && job.work().filter(work ->
                    work.outcome() == ResourceFieldCycle.WorkOutcome.HARVESTED && work.progress().complete()).isPresent());
    }
    private static Optional<CultivationOwnerState.JobChanged> borrow(CultivationOwnerState state, Input input, CultivationJob job, ResidentAuthorityState.Grant grant) {
        var stock = input.stock();
        if (!stockVisitAvailable(state, stock)) return Optional.empty();
        var loan = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_BORROW,
                stock.accessSequences().getOrDefault(state.owner(), 0L) + 1), state.owner(), grant);
        return change(input, Optional.of(job.transition(job.phase(), job.toolRequest(), job.work(), Optional.of(new CultivationJob.Stock(loan)), job.delivery(), job.release(), input.tick())));
    }
    private static Optional<CultivationJob.Stock> release(CultivationJob.Stock use) {
        var access = use.access();
        return Optional.of(new CultivationJob.Stock(new ResourceStockChange.Release(access.target(),
                new OwnerOperationId(access.client(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access)));
    }
    private static WorkOperation operation(ResourceFieldCycle.WorkOutcome outcome, ResourceFieldCycle.CellState before) {
        return switch (outcome) { case TILLED -> ResourceFieldCycle.Soil.catalog().step(before.soil()).operation(); case PLANTED -> WorkOperation.SOW;
            case HARVESTED -> WorkOperation.HARVEST; default -> throw new IllegalArgumentException("excluded cell has no labour operation"); };
    }
    public static CultivationJob.CellWork sowingWork(CultivationOwnerState state, FrontierRuleset rules, SubjectId site,
            ResourceFieldLayout.CellId cell, long tick) {
        if (!CultivationStart.sowingAllowed(state, site, cell)) throw new IllegalArgumentException("unavailable tool-free sowing");
        var cycle = state.fields().cycle(site); var before = cycle.cell(cell);
        return new CultivationJob.CellWork(DecisionIdentifiers.next(), cycle.target(cell), cycle.layout().requireCell(cell), before,
                ResourceFieldCycle.WorkOutcome.PLANTED, WorkProgress.pending(sowingUnits(state, rules, site), tick), Optional.empty(), Optional.empty());
    }
    private static long sowingUnits(CultivationOwnerState state, FrontierRuleset rules, SubjectId site) {
        return rules.workCatalog().require(state.fields().declarations().get(site).kind().resourceKind(), WorkOperation.SOW).workUnits();
    }
    public enum FieldBoundary { SELECT_CELL, DELIVER, RETURN_TOOL, RESUME_CELL, WAIT_NEXT_SHIFT }

    /** Both route preparation and the owner use the same disposition of the held crop. */
    public static FieldBoundary fieldBoundary(FrontierRuleset rules, CultivationOwnerState state, CultivationJob job,
            SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, boolean ordinaryWork,
            boolean harvestDemand, int deliveryQuantity) {
        if (job.phase() == CultivationJob.Phase.SELECT_STORE) return FieldBoundary.DELIVER;
        var cargo = stock.resources().accounts().get(job.cargoAccount());
        int held = cargo == null ? 0 : cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        if (held >= deliveryQuantity) return FieldBoundary.DELIVER;
        var kind = state.fields().declarations().get(job.site()).kind();
        var partial = job.work().filter(work -> work.execution().isEmpty() && work.completed().isEmpty()
                && !work.progress().running() && work.progress().completedMilliWork() > 0 && !work.progress().complete()
                && currentCell(state, work));
        if (job.equipment().isEmpty()) {
            if (!economy.permissions().permits(ResidentWorkKind.AGRICULTURE, job.actor())) return FieldBoundary.RETURN_TOOL;
            if (partial.isPresent()) return ordinaryWork ? FieldBoundary.RESUME_CELL : FieldBoundary.WAIT_NEXT_SHIFT;
            return ordinaryWork && !CultivationStart.sowingCells(state, job.site(), job.actor(), 1).isEmpty()
                    ? FieldBoundary.SELECT_CELL : FieldBoundary.RETURN_TOOL;
        }
        if (partial.isPresent() && economy.permissions().permits(ResidentWorkKind.AGRICULTURE, job.actor())
                && !tool.retired() && FieldEquipment.requirements(kind).serviceable(rules.tools(), tool.item()))
            return ordinaryWork ? FieldBoundary.RESUME_CELL : held > 0 ? FieldBoundary.DELIVER : FieldBoundary.WAIT_NEXT_SHIFT;
        // Retain an earned cell and deposit real cargo before releasing the exact claim.
        if (StationSupplyPlanning.maintenanceBacked(stock, tool))
            return held > 0 ? FieldBoundary.DELIVER : FieldBoundary.RETURN_TOOL;
        if (ordinaryWork && economy.permissions().permits(ResidentWorkKind.AGRICULTURE, job.actor())
                && !tool.retired() && FieldEquipment.requirements(kind).serviceable(rules.tools(), tool.item())
                && (CultivationStart.preparationAvailable(state, job.site())
                    || harvestDemand && CultivationProductionRequests.harvestAvailable(state, stock, job.site(),
                            CultivationProductionRequests.unfinishedLoad(rules, state, stock, job.actor()) > 0)))
            return FieldBoundary.SELECT_CELL;
        return held > 0 ? FieldBoundary.DELIVER : FieldBoundary.RETURN_TOOL;
    }

    /** Persist the dispatch decision before waiting for an asynchronous recipient.
     * Later demand/cohort changes cannot send this held harvest back to cell selection. */
    private static Optional<CultivationOwnerState.JobChanged> prepareDeposit(Input input, CultivationJob job) {
        var cargo = input.stock().resources().accounts().get(job.cargoAccount());
        if (cargo == null || cargo.lotQuantities().isEmpty()) return job.phase() == CultivationJob.Phase.SELECT_STORE
                ? change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_CELL, job.toolRequest(), job.work(), job.stock(), Optional.empty(), job.release(), input.tick())))
                : Optional.empty();
        var order = input.deposit().orElse(null);
        if (order != null && order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion
                && portion.sourceAccountId().equals(cargo.id()) && portion.lotQuantities().equals(cargo.lotQuantities()) && cargo.claimQuantities().isEmpty())
            return change(input, Optional.of(job.transition(CultivationJob.Phase.TO_STORE, Optional.empty(), job.work(), Optional.empty(), Optional.of(order), Optional.empty(), input.tick())));
        return job.phase() == CultivationJob.Phase.SELECT_STORE ? Optional.empty()
                : change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_STORE, Optional.empty(), job.work(), job.stock(), Optional.empty(), job.release(), input.tick())));
    }
    private static boolean hasCargo(ResourceStockState stock, CultivationJob job) {
        var cargo = stock.resources().accounts().get(job.cargoAccount());
        return cargo != null && !cargo.lotQuantities().isEmpty();
    }
    private static boolean currentCell(CultivationOwnerState state, CultivationJob.CellWork work) {
        var cycle = state.fields().cycle(work.target().siteId());
        return work.target().current(cycle) && work.before().equals(cycle.cell(work.target().cellId()));
    }
    private static Optional<CultivationOwnerState.JobChanged> depositBeforeReturn(Input input, CultivationJob job) {
        // SELECT_CELL owns cargo disposition. It returns the hoe only after its
        // cargo is gone and the actual window/tool condition still says stop.
        return change(input, Optional.of(job.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), job.release(), input.tick())));
    }
    private static Optional<CultivationOwnerState.JobChanged> releaseToolClaim(CultivationOwnerState state, Input input, CultivationJob job, ExactEquipmentState tool) {
        var release = new ExactEquipmentChange.Release(tool.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.EQUIPMENT_RELEASE,
                tool.acceptedSequences().getOrDefault(state.owner(), 0L) + 1), job.toolClaim().operation());
        return change(input, Optional.of(job.transition(CultivationJob.Phase.RELEASE_TOOL, Optional.of(release), Optional.empty(),
                job.stock(), Optional.empty(), Optional.empty(), input.tick())));
    }
    private static Optional<CultivationOwnerState.JobChanged> returnTool(Input input, CultivationJob job) {
        return change(input, Optional.of(job.transition(job.equipment().isEmpty() ? CultivationJob.Phase.CLEARING : CultivationJob.Phase.TO_RETURN_TOOL,
                Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), input.tick())));
    }
    private static Optional<CultivationOwnerState.JobChanged> selectCell(CultivationOwnerState state, FrontierRuleset rules,
            Input input, CultivationJob job, ExactEquipmentState tool, long tick) {
        if (job.work().filter(work -> work.execution().isEmpty() && work.completed().isEmpty() && !currentCell(state, work)).isPresent())
            return change(input, Optional.of(job.transition(job.phase(), job.toolRequest(), Optional.empty(), job.stock(), job.delivery(), job.release(), tick)));
        var next = fieldBoundary(rules, state, job, input.economy(), tool, input.stock(), input.ordinaryWork(),
                input.harvestDemand(), input.harvestDeliveryQuantity());
        if (next == FieldBoundary.DELIVER) return prepareDeposit(input, job);
        if (next == FieldBoundary.RETURN_TOOL) {
            // No other work here. The tool goes back only when no other field needs these hands either.
            // Someone sowing by hand holds no tool and simply finishes.
            if (tool != null && input.ordinaryWork() && input.economy().permissions().permits(ResidentWorkKind.AGRICULTURE, input.actor())
                    && !StationSupplyPlanning.maintenanceBacked(input.stock(), tool)) {
                var field = FieldWorkOffers.next(state, rules, input.stock(), job, tool, input.authority().profile().orElseThrow(),
                        input.body().body().location().supportingSurface(), input.harvestDemand(), tick);
                if (field.isPresent()) return change(input, Optional.of(job.movedTo(field.orElseThrow(), tick)));
            }
            return returnTool(input, job);
        }
        if (next == FieldBoundary.WAIT_NEXT_SHIFT) return Optional.empty();
        if (next == FieldBoundary.RESUME_CELL) return change(input, Optional.of(job.phase(CultivationJob.Phase.TO_CELL, tick)));
        // A column capture may invalidate saved labour during unloading.
        // Retire that cursor before requesting selection: the adapter
        // deliberately does not prepare a second cell for retained work.
        if (job.work().filter(work -> work.execution().isEmpty() && work.completed().isEmpty()).isPresent())
            return change(input, Optional.of(job.transition(job.phase(), job.toolRequest(), Optional.empty(), job.stock(), job.delivery(), job.release(), tick)));
        var target = input.selection().orElse(null); if (target == null || !target.siteId().equals(job.site())) return Optional.empty();
        var cycle = state.fields().cycle(job.site());
        if (!target.current(cycle) || !FieldWorkDemand.allowed(cycle, target.cellId(), input.harvestDemand()) || state.jobs().values().stream().filter(value -> !value.actor().equals(input.actor()))
                .flatMap(value -> value.work().stream()).anyMatch(value -> value.target().siteId().equals(target.siteId()) && value.target().cellId().equals(target.cellId()))) return Optional.empty();
        var outcome = cycle.expectedWorkOutcome(target.cellId()); var before = cycle.cell(target.cellId());
        if (job.equipment().isEmpty()) {
            if (!CultivationStart.sowingAllowed(state, job.site(), target.cellId())) return Optional.empty();
            var sowing = sowingWork(state, rules, job.site(), target.cellId(), tick);
            return change(input, Optional.of(job.transition(CultivationJob.Phase.TO_CELL, Optional.empty(), Optional.of(sowing), Optional.empty(), Optional.empty(), Optional.empty(), tick)));
        } else if (!new CultivationToolSupport(state, input.stock(), rules, input.tools()).allows(tool.item().id(),
                state.fields().declarations().get(job.site()).kind(), before.soil(), outcome, input.selectedHarvestYield())) return Optional.empty();
        var sourceUse = outcome == ResourceFieldCycle.WorkOutcome.HARVESTED
                ? input.authority().profile().flatMap(worker -> CultivationProductionRequests.admission(input.stock(), state, job.site(), worker, tool.item(), rules, input.tools())
                        .forCell(target.cellId()).use())
                : Optional.<SourceProductionRequest.Use>empty();
        if (outcome == ResourceFieldCycle.WorkOutcome.HARVESTED && (sourceUse.isEmpty() || input.selectedHarvestYield() == 0)) return Optional.empty();
        var operation = operation(outcome, before); var definition = rules.workCatalog().require(state.fields().declarations().get(job.site()).kind().resourceKind(), operation);
        long units = outcome == ResourceFieldCycle.WorkOutcome.TILLED ? ResourceFieldCycle.Soil.catalog().step(before.soil()).workUnits(definition.workUnits()) : definition.workUnits();
        var work = new CultivationJob.CellWork(DecisionIdentifiers.next(), target, cycle.layout().requireCell(target.cellId()), before, outcome, WorkProgress.pending(units, tick), Optional.empty(), Optional.empty(), sourceUse,
                outcome == ResourceFieldCycle.WorkOutcome.HARVESTED ? input.selectedHarvestYield() : 0);
        return change(input, Optional.of(job.transition(CultivationJob.Phase.TO_CELL, Optional.empty(), Optional.of(work), job.stock(), Optional.empty(), Optional.empty(), tick)));
        }
    private static Optional<CultivationOwnerState.JobChanged> change(Input input, Optional<CultivationJob> next) { return Optional.of(new CultivationOwnerState.JobChanged(input.actor(), input.expected(), next)); }
    private static boolean arrived(Input input, SurfaceAnchor target) {
        return input.body().travel().isEmpty() && input.body().body().location().supportingSurface().equals(target)
                && (input.arrival().filter(value -> value.matches(input.body(), input.authority(), target)).isPresent()
                    || input.coldActor().filter(value -> value.actor().equals(input.body())).isPresent());
    }
}
