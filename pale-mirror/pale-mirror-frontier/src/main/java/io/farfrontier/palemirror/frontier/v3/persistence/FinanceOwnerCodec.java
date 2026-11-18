package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Current finance owner grammar; reuses the existing ledger's monetary format. */
public final class FinanceOwnerCodec {
    private static final int FORMAT = 3, MAX_BYTES = 16 * 1024 * 1024;
    private FinanceOwnerCodec() { }
    public static byte[] event(FinanceChange value) { return write(out -> change(out, value)); }
    public static FinanceChange event(byte[] bytes) { return read(bytes, FinanceOwnerCodec::change); }
    public static void change(DataOutputStream out, FinanceChange value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.target()); ResidentAuthorityCodec.operation(out, value.operation()); var hold = value.reservation();
        CombatWire.id(out, hold.id()); CombatWire.id(out, hold.payerId()); CombatWire.id(out, hold.payeeId()); CombatWire.id(out, hold.reasonId()); out.writeLong(hold.amount().raw());
        if (value instanceof FinanceChange.Settle settle) out.writeLong(settle.paid().raw());
    }
    public static FinanceChange change(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); var operation = ResidentAuthorityCodec.operation(in);
        var hold = new FinancialReservation(CombatWire.id(in), CombatWire.id(in), CombatWire.id(in), CombatWire.id(in), new FixedScalar(in.readLong()));
        return switch (operation.kind()) {
            case FINANCE_HOLD -> new FinanceChange.Hold(owner, operation, hold);
            case FINANCE_SETTLE -> new FinanceChange.Settle(owner, operation, hold, new FixedScalar(in.readLong()));
            case FINANCE_CANCEL -> new FinanceChange.Cancel(owner, operation, hold);
            default -> throw new IOException("operation is not a financial command");
        };
    }
    public static byte[] snapshot(FinanceOwnerState value) {
        return write(out -> {
            ResidentAuthorityCodec.owner(out, value.owner()); out.writeLong(value.revision()); FrontierWorldStateCodec.writeEconomicLedger(out, value.ledger());
            out.writeInt(value.receipts().size());
            for (var entry : value.receipts().values().stream().sorted(Comparator.comparingInt((FinanceChange c) -> c.operation().producer().kind().wireTag()).thenComparing(c -> c.operation().producer().subject())).toList()) change(out, entry);
        });
    }
    public static FinanceOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); var ledger = FrontierWorldStateCodec.readEconomicLedger(in, true);
            var receipts = new HashMap<CanonicalOwnerId, FinanceChange>(); int n = UnitGroupStateCodec.count(in, 2 * SimulationCapacity.MAX_SETTLEMENTS);
            for (int i = 0; i < n; i++) { var change = change(in); if (receipts.putIfAbsent(change.operation().producer(), change) != null) throw new IOException("duplicate finance consumer"); }
            return new FinanceOwnerState(owner, revision, ledger, receipts);
        });
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("finance payload bound"); return bytes.toByteArray(); }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot encode finance", invalid); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("finance payload bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported finance schema; create a fresh world");
            var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing finance bytes"); return value;
        } catch (IOException invalid) { throw new IllegalArgumentException("cannot decode finance", invalid); }
    }
}
