package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import java.util.*;

/** Mission decisions over addressed owner publications. Physical arrival and
 * inventory effects come from the shared body/stock boundaries, never a timer. */
public final class TransportReview {
    private TransportReview() { }
    public record Member(ResidentAuthorityState authority, ActorBodyOwnerState body, Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> cold) {
        public Member {
            Objects.requireNonNull(authority); Objects.requireNonNull(body); Objects.requireNonNull(arrival); Objects.requireNonNull(cold);
            if (!authority.owner().world().equals(body.body().owner().world()) || !authority.owner().subject().equals(body.body().owner().subject())
                    || cold.filter(value -> !value.state().equals(body)).isPresent()) throw new IllegalArgumentException("transport observation changed its exact member");
        }
        public boolean arrived(SurfaceAnchor target) {
            if (body.travel().isPresent() || !body.body().location().supportingSurface().equals(target)) return false;
            return body.body().recovery().current().containsKey(ActorBodyId.recoveryBindingId(authority.owner().subject()))
                    ? arrival.filter(value -> value.matches(body, authority, target)).isPresent() : cold.isPresent();
        }
    }
    /** A prepared inventory continuation still names its exact retained Borrow;
     * only stock publication can turn it into a completed loading/unloading. */
    public record Inventory(Optional<ActorActuationId> actuation, Optional<ActorItemTransferStep> transfer, Optional<? extends ResourceStockColdChange> cold, boolean unavailable, Optional<ResourceStockMobileAccess> mobile) {
        public Inventory(Optional<ActorActuationId> actuation, Optional<ActorItemTransferStep> transfer, Optional<? extends ResourceStockColdChange> cold, boolean unavailable) {
            this(actuation, transfer, cold, unavailable, Optional.empty());
        }
        public Inventory { Objects.requireNonNull(actuation); Objects.requireNonNull(transfer); Objects.requireNonNull(cold); Objects.requireNonNull(mobile); }
        public static Inventory waiting() { return new Inventory(Optional.empty(), Optional.empty(), Optional.empty(), false); }
    }
    /** Current nutritional requirement for the retained journey, independently
     * of how many portions were already handed to its participants. */
    public record Departure(SubjectId mission, Map<SubjectId, Integer> required) {
        public Departure { Objects.requireNonNull(mission); required = Map.copyOf(required); if (required.size() > 32 || required.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("invalid departure food facts"); }
    }
    public record Input(Map<SubjectId, Member> members, Map<CanonicalOwnerId, ResourceStockState> stocks, Optional<UnitGroup.Journey> journey,
            Inventory inventory, Optional<ResourceStockChange> refused, long tick, Optional<ActorContainerItemOrder> provision, Optional<ShipmentEndpoint> receiving,
            Optional<TransportRest> replenishment, boolean noContact, boolean mobileReady, Optional<TransportPurchaseReview.Input> procurement,
            boolean journeyUnavailable, Optional<Departure> departure) {
        public Input(Map<SubjectId, Member> members, Map<CanonicalOwnerId, ResourceStockState> stocks, Optional<UnitGroup.Journey> journey,
                Inventory inventory, Optional<ResourceStockChange> refused, long tick, Optional<ActorContainerItemOrder> provision, Optional<ShipmentEndpoint> receiving,
                Optional<TransportRest> replenishment, boolean noContact, boolean mobileReady, Optional<TransportPurchaseReview.Input> procurement, boolean journeyUnavailable) {
            this(members, stocks, journey, inventory, refused, tick, provision, receiving, replenishment, noContact, mobileReady, procurement, journeyUnavailable, Optional.empty());
        }
        public Input withDeparture(Departure value) {
            return new Input(members, stocks, journey, inventory, refused, tick, provision, receiving, replenishment, noContact, mobileReady, procurement, journeyUnavailable, Optional.of(value));
        }
        public Input(Map<SubjectId, Member> members, Map<CanonicalOwnerId, ResourceStockState> stocks, Optional<UnitGroup.Journey> journey,
                Inventory inventory, Optional<ResourceStockChange> refused, long tick, Optional<ActorContainerItemOrder> provision, Optional<ShipmentEndpoint> receiving,
                Optional<TransportRest> replenishment, boolean noContact, boolean mobileReady, Optional<TransportPurchaseReview.Input> procurement) {
            this(members, stocks, journey, inventory, refused, tick, provision, receiving, replenishment, noContact, mobileReady, procurement, false);
        }
        public Input withUnavailableJourney() {
            return new Input(members, stocks, journey, inventory, refused, tick, provision, receiving, replenishment, noContact, mobileReady, procurement, true, departure);
        }
        public Input(Map<SubjectId, Member> members, Map<CanonicalOwnerId, ResourceStockState> stocks, Optional<UnitGroup.Journey> journey,
                Inventory inventory, Optional<ResourceStockChange> refused, long tick, Optional<ActorContainerItemOrder> provision, Optional<ShipmentEndpoint> receiving,
                Optional<TransportRest> replenishment, boolean noContact, boolean mobileReady) {
            this(members, stocks, journey, inventory, refused, tick, provision, receiving, replenishment, noContact, mobileReady, Optional.empty());
        }
        public Input(Map<SubjectId, Member> members, Map<CanonicalOwnerId, ResourceStockState> stocks, Optional<UnitGroup.Journey> journey,
                Inventory inventory, Optional<ResourceStockChange> refused, long tick) {
            this(members, stocks, journey, inventory, refused, tick, Optional.empty(), Optional.empty(), Optional.empty(), false, true);
        }
        public Input(Map<SubjectId, Member> members, Map<CanonicalOwnerId, ResourceStockState> stocks, Optional<UnitGroup.Journey> journey,
                Inventory inventory, Optional<ResourceStockChange> refused, long tick, Optional<ActorContainerItemOrder> provision, Optional<ShipmentEndpoint> receiving) {
            this(members, stocks, journey, inventory, refused, tick, provision, receiving, Optional.empty(), false);
        }
        public Input(Map<SubjectId, Member> members, Map<CanonicalOwnerId, ResourceStockState> stocks, Optional<UnitGroup.Journey> journey,
                Inventory inventory, Optional<ResourceStockChange> refused, long tick, Optional<ActorContainerItemOrder> provision, Optional<ShipmentEndpoint> receiving,
                Optional<TransportRest> replenishment, boolean noContact) {
            this(members, stocks, journey, inventory, refused, tick, provision, receiving, replenishment, noContact, true);
        }
        public Input {
            members = Map.copyOf(members); stocks = Map.copyOf(stocks); Objects.requireNonNull(journey); Objects.requireNonNull(inventory); Objects.requireNonNull(refused);
            Objects.requireNonNull(provision); Objects.requireNonNull(receiving); Objects.requireNonNull(replenishment); Objects.requireNonNull(procurement); Objects.requireNonNull(departure);
            if (tick < 0 || members.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().authority().owner().subject()))
                    || stocks.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().owner()))) throw new IllegalArgumentException("transport input lost its addressed participants");
        }
        public ResourceStockState stock(CanonicalOwnerId owner) {
            var value = stocks.get(owner); if (value == null) throw new IllegalArgumentException("transport stock publication is missing"); return value;
        }
    }
    public static Optional<TransportOwnerState.Changed> review(TransportOwnerState state, Input in) {
        var job = state.job().orElse(null); if (job == null || job.phase() == TransportJob.Phase.COMPLETE || job.phase() == TransportJob.Phase.LOST) return Optional.empty();
        if (!in.members().keySet().containsAll(job.admissions().keySet())) return Optional.empty();
        // Finish a started custody handoff before yielding or considering a new
        // participant generation. That exact continuation owns these goods.
        if (state.resource().isPresent()) return resource(state, job, in);
        for (var actor : job.admissions().keySet().stream().sorted().toList()) {
            var authority = in.members().get(actor).authority();
            var successor = authority.resumptionSuccessor(state.owner(), job.grant(actor).execution());
            if (successor.isPresent() && !job.handingOff()) return changed(state, job.resumed(successor.orElseThrow()), Optional.empty());
            var grant = authority.current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(job.id())
                    && authority.permitsActuation(value.execution())).orElse(null);
            if (grant != null && !grant.equals(job.grant(actor))) return changed(state, job.resumed(grant), Optional.empty());
        }
        var cleanup = losses(state, job, in); if (cleanup.isPresent()) return cleanup;
        if (!job.handingOff() && job.phase() != TransportJob.Phase.RELEASING && job.phase() != TransportJob.Phase.CANCELLING) {
            // Temporary suspension pauses the same group. No stand-in, synthetic
            // arrival or restart of the manifest is permitted.
            if (job.admissions().keySet().stream().anyMatch(actor -> in.members().get(actor).authority().alive()
                    && !in.members().get(actor).authority().permitsActuation(job.grant(actor).execution()))) return Optional.empty();
        }
        for (var permit : job.allCargo()) for (var stock : List.of(in.stock(permit.source()), in.stock(permit.destination()))) {
            var entry = stock.cargo().entry(state.owner(), permit.delivery());
            if (entry != null && !entry.terminal() && !entry.permit().carrier().equals(permit.carrier()))
                return request(state, job, new ResourceCargoChange.Rebind(stock.owner(), operation(state, job, OwnerOperationId.Kind.CARGO_REBIND),
                        permit, entry.admission().role(), entry.permit().carrier().execution().generation()));
        }
        if (job.purchasing() || job.phase() == TransportJob.Phase.REPLENISHING) {
            if (in.procurement().isPresent()) return TransportPurchaseReview.review(state, in, in.procurement().orElseThrow());
            return job.purchasing() ? Optional.empty() : TransportPurchaseReview.resume(state, job);
        }
        if (job.rest().isPresent()) {
            var rest = job.rest().orElseThrow(); var stock = in.stock(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, state.owner().subject()));
            if (!rest.current(stock, job) || !in.members().get(rest.donor()).authority().alive() || !in.members().get(rest.recipient()).authority().alive() || in.noContact())
                return changed(state, job.rest(Optional.empty()), Optional.empty());
            if (rest.contact().isPresent() && in.replenishment().filter(rest::sameDemand).filter(value -> value.contact().isEmpty()).isPresent())
                return changed(state, job.rest(in.replenishment()), Optional.empty());
            if (rest.contact().isEmpty()) {
                var contact = in.replenishment().filter(rest::sameDemand).filter(value -> value.contact().isPresent());
                return contact.isPresent() ? changed(state, job.rest(contact), Optional.empty()) : Optional.empty();
            }
            var order = rest.contact().orElseThrow();
            if (!MobileContainerAccess.reachable(order.station().standingBody(), in.members().get(rest.donor()).body().body().location().body()))
                return changed(state, job.rest(Optional.of(new TransportRest(rest.recipient(), rest.donor(), rest.sourceAccount(), rest.personalAccount(), rest.food(), rest.lots(), Optional.empty()))), Optional.empty());
            if (!in.mobileReady() || in.members().values().stream().anyMatch(value -> value.body().travel().isPresent())) return Optional.empty();
            return borrow(state, job, in, order);
        }
        if (job.travelling() && job.phase() != TransportJob.Phase.ASSEMBLING && in.replenishment().isPresent()) {
            var rest = in.replenishment().orElseThrow();
            var stock = in.stock(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, state.owner().subject()));
            if (rest.contact().isEmpty() && rest.current(stock, job)) return changed(state, job.rest(Optional.of(rest)), Optional.empty());
        }
        if (job.phase() == TransportJob.Phase.PROVISIONING && in.provision().isPresent()) {
            var order = in.provision().orElseThrow();
            var stock = in.stock(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, state.owner().subject()));
            if (currentProvision(job, stock, order) && !job.supplyOrders().get(job.item()).equals(order)) return changed(state, job.provision(order), Optional.empty());
        }
        if ((job.phase() == TransportJob.Phase.PLACE || job.phase() == TransportJob.Phase.TO_DESTINATION) && job.item() < job.cargo().size() && in.receiving().isPresent()) {
            var before = job.cargo().get(job.item()); var permit = before.withReceiving(in.receiving().orElseThrow());
            if (!permit.equals(before)) return request(state, job, new ResourceCargoChange.Retarget(permit.destination(),
                    operation(state, job, OwnerOperationId.Kind.CARGO_RETARGET), permit, before.receiving()));
        }
        if (in.journeyUnavailable() && !carryingCargo(job, in)
                && (job.phase() == TransportJob.Phase.ASSEMBLING || job.phase() == TransportJob.Phase.TO_SOURCE))
            return phase(state, job, TransportJob.Phase.CANCELLING);
        if (in.journeyUnavailable() && job.travelling() && job.group().journey().isPresent())
            return changed(state, job.journey(job.group().stopJourney()), Optional.empty());
        if (job.travelling()) return travel(state, job, in);
        switch (job.phase()) {
            case ADMITTING -> { return phase(state, job, TransportJob.Phase.WAITING_FUNDING); }
            case PROVISIONING -> {
                // Food preparation can outlive the quoted merchandise. Secure
                // the funded cargo first, before spending provisions on this trip.
                var reservation = reserveCargo(state, job, in);
                if (reservation.isPresent()) return reservation;
                if (job.item() == job.supplyOrders().size()) return phase(state, job, TransportJob.Phase.ASSEMBLING);
                if (!in.members().get(job.supplyOrders().get(job.item()).actorId()).authority().alive()) return changed(state, job.nextItem(), Optional.empty());
                var order = job.supplyOrders().get(job.item());
                var stock = in.stock(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, state.owner().subject()));
                if (provisionRemaining(job, stock) == 0) return changed(state, job.nextItem(), Optional.empty());
                return currentProvision(job, stock, order) ? borrow(state, job, in, order) : Optional.empty();
            }
            case RESERVING -> {
                var reservation = reserveCargo(state, job, in);
                if (reservation.isPresent()) return reservation;
                return phase(state, job, TransportJob.Phase.TAKE);
            }
            case TAKE, PLACE -> {
                if (job.item() == job.cargo().size()) return phase(state, job, job.phase() == TransportJob.Phase.TAKE ? TransportJob.Phase.TO_DESTINATION
                        : job.itinerary() == TransportOrganization.Itinerary.SOURCE_DELIVERY ? TransportJob.Phase.REPLENISHING : TransportJob.Phase.RETURNING);
                var permit = job.cargo().get(job.item()); var entry = in.stock(permit.destination()).cargo().entry(state.owner(), permit.delivery());
                if (!in.members().get(permit.actor()).authority().alive() && entry == null) return changed(state, job.nextItem(), Optional.empty());
                if (entry != null && entry.terminal()) return changed(state, job.nextItem(), Optional.empty());
                var order = order(job, in);
                if (!in.members().get(order.actorId()).arrived(order.station())) return Optional.empty();
                return borrow(state, job, in, order);
            }
            case EXPORTING -> {
                var permit = job.cargo().get(job.item()); var source = in.stock(permit.source()); var entry = source.cargo().entry(state.owner(), permit.delivery());
                return entry != null && entry.phase() == ResourceCargoState.Phase.EXPORTED ? changed(state, job.phase(TransportJob.Phase.IMPORTING, job.item()), Optional.empty())
                        : request(state, job, new ResourceCargoChange.Export(source.owner(), operation(state, job, OwnerOperationId.Kind.CARGO_EXPORT), permit));
            }
            case IMPORTING -> {
                var permit = job.cargo().get(job.item()); var source = in.stock(permit.source()).cargo().entry(state.owner(), permit.delivery());
                var destination = in.stock(permit.destination()).cargo().entry(state.owner(), permit.delivery());
                if (destination != null && destination.phase() == ResourceCargoState.Phase.IMPORTED)
                    return changed(state, job.phase(TransportJob.Phase.ACKNOWLEDGING, job.item()), Optional.empty());
                if (source == null || source.parcel().isEmpty()) return Optional.empty();
                return request(state, job, new ResourceCargoChange.Import(permit.destination(), operation(state, job, OwnerOperationId.Kind.CARGO_IMPORT), permit, source.parcel().orElseThrow()));
            }
            case ACKNOWLEDGING -> {
                var permit = job.cargo().get(job.item()); var source = in.stock(permit.source()).cargo().entry(state.owner(), permit.delivery());
                if (source != null && source.phase() == ResourceCargoState.Phase.FINISHED)
                    return changed(state, job.phase(TransportJob.Phase.TAKE, job.item() + 1), Optional.empty());
                return request(state, job, new ResourceCargoChange.Acknowledge(permit.source(), operation(state, job, OwnerOperationId.Kind.CARGO_ACKNOWLEDGE), permit));
            }
            case RECEIPT -> {
                var permit = job.cargo().get(job.item()); var destination = in.stock(permit.destination()).cargo().entry(state.owner(), permit.delivery());
                if (destination != null && destination.phase() == ResourceCargoState.Phase.FINISHED)
                    return changed(state, job.phase(TransportJob.Phase.PLACE, job.item() + 1), Optional.empty());
                return request(state, job, new ResourceCargoChange.Complete(permit.destination(), operation(state, job, OwnerOperationId.Kind.CARGO_COMPLETE), permit));
            }
            case RELEASING -> {
                for (var actor : job.admissions().keySet().stream().sorted().toList()) {
                    var authority = in.members().get(actor).authority(); var release = job.releases().get(actor);
                    if (!authority.alive()) continue;
                    if (release != null && authority.released(release)) continue;
                    if (authority.pending().isPresent()) return Optional.empty();
                    if (authority.current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(job.id())).isEmpty()
                            && authority.continuations().stream().noneMatch(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(job.id()))) continue;
                    if (!authority.permitsActuation(job.grant(actor).execution())) return Optional.empty();
                    if (release == null) return changed(state, job.release(new ResidentAuthorityChange.Release(authority.owner(),
                            new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE, authority.acceptedSequences().getOrDefault(state.owner(), 0L) + 1),
                            job.grant(actor).execution().generation(), job.grant(actor).execution())), Optional.empty());
                    if (!authority.released(release)) return Optional.empty();
                }
                boolean delivered = job.cargo().stream().allMatch(permit -> Optional.ofNullable(in.stock(permit.destination()).cargo().entry(state.owner(), permit.delivery()))
                        .filter(entry -> entry.phase() == ResourceCargoState.Phase.FINISHED).isPresent());
                return phase(state, job.journey(job.group().close()), delivered ? TransportJob.Phase.COMPLETE : TransportJob.Phase.LOST);
            }
            case CANCELLING -> { return phase(state, job.group().journey().isPresent() ? job.journey(job.group().stopJourney()) : job,
                    job.group().goalOrdinal() == 0 ? TransportJob.Phase.RELEASING : TransportJob.Phase.RETURNING); }
            default -> { return Optional.empty(); }
        }
    }
    private static boolean carryingCargo(TransportJob job, Input in) {
        for (var permit : job.allCargo()) for (var owner : List.of(permit.source(), permit.destination())) {
            var stock = in.stock(owner);
            // A RESERVED source can already have applied TAKE while its
            // export receipt is still pending. Phase labels are insufficient.
            if (stock.resources().accounts().containsKey(permit.cargoAccount())) return true;
            var entry = stock.cargo().entry(permit.carrier().controller(), permit.delivery());
            if (entry != null && entry.parcel().isPresent()) return true;
        }
        return false;
    }
    private static Optional<TransportOwnerState.Changed> reserveCargo(TransportOwnerState state, TransportJob job, Input in) {
        for (var permit : job.cargo()) for (var role : ResourceCargoChange.Role.values()) {
            var stock = in.stock(role == ResourceCargoChange.Role.SOURCE ? permit.source() : permit.destination());
            if (stock.cargo().entry(state.owner(), permit.delivery()) == null)
                return request(state, job, new ResourceCargoChange.Admit(stock.owner(), operation(state, job, OwnerOperationId.Kind.CARGO_ADMIT), permit, role));
        }
        return Optional.empty();
    }
    private static Optional<TransportOwnerState.Changed> travel(TransportOwnerState state, TransportJob job, Input in) {
        if (job.admissions().keySet().stream().noneMatch(actor -> in.members().get(actor).authority().alive()))
            return phase(state, job.group().journey().isPresent() ? job.journey(job.group().stopJourney()) : job, TransportJob.Phase.RELEASING);
        if (job.group().journey().isEmpty()) {
            if (in.journey().isEmpty()) return Optional.empty();
            var journey = in.journey().orElseThrow(); var destination = target(job);
            var living = job.admissions().keySet().stream().filter(actor -> in.members().get(actor).authority().alive()).collect(java.util.stream.Collectors.toSet());
            if (!journey.destination().equals(destination) || !journey.stations().keySet().equals(living)) throw new IllegalArgumentException("transport route changed its target or roster");
            return changed(state, job.journey(job.group().start(job.group().goalOrdinal() + 1, journey)), Optional.empty());
        }
        var journey = job.group().journey().orElseThrow();
        if (journey.stations().entrySet().stream().anyMatch(entry -> in.members().get(entry.getKey()).authority().alive() && !in.members().get(entry.getKey()).arrived(entry.getValue()))) return Optional.empty();
        if (!journey.terminal()) {
            if (in.journey().isEmpty()) return Optional.empty();
            var next = in.journey().orElseThrow();
            if (!next.destination().equals(journey.destination())) throw new IllegalArgumentException("transport segment changed its semantic destination");
            return changed(state, job.journey(job.group().start(job.group().goalOrdinal(), next)), Optional.empty());
        }
        var arrived = job.journey(job.group().arrived());
        if (job.phase() == TransportJob.Phase.ASSEMBLING) {
            if (in.departure().isEmpty() && job.consumption().isPresent()) return Optional.empty();
            if (in.departure().isPresent() && !provisionedForDeparture(job, in)) return phase(state, arrived, TransportJob.Phase.CANCELLING);
        }
        return phase(state, arrived, switch (job.phase()) {
            case ASSEMBLING -> TransportJob.Phase.TO_SOURCE;
            case TO_SOURCE -> job.itinerary() == TransportOrganization.Itinerary.DESTINATION_COLLECTION ? TransportJob.Phase.REPLENISHING : TransportJob.Phase.RESERVING;
            case TO_DESTINATION -> TransportJob.Phase.PLACE;
            case RETURNING -> TransportJob.Phase.RELEASING;
            default -> throw new IllegalArgumentException("transport has no journey in this phase");
        });
    }
    public static SurfaceAnchor target(TransportJob job) {
        return switch (job.phase()) {
            case ASSEMBLING, RETURNING -> job.home(); case TO_SOURCE -> job.source(); case TO_DESTINATION -> job.cargo().getFirst().receiving().station();
            default -> throw new IllegalArgumentException("transport has no current group destination");
        };
    }
    public static boolean provisionedForDeparture(TransportJob job, Input in) {
        var departure = in.departure().orElseThrow();
        var living = job.provisions().members().keySet().stream().filter(actor -> in.members().get(actor).authority().alive()).collect(java.util.stream.Collectors.toSet());
        if (!departure.mission().equals(job.id()) || !departure.required().keySet().equals(living)) throw new IllegalArgumentException("departure changed its mission or living crew");
        var stock = in.stock(new CanonicalOwnerId(job.controller().world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, job.controller().subject()));
        int sharedNeeded = 0;
        for (var actor : living) {
            int held = ActorCarriedResources.accounts(stock.resources(), actor).stream().mapToInt(account -> stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), job.provisions().foodKind())).sum();
            int missing = Math.max(0, departure.required().get(actor) - held);
            if (missing > 0 && job.asset().isEmpty()) return false;
            sharedNeeded = Math.addExact(sharedNeeded, missing);
        }
        int shared = job.asset().map(asset -> FungibleResourceCustodySupport.accountsAtContainer(stock.resources(), asset.containerId()).stream()
                .mapToInt(account -> stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), job.provisions().foodKind())).sum()).orElse(0);
        return shared >= sharedNeeded;
    }
    public static ActorContainerItemOrder order(TransportJob job, Input in) {
        if (job.purchasing() && job.purchase().orElseThrow().phase() == TransportPurchase.Phase.TAKE) return job.purchase().orElseThrow().take();
        if (job.rest().flatMap(TransportRest::contact).isPresent()) return job.rest().orElseThrow().contact().orElseThrow();
        if (job.phase() == TransportJob.Phase.PROVISIONING) {
            var order = job.supplyOrders().get(job.item());
            var stock = in.stock(new CanonicalOwnerId(job.controller().world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, job.controller().subject()));
            var access = stock.access().get(job.controller());
            return access == null || access.consumption().isEmpty() ? order : ResourceConsumptionPlanning.executing(order, access.consumption().orElseThrow());
        }
        var permit = job.cargo().get(job.item()); boolean take = job.phase() == TransportJob.Phase.TAKE;
        var endpoint = take ? permit.pickup() : permit.receiving();
        var lots = take ? permit.claim().lotQuantities() : in.stock(permit.destination()).cargo().entry(job.controller(), permit.delivery()).parcel().orElseThrow().account().lotQuantities();
        var fixed = endpoint.custody(); var fixedAccount = ContainerResourceAccounts.id((ResourceCustody.Container) fixed);
        var slot = job.cargoSlots().get(permit.delivery());
        return new ActorContainerItemOrder(job.id(), permit.actor(), take ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(take ? permit.sourceAccount() : permit.cargoAccount(), take ? fixed : permit.carriedCustody(),
                        take ? permit.cargoAccount() : fixedAccount, take ? permit.carriedCustody() : fixed, Optional.of(permit.claim().id()), permit.claim().itemKind(), lots),
                take ? endpoint.pickupPort() : endpoint.receivingPort(), endpoint.station(), slot, job.transition(), 1);
    }
    /** Progress comes from settled custody, not an attempted pickup or a mutable desired count. */
    public static int provisionRemaining(TransportJob job, ResourceStockState stock) {
        var original = job.declaredSupplies().get(job.item());
        var portion = (ActorContainerItemOrder.Portion.Fungible) original.portion();
        if (job.consumption().isPresent()) {
            var receipt = stock.allocations().consumptions().get(job.controller());
            int loaded = receipt != null && receipt.use().equals(job.consumption().orElseThrow().use())
                    ? receipt.loadedAccounts().getOrDefault(portion.destinationAccountId(), 0) : 0;
            return Math.max(0, original.portion().quantity() - loaded);
        }
        var held = stock.resources().accounts().get(portion.destinationAccountId());
        int quantity = held != null && held.custody().equals(portion.destinationCustody()) && held.claimQuantities().isEmpty()
                && held.lotQuantities().keySet().stream().allMatch(id -> stock.resources().lots().get(id).itemKind().equals(portion.itemKind()))
                ? held.lotQuantities().values().stream().mapToInt(Integer::intValue).sum() : 0;
        return Math.max(0, original.portion().quantity() - quantity);
    }
    /** A stale preparation is a reason to choose another actual supply, not to
     * keep borrowing against a vanished lot indefinitely. */
    public static boolean currentProvision(TransportJob job, ResourceStockState stock, ActorContainerItemOrder order) {
        if (job.phase() != TransportJob.Phase.PROVISIONING || job.item() >= job.supplyOrders().size()) return false;
        TransportJob.requireProvisionReplacement(job.declaredSupplies().get(job.item()), order);
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        var source = stock.sources().containers().get(order.containerEndpoint().containerId());
        var account = stock.resources().accounts().get(portion.sourceAccountId());
        // Manifest currency and native source custody are different facts.
        // DETACHED retains saved stock; loading/leases gate the later actual
        // transfer rather than pretending that its provisions disappeared.
        return order.portion().quantity() <= provisionRemaining(job, stock)
                && source != null && account != null && account.custody().equals(portion.sourceCustody())
                && stock.nativeEffects().available(Set.of(account.id(), portion.destinationAccountId()))
                && (job.consumption().isPresent() ? ResourceConsumptionPlanning.slice(stock.resources(), job.consumption().orElseThrow().use(), order).isPresent()
                    : FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(), new FungibleResourceCustodySupport.LotSelection(account.id(), portion.lotQuantities())))
                && (order.actorSlot() instanceof ActorItemSlot.AttachedStorage attached
                    ? stock.mobile().get(attached.containerId()) != null && stock.mobile().get(attached.containerId()).actorId().equals(order.actorId())
                    : order.actorSlot() instanceof ActorItemSlot.Pocket && (ActorCarriedResources.canAddAccount(stock.resources(), order.actorId(), portion.destinationAccountId())
                        && ActorCarriedResources.accounts(stock.resources(), order.actorId()).stream().noneMatch(value -> value.actorPresentation().equals(Optional.of(order.actorSlot())))
                        || ActorCarriedResources.refillSlot(stock.resources(), order.actorId(), portion.destinationAccountId(), portion.itemKind())
                            .filter(order.actorSlot()::equals).isPresent()
                            && stock.resources().accounts().get(portion.destinationAccountId()).lotQuantities().values().stream().mapToInt(Integer::intValue).sum() + portion.quantity() <= ActorCarriedResources.MAX_STACK_ITEMS));
    }
    static Optional<TransportOwnerState.Changed> borrow(TransportOwnerState state, TransportJob job, Input in, ActorContainerItemOrder order) {
        if (!in.members().get(order.actorId()).arrived(order.station())) return Optional.empty();
        var target = new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY,
                job.purchasing() ? job.purchase().orElseThrow().permit().source().subject()
                    : job.rest().isPresent() || job.phase() == TransportJob.Phase.PROVISIONING ? state.owner().subject()
                    : job.phase() == TransportJob.Phase.TAKE ? job.cargo().get(job.item()).source().subject() : job.cargo().get(job.item()).destination().subject());
        var stock = in.stock(target); if (stock.access().containsKey(state.owner()) || stock.pending().containsKey(state.owner())) return Optional.empty();
        return request(state, job, new ResourceStockChange.Borrow(target, new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_BORROW,
                stock.accessSequences().getOrDefault(state.owner(), 0L) + 1), state.owner(), job.grant(order.actorId()), Optional.empty(),
                job.phase() == TransportJob.Phase.PROVISIONING && job.consumption().isPresent()
                    ? Optional.of(ResourceConsumptionPlanning.slice(stock.resources(), job.consumption().orElseThrow().use(), order).orElseThrow()) : Optional.empty()));
    }
    private static Optional<TransportOwnerState.Changed> resource(TransportOwnerState state, TransportJob job, Input in) {
        var request = state.resource().orElseThrow(); var stock = in.stock(request.target());
        if (request instanceof ResourceCargoChange.Retarget retarget && stock.accepted(request)) return changed(state, job.receiver(retarget.permit()), Optional.empty());
        if ((request instanceof ResourceStockChange.Release || request instanceof ResourceCargoChange) && stock.accepted(request)) return changed(state, job, Optional.empty());
        if (request instanceof ResourceStockColdChange transfer && stock.accepted(transfer)) return transferred(state, job, transfer.access(), true);
        if (request instanceof ResourceStockChange.Transfer transfer) {
            var closed = stock.closed().get(state.owner()); var unused = stock.unattempted().get(state.owner());
            if (closed != null && closed.observed().request().equals(transfer)) return transferred(state, job, transfer.access(), closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED);
            if (unused != null && unused.request().equals(transfer)) return transferred(state, job, transfer.access(), false);
        }
        if (in.refused().equals(Optional.of(request))) {
            if (request instanceof ResourceCargoChange.Retarget) return changed(state, job, Optional.empty());
            if (request instanceof ResourceCargoChange.Admit) return changed(state, job.purchasing()
                    ? job.purchase(Optional.of(job.purchase().orElseThrow().phase(TransportPurchase.Phase.CANCELLING, in.tick()))) : job.phase(TransportJob.Phase.CANCELLING), Optional.empty());
            if (request instanceof ResourceStockChange.Borrow) return changed(state, job, Optional.empty());
            if (request instanceof ResourceStockColdChange transfer) return transferred(state, job, transfer.access(), false);
            if (request instanceof ResourceStockChange.Transfer transfer) return transferred(state, job, transfer.access(), false);
            throw new IllegalStateException("retained transport custody continuation refused: " + request.operation().kind());
        }
        if (request instanceof ResourceStockChange.Borrow borrow && stock.accepted(borrow)) {
            var member = in.members().get(borrow.activity().execution().actorId()); var order = order(job, in);
            if (!member.authority().permitsActuation(borrow.activity().execution()) || !member.arrived(order.station()) || in.inventory().unavailable()) return release(state, job, borrow);
            var cold = in.inventory().cold().filter(value -> value.access().equals(borrow) && member.cold().equals(Optional.of(value.actor()))
                    && (value instanceof ResourceStockColdChange.Transfer transfer && transfer.order().equals(order)
                        || value instanceof ResourceStockColdChange.MobileTransfer mobile && mobile.order().equals(order)
                            && in.members().get(mobile.donor().id()).cold().equals(Optional.of(mobile.donor())) && job.grant(mobile.donor().id()).equals(mobile.donorGrant())));
            if (cold.isPresent()) return request(state, job, cold.orElseThrow());
            var hot = in.inventory().actuation(); var transfer = in.inventory().transfer();
            if (hot.isPresent() && transfer.filter(value -> value.observation().actuation().equals(hot.orElseThrow())).isPresent())
                return request(state, job, new ResourceStockChange.Transfer(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER,
                        stock.operationSequences().getOrDefault(new ResourceStockState.Requester(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1), borrow,
                        hot.orElseThrow(), order, transfer.orElseThrow(), in.inventory().mobile()));
        }
        return Optional.empty();
    }
    /** A dead carrier still completes any exported handoff before its ordinary
     * corpse owner can release/drop that exact account. Unloaded reservations
     * are cancelled; already carried goods are never cancelled out of existence. */
    private static Optional<TransportOwnerState.Changed> losses(TransportOwnerState state, TransportJob job, Input in) {
        for (var permit : job.allCargo()) {
            var authority = in.members().get(permit.actor()).authority();
            if (authority.alive() && job.phase() != TransportJob.Phase.CANCELLING) continue;
            var sourceStock = in.stock(permit.source()); var source = sourceStock.cargo().entry(state.owner(), permit.delivery());
            var destination = in.stock(permit.destination()).cargo().entry(state.owner(), permit.delivery());
            if (source != null && source.phase() == ResourceCargoState.Phase.RESERVED) {
                if (sourceStock.resources().accounts().containsKey(permit.cargoAccount()))
                    return request(state, job, new ResourceCargoChange.Export(permit.source(), operation(state, job, OwnerOperationId.Kind.CARGO_EXPORT), permit));
                return request(state, job, new ResourceCargoChange.Cancel(permit.source(), operation(state, job, OwnerOperationId.Kind.CARGO_CANCEL), permit, ResourceCargoChange.Role.SOURCE));
            }
            if (source != null && source.phase() == ResourceCargoState.Phase.EXPORTED) {
                if (destination != null && destination.phase() == ResourceCargoState.Phase.RESERVED)
                    return request(state, job, new ResourceCargoChange.Import(permit.destination(), operation(state, job, OwnerOperationId.Kind.CARGO_IMPORT), permit, source.parcel().orElseThrow()));
                if (destination != null && destination.phase() == ResourceCargoState.Phase.IMPORTED)
                    return request(state, job, new ResourceCargoChange.Acknowledge(permit.source(), operation(state, job, OwnerOperationId.Kind.CARGO_ACKNOWLEDGE), permit));
            }
            if (destination != null && destination.phase() == ResourceCargoState.Phase.IMPORTED && !authority.alive())
                return request(state, job, new ResourceCargoChange.Abandon(permit.destination(), operation(state, job, OwnerOperationId.Kind.CARGO_ABANDON), permit, authority.death().orElseThrow()));
            if (destination != null && destination.phase() == ResourceCargoState.Phase.RESERVED && (source == null || source.phase() == ResourceCargoState.Phase.CANCELLED))
                return request(state, job, new ResourceCargoChange.Cancel(permit.destination(), operation(state, job, OwnerOperationId.Kind.CARGO_CANCEL), permit, ResourceCargoChange.Role.DESTINATION));
        }
        return Optional.empty();
    }
    private static Optional<TransportOwnerState.Changed> transferred(TransportOwnerState state, TransportJob job, ResourceStockChange.Borrow access, boolean applied) {
        var next = job.purchasing() ? job.purchase(Optional.of(job.purchase().orElseThrow().phase(applied ? TransportPurchase.Phase.EXPORTING
                : TransportPurchase.Phase.CANCELLING, job.purchase().orElseThrow().reviewedAt()))) : job.rest().isPresent() ? job.rest(Optional.empty()) : applied ? switch (job.phase()) {
            case PROVISIONING -> job; case TAKE -> job.phase(TransportJob.Phase.EXPORTING, job.item()); case PLACE -> job.phase(TransportJob.Phase.RECEIPT, job.item());
            default -> throw new IllegalArgumentException("transport inventory effect has no retained action");
        } : job;
        return release(state, next, access);
    }
    private static Optional<TransportOwnerState.Changed> release(TransportOwnerState state, TransportJob job, ResourceStockChange.Borrow access) {
        return request(state, job, new ResourceStockChange.Release(access.target(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access));
    }
    private static OwnerOperationId operation(TransportOwnerState state, TransportJob job, OwnerOperationId.Kind kind) {
        return new OwnerOperationId(state.owner(), kind, Math.incrementExact(state.revision()));
    }
    static Optional<TransportOwnerState.Changed> request(TransportOwnerState state, TransportJob job, ResourceStockChange request) { return changed(state, job, Optional.of(request)); }
    static Optional<TransportOwnerState.Changed> phase(TransportOwnerState state, TransportJob job, TransportJob.Phase next) { return changed(state, job.phase(next), Optional.empty()); }
    static Optional<TransportOwnerState.Changed> changed(TransportOwnerState state, TransportJob job, Optional<ResourceStockChange> request) {
        return Optional.of(new TransportOwnerState.Changed(state.revision(), state.working(job, request)));
    }
}
