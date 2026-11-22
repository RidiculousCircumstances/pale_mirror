package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.apache.pekko.actor.typed.ActorSystem;

/** Current-world trade adapter. Minecraft work uses the shared native cargo
 * executor; pure quote and make-or-buy/route preparation run in worker slices. */
final class FrontierV3OwnedTrade {
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    FrontierV3OwnedTrade(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.actors = actors; this.system = system; this.ready = ready;
        homes = bindings.trades().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).map(Home::new).toList();
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) { homes.get(index).advance(level, environment); }
    private final class Home {
        final Runnable ready;
        final FrontierV3SecurityOwners.TradeHandle owner;
        final FrontierV3SecurityOwners.ResourceHandle destination;
        final List<SubjectId> people;
        final Map<SubjectId, FrontierV3OwnedCargo> cargo = new HashMap<>();
        final Map<SubjectId, ResourceStockColdChange.Transfer> pins = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final FrontierV3OwnedTradePlanning planning;
        final FrontierV3OwnedGroupTrade group;
        CompletableFuture<PersistentTrade.Receipt> reply;
        CompletableFuture<TradeQuotePlanning.Quote> quotation;
        long nextQuote, quoteRevision;
        boolean quoteReply;
        final java.util.concurrent.atomic.AtomicBoolean replyWaitReported = new java.util.concurrent.atomic.AtomicBoolean();
        TradeJob prepared;
        boolean rejectedReceiver;
        ServerLevel nativeLevel;
        TradeOwnerState traced;
        Home(FrontierV3SecurityOwners.TradeHandle owner) {
            this.owner = owner; ready = bindings.economicContinuation(owner.owner, FrontierV3OwnedTrade.this.ready); destination = bindings.resources().get(owner.owner.subject());
            planning = new FrontierV3OwnedTradePlanning(ready);
            group = new FrontierV3OwnedGroupTrade(owner, bindings, actors, system, ready);
            people = owner.state().map(value -> value.residents().stream().sorted().toList()).orElseGet(() -> bootstrap.settlements().stream().filter(value -> value.id().equals(owner.owner.subject()))
                    .findFirst().orElseThrow().residents().stream().map(Resident::id).sorted().toList());
        }
        FrontierV3OwnedCargo cargo(FrontierV3SecurityOwners.ResourceHandle resource) {
            return cargo.computeIfAbsent(resource.owner.subject(), ignored -> new FrontierV3OwnedCargo(owner.owner,
                    () -> owner.state().flatMap(TradeOwnerState::job).map(value -> Set.of(value.actor())).orElse(Set.of()), this::admitted, resource, bindings, residents, system, ready));
        }
        boolean admitted(ResourceStockChange.Prepared request) {
            var job = owner.state().flatMap(TradeOwnerState::job).orElse(null);
            if (job == null || !job.admission().successor().equals(request.actuation().execution()) || !(request instanceof ResourceStockChange.Transfer transfer)
                    || job.phase() != TradeJob.Phase.TAKE && job.phase() != TradeJob.Phase.PLACE
                    || !(job.phase() == TradeJob.Phase.TAKE ? job.take() : job.place().orElseThrow()).equals(transfer.order())) return false;
            var entity = nativeLevel == null ? null : nativeLevel.getEntity(ActorBodyId.entityId(bootstrap.worldId(), job.actor()));
            return !(entity instanceof Villager resident) || FrontierV3SemanticMovement.arrived(nativeLevel, resident, job.target());
        }
        FrontierV3OwnedManufacturing.Input manufacturing(long tick) {
            var machines = bindings.homeStations(owner.owner.subject()).stream().flatMap(value -> value.state().stream()).toList();
            var living = people.stream().map(residents::get).flatMap(person -> person.authorityView().stream()).map(PersistentResidentAuthority.Projection::state)
                    .filter(ResidentAuthorityState::alive).map(value -> value.profile().orElseThrow()).toList();
            return FrontierV3OwnedManufacturing.capture(bootstrap, bindings, owner.owner.subject(), destination.state().orElseThrow(),
                    destination.sources.values().stream().map(ResourceStockGenesis.Source::container).toList(), bindings.activities().get(owner.owner.subject()).state().orElseThrow(), machines, living, tick);
        }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
            nativeLevel = level;
            if (owner.failed() || destination.failed() || bindings.finance().failed()) throw new IllegalStateException("trade participant stopped");
            var state = owner.state().orElse(null); var finance = bindings.finance().state().orElse(null);
            if (state == null || finance == null || destination.state().isEmpty() || bindings.activities().get(owner.owner.subject()).state().isEmpty()) return;
            var publication = owner.view().orElseThrow(); var job = state.job().orElse(null);
            cargo.values().forEach(value -> value.advance(level));
            pins.entrySet().removeIf(entry -> {
                var request = entry.getValue(); var stock = bindings.resources().get(entry.getKey());
                boolean done = stock.state().orElseThrow().accepted(request) || publication.refusedResource().equals(Optional.of(request)) || reply == null && state.resource().filter(request::equals).isEmpty();
                if (done) stock.completeCold(request); return done;
            });
            trace(level, state);
            if (reply != null) {
                if (!reply.isDone()) return; var receipt = reply.join(); reply = null; replyWaitReported.set(false);
                if (quoteReply) { nextQuote = level.getGameTime() + (receipt.accepted() ? Math.max(1, bootstrap.ruleset().cadence().strategicReviewInterval()) : 0); quoteReply = false; }
                owner.published(new PersistentTrade.Projection(receipt.state().revision(), receipt.state(), publication.refusedResource(), publication.refusedMoney(), publication.refusedSale()));
                if (receipt.accepted()) ready.run(); return;
            }
            if (group.advance(level, state)) { owner.opportunity = false; return; }
            if (job == null && quote(level, environment, state, finance)) return;
            if (job == null) group.prepare(level, environment, state, finance, manufacturing(level.getGameTime()));
            var economy = bindings.economies().get(owner.owner.subject()).state().orElse(null); if (economy == null) return;
            var actor = job == null ? candidate(economy) : job.actor(); if (actor == null) {
                owner.opportunity = false; if (group.prefer(null)) group.offer(level, state); return;
            }
            var person = residents.get(actor); if (person.failed() || person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()) return;
            var authority = person.authorityView().orElseThrow().state(); var body = person.bodyView().orElseThrow().state(); var facts = person.actuationFacts().orElseThrow();
            var offer = Optional.<TradeJob>empty();
            if (job == null) {
                if (prepared != null) {
                    var supplier = bindings.trades().get(prepared.agreement().seller().subject());
                    if (!TradeReview.offerCurrent(state, supplier == null ? null : supplier.state().orElse(null), finance, prepared.agreement(), level.getGameTime())) prepared = null;
                }
                if (authority.current().isPresent() || authority.pending().isPresent() || !authority.continuations().isEmpty()) { owner.opportunity = prepared != null; return; }
                if (prepared != null && (!prepared.actor().equals(actor) || prepared.agreement().expiresAt() <= level.getGameTime() || prepared.admission().expectedGeneration() != authority.generation()
                        || authority.current().isPresent() || authority.pending().isPresent() || !authority.continuations().isEmpty())) prepared = null;
                if (prepared == null) {
                    var sellers = state.participant().known().stream().map(peer -> bindings.trades().get(peer.settlementId())).filter(Objects::nonNull)
                            .filter(value -> value.state().isPresent() && bindings.resources().get(value.owner.subject()).state().isPresent())
                            .map(value -> new FrontierV3OwnedTradePlanning.Seller(value.state().orElseThrow(), bindings.resources().get(value.owner.subject()).state().orElseThrow(), bindings.resources().get(value.owner.subject()).sources)).toList();
                    prepared = planning.advance(environment, new FrontierV3OwnedTradePlanning.Input(environment.geometry(), state, authority, facts, destination.state().orElseThrow(), destination.sources,
                            finance, manufacturing(level.getGameTime()), sellers, level.getGameTime()), level.getGameTime()).orElse(null);
                }
                owner.opportunity = prepared != null;
                var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
                if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, null, "trade-selection", ActivityTrace.Kind.DECISION, prepared == null ? "PREPARING" : "OFFER", "", actor.value(), level.getGameTime(), state.revision(),
                        "ADVISORY", planning.observation());
                // Compare executable alternatives. A pending other transport
                // mode has neither a valid offer nor a lower-cost proof.
                boolean courierPermitted = economy.permissions().permits(ResidentWorkKind.LOGISTICS, actor);
                if (group.prefer(courierPermitted ? prepared : null)) {
                    if (group.offer(level, state)) { owner.opportunity = false; return; }
                }
                if (prepared == null || !courierPermitted) return;
                group.clear();
                offer = Optional.of(prepared); job = prepared;
            } else {
                prepared = null; planning.clear(); owner.opportunity = true;
                navigation.computeIfAbsent(actor, ignored -> new FrontierV3OwnedActivityNavigation(person, owner.owner, new FrontierV3ResidentBodyActivities(() -> bindings), ready)).advance(level, environment);
            }
            var source = bindings.resources().get(job.cargo().source().subject()); var seller = bindings.trades().get(job.agreement().seller().subject());
            if (source == null || seller == null || source.state().isEmpty() || seller.state().isEmpty()) return;
            if (source.failed() || seller.failed()) throw new IllegalStateException("declared seller stopped");
            cargo(source).advance(level); cargo(destination).advance(level);
            var hot = actuation(level, person, facts);
            var coldActor = hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(value -> new ResourceStockColdChange.Actor(body, value)) : Optional.<ResourceStockColdChange.Actor>empty();
            var arrival = Optional.<ActorStationArrival>empty(); var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
            if (hot.isPresent() && entity instanceof Villager resident && FrontierV3SemanticMovement.arrived(level, resident, job.target())) arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(),
                    body.sequence()), job.target()));
            var transfer = Optional.<ActorItemTransferStep>empty(); var cold = Optional.<ResourceStockColdChange.Transfer>empty(); boolean unavailable = false;
            var receiving = Optional.<ActorContainerItemOrder>empty(); var receivingEndpoint = Optional.<ShipmentEndpoint>empty();
            if (job.phase() == TradeJob.Phase.TO_DESTINATION && rejectedReceiver && state.resource().isEmpty()) {
                var replacement = cargo(destination).destination(level, environment, new FrontierV3OwnedCargo.Job(job.admission(), job.cargo().cargoAccount(), List.of(job.returnTo())), hot.isEmpty());
                if (replacement.isPresent()) {
                    var order = replacement.orElseThrow(); var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
                    receiving = Optional.of(new ActorContainerItemOrder(order.ownerId(), order.actorId(), order.direction(), new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(),
                            portion.destinationAccountId(), portion.destinationCustody(), Optional.of(job.cargo().claim().id()), portion.itemKind(), portion.lotQuantities()),
                            order.containerEndpoint(), order.station(), order.actorSlot(), order.goalOrdinal(), order.goalRevision()));
                    receivingEndpoint = Optional.of(destination.sources.get(order.containerEndpoint().containerId()).container().storage().orElseThrow().endpoint().withStation(order.station())); rejectedReceiver = false;
                }
            }
            var access = state.resource().filter(ResourceStockChange.Borrow.class::isInstance).map(ResourceStockChange.Borrow.class::cast).orElse(null);
            if (access != null && (job.phase() == TradeJob.Phase.TAKE || job.phase() == TradeJob.Phase.PLACE)) {
                var stock = job.phase() == TradeJob.Phase.TAKE ? source : destination;
                if (stock.state().orElseThrow().accepted(access)) {
                    var order = job.phase() == TradeJob.Phase.TAKE ? job.take() : job.place().orElseThrow();
                    if (hot.isPresent() && arrival.isPresent()) { transfer = cargo(stock).step(level, order, hot.orElseThrow(), body.sequence()); unavailable = transfer.isEmpty(); }
                    else if (coldActor.isPresent() && body.body().location().supportingSurface().equals(job.target())) {
                        var pinned = pins.get(stock.owner.subject());
                        if (pinned != null) cold = Optional.of(pinned);
                        else {
                            var resources = stock.state().orElseThrow(); var container = resources.sources().containers().get(order.containerEndpoint().containerId());
                            if (container != null && container.permitsCold()) {
                                var capacity = order.direction() == ActorContainerItemOrder.Direction.PLACE ? FrontierV3ColdStorageCapacity.capture(bindings, stock, container, order.portion().itemKind()) : Optional.<ColdContainerCapacity>empty();
                                if (order.direction() == ActorContainerItemOrder.Direction.TAKE || capacity.isPresent()) {
                                    var request = new ResourceStockColdChange.Transfer(stock.owner, new OwnerOperationId(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                                            resources.operationSequences().getOrDefault(new ResourceStockState.Requester(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1), access, coldActor.orElseThrow(), order, container, capacity);
                                    stock.prepareCold(request); pins.put(stock.owner.subject(), request); cold = Optional.of(request);
                                } else unavailable = true;
                            } else if (container == null) unavailable = true;
                        }
                    }
                    if (unavailable && job.phase() == TradeJob.Phase.PLACE) { rejectedReceiver = true; cargo(destination).rejected(order, level.getGameTime(), bootstrap.ruleset()); }
                }
            }
            var input = new TradeReview.Input(authority, body, source.state().orElseThrow(), destination.state().orElseThrow(), finance, seller.state().orElseThrow(), economy, hot, arrival, coldActor, cold, transfer,
                    offer, receiving, receivingEndpoint, publication.refusedResource(), publication.refusedMoney(), publication.refusedSale(), unavailable, level.getGameTime());
            reply = FrontierV3RetainedOwnerAsk.<PersistentTrade.Command, PersistentTrade.Receipt>ask(owner.actor,
                    answer -> new PersistentTrade.Review(state.revision(), input, answer), system, FrontierV3StoredTerrainInspection.loadExecutor(level),
                    owner::failed, error -> reportReplyWait("review"), Duration.ofSeconds(3));
            reply.whenComplete((ignored, failure) -> ready.run());
        }
        private void reportReplyWait(String operation) {
            if (replyWaitReported.compareAndSet(false, true))
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_TRADE_REPLY_WAIT owner={} operation={} result=UNKNOWN retaining=true", owner.owner, operation);
        }
        SubjectId candidate(SettlementEconomyState economy) {
            return people.stream().filter(actor -> {
                var person = residents.get(actor); var authority = person.authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null);
                return authority != null && authority.alive() && authority.current().isEmpty() && authority.pending().isEmpty() && authority.continuations().isEmpty()
                        && authority.profile().orElseThrow().capability(HumanCapability.LOGISTICS) > 0;
            }).sorted(Comparator.comparing((SubjectId actor) -> !economy.permissions().permits(ResidentWorkKind.LOGISTICS, actor))
                    .thenComparing(actor -> prepared == null || !prepared.actor().equals(actor))
                    .thenComparing(Comparator.comparingInt((SubjectId actor) -> residents.get(actor).authorityView().orElseThrow().state().profile().orElseThrow().capability(HumanCapability.LOGISTICS)).reversed())
                    .thenComparing(actor -> actor)).findFirst().orElse(null);
        }
        boolean quote(ServerLevel level, FrontierV3ResidentEnvironment environment, TradeOwnerState state, FinanceOwnerState finance) {
            if (quotation != null) {
                if (!quotation.isDone()) return true; var next = quotation.join(); quotation = null; long revision = quoteRevision;
                reply = FrontierV3RetainedOwnerAsk.<PersistentTrade.Command, PersistentTrade.Receipt>ask(owner.actor,
                        answer -> new PersistentTrade.Quote(revision, next.participant(), next.intents(), next.expires(), answer), system,
                        FrontierV3StoredTerrainInspection.loadExecutor(level), owner::failed, error -> reportReplyWait("quote"), Duration.ofSeconds(3));
                quoteReply = true; reply.whenComplete((ignored, failure) -> ready.run()); return true;
            }
            if (level.getGameTime() < nextQuote) return false;
            var input = manufacturing(level.getGameTime()); var stock = destination.state().orElseThrow(); long tick = level.getGameTime();
            environment.<TradeQuotePlanning.Quote>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner.subject()), ScheduledExecutionUrgency.ORDINARY,
                    () -> Optional.of(TradeQuotePlanning.calculate(bootstrap.ruleset(), state, stock, input.stores(), finance, input.calculate(), tick))).ifPresent(value -> { quoteRevision = state.revision(); quotation = value;
                            value.whenComplete((ignored, failure) ->
                            ready.run()); }); return true;
        }
        void trace(ServerLevel level, TradeOwnerState state) {
            if (traced == state) return; var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (ActivityTrace.enabled(scope)) state.job().ifPresent(job -> ActivityTrace.record(scope, job.admission().successor(), "trade", ActivityTrace.Kind.STATE,
                    job.phase().name(), "", job.id().value(), level.getGameTime(), state.revision(), "OWNER_CURSOR", Map.of("seller", job.agreement().seller().subject().value(), "item", job.agreement().item(), "quantity",
                            job.agreement().quantity(), "price", job.agreement().price().raw(), "transportCost", job.agreement().transportCost().raw(), "resourcePending", state.resource().isPresent(), "moneyPending",
                            state.money().isPresent(), "sellerPending", state.counterparty().isPresent())));
            traced = state;
        }
    }
    static com.google.gson.JsonObject diagnostic(FrontierV3SecurityOwners.Bindings bindings, SubjectId home) {
        var result = new com.google.gson.JsonObject(); var handle = bindings.trades().get(home);
        if (handle == null) { result.addProperty("status", "unknown_settlement"); return result; }
        var state = handle.state().orElse(null); var finance = bindings.finance().state().orElse(null);
        if (state == null || finance == null) { result.addProperty("status", "pending"); return result; }
        result.addProperty("status", "ok"); result.addProperty("ownership", "PEKKO_PERSISTENT"); result.addProperty("revision", state.revision());
        result.addProperty("active", state.job().isPresent() || state.group().isPresent()); result.addProperty("opportunity", handle.opportunity); result.addProperty("quoteExpires", state.quoteExpires());
        result.addProperty("buyInterests", state.intents().stream().filter(value -> value.side() == GoodsTradeOrder.Side.BUY).count());
        result.addProperty("saleInterests", state.intents().stream().filter(value -> value.side() == GoodsTradeOrder.Side.SELL).count());
        var account = finance.ledger().require(home); result.addProperty("balanceRaw", account.balance().raw()); result.addProperty("availableRaw", finance.ledger().availableToReserve(home).raw());
        result.addProperty("hasPaidTrade", account.turnover().paid().raw() > 0); result.addProperty("paidRaw", account.turnover().paid().raw());
        var receipt = finance.receipts().get(handle.owner); result.addProperty("moneyHeld", receipt instanceof FinanceChange.Hold);
        if (receipt != null) { result.addProperty("lastMoney", receipt.operation().kind().name()); result.addProperty("lastTrade", receipt.reservation().reasonId().value()); }
        state.group().ifPresent(job -> {
            result.addProperty("trade", job.agreement().id().value()); result.addProperty("phase", job.phase().name()); result.addProperty("fulfillment", "GROUP");
            result.addProperty("dispatcher", job.proposal().controller().subject().value()); result.addProperty("mission", job.proposal().id().value());
            result.addProperty("quantity", job.agreement().quantity()); result.addProperty("acquired", job.acquired());
            result.addProperty("seller", job.agreement().seller().subject().value()); result.addProperty("item", job.agreement().item());
            result.addProperty("priceRaw", job.agreement().price().raw()); result.addProperty("transportCostRaw", job.agreement().transportCost().raw());
            result.add("home", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(job.proposal().home().standingBody())));
            result.add("source", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(job.proposal().source().standingBody())));
            result.add("destination", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(job.proposal().destination().standingBody())));
            job.proposal().asset().ifPresent(asset -> result.addProperty("packActor", asset.actorId().value()));
            var members = new com.google.gson.JsonArray(); job.proposal().group().members().forEach(member -> members.add(member.actorId().value())); result.add("members", members);
            var transport = bindings.transports().get(job.proposal().controller().subject());
            if (transport != null) transport.state().ifPresent(current -> current.job().filter(mission -> mission.id().equals(job.proposal().id())).ifPresent(mission -> {
                result.addProperty("transportPhase", mission.phase().name()); result.addProperty("transportItem", mission.item()); result.addProperty("transportRest", mission.rest().isPresent());
                result.addProperty("resourcePending", current.resource().map(value -> value.operation().kind().name()).orElse(""));
            }));
        });
        state.job().ifPresent(job -> {
            result.addProperty("trade", job.id().value()); result.addProperty("actor", job.actor().value()); result.addProperty("phase", job.phase().name()); result.addProperty("seller", job.agreement().seller().subject().value());
            result.addProperty("item", job.agreement().item()); result.addProperty("quantity", job.agreement().quantity()); result.addProperty("priceRaw", job.agreement().price().raw()); result.addProperty("transportCostRaw",
                    job.agreement().transportCost().raw());
            result.add("target", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(job.target().standingBody())));
            result.addProperty("resourcePending", state.resource().map(value -> value.operation().kind().name()).orElse(""));
            result.addProperty("moneyPending", state.money().map(value -> value.operation().kind().name()).orElse(""));
            for (var stock : List.of(job.cargo().source(), job.cargo().destination())) {
                var entry = bindings.resources().get(stock.subject()).state().map(value -> value.cargo().entry(handle.owner, job.agreement().id())).orElse(null);
                result.addProperty(stock.equals(job.cargo().source()) ? "sourceCargo" : "destinationCargo", entry == null ? "NONE" : entry.phase().name());
            }
        });
        return result;
    }
    private Optional<ActorActuationId> actuation(ServerLevel level, FrontierV3ResidentOwners.ResidentHandle person, ActorActuationFacts facts) {
        var binding = facts.body().orElse(null); var execution = facts.execution().orElse(null); if (binding == null || execution == null || !facts.executionAdmitted()) return Optional.empty();
        var id = new ActorActuationId(new ActorBodyId(person.declaration().id(), binding.authorityEpoch()), execution); var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), person.declaration().id()));
        return entity instanceof Villager resident && FrontierV3ActorActuation.current(facts, id, resident) ? Optional.of(id) : Optional.empty();
    }
}
