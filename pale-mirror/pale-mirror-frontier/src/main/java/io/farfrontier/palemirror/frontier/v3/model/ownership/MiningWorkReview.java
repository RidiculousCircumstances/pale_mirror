package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** Pure mining decisions over current independent owner views. Route choices
 * and physical observations are supplied; this never searches or mutates Minecraft. */
public final class MiningWorkReview {
    private MiningWorkReview() { }
    public record Input(SubjectId actor, Optional<MiningJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
            SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival,
            Optional<OwnedWorkEffect.ColdResult> coldActor, Optional<MiningJob> offer, Optional<ExactEquipmentChange> toolAction,
            Optional<MiningJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer,
            Optional<ResourceStockColdChange.Transfer> coldTransfer, boolean transferUnavailable, boolean ordinaryWork, long tick, Optional<ShipmentEndpoint> toolReturn,
            Optional<ActivityRouteRefusal> routeRefusal, int fitnessPermille) {
        public Input {
            if (fitnessPermille < 1 || fitnessPermille > OrdinaryWorkReadiness.RESTED_PERMILLE) throw new IllegalArgumentException("invalid work fitness");
        }
        /** A rested worker. */
        public Input(SubjectId actor, Optional<MiningJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
            SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival,
            Optional<OwnedWorkEffect.ColdResult> coldActor, Optional<MiningJob> offer, Optional<ExactEquipmentChange> toolAction,
            Optional<MiningJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer,
            Optional<ResourceStockColdChange.Transfer> coldTransfer, boolean transferUnavailable, boolean ordinaryWork, long tick, Optional<ShipmentEndpoint> toolReturn,
            Optional<ActivityRouteRefusal> routeRefusal) {
            this(actor, expected, authority, body, economy, tool, stock, arrival, coldActor, offer, toolAction, effect, deposit, transfer, coldTransfer, transferUnavailable, ordinaryWork, tick, toolReturn, routeRefusal, OrdinaryWorkReadiness.RESTED_PERMILLE);
        }
        /** The same facts for somebody working slower than when rested. */
        public Input fit(int permille) {
            return new Input(actor, expected, authority, body, economy, tool, stock, arrival, coldActor, offer, toolAction, effect, deposit, transfer, coldTransfer, transferUnavailable, ordinaryWork, tick, toolReturn, routeRefusal, permille);
        }
        public Input(SubjectId actor, Optional<MiningJob> expected, ResidentAuthorityState authority, ActorBodyOwnerState body,
                SettlementEconomyState economy, ExactEquipmentState tool, ResourceStockState stock, Optional<ActorStationArrival> arrival,
                Optional<OwnedWorkEffect.ColdResult> coldActor, Optional<MiningJob> offer, Optional<ExactEquipmentChange> toolAction,
                Optional<MiningJob.Execution> effect, Optional<ActorContainerItemOrder> deposit, Optional<ActorItemTransferStep> transfer,
                Optional<ResourceStockColdChange.Transfer> coldTransfer, boolean transferUnavailable, boolean ordinaryWork, long tick, Optional<ShipmentEndpoint> toolReturn) {
            this(actor, expected, authority, body, economy, tool, stock, arrival, coldActor, offer, toolAction, effect, deposit, transfer,
                    coldTransfer, transferUnavailable, ordinaryWork, tick, toolReturn, Optional.empty());
        }
    }
    public static Optional<ExtractionOwnerState.JobChanged> review(ExtractionOwnerState state, FrontierRuleset rules, Input input) {
        var job = state.jobs().get(input.actor()); var authority = input.authority(); var tool = input.tool(); long tick = input.tick();
        if (!Optional.ofNullable(job).equals(input.expected()) || !authority.owner().subject().equals(input.actor()) || !authority.owner().world().equals(state.owner().world())
                || !input.body().body().owner().subject().equals(input.actor()) || !input.body().body().owner().world().equals(state.owner().world())
                || !input.economy().owner().subject().equals(state.owner().subject()) || !input.economy().owner().world().equals(state.owner().world()) || tick < 0) return Optional.empty();
        if (job == null) {
            var offered = input.offer().orElse(null);
            if (offered == null || !offered.actor().equals(input.actor()) || !authority.alive() || authority.current().isPresent() || authority.pending().isPresent()
                    || !authority.continuations().isEmpty() || !input.ordinaryWork() || !input.economy().permissions().permits(ResidentWorkKind.EXTRACTION, input.actor())
                    || offered.admission().expectedGeneration() != authority.generation() || !offered.admission().operation().producer().equals(state.owner())
                    || offered.phase() != MiningJob.Phase.ADMITTING || !offered.returnTo().equals(input.body().body().location().supportingSurface())
                    || !offered.toolClaim().target().equals(tool.owner()) || offered.toolClaim().expectedRevision() != tool.revision() || !offered.toolClaim().expectedItem().equals(tool.lastItem())
                    || tool.retired() || tool.nativePending() || tool.reservation().isPresent() || !rules.tools().serviceable(tool.item(), offered.work().orElseThrow().extraction().definition().toolRequirement())) return Optional.empty();
            var work = offered.work().orElseThrow(); var source = state.sources().get(work.site());
            if (source == null || !work.matchesCurrent(source)) return Optional.empty();
            var use = input.authority().profile().flatMap(worker -> MiningProductionRequests.bind(work, worker, tool.item(), rules, input.stock(), state));
            if (use.isEmpty()) return Optional.empty();
            return change(input, offered.transition(offered.phase(), offered.toolRequest(), Optional.of(work.source(use.orElseThrow())),
                    offered.stock(), offered.delivery(), offered.release(), offered.changedAt()));
        }
        if (!job.toolClaim().target().equals(tool.owner()) || job.phase() == MiningJob.Phase.EFFECT || job.phase() == MiningJob.Phase.ACKNOWLEDGE) return Optional.empty();
        if (job.stock().isPresent()) {
            var request = job.stock().orElseThrow(); var stock = input.stock();
            if (request instanceof ResourceStockChange.Release && stock.accepted(request))
                return change(input, job.transition(job.phase(), job.toolRequest(), job.work(), Optional.empty(), job.delivery(), job.release(), tick));
            if (request instanceof ResourceStockChange.Transfer transferred) {
                var closed = Optional.ofNullable(stock.closed().get(state.owner())).filter(value -> value.observed().request().equals(transferred)).orElse(null);
                var unused = Optional.ofNullable(stock.unattempted().get(state.owner())).filter(value -> value.request().equals(transferred)).orElse(null);
                if (closed == null && unused == null) return Optional.empty();
                boolean applied = closed != null && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED;
                return change(input, job.transition(applied ? MiningJob.Phase.DRAIN : MiningJob.Phase.TO_STORE, job.toolRequest(), job.work(), MiningJob.releaseStock(request),
                        applied ? Optional.empty() : job.delivery(), job.release(), tick));
            }
            if (request instanceof ResourceStockColdChange.Transfer && stock.accepted(request))
                return change(input, job.transition(MiningJob.Phase.DRAIN, job.toolRequest(), job.work(), MiningJob.releaseStock(request), Optional.empty(), job.release(), tick));
            if (!(request instanceof ResourceStockChange.Borrow loan) || !stock.accepted(loan)) return Optional.empty();
            boolean placing = job.phase() == MiningJob.Phase.DEPOSIT;
            // Release only the unused loan; EFFECT/ACKNOWLEDGE and submitted
            // transfers above retain their existing consequence reconciliation.
            if (!authority.permitsActuation(loan.activity().execution()) || !placing && job.phase() != MiningJob.Phase.WORK
                    || job.goal().filter(target -> arrived(input, target)).isEmpty())
                return change(input, job.transition(job.phase(), job.toolRequest(), job.work(), MiningJob.releaseStock(request), job.delivery(), job.release(), tick));
            if (placing && input.transferUnavailable())
                return change(input, job.transition(MiningJob.Phase.DRAIN, job.toolRequest(), job.work(), MiningJob.releaseStock(request), Optional.empty(), job.release(), tick));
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
        if (job.phase() == MiningJob.Phase.RELEASING) return job.release().filter(authority::released).isPresent() || !authority.alive()
                ? Optional.of(new ExtractionOwnerState.JobChanged(input.actor(), input.expected(), Optional.empty())) : Optional.empty();
        if (job.toolRequest().orElse(null) instanceof ExactEquipmentChange.Transfer transfer && !tool.nativePending()) {
            var closed = tool.lastClosedTransfer().filter(value -> value.observed().transfer().equals(transfer)).orElse(null);
            if (closed == null) return Optional.empty();
            return toolFinished(input, job, transfer.visit().direction(), closed.observed().outcome() == ExactEquipmentChange.Outcome.APPLIED);
        }
        if (job.toolRequest().orElse(null) instanceof ColdEquipmentUse.Prepared transfer && !tool.nativePending()) {
            var closed = tool.coldUse().last().filter(value -> value.request().equals(transfer)).orElse(null);
            return closed == null ? Optional.empty() : toolFinished(input, job, transfer.source().direction(), closed.applied());
        }
        // Cancellation preserves an already submitted loan operation until
        // its owner publication settles it. A late Reserve must not outlive
        // the draining job that is still responsible for releasing it.
        if (job.phase() == MiningJob.Phase.DRAIN && job.toolRequest().orElse(null) instanceof ExactEquipmentChange.Reserve reserve) {
            if (!tool.reservation().equals(Optional.of(reserve)) && !tool.claimLost(reserve)) return Optional.empty();
            return change(input, job.transition(job.phase(), Optional.empty(), job.work(), job.stock(), job.delivery(), job.release(), tick));
        }
        if (job.phase() == MiningJob.Phase.RESERVING_TOOL && tool.reservation().equals(Optional.of(job.toolClaim())))
            return change(input, job.transition(MiningJob.Phase.TO_TOOL, Optional.empty(), job.work(), job.stock(), job.delivery(), Optional.empty(), tick));
        if (job.phase() == MiningJob.Phase.RESERVING_TOOL && tool.claimLost(job.toolClaim()))
            return change(input, job.transition(MiningJob.Phase.CLEARING, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick));
        if (job.phase() == MiningJob.Phase.RELEASE_TOOL && tool.reservation().filter(value -> value.operation().equals(job.toolClaim().operation())).isEmpty())
            return change(input, job.transition(MiningJob.Phase.CLEARING, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick));
        if (!authority.alive()) {
            boolean cargoReleased = job.cargoAccounts().stream().map(input.stock().resources().accounts()::get).allMatch(cargo ->
                    cargo == null || cargo.lotQuantities().isEmpty() || !cargo.custody().equals(new ResourceCustody.Actor(input.actor())));
            if (!tool.nativePending() && tool.bodyCustodyReleased(input.actor()) && job.stock().isEmpty() && cargoReleased) {
                if (tool.reservation().equals(Optional.of(job.toolClaim()))) return releaseTool(input, job);
                return Optional.of(new ExtractionOwnerState.JobChanged(input.actor(), input.expected(), Optional.empty()));
            }
            return Optional.empty();
        }
        var grant = job.activeGrant(authority).orElse(null);
        if (job.phase() == MiningJob.Phase.ADMITTING) return grant == null ? Optional.empty()
                : change(input, job.transition(MiningJob.Phase.RESERVING_TOOL, Optional.of(job.toolClaim()), job.work(), job.stock(), job.delivery(), Optional.empty(), tick));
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
        if ((job.phase() == MiningJob.Phase.TO_RETURN_TOOL || job.phase() == MiningJob.Phase.RETURN_TOOL)
                && job.toolRequest().isEmpty() && job.stock().isEmpty() && !tool.nativePending()
                && tool.item().custody().equals(new InventoryCustody.Actor(input.actor())) && input.toolReturn().isPresent()) {
            var destination = input.toolReturn().orElseThrow();
            if (!destination.equals(job.toolReturn()) && destination instanceof ShipmentEndpoint.Storage
                    && destination.settlementId().equals(state.owner().subject()) && input.stock().sources().containers().containsKey(destination.containerId()))
                return change(input, job.returning(destination, tick));
        }
        if ((job.phase() == MiningJob.Phase.TO_RETURN_TOOL || job.phase() == MiningJob.Phase.RETURN_TOOL)
                && job.toolRequest().isEmpty() && job.stock().isEmpty() && !tool.nativePending()
                && tool.bodyCustodyReleased(input.actor())
                && tool.reservation().filter(value -> value.operation().equals(job.toolClaim().operation())).isEmpty())
            return change(input, job.transition(MiningJob.Phase.CLEARING, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), tick));
        boolean refused = job.movementOrder().filter(order -> input.routeRefusal().filter(refusal -> refusal.current(authority, input.body(), order)).isPresent())
                .filter(order -> !arrived(input, order.legalStations().getFirst())).isPresent();
        if (refused && job.toolRequest().isEmpty() && job.stock().isEmpty() && !tool.nativePending()) {
            if (job.phase() == MiningJob.Phase.TO_TOOL && tool.bodyCustodyReleased(input.actor())) {
                if (tool.reservation().equals(Optional.of(job.toolClaim()))) return releaseTool(input, job);
                return change(input, job.transition(MiningJob.Phase.CLEARING, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), tick));
            }
            if (job.phase() == MiningJob.Phase.TO_FACE && job.work().filter(work -> work.execution().isEmpty() && work.completed().isEmpty()).isPresent())
                return drain(input, job);
            if (job.phase() == MiningJob.Phase.TO_STORE)
                return change(input, job.transition(MiningJob.Phase.DRAIN, Optional.empty(), job.work(), Optional.empty(), Optional.empty(), Optional.empty(), tick));
        }
        // Cleanup has no destination: resource/tool receipts have settled.
        // Waiting for the pre-job position can retain a worker forever when
        // that optional contact is no longer reachable. Retire motion normally.
        if (job.phase() == MiningJob.Phase.CLEARING) {
            if (input.body().travel().isPresent()) return Optional.empty();
            var released = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                    authority.acceptedSequences().getOrDefault(state.owner(), 0L) + 1), grant.execution().generation(), grant.execution());
            return change(input, job.transition(MiningJob.Phase.RELEASING, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(released), tick));
        }
        if (job.phase() == MiningJob.Phase.TO_TOOL || job.phase() == MiningJob.Phase.TO_RETURN_TOOL) {
            if (!arrived(input, job.goal().orElseThrow())) return Optional.empty();
            return change(input, job.phase(job.phase() == MiningJob.Phase.TO_TOOL ? MiningJob.Phase.TAKE_TOOL : MiningJob.Phase.RETURN_TOOL, tick));
        }
        if (job.phase() == MiningJob.Phase.TAKE_TOOL || job.phase() == MiningJob.Phase.RETURN_TOOL) {
            if (tool.nativePending() || job.toolRequest().isPresent()) return Optional.empty();
            boolean taking = job.phase() == MiningJob.Phase.TAKE_TOOL;
            boolean held = !tool.retired() && tool.item().custody().equals(new InventoryCustody.Actor(input.actor()));
            if (taking && held) return change(input, job.phase(MiningJob.Phase.TO_FACE, tick));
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
        if (job.phase() == MiningJob.Phase.TO_STORE) return arrived(input, job.delivery().orElseThrow().station()) ? change(input, job.phase(MiningJob.Phase.DEPOSIT, tick)) : Optional.empty();
        if (job.phase() == MiningJob.Phase.DEPOSIT) return !arrived(input, job.delivery().orElseThrow().station())
                ? change(input, job.phase(MiningJob.Phase.TO_STORE, tick)) : borrow(state, input, job, grant);
        if (job.phase() == MiningJob.Phase.DRAIN) {
            if (job.toolRequest().isPresent()) return Optional.empty();
            if (job.work().isPresent() && !input.economy().permissions().permits(ResidentWorkKind.EXTRACTION, input.actor()))
                return change(input, job.transition(MiningJob.Phase.DRAIN, job.toolRequest(), Optional.empty(), job.stock(), job.delivery(), job.release(), tick));
            var cargo = job.loadedCargo(input.stock().resources()).map(input.stock().resources().accounts()::get).orElse(null);
            if (cargo != null) {
                var order = input.deposit().orElse(null);
                if (order == null || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion) || !portion.sourceAccountId().equals(cargo.id())
                        || !portion.lotQuantities().equals(cargo.lotQuantities()) || !cargo.claimQuantities().isEmpty()) return Optional.empty();
                return change(input, job.transition(MiningJob.Phase.TO_STORE, Optional.empty(), job.work(), Optional.empty(), Optional.of(order), Optional.empty(), tick));
            }
            if (OwnedMiningWork.canResumeAfterDeposit(rules, state, job, input.economy(), tool))
                return input.ordinaryWork() ? change(input, job.transition(MiningJob.Phase.TO_FACE, Optional.empty(), job.work(),
                        Optional.empty(), Optional.empty(), Optional.empty(), tick)) : Optional.empty();
            return change(input, job.transition(MiningJob.Phase.TO_RETURN_TOOL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), tick));
        }
        if (job.phase() != MiningJob.Phase.TO_FACE && job.phase() != MiningJob.Phase.WORK) return Optional.empty();
        var work = job.work().orElseThrow(); var source = state.sources().get(work.site());
        if (!input.economy().permissions().permits(ResidentWorkKind.EXTRACTION, input.actor()) || source == null
                || tool.retired() || !rules.tools().serviceable(tool.item(), job.work().orElseThrow().extraction().definition().toolRequirement())) return drain(input, job);
        if (!work.matchesCurrent(source)) return drain(input, job);
        if (!input.ordinaryWork()) {
            // A calendar pause is not cancellation of the admitted cut. Keep
            // earned labour and the tool loan, but release unused stock access.
            var paused = work.labour(work.progress().pause(tick));
            return change(input, job.transition(MiningJob.Phase.DRAIN, Optional.empty(), Optional.of(paused),
                    job.stock().flatMap(MiningJob::releaseStock), Optional.empty(), Optional.empty(), tick));
        }
        boolean attending = arrived(input, work.station())
                && (input.arrival().isPresent() && source.surface().filter(value -> value.cold() || !value.loading().isEmpty()).isEmpty()
                    || input.coldActor().isPresent() && source.surface().filter(value -> value.permitsCold(source.deposit())).isPresent());
        if (job.phase() == MiningJob.Phase.TO_FACE && !attending) return Optional.empty();
        var progress = work.progress();
        if (!attending) return progress.running() ? change(input, job.transition(job.phase(), job.toolRequest(), Optional.of(work.labour(progress.pause(tick))), job.stock(), job.delivery(), job.release(), tick)) : Optional.empty();
        if (!tool.reservation().equals(Optional.of(job.toolClaim())) || tool.nativePending() || !tool.item().custody().equals(new InventoryCustody.Actor(input.actor()))) return Optional.empty();
        if (progress.running() && tick < progress.activeUntilTick()) return Optional.empty();
        if (progress.running()) progress = progress.pause(tick);
        if (!progress.equals(work.progress())) return change(input, job.transition(job.phase(), job.toolRequest(), Optional.of(work.labour(progress)), job.stock(), job.delivery(), job.release(), tick));
        if (progress.complete()) {
            // Arrival after a calendar pause must re-enter the effect-capable
            // phase even when all labour was already earned. Stock borrowing
            // and both physical adapters deliberately require WORK.
            if (job.phase() == MiningJob.Phase.TO_FACE) return change(input, job.phase(MiningJob.Phase.WORK, tick));
            if (job.stock().isEmpty()) return borrow(state, input, job, grant);
            var prepared = input.effect().orElse(null);
            if (prepared == null || !prepared.worker().equals(grant) || !prepared.tool().before().equals(tool.item()) || !prepared.extraction().equals(work.extraction())
                        || prepared.tool().wear() != work.extraction().definition().toolRequirement().wear()
                    || !prepared.access().equals(job.stock().orElseThrow()) || prepared.cargo().filter(cargo -> !job.cargoAccounts().contains(cargo.account())).isPresent()
                    || !(prepared.hot().filter(hot -> input.arrival().filter(value -> value.observation().actuation().equals(hot)).isPresent()).isPresent()
                        || prepared.cold().isPresent() && prepared.cold().equals(input.coldActor()))) return Optional.empty();
            var ready = work.prepare(prepared);
            if (prepared.cold().isPresent()) ready = ready.finish(OwnedMiningWork.completion(job, prepared, tool, input.stock(), Optional.empty()));
            return change(input, job.transition(MiningJob.Phase.EFFECT, Optional.empty(), Optional.of(ready), job.stock(), job.delivery(), job.release(), tick));
        }
        int rate = ResidentWorkStatistics.slowed(MiningWorkEstimate.rate(rules, authority.profile().orElseThrow(), tool.item(), work.extraction().definition()), input.fitnessPermille());
        progress = progress.resume(tick, rate, SettlementDailySchedule.from(rules.residentLife()).nextWindowBoundaryAfter(tick));
        return change(input, job.transition(MiningJob.Phase.WORK, job.toolRequest(), Optional.of(work.labour(progress)), job.stock(), job.delivery(), job.release(), tick));
    }
    private static Optional<ExtractionOwnerState.JobChanged> resumed(ExtractionOwnerState state, FrontierRuleset rules, Input input, MiningJob job, ResidentAuthorityState.Grant grant) {
        if (job.stock().isPresent() || job.toolRequest().isPresent()) return Optional.empty();
        var work = Optional.<MiningJob.Work>empty();
        if (job.work().isPresent()) {
            var prior = job.work().orElseThrow(); var source = state.sources().get(prior.site());
            if (source != null) {
                try {
                    prior.requireCurrent(source);
                    var extraction = new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction(
                            job.id().value() + "/resume-" + grant.execution().generation(), grant.execution(), prior.extraction().target(), prior.extraction().definition(), prior.extraction().output());
                    work = Optional.of(new MiningJob.Work(prior.site(), prior.cell(), prior.targetCell(), prior.sourceRevision(), prior.station(), extraction,
                            prior.progress().pause(input.tick()), Optional.empty(), Optional.empty(), prior.sourceUse()));
                } catch (IllegalArgumentException sourceChanged) { /* Drain current cargo and release the tool. */ }
            }
        }
        var phase = job.phase() == MiningJob.Phase.RELEASING ? MiningJob.Phase.CLEARING
                : job.work().isPresent() && work.isEmpty() ? MiningJob.Phase.DRAIN : job.phase();
        var next = new MiningJob(grant.request(), phase, job.toolClaim(), job.toolReturn(), job.returnSlot(), job.toolRequest(), work, job.stock(), job.delivery(), job.returnTo(), Optional.empty(), job.movementRevision() + 1, input.tick());
        return change(input, next);
    }
    private static Optional<ExtractionOwnerState.JobChanged> toolFinished(Input input, MiningJob job, ActorContainerItemOrder.Direction direction, boolean applied) {
        var next = job.phase() == MiningJob.Phase.DRAIN ? MiningJob.Phase.DRAIN
                : direction == ActorContainerItemOrder.Direction.TAKE ? applied ? MiningJob.Phase.TO_FACE : MiningJob.Phase.TO_TOOL
                : applied ? MiningJob.Phase.RETURN_TOOL : MiningJob.Phase.TO_RETURN_TOOL;
        return change(input, job.transition(next, Optional.empty(), job.work(), job.stock(), job.delivery(), job.release(), input.tick()));
    }
    private static Optional<ExtractionOwnerState.JobChanged> releaseTool(Input input, MiningJob job) {
        var request = new ExactEquipmentChange.Release(input.tool().owner(), new OwnerOperationId(job.admission().operation().producer(), OwnerOperationId.Kind.EQUIPMENT_RELEASE,
                input.tool().acceptedSequences().getOrDefault(job.admission().operation().producer(), 0L) + 1), job.toolClaim().operation());
        return change(input, job.transition(MiningJob.Phase.RELEASE_TOOL, Optional.of(request), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), input.tick()));
    }
    private static Optional<ExtractionOwnerState.JobChanged> drain(Input input, MiningJob job) {
        return change(input, job.transition(MiningJob.Phase.DRAIN, Optional.empty(), Optional.empty(), job.stock().flatMap(MiningJob::releaseStock), Optional.empty(), Optional.empty(), input.tick()));
    }

    private static Optional<ExtractionOwnerState.JobChanged> borrow(ExtractionOwnerState state, Input input, MiningJob job, ResidentAuthorityState.Grant grant) {
        if (job.stock().isPresent() || state.jobs().values().stream().anyMatch(value -> value.stock().isPresent()) || input.stock().access().containsKey(state.owner()) || input.stock().pending().containsKey(state.owner())) return Optional.empty();
        var access = new ResourceStockChange.Borrow(input.stock().owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_BORROW,
                input.stock().accessSequences().getOrDefault(state.owner(), 0L) + 1), state.owner(), grant);
        return change(input, job.transition(job.phase(), job.toolRequest(), job.work(), Optional.of(access), job.delivery(), job.release(), input.tick()));
    }
    private static Optional<ExtractionOwnerState.JobChanged> change(Input input, MiningJob next) { return Optional.of(new ExtractionOwnerState.JobChanged(input.actor(), input.expected(), Optional.of(next))); }
    private static boolean arrived(Input input, SurfaceAnchor target) {
        return input.body().travel().isEmpty() && input.body().body().location().supportingSurface().equals(target)
                && (input.arrival().filter(value -> value.matches(input.body(), input.authority(), target)).isPresent() || input.coldActor().filter(value -> value.actor().equals(input.body())).isPresent());
    }
}
