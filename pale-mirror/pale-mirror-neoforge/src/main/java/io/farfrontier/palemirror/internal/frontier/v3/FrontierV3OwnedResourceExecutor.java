package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.pattern.Patterns;

/** One client's retained stock transfer through the common native operation executor.
 * Futures wake this continuation; none is joined before completion. */
final class FrontierV3OwnedResourceExecutor {
    sealed interface ContainerAccess permits NativeAccess, MobileAccess {
        boolean permitted(ResourceStockChange.Transfer request, Mob recipient);
        boolean ready(ResourceStockChange.Transfer request, Mob recipient);
        Optional<FrontierV3PhysicalContainer> storage(ServerLevel level);
        FrontierV3ResourceTransferOperation.Transfer prepare(ServerLevel level, ResourceStockChange.Transfer request, FrontierV3PhysicalContainer storage, Mob recipient,
                List<PhysicalStackBinding> before, List<PhysicalStackBinding> destination, java.util.function.BiPredicate<InventoryCustody.ContainerSlot, ItemStack> exact);
    }
    record NativeAccess(ActorActuationFacts actor, ResourceStockGenesis.Source source, boolean serviceAdmitted) implements ContainerAccess {
        public boolean permitted(ResourceStockChange.Transfer request, Mob resident) {
            if (!(request.order() instanceof ActorContainerItemOrder order)) return false;
            var container = source.container(); var surface = source.surface(); var custody = source.custody();
            long epoch = order.direction() == ActorContainerItemOrder.Direction.TAKE ? request.step().sourceEpoch() : request.step().destinationEpoch();
            return serviceAdmitted && request.mobile().isEmpty() && actor.world().equals(request.target().world())
                    && FrontierV3ActorActuation.current(actor, request.actuation(), resident)
                    && ResourceStockTransferScope.permits(source, request.target().subject(), order)
                    && surface.containerId().equals(container.id()) && surface.fixed() && surface.status() == ContainerSurfaceStatus.ACTIVE
                    && custody.status() == PhysicalCustodyLeaseStatus.ACQUIRED && custody.authorityEpoch() == epoch;
        }

