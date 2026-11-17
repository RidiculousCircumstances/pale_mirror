package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Independent station owner; reuses the existing machine and operation grammar. */
public final class ProductionStationOwnerCodec {
    private static final int FORMAT = 3, MAX_BYTES = 1024 * 1024;
    private ProductionStationOwnerCodec() { }
    public static byte[] event(ProductionStationOwnerState.Changed event) {
        return write(out -> { out.writeByte(FORMAT); out.writeLong(event.expectedRevision()); content(out, event.machine(), event.worker(), event.pending(), event.nextReviewTick(), event.supply()); });
    }
    public static ProductionStationOwnerState.Changed event(byte[] bytes) {
        return read(bytes, in -> { format(in); long revision = in.readLong(); var content = content(in);
            return new ProductionStationOwnerState.Changed(revision, content.machine(), content.worker(), content.pending(), content.next(), content.supply()); });
    }
    public static byte[] snapshot(ProductionStationOwnerState state) {
        return write(out -> { out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); CombatWire.id(out, state.home()); ProductionStationSpecCodec.write(out, state.station());
            out.writeLong(state.revision()); content(out, state.machine(), state.worker(), state.pending(), state.nextReviewTick(), state.supply()); });
    }
    public static ProductionStationOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> { format(in); var owner = ResidentAuthorityCodec.owner(in); var home = CombatWire.id(in); var station = ProductionStationSpecCodec.read(in);
            long revision = in.readLong(); var content = content(in); return new ProductionStationOwnerState(owner, home, station, revision, content.machine(), content.worker(), content.pending(), content.next(), content.supply()); });
    }
    private record Content(ProductionStations.Machine machine, Optional<ResidentAuthorityState.Grant> worker, Optional<ProductionStationOwnerState.Effect> pending, long next, Optional<StationSupplyOrder> supply) { }
    private static void content(DataOutputStream out, ProductionStations.Machine machine, Optional<ResidentAuthorityState.Grant> worker,
            Optional<ProductionStationOwnerState.Effect> pending, long next, Optional<StationSupplyOrder> supply) throws IOException {
        ProductionStationsCodec.write(out, new ProductionStations(Map.of(machine.stationId(), machine)));
        out.writeBoolean(worker.isPresent()); if (worker.isPresent()) ResidentAuthorityCodec.grant(out, worker.orElseThrow());
        out.writeBoolean(pending.isPresent());
        if (pending.isPresent()) {
            var effect = pending.orElseThrow(); CombatWire.uuid(out, effect.intent()); out.writeBoolean(effect.adopted()); out.writeBoolean(effect.cold().isPresent());
            if (effect.cold().isPresent()) StationStockCodec.cold(out, effect.cold().orElseThrow()); else StationStockCodec.hot(out, effect.hot().orElseThrow());
        }
        out.writeLong(next); out.writeBoolean(supply.isPresent());
        if (supply.isPresent()) supply(out, supply.orElseThrow());
    }
    private static Content content(DataInputStream in) throws IOException {
        var machines = ProductionStationsCodec.read(in).machines(); if (machines.size() != 1) throw new IOException("station owner requires one installed machine");
        var worker = in.readBoolean() ? Optional.of(ResidentAuthorityCodec.grant(in)) : Optional.<ResidentAuthorityState.Grant>empty();
        var pending = Optional.<ProductionStationOwnerState.Effect>empty();
        if (in.readBoolean()) {
            var intent = CombatWire.uuid(in); boolean adopted = in.readBoolean(); boolean cold = in.readBoolean();
            if (cold) { var value = StationStockCodec.cold(in); pending = Optional.of(new ProductionStationOwnerState.Effect(intent, value.use(), Optional.of(value), Optional.empty(), adopted)); }
            else { var value = StationStockCodec.hot(in); pending = Optional.of(new ProductionStationOwnerState.Effect(intent, value.use(), Optional.empty(), Optional.of(value), adopted)); }
        }
        long next = in.readLong();
        return new Content(machines.values().iterator().next(), worker, pending, next, in.readBoolean() ? Optional.of(supply(in)) : Optional.empty());
    }
    static void supply(DataOutputStream out, StationSupplyOrder order) throws IOException {
        ResidentAuthorityCodec.owner(out, order.producer()); out.writeLong(order.sequence()); out.writeUTF(order.recipe().value()); out.writeInt(order.batches());
        out.writeInt(order.materials().size());
        for (var entry : new TreeMap<>(order.materials()).entrySet()) { out.writeUTF(entry.getKey()); out.writeInt(entry.getValue()); }
        out.writeBoolean(order.maintenance().isPresent()); if (order.maintenance().isPresent()) ExactItemStateCodec.write(out, order.maintenance().orElseThrow());
        CombatWire.id(out, order.output());
    }
    static StationSupplyOrder supply(DataInputStream in) throws IOException {
        var producer = ResidentAuthorityCodec.owner(in); long sequence = in.readLong(); var recipe = new ProductionRecipe.Id(in.readUTF()); int batches = in.readInt();
        int size = in.readInt(); if (size < 1 || size > 10) throw new IOException("supply material bound"); var materials = new TreeMap<String, Integer>();
        for (int i = 0; i < size; i++) if (materials.put(in.readUTF(), in.readInt()) != null) throw new IOException("duplicate supply material");
        var maintenance = in.readBoolean() ? Optional.of(ExactItemStateCodec.read(in)) : Optional.<ExactItemStack>empty();
        return new StationSupplyOrder(producer, sequence, recipe, batches, materials, maintenance, CombatWire.id(in));
    }
    private interface Writer { void write(DataOutputStream out) throws IOException; }
    private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("station payload bound"); return bytes.toByteArray(); }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot encode station", invalid); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("station payload bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) { var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing station bytes"); return value; }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot decode station", invalid); }
    }
    private static void format(DataInputStream in) throws IOException { if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported station schema; create a fresh world"); }
}
