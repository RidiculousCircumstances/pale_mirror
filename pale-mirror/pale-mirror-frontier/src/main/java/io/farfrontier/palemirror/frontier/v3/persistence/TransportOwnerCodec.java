package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.CombatWire.id;

/** Current checkpoint mission schema; reused group, custody and fleet grammars. */
public final class TransportOwnerCodec {
    private static final int FORMAT = 6, MAX_BYTES = 4 * 1024 * 1024;
    private TransportOwnerCodec() { }
    public static byte[] snapshot(TransportOwnerState value) { return write(out -> state(out, value)); }
    public static TransportOwnerState snapshot(byte[] bytes) { return read(bytes, TransportOwnerCodec::state); }
    public static byte[] event(TransportOwnerState.Changed value) { return write(out -> { out.writeLong(value.predecessor()); state(out, value.next()); }); }
    public static TransportOwnerState.Changed event(byte[] bytes) { return read(bytes, in -> new TransportOwnerState.Changed(in.readLong(), state(in))); }
    private static void state(DataOutputStream out, TransportOwnerState value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.owner()); out.writeLong(value.revision()); out.writeInt(value.residents().size());
        for (var actor : value.residents().stream().sorted().toList()) id(out, actor);
        TransportFleetStateCodec.write(out, new TransportFleet(value.assets()));
        out.writeBoolean(value.job().isPresent()); if (value.job().isPresent()) job(out, value.job().orElseThrow());
        out.writeBoolean(value.resource().isPresent()); if (value.resource().isPresent()) ResourceStockCodec.change(out, value.resource().orElseThrow()); out.writeLong(value.sequence()); out.writeInt(value.requests().size());
        for (var entry : value.requests().entrySet().stream().sorted(Comparator.comparing(entry -> entry.getKey().subject())).toList()) {
            ResidentAuthorityCodec.owner(out, entry.getKey()); out.writeLong(entry.getValue());
        }
    }
    private static TransportOwnerState state(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); int n = UnitGroupStateCodec.count(in, SimulationCapacity.MAX_RESIDENTS); var people = new HashSet<SubjectId>();
        for (int i = 0; i < n; i++) if (!people.add(id(in))) throw new IOException("duplicate transport resident");
        var assets = TransportFleetStateCodec.read(in).assets(); var job = in.readBoolean() ? Optional.of(job(in)) : Optional.<TransportJob>empty();
        var stock = in.readBoolean() ? Optional.of(ResourceStockCodec.change(in, 0)) : Optional.<ResourceStockChange>empty();
        long sequence = in.readLong(); n = UnitGroupStateCodec.count(in, SimulationCapacity.MAX_SETTLEMENTS); var requests = new HashMap<CanonicalOwnerId, Long>();
        for (int i = 0; i < n; i++) if (requests.putIfAbsent(ResidentAuthorityCodec.owner(in), in.readLong()) != null) throw new IOException("duplicate transport requester");
        return new TransportOwnerState(owner, revision, people, assets, job, stock, sequence, requests);
    }
    public static void job(DataOutputStream out, TransportJob value) throws IOException {
        id(out, value.id()); ResidentAuthorityCodec.owner(out, value.requester()); id(out, value.requestId());
        out.writeByte(switch (value.itinerary()) { case SOURCE_DELIVERY -> 1; case DESTINATION_COLLECTION -> 2; }); UnitGroupStateCodec.group(out, value.group());
        out.writeInt(value.admissions().size()); for (var entry : new TreeMap<>(value.admissions()).entrySet()) ResidentAuthorityCodec.change(out, entry.getValue());
        out.writeInt(value.releases().size()); for (var entry : new TreeMap<>(value.releases()).entrySet()) ResidentAuthorityCodec.change(out, entry.getValue());
        TransportFleetStateCodec.write(out, new TransportFleet(value.asset().map(asset -> Map.of(asset.actorId(), asset)).orElse(Map.of())));
        UnitGroupStateCodec.surface(out, value.home()); UnitGroupStateCodec.surface(out, value.source()); UnitGroupStateCodec.surface(out, value.destination()); plan(out, value.provisions());
        out.writeInt(value.declaredSupplies().size()); for (var order : value.declaredSupplies()) ResourceItemOrderCodec.write(out, order);
        out.writeInt(value.declaredCargo().size()); for (var permit : value.declaredCargo()) { ResourceCargoCodec.permit(out, permit); ActorItemSlotCodec.write(out, value.cargoSlots().get(permit.delivery())); }
        out.writeInt(value.provisionUpdates().size());
        for (var entry : new TreeMap<>(value.provisionUpdates()).entrySet()) { out.writeInt(entry.getKey()); ResourceItemOrderCodec.write(out, entry.getValue()); }
        out.writeInt(value.receivers().size());
        for (var entry : new TreeMap<>(value.receivers()).entrySet()) { id(out, entry.getKey()); ShipmentStateCodec.endpoint(out, entry.getValue()); }
        out.writeBoolean(value.rest().isPresent());
        if (value.rest().isPresent()) {
            var rest = value.rest().orElseThrow(); id(out, rest.recipient()); id(out, rest.donor()); id(out, rest.sourceAccount()); id(out, rest.personalAccount()); out.writeUTF(rest.food()); ShipmentStateCodec.lots(out, rest.lots());
            out.writeBoolean(rest.contact().isPresent()); if (rest.contact().isPresent()) ResourceItemOrderCodec.write(out, rest.contact().orElseThrow());
        }
        out.writeBoolean(value.purchase().isPresent());
        if (value.purchase().isPresent()) {
            var purchase = value.purchase().orElseThrow(); TradeOwnerCodec.agreement(out, purchase.agreement()); ResourceCargoCodec.permit(out, purchase.permit());
            ResourceItemOrderCodec.writeClaimed(out, purchase.take()); out.writeByte(purchase.phase().tag()); out.writeLong(purchase.spentBefore()); out.writeLong(purchase.reviewedAt());
        }
        out.writeBoolean(value.consumption().isPresent()); if (value.consumption().isPresent()) SettlementProductionPlanCodec.consumption(out, value.consumption().orElseThrow());
        out.writeByte(value.phase().tag()); out.writeInt(value.item()); out.writeLong(value.transition());
    }
    public static TransportJob job(DataInputStream in) throws IOException {
        var id = id(in); var requester = ResidentAuthorityCodec.owner(in); var request = id(in);
        var itinerary = switch (in.readUnsignedByte()) { case 1 -> TransportOrganization.Itinerary.SOURCE_DELIVERY; case 2 -> TransportOrganization.Itinerary.DESTINATION_COLLECTION;
            default -> throw new IOException("unknown transport itinerary"); };
        var group = UnitGroupStateCodec.group(in); var admissions = new HashMap<SubjectId, ResidentAuthorityChange.Acquire>(); var releases = new HashMap<SubjectId, ResidentAuthorityChange.Release>();
        int n = UnitGroupStateCodec.count(in, UnitGroup.MAX_MEMBERS);
        for (int i = 0; i < n; i++) if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire value)
                || admissions.putIfAbsent(value.target().subject(), value) != null) throw new IOException("invalid or duplicate transport admission");
        n = UnitGroupStateCodec.count(in, UnitGroup.MAX_MEMBERS);
        for (int i = 0; i < n; i++) if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Release value)
                || releases.putIfAbsent(value.target().subject(), value) != null) throw new IOException("invalid or duplicate transport release");
        var fleet = TransportFleetStateCodec.read(in); if (fleet.assets().size() > 1) throw new IOException("transport mission has multiple undeclared assets");
        var asset = fleet.assets().values().stream().findFirst(); var home = UnitGroupStateCodec.surface(in); var source = UnitGroupStateCodec.surface(in); var destination = UnitGroupStateCodec.surface(in); var plan = plan(in);
        n = UnitGroupStateCodec.count(in, UnitGroup.MAX_MEMBERS * 10 + 15); var orders = new ArrayList<ActorContainerItemOrder>();
        for (int i = 0; i < n; i++) { if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder order)) throw new IOException("transport supply lacks its container"); orders.add(order); }
        n = UnitGroupStateCodec.count(in, ResourceCargoState.MAX_PARCELS); var cargo = new ArrayList<ResourceCargoPermit>(); var slots = new HashMap<SubjectId, ActorItemSlot>();
        for (int i = 0; i < n; i++) { var permit = ResourceCargoCodec.permit(in); cargo.add(permit); if (slots.putIfAbsent(permit.delivery(), ActorItemSlotCodec.read(in)) != null) throw new IOException("duplicate transport parcel slot"); }
        n = UnitGroupStateCodec.count(in, orders.size()); var replacements = new HashMap<Integer, ActorContainerItemOrder>();
        for (int i = 0; i < n; i++) {
            int index = in.readInt();
            if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder order) || replacements.putIfAbsent(index, order) != null)
                throw new IOException("invalid or duplicate replacement provision");
        }
        n = UnitGroupStateCodec.count(in, cargo.size()); var receivers = new HashMap<SubjectId, ShipmentEndpoint>();
        for (int i = 0; i < n; i++) if (receivers.putIfAbsent(id(in), ShipmentStateCodec.endpoint(in)) != null) throw new IOException("duplicate replacement receiver");
        var rest = Optional.<TransportRest>empty();
        if (in.readBoolean()) {
            var recipient = id(in); var donor = id(in); var account = id(in); var personal = id(in); String food = in.readUTF(); var lots = ShipmentStateCodec.lots(in);
            var contact = Optional.<ActorContainerItemOrder>empty();
            if (in.readBoolean()) {
                if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder order)) throw new IOException("rest lacks its declared mobile container"); contact = Optional.of(order);
            }
            rest = Optional.of(new TransportRest(recipient, donor, account, personal, food, lots, contact));
        }
        Optional<TransportPurchase> purchase = Optional.empty();
        if (in.readBoolean()) {
            var agreement = TradeOwnerCodec.agreement(in); var permit = ResourceCargoCodec.permit(in); var instruction = ResourceItemOrderCodec.readClaimed(in);
            if (!(instruction instanceof ActorContainerItemOrder take)) throw new IOException("road purchase lost its physical take");
            purchase = Optional.of(new TransportPurchase(agreement, permit, take, TransportPurchase.Phase.require(in.readUnsignedByte()), in.readLong(), in.readLong()));
        }
        var consumption = in.readBoolean() ? Optional.of(SettlementProductionPlanCodec.consumption(in)) : Optional.<ResourceConsumptionCommitment>empty();
        return new TransportJob(id, requester, request, itinerary, group, admissions, releases, asset, home, source, destination, plan, orders, cargo, slots,
                TransportJob.Phase.require(in.readUnsignedByte()), in.readInt(), in.readLong(), replacements, receivers, rest, purchase, consumption);
    }
    private static void plan(DataOutputStream out, ExpeditionProvisioning.Plan value) throws IOException {
        out.writeUTF(value.foodKind()); out.writeLong(value.durationTicks()); out.writeInt(value.members().size());
        for (var supply : new TreeMap<>(value.members()).values()) { id(out, supply.actorId()); out.writeInt(supply.requiredFoodItems()); out.writeInt(supply.carriedFoodItems()); out.writeInt(supply.existingFoodItems()); }
        out.writeInt(value.sharedFoodItems()); out.writeInt(value.cargoStackSlots()); out.writeByte(switch (value.transport()) { case WALKING -> 1; case PACK_ANIMAL -> 2; });
        out.writeByte(switch (value.refusal()) { case NONE -> 1; case FOOD_STOCK -> 2; case NO_TRANSPORT -> 3; case CAPACITY -> 4; });
    }
    private static ExpeditionProvisioning.Plan plan(DataInputStream in) throws IOException {
        String food = in.readUTF(); long duration = in.readLong(); int n = UnitGroupStateCodec.count(in, UnitGroup.MAX_MEMBERS); var members = new HashMap<SubjectId, ExpeditionProvisioning.PersonalSupply>();
        for (int i = 0; i < n; i++) { var actor = id(in);
            if (members.putIfAbsent(actor, new ExpeditionProvisioning.PersonalSupply(actor, in.readInt(), in.readInt(), in.readInt())) != null) throw new IOException("duplicate transport supply member"); }
        int shared = in.readInt(), cargo = in.readInt(); var transport = switch (in.readUnsignedByte()) { case 1 -> ExpeditionProvisioning.Transport.WALKING; case 2 -> ExpeditionProvisioning.Transport.PACK_ANIMAL;
            default -> throw new IOException("unknown provisioning transport"); };
        var refusal = switch (in.readUnsignedByte()) { case 1 -> ExpeditionProvisioning.Refusal.NONE; case 2 -> ExpeditionProvisioning.Refusal.FOOD_STOCK; case 3 -> ExpeditionProvisioning.Refusal.NO_TRANSPORT;
            case 4 -> ExpeditionProvisioning.Refusal.CAPACITY; default -> throw new IOException("unknown provisioning refusal"); };
        return new ExpeditionProvisioning.Plan(food, duration, members, shared, cargo, transport, refusal);
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("transport payload bound"); return bytes.toByteArray(); }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot encode transport", invalid); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("transport payload bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported transport schema; create a fresh world");
            var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing transport bytes"); return value;
        } catch (IOException invalid) { throw new IllegalArgumentException("cannot decode transport", invalid); }
    }
}