        public boolean ready(ResourceStockChange.Transfer request, Mob resident) {
            var station = request.order().station();
            return actor.location().supportingSurface().equals(station)
                    && BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(station, source.surface().position())
                    && FrontierV3EquipmentServicePort.bodyAtAssignedStation(resident, station.support());
        }
        public Optional<FrontierV3PhysicalContainer> storage(ServerLevel level) {
            var at = source.surface().position();
            return FrontierV3FixedContainerProviders.inspect(level, new BlockPos(at.x(), at.y(), at.z()), source.container()).filter(FrontierV3PhysicalContainer::declared);
        }
        public FrontierV3ResourceTransferOperation.Transfer prepare(ServerLevel level, ResourceStockChange.Transfer request, FrontierV3PhysicalContainer storage, Mob recipient,
                List<PhysicalStackBinding> before, List<PhysicalStackBinding> destination, java.util.function.BiPredicate<InventoryCustody.ContainerSlot, ItemStack> exact) {
            return FrontierV3ResourceTransferOperation.prepare(level, request, source, storage, recipient, before, destination, exact);
        }
    }
    record MobileAccess(ActorActuationFacts actor, ActorActuationFacts carrier, ResourceStockMobileAccess mobile, boolean serviceAdmitted) implements ContainerAccess {
        private Optional<net.minecraft.world.entity.animal.horse.Donkey> donor(ServerLevel level) {
            var entity = level.getEntity(ActorBodyId.entityId(actor.world(), mobile.donor().execution().actorId()));
            return entity instanceof net.minecraft.world.entity.animal.horse.Donkey donkey
                    && FrontierV3ActorCarrierComposition.declaredBy(donkey).filter(value -> value.actorId().equals(mobile.donor().execution().actorId()) && value.epoch() == mobile.source().epoch()).isPresent()
                    ? Optional.of(donkey) : Optional.empty();
        }
        public boolean permitted(ResourceStockChange.Transfer request, Mob recipient) {
            if (!(recipient.level() instanceof ServerLevel level) || !serviceAdmitted || !request.mobile().equals(Optional.of(mobile))
                    || actor.location().kind() != ActorKind.RESIDENT || !FrontierV3ActorActuation.current(actor, request.actuation(), recipient)) return false;
            var actuation = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(mobile.source().carrier().body(), mobile.donor().execution());
            return donor(level).filter(value -> FrontierV3ActorActuation.current(carrier, actuation, value)).isPresent() && ready(request, recipient);
        }
        public boolean ready(ResourceStockChange.Transfer request, Mob recipient) {
            if (!(recipient.level() instanceof ServerLevel level)) return false;
            var station = request.order().station(); var center = mobile.source().carrier().authority().body().location().supportingSurface();
            return actor.location().supportingSurface().equals(station) && carrier.location().supportingSurface().equals(center)
                    && FrontierV3EquipmentServicePort.bodyAtAssignedStation(recipient, station.support())
                    && donor(level).filter(value -> FrontierV3EquipmentServicePort.bodyAtAssignedStation(value, center.support())
                        && recipient.distanceToSqr(value) <= 9.0).isPresent();
        }
        public Optional<FrontierV3PhysicalContainer> storage(ServerLevel level) {
            return donor(level).filter(value -> value.hasChest()).map(value -> FrontierV3PhysicalContainer.attached(mobile.source().custody().containerId(), mobile.source().slots(), value))
                    .filter(FrontierV3PhysicalContainer::declared);
        }
        public FrontierV3ResourceTransferOperation.Transfer prepare(ServerLevel level, ResourceStockChange.Transfer request, FrontierV3PhysicalContainer storage, Mob recipient,
                List<PhysicalStackBinding> before, List<PhysicalStackBinding> destination, java.util.function.BiPredicate<InventoryCustody.ContainerSlot, ItemStack> exact) {
            return FrontierV3ResourceTransferOperation.prepareMobile(level, request, storage, donor(level).orElseThrow(), recipient, before, destination, exact);
        }
    }
    record Access(PersistentResourceStock.Indexed read, Optional<? extends ContainerAccess> nativeAccess) { }
    interface Source {
        Optional<Access> current();
        boolean exactItem(InventoryCustody.ContainerSlot slot, ItemStack actual);
        default boolean stillAdmitted(ResourceStockChange.Prepared request) { return true; }
        default Optional<ResourceStockGenesis.Source> fixedSource(io.farfrontier.palemirror.frontier.v3.api.SubjectId container) { return Optional.empty(); }
        default boolean sourceTransferCurrent(ServerLevel level, ResourceStockSourceTransfer request) { return false; }
        default boolean sourceActorCurrent(ServerLevel level, ResourceStockChange.Borrow access, ResourceStockColdChange.Actor actor) { return false; }
        default Optional<ActorActuationFacts> consumption(ResourceStockChange.Consume request) { return Optional.empty(); }
        default boolean consumptionAdmitted(ResourceStockChange.Consume request, Villager resident) { return false; }
    }
    enum Step { IDLE, WAITING_FACTS, WAITING_NATIVE, WAITING_CANONICAL, CONFLICT }
    private final CanonicalOwnerId owner, client;
    private final ActorRef<PersistentResourceStock.Command> resource;
    private final ActorSystem<?> system;
    private final Source source;
    private final Runnable ready;
    private final Duration timeout;
    private CompletableFuture<PersistentResourceStock.Receipt> reply;
    private Throwable failure;
    private java.util.UUID closingNative;
    private final FrontierV3NativeSourceLease sourceLeases;
    /** Local readiness, not an admitted native effect. The source generation
     * may change while Minecraft finishes loading this exact current visit. */
    record SourceDemand(ResourceStockChange.Borrow access, ActorContainerItemOrder order, ResourceStockColdChange.Actor actor,
            java.util.function.BooleanSupplier visitCurrent) {
        SourceDemand {
            Objects.requireNonNull(visitCurrent); ResourceStockTransferScope.require(access, order);
            if (!actor.id().equals(order.actorId()) || !actor.state().body().owner().world().equals(access.target().world())
                    || !actor.state().body().location().supportingSurface().equals(order.station()))
                throw new IllegalArgumentException("source readiness requires its exact absent actor at the current visit");
        }
        boolean retainedBy(ResourceStockState state, boolean actorCurrent) {
            var source = state.sources().containers().get(order.containerEndpoint().containerId());
            return state.accepted(access) && actorCurrent && visitCurrent.getAsBoolean() && source != null
                    && (source.phase() == ResourceStockSource.Phase.HOT || source.phase() == ResourceStockSource.Phase.LOADING);
        }
        UUID lease() {
            return UUID.nameUUIDFromBytes(("readiness/" + access.operation() + "/" + order.containerEndpoint().containerId())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }
    private SourceDemand sourceDemand;
    ResourceStockSourcePreparation prepareSourceTransfer(ServerLevel level, FrontierV3SecurityOwners.Bindings bindings,
            FrontierV3SecurityOwners.ResourceHandle resource, ResourceStockChange.Borrow access, ActorContainerItemOrder order,
            ResourceStockColdChange.Actor actor, java.util.function.BooleanSupplier visitCurrent, Runnable continuation) {
        if (!resource.owner.equals(owner) || !access.client().equals(client)) throw new IllegalArgumentException("foreign source readiness client");
        var state = resource.state().orElse(null); var installed = source.fixedSource(order.containerEndpoint().containerId()).orElse(null);
        var demand = new SourceDemand(access, order, actor, visitCurrent);
        if (state == null || installed == null || !demand.retainedBy(state, source.sourceActorCurrent(level, access, actor))) return ResourceStockSourcePreparation.waiting();
        sourceDemand = demand;
        var at = installed.surface().position();
        boolean available = sourceLeases.request(level, demand.lease(), List.of(new net.minecraft.core.BlockPos(at.x(), at.y(), at.z())), continuation);
        var scope = FrontierV3ActivityTrace.scope(level, owner.subject());
        if (io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(scope))
            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, access.activity().execution(), "stock-source-readiness",
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,
                available ? "AVAILABLE" : "PENDING", "CURRENT_CONTAINER_VISIT", order.containerEndpoint().containerId().value(), level.getGameTime(), state.revision(), "NATIVE_SOURCE",
                Map.of("sourcePhase", state.sources().containers().get(order.containerEndpoint().containerId()).phase().name(), "direction", order.direction().name()));
        var preparation = FrontierV3SourceStockOperation.request(level, bindings, resource, client, access, order, actor);
        if (preparation.unavailable()) {
            sourceDemand = null;
        }
        return preparation;
    }

    FrontierV3OwnedResourceExecutor(CanonicalOwnerId owner, CanonicalOwnerId client, ActorRef<PersistentResourceStock.Command> resource,
            ActorSystem<?> system, Source source, Runnable ready, Duration timeout) {
        this.owner = Objects.requireNonNull(owner); this.client = Objects.requireNonNull(client); this.resource = Objects.requireNonNull(resource);
        this.sourceLeases=new FrontierV3NativeSourceLease(client, ready);
        this.system = Objects.requireNonNull(system); this.source = Objects.requireNonNull(source); this.ready = Objects.requireNonNull(ready); this.timeout = Objects.requireNonNull(timeout);
        if (owner.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !owner.world().equals(client.world())
                || timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofSeconds(10)) > 0)
            throw new IllegalArgumentException("stock executor requires its declared owner/client and bounded timeout");
    }
    Optional<Throwable> failure() { return Optional.ofNullable(failure); }
    void releaseNativeSources(ServerLevel level) { sourceDemand = null; sourceLeases.retain(level,Set.of()); }
    Step advance(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("owned stock execution outside server thread");
        if (reply != null) {
            if (!reply.isDone()) return Step.WAITING_CANONICAL;
            try {
                var received = reply.join();
                if (received.status() != PersistentResourceStock.Status.CURRENT || !received.state().owner().equals(owner))
                    throw new IllegalStateException("stock consequence refused or misaddressed: " + received.status());
                // The resource actor builds and publishes its own indexes. A
                // reply never rebuilds the ledger/indexes on the Minecraft thread.
                if(closingNative != null) { FrontierV3OperationLedger.get(level).forgetCheckpoint(closingNative); closingNative = null; }
                failure = null;
            } catch (CompletionException unavailable) { failure = unavailable.getCause(); return Step.WAITING_CANONICAL; }
            finally { reply = null; }
        }
        var access = source.current().orElse(null); if (access == null) { releaseNativeSources(level); return Step.WAITING_FACTS; }
        var state = access.read().state();
        var currentSource=Optional.ofNullable(state.pending().get(client)).map(ResourceStockState.Pending::request).filter(ResourceStockSourceTransfer.class::isInstance);
        var retainedSources = new HashSet<UUID>();
        currentSource.ifPresent(request -> retainedSources.add(UUID.nameUUIDFromBytes(FrontierV3ResourceTransferOperation.key(request).getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        if (sourceDemand != null) {
            if (sourceDemand.retainedBy(state, source.sourceActorCurrent(level, sourceDemand.access(), sourceDemand.actor()))) retainedSources.add(sourceDemand.lease());
            else sourceDemand = null;
        }
        sourceLeases.retain(level, retainedSources);
        if (!state.owner().equals(owner)) throw new IllegalArgumentException("foreign stock executor read model");
        var pending = state.pending().get(client);
        if (pending == null) return Step.IDLE;
        if (pending.observed().isEmpty()
                && (!source.stillAdmitted(pending.request()) || currentSavedDeparture(level, pending.request()))) {
            var request = pending.request();
            var protocol = request instanceof ResourceStockChange.Consume ? FrontierV3OperationReceipt.Protocol.MEAL_CONSUME : FrontierV3ResourceTransferOperation.PROTOCOL;
            var unused = FrontierV3MinecraftOperation.cancelUnusedOperation(level, protocol, owner.subject(), FrontierV3ResourceTransferOperation.key(request));
            if (unused.isPresent() && unused.orElseThrow().cancelledTicket().isEmpty()) {
                send(level, new ResourceStockChange.Unattempted(request, request.physicalPublisher()));
                return Step.WAITING_CANONICAL;
            }
        }
        if (pending.request() instanceof ResourceStockSourceTransfer request) return sourceTransfer(level,pending,request);
        if (pending.request() instanceof ResourceStockChange.Consume request) return consume(level, pending, request);
        if (!(pending.request() instanceof ResourceStockChange.Transfer request)) return Step.IDLE;
        var observed = pending.observed().orElse(null);
        if (observed != null && observed.outcome() != ResourceStockChange.Outcome.AMBIGUOUS) return close(level, observed);
        var journal = FrontierV3OperationLedger.get(level);
        var retained = journal.find(FrontierV3ResourceTransferOperation.PROTOCOL, owner.subject(), FrontierV3ResourceTransferOperation.key(request)).orElse(null);
        var portion = (ActorContainerItemOrder.Portion.Fungible) request.order().portion();
        var before = access.read().bindings().getOrDefault(portion.sourceAccountId(), List.of());
        var destinationBefore = access.read().bindings().getOrDefault(portion.destinationAccountId(), List.of());
        if (retained != null && valid(request, retained) && (retained.cancelled()
                || retained.applied().equals(retained.declaration().participants()) && FrontierV3MinecraftOperation.recoverOutcome(level, retained.ticket()))) {
            send(level, observation(request, retained, retained.cancelled() ? ResourceStockChange.Outcome.UNUSED : ResourceStockChange.Outcome.APPLIED,
                    retained.cancelled() ? null : FrontierV3ResourceTransferOperation.images(request, before, destinationBefore)));
            return Step.WAITING_CANONICAL;
        }
        var physical = access.nativeAccess().orElse(null); if (physical == null) return Step.WAITING_FACTS;
        var storage = physical.storage(level).orElse(null);
        var entity = level.getEntity(ActorBodyId.entityId(owner.world(), request.actorId()));
        if (storage == null || !(entity instanceof Mob resident)) return Step.WAITING_FACTS;
        var body = FrontierV3ActorCarrierComposition.declaredBy(resident).orElse(null);
        if (body == null || body.epoch() != request.actuation().body().physicalEpoch()) return Step.WAITING_FACTS;
        var storageWrites=FrontierV3PersistentHosts.exactMenuMove(level);
        boolean disrupted=storageWrites!=null && storageWrites.disrupting(request.order() instanceof ActorContainerItemOrder order ? order.containerEndpoint().containerId() : owner.subject());
        if (!disrupted && physical.permitted(request, resident) && !physical.ready(request, resident)) return Step.WAITING_FACTS;
        var transfer = physical.prepare(level, request, storage, resident, before, destinationBefore, source::exactItem);
        var result = transfer.apply(level, () -> !disrupted && source.current().filter(current -> {
            var retainedRequest = current.read().state().pending().get(client);
            return retainedRequest != null && retainedRequest.request().equals(request) && retainedRequest.observed().isEmpty()
                    && request.access().equals(current.read().state().access().get(client));
        }).flatMap(Access::nativeAccess).filter(current -> current.permitted(request, resident) && current.ready(request, resident)).isPresent());
        if (result.pending()) {
            return Step.WAITING_NATIVE;
        }
        var operation = journal.require(result.ticket()); if (!valid(request, operation)) return Step.CONFLICT;
        var outcome = result.complete() ? ResourceStockChange.Outcome.APPLIED
                : result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED && operation.cancelled()
                    ? ResourceStockChange.Outcome.UNUSED : ResourceStockChange.Outcome.AMBIGUOUS;
        var next = observation(request, operation, outcome, outcome == ResourceStockChange.Outcome.APPLIED ? transfer.images() : null);
        if (!pending.observed().equals(Optional.of(next))) send(level, next);
        return outcome == ResourceStockChange.Outcome.AMBIGUOUS ? Step.CONFLICT : Step.WAITING_CANONICAL;
    }
    private Step sourceTransfer(ServerLevel level,ResourceStockState.Pending pending,ResourceStockSourceTransfer request) {
        if(pending.observed().filter(value -> value.outcome()!=ResourceStockChange.Outcome.AMBIGUOUS).isPresent())return close(level,pending.observed().orElseThrow());
        var read=source.current().orElseThrow().read().state();var after=request.after(read.resources());
        boolean taking=request.order().direction()==ActorContainerItemOrder.Direction.TAKE;
        var images=new FrontierV3ResourceTransferOperation.Images(taking?after:List.of(),taking?List.of():after);
        var journal=FrontierV3OperationLedger.get(level);var key=FrontierV3ResourceTransferOperation.key(request);
        var retained=journal.find(FrontierV3ResourceTransferOperation.PROTOCOL,owner.subject(),key).orElse(null);
        if(retained!=null && valid(request,retained) && (retained.cancelled()
                || retained.applied().equals(retained.declaration().participants()) && FrontierV3MinecraftOperation.recoverOutcome(level,retained.ticket()))) {
            send(level,observation(request,retained,retained.cancelled()?ResourceStockChange.Outcome.UNUSED:ResourceStockChange.Outcome.APPLIED,retained.cancelled()?null:images));
            return Step.WAITING_CANONICAL;
        }
        var installed=source.fixedSource(request.source().container()).orElse(null);
        var attempt=installed==null?Optional.<FrontierV3OwnedStockOperation.Attempt>empty():FrontierV3SourceStockOperation.prepare(level,installed,request,after);
        if(attempt.isEmpty() || !source.sourceTransferCurrent(level,request) || !request.source().equals(read.sources().containers().get(request.source().container()))) {
            var unused=FrontierV3MinecraftOperation.cancelUnusedOperation(level,FrontierV3ResourceTransferOperation.PROTOCOL,owner.subject(),key);
            if(unused.isEmpty())return Step.WAITING_NATIVE;
            if(unused.orElseThrow().cancelledTicket().isPresent())send(level,observation(request,journal.require(unused.orElseThrow().cancelledTicket().orElseThrow()),ResourceStockChange.Outcome.UNUSED,null));
            else send(level,new ResourceStockChange.Unattempted(request,request.physicalPublisher()));
            return Step.WAITING_CANONICAL;
        }
        var point=installed.surface().position();var lease=java.util.UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if(!sourceLeases.acquire(level,lease,List.of(new net.minecraft.core.BlockPos(point.x(),point.y(),point.z()))))return Step.WAITING_FACTS;
        var nativeAttempt=attempt.orElseThrow();
        var declaration=new FrontierV3OperationReceipt.Declaration(FrontierV3ResourceTransferOperation.PROTOCOL,owner.subject(),key,FrontierV3ResourceTransferOperation.fingerprint(request),
                nativeAttempt.participants().stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        var result=FrontierV3MinecraftOperation.apply(level,declaration,nativeAttempt.participants(),
                () -> source.sourceTransferCurrent(level,request) && nativeAttempt.permitted().getAsBoolean(),nativeAttempt.effect(),nativeAttempt.completed());
        if(result.pending())return Step.WAITING_NATIVE;
        var receipt=journal.require(result.ticket());var outcome=result.complete()?ResourceStockChange.Outcome.APPLIED:receipt.cancelled()?ResourceStockChange.Outcome.UNUSED:ResourceStockChange.Outcome.AMBIGUOUS;
        send(level,observation(request,receipt,outcome,outcome==ResourceStockChange.Outcome.APPLIED?images:null));
        return outcome==ResourceStockChange.Outcome.AMBIGUOUS?Step.CONFLICT:Step.WAITING_CANONICAL;
    }
    /**
     * A prepared native effect must release an exact departed body before that
     * body can finish its COLD handoff. The operation ledger still decides
     * whether the effect was unstarted, cancelled, or already applied.
     */
    private boolean currentSavedDeparture(ServerLevel level, ResourceStockChange.Prepared request) {
        var actuation = request.hotActuation().orElse(null);
        if (actuation == null) return false;
        var body = actuation.body();
        var entity = ActorBodyId.entityId(owner.world(), body.actorId());
        if (level.getEntity(entity) != null) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, owner.world());
        var receipt = ledger.bodyDeparture(body.actorId()).orElse(null);
        return receipt != null && receipt.identity().entityId().equals(entity)
                && receipt.identity().epoch() == body.physicalEpoch()
                && ledger.savedBodyDeparture(receipt)
                && ledger.currentBodyResidence(body.actorId(), receipt.residenceGeneration())
                && !ledger.returnRead(body.actorId())
                && !FrontierV3ActorBodyController.departureReadPending(level, receipt);
    }
    private Step consume(ServerLevel level, ResourceStockState.Pending pending, ResourceStockChange.Consume request) {
        var observed = pending.observed().orElse(null);
        if (observed != null && observed.outcome() != ResourceStockChange.Outcome.AMBIGUOUS) return close(level, observed);
        var journal = FrontierV3OperationLedger.get(level);
        var protocol = FrontierV3OperationReceipt.Protocol.MEAL_CONSUME;
        var retained = journal.find(protocol, owner.subject(), FrontierV3ResourceTransferOperation.key(request)).orElse(null);
        var images = new FrontierV3ResourceTransferOperation.Images(request.remaining(), List.of());
        if (retained != null && valid(request, retained) && (retained.cancelled()
                || retained.applied().equals(retained.declaration().participants()) && FrontierV3MinecraftOperation.recoverOutcome(level, retained.ticket()))) {
            send(level, observation(request, retained, retained.cancelled() ? ResourceStockChange.Outcome.UNUSED : ResourceStockChange.Outcome.APPLIED,
                    retained.cancelled() ? null : images)); return Step.WAITING_CANONICAL;
        }
        var facts = source.consumption(request).orElse(null);
        var entity = level.getEntity(ActorBodyId.entityId(owner.world(), request.actorId()));
        if (facts == null || !(entity instanceof Villager resident)) return Step.WAITING_FACTS;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(resident).orElse(null);
        if (declaration == null || declaration.epoch() != request.actuation().body().physicalEpoch()) return Step.WAITING_FACTS;
        var slot = switch (request.binding().address()) {
            case PhysicalStackAddress.ActorPocket pocket -> new ActorItemSlot.Pocket(pocket.slot());
            case PhysicalStackAddress.ActorHand hand -> new ActorItemSlot.Hand(hand.hand());
            default -> throw new IllegalArgumentException("food consumption lacks its carried slot");
        };
        var before = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(request.binding().itemKind())), request.binding().quantity());
        var after = before.copy(); after.shrink(request.lots().values().stream().mapToInt(Integer::intValue).sum());
        var participant = FrontierV3OperationEntityParticipant.current(resident, declaration.epoch());
        var operation = new FrontierV3OperationReceipt.Declaration(protocol, owner.subject(), FrontierV3ResourceTransferOperation.key(request),
                FrontierV3ResourceTransferOperation.fingerprint(request), Set.of(participant.identity()));
        var result = FrontierV3MinecraftOperation.apply(level, operation, List.of(participant),
                () -> source.current().filter(current -> Optional.ofNullable(current.read().state().pending().get(client)).filter(value -> value.request().equals(request) && value.observed().isEmpty()).isPresent()).isPresent()
                        && source.consumptionAdmitted(request, resident)
                        && source.consumption(request).filter(current -> FrontierV3ActorActuation.current(current, request.actuation(), resident)).isPresent()
                        && ItemStack.matches(FrontierV3ActorResourceSlots.get(resident, slot), before),
                FrontierV3NativeEffect.observed(() -> { FrontierV3ActorResourceSlots.set(resident, slot, after.copy()); return true; }),
                () -> ItemStack.matches(FrontierV3ActorResourceSlots.get(resident, slot), after));
        if (result.pending()) return Step.WAITING_NATIVE;
        var receipt = journal.require(result.ticket());
        if (!valid(request, receipt)) return Step.CONFLICT;
        var outcome = result.complete() ? ResourceStockChange.Outcome.APPLIED
                : result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED && receipt.cancelled() ? ResourceStockChange.Outcome.UNUSED : ResourceStockChange.Outcome.AMBIGUOUS;
        var next = observation(request, receipt, outcome, outcome == ResourceStockChange.Outcome.APPLIED ? images : null);
        if (!pending.observed().equals(Optional.of(next))) send(level, next);
        return outcome == ResourceStockChange.Outcome.AMBIGUOUS ? Step.CONFLICT : Step.WAITING_CANONICAL;
    }
    private boolean valid(ResourceStockChange.Prepared request, FrontierV3OperationReceipt operation) {
        return operation.declaration().protocol() == (request instanceof ResourceStockChange.Consume ? FrontierV3OperationReceipt.Protocol.MEAL_CONSUME : FrontierV3ResourceTransferOperation.PROTOCOL)
                && operation.declaration().owner().equals(owner.subject())
                && operation.declaration().operation().equals(FrontierV3ResourceTransferOperation.key(request))
                && operation.declaration().fingerprint().equals(FrontierV3ResourceTransferOperation.fingerprint(request));
    }
    private ResourceStockChange.Observed observation(ResourceStockChange.Prepared request, FrontierV3OperationReceipt operation,
            ResourceStockChange.Outcome outcome, FrontierV3ResourceTransferOperation.Images images) {
        var publisher = request.physicalPublisher();
        return new ResourceStockChange.Observed(request, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_OUTCOME, operation.sequence()), outcome,
                images == null ? List.of() : images.source(), images == null ? List.of() : images.destination(), operation.ticket(), operation.declaration().fingerprint());
    }
    private Step close(ServerLevel level, ResourceStockChange.Observed observed) {
        var journal = FrontierV3OperationLedger.get(level); var operation = journal.find(observed.nativeTicket()).orElse(null);
        if (operation == null) return Step.CONFLICT;
        {
            if (!valid(observed.request(), operation)
                    || operation.sequence() != observed.operation().sequence() || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || (observed.outcome() == ResourceStockChange.Outcome.UNUSED) != operation.cancelled()) return Step.CONFLICT;
            if (!FrontierV3MinecraftOperation.recoverOutcome(level, operation.ticket())) return Step.WAITING_NATIVE;
            journal.closeOwner(operation.ticket());
            closingNative = operation.ticket();
        }
        send(level, new ResourceStockChange.Closed(observed, new OwnerOperationId(observed.operation().producer(),
                OwnerOperationId.Kind.RESOURCE_CLOSED, observed.operation().sequence())));
        return Step.WAITING_CANONICAL;
    }
    private void send(ServerLevel level, ResourceStockChange change) {
        reply = Patterns.retry(
                () -> AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(resource,
                        response -> new PersistentResourceStock.Change(change, response), timeout, system.scheduler()),
                2, Duration.ofMillis(50), system).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run());
    }
}
