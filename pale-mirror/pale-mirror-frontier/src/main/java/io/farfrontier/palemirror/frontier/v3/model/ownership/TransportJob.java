package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import java.util.*;

/** One transport-owned roster and journey. Stock and commercial owners retain
 * quantities, title, payment and consent; the mission retains their exact references. */
public record TransportJob(SubjectId id, CanonicalOwnerId requester, SubjectId requestId, TransportOrganization.Itinerary itinerary,
        UnitGroup group, Map<SubjectId, ResidentAuthorityChange.Acquire> admissions, Map<SubjectId, ResidentAuthorityChange.Release> releases,
        Optional<TransportAsset> asset, SurfaceAnchor home, SurfaceAnchor source, SurfaceAnchor destination,
        ExpeditionProvisioning.Plan provisions, List<ActorContainerItemOrder> supplyOrders, List<ResourceCargoPermit> cargo, Map<SubjectId, ActorItemSlot> cargoSlots,
        Phase phase, int item, long transition, Map<Integer, ActorContainerItemOrder> provisionUpdates, Map<SubjectId, ShipmentEndpoint> receivers, Optional<TransportRest> rest, Optional<TransportPurchase> purchase,
            Optional<ResourceConsumptionCommitment> consumption) {
    public TransportJob(SubjectId id, CanonicalOwnerId requester, SubjectId requestId, TransportOrganization.Itinerary itinerary,
            UnitGroup group, Map<SubjectId, ResidentAuthorityChange.Acquire> admissions, Map<SubjectId, ResidentAuthorityChange.Release> releases,
            Optional<TransportAsset> asset, SurfaceAnchor home, SurfaceAnchor source, SurfaceAnchor destination,
            ExpeditionProvisioning.Plan provisions, List<ActorContainerItemOrder> supplyOrders, List<ResourceCargoPermit> cargo, Map<SubjectId, ActorItemSlot> cargoSlots,
            Phase phase, int item, long transition) {
        this(id, requester, requestId, itinerary, group, admissions, releases, asset, home, source, destination, provisions, supplyOrders, cargo, cargoSlots,
                phase, item, transition, Map.of(), Map.of(), Optional.empty(), Optional.empty());
    }
    public TransportJob(SubjectId id, CanonicalOwnerId requester, SubjectId requestId, TransportOrganization.Itinerary itinerary,
            UnitGroup group, Map<SubjectId, ResidentAuthorityChange.Acquire> admissions, Map<SubjectId, ResidentAuthorityChange.Release> releases,
            Optional<TransportAsset> asset, SurfaceAnchor home, SurfaceAnchor source, SurfaceAnchor destination,
            ExpeditionProvisioning.Plan provisions, List<ActorContainerItemOrder> supplyOrders, List<ResourceCargoPermit> cargo, Map<SubjectId, ActorItemSlot> cargoSlots,
            Phase phase, int item, long transition, Map<Integer, ActorContainerItemOrder> provisionUpdates, Map<SubjectId, ShipmentEndpoint> receivers,
            Optional<TransportRest> rest, Optional<TransportPurchase> purchase) {
        this(id, requester, requestId, itinerary, group, admissions, releases, asset, home, source, destination, provisions, supplyOrders, cargo, cargoSlots,
                phase, item, transition, provisionUpdates, receivers, rest, purchase, Optional.empty());
    }
    public enum Phase {
        ADMITTING(1), PROVISIONING(2), ASSEMBLING(3), TO_SOURCE(4), RESERVING(5), TAKE(6), EXPORTING(7), IMPORTING(8), ACKNOWLEDGING(9),
        TO_DESTINATION(10), PLACE(11), RECEIPT(12), RETURNING(13), RELEASING(14), COMPLETE(15), CANCELLING(16), LOST(17), WAITING_FUNDING(18), REPLENISHING(19);
        private final int tag; Phase(int tag) { this.tag = tag; } public int tag() { return tag; }
        public static Phase require(int tag) { for (var value : values()) if (value.tag == tag) return value; throw new IllegalArgumentException("unknown transport phase"); }
    }
    public TransportJob {
        Objects.requireNonNull(id); Objects.requireNonNull(requester); Objects.requireNonNull(requestId); Objects.requireNonNull(itinerary); Objects.requireNonNull(group);
        admissions = Map.copyOf(admissions); releases = Map.copyOf(releases); Objects.requireNonNull(asset); Objects.requireNonNull(home); Objects.requireNonNull(source); Objects.requireNonNull(destination);
        Objects.requireNonNull(provisions); supplyOrders = List.copyOf(supplyOrders); cargo = List.copyOf(cargo); cargoSlots = Map.copyOf(cargoSlots); Objects.requireNonNull(phase);
        provisionUpdates = Map.copyOf(provisionUpdates); receivers = Map.copyOf(receivers); Objects.requireNonNull(rest); Objects.requireNonNull(purchase); Objects.requireNonNull(consumption);
        if (rest.isPresent() && purchase.filter(TransportPurchase::active).isPresent()) throw new IllegalArgumentException("transport cannot use two provision contacts");
        if ((phase == Phase.COMPLETE || phase == Phase.LOST) && purchase.filter(TransportPurchase::active).isPresent())
            throw new IllegalArgumentException("terminal transport still owns a provisions obligation");
        if (rest.isPresent()) rest.orElseThrow().require(id, asset, provisions);
        var roster = group.members().stream().map(UnitGroup.Member::actorId).collect(java.util.stream.Collectors.toSet());
        if (requester.kind() != CanonicalOwnerId.Kind.TRADE || !group.mission().equals(new UnitGroup.Mission(UnitGroup.MissionKind.TRANSPORT, id))
                || !admissions.keySet().equals(roster) || !roster.containsAll(releases.keySet()) || admissions.isEmpty()
                || admissions.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().target().subject()) || !entry.getValue().activity().owner().equals(id)
                    || entry.getValue().activity().kind() != ActorActivityKind.GROUP_MEMBER || entry.getValue().operation().producer().kind() != CanonicalOwnerId.Kind.TRANSPORT
                    || !entry.getValue().operation().producer().world().equals(requester.world()))
                || admissions.values().stream().map(value -> value.operation().producer()).distinct().count() != 1
                || !provisions.feasible() || cargo.isEmpty() || cargo.size() > ResourceCargoState.MAX_PARCELS || item < 0 || transition < 1
                || cargo.stream().map(ResourceCargoPermit::delivery).distinct().count() != cargo.size()
                || cargo.stream().map(ResourceCargoPermit::cargoAccount).distinct().count() != cargo.size()
                || !cargoSlots.keySet().equals(cargo.stream().map(ResourceCargoPermit::delivery).collect(java.util.stream.Collectors.toSet()))
                || asset.filter(value -> !roster.contains(value.actorId()) || !value.missionId().equals(Optional.of(id))).isPresent())
            throw new IllegalArgumentException("transport mission lost its exact home, roster, provisions or parcel manifest");
        var grants = admissions; var permittedAsset = asset;
        if (consumption.filter(value -> !value.id().equals(id) || !value.consumer().equals(controllerOf(grants))
                || value.quantity() != provisions.foodToLoad() || !value.item().equals(provisions.foodKind()) || value.executionPurpose() != ClaimPurpose.EXPEDITION_SUPPLY).isPresent())
            throw new IllegalArgumentException("transport changed its accepted economic consumption");
        purchase.ifPresent(value -> value.require(id, controllerOf(grants), provisions));
        for (var member : group.members()) if (member.activityKind() != ActorActivityKind.GROUP_MEMBER || !member.activityOwnerId().equals(id))
            throw new IllegalArgumentException("transport member lost its declared group activity");
        for (var permit : cargo) {
            if (!(permit.receipt() instanceof ResourceCargoPermit.Stored) || !permit.carrier().request().equals(grants.get(permit.actor())) || !permit.carrier().controller().equals(controllerOf(grants))
                    || !permit.pickup().station().equals(source) || !permit.receiving().station().equals(destination)
                    || permit.attachedContainer().isPresent() && permittedAsset.filter(value -> value.actorId().equals(permit.actor())
                        && permit.attachedContainer().equals(Optional.of(value.containerId()))).isEmpty())
                throw new IllegalArgumentException("transport parcel lost its retained carrier, compartment or endpoints");
            var slot = cargoSlots.get(permit.delivery());
            if (permit.attachedContainer().isPresent() ? !slot.equals(new ActorItemSlot.AttachedStorage(permit.attachedContainer().orElseThrow())) : !(slot instanceof ActorItemSlot.Pocket))
                throw new IllegalArgumentException("transport parcel changed its declared carrying slot");
        }
        if (asset.isPresent() && (provisions.transport() != ExpeditionProvisioning.Transport.PACK_ANIMAL
                || cargo.stream().filter(value -> value.actor().equals(asset.orElseThrow().actorId())).count()
                    + ExpeditionSupplyPlanning.stackSlots(supplyOrders,asset.orElseThrow().actorId()) > asset.orElseThrow().stackSlots()))
            throw new IllegalArgumentException("transport cargo and shared provisions exceed the actual finite asset");
        for (var order : supplyOrders) if (!roster.contains(order.actorId()) || !order.ownerId().equals(id) || order.direction() != ActorContainerItemOrder.Direction.TAKE
                || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion) || portion.claimId().isPresent() || !order.portion().itemKind().equals(provisions.foodKind()))
            throw new IllegalArgumentException("transport provision order lost its actual unclaimed food allocation");
        for (var entry : provisionUpdates.entrySet()) {
            if (entry.getKey() < 0 || entry.getKey() >= supplyOrders.size()) throw new IllegalArgumentException("replacement provision index is outside the declaration");
            requireProvisionReplacement(supplyOrders.get(entry.getKey()), entry.getValue());
        }
        for (var entry : receivers.entrySet()) {
            var permit = cargo.stream().filter(value -> value.delivery().equals(entry.getKey())).findFirst().orElseThrow();
            permit.withReceiving(entry.getValue());
        }
        var supplied = new HashMap<SubjectId, Integer>();
        for (var order : supplyOrders) supplied.merge(order.actorId(), order.portion().quantity(), Math::addExact);
        for (var supply : provisions.members().values()) if (supplied.getOrDefault(supply.actorId(), 0) != supply.loadFoodItems())
            throw new IllegalArgumentException("transport personal provisions differ from their forecast allocation");
        if (provisions.sharedFoodItems() > 0 && asset.isEmpty()
                || asset.isPresent() && supplied.getOrDefault(asset.orElseThrow().actorId(), 0) != provisions.sharedFoodItems())
            throw new IllegalArgumentException("transport shared provisions differ from the finite asset load");
        var humans = new HashSet<>(roster); asset.ifPresent(value -> humans.remove(value.actorId()));
        if (!provisions.members().keySet().equals(humans)) throw new IllegalArgumentException("transport forecast lost an actual human participant");
        for (var release : releases.values()) if (!release.execution().equals(grants.get(release.target().subject()).successor()))
            throw new IllegalArgumentException("transport release changed the retained member generation");
        int bound = phase == Phase.PROVISIONING ? supplyOrders.size() : cargo.size();
        if (item > bound) throw new IllegalArgumentException("transport inventory cursor exceeds its manifest");
    }
    private static CanonicalOwnerId controllerOf(Map<SubjectId, ResidentAuthorityChange.Acquire> admissions) { return admissions.values().iterator().next().operation().producer(); }
    public CanonicalOwnerId controller() { return controllerOf(admissions); }
    public ResidentAuthorityState.Grant grant(SubjectId actor) {
        var request = admissions.get(actor); if (request == null) throw new IllegalArgumentException("actor is outside transport roster");
        return new ResidentAuthorityState.Grant(request, request.successor());
    }
    public TransportJob phase(Phase next) { return copy(group, admissions, releases, cargo, next, 0); }
    public TransportJob phase(Phase next, int cursor) { return copy(group, admissions, releases, cargo, next, cursor); }
    public TransportJob nextItem() { return copy(group, admissions, releases, cargo, phase, item + 1); }
    public TransportJob journey(UnitGroup next) { return copy(next, admissions, releases, cargo, phase, item); }
    public TransportJob release(ResidentAuthorityChange.Release value) {
        return copy(group, admissions, ImmutableLookupMap.withEntry(releases, value.target().subject(), value), cargo, phase, item);
    }
    public TransportJob resumed(ResidentAuthorityState.Grant grant) {
        if (!grant.controller().equals(controller()) || !grant.execution().activityOwnerId().equals(id)
                || !admissions.containsKey(grant.execution().actorId())) throw new IllegalArgumentException("resumed transport member belongs to another mission");
        var requests = ImmutableLookupMap.withEntry(admissions, grant.execution().actorId(), grant.request());
        var nextPurchase = purchase.map(value -> value.permit().actor().equals(grant.execution().actorId()) ? value.resumed(grant) : value);
        var manifest = cargo.stream().map(permit -> permit.actor().equals(grant.execution().actorId()) ? permit.withCarrier(grant) : permit).toList();
        var next = copy(group, requests, ImmutableLookupMap.withoutEntry(releases, grant.execution().actorId()), manifest, phase, item);
        return next.purchase(nextPurchase);
    }
    private TransportJob copy(UnitGroup nextGroup, Map<SubjectId, ResidentAuthorityChange.Acquire> requests, Map<SubjectId, ResidentAuthorityChange.Release> closing,
            List<ResourceCargoPermit> manifest, Phase next, int cursor) {
        return new TransportJob(id, requester, requestId, itinerary, nextGroup, requests, closing, asset, home, source, destination,
                provisions, supplyOrders, manifest, cargoSlots, next, cursor, Math.incrementExact(transition), provisionUpdates, receivers, next == phase ? rest : Optional.empty(), purchase, consumption);
    }
    /** Original declarations remain the dispatch identity; these are the currently
     * accepted physical allocations and contacts. */
    public List<ActorContainerItemOrder> declaredSupplies() { return supplyOrders; }
    public List<ResourceCargoPermit> declaredCargo() { return cargo; }
    @Override public List<ActorContainerItemOrder> supplyOrders() {
        if (provisionUpdates.isEmpty()) return supplyOrders;
        var result = new ArrayList<>(supplyOrders); provisionUpdates.forEach(result::set); return List.copyOf(result);
    }
    @Override public List<ResourceCargoPermit> cargo() {
        if (receivers.isEmpty()) return cargo;
        return cargo.stream().map(value -> receivers.containsKey(value.delivery()) ? value.withReceiving(receivers.get(value.delivery())) : value).toList();
    }
    static void requireProvisionReplacement(ActorContainerItemOrder before, ActorContainerItemOrder after) {
        if (!before.actorId().equals(after.actorId()) || !before.ownerId().equals(after.ownerId()) || after.direction() != ActorContainerItemOrder.Direction.TAKE
                || !(after.portion() instanceof ActorContainerItemOrder.Portion.Fungible next) || next.claimId().isPresent()
                || !before.portion().itemKind().equals(next.itemKind()) || (next.quantity() > before.portion().quantity()
                    || before.actorSlot() instanceof ActorItemSlot.AttachedStorage && before.portion().quantity() != next.quantity())
                || !((ActorContainerItemOrder.Portion.Fungible) before.portion()).destinationAccountId().equals(next.destinationAccountId())
                || !((ActorContainerItemOrder.Portion.Fungible) before.portion()).destinationCustody().equals(next.destinationCustody())
                || before.actorSlot() instanceof ActorItemSlot.AttachedStorage && !before.actorSlot().equals(after.actorSlot()))
            throw new IllegalArgumentException("replacement provision changed the recipient, food allocation or declared compartment");
    }
    public TransportJob provision(ActorContainerItemOrder order) {
        if (phase != Phase.PROVISIONING || item >= supplyOrders.size()) throw new IllegalArgumentException("no provision allocation is being replaced");
        requireProvisionReplacement(supplyOrders.get(item), order);
        return new TransportJob(id, requester, requestId, itinerary, group, admissions, releases, asset, home, source, destination, provisions,
                supplyOrders, cargo, cargoSlots, phase, item, Math.incrementExact(transition), ImmutableLookupMap.withEntry(provisionUpdates, item, order), receivers, rest, purchase, consumption);
    }
    public TransportJob receiver(ResourceCargoPermit permit) {
        var before = cargo().stream().filter(value -> value.delivery().equals(permit.delivery())).findFirst().orElseThrow();
        if (!before.withReceiving(permit.receiving()).equals(permit)) throw new IllegalArgumentException("receiver replacement changed the admitted cargo");
        var nextGroup = phase == Phase.TO_DESTINATION && group.journey().isPresent() ? group.stopJourney() : group;
        return new TransportJob(id, requester, requestId, itinerary, nextGroup, admissions, releases, asset, home, source, destination, provisions,
                supplyOrders, cargo, cargoSlots, phase, item, Math.incrementExact(transition), provisionUpdates, ImmutableLookupMap.withEntry(receivers, permit.delivery(), permit.receiving()), rest, purchase, consumption);
    }
    public TransportJob rest(Optional<TransportRest> next) {
        next.ifPresent(value -> value.require(this));
        var resting = next.isPresent() && group.journey().isPresent() ? group.stopJourney() : group;
        return new TransportJob(id, requester, requestId, itinerary, resting, admissions, releases, asset, home, source, destination, provisions,
                supplyOrders, cargo, cargoSlots, phase, item, Math.incrementExact(transition), provisionUpdates, receivers, next, purchase, consumption);
    }
    public TransportJob purchase(Optional<TransportPurchase> next) {
        var stopped = next.filter(TransportPurchase::active).isPresent() && group.journey().isPresent() ? group.stopJourney() : group;
        return new TransportJob(id, requester, requestId, itinerary, stopped, admissions, releases, asset, home, source, destination, provisions,
                supplyOrders, cargo, cargoSlots, phase, item, Math.incrementExact(transition), provisionUpdates, receivers, rest, next, consumption);
    }
    public TransportJob consumption(ResourceConsumptionCommitment value) {
        return new TransportJob(id, requester, requestId, itinerary, group, admissions, releases, asset, home, source, destination, provisions,
                supplyOrders, cargo, cargoSlots, phase, item, transition, provisionUpdates, receivers, rest, purchase, Optional.of(value));
    }
    public boolean purchasing() { return purchase.filter(TransportPurchase::active).isPresent(); }
    /** The declared cargo port at this station; a home staging point may have none. */
    public Optional<ResourceCargoPermit> cargoAt(SurfaceAnchor station) {
        return allCargo().stream().filter(permit -> permit.pickup().station().equals(station)
                || permit.receipt() instanceof ResourceCargoPermit.Stored stored && stored.endpoint().station().equals(station)).findFirst();
    }
    public List<ResourceCargoPermit> allCargo() {
        if (purchase.isEmpty()) return cargo();
        var result = new ArrayList<>(cargo()); result.add(purchase.orElseThrow().permit()); return List.copyOf(result);
    }
    /** Home stores belong to pre-departure provisioning. Personal carried food
     * remains available throughout a mission, including the return journey. */
    public boolean permitsHomeFood(ResidentAuthorityState.Grant participant) {
        if (!admissions.containsKey(participant.execution().actorId()) || !grant(participant.execution().actorId()).equals(participant)) return false;
        return switch (phase) {
            case ADMITTING, WAITING_FUNDING, PROVISIONING, ASSEMBLING -> true;
            case RESERVING, TAKE, EXPORTING, IMPORTING, ACKNOWLEDGING -> itinerary == TransportOrganization.Itinerary.SOURCE_DELIVERY;
            default -> false;
        };
    }
    public boolean travelling() { return phase == Phase.ASSEMBLING || phase == Phase.TO_SOURCE || phase == Phase.TO_DESTINATION || phase == Phase.RETURNING; }
    public boolean handingOff() { return purchase.filter(value -> value.phase() == TransportPurchase.Phase.EXPORTING || value.phase() == TransportPurchase.Phase.IMPORTING
            || value.phase() == TransportPurchase.Phase.ACKNOWLEDGING).isPresent() || phase == Phase.EXPORTING || phase == Phase.IMPORTING || phase == Phase.ACKNOWLEDGING; }
    /** An addressed retry may arrive after participant resumption. Compare the
     * admitted business declaration, not the mutable cursor or grant generation. */
    public boolean matchesRequest(TransportJob proposed) {
        if (!id.equals(proposed.id()) || !requester.equals(proposed.requester()) || !requestId.equals(proposed.requestId()) || itinerary != proposed.itinerary()
                || !group.id().equals(proposed.group().id()) || !group.members().equals(proposed.group().members()) || !admissions.keySet().equals(proposed.admissions().keySet())
                || !asset.equals(proposed.asset()) || !home.equals(proposed.home()) || !source.equals(proposed.source()) || !destination.equals(proposed.destination())
                || !consumption.equals(proposed.consumption()) || !provisions.equals(proposed.provisions()) || !supplyOrders.equals(proposed.declaredSupplies()) || !cargoSlots.equals(proposed.cargoSlots()) || cargo.size() !=
                    proposed.cargo().size()) return false;
        for (int index = 0; index < cargo.size(); index++) {
            var old = cargo.get(index); var next = proposed.declaredCargo().get(index);
            if (!old.actor().equals(next.actor()) || !old.carrier().controller().equals(next.carrier().controller()) || !old.withCarrier(next.carrier()).equals(next)) return false;
        }
        return true;
    }
    public Optional<SurfaceAnchor> target(SubjectId actor) { return group.journey().map(value -> value.stations().get(actor)); }
}
