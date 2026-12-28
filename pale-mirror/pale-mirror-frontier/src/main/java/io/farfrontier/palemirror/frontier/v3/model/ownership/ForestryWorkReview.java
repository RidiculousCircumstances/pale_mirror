package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeFelling;

/** Pure forestry decisions over current independent owner views. Route choices
 * and physical observations are supplied; this never searches or mutates Minecraft. */
public final class ForestryWorkReview {
    private ForestryWorkReview() { }
    public record Input(SubjectId actor, Optional<ForestryJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
            SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival,
            Optional<OwnedWorkEffect.ColdResult> coldActor, Optional<ForestryJob> offer, Optional<ExactEquipmentChange> toolAction,
            Optional<ForestryJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer,
            Optional<ResourceStockColdChange.Transfer> coldTransfer, boolean transferUnavailable, boolean ordinaryWork, long tick, Optional<ShipmentEndpoint> toolReturn, boolean approachRejected,
            Optional<ForestryJob.Work> nextTree, Optional<SurfaceAnchor> alternateApproach, boolean nextTreePending, boolean exitReady,
            Optional<ForestryJob.Planting> planting, int fitnessPermille) {
        public Input {
            if (fitnessPermille < 1 || fitnessPermille > OrdinaryWorkReadiness.RESTED_PERMILLE) throw new IllegalArgumentException("invalid work fitness");
        }
        /** A rested worker. */
        public Input(SubjectId actor, Optional<ForestryJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
            SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival,
            Optional<OwnedWorkEffect.ColdResult> coldActor, Optional<ForestryJob> offer, Optional<ExactEquipmentChange> toolAction,
            Optional<ForestryJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer,
            Optional<ResourceStockColdChange.Transfer> coldTransfer, boolean transferUnavailable, boolean ordinaryWork, long tick, Optional<ShipmentEndpoint> toolReturn, boolean approachRejected,
            Optional<ForestryJob.Work> nextTree, Optional<SurfaceAnchor> alternateApproach, boolean nextTreePending, boolean exitReady,
            Optional<ForestryJob.Planting> planting) {
            this(actor, expected, authority, body, economy, tool, stock, arrival, coldActor, offer, toolAction, effect, deposit, transfer, coldTransfer, transferUnavailable, ordinaryWork, tick, toolReturn, approachRejected, nextTree, alternateApproach, nextTreePending, exitReady, planting, OrdinaryWorkReadiness.RESTED_PERMILLE);
        }
        /** The same facts for somebody working slower than when rested. */
        public Input fit(int permille) {
            return new Input(actor, expected, authority, body, economy, tool, stock, arrival, coldActor, offer, toolAction, effect, deposit, transfer, coldTransfer, transferUnavailable, ordinaryWork, tick, toolReturn, approachRejected, nextTree, alternateApproach, nextTreePending, exitReady, planting, permille);
        }
        public Input(SubjectId actor, Optional<ForestryJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
                SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival,
                Optional<OwnedWorkEffect.ColdResult> coldActor, Optional<ForestryJob> offer, Optional<ExactEquipmentChange> toolAction,
                Optional<ForestryJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer,
                Optional<ResourceStockColdChange.Transfer> coldTransfer, boolean transferUnavailable, boolean ordinaryWork, long tick,
                Optional<ShipmentEndpoint> toolReturn, boolean approachRejected, Optional<ForestryJob.Work> nextTree,
                Optional<SurfaceAnchor> alternateApproach, boolean nextTreePending) {
            this(actor, expected, authority, body, economy, tool, stock, arrival, coldActor, offer, toolAction, effect, deposit, transfer,
                    coldTransfer, transferUnavailable, ordinaryWork, tick, toolReturn, approachRejected, nextTree, alternateApproach, nextTreePending, false, Optional.empty());
        }
        public Input(SubjectId actor, Optional<ForestryJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
                SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival,
                Optional<OwnedWorkEffect.ColdResult> coldActor, Optional<ForestryJob> offer, Optional<ExactEquipmentChange> toolAction,
                Optional<ForestryJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer,
                Optional<ResourceStockColdChange.Transfer> coldTransfer, boolean transferUnavailable, boolean ordinaryWork,
                long tick, Optional<ShipmentEndpoint> toolReturn, boolean approachRejected) {
            this(actor, expected, authority, body, economy, tool, stock, arrival, coldActor, offer, toolAction, effect, deposit, transfer,
                    coldTransfer, transferUnavailable, ordinaryWork, tick, toolReturn, approachRejected, Optional.empty(), Optional.empty(), false);
        }
    }
    public static Optional<ForestryOwnerState.JobChanged> review(ForestryOwnerState state, FrontierRuleset rules, Input input) {
        var job = state.jobs().get(input.actor()); var authority = input.authority(); var tool = input.tool(); long tick = input.tick();
        if (!Optional.ofNullable(job).equals(input.expected()) || !authority.owner().subject().equals(input.actor()) || !authority.owner().world().equals(state.owner().world())
                || !input.body().body().owner().subject().equals(input.actor()) || !input.body().body().owner().world().equals(state.owner().world())
                || !input.economy().owner().subject().equals(state.owner().subject()) || !input.economy().owner().world().equals(state.owner().world()) || tick < 0) return Optional.empty();
        if (job == null) {
            var offered = input.offer().orElse(null);
            if (offered == null || !offered.actor().equals(input.actor()) || !authority.alive() || authority.current().isPresent() || authority.pending().isPresent()
                    || !authority.continuations().isEmpty() || !input.ordinaryWork() || !input.economy().permissions().permits(ResidentWorkKind.FORESTRY, input.actor())
                    || offered.admission().expectedGeneration() != authority.generation() || !offered.admission().operation().producer().equals(state.owner())
                    || offered.phase() != ForestryJob.Phase.ADMITTING || !offered.returnTo().equals(input.body().body().location().supportingSurface())
                    || !offered.toolClaim().target().equals(tool.owner()) || offered.toolClaim().expectedRevision() != tool.revision() || !offered.toolClaim().expectedItem().equals(tool.lastItem())
                    || tool.retired() || tool.nativePending() || tool.reservation().isPresent() || !rules.tools().serviceable(tool.item(), rules.forestry().tool())
                    || StationSupplyPlanning.maintenanceBacked(input.stock(), tool.owner().subject())) return Optional.empty();
            var work = offered.work().orElseThrow(); var source = state.sources().get(work.felling().tree().id());
            if (source == null || !work.felling().matchesCurrent(source.tree(), rules.forestry())
                    || TreeFelling.affordableLogs(source.tree(), tool.item(), rules) < work.felling().batch().effects().size()) return Optional.empty();
            return selectSource(state, rules, input, offered);
        }
        if (!job.toolClaim().target().equals(tool.owner()) || job.phase() == ForestryJob.Phase.EFFECT || job.phase() == ForestryJob.Phase.ACKNOWLEDGE) return Optional.empty();
        if (job.stock().isPresent()) {
            var request = job.stock().orElseThrow(); var stock = input.stock();
            if (request instanceof ResourceStockChange.Release && stock.accepted(request))
                return change(input, job.transition(job.phase(), job.toolRequest(), job.work(), Optional.empty(), job.delivery(), job.release(), tick));
            if (request instanceof ResourceStockChange.Transfer transferred) {
                var closed = Optional.ofNullable(stock.closed().get(state.owner())).filter(value -> value.observed().request().equals(transferred)).orElse(null);
                var unused = Optional.ofNullable(stock.unattempted().get(state.owner())).filter(value -> value.request().equals(transferred)).orElse(null);
                if (closed == null && unused == null) return Optional.empty();
                boolean applied = closed != null && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED;
                return change(input, job.transition(applied ? ForestryJob.Phase.DRAIN : ForestryJob.Phase.TO_STORE, job.toolRequest(), job.work(), release(request),
                        applied ? Optional.empty() : job.delivery(), job.release(), tick));
            }
            if (request instanceof ResourceStockColdChange.Transfer && stock.accepted(request))
                return change(input, job.transition(ForestryJob.Phase.DRAIN, job.toolRequest(), job.work(), release(request), Optional.empty(), job.release(), tick));
            if (!(request instanceof ResourceStockChange.Borrow loan) || !stock.accepted(loan)) return Optional.empty();
            boolean placing = job.phase() == ForestryJob.Phase.DEPOSIT;
            // A loan without a submitted effect must not pin an unloaded body:
            // COLD admission itself waits for this resource checkpoint to close.
            // Borrow is for immediate resource application, never for waiting on
            // route preparation. An invalidated exit must not retain the shared
            // client slot and block another worker's already-ready deposit.
            if (!authority.permitsActuation(loan.activity().execution()) || !placing && (job.phase() != ForestryJob.Phase.WORK || !input.exitReady())
                    || job.goal().filter(target -> arrived(input, target)).isEmpty())
                return change(input, job.transition(job.phase(), job.toolRequest(), job.work(), release(request), job.delivery(), job.release(), tick));
            if (placing && input.transferUnavailable())
                return change(input, job.transition(ForestryJob.Phase.DRAIN, job.toolRequest(), job.work(), release(request), Optional.empty(), job.release(), tick));
            if (placing && arrived(input, job.delivery().orElseThrow().station())) {
                if (input.coldTransfer().filter(value -> value.access().equals(loan) && value.order().equals(job.delivery().orElseThrow())
                        && input.coldActor().filter(actor -> actor.actor().equals(value.actor().state()) && actor.vacancy().equals(value.actor().vacancy())).isPresent()).isPresent())
                    return change(input, job.transition(job.phase(), job.toolRequest(), job.work(), Optional.of(input.coldTransfer().orElseThrow()), job.delivery(), job.release(), tick));
                if (input.transfer().isPresent()) {
                    var step = input.transfer().orElseThrow();
                    var transfer = new ResourceStockChange.Transfer(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER,
                            stock.operationSequences().getOrDefault(new ResourceStockState.Requester(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                            loan, step.observation().actuation(), job.delivery().orElseThrow(), step);
                    return change(input, job.transition(job.phase(), job.toolRequest(), job.work(), Optional.of(transfer), job.delivery(), job.release(), tick));
                }
            }
        }
        // Reference adoption is part of the resume handoff, before actuation
        // becomes available; settle old physical/stock work first.
        var successor = authority.resumptionSuccessor(state.owner(), job.admission().successor());
        if (successor.isPresent() && job.stock().isEmpty() && job.toolRequest().isEmpty()
                && job.work().filter(value -> value.execution().isPresent() || value.progress().running()).isEmpty())
            return resumed(state, rules, input, job, successor.orElseThrow());
        if (job.phase() == ForestryJob.Phase.RELEASING) return job.release().filter(authority::released).isPresent() || !authority.alive()
                ? Optional.of(new ForestryOwnerState.JobChanged(input.actor(), input.expected(), Optional.empty())) : Optional.empty();
        if (job.toolRequest().orElse(null) instanceof ExactEquipmentChange.Transfer transfer && !tool.nativePending()) {
            var closed = tool.lastClosedTransfer().filter(value -> value.observed().transfer().equals(transfer)).orElse(null);
            if (closed == null) return Optional.empty();
            return toolFinished(state, rules, input, job, transfer.visit().direction(), closed.observed().outcome() == ExactEquipmentChange.Outcome.APPLIED);
        }
        if (job.toolRequest().orElse(null) instanceof ColdEquipmentUse.Prepared transfer && !tool.nativePending()) {
            var closed = tool.coldUse().last().filter(value -> value.request().equals(transfer)).orElse(null);
            return closed == null ? Optional.empty() : toolFinished(state, rules, input, job, transfer.source().direction(), closed.applied());
        }
        if (job.phase() == ForestryJob.Phase.RESERVING_TOOL && tool.reservation().equals(Optional.of(job.toolClaim())))
            return change(input, job.transition(ForestryJob.Phase.TO_TOOL, Optional.empty(), job.work(), job.stock(), job.delivery(), Optional.empty(), tick));
        if (job.phase() == ForestryJob.Phase.RESERVING_TOOL && tool.claimLost(job.toolClaim()))
            return change(input, job.transition(ForestryJob.Phase.CLEARING, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick));
        if (job.phase() == ForestryJob.Phase.RELEASE_TOOL && tool.reservation().filter(value -> value.operation().equals(job.toolClaim().operation())).isEmpty())
            return change(input, job.transition(ForestryJob.Phase.CLEARING, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick));
        if (!authority.alive()) {
            var cargo = input.stock().resources().accounts().get(job.cargoAccount());
            boolean cargoReleased = cargo == null || cargo.lotQuantities().isEmpty() || !cargo.custody().equals(new ResourceCustody.Actor(input.actor()));
            if (!tool.nativePending() && tool.bodyCustodyReleased(input.actor()) && job.stock().isEmpty() && cargoReleased) {
                if (tool.reservation().equals(Optional.of(job.toolClaim()))) return releaseTool(input, job);
                return Optional.of(new ForestryOwnerState.JobChanged(input.actor(), input.expected(), Optional.empty()));
            }
            return Optional.empty();
        }
        var grant = job.activeGrant(authority).orElse(null);
        if (job.phase() == ForestryJob.Phase.ADMITTING) return grant == null ? Optional.empty()
                : change(input, job.transition(ForestryJob.Phase.RESERVING_TOOL, Optional.of(job.toolClaim()), job.work(), job.stock(), job.delivery(), Optional.empty(), tick));
        if (grant == null) {
            if (job.work().filter(value -> value.progress().running()).isPresent()) {
                var work = job.work().orElseThrow(); return change(input, job.transition(job.phase(), job.toolRequest(), Optional.of(work.labour(work.progress().pause(tick))), job.stock(), job.delivery(), job.release(), tick));
            }
            return Optional.empty();
        }
        if (!grant.execution().equals(job.admission().successor())) return resumed(state, rules, input, job, grant);
        // A source can be invalidated before this job borrows its tool. There
        // is then no return visit to perform; submitted transfers still settle
        // above, and an owned reservation must still be released normally.
        if ((job.phase() == ForestryJob.Phase.TO_RETURN_TOOL || job.phase() == ForestryJob.Phase.RETURN_TOOL)
                && job.toolRequest().isEmpty() && job.stock().isEmpty() && !tool.nativePending()
                && tool.item().custody().equals(new InventoryCustody.Actor(input.actor())) && input.toolReturn().isPresent()) {
            var destination = input.toolReturn().orElseThrow();
            if (!destination.equals(job.toolReturn()) && destination instanceof ShipmentEndpoint.Storage
                    && destination.settlementId().equals(state.owner().subject()) && input.stock().sources().containers().containsKey(destination.containerId()))
                return change(input, job.returning(destination, tick));
        }
        if ((job.phase() == ForestryJob.Phase.TO_RETURN_TOOL || job.phase() == ForestryJob.Phase.RETURN_TOOL)
                && job.toolRequest().isEmpty() && job.stock().isEmpty() && !tool.nativePending()
                && tool.bodyCustodyReleased(input.actor())
                && tool.reservation().filter(value -> value.operation().equals(job.toolClaim().operation())).isEmpty())
            return change(input, job.transition(ForestryJob.Phase.CLEARING, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick));
        if (input.approachRejected() && job.toolRequest().isEmpty() && job.stock().isEmpty() && !tool.nativePending()) {
            if (job.work().isPresent() && input.alternateApproach().isPresent()) {
                var work = job.work().orElseThrow();
                var source = state.sources().get(work.felling().tree().id());
                if (source != null && work.felling().matchesProgress(source.tree(), work.applied(), rules.forestry()))
                    return change(input, job.reapproach(input.alternateApproach().orElseThrow(), tick));
            }
            if ((job.phase() == ForestryJob.Phase.TO_TOOL || job.phase() == ForestryJob.Phase.TAKE_TOOL)
                    && tool.reservation().equals(Optional.of(job.toolClaim())) && tool.bodyCustodyReleased(input.actor()))
                return releaseTool(input, job);
            // Foliage can change its state under the axe; the next choice reads it again.
            if (job.phase() == ForestryJob.Phase.TO_TREE || job.phase() == ForestryJob.Phase.WORK
                    && job.work().filter(work -> work.felling().clearing() && work.execution().isEmpty()).isPresent()) return drain(input, job);
            if (job.phase() == ForestryJob.Phase.TO_STORE)
                return change(input, job.transition(ForestryJob.Phase.DRAIN, Optional.empty(), job.work(), Optional.empty(), Optional.empty(), Optional.empty(), tick));
        }
        // Cleanup has no destination: resource/tool receipts have settled.
        // Waiting for the pre-job position can retain a worker forever when
        // that optional contact is no longer reachable. Retire motion normally.
        if (job.phase() == ForestryJob.Phase.CLEARING) {
            if (input.body().travel().isPresent()) return Optional.empty();
            var released = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                    authority.acceptedSequences().getOrDefault(state.owner(), 0L) + 1), grant.execution().generation(), grant.execution());
            return change(input, job.transition(ForestryJob.Phase.RELEASING, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(released), tick));
        }
        if (job.phase() == ForestryJob.Phase.TO_TOOL || job.phase() == ForestryJob.Phase.TO_RETURN_TOOL) {
            if (!arrived(input, job.goal().orElseThrow())) return Optional.empty();
            return change(input, job.phase(job.phase() == ForestryJob.Phase.TO_TOOL ? ForestryJob.Phase.TAKE_TOOL : ForestryJob.Phase.RETURN_TOOL, tick));
        }
        if (job.phase() == ForestryJob.Phase.TAKE_TOOL || job.phase() == ForestryJob.Phase.RETURN_TOOL) {
            if (tool.nativePending() || job.toolRequest().isPresent()) return Optional.empty();
            boolean taking = job.phase() == ForestryJob.Phase.TAKE_TOOL;
            boolean held = !tool.retired() && tool.item().custody().equals(new InventoryCustody.Actor(input.actor()));
            if (taking && held) return toolFinished(state, rules, input, job, ActorContainerItemOrder.Direction.TAKE, true);
            if (!taking && !held && tool.reservation().equals(Optional.of(job.toolClaim()))) return releaseTool(input, job);
            var endpoint = taking ? job.toolClaim().source() : job.toolReturn(); var action = input.toolAction().orElse(null);
            var direction = taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE;
            if (action instanceof ExactEquipmentChange.Transfer transfer && transfer.endpoint().equals(endpoint) && transfer.target().equals(tool.owner())
                    && transfer.expectedRevision() == tool.revision() && transfer.expectedItem().equals(tool.lastItem()) && transfer.reservation().equals(job.toolClaim().operation())
                    && transfer.actuation().execution().equals(grant.execution()) && transfer.visit().direction() == direction && arrived(input, endpoint.station())
                    || action instanceof ColdEquipmentUse.Prepared cold && cold.source().endpoint().equals(endpoint) && cold.current(tool) && cold.reservation().equals(job.toolClaim().operation())
                        && cold.activity().equals(grant) && input.coldActor().filter(actor -> actor.actor().equals(cold.actor()) && actor.vacancy().equals(cold.vacancy())).isPresent()
                        && cold.source().direction() == direction && arrived(input, endpoint.station()))
                return change(input, job.transition(job.phase(), Optional.of(action), job.work(), job.stock(), job.delivery(), job.release(), tick));
            return Optional.empty();
        }
        if (job.phase() == ForestryJob.Phase.TO_STORE) return arrived(input, job.delivery().orElseThrow().station()) ? change(input, job.phase(ForestryJob.Phase.DEPOSIT, tick)) : Optional.empty();
        if (job.phase() == ForestryJob.Phase.DEPOSIT) return !arrived(input, job.delivery().orElseThrow().station())
                ? change(input, job.phase(ForestryJob.Phase.TO_STORE, tick)) : borrow(state, input, job, grant);
        if (job.phase().planting()) {
            var planting = job.planting().orElseThrow();
            if (planting.progress().complete() || !input.ordinaryWork() || !input.economy().permissions().permits(ResidentWorkKind.FORESTRY, input.actor())
                    || !planting.current(state) || input.approachRejected() && job.phase() == ForestryJob.Phase.TO_GROVE) return drain(input, job);
            if (!arrived(input, planting.station())) return job.phase() == ForestryJob.Phase.TO_GROVE ? Optional.empty()
                    : change(input, job.plant(ForestryJob.Phase.TO_GROVE, planting.labour(WorkProgress.pending(planting.progress().requiredMilliWork() / 1_000, tick)), tick));
            var progress = planting.progress();
            if (progress.running()) return tick < progress.activeUntilTick() ? Optional.empty()
                    : change(input, job.plant(ForestryJob.Phase.PLANT, planting.labour(progress.pause(tick)), tick));
            var definition = rules.workCatalog().require(state.sources().get(planting.trees().getFirst()).tree().declaration().logs().block(0).kind(), WorkOperation.EXTRACT);
            return change(input, job.plant(ForestryJob.Phase.PLANT, planting.labour(progress.resume(tick,
                    ResidentWorkStatistics.slowed(ResidentWorkStatistics.speedPermille(authority.profile().orElseThrow(), definition, rules.workCatalog()), input.fitnessPermille()),
                    SettlementDailySchedule.from(rules.residentLife()).nextWindowBoundaryAfter(tick))), tick));
        }
        if (job.phase() == ForestryJob.Phase.DRAIN) {
            var cargo = input.stock().resources().accounts().get(job.cargoAccount());
            boolean mayContinue = input.ordinaryWork() && input.economy().permissions().permits(ResidentWorkKind.FORESTRY, input.actor())
                    && !StationSupplyPlanning.maintenanceBacked(input.stock(), job.toolClaim().target().subject())
                    && !tool.retired() && !tool.nativePending() && tool.reservation().equals(Optional.of(job.toolClaim()))
                    && tool.item().custody().equals(new InventoryCustody.Actor(input.actor()))
                    && rules.tools().serviceable(tool.item(), rules.forestry().tool());
            if (cargo != null && !cargo.lotQuantities().isEmpty()) {
                // Fill the hands before the walk home. The tree must still be wanted and must fit.
                if (job.work().isEmpty() && mayContinue) {
                    if (input.nextTreePending()) return Optional.empty();
                    var load = TimberContinuation.load(input.stock(), job);
                    var joined = input.nextTree().filter(next -> currentNextTree(state, rules, grant.execution(), tool.item(), next)
                                    && TimberContinuation.fits(rules, load, state.sources().get(next.felling().tree().id()).tree()))
                            .flatMap(next -> selectSource(state, rules, input, job.transition(ForestryJob.Phase.TO_TREE, Optional.empty(), Optional.of(next),
                                    Optional.empty(), Optional.empty(), Optional.empty(), tick)));
                    if (joined.isPresent()) return joined;
                }
                var order = input.deposit().orElse(null);
                if (order == null || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion) || !portion.sourceAccountId().equals(cargo.id())
                        || !portion.lotQuantities().equals(cargo.lotQuantities()) || !cargo.claimQuantities().isEmpty()) return Optional.empty();
                return change(input, job.transition(ForestryJob.Phase.TO_STORE, Optional.empty(), job.work(), Optional.empty(), Optional.of(order), Optional.empty(), tick));
            }
            if (canResumeAfterDeposit(rules, state, job, input.economy(), tool, input.stock()))
                return input.ordinaryWork() ? change(input, job.phase(ForestryJob.Phase.TO_TREE, tick)) : Optional.empty();
            if (mayContinue) {
                // Hands are free and the store is near: the saplings brought home go out before the next tree is sought.
                var planting = input.planting().filter(value -> job.work().isEmpty() && value.current(state)).orElse(null);
                if (planting != null) return change(input, job.plant(ForestryJob.Phase.TO_GROVE, planting, tick));
                if (input.nextTreePending()) return Optional.empty();
                var next = input.nextTree().orElse(null);
                if (next == null) return returnTool(input, job);
                if (currentNextTree(state, rules, grant.execution(), tool.item(), next))
                    return selectSource(state, rules, input, job.transition(ForestryJob.Phase.TO_TREE, Optional.empty(), Optional.of(next),
                            Optional.empty(), Optional.empty(), Optional.empty(), tick));
            }
            return returnTool(input, job);
        }
        if (job.phase() != ForestryJob.Phase.TO_TREE && job.phase() != ForestryJob.Phase.WORK) return Optional.empty();
        var work = job.work().orElseThrow(); var source = state.sources().get(work.felling().tree().id());
        if (!input.economy().permissions().permits(ResidentWorkKind.FORESTRY, input.actor()) || source == null
                || tool.retired() || !rules.tools().serviceable(tool.item(), rules.forestry().tool())) return drain(input, job);
        if (!work.felling().matchesProgress(source.tree(), work.applied(), rules.forestry())) return drain(input, job);
        if (!input.ordinaryWork()) {
            // DRAIN has no movement goal. Keep the admitted source and axe so
            // the next work window resumes this visit instead of paying the
            // whole pickup/approach again. Meals retain the same continuation.
            var paused = work.labour(work.progress().pause(tick));
            return change(input, job.transition(ForestryJob.Phase.DRAIN, Optional.empty(), Optional.of(paused),
                    job.stock().flatMap(ForestryWorkReview::release), Optional.empty(), Optional.empty(), tick));
        }
        boolean attending = arrived(input, work.felling().batch().workStation())
                && (input.arrival().isPresent() && source.surface().filter(value -> value.cold() || !value.loading().isEmpty()).isEmpty()
                    || input.coldActor().isPresent() && source.surface().filter(value -> value.permitsCold(source.tree())).isPresent());
        if (job.phase() == ForestryJob.Phase.TO_TREE && !attending) {
            // A pending approach is not a failed tree. Let an already prepared
            // alternative replace only untouched work, retaining the actor and axe.
            var next = input.nextTree().orElse(null);
            if (canSelectAlternative(job) && input.body().travel().isEmpty() && next != null
                    && !tool.nativePending() && tool.reservation().equals(Optional.of(job.toolClaim()))
                    && tool.item().custody().equals(new InventoryCustody.Actor(input.actor()))
                    && currentNextTree(state, rules, grant.execution(), tool.item(), next)
                    && TimberContinuation.fits(rules, TimberContinuation.load(input.stock(), job), state.sources().get(next.felling().tree().id()).tree()))
                return selectSource(state, rules, input, new ForestryJob(job.admission(), job.phase(), job.toolClaim(), job.toolReturn(), job.returnSlot(),
                        Optional.empty(), Optional.of(next), Optional.empty(), Optional.empty(), job.returnTo(), job.release(),
                        Math.incrementExact(job.movementRevision()), tick, job.sourceUse()));
            return Optional.empty();
        }
        var progress = work.progress();
        // Reaching a cutting contact does not prove an exit survives the cut.
        // Preparation may keep computing; arrival alone must not start felling.
        if (job.phase() == ForestryJob.Phase.TO_TREE && !input.exitReady()) return Optional.empty();
        if (!attending) return progress.running() ? change(input, job.transition(job.phase(), job.toolRequest(), Optional.of(work.labour(progress.pause(tick))), job.stock(), job.delivery(), job.release(), tick)) : Optional.empty();
        if (!tool.reservation().equals(Optional.of(job.toolClaim())) || tool.nativePending() || !tool.item().custody().equals(new InventoryCustody.Actor(input.actor()))) return Optional.empty();
        if (progress.running() && tick < progress.activeUntilTick()) return Optional.empty();
        if (progress.running()) progress = progress.pause(tick);
        if (!progress.equals(work.progress())) return change(input, job.transition(job.phase(), job.toolRequest(), Optional.of(work.labour(progress)), job.stock(), job.delivery(), job.release(), tick));
        if (progress.complete()) {
            if (job.phase() == ForestryJob.Phase.TO_TREE) return change(input, job.phase(ForestryJob.Phase.WORK, tick));
            if (!input.exitReady()) return Optional.empty();
            if (job.stock().isEmpty()) return borrow(state, input, job, grant);
            var prepared = input.effect().orElse(null);
            if (prepared == null || !prepared.worker().equals(grant) || !prepared.tool().before().equals(tool.item()) || prepared.tool().wear() != rules.forestry().tool().wear()
                    || !prepared.access().equals(job.stock().orElseThrow()) || prepared.cargo().filter(cargo -> !cargo.account().equals(job.cargoAccount())).isPresent()
                    || !(prepared.hot().filter(hot -> input.arrival().filter(value -> value.observation().actuation().equals(hot)).isPresent()).isPresent()
                        || prepared.cold().isPresent() && prepared.cold().equals(input.coldActor()))) return Optional.empty();
            var ready = work.prepare(prepared);
            if (prepared.cold().isPresent()) ready = ready.finish(OwnedForestryWork.completion(job, prepared, tool, input.stock(), Optional.empty()));
            return change(input, job.transition(ForestryJob.Phase.EFFECT, Optional.empty(), Optional.of(ready), job.stock(), job.delivery(), job.release(), tick));
        }
        var definition = rules.workCatalog().require(work.felling().batch().effects().getFirst().definition().before().kind(), WorkOperation.EXTRACT);
        int rate = ToolWorkRate.speedPermille(ResidentWorkStatistics.slowed(ResidentWorkStatistics.speedPermille(authority.profile().orElseThrow(), definition, rules.workCatalog()), input.fitnessPermille()), rules.tools(), tool.item(), rules.forestry().tool());
        progress = progress.resume(tick, rate, SettlementDailySchedule.from(rules.residentLife()).nextWindowBoundaryAfter(tick));
        return change(input, job.transition(ForestryJob.Phase.WORK, job.toolRequest(), Optional.of(work.labour(progress)), job.stock(), job.delivery(), job.release(), tick));
    }
    private static Optional<ForestryOwnerState.JobChanged> resumed(ForestryOwnerState state, FrontierRuleset rules, Input input, ForestryJob job, ResidentAuthorityState.Grant grant) {
        if (job.stock().isPresent() || job.toolRequest().isPresent()) return Optional.empty();
        var work = Optional.<ForestryJob.Work>empty();
        if (job.work().isPresent()) {
            var prior = job.work().orElseThrow(); var source = state.sources().get(prior.felling().tree().id());
            if (source != null && prior.felling().matchesProgress(source.tree(), prior.applied(), rules.forestry())) work = Optional.of(new ForestryJob.Work(
                    prior.felling().resumed(source.tree(), grant.execution(), job.id().value() + "/resume-" + grant.execution().generation(),
                        prior.applied(), rules.forestry()),
                    0, prior.progress().pause(input.tick()), Optional.empty(), Optional.empty()));
        }
        var phase = job.phase() == ForestryJob.Phase.RELEASING ? ForestryJob.Phase.CLEARING
                : job.phase().planting() || job.work().isPresent() && work.isEmpty() ? ForestryJob.Phase.DRAIN : job.phase();
        var next = new ForestryJob(grant.request(), phase, job.toolClaim(), job.toolReturn(), job.returnSlot(), job.toolRequest(), work, job.stock(), job.delivery(), job.returnTo(), Optional.empty(), job.movementRevision() + 1,
            input.tick(), job.sourceUse());
        return change(input, next);
    }
    private static Optional<ForestryOwnerState.JobChanged> toolFinished(ForestryOwnerState state, FrontierRuleset rules, Input input, ForestryJob job, ActorContainerItemOrder.Direction direction, boolean applied) {
        boolean pickedUp = direction == ActorContainerItemOrder.Direction.TAKE && applied;
        var retained = pickedUp ? job.work().filter(work -> {
            var source = state.sources().get(work.felling().tree().id());
            return source != null && !input.tool().retired()
                    && input.economy().permissions().permits(ResidentWorkKind.FORESTRY, input.actor())
                    && work.felling().batch().execution().equals(job.admission().successor())
                    && !work.progress().running() && work.completed().isEmpty() && work.execution().isEmpty()
                    && work.applied() < work.felling().batch().effects().size()
                    && work.felling().matchesProgress(source.tree(), work.applied(), rules.forestry())
                    && (work.felling().clearing() || TreeFelling.affordableLogs(source.tree(), input.tool().item(), rules)
                        >= work.felling().batch().effects().size() - work.applied());
        }) : job.work();
        var next = direction == ActorContainerItemOrder.Direction.TAKE
                ? applied ? retained.isPresent() && input.ordinaryWork() ? ForestryJob.Phase.TO_TREE : ForestryJob.Phase.DRAIN : ForestryJob.Phase.TO_TOOL
                : applied ? ForestryJob.Phase.RETURN_TOOL : ForestryJob.Phase.TO_RETURN_TOOL;
        // Pickup completes the first leg of the admitted work. Losing that
        // intent here forces another whole-forest search before any useful work.
        return change(input, job.transition(next, Optional.empty(), retained,
                job.stock(), job.delivery(), job.release(), input.tick()));
    }
    private static Optional<ForestryOwnerState.JobChanged> releaseTool(Input input, ForestryJob job) {
        var request = new ExactEquipmentChange.Release(input.tool().owner(), new OwnerOperationId(job.admission().operation().producer(), OwnerOperationId.Kind.EQUIPMENT_RELEASE,
                input.tool().acceptedSequences().getOrDefault(job.admission().operation().producer(), 0L) + 1), job.toolClaim().operation());
        return change(input, job.transition(ForestryJob.Phase.RELEASE_TOOL, Optional.of(request), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), input.tick()));
    }
    private static Optional<ForestryOwnerState.JobChanged> returnTool(Input input, ForestryJob job) {
        return change(input, job.transition(ForestryJob.Phase.TO_RETURN_TOOL, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), input.tick()));
    }

    /** A prepared route can be used only while this exact tree work is still available. */
    public static boolean currentNextTree(ForestryOwnerState state, FrontierRuleset rules, ActorExecutionId execution,
            ExactItemStack tool, ForestryJob.Work work) {
        var tree = work.felling().tree().id();
        var source = state.sources().get(tree);
        return source != null && work.felling().batch().execution().equals(execution) && work.applied() == 0
                && work.felling().matchesCurrent(source.tree(), rules.forestry())
                && (work.felling().clearing() ? rules.tools().serviceable(tool, rules.forestry().tool())
                    : TreeFelling.affordableLogs(source.tree(), tool, rules) >= work.felling().batch().effects().size())
                && state.jobs().values().stream().flatMap(job -> job.work().stream())
                        .noneMatch(current -> current.felling().tree().id().equals(tree));
    }

    /** Alternatives are advisory until the owner accepts them. Never replace
     * paid cutting, an effect or a pending stock/tool operation. */
    public static boolean canSelectAlternative(ForestryJob job) {
        return job != null && job.phase() == ForestryJob.Phase.TO_TREE
                && job.stock().isEmpty() && job.toolRequest().isEmpty()
                && job.work().filter(ForestryWorkReview::unworked).isPresent();
    }

    /** Reused by source publication; only an actual retained cut supports the
     * source while delivery is in progress, never an unrelated return trip. */
    public static boolean canResumeAfterDeposit(FrontierRuleset rules, ForestryOwnerState state, ForestryJob job,
            SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock) {
        var work = job.work().orElse(null);
        if (work == null || tool == null || !economy.permissions().permits(ResidentWorkKind.FORESTRY, job.actor())) return false;
        var source = state.sources().get(work.felling().tree().id());
        return source != null && work.felling().matchesProgress(source.tree(), work.applied(), rules.forestry())
                && !tool.retired() && rules.tools().serviceable(tool.item(), rules.forestry().tool())
                && !(unworked(work) && (tool.nativePending() || !tool.item().custody().equals(new InventoryCustody.Actor(job.actor()))
                    || StationSupplyPlanning.maintenanceBacked(stock, job.toolClaim().target().subject())));
    }
    private static boolean unworked(ForestryJob.Work work) {
        return work.applied() == 0 && !work.progress().running() && work.progress().completedMilliWork() == 0
                && work.execution().isEmpty() && work.completed().isEmpty();
    }

    private static Optional<ForestryOwnerState.JobChanged> drain(Input input, ForestryJob job) {
        return change(input, job.transition(ForestryJob.Phase.DRAIN, Optional.empty(), Optional.empty(), job.stock().flatMap(ForestryWorkReview::release), Optional.empty(), Optional.empty(), input.tick()));
    }
    public static Optional<ResourceStockChange> release(ResourceStockChange use) {
        var access = ForestryJob.access(use);
        return Optional.of(new ResourceStockChange.Release(access.target(), new OwnerOperationId(access.client(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access));
    }
    private static Optional<ForestryOwnerState.JobChanged> borrow(ForestryOwnerState state, Input input, ForestryJob job, ResidentAuthorityState.Grant grant) {
        if (job.stock().isPresent() || state.jobs().values().stream().anyMatch(value -> value.stock().isPresent()) || input.stock().access().containsKey(state.owner()) || input.stock().pending().containsKey(state.owner())) return Optional.empty();
        var access = new ResourceStockChange.Borrow(input.stock().owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_BORROW,
                input.stock().accessSequences().getOrDefault(state.owner(), 0L) + 1), state.owner(), grant);
        return change(input, job.transition(job.phase(), job.toolRequest(), job.work(), Optional.of(access), job.delivery(), job.release(), input.tick()));
    }
    private static Optional<ForestryOwnerState.JobChanged> selectSource(ForestryOwnerState state, FrontierRuleset rules, Input input, ForestryJob next) {
        if (next.sourceUse().isPresent()) {
            var request = TimberProductionRequests.bind(input.stock(), state, input.authority().profile().orElseThrow(), input.tool().item(), rules, next.work().orElseThrow());
            if (request.isEmpty()) return Optional.empty();
            next = next.withSourceUse(request.orElseThrow().use());
        }
        return change(input, next);
    }
    private static Optional<ForestryOwnerState.JobChanged> change(Input input, ForestryJob next) {
        return Optional.of(new ForestryOwnerState.JobChanged(input.actor(), input.expected(), Optional.of(next)));
    }
    private static boolean arrived(Input input, SurfaceAnchor target) {
        return input.body().travel().isEmpty() && input.body().body().location().supportingSurface().equals(target)
                && (input.arrival().filter(value -> value.matches(input.body(), input.authority(), target)).isPresent() || input.coldActor().filter(value -> value.actor().equals(input.body())).isPresent());
    }
}
