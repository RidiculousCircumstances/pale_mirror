package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** One bounded delivery transition. Geometry/receiving selection is prepared
 * outside this reducer; inventory effects use the existing shared protocols. */
public final class LogisticsReview {
    private LogisticsReview() { }
    public enum Receiving {
        READY, APPROACH, CONTACT_ADOPTION, SOURCE_PUBLICATION, CAPACITY, EQUIPMENT_RECEIVER;
        public boolean pending() { return this != READY; }
    }
    public enum WaitReason {
        STOCK_RESPONSE, AUTHORITY, CUSTODY_RELEASE, CARGO_RECONCILIATION, STOCK_ACCESS,
        MOVEMENT, PHYSICAL_ACTUATION, SOURCE_PREPARATION, EQUIPMENT_PUBLICATION,
        RECEIVING_APPROACH, RECEIVING_CONTACT_ADOPTION, RECEIVING_SOURCE_PUBLICATION, RECEIVING_CAPACITY, EQUIPMENT_RECEIVER
    }
    public sealed interface Dependency {
        WaitReason reason();
        record Operation(OwnerOperationDependency operation) implements Dependency {
            public Operation { Objects.requireNonNull(operation); }
            @Override public WaitReason reason() { return WaitReason.STOCK_RESPONSE; }
        }
        record Publication(OwnerPublicationDependency publications, WaitReason reason) implements Dependency {
            public Publication { Objects.requireNonNull(publications); Objects.requireNonNull(reason); }
            public Publication(CanonicalOwnerId producer, WaitReason reason) { this(new OwnerPublicationDependency(producer), reason); }
        }
        record Preparation(WaitReason reason) implements Dependency {
            public Preparation { Objects.requireNonNull(reason); }
        }
    }
    private static <C> OwnerReviewOutcome<C, Dependency> awaiting(CanonicalOwnerId producer, WaitReason reason) {
        return OwnerReviewOutcome.awaiting(new Dependency.Publication(producer, reason));
    }
    private static <C> OwnerReviewOutcome<C, Dependency> receiving(LogisticsJob job, Input input) {
        var reason = switch (input.receiving()) {
            case APPROACH -> WaitReason.RECEIVING_APPROACH;
            case CONTACT_ADOPTION -> WaitReason.RECEIVING_CONTACT_ADOPTION;
            case SOURCE_PUBLICATION -> WaitReason.RECEIVING_SOURCE_PUBLICATION;
            case CAPACITY -> WaitReason.RECEIVING_CAPACITY;
            case EQUIPMENT_RECEIVER -> WaitReason.EQUIPMENT_RECEIVER;
            case READY -> throw new IllegalArgumentException("ready receiver cannot be a dependency");
        };
        if (input.receiving() == Receiving.SOURCE_PUBLICATION) return awaiting(input.resources().owner(), reason);
        if (input.receiving() == Receiving.CAPACITY) {
            var producers = new HashSet<CanonicalOwnerId>(); producers.add(input.resources().owner());
            if (job.cargo() instanceof LogisticsJob.Materials materials
                    && materials.trip().place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation port)
                producers.add(new CanonicalOwnerId(input.resources().owner().world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, port.spec().id()));
            return OwnerReviewOutcome.awaiting(new Dependency.Publication(new OwnerPublicationDependency(producers), reason));
        }
        return OwnerReviewOutcome.awaiting(new Dependency.Preparation(reason));
    }
    public record Clearance(SurfaceAnchor from, SurfaceAnchor previous, SurfaceAnchor destination) { }
    public record Input(ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources, SettlementEconomyState economy,
            Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> coldActor,
            Optional<ResourceStockColdChange.Transfer> coldAction, Optional<ResourceStockSourceTransfer> sourceAction, Optional<ActorItemTransferStep> transfer,
            Optional<ResourceStockChange> rejectedStock, Optional<LogisticsJob> offer, Optional<LogisticsJob.Cargo> rerouting,
            Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected,
            Optional<SurfaceAnchor> publicClearance, boolean unavailable, Optional<CargoDeliveryNeed> materialNeed, long tick, Receiving receiving,
            Optional<Clearance> clearance, boolean nativeBodyAbsent) {
        public Input { Objects.requireNonNull(receiving); }
        public Input(ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources, SettlementEconomyState economy,
                Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> coldActor,
                Optional<ResourceStockColdChange.Transfer> coldAction, Optional<ResourceStockSourceTransfer> sourceAction, Optional<ActorItemTransferStep> transfer,
                Optional<ResourceStockChange> rejectedStock, Optional<LogisticsJob> offer, Optional<LogisticsJob.Cargo> rerouting,
                Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected,
                Optional<SurfaceAnchor> publicClearance, boolean unavailable, Optional<CargoDeliveryNeed> materialNeed, long tick, Receiving receiving) {
            this(authority, body, resources, economy, actuation, arrival, coldActor, coldAction, sourceAction, transfer, rejectedStock, offer, rerouting,
                    equipment, equipmentAction, equipmentRejected, publicClearance, unavailable, materialNeed, tick, receiving,
                    Optional.empty(), false);
        }
        public Input(ResidentAuthorityState authority, ActorBodyOwnerState body, ResourceStockState resources, SettlementEconomyState economy,
                Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> coldActor,
                Optional<ResourceStockColdChange.Transfer> coldAction, Optional<ResourceStockSourceTransfer> sourceAction, Optional<ActorItemTransferStep> transfer,
                Optional<ResourceStockChange> rejectedStock, Optional<LogisticsJob> offer, Optional<LogisticsJob.Cargo> rerouting,
                Optional<ExactEquipmentState> equipment, Optional<ExactEquipmentChange> equipmentAction, Optional<ExactEquipmentChange> equipmentRejected,
                Optional<SurfaceAnchor> publicClearance, boolean unavailable, Optional<CargoDeliveryNeed> materialNeed, long tick, Receiving receiving,
                Optional<Clearance> clearance) {
            this(authority, body, resources, economy, actuation, arrival, coldActor, coldAction, sourceAction, transfer, rejectedStock, offer, rerouting,
                    equipment, equipmentAction, equipmentRejected, publicClearance, unavailable, materialNeed, tick, receiving, clearance, false);
        }
    }
    /** Persist the exact new reference before acknowledging RESUMING_ACTIVITY. */
    public static Optional<LogisticsOwnerState.Changed> adoptResumption(LogisticsOwnerState state, ResidentAuthorityState authority) {
        if (!state.owner().world().equals(authority.owner().world())) return Optional.empty();
        var actor = authority.owner().subject(); var job = state.jobs().get(actor);
        if (job == null || state.stock().filter(use -> LogisticsOwnerState.access(use).activity().execution().actorId().equals(actor)).isPresent()
                || job.cargo() instanceof LogisticsJob.Equipment item && item.pending().isPresent()) return Optional.empty();
        return authority.resumptionSuccessor(state.owner(), job.admission().successor())
                .flatMap(grant -> change(state, state.changed(job.resumed(grant), state.stock())));
    }
    public static OwnerReviewOutcome<LogisticsOwnerState.Changed, Dependency> review(LogisticsOwnerState state, Input input) {
        var actor = input.authority().owner().subject(); var job = state.jobs().get(actor); var stock = input.resources();
        if (!state.residents().contains(actor) || !state.owner().world().equals(input.authority().owner().world())
                || !stock.owner().subject().equals(state.owner().subject()) || !stock.owner().world().equals(state.owner().world())
                || !input.economy().owner().subject().equals(state.owner().subject()) || !input.economy().owner().world().equals(state.owner().world()) || input.tick() < 0) return OwnerReviewOutcome.superseded("FOREIGN_OR_INVALID_INPUT");
        if (job == null) {
            var offered = input.offer().orElse(null);
            if (offered == null || !input.authority().alive() || input.authority().current().isPresent() || input.authority().pending().isPresent()
                    || !input.authority().continuations().isEmpty() || !input.economy().permissions().permits(ResidentWorkKind.LOGISTICS, actor)
                    || !offered.admission().target().equals(input.authority().owner()) || !offered.admission().operation().producer().equals(state.owner())
                    || offered.admission().expectedGeneration() != input.authority().generation() || offered.phase() != LogisticsJob.Phase.ADMITTING
                    || !offered.returnTo().equals(input.body().body().location().supportingSurface()) || duplicate(state, offered, input.materialNeed(), stock)) return OwnerReviewOutcome.superseded("OFFER_NO_LONGER_ADMISSIBLE");
            var checked = admissible(offered, input);
            if (checked.refusal() != null) return OwnerReviewOutcome.superseded(checked.refusal());
            return changed(state, state.changed(checked.job(), state.stock()));
        }
        var adopting = adoptResumption(state, input.authority()); if (adopting.isPresent()) return OwnerReviewOutcome.changed(adopting.orElseThrow());
        var use = state.stock().filter(value -> LogisticsOwnerState.access(value).activity().execution().actorId().equals(actor)).orElse(null);
        if (use != null) {
            if (!ResourceStockResponses.ready(stock, use, input.rejectedStock())) return OwnerReviewOutcome.awaiting(new Dependency.Operation(new OwnerOperationDependency(stock.owner(), use.operation())));
            if (use instanceof ResourceStockChange.Release release && stock.accepted(release)) return changed(state, state.changed(job, Optional.empty()));
            if (use instanceof ResourceStockColdChange.Transfer cold && stock.accepted(cold)) return changed(state, state.changed(transferred(job, true), release(state, stock, use)));
            if (input.rejectedStock().equals(Optional.of(use))) {
                if (use instanceof ResourceStockChange.Borrow && !stock.access().containsKey(state.owner()))
                    return changed(state, state.changed(job.advance(job.pendingPickup() ? LogisticsJob.Phase.TO_SOURCE : LogisticsJob.Phase.TO_DESTINATION), Optional.empty()));
                return changed(state, state.changed(job.advance(job.pendingPickup() ? LogisticsJob.Phase.TO_SOURCE : LogisticsJob.Phase.TO_DESTINATION), release(state, stock, use)));
            }
            if (use instanceof ResourceStockChange.Prepared prepared) {
                var closed = Optional.ofNullable(stock.closed().get(state.owner())).filter(value -> value.observed().request().equals(prepared)).orElse(null);
                var unused = Optional.ofNullable(stock.unattempted().get(state.owner())).filter(value -> value.request().equals(prepared)).orElse(null);
                if (closed != null || unused != null) return changed(state, state.changed(transferred(job, closed != null && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED), release(state, stock, use)));
                return OwnerReviewOutcome.awaiting(new Dependency.Operation(new OwnerOperationDependency(stock.owner(), use.operation())));
            }
            if (use instanceof ResourceStockChange.Borrow access && stock.accepted(access)) {
                if (!input.authority().permitsActuation(access.activity().execution()) || !arrived(input, job.target())) return changed(state, state.changed(job, release(state, stock, use)));
                if (job.phase() == LogisticsJob.Phase.PLACE && job.cargo() instanceof LogisticsJob.Materials material
                        && !carriedMatches(stock, material.trip().place()))
                    return changed(state, state.changed(job.advance(LogisticsJob.Phase.TO_DESTINATION), release(state, stock, use)));
                if (input.unavailable()) {
                    var next = job.phase() == LogisticsJob.Phase.TAKE
                            ? abandonPickup(job, stock, input.body().body().location().supportingSurface()) : job.advance(LogisticsJob.Phase.TO_DESTINATION);
                    return changed(state, state.changed(next, release(state, stock, use)));
                }
                if (job.phase() == LogisticsJob.Phase.TAKE && input.receiving().pending())
                    return changed(state, state.changed(job, release(state, stock, use)));
                var order = job.interaction();
                if (input.actuation().isEmpty()) {
                    var nativeSource=input.sourceAction().filter(value -> value.access().equals(access) && value.order().equals(order)
                            && input.coldActor().equals(Optional.of(value.actor()))).orElse(null);
                    if(nativeSource!=null)return changed(state,state.changed(job,Optional.of(nativeSource)));
                    var cold = input.coldAction().filter(value -> value.access().equals(access) && value.order().equals(order)
                            && input.coldActor().equals(Optional.of(value.actor()))).orElse(null);
                    if (cold != null) return changed(state, state.changed(job, Optional.of(cold)));
                } else if (input.transfer().filter(value -> value.observation().actuation().equals(input.actuation().orElseThrow())).isPresent()) {
                    var prepared = new ResourceStockChange.Transfer(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER,
                            stock.operationSequences().getOrDefault(new ResourceStockState.Requester(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                            access, input.actuation().orElseThrow(), order, input.transfer().orElseThrow());
                    return changed(state, state.changed(job, Optional.of(prepared)));
                }
            }
            if (use instanceof ResourceStockChange.Borrow) return OwnerReviewOutcome.awaiting(new Dependency.Preparation(
                    input.actuation().isPresent() ? WaitReason.PHYSICAL_ACTUATION : WaitReason.SOURCE_PREPARATION));
            return OwnerReviewOutcome.awaiting(new Dependency.Operation(new OwnerOperationDependency(stock.owner(), use.operation())));
        }
        if (job.release().isPresent()) {
            var releasing = job;
            var resumed = input.authority().current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(releasing.id())
                    && !value.execution().equals(releasing.admission().successor())).orElse(null);
            if (resumed != null && input.authority().permitsActuation(resumed.execution())) return changed(state, state.changed(job.resumed(resumed), state.stock()));
            if (job.release().filter(input.authority()::released).isPresent() || !input.authority().alive()) return changed(state, state.removed(actor));
            return awaiting(input.authority().owner(), WaitReason.AUTHORITY);
        }
        var retained = job;
        var grant = input.authority().current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(retained.id())
                && input.authority().permitsActuation(value.execution())).orElse(null);
        // A trip can take one more delivery along between its stops. A refused offer changes nothing.
        var along = input.offer().filter(value -> value.admission().equals(retained.admission()) && value.phase() == LogisticsJob.Phase.TO_SOURCE).orElse(null);
        if (along != null && grant != null && grant.execution().equals(job.admission().successor()) && state.stock().isEmpty()
                && (job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TO_DESTINATION)
                && along.transition() == job.transition() && input.economy().permissions().permits(ResidentWorkKind.LOGISTICS, actor)
                && !duplicate(state, along, input.materialNeed(), stock)) {
            var checked = admissible(along, input);
            if (checked.refusal() == null) return changed(state, state.changed(job.joined(new LogisticsJob.Delivery(checked.job().requester(), checked.job().request(),
                    checked.job().cargo(), false, checked.job().economicUse(), checked.job().obligation()),
                    input.body().body().location().supportingSurface()), state.stock()));
        }
        if (job.pendingPickup() && grant != null && state.stock().isEmpty()
                && !stock.access().containsKey(state.owner()) && !stock.pending().containsKey(state.owner()) && job.cargo() instanceof LogisticsJob.Materials material) {
            if (!permittedPickup(stock, job, material.trip().take()))
                return changed(state, state.changed(abandonPickup(job, stock, input.body().body().location().supportingSurface()), state.stock()));
        }
        // A receiver wait cannot keep an unstarted pickup alive after its
        // selected units disappear. Admitted stock effects were settled above.
        if (job.pendingPickup() && grant != null && job.cargo() instanceof LogisticsJob.Materials material) {
            var portion = (ActorContainerItemOrder.Portion.Fungible) material.trip().take().portion();
            if (input.unavailable() || portion.claimId().isEmpty() && !FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(),
                    new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(), portion.lotQuantities())))
                return changed(state, state.changed(abandonPickup(job, stock, input.body().body().location().supportingSurface()), state.stock()));
        }
        if (grant != null && job.cargo() instanceof LogisticsJob.Materials material
                && (job.phase() == LogisticsJob.Phase.TO_DESTINATION || job.phase() == LogisticsJob.Phase.PLACE)) {
            var portion = (ActorContainerItemOrder.Portion.Fungible) material.trip().place().portion();
            var carried = stock.resources().accounts().get(portion.sourceAccountId());
            if (carried == null || carried.lotQuantities().isEmpty())
                return changed(state, state.changed(job.advance(LogisticsJob.Phase.CLEARING), state.stock()));
            if (job.phase() == LogisticsJob.Phase.PLACE && !carriedMatches(stock, material.trip().place()))
                return changed(state, state.changed(job.advance(LogisticsJob.Phase.TO_DESTINATION), state.stock()));
        }
        // Interruption can move the body away from an inventory contact.
        // Restore the actionable approach before inspecting an optional onward
        // reply: even a rejected reply must not hide this continuation.
        if (grant != null && job.cargo() instanceof LogisticsJob.Materials
                && (job.phase() == LogisticsJob.Phase.TAKE || job.phase() == LogisticsJob.Phase.PLACE)
                && !arrived(input, job.target()))
            return changed(state, state.changed(job.advance(job.phase() == LogisticsJob.Phase.TAKE
                    ? LogisticsJob.Phase.TO_SOURCE : LogisticsJob.Phase.TO_DESTINATION), state.stock()));
        if ((job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TAKE)
                && grant != null && !input.unavailable() && input.rerouting().isPresent()
                && job.cargo() instanceof LogisticsJob.Materials material && input.rerouting().orElseThrow() instanceof LogisticsJob.Materials replacement
                && !material.equals(replacement)) {
            var take = replacement.trip().take();
            if (job.phase() == LogisticsJob.Phase.TAKE && !take.equals(material.trip().take())) return OwnerReviewOutcome.superseded("PICKUP_CONTACT_CHANGED");
            var sameTrip = material.trip().withTake(material.trip().take().withStation(take.station()))
                    .withPlace(material.trip().place().withStation(replacement.trip().place().station()));
            if (!sameTrip.equals(replacement.trip())) return OwnerReviewOutcome.superseded("PICKUP_MANIFEST_CHANGED");
            var portion = (ActorContainerItemOrder.Portion.Fungible) take.portion();
            if (portion.claimId().isEmpty() && !FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(),
                    new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(), portion.lotQuantities()))) return OwnerReviewOutcome.superseded("PICKUP_STOCK_CHANGED");
            try { ResourceStockTransferScope.requireSourcePlanningEvidence(stock, take); } catch (IllegalArgumentException changed) { return OwnerReviewOutcome.superseded("SOURCE_EVIDENCE_CHANGED"); }
            return changed(state, state.changed(job.cargo(replacement, job.phase()), state.stock()));
        }
        if (job.phase() == LogisticsJob.Phase.TO_DESTINATION && grant != null && input.rerouting().isPresent() && !job.cargo().equals(input.rerouting().orElseThrow())) {
            var next = input.rerouting().orElseThrow();
            boolean same = job.cargo() instanceof LogisticsJob.Materials material && next instanceof LogisticsJob.Materials replacement && material.trip().take().equals(replacement.trip().take())
                        && material.trip().gathered().equals(replacement.trip().gathered())
                        && material.trip().following().equals(replacement.trip().following())
                        && (material.trip().place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation
                            ? material.trip().place().containerEndpoint().equals(replacement.trip().place().containerEndpoint())
                                || input.unavailable() && replacement.trip().place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer
                            : replacement.trip().place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer)
                        && carriedMatches(stock, replacement.trip().place())
                    || job.cargo() instanceof LogisticsJob.Equipment exact && next instanceof LogisticsJob.Equipment replacementExact && exact.item().equals(replacementExact.item())
                        && exact.pickup().equals(replacementExact.pickup()) && exact.reservation().equals(replacementExact.reservation()) && exact.pending().equals(replacementExact.pending());
            if (!same) return OwnerReviewOutcome.superseded("DELIVERY_MANIFEST_CHANGED");
            return changed(state, state.changed(job.cargo(next, job.phase()), state.stock()));
        }
        OwnerReviewOutcome<LogisticsJob, Dependency> exactReview = null;
        if (job.cargo() instanceof LogisticsJob.Equipment item) {
            exactReview = exact(job, item, input, grant);
            if (exactReview.change().isPresent()) return changed(state, state.changed(exactReview.change().orElseThrow(), state.stock()));
        }
        if (!input.authority().alive()) {
            boolean hasCargo = stock.resources().accounts().values().stream().anyMatch(value -> value.custody().equals(new ResourceCustody.Actor(actor)) && !value.lotQuantities().isEmpty());
            if (!hasCargo && input.equipment().filter(value -> !value.bodyCustodyReleased(actor)).isEmpty())
                return changed(state, job.others().isEmpty() ? state.removed(actor) : state.changed(job.abandoned(), state.stock()));
            return awaiting(hasCargo ? stock.owner() : input.equipment().orElseThrow().owner(), WaitReason.CUSTODY_RELEASE);
        }
        if (grant == null) return awaiting(input.authority().owner(), WaitReason.AUTHORITY);
        if (job.phase() == LogisticsJob.Phase.ADMITTING) return changed(state, state.changed(job.advance(LogisticsJob.Phase.TO_SOURCE), state.stock()));
        if (!grant.execution().equals(job.admission().successor())) return changed(state, state.changed(job.resumed(grant), state.stock()));
        // A partial legitimate consumption is adopted by rerouting above.
        // Until that happens, the old manifest grants no delivery effect.
        if (job.cargo() instanceof LogisticsJob.Materials material
                && (job.phase() == LogisticsJob.Phase.TO_DESTINATION || job.phase() == LogisticsJob.Phase.PLACE)
                && !carriedMatches(stock, material.trip().place())) return OwnerReviewOutcome.awaiting(new Dependency.Preparation(WaitReason.CARGO_RECONCILIATION));
        if (job.phase() == LogisticsJob.Phase.CLEARING) {
            // A local delivery owns only clearing shared access. A confirmed
            // public exit need not finish the optional journey to its old origin.
            boolean cleared = input.publicClearance().filter(point -> arrived(input, point)).isPresent()
                    || canCloseWithoutPhysicalExit(input, job);
            if (!cleared) {
                var exit = input.clearance().orElse(null);
                if (exit != null && exit.previous().equals(job.returnTo()) && !exit.destination().equals(job.returnTo())
                        && !exit.destination().equals(exit.from()) && input.body().travel().isEmpty()
                        && input.body().body().location().supportingSurface().equals(exit.from()))
                    return changed(state, state.changed(job.clearingAt(exit.destination()), state.stock()));
                if (!arrived(input, job.returnTo())) return awaiting(input.body().body().owner(), WaitReason.MOVEMENT);
            }
            var request = new ResidentAuthorityChange.Release(input.authority().owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                    input.authority().acceptedSequences().getOrDefault(state.owner(), 0L) + 1), grant.execution().generation(), grant.execution());
            return changed(state, state.changed(job.releasing(request), state.stock()));
        }
        if (exactReview != null) return OwnerReviewOutcome.awaiting(exactReview.dependency().orElseThrow());
        // Movement remains owned by the body. A declared capacity wait cannot
        // acquire a stock loan or turn physical arrival into permission to place.
        if (input.receiving().pending() && (job.phase() == LogisticsJob.Phase.TO_DESTINATION || job.phase() == LogisticsJob.Phase.PLACE)) return receiving(job, input);
        if (input.unavailable() && job.phase() == LogisticsJob.Phase.TO_DESTINATION) return OwnerReviewOutcome.awaiting(new Dependency.Preparation(WaitReason.RECEIVING_APPROACH));
        if (input.unavailable() && job.phase() == LogisticsJob.Phase.PLACE)
            return changed(state, state.changed(job.advance(LogisticsJob.Phase.TO_DESTINATION), state.stock()));
        if (job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TO_DESTINATION) {
            if (arrived(input, job.target())) return changed(state, state.changed(job.advance(job.phase() == LogisticsJob.Phase.TO_SOURCE ? LogisticsJob.Phase.TAKE : LogisticsJob.Phase.PLACE), state.stock()));
            return awaiting(input.body().body().owner(), WaitReason.MOVEMENT);
        }
        // The order that caused a trip may close while its courier walks. The accepted plan still
        // keeps that cargo's allotment, and only the allotment, checked above, decides the pickup.
        if (job.pendingPickup() && job.economicUse().isEmpty() && job.obligation().filter(value -> value.role() == DeliveryObligation.Role.INPUT || value.role() == DeliveryObligation.Role.FUEL)
                .flatMap(value -> stock.allocations().currentIntent(value.consumer())).filter(currentIntent -> !currentIntent).isPresent())
            return changed(state, state.changed(abandonPickup(job, stock, input.body().body().location().supportingSurface()), state.stock()));
        if (job.phase() == LogisticsJob.Phase.TAKE || job.phase() == LogisticsJob.Phase.PLACE) {
            if (job.phase() == LogisticsJob.Phase.TAKE && input.unavailable())
                return changed(state, state.changed(abandonPickup(job, stock, input.body().body().location().supportingSurface()), state.stock()));
            if (job.phase() == LogisticsJob.Phase.TAKE && input.receiving().pending()) return receiving(job, input);
            if (!arrived(input, job.target())) return changed(state, state.changed(job.advance(job.phase() == LogisticsJob.Phase.TAKE ? LogisticsJob.Phase.TO_SOURCE : LogisticsJob.Phase.TO_DESTINATION), state.stock()));
            if (state.stock().isPresent()) return awaiting(state.owner(), WaitReason.STOCK_ACCESS);
            if (stock.access().containsKey(state.owner()) || stock.pending().containsKey(state.owner())) return awaiting(stock.owner(), WaitReason.STOCK_ACCESS);
            if (input.actuation().isEmpty() && input.coldActor().isEmpty()) return awaiting(input.body().body().owner(), WaitReason.PHYSICAL_ACTUATION);
            var access = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_BORROW,
                    stock.accessSequences().getOrDefault(state.owner(), 0L) + 1), state.owner(), grant, job.economicUse()).forObligation(job.obligation());
            return changed(state, state.changed(job, Optional.of(access)));
        }
        return OwnerReviewOutcome.superseded("UNSUPPORTED_PHASE");
    }
    private record Admission(LogisticsJob job, String refusal) {
        static Admission refused(String reason) { return new Admission(null, reason); }
    }
    /** The same current-state checks for the first delivery of a trip and for one taken along. */
    private static Admission admissible(LogisticsJob offered, Input input) {
        var stock = input.resources();
        if (offered.cargo() instanceof LogisticsJob.Materials material) {
            if (input.materialNeed().isPresent() && !input.materialNeed().orElseThrow().sameObligation(offered))
                return Admission.refused("CONSUMING_INTENT_CHANGED");
            if (offered.obligation().filter(value -> value.role() == DeliveryObligation.Role.INPUT || value.role() == DeliveryObligation.Role.FUEL)
                    .flatMap(value -> stock.allocations().currentIntent(value.consumer())).filter(currentIntent -> !currentIntent).isPresent())
                return Admission.refused("CONSUMING_INTENT_REPLACED");
            try {
                for (var pickup : material.trip().pendingStops()) ResourceStockTransferScope.requireSourcePlanningEvidence(stock, pickup);
            } catch (IllegalArgumentException changed) { return Admission.refused("SOURCE_EVIDENCE_CHANGED"); }
            var receiving = (ActorContainerItemOrder.Portion.Fungible) material.trip().place().portion();
            if (stock.allocations().plan().isPresent() && receiving.destinationCustody() instanceof ResourceCustody.Container container
                    && !container.section().equals(ContainerSectionId.STOCK)) {
                var purpose = stock.allocations().purpose(offered.requester(), container, receiving.itemKind());
                long quantity = receiving.lotQuantities().values().stream().mapToLong(Integer::longValue).sum();
                if (purpose.isEmpty() || stock.allocations().available(receiving.itemKind(), purpose) < quantity) return Admission.refused("ALLOCATION_CHANGED");
                offered = offered.allocated(purpose.orElseThrow());
            }
            if (!permittedPickup(stock, offered, material.trip().take())) return Admission.refused("PICKUP_PERMISSION_CHANGED");
        }
        return new Admission(offered, null);
    }
    private static boolean permittedPickup(ResourceStockState stock, LogisticsJob job, ActorContainerItemOrder take) {
        var allocations = stock.allocations();
        var purpose = job.economicUse();
        if (purpose.isPresent() && allocations.plan().isEmpty()
                || purpose.filter(use -> !allocations.retainsDelivery(use)).isPresent()
                || !allocations.permitsStationPickup(stock, take)) return false;
        var portion = CargoTrip.material(take);
        return portion.claimId().isPresent()
                || portion.quantity() <= allocations.pickupLimit(portion.sourceCustody(), portion.itemKind(), purpose);
    }

    private static boolean canCloseWithoutPhysicalExit(Input input, LogisticsJob job) {
        var body = input.body();
        if (!input.nativeBodyAbsent() || input.actuation().isPresent() || body.travel().isPresent()
                || !body.body().recovery().current().isEmpty()) return false;
        return switch (job.cargo()) {
            case LogisticsJob.Materials materials -> {
                var cargo = input.resources().resources().accounts().get(CargoTrip.material(materials.trip().place()).sourceAccountId());
                yield cargo == null || cargo.lotQuantities().isEmpty();
            }
            case LogisticsJob.Equipment equipment -> equipment.pending().isEmpty()
                    && input.equipment().filter(item -> item.owner().equals(equipment.item()) && !item.nativePending() && item.bodyCustodyReleased(job.actor())).isPresent();
        };
    }
    private static boolean carriedMatches(ResourceStockState stock, ActorContainerItemOrder place) {
        var portion = (ActorContainerItemOrder.Portion.Fungible) place.portion();
        var account = stock.resources().accounts().get(portion.sourceAccountId());
        return account != null && account.custody().equals(portion.sourceCustody())
                && account.lotQuantities().equals(portion.lotQuantities())
                && account.actorPresentation().equals(Optional.of(place.actorSlot()));
    }
    private static boolean duplicate(LogisticsOwnerState state, LogisticsJob offered, Optional<CargoDeliveryNeed> materialNeed, ResourceStockState stock) {
        boolean partitioned = false;
        if (offered.cargo() instanceof LogisticsJob.Materials cargo) {
            for (var stop : cargo.trip().pendingStops()) {
                var take = CargoTrip.material(stop);
                var source = stock.resources().accounts().get(take.sourceAccountId());
                if (source == null || !FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(),
                        new FungibleResourceCustodySupport.LotSelection(source.id(), take.lotQuantities()), state.unavailablePickupLots(source))) return true;
            }
            var portion = (ActorContainerItemOrder.Portion.Fungible) cargo.trip().place().portion();
            boolean warehouse = portion.destinationCustody() instanceof ResourceCustody.Container container
                    && container.section().equals(ContainerSectionId.STOCK);
            // A warehouse has a shared quantity limit only when its requester
            // actually declares one; ordinary collections keep their own IDs.
            partitioned = (!warehouse || materialNeed.flatMap(CargoDeliveryNeed::materialDestination).isPresent())
                    && offered.pendingDestination(offered.requester(), portion.destinationCustody(), portion.itemKind());
        }
        if (partitioned && materialNeed.flatMap(need -> need.remainingAfter(state.deliveries(), stock.allocations())).filter(need -> need.acceptsPart(offered)).isEmpty()) return true;
        boolean collection = materialNeed.filter(CargoDeliveryNeed::fungibleCollection).isPresent();
        if (collection && materialNeed.flatMap(need -> need.remainingAfter(state.deliveries(), stock.allocations()))
                .filter(need -> need.acceptsCollection(offered)).isEmpty()) return true;
        boolean quantityChecked = partitioned || collection;
        return state.deliveries().stream().anyMatch(job -> {
            if (!quantityChecked && job.requester().equals(offered.requester()) && job.request().equals(offered.request())) return true;
            if (job.cargo() instanceof LogisticsJob.Equipment current && offered.cargo() instanceof LogisticsJob.Equipment next) return current.item().equals(next.item());
            if (job.cargo() instanceof LogisticsJob.Materials current && offered.cargo() instanceof LogisticsJob.Materials next) {
                var destination = (ActorContainerItemOrder.Portion.Fungible) next.trip().place().portion();
                if (!quantityChecked && destination.destinationCustody() instanceof ResourceCustody.Container container
                        && !container.section().equals(ContainerSectionId.STOCK)
                        && job.pendingDestination(offered.requester(), destination.destinationCustody(), destination.itemKind())) return true;
            }
            return false;
        });
    }
    private static LogisticsJob abandonPickup(LogisticsJob job, ResourceStockState stock, SurfaceAnchor at) {
        if (job.cargo() instanceof LogisticsJob.Materials material && !material.trip().gathered().isEmpty()) {
            var manifest = CargoManifestRefresh.read(stock, material.trip().place());
            if (manifest.refreshable())
                return job.cargo(new LogisticsJob.Materials(material.trip().withPlace(manifest.apply(material.trip().place()))), LogisticsJob.Phase.TO_DESTINATION);
            // A suspended resident may have consumed the entire first pickup.
            if (!manifest.remaining().isEmpty()) return job;
        }
        return job.abandonedAt(at);
    }
    private static LogisticsJob transferred(LogisticsJob job, boolean applied) {
        if (applied && job.phase() == LogisticsJob.Phase.TAKE && job.cargo() instanceof LogisticsJob.Materials material
                && material.trip().following().isPresent())
            return job.cargo(new LogisticsJob.Materials(material.trip().advancePickup()), LogisticsJob.Phase.TO_SOURCE);
        return job.advance(applied ? job.phase() == LogisticsJob.Phase.TAKE ? LogisticsJob.Phase.TO_DESTINATION : LogisticsJob.Phase.CLEARING
                : job.phase() == LogisticsJob.Phase.TAKE ? LogisticsJob.Phase.TO_SOURCE : LogisticsJob.Phase.TO_DESTINATION);
    }
    private static Optional<ResourceStockChange> release(LogisticsOwnerState state, ResourceStockState stock, ResourceStockChange use) {
        var access = LogisticsOwnerState.access(use);
        return Optional.of(new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE,
                access.operation().sequence() + 1), access));
    }
    private static OwnerReviewOutcome<LogisticsOwnerState.Changed, Dependency> changed(LogisticsOwnerState state, LogisticsOwnerState next) {
        return OwnerReviewOutcome.changed(new LogisticsOwnerState.Changed(state.revision(), next));
    }
    private static Optional<LogisticsOwnerState.Changed> change(LogisticsOwnerState state, LogisticsOwnerState next) { return Optional.of(new LogisticsOwnerState.Changed(state.revision(), next)); }
    private static boolean arrived(Input input, SurfaceAnchor target) {
        if (!input.body().body().owner().equals(new CanonicalOwnerId(input.authority().owner().world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, input.authority().owner().subject()))
                || input.body().travel().isPresent() || !input.body().body().location().supportingSurface().equals(target)) return false;
        return input.body().body().recovery().current().containsKey(ActorBodyId.recoveryBindingId(input.authority().owner().subject()))
                ? input.arrival().filter(value -> value.matches(input.body(), input.authority(), target)).isPresent()
                : input.coldActor().filter(value -> value.state().equals(input.body())).isPresent();
    }
    private static OwnerReviewOutcome<LogisticsJob, Dependency> exact(LogisticsJob job, LogisticsJob.Equipment cargo, Input input, ResidentAuthorityState.Grant grant) {
        var item = input.equipment().filter(value -> value.owner().equals(cargo.item())).orElse(null); if (item == null) return awaiting(cargo.item(), WaitReason.EQUIPMENT_PUBLICATION);
        var claim = cargo.reservation().orElse(null); var request = cargo.pending().orElse(null);
        if (request instanceof ExactEquipmentChange.Release && item.reservation().filter(value -> value.operation().equals(claim.operation())).isEmpty())
            return OwnerReviewOutcome.changed(job.cargo(cargo.progress(Optional.empty(), Optional.empty()), LogisticsJob.Phase.CLEARING));
        if (request instanceof ExactEquipmentChange.Reserve && item.reservation().equals(Optional.of(claim)))
            return OwnerReviewOutcome.changed(job.cargo(cargo.progress(Optional.of(claim), Optional.empty()), job.phase()));
        if (request instanceof ExactEquipmentChange.Transfer transfer && !item.nativePending()) {
            var closed = item.lastClosedTransfer().filter(value -> value.observed().transfer().equals(transfer)).orElse(null);
            if (closed != null) return OwnerReviewOutcome.changed(exactTransferred(job, cargo, item, transfer.visit().direction(), closed.observed().outcome() == ExactEquipmentChange.Outcome.APPLIED));
        }
        if (request instanceof ColdEquipmentUse.Prepared transfer && !item.nativePending()) {
            var closed = item.coldUse().last().filter(value -> value.request().equals(transfer)).orElse(null);
            if (closed != null) return OwnerReviewOutcome.changed(exactTransferred(job, cargo, item, transfer.source().direction(), closed.applied()));
        }
        if (request != null && (input.equipmentRejected().equals(Optional.of(request)) || item.claimLost(request)) && !item.nativePending())
            return OwnerReviewOutcome.changed(job.cargo(cargo.progress(request instanceof ExactEquipmentChange.Reserve ? Optional.empty() : cargo.reservation(), Optional.empty()),
                    request instanceof ExactEquipmentChange.Reserve ? LogisticsJob.Phase.CLEARING : job.phase() == LogisticsJob.Phase.TAKE ? LogisticsJob.Phase.TO_SOURCE : LogisticsJob.Phase.TO_DESTINATION));
        if (request != null) return awaiting(item.owner(), WaitReason.EQUIPMENT_PUBLICATION);
        if (input.unavailable() && job.phase() == LogisticsJob.Phase.PLACE) return OwnerReviewOutcome.changed(job.advance(LogisticsJob.Phase.TO_DESTINATION));
        if (claim != null && !item.nativePending() && (!input.authority().alive() && item.bodyCustodyReleased(job.actor())
                || input.unavailable() && job.phase() == LogisticsJob.Phase.TAKE)) {
            var release = new ExactEquipmentChange.Release(item.owner(), exactOperation(item, job.admission().operation().producer(), OwnerOperationId.Kind.EQUIPMENT_RELEASE), claim.operation());
            return OwnerReviewOutcome.changed(job.cargo(cargo.progress(cargo.reservation(), Optional.of(release)), job.phase()));
        }
        if (grant == null) return awaiting(input.authority().owner(), WaitReason.AUTHORITY);
        if (claim == null) {
            if (job.phase() == LogisticsJob.Phase.CLEARING || job.phase() == LogisticsJob.Phase.RELEASING || job.phase() == LogisticsJob.Phase.ADMITTING || item.nativePending()) return awaiting(item.owner(), WaitReason.EQUIPMENT_PUBLICATION);
            if (item.reservation().isPresent() || !(item.item().custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(cargo.pickup().containerId()))
                return OwnerReviewOutcome.changed(job.advance(LogisticsJob.Phase.CLEARING));
            var reserve = new ExactEquipmentChange.Reserve(item.owner(), exactOperation(item, grant.controller(), OwnerOperationId.Kind.EQUIPMENT_RESERVE), item.revision(), item.item(), job.admission(), cargo.pickup());
            return OwnerReviewOutcome.changed(job.cargo(cargo.progress(Optional.of(reserve), Optional.of(reserve)), job.phase()));
        }
        if (!item.reservation().equals(Optional.of(claim)) || item.nativePending() || !grant.execution().equals(job.admission().successor())) return awaiting(item.owner(), WaitReason.EQUIPMENT_PUBLICATION);
        if (job.phase() == LogisticsJob.Phase.PLACE && !arrived(input, job.target()))
            return OwnerReviewOutcome.changed(job.advance(LogisticsJob.Phase.TO_DESTINATION));
        // Settled receipts above must still close. An unresolved receiving
        // choice cannot authorize a fresh approach completion or placement.
        if (input.receiving().pending() && (job.phase() == LogisticsJob.Phase.TO_DESTINATION || job.phase() == LogisticsJob.Phase.PLACE)) return receiving(job, input);
        if (job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TO_DESTINATION) {
            if (arrived(input, job.target())) return OwnerReviewOutcome.changed(job.advance(job.phase() == LogisticsJob.Phase.TO_SOURCE ? LogisticsJob.Phase.TAKE : LogisticsJob.Phase.PLACE));
        } else if (job.phase() == LogisticsJob.Phase.TAKE || job.phase() == LogisticsJob.Phase.PLACE) {
            boolean taking = job.phase() == LogisticsJob.Phase.TAKE;
            if (!arrived(input, job.target())) return OwnerReviewOutcome.changed(job.advance(taking ? LogisticsJob.Phase.TO_SOURCE : LogisticsJob.Phase.TO_DESTINATION));
            var endpoint = taking ? cargo.pickup() : cargo.receiving(); var action = input.equipmentAction().orElse(null);
            boolean matches = action instanceof ExactEquipmentChange.Transfer transfer && transfer.reservation().equals(claim.operation()) && transfer.expectedRevision() == item.revision()
                    && transfer.expectedItem().equals(item.item()) && transfer.endpoint().equals(endpoint) && transfer.visit().direction() == (taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE)
                    && input.actuation().equals(Optional.of(transfer.actuation())) && transfer.actuation().execution().equals(grant.execution())
                    || action instanceof ColdEquipmentUse.Prepared cold && cold.reservation().equals(claim.operation()) && cold.activity().equals(grant) && cold.expectedRevision() == item.revision()
                        && cold.source().item().equals(item.item()) && cold.source().endpoint().equals(endpoint) && cold.source().direction() == (taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE)
                        && input.coldActor().filter(value -> value.state().equals(cold.actor()) && value.vacancy().equals(cold.vacancy())).isPresent();
            if (matches) return OwnerReviewOutcome.changed(job.cargo(cargo.progress(cargo.reservation(), Optional.of(action)), job.phase()));
        }
        if (job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TO_DESTINATION)
            return awaiting(input.body().body().owner(), WaitReason.MOVEMENT);
        return OwnerReviewOutcome.awaiting(new Dependency.Preparation(WaitReason.PHYSICAL_ACTUATION));
    }
    private static LogisticsJob exactTransferred(LogisticsJob job, LogisticsJob.Equipment cargo, ExactEquipmentState item, ActorContainerItemOrder.Direction direction, boolean applied) {
        if (direction == ActorContainerItemOrder.Direction.PLACE && applied) {
            var release = new ExactEquipmentChange.Release(item.owner(), exactOperation(item, job.admission().operation().producer(), OwnerOperationId.Kind.EQUIPMENT_RELEASE), cargo.reservation().orElseThrow().operation());
            return job.cargo(cargo.progress(cargo.reservation(), Optional.of(release)), job.phase());
        }
        return job.cargo(cargo.progress(cargo.reservation(), Optional.empty()), applied || direction == ActorContainerItemOrder.Direction.PLACE ? LogisticsJob.Phase.TO_DESTINATION : LogisticsJob.Phase.TO_SOURCE);
    }
    private static OwnerOperationId exactOperation(ExactEquipmentState state, CanonicalOwnerId producer, OwnerOperationId.Kind kind) { return new OwnerOperationId(producer, kind, state.acceptedSequences().getOrDefault(producer, 0L) + 1); }
}
