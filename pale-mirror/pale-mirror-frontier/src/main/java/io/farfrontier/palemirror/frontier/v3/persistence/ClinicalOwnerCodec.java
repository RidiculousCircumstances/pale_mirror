package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.CombatWire.*;

/** Current clinical checkpoint. No global-world/legacy clinical engine is retained. */
public final class ClinicalOwnerCodec {
    private static final int FORMAT = 1, MAX_BYTES = 4 * 1024 * 1024;
    private ClinicalOwnerCodec() { }
    public static byte[] snapshot(ClinicalOwnerState value) { return write(out -> state(out, value)); }
    public static ClinicalOwnerState snapshot(byte[] bytes) { return read(bytes, ClinicalOwnerCodec::state); }
    public static byte[] event(ClinicalOwnerState.Changed value) { return write(out -> { out.writeLong(value.predecessor()); state(out, value.next()); }); }
    public static ClinicalOwnerState.Changed event(byte[] bytes) { return read(bytes, in -> new ClinicalOwnerState.Changed(in.readLong(), state(in))); }
    private static void state(DataOutputStream out, ClinicalOwnerState s) throws IOException {
        ResidentAuthorityCodec.owner(out, s.owner()); out.writeLong(s.revision()); out.writeInt(s.residents().size());
        for (var actor : s.residents().stream().sorted().toList()) id(out, actor);
        out.writeInt(s.wounds().size()); for (var wound : new TreeMap<>(s.wounds()).values()) ClinicalStateCodec.wound(out, wound);
        out.writeInt(s.recovery().size()); for (var entry : new TreeMap<>(s.recovery()).entrySet()) { id(out, entry.getKey()); VitalityRecoveryCodec.readWrite(out, entry.getValue()); }
        out.writeBoolean(s.session().isPresent()); if (s.session().isPresent()) session(out, s.session().orElseThrow());
        out.writeLong(s.sequence()); out.writeLong(s.nextReview()); out.writeLong(s.dressings());
    }
    private static ClinicalOwnerState state(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); var members = new HashSet<SubjectId>();
        int n = count(in); for (int i = 0; i < n; i++) if (!members.add(id(in))) throw new IOException("duplicate clinical member");
        var wounds = new HashMap<SubjectId, ClinicalWound>(); n = count(in);
        for (int i = 0; i < n; i++) { var wound = ClinicalStateCodec.wound(in); if (wounds.putIfAbsent(wound.actor(), wound) != null) throw new IOException("duplicate wound"); }
        var recovery = new HashMap<SubjectId, VitalityRecovery>(); n = count(in);
        for (int i = 0; i < n; i++) if (recovery.putIfAbsent(id(in), VitalityRecoveryCodec.readWrite(in)) != null) throw new IOException("duplicate recovery");
        var session = in.readBoolean() ? Optional.of(session(in)) : Optional.<ClinicalOwnerState.Session>empty();
        return new ClinicalOwnerState(owner, revision, members, wounds, recovery, session, in.readLong(), in.readLong(), in.readLong());
    }
    private static void session(DataOutputStream out, ClinicalOwnerState.Session s) throws IOException {
        id(out, s.id()); out.writeInt(s.participants().size());
        for (var person : new TreeMap<>(s.participants()).values()) {
            out.writeByte(person.role().wireTag()); ResidentAuthorityCodec.change(out, person.admission());
            FrontierWorldStateCodec.writePosition(out, person.station().support()); FrontierWorldStateCodec.writePosition(out, person.returnTo().support());
            out.writeBoolean(person.release().isPresent()); if (person.release().isPresent()) ResidentAuthorityCodec.change(out, person.release().orElseThrow());
        }
        id(out, s.patient()); id(out, s.carer()); out.writeByte(s.phase().wireTag()); out.writeBoolean(s.supply().isPresent());
        if (s.supply().isPresent()) ResourceItemOrderCodec.write(out, s.supply().orElseThrow());
        id(out, s.account()); ShipmentStateCodec.lots(out, s.lots()); out.writeBoolean(s.stock().isPresent());
        if (s.stock().isPresent()) ResourceStockCodec.change(out, s.stock().orElseThrow().request());
        WorkStateCodec.writeProgress(out, Optional.of(s.work())); out.writeLong(s.harmRevision()); out.writeLong(s.changedAt());
    }
    private static ClinicalOwnerState.Session session(DataInputStream in) throws IOException {
        var identity = id(in); int size = UnitGroupStateCodec.count(in, 2); var participants = new HashMap<SubjectId, ClinicalOwnerState.Participant>();
        for (int i = 0; i < size; i++) {
            var role = ClinicalOwnerState.Role.require(in.readUnsignedByte());
            if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("clinical participant requires admission");
            var station = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)); var returning = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in));
            Optional<ResidentAuthorityChange> release = Optional.empty();
            if (in.readBoolean()) {
                var value = ResidentAuthorityCodec.change(in);
                if (!(value instanceof ResidentAuthorityChange.Release || value instanceof ResidentAuthorityChange.Retire)) throw new IOException("clinical release has wrong operation kind");
                release = Optional.of(value);
            }
            var participant = new ClinicalOwnerState.Participant(role, admission, station, returning, release);
            if (participants.putIfAbsent(participant.actor(), participant) != null) throw new IOException("duplicate clinical participant");
        }
        var patient = id(in); var carer = id(in); var phase = ClinicalOwnerState.Phase.require(in.readUnsignedByte());
        Optional<ActorContainerItemOrder> order = Optional.empty();
        if (in.readBoolean()) {
            if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder value)) throw new IOException("clinical supply has wrong order kind");
            order = Optional.of(value);
        }
        var account = id(in); var lots = ShipmentStateCodec.lots(in);
        var stock = in.readBoolean() ? Optional.of(new ClinicalOwnerState.Stock(ResourceStockCodec.change(in, 0))) : Optional.<ClinicalOwnerState.Stock>empty();
        return new ClinicalOwnerState.Session(identity, participants, patient, carer, phase, order, account, lots, stock,
                WorkStateCodec.readProgress(in).orElseThrow(), in.readLong(), in.readLong());
    }
    private static int count(DataInputStream in) throws IOException { return UnitGroupStateCodec.count(in, SimulationCapacity.MAX_RESIDENTS); }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("clinical checkpoint bound"); return bytes.toByteArray();
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("clinical checkpoint bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported clinical checkpoint; create a fresh world");
            var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing clinical checkpoint data"); return value;
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
}
