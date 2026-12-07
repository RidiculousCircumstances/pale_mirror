package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** One short transition of the retained trade. All route/offer exploration is
 * prepared separately; these checks neither choose a route nor change Minecraft. */
public final class TradeReview {
    private TradeReview() { }
    public record Input(ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState source, ResourceStockState destination,
            FinanceOwnerState finance, TradeOwnerState seller, SettlementEconomyState economy, Optional<ActorActuationId> actuation,
            Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange.Transfer> coldAction,
            Optional<ActorItemTransferStep> transfer, Optional<TradeJob> offer, Optional<ActorContainerItemOrder> receiving, Optional<ShipmentEndpoint> receivingEndpoint,
            Optional<ResourceStockChange> refusedResource, Optional<FinanceChange> refusedMoney, Optional<TradeSaleChange> refusedSale, boolean unavailable, boolean insufficientTravelFood, long tick) {
        ResourceStockState stock(CanonicalOwnerId owner) {
            if (owner.equals(source.owner())) return source;
            if (owner.equals(destination.owner())) return destination;
            throw new IllegalArgumentException("trade continuation targets an undeclared stock owner");
        }
    }
    /** Ready advice may wait for staffing. This is current commercial consent,
     * not another route, production or reservation calculation. */
    public static boolean offerCurrent(TradeOwnerState buyer, TradeOwnerState seller, FinanceOwnerState finance, TradeAgreement agreement, long tick) {
        return seller != null && buyer.permitsPurchaseFrom(seller, agreement.item()) && agreement.buyer().equals(buyer.owner()) && agreement.seller().equals(seller.owner())
                && agreement.sequence() == buyer.sequence() + 1 && agreement.expiresAt() > tick
                && buyer.quoteExpires() > tick && seller.quoteExpires() > tick
                && agreement.price().compareTo(finance.ledger().availableToReserve(buyer.owner().subject())) <= 0
                && buyer.intents().stream().anyMatch(intent -> intent.side() == GoodsTradeOrder.Side.BUY && intent.itemKind().equals(agreement.item())
                    && intent.quantity() >= agreement.quantity() && intent.limit().compareTo(agreement.unitPrice()) >= 0)
                && seller.intents().stream().anyMatch(intent -> intent.side() == GoodsTradeOrder.Side.SELL && intent.itemKind().equals(agreement.item())
                    && intent.quantity() >= agreement.quantity() && intent.limit().compareTo(agreement.unitPrice()) <= 0);
    }
    public static Optional<TradeOwnerState.Changed> review(TradeOwnerState state, Input in) {
        if (state.group().isPresent()) return Optional.empty();
        var job = state.job().orElseGet(() -> in.offer().orElse(null)); if (job == null) return Optional.empty();
        if (!job.agreement().buyer().equals(state.owner()) || !job.cargo().source().equals(in.source().owner()) || !job.cargo().destination().equals(in.destination().owner())
                || !job.agreement().seller().equals(in.seller().owner()) || !job.actor().equals(in.authority().owner().subject())
                || !state.owner().world().equals(in.finance().owner().world()) || !state.owner().subject().equals(in.economy().owner().subject()) || in.tick() < 0) return Optional.empty();
        if (state.job().isEmpty()) {
            if (!in.authority().alive() || in.authority().current().isPresent() || in.authority().pending().isPresent() || !in.authority().continuations().isEmpty()
                    || !in.economy().permissions().permits(ResidentWorkKind.LOGISTICS, job.actor()) || job.sequence() != state.sequence() + 1 || job.phase() != TradeJob.Phase.ADMITTING
                    || job.admission().expectedGeneration() != in.authority().generation()
                    || !offerCurrent(state, in.seller(), in.finance(), job.agreement(), in.tick())) return Optional.empty();
            return changed(state, Optional.of(job), Optional.empty(), Optional.empty(), Optional.empty());
        }
        if (state.money().isPresent()) {
            var request = state.money().orElseThrow();
            if (in.finance().accepted(request)) return changed(state, Optional.of(job), state.resource(), Optional.empty(), state.counterparty());
            if (in.refusedMoney().equals(Optional.of(request))) {
                if (!(request instanceof FinanceChange.Hold)) throw new IllegalStateException("retained financial completion refused");
                return changed(state, Optional.of(job.cancelling()), state.resource(), Optional.empty(), state.counterparty());
            }
            return Optional.empty();
        }
        if (state.counterparty().isPresent()) {
            var request = state.counterparty().orElseThrow();
            if (in.seller().accepted(request)) return changed(state, Optional.of(job), state.resource(), state.money(), Optional.empty());
            if (in.refusedSale().equals(Optional.of(request))) {
                if (request.action() != TradeSaleChange.Action.RESERVE) throw new IllegalStateException("retained sale completion refused");
                return changed(state, Optional.of(job.cancelling()), state.resource(), state.money(), Optional.empty());
            }
            return Optional.empty();
        }
        if (state.resource().isPresent()) return resource(state, job, in);
        var successor = in.authority().resumptionSuccessor(state.owner(), job.admission().successor());
        if (successor.isPresent()) return changed(state, Optional.of(job.resumed(successor.orElseThrow())), Optional.empty(), Optional.empty(), Optional.empty());
        var retained = job;
        var grant = in.authority().current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(retained.id())
                && in.authority().permitsActuation(value.execution())).orElse(null);
        if (grant != null && !grant.execution().equals(job.admission().successor()))
            return changed(state, Optional.of(job.resumed(grant)), Optional.empty(), Optional.empty(), Optional.empty());
        if (job.release().isPresent()) {
            var release = job.release().orElseThrow();
            if (in.authority().death().isPresent() || release instanceof ResidentAuthorityChange.Release active && in.authority().released(active)
                    || release instanceof ResidentAuthorityChange.Retire && in.authority().continuations().stream().noneMatch(value -> value.controller().equals(state.owner())
                        && value.execution().equals(retained.admission().successor()))
                        && in.authority().current().stream().noneMatch(value -> value.controller().equals(state.owner()) && value.execution().equals(retained.admission().successor())))
                return changed(state, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
            if (release instanceof ResidentAuthorityChange.Retire && in.authority().pending().isEmpty()
                    && (release.expectedGeneration() != in.authority().generation() || !release.predecessor().equals(in.authority().current().map(ResidentAuthorityState.Grant::execution))))
                return changed(state, Optional.of(job.releasing(retirement(state, job, in.authority()))), Optional.empty(), Optional.empty(), Optional.empty());
            return Optional.empty();
        }
        var sourceEntry = entry(in.source(), job); var destinationEntry = entry(in.destination(), job);
        boolean dead = in.authority().death().isPresent();
        if (dead) {
            if (job.phase() == TradeJob.Phase.CLEARING || job.phase() == TradeJob.Phase.RELEASING)
                return changed(state, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
            boolean handoff = job.phase() == TradeJob.Phase.EXPORTING || job.phase() == TradeJob.Phase.IMPORTING || job.phase() == TradeJob.Phase.ACKNOWLEDGING;
            boolean settling = job.phase() == TradeJob.Phase.PAYING || job.phase() == TradeJob.Phase.CANCELLING || job.phase() == TradeJob.Phase.REFUNDING;
            if (!handoff && !settling) {
                if (destinationEntry != null && destinationEntry.phase() == ResourceCargoState.Phase.IMPORTED) {
                    var account = in.destination().resources().accounts().get(job.cargo().cargoAccount());
                    if (account != null) return stock(state, job, new ResourceCargoChange.Abandon(job.cargo().destination(), operation(state, job, OwnerOperationId.Kind.CARGO_ABANDON), job.cargo(), in.authority().death().orElseThrow()));
                    return phase(state, job, TradeJob.Phase.RECEIPT);
                }
                if (destinationEntry != null && (destinationEntry.phase() == ResourceCargoState.Phase.FINISHED || destinationEntry.phase() == ResourceCargoState.Phase.LOST)) return phase(state, job, TradeJob.Phase.PAYING);
                if (sourceEntry != null && sourceEntry.phase() == ResourceCargoState.Phase.RESERVED && in.source().resources().accounts().containsKey(job.cargo().cargoAccount()))
                    return phase(state, job, TradeJob.Phase.EXPORTING);
                if (job.phase() != TradeJob.Phase.RECEIPT) return phase(state, job.cancelling(), TradeJob.Phase.CANCELLING);
            }
        }
        boolean beforePickup = switch (job.phase()) { case ADMITTING, FUNDING, CONSENT, RESERVING, TO_SOURCE, TAKE -> true; default -> false; };
        if (in.insufficientTravelFood() && beforePickup && !in.source().resources().accounts().containsKey(job.cargo().cargoAccount())
                && (sourceEntry == null || sourceEntry.phase() == ResourceCargoState.Phase.RESERVED))
            return phase(state, job.cancelling(), TradeJob.Phase.CANCELLING);
        boolean ownerOnlyCancellation = job.cancelled() && (job.phase() == TradeJob.Phase.CANCELLING || job.phase() == TradeJob.Phase.REFUNDING || job.phase() == TradeJob.Phase.CLEARING);
        boolean handingOff = job.phase() == TradeJob.Phase.EXPORTING || job.phase() == TradeJob.Phase.IMPORTING || job.phase() == TradeJob.Phase.ACKNOWLEDGING;
        if (grant == null && !handingOff && !dead && !ownerOnlyCancellation) return Optional.empty();
        if (grant != null) for (var entry : List.of(Optional.ofNullable(sourceEntry), Optional.ofNullable(destinationEntry))) if (entry.isPresent()
                && !entry.orElseThrow().permit().carrier().equals(grant) && entry.orElseThrow().phase() != ResourceCargoState.Phase.FINISHED
                && entry.orElseThrow().phase() != ResourceCargoState.Phase.CANCELLED && entry.orElseThrow().phase() != ResourceCargoState.Phase.LOST) {
            var value = entry.orElseThrow(); var permit = value.permit().withCarrier(grant);
            var request = new ResourceCargoChange.Rebind(value.admission().target(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.CARGO_REBIND, grant.execution().generation()),
                    permit, value.admission().role(), value.permit().carrier().execution().generation());
            return stock(state, job, request);
        }
        if (job.phase() == TradeJob.Phase.TO_DESTINATION && in.receiving().isPresent()) {
            var endpoint = in.receivingEndpoint().orElseThrow();
            var permit = job.cargo().withReceiving(endpoint); var order = in.receiving().orElseThrow();
            if (!order.containerEndpoint().containerId().equals(endpoint.containerId()) || !order.station().equals(endpoint.station()))
                throw new IllegalArgumentException("trade replacement lost its explicitly declared receiver");
            var request = new ResourceCargoChange.Retarget(permit.destination(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.CARGO_RETARGET, job.transition()), permit, job.cargo().receiving());
            return stock(state, job.receiver(permit, order), request);
        }
        switch (job.phase()) {
            case ADMITTING -> { return phase(state, job, TradeJob.Phase.FUNDING); }
            case FUNDING -> {
                var hold = new FinanceChange.Hold(in.finance().owner(), operation(state, job, OwnerOperationId.Kind.FINANCE_HOLD), job.agreement().funds());
                return in.finance().accepted(hold) ? phase(state, job, TradeJob.Phase.CONSENT) : money(state, job, hold);
            }
            case CONSENT -> {
                var sale = in.seller().sales().get(state.owner());
                if (sale != null && sale.agreement().equals(job.agreement()) && sale.action() == TradeSaleChange.Action.RESERVE) return phase(state, job, TradeJob.Phase.RESERVING);
                return peer(state, job, new TradeSaleChange(job.agreement(), TradeSaleChange.Action.RESERVE, in.tick()));
            }
            case RESERVING -> {
                if (sourceEntry == null) return stock(state, job, new ResourceCargoChange.Admit(job.cargo().source(), operation(state, job, OwnerOperationId.Kind.CARGO_ADMIT), job.cargo(), ResourceCargoChange.Role.SOURCE));
                if (destinationEntry == null) return stock(state, job, new ResourceCargoChange.Admit(job.cargo().destination(), operation(state, job, OwnerOperationId.Kind.CARGO_ADMIT), job.cargo(), ResourceCargoChange.Role.DESTINATION));
                return phase(state, job, TradeJob.Phase.TO_SOURCE);
            }
            case TO_SOURCE -> { if (arrived(in, job.target())) return phase(state, job, TradeJob.Phase.TAKE); }
            case TAKE, PLACE -> {
                if (!arrived(in, job.target())) return phase(state, job, job.phase() == TradeJob.Phase.TAKE ? TradeJob.Phase.TO_SOURCE : TradeJob.Phase.TO_DESTINATION);
                var stock = job.phase() == TradeJob.Phase.TAKE ? in.source() : in.destination();
                if (stock.access().containsKey(state.owner()) || stock.pending().containsKey(state.owner())) return Optional.empty();
                var borrow = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_BORROW,
                        stock.accessSequences().getOrDefault(state.owner(), 0L) + 1), state.owner(), grant);
                return stock(state, job, borrow);
            }
            case EXPORTING -> {
                if (sourceEntry != null && sourceEntry.phase() == ResourceCargoState.Phase.EXPORTED) return phase(state, job, TradeJob.Phase.IMPORTING);
                return stock(state, job, new ResourceCargoChange.Export(job.cargo().source(), operation(state, job, OwnerOperationId.Kind.CARGO_EXPORT), job.cargo()));
            }
            case IMPORTING -> {
                if (destinationEntry != null && destinationEntry.phase() == ResourceCargoState.Phase.IMPORTED) {
                    var parcel = destinationEntry.parcel().orElseThrow();
                    var place = new ActorContainerItemOrder(job.id(), job.actor(), ActorContainerItemOrder.Direction.PLACE,
                            new ActorContainerItemOrder.Portion.Fungible(job.cargo().cargoAccount(), parcel.account().custody(), ContainerResourceAccounts.id((ResourceCustody.Container) job.cargo().receiving().custody()),
                                    job.cargo().receiving().custody(), Optional.of(job.cargo().claim().id()), job.agreement().item(), parcel.account().lotQuantities()),
                            job.cargo().receiving().receivingPort(), job.cargo().receiving().station(), job.take().actorSlot(), 2, 1);
                    return changed(state, Optional.of(job.placement(place).phase(TradeJob.Phase.ACKNOWLEDGING)), Optional.empty(), Optional.empty(), Optional.empty());
                }
                if (sourceEntry == null || sourceEntry.parcel().isEmpty()) return Optional.empty();
                return stock(state, job, new ResourceCargoChange.Import(job.cargo().destination(), operation(state, job, OwnerOperationId.Kind.CARGO_IMPORT), job.cargo(), sourceEntry.parcel().orElseThrow()));
            }
            case ACKNOWLEDGING -> {
                if (sourceEntry != null && sourceEntry.phase() == ResourceCargoState.Phase.FINISHED) return phase(state, job, TradeJob.Phase.TO_DESTINATION);
                return stock(state, job, new ResourceCargoChange.Acknowledge(job.cargo().source(), operation(state, job, OwnerOperationId.Kind.CARGO_ACKNOWLEDGE), job.cargo()));
            }
            case TO_DESTINATION -> { if (arrived(in, job.target())) return phase(state, job, TradeJob.Phase.PLACE); }
            case RECEIPT -> {
                if (destinationEntry != null && destinationEntry.phase() == ResourceCargoState.Phase.FINISHED)
                    return Optional.of(new TradeOwnerState.Changed(state.revision(), state.working(Optional.of(job.phase(TradeJob.Phase.PAYING)),
                            Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.of(job.agreement().quantity()))));
                return stock(state, job, new ResourceCargoChange.Complete(job.cargo().destination(), operation(state, job, OwnerOperationId.Kind.CARGO_COMPLETE), job.cargo()));
            }
            case PAYING -> {
                var settle = new FinanceChange.Settle(in.finance().owner(), operation(state, job, OwnerOperationId.Kind.FINANCE_SETTLE), job.agreement().funds());
                if (!in.finance().accepted(settle)) return money(state, job, settle);
                var sale = in.seller().sales().get(state.owner());
                if (sale == null || sale.action() != TradeSaleChange.Action.COMPLETE || !sale.agreement().equals(job.agreement()))
                    return peer(state, job, new TradeSaleChange(job.agreement(), TradeSaleChange.Action.COMPLETE, in.tick()));
                return phase(state, job, TradeJob.Phase.CLEARING);
            }
            case CANCELLING -> {
                if (sourceEntry != null && sourceEntry.phase() != ResourceCargoState.Phase.CANCELLED)
                    return stock(state, job, new ResourceCargoChange.Cancel(job.cargo().source(), operation(state, job, OwnerOperationId.Kind.CARGO_CANCEL), job.cargo(), ResourceCargoChange.Role.SOURCE));
                if (destinationEntry != null && destinationEntry.phase() != ResourceCargoState.Phase.CANCELLED)
                    return stock(state, job, new ResourceCargoChange.Cancel(job.cargo().destination(), operation(state, job, OwnerOperationId.Kind.CARGO_CANCEL), job.cargo(), ResourceCargoChange.Role.DESTINATION));
                var sale = in.seller().sales().get(state.owner());
                if (sale != null && sale.agreement().equals(job.agreement()) && sale.action() == TradeSaleChange.Action.RESERVE)
                    return peer(state, job, new TradeSaleChange(job.agreement(), TradeSaleChange.Action.CANCEL, in.tick()));
                return phase(state, job, TradeJob.Phase.REFUNDING);
            }
            case REFUNDING -> {
                if (in.finance().ledger().reservations().containsKey(job.agreement().funds().id()))
                    return money(state, job, new FinanceChange.Cancel(in.finance().owner(), operation(state, job, OwnerOperationId.Kind.FINANCE_CANCEL), job.agreement().funds()));
                return phase(state, job, TradeJob.Phase.CLEARING);
            }
            case CLEARING -> {
                if (job.cancelled() && grant == null) {
                    if (in.authority().pending().isPresent()) return Optional.empty();
                    boolean paused = in.authority().continuations().stream().anyMatch(value -> value.controller().equals(state.owner()) && value.execution().equals(retained.admission().successor()));
                    return paused ? changed(state, Optional.of(job.releasing(retirement(state, job, in.authority()))), Optional.empty(), Optional.empty(), Optional.empty())
                            : changed(state, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
                }
                if (arrived(in, job.returnTo())) {
                    var release = new ResidentAuthorityChange.Release(in.authority().owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                            in.authority().acceptedSequences().getOrDefault(state.owner(), 0L) + 1), grant.execution().generation(), grant.execution());
                    return changed(state, Optional.of(job.releasing(release)), Optional.empty(), Optional.empty(), Optional.empty());
                }
            }
            case RELEASING -> { }
        }
        return Optional.empty();
    }
    private static ResidentAuthorityChange.Retire retirement(TradeOwnerState state, TradeJob job, ResidentAuthorityState authority) {
        return new ResidentAuthorityChange.Retire(authority.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RETIRE,
                authority.acceptedSequences().getOrDefault(state.owner(), 0L) + 1), authority.generation(), authority.current().map(ResidentAuthorityState.Grant::execution), job.admission().successor());
    }
    private static Optional<TradeOwnerState.Changed> resource(TradeOwnerState state, TradeJob job, Input in) {
        var request = state.resource().orElseThrow(); var stock = in.stock(request.target());
        if (request instanceof ResourceCargoChange.Abandon && stock.accepted(request))
            return changed(state, Optional.of(job.phase(TradeJob.Phase.PAYING)), Optional.empty(), state.money(), state.counterparty());
        if (request instanceof ResourceStockChange.Release && stock.accepted(request) || request instanceof ResourceCargoChange && stock.accepted(request))
            return changed(state, Optional.of(job), Optional.empty(), state.money(), state.counterparty());
        if (request instanceof ResourceStockColdChange.Transfer cold && stock.accepted(cold)) return transferred(state, job, stock, cold.access(), true);
        if (request instanceof ResourceStockChange.Transfer transfer) {
            var closed = Optional.ofNullable(stock.closed().get(state.owner())).filter(value -> value.observed().request().equals(transfer)).orElse(null);
            var unused = Optional.ofNullable(stock.unattempted().get(state.owner())).filter(value -> value.request().equals(transfer)).orElse(null);
            if (closed != null || unused != null) return transferred(state, job, stock, transfer.access(), closed != null && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED);
        }
        if (in.refusedResource().equals(Optional.of(request))) {
            if (request instanceof ResourceCargoChange.Admit) return changed(state, Optional.of(job.cancelling()), Optional.empty(), state.money(), state.counterparty());
            if (request instanceof ResourceStockChange.Borrow) return changed(state, Optional.of(job), Optional.empty(), state.money(), state.counterparty());
            if (request instanceof ResourceStockColdChange.Transfer transfer) return transferred(state, job, stock, transfer.access(), false);
            if (request instanceof ResourceStockChange.Transfer transfer) return transferred(state, job, stock, transfer.access(), false);
            throw new IllegalStateException("retained cargo continuation refused: " + request.operation().kind());
        }
        if (request instanceof ResourceStockChange.Borrow borrow && stock.accepted(borrow)) {
            if (!in.authority().permitsActuation(borrow.activity().execution()) || !arrived(in, job.target())) return release(state, job, stock, borrow);
            if (in.unavailable()) return release(state, job.phase() == TradeJob.Phase.TAKE ? job.cancelling() : job.phase(TradeJob.Phase.TO_DESTINATION), stock, borrow);
            var order = job.phase() == TradeJob.Phase.TAKE ? job.take() : job.place().orElseThrow();
            if (in.actuation().isEmpty()) {
                var cold = in.coldAction().filter(value -> value.access().equals(borrow) && value.order().equals(order) && in.coldActor().equals(Optional.of(value.actor()))).orElse(null);
                if (cold != null) return stock(state, job, cold);
            } else if (in.transfer().filter(value -> value.observation().actuation().equals(in.actuation().orElseThrow())).isPresent()) {
                var prepared = new ResourceStockChange.Transfer(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER,
                        stock.operationSequences().getOrDefault(new ResourceStockState.Requester(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                        borrow, in.actuation().orElseThrow(), order, in.transfer().orElseThrow());
                return stock(state, job, prepared);
            }
        }
        return Optional.empty();
    }
    private static ResourceCargoState.Entry entry(ResourceStockState stock, TradeJob job) {
        return stock.cargo().entry(job.agreement().buyer(), job.agreement().id());
    }
    private static Optional<TradeOwnerState.Changed> transferred(TradeOwnerState state, TradeJob job, ResourceStockState stock, ResourceStockChange.Borrow access, boolean applied) {
        var next = job.phase(applied ? job.phase() == TradeJob.Phase.TAKE ? TradeJob.Phase.EXPORTING : TradeJob.Phase.RECEIPT
                : job.phase() == TradeJob.Phase.TAKE ? TradeJob.Phase.TO_SOURCE : TradeJob.Phase.TO_DESTINATION);
        return release(state, next, stock, access);
    }
    private static Optional<TradeOwnerState.Changed> release(TradeOwnerState state, TradeJob job, ResourceStockState stock, ResourceStockChange.Borrow access) {
        return stock(state, job, new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access));
    }
    private static OwnerOperationId operation(TradeOwnerState state, TradeJob job, OwnerOperationId.Kind kind) { return new OwnerOperationId(state.owner(), kind, job.sequence()); }
    private static Optional<TradeOwnerState.Changed> stock(TradeOwnerState s, TradeJob job, ResourceStockChange request) { return changed(s, Optional.of(job), Optional.of(request), s.money(), s.counterparty()); }
    private static Optional<TradeOwnerState.Changed> money(TradeOwnerState s, TradeJob job, FinanceChange request) { return changed(s, Optional.of(job), s.resource(), Optional.of(request), s.counterparty()); }
    private static Optional<TradeOwnerState.Changed> peer(TradeOwnerState s, TradeJob job, TradeSaleChange request) { return changed(s, Optional.of(job), s.resource(), s.money(), Optional.of(request)); }
    private static Optional<TradeOwnerState.Changed> phase(TradeOwnerState s, TradeJob job, TradeJob.Phase phase) { return changed(s, Optional.of(job.phase(phase)), s.resource(), s.money(), s.counterparty()); }
    private static Optional<TradeOwnerState.Changed> changed(TradeOwnerState s, Optional<TradeJob> job, Optional<ResourceStockChange> resource, Optional<FinanceChange> money, Optional<TradeSaleChange> peer) {
        return Optional.of(new TradeOwnerState.Changed(s.revision(), s.working(job, resource, money, peer)));
    }
    private static boolean arrived(Input in, SurfaceAnchor target) {
        if (in.body().travel().isPresent() || !in.body().body().location().supportingSurface().equals(target)) return false;
        return in.body().body().recovery().current().containsKey(ActorBodyId.recoveryBindingId(in.authority().owner().subject()))
                ? in.arrival().filter(value -> value.matches(in.body(), in.authority(), target)).isPresent()
                : in.coldActor().filter(value -> value.state().equals(in.body())).isPresent();
    }
}
