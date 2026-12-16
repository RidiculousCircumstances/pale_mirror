package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Observe real publication handles and readiness queues, without inspecting actor fields. */
class FrontierV3PublicationNotificationsTest {
    private static void publish(String name, Class<?>[] signature, Object... arguments) throws Exception {
        var directory = Class.forName(FrontierV3SecurityOwners.class.getName() + "$Directory");
        var method = directory.getDeclaredMethod(name, signature); method.setAccessible(true); method.invoke(null, arguments);
    }
    @Test void financePublishesBeforeWakingAndDeduplicatesReceiptPartiesButNotReadyVisits() throws Exception {
        var boot = FrontierBootstrapper.create(new WorldId("test:finance-notifications"), 140);
        var payer = boot.settlements().getFirst().id(); var payee = boot.settlements().get(1).id();
        var owner = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.FINANCE, new SubjectId("world:finance"));
        var handle = new FrontierV3SecurityOwners.FinanceHandle(owner, null);
        var initial = new FinanceOwnerState(owner, 0, EconomicLedger.bootstrap(boot), Map.of());
        var bindings = new FrontierV3SecurityOwners.Bindings(boot.worldId());
        var economies = new HashMap<SubjectId, FrontierV3SecurityOwners.EconomyHandle>();
        var trades = new HashMap<SubjectId, FrontierV3SecurityOwners.TradeHandle>();
        for (var id : List.of(payer, payee)) {
            economies.put(id, new FrontierV3SecurityOwners.EconomyHandle(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, id), null));
            trades.put(id, new FrontierV3SecurityOwners.TradeHandle(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, id), null));
        }
        var registered = new HashSet<CanonicalOwnerId>(); economies.values().forEach(h -> registered.add(h.owner)); trades.values().forEach(h -> registered.add(h.owner));
        bindings.registerEconomicAdapters(registered);
        var visible = new AtomicReference<>(initial); var visits = new AtomicInteger();
        Runnable ready = () -> { assertSame(visible.get(), handle.state().orElseThrow()); visits.incrementAndGet(); };
        var signature = new Class<?>[]{FrontierV3SecurityOwners.FinanceHandle.class, Map.class, Map.class, FrontierV3SecurityOwners.Bindings.class, Runnable.class, PersistentFinance.Projection.class};
        publish("financePublished", signature, handle, economies, trades, bindings, ready, new PersistentFinance.Projection(0, initial));
        assertNull(bindings.pollEconomyReady());
        var reservation = new FinancialReservation(new SubjectId("reservation:notify"), payer, payee, new SubjectId("reason:notify"), FixedScalar.ONE);
        var trade = trades.get(payer).owner;
        var held = initial.apply(new FinanceChange.Hold(owner, new OwnerOperationId(trade, OwnerOperationId.Kind.FINANCE_HOLD, 1), reservation));
        var settled = held.apply(new FinanceChange.Settle(owner, new OwnerOperationId(trade, OwnerOperationId.Kind.FINANCE_SETTLE, 1), reservation));
        visible.set(settled); var projection = new PersistentFinance.Projection(settled.revision(), settled);
        publish("financePublished", signature, handle, economies, trades, bindings, ready, projection);
        var wakes = new ArrayList<CanonicalOwnerId>(); CanonicalOwnerId next;
        while ((next = bindings.pollEconomyReady()) != null) wakes.add(next);
        assertEquals(4, wakes.size()); assertEquals(registered, Set.copyOf(wakes));
        for (var id : List.of(payer, payee)) assertEquals(wakes.indexOf(economies.get(id).owner) + 1, wakes.indexOf(trades.get(id).owner));
        publish("financePublished", signature, handle, economies, trades, bindings, ready, projection);
        publish("financePublished", signature, handle, economies, trades, bindings, ready, new PersistentFinance.Projection(0, initial));
        assertNull(bindings.pollEconomyReady()); assertEquals(4, visits.get());
    }
    @Test void tradeAlwaysWakesItsOwnerAfterApplyingTheAcceptedPublicationIncludingRepeatAndStaleVisits() throws Exception {
        var boot = FrontierBootstrapper.create(new WorldId("test:trade-notifications"), 140); var home = boot.settlements().getFirst();
        var owner = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, home.id());
        var handle = new FrontierV3SecurityOwners.TradeHandle(owner, null);
        var initial = TradeOwnerState.fresh(owner, Set.of(home.residents().getFirst().id()), GoodsParticipantDeclarations.initial(boot).participants().get(home.id()));
        var bindings = new FrontierV3SecurityOwners.Bindings(boot.worldId()); bindings.registerEconomicAdapters(Set.of(owner));
        var visible = new AtomicReference<>(initial); var visits = new AtomicInteger();
        Runnable ready = () -> { assertSame(visible.get(), handle.state().orElseThrow()); assertEquals(owner, bindings.pollEconomyReady()); assertNull(bindings.pollEconomyReady()); visits.incrementAndGet(); };
        var signature = new Class<?>[]{Map.class, Map.class, FrontierV3SecurityOwners.Bindings.class, Runnable.class, PersistentTrade.Projection.class};
        var first = new PersistentTrade.Projection(0, initial, Optional.empty(), Optional.empty(), Optional.empty());
        publish("tradePublished", signature, Map.of(home.id(), handle), Map.of(), bindings, ready, first);
        var quoted = initial.quoted(initial.participant(), List.of(), 100); visible.set(quoted);
        var projection = new PersistentTrade.Projection(quoted.revision(), quoted, Optional.empty(), Optional.empty(), Optional.empty());
        publish("tradePublished", signature, Map.of(home.id(), handle), Map.of(), bindings, ready, projection);
        publish("tradePublished", signature, Map.of(home.id(), handle), Map.of(), bindings, ready, projection);
        publish("tradePublished", signature, Map.of(home.id(), handle), Map.of(), bindings, ready, first);
        assertEquals(4, visits.get()); assertNull(bindings.pollNativeBodyReady());
        var historical = legacy(boot, initial);
        var active = quoted.working(Optional.of(historical), Optional.empty(), Optional.empty(), Optional.empty()); visible.set(active);
        publish("tradePublished", signature, Map.of(home.id(), handle), Map.of(), bindings, ready, new PersistentTrade.Projection(active.revision(), active, Optional.empty(), Optional.empty(), Optional.empty()));
        assertEquals(historical.actor(), bindings.pollNativeBodyReady()); assertNull(bindings.pollNativeBodyReady());
        var closed = active.working(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()); visible.set(closed);
        publish("tradePublished", signature, Map.of(home.id(), handle), Map.of(), bindings, ready, new PersistentTrade.Projection(closed.revision(), closed, Optional.empty(), Optional.empty(), Optional.empty()));
        assertEquals(historical.actor(), bindings.pollNativeBodyReady()); assertNull(bindings.pollNativeBodyReady()); assertEquals(6, visits.get());

    }
    private static TradeJob legacy(FrontierBootstrap boot, TradeOwnerState buyer) {
        var template = group(boot, buyer, buyer.owner().subject()); var prior = template.proposal().admissions().values().iterator().next();
        var id = template.agreement().id();
        var acquire = new ResidentAuthorityChange.Acquire(prior.target(), new OwnerOperationId(buyer.owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.TRADE_TRANSPORT, id, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.TRADE_TRANSPORT).interruption()), ResidentAuthorityChange.Admission.VACANT,
                    Optional.empty());
        var priorParcel = template.proposal().cargo().getFirst();
        var parcel = new ResourceCargoPermit(id, priorParcel.source(), priorParcel.destination(), new ResidentAuthorityState.Grant(acquire, acquire.successor()), priorParcel.sourceAccount(), priorParcel.cargoAccount(),
                priorParcel.claim(), priorParcel.pickup(), priorParcel.receiving(), priorParcel.splitLots());
        var take = new ActorContainerItemOrder(id, acquire.target().subject(), ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(parcel.sourceAccount(), parcel.pickup().custody(), parcel.cargoAccount(), new ResourceCustody.Actor(acquire.target().subject()), Optional.of(parcel.claim().id()),
                    "minecraft:coal", parcel.claim().lotQuantities()),
                parcel.pickup().pickupPort(), parcel.pickup().station(), new ActorItemSlot.Pocket(0), 1, 1);
        var deal = template.agreement();
        var agreement = new TradeAgreement(id, deal.buyer(), deal.buyingParty(), deal.seller(), deal.sellingParty(), deal.item(), deal.quantity(), deal.unitPrice(), deal.transportCost(), 1, 1, 10000);
        return new TradeJob(agreement, acquire, parcel, take, Optional.empty(), template.proposal().home(), TradeJob.Phase.ADMITTING, Optional.empty(), false, 1, 1);
    }
    private static GroupTradeJob group(FrontierBootstrap boot, TradeOwnerState buyer, SubjectId dispatcher) {
        var seller = boot.settlements().get(1).id(); var actor = boot.settlements().stream().filter(town -> town.id().equals(dispatcher)).findFirst().orElseThrow().residents().getFirst().id();
        var id = new SubjectId("mission:notification"); var parcelId = new SubjectId("parcel:notification"); var lot = new SubjectId("lot:coal");
        var controller = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRANSPORT, dispatcher);
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, id, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var floor = SurfaceAnchor.at(0, 65, 0); var source = new SubjectId("container:source"); var destination = new SubjectId("container:destination");
        var sourceStock = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, seller);
        var destinationStock = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, buyer.owner().subject());
        var parcel = new ResourceCargoPermit(parcelId, sourceStock, destinationStock, new ResidentAuthorityState.Grant(acquire, acquire.successor()),
                ContainerResourceAccounts.id(new ResourceCustody.Container(source)), new SubjectId("custody:parcel"),
                new ClaimAllocation(new SubjectId("claim:parcel"), id, seller, "minecraft:coal", 1, Map.of(lot, 1), ClaimPurpose.GOODS_TRADE),
                new ShipmentEndpoint.Storage(seller, source, floor, Optional.empty(), floor), new ShipmentEndpoint.Storage(buyer.owner().subject(), destination, floor, Optional.empty(), floor), Map.of(lot, new SubjectId("lot:received")));
        var roster = new UnitGroup(new SubjectId("group:notification"), new UnitGroup.Mission(UnitGroup.MissionKind.TRANSPORT, id),
                List.of(new UnitGroup.Member(actor, UnitGroup.Role.CARRIER, ActorActivityKind.GROUP_MEMBER, id)), UnitGroup.Formation.COLUMN, UnitGroup.Phase.READY, 1, 0, Optional.empty());
        var food = new ExpeditionProvisioning.Plan(FoodCatalog.BREAD, 100, Map.of(actor, new ExpeditionProvisioning.PersonalSupply(actor, 1, 1)), 0, 1, ExpeditionProvisioning.Transport.WALKING, ExpeditionProvisioning.Refusal.NONE);
        var consumption = new ResourceConsumptionCommitment(id, id, controller, FoodCatalog.BREAD, 1, Set.of(new ResourceCustody.Container(source)), ClaimPurpose.EXPEDITION_SUPPLY);
        var supply = new ActorContainerItemOrder(id, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(new ResourceCustody.Container(source)), new ResourceCustody.Container(source), new SubjectId("custody:personal-food"),
                        new ResourceCustody.Actor(actor), Optional.empty(), FoodCatalog.BREAD, Map.of(new SubjectId("lot:road-food"), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(source), floor, new ActorItemSlot.Pocket(1), 1, 1);
        var proposal = new TransportJob(id, buyer.owner(), id, TransportOrganization.Itinerary.DESTINATION_COLLECTION, roster, Map.of(actor, acquire), Map.of(), Optional.empty(), floor, floor, floor,
                food, List.of(supply), List.of(parcel), Map.of(parcelId, new ActorItemSlot.Pocket(0)), TransportJob.Phase.ADMITTING, 0, 1, Map.of(), Map.of(), Optional.empty(), Optional.empty(), Optional.of(consumption));
        var sellerParty = GoodsParticipantDeclarations.initial(boot).participants().get(seller).party();
        var agreement = new TradeAgreement(id, buyer.owner(), buyer.participant().party(), new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, seller), sellerParty,
                "minecraft:coal", 1, FixedScalar.ONE, FixedScalar.ZERO, 1, 1, 10000, new TradeAgreement.Group(controller, id, List.of(parcelId)));
        return new GroupTradeJob(agreement, proposal, GroupTradeJob.Phase.RESERVING_TRANSPORT, 0, 1, 1);
    }
    @Test void changingTheGroupConsumerWakesOldThenNewEconomyBeforeTheTradeOwner() throws Exception {
        var boot = FrontierBootstrapper.create(new WorldId("test:group-consumer-notification"), 140); var home = boot.settlements().getFirst();
        var owner = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, home.id());
        var initial = TradeOwnerState.fresh(owner, Set.of(home.residents().getFirst().id()), GoodsParticipantDeclarations.initial(boot).participants().get(home.id()));
        var handle = new FrontierV3SecurityOwners.TradeHandle(owner, null); var bindings = new FrontierV3SecurityOwners.Bindings(boot.worldId());
        var oldHome = home.id(); var newHome = boot.settlements().get(1).id();
        var economies = new HashMap<SubjectId, FrontierV3SecurityOwners.EconomyHandle>();
        for (var id : List.of(oldHome, newHome)) economies.put(id, new FrontierV3SecurityOwners.EconomyHandle(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, id), null));
        bindings.registerEconomicAdapters(Set.of(owner, economies.get(oldHome).owner, economies.get(newHome).owner));
        var oldState = initial.grouped(Optional.of(group(boot, initial, oldHome)), Optional.empty(), Optional.empty());
        handle.published(new PersistentTrade.Projection(oldState.revision(), oldState, Optional.empty(), Optional.empty(), Optional.empty()));
        var next = oldState.grouped(Optional.of(group(boot, initial, newHome)), Optional.empty(), Optional.empty());
        Runnable ready = () -> { assertSame(next, handle.state().orElseThrow()); assertEquals(economies.get(oldHome).owner, bindings.pollEconomyReady());
            assertEquals(economies.get(newHome).owner, bindings.pollEconomyReady()); assertEquals(owner, bindings.pollEconomyReady()); assertNull(bindings.pollEconomyReady()); };
        publish("tradePublished", new Class<?>[]{Map.class, Map.class, FrontierV3SecurityOwners.Bindings.class, Runnable.class, PersistentTrade.Projection.class},
                Map.of(home.id(), handle), economies, bindings, ready, new PersistentTrade.Projection(next.revision(), next, Optional.empty(), Optional.empty(), Optional.empty()));
    }

}
