package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.CombatWire.*;

/** Current trade process only; inventory and money remain in their own codecs. */
public final class TradeOwnerCodec {
    private static final int FORMAT = 11, MAX_BYTES = 4 * 1024 * 1024;
    private TradeOwnerCodec() { }
    public static byte[] snapshot(TradeOwnerState value) { return write(out -> state(out, value)); }
    public static TradeOwnerState snapshot(byte[] bytes) { return read(bytes, TradeOwnerCodec::state); }
    public static byte[] event(TradeOwnerState.Changed value) { return write(out -> { out.writeLong(value.predecessor()); state(out, value.next()); }); }
    public static TradeOwnerState.Changed event(byte[] bytes) { return read(bytes, in -> new TradeOwnerState.Changed(in.readLong(), state(in))); }
    private static void party(DataOutputStream out, GoodsTradeParty value) throws IOException { id(out, value.id()); out.writeByte(FrontierWireTags.tag(value.kind())); }
    private static GoodsTradeParty party(DataInputStream in) throws IOException { return new GoodsTradeParty(id(in), FrontierWireTags.require(EconomicOwnerKind.class, in.readUnsignedByte())); }
    public static void agreement(DataOutputStream out, TradeAgreement value) throws IOException {
        id(out, value.id()); ResidentAuthorityCodec.owner(out, value.buyer()); party(out, value.buyingParty()); ResidentAuthorityCodec.owner(out, value.seller()); party(out, value.sellingParty());
        out.writeUTF(value.item()); out.writeInt(value.quantity()); out.writeLong(value.unitPrice().raw()); out.writeLong(value.transportCost().raw());
        out.writeLong(value.sequence()); out.writeLong(value.quotedAt()); out.writeLong(value.expiresAt());
        switch (value.delivery()) {
            case TradeAgreement.Courier ignored -> out.writeByte(1);
            case TradeAgreement.Provisions supplies -> {
                out.writeByte(3); id(out, supplies.mission()); id(out, supplies.parcel()); id(out, supplies.recipient()); ActorItemSlotCodec.write(out, supplies.pocket());
            }
            case TradeAgreement.Group group -> {
                out.writeByte(group.deliveryTicks().isPresent() ? 4 : 2); ResidentAuthorityCodec.owner(out, group.owner()); id(out, group.mission()); out.writeInt(group.parcels().size());
                for (var parcel : group.parcels()) id(out, parcel);
                if (group.deliveryTicks().isPresent()) out.writeLong(group.deliveryTicks().getAsLong());
            }
        }
    }
    public static TradeAgreement agreement(DataInputStream in) throws IOException {
        var id = id(in); var buyer = ResidentAuthorityCodec.owner(in); var buying = party(in); var seller = ResidentAuthorityCodec.owner(in); var selling = party(in);
        String item = in.readUTF(); int quantity = in.readInt(); var price = new FixedScalar(in.readLong()); var transport = new FixedScalar(in.readLong());
        long sequence = in.readLong(), quoted = in.readLong(), expires = in.readLong();
        int deliveryTag = in.readUnsignedByte();
        var delivery = switch (deliveryTag) {
            case 1 -> TradeAgreement.Courier.INSTANCE;
            case 2, 4 -> {
                var owner = ResidentAuthorityCodec.owner(in); var mission = id(in); int n = UnitGroupStateCodec.count(in, ResourceCargoState.MAX_PARCELS); var parcels = new ArrayList<SubjectId>();
                for (int i = 0; i < n; i++) parcels.add(id(in));
                yield new TradeAgreement.Group(owner, mission, parcels, deliveryTag == 4 ? OptionalLong.of(in.readLong()) : OptionalLong.empty());
            }
            case 3 -> { var mission = id(in); var parcel = id(in); var recipient = id(in); var slot = ActorItemSlotCodec.read(in);
                if (!(slot instanceof ActorItemSlot.Pocket pocket)) throw new IOException("provisions delivery lost its explicit personal pocket");
                yield new TradeAgreement.Provisions(mission, parcel, recipient, pocket); }
            default -> throw new IOException("unknown trade delivery declaration");
        };
        return new TradeAgreement(id, buyer, buying, seller, selling, item, quantity, price, transport, sequence, quoted, expires, delivery);
    }
    public static void sale(DataOutputStream out, TradeSaleChange value) throws IOException { agreement(out, value.agreement()); out.writeByte(value.action().tag()); out.writeLong(value.atTick()); }
    public static TradeSaleChange sale(DataInputStream in) throws IOException { return new TradeSaleChange(agreement(in), TradeSaleChange.Action.require(in.readUnsignedByte()), in.readLong()); }
    private static void state(DataOutputStream out, TradeOwnerState s) throws IOException {
        ResidentAuthorityCodec.owner(out, s.owner()); out.writeLong(s.revision()); out.writeInt(s.residents().size());
        for (var actor : s.residents().stream().sorted().toList()) id(out, actor);
        GoodsParticipantStateCodec.write(out, new GoodsParticipantState(Map.of(s.participant().party().id(), s.participant())));
        out.writeInt(s.intents().size()); for (var intent : s.intents()) { out.writeUTF(intent.itemKind()); out.writeByte(intent.side().wireTag()); out.writeInt(intent.quantity()); out.writeLong(intent.limit().raw()); }
        out.writeLong(s.quoteExpires()); out.writeInt(s.sales().size());
        for (var value : s.sales().values().stream().sorted(Comparator.comparingInt((TradeSaleChange value) -> value.agreement().buyer().kind().wireTag())
                .thenComparing(value -> value.agreement().buyer().subject())).toList()) sale(out, value);
        out.writeBoolean(s.job().isPresent()); if (s.job().isPresent()) job(out, s.job().orElseThrow());
        out.writeBoolean(s.resource().isPresent()); if (s.resource().isPresent()) ResourceStockCodec.change(out, s.resource().orElseThrow());
        out.writeBoolean(s.money().isPresent()); if (s.money().isPresent()) FinanceOwnerCodec.change(out, s.money().orElseThrow());
        out.writeBoolean(s.counterparty().isPresent()); if (s.counterparty().isPresent()) sale(out, s.counterparty().orElseThrow()); out.writeLong(s.sequence());
        out.writeBoolean(s.group().isPresent()); if (s.group().isPresent()) grouped(out, s.group().orElseThrow());
        out.writeBoolean(s.exchange().isPresent()); if (s.exchange().isPresent()) exchange(out, s.exchange().orElseThrow());
    }
    private static TradeOwnerState state(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); var members = new HashSet<SubjectId>();
        int n = UnitGroupStateCodec.count(in, SimulationCapacity.MAX_RESIDENTS); for (int i = 0; i < n; i++) if (!members.add(id(in))) throw new IOException("duplicate trade member");
        var people = GoodsParticipantStateCodec.read(in); if (people.participants().size() != 1 || !people.participants().containsKey(owner.subject())) throw new IOException("trade participant declaration mismatch");
        var intents = new ArrayList<GoodsParticipantPolicy.Intent>(); n = UnitGroupStateCodec.count(in, 2 * GoodsTradeRules.MAX_COMMODITIES);
        for (int i = 0; i < n; i++) intents.add(new GoodsParticipantPolicy.Intent(in.readUTF(), GoodsTradeOrder.Side.fromWireTag(in.readUnsignedByte()), in.readInt(), new FixedScalar(in.readLong())));
        long expires = in.readLong(); var sales = new HashMap<CanonicalOwnerId, TradeSaleChange>(); n = UnitGroupStateCodec.count(in, 2 * SimulationCapacity.MAX_SETTLEMENTS);
        for (int i = 0; i < n; i++) { var value = sale(in); if (sales.putIfAbsent(value.agreement().buyer(), value) != null) throw new IOException("duplicate trade consent"); }
        var work = in.readBoolean() ? Optional.of(job(in)) : Optional.<TradeJob>empty();
        var stock = in.readBoolean() ? Optional.of(ResourceStockCodec.change(in, 0)) : Optional.<ResourceStockChange>empty();
        var money = in.readBoolean() ? Optional.of(FinanceOwnerCodec.change(in)) : Optional.<FinanceChange>empty();
        var peer = in.readBoolean() ? Optional.of(sale(in)) : Optional.<TradeSaleChange>empty();
        long sequence = in.readLong(); var group = in.readBoolean() ? Optional.of(grouped(in)) : Optional.<GroupTradeJob>empty();
        return new TradeOwnerState(owner, revision, members, people.participants().get(owner.subject()), intents, expires, sales, work, stock, money, peer, sequence, group, in.readBoolean() ? Optional.of(exchange(in)) : Optional.empty());
    }
    private static void exchange(DataOutputStream out, TradeExchangeIntent value) throws IOException {
        id(out, value.saleBuyer()); out.writeUTF(value.saleItem()); out.writeInt(value.saleQuantity());
        id(out, value.purchaseSeller()); out.writeUTF(value.purchaseItem()); out.writeInt(value.purchaseQuantity());
        out.writeLong(value.proposedAt()); out.writeLong(value.reviewBy()); out.writeLong(value.expectedPayment()); out.writeLong(value.expectedArrival());
        out.writeBoolean(value.sale().isPresent()); if (value.sale().isPresent()) id(out, value.sale().orElseThrow()); out.writeBoolean(value.settled());
        out.writeBoolean(value.purchase().isPresent()); if (value.purchase().isPresent()) id(out, value.purchase().orElseThrow());
        out.writeInt(value.received()); out.writeInt(value.purchaseReceived());
    }
    private static TradeExchangeIntent exchange(DataInputStream in) throws IOException {
        var buyer = id(in); String sold = in.readUTF(); int selling = in.readInt(); var seller = id(in); String item = in.readUTF(); int buying = in.readInt();
        long proposed = in.readLong(), review = in.readLong(), payment = in.readLong(), arrival = in.readLong();
        var sale = in.readBoolean() ? Optional.of(id(in)) : Optional.<SubjectId>empty(); boolean settled = in.readBoolean();
        var purchase = in.readBoolean() ? Optional.of(id(in)) : Optional.<SubjectId>empty();
        return new TradeExchangeIntent(buyer, sold, selling, seller, item, buying, proposed, review, payment, arrival, sale, settled, purchase, in.readInt(), in.readInt());
    }
    private static void grouped(DataOutputStream out, GroupTradeJob value) throws IOException {
        agreement(out, value.agreement()); TransportOwnerCodec.job(out, value.proposal()); out.writeByte(value.phase().tag());
        out.writeInt(value.acquired()); out.writeLong(value.sequence()); out.writeLong(value.transition());
    }
    private static GroupTradeJob grouped(DataInputStream in) throws IOException {
        return new GroupTradeJob(agreement(in), TransportOwnerCodec.job(in), GroupTradeJob.Phase.require(in.readUnsignedByte()), in.readInt(), in.readLong(), in.readLong());
    }
    private static void job(DataOutputStream out, TradeJob value) throws IOException {
        agreement(out, value.agreement()); ResidentAuthorityCodec.change(out, value.admission()); ResourceCargoCodec.permit(out, value.cargo()); ResourceItemOrderCodec.writeClaimed(out, value.take());
        out.writeBoolean(value.place().isPresent()); if (value.place().isPresent()) ResourceItemOrderCodec.writeClaimed(out, value.place().orElseThrow());
        FrontierValueCodec.writePosition(out, value.returnTo().support()); out.writeByte(value.phase().tag()); out.writeBoolean(value.release().isPresent());
        if (value.release().isPresent()) ResidentAuthorityCodec.change(out, value.release().orElseThrow()); out.writeBoolean(value.cancelled()); out.writeLong(value.sequence()); out.writeLong(value.transition());
    }
    private static ActorContainerItemOrder container(DataInputStream in) throws IOException {
        if (!(ResourceItemOrderCodec.readClaimed(in) instanceof ActorContainerItemOrder value)) throw new IOException("trade lost its declared container port"); return value;
    }
    private static TradeJob job(DataInputStream in) throws IOException {
        var agreement = agreement(in); if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("trade lacks admission");
        var cargo = ResourceCargoCodec.permit(in); var take = container(in); var place = in.readBoolean() ? Optional.of(container(in)) : Optional.<ActorContainerItemOrder>empty();
        var returnTo = new SurfaceAnchor(FrontierValueCodec.readPosition(in)); var phase = TradeJob.Phase.require(in.readUnsignedByte()); var release = Optional.<ResidentAuthorityChange>empty();
        if (in.readBoolean()) { var value = ResidentAuthorityCodec.change(in); if (!(value instanceof ResidentAuthorityChange.Release || value instanceof ResidentAuthorityChange.Retire)) throw new
            IOException("trade lacks release/retirement"); release = Optional.of(value); }
        return new TradeJob(agreement, admission, cargo, take, place, returnTo, phase, release, in.readBoolean(), in.readLong(), in.readLong());
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("trade payload bound"); return bytes.toByteArray(); }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot encode trade", invalid); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("trade payload bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported trade schema; create a fresh world");
            var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing trade bytes"); return value;
        } catch (IOException invalid) { throw new IllegalArgumentException("cannot decode trade", invalid); }
    }
}
