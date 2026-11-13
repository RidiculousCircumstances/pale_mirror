package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.Optional;

/** Local mechanical history uses the existing shared combat and exact-item wire formats. */
public final class OwnedCombatCodec {
    private static final int FORMAT = 5, MAX_BYTES = 1024 * 1024;
    private OwnedCombatCodec() { }
    public static byte[] event(OwnedCombatEvent event) {
        return write(out -> {
            out.writeByte(FORMAT);
            switch (event) {
                case OwnedCombatEvent.Prepared prepared -> { out.writeByte(1); ExactEquipmentCodec.change(out, prepared.request()); out.writeLong(prepared.expectedRevision()); }
                case OwnedCombatEvent.CoordinationRequested value -> {
                    out.writeByte(4); ExactEquipmentCodec.change(out, value.request()); out.writeLong(value.expectedRevision()); OwnedEncounterCodec.key(out, value.key());
                }
                case OwnedCombatEvent.Coordinated value -> { out.writeByte(5); ExactEquipmentCodec.change(out, value.request()); }
                case OwnedCombatEvent.Closed closed -> { out.writeByte(2); ExactEquipmentCodec.change(out, closed.receipt()); out.writeLong(closed.tick()); }
                case OwnedCombatEvent.Refused refused -> { out.writeByte(3); ExactEquipmentCodec.change(out, refused.request()); out.writeLong(refused.tick()); }
                case OwnedCombatEvent.RangedPrepared value -> { out.writeByte(6); ExactEquipmentCodec.change(out, value.request()); out.writeLong(value.expectedRevision()); RangedWire.stance(out, value.sight()); }
                case OwnedCombatEvent.RangedPhase value -> { out.writeByte(7); ExactEquipmentCodec.change(out, value.request()); phase(out, value.phase()); }
                case OwnedCombatEvent.RangedObserved value -> { out.writeByte(8); ExactEquipmentCodec.change(out, value.observed()); }
                case OwnedCombatEvent.RangedClosed value -> { out.writeByte(9); completion(out, value.completion()); }
                case OwnedCombatEvent.RangedRefused value -> { out.writeByte(10); ExactEquipmentCodec.change(out, value.request()); }
                case OwnedCombatEvent.RangedNativeClosed value -> { out.writeByte(11); ExactEquipmentCodec.change(out, value.observed()); }
            }
        });
    }
    public static OwnedCombatEvent event(byte[] bytes) {
        return read(bytes, in -> {
            format(in);
            return switch (in.readUnsignedByte()) {
                case 1 -> new OwnedCombatEvent.Prepared(prepared(in), in.readLong());
                case 2 -> new OwnedCombatEvent.Closed(closed(in), in.readLong());
                case 3 -> new OwnedCombatEvent.Refused(prepared(in), in.readLong());
                case 4 -> new OwnedCombatEvent.CoordinationRequested(prepared(in), in.readLong(), OwnedEncounterCodec.key(in));
                case 5 -> new OwnedCombatEvent.Coordinated(prepared(in));
                case 6 -> new OwnedCombatEvent.RangedPrepared(ranged(in), in.readLong(), RangedWire.stance(in));
                case 7 -> new OwnedCombatEvent.RangedPhase(ranged(in), phase(in));
                case 8 -> new OwnedCombatEvent.RangedObserved(rangedObserved(in));
                case 9 -> new OwnedCombatEvent.RangedClosed(completion(in));
                case 10 -> new OwnedCombatEvent.RangedRefused(ranged(in));
                case 11 -> new OwnedCombatEvent.RangedNativeClosed(rangedObserved(in));
                default -> throw new IOException("unknown local combat event");
            };
        });
    }
    public static byte[] snapshot(OwnedCombatState state) {
        return write(out -> {
            out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision()); out.writeLong(state.lastAttempt()); out.writeLong(state.atTick());
            CombatStateCodec.write(out, state.mechanics()); out.writeBoolean(state.pending().isPresent());
            if (state.pending().isPresent()) ExactEquipmentCodec.change(out, state.pending().orElseThrow());
            out.writeBoolean(state.lastClosed().isPresent());
            if (state.lastClosed().isPresent()) ExactEquipmentCodec.change(out, state.lastClosed().orElseThrow());
            out.writeBoolean(state.coordination().isPresent()); if (state.coordination().isPresent()) OwnedEncounterCodec.key(out, state.coordination().orElseThrow());
            out.writeBoolean(state.ranged().pending().isPresent());
            if (state.ranged().pending().isPresent()) {
                var pending = state.ranged().pending().orElseThrow(); ExactEquipmentCodec.change(out, pending.request()); phase(out, pending.phase());
                out.writeBoolean(pending.observed().isPresent()); if (pending.observed().isPresent()) ExactEquipmentCodec.change(out, pending.observed().orElseThrow());
                out.writeBoolean(pending.nativeClosed());
            }
            out.writeBoolean(state.ranged().lastClosed().isPresent()); if (state.ranged().lastClosed().isPresent()) completion(out, state.ranged().lastClosed().orElseThrow());
        });
    }
    public static OwnedCombatState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            format(in); var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(), lastAttempt = in.readLong(), tick = in.readLong();
            var mechanics = CombatStateCodec.read(in); var pending = in.readBoolean() ? Optional.of(prepared(in)) : Optional.<MeleeEquipmentUse.Prepared>empty();
            var closed = in.readBoolean() ? Optional.of(closed(in)) : Optional.<MeleeEquipmentUse.Closed>empty();
            var coordination = in.readBoolean() ? Optional.of(OwnedEncounterCodec.key(in)) : Optional.<io.farfrontier.palemirror.frontier.v3.model.combat.CombatEngagement.Key>empty();
            Optional<OwnedRangedCombat.Pending> shot = Optional.empty();
            if (in.readBoolean()) {
                var request = ranged(in); var phase = phase(in);
                var observed = in.readBoolean() ? Optional.of(rangedObserved(in)) : Optional.<RangedEquipmentUse.Observed>empty();
                shot = Optional.of(new OwnedRangedCombat.Pending(request, phase, observed, in.readBoolean()));
            }
            var shotClosed = in.readBoolean() ? Optional.of(completion(in)) : Optional.<OwnedRangedCombat.Completion>empty();
            return new OwnedCombatState(owner, revision, lastAttempt, tick, mechanics, pending, closed, coordination, new OwnedRangedCombat.State(shot, shotClosed));
        });
    }
    private static MeleeEquipmentUse.Prepared prepared(DataInputStream in) throws IOException {
        if (ExactEquipmentCodec.change(in) instanceof MeleeEquipmentUse.Prepared request) return request;
        throw new IOException("combat event lacks its exact melee use intention");
    }
    private static MeleeEquipmentUse.Closed closed(DataInputStream in) throws IOException {
        if (ExactEquipmentCodec.change(in) instanceof MeleeEquipmentUse.Closed result) return result;
        throw new IOException("combat event lacks its exact resolved native closure");
    }
    private static RangedEquipmentUse.Prepared ranged(DataInputStream in) throws IOException {
        if (ExactEquipmentCodec.change(in) instanceof RangedEquipmentUse.Prepared request) return request;
        throw new IOException("combat event lacks its ranged participants");
    }
    private static RangedEquipmentUse.Observed rangedObserved(DataInputStream in) throws IOException {
        if (ExactEquipmentCodec.change(in) instanceof RangedEquipmentUse.Observed observed) return observed;
        throw new IOException("combat event lacks its shared ranged outcome");
    }
    private static void phase(DataOutputStream out, OwnedRangedCombat.Phase phase) throws IOException {
        out.writeByte(switch (phase) { case AMMUNITION -> 1; case WEAPON -> 2; case READY -> 3; case WEAPON_REFUSED -> 4; });
    }
    private static OwnedRangedCombat.Phase phase(DataInputStream in) throws IOException {
        return switch (in.readUnsignedByte()) { case 1 -> OwnedRangedCombat.Phase.AMMUNITION; case 2 -> OwnedRangedCombat.Phase.WEAPON;
            case 3 -> OwnedRangedCombat.Phase.READY; case 4 -> OwnedRangedCombat.Phase.WEAPON_REFUSED; default -> throw new IOException("unknown ranged preparation phase"); };
    }
    private static void completion(DataOutputStream out, OwnedRangedCombat.Completion value) throws IOException {
        ExactEquipmentCodec.change(out, value.observed()); ExactEquipmentCodec.resource(out, value.ammunition());
        out.writeBoolean(value.weapon().isPresent()); if (value.weapon().isPresent()) ExactEquipmentCodec.change(out, value.weapon().orElseThrow());
    }
    private static OwnedRangedCombat.Completion completion(DataInputStream in) throws IOException {
        var observed = rangedObserved(in);
        if (!(ExactEquipmentCodec.resource(in) instanceof ResourceStockChange.Closed ammunition)) throw new IOException("ranged completion lost its stock closure");
        Optional<RangedEquipmentUse.Closed> weapon = Optional.empty();
        if (in.readBoolean()) {
            if (!(ExactEquipmentCodec.change(in) instanceof RangedEquipmentUse.Closed value)) throw new IOException("ranged completion lost its weapon closure");
            weapon = Optional.of(value);
        }
        return new OwnedRangedCombat.Completion(observed, ammunition, weapon);
    }
    private static void format(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported local combat format; create a new world");
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("local combat retention bound");
            return bytes.toByteArray();
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("local combat retention bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing local combat data"); return value;
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
}
