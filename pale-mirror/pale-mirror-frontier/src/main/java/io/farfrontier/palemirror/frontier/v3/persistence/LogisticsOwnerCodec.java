package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.CombatWire.*;

/** Bounded current-schema deliveries; physical custody is never copied here. Trips with several
 * deliveries use a format of their own, so that worlds without them keep their bytes. */
public final class LogisticsOwnerCodec {
    private static final int FORMAT = 4, TRIPS = 5, MAX_BYTES = 4 * 1024 * 1024;
    private LogisticsOwnerCodec() { }
    public static byte[] snapshot(LogisticsOwnerState value) { return write(value, out -> state(out, value)); }
    public static LogisticsOwnerState snapshot(byte[] bytes) { return read(bytes, LogisticsOwnerCodec::state); }
    public static byte[] event(LogisticsOwnerState.Changed value) { return write(value.next(), out -> { out.writeLong(value.predecessor()); state(out, value.next()); }); }
    public static LogisticsOwnerState.Changed event(byte[] bytes) { return read(bytes, (in, trips) -> new LogisticsOwnerState.Changed(in.readLong(), state(in, trips))); }
    private static void state(DataOutputStream out, LogisticsOwnerState s) throws IOException {
        ResidentAuthorityCodec.owner(out, s.owner()); out.writeLong(s.revision()); out.writeInt(s.residents().size());
        for (var actor : s.residents().stream().sorted().toList()) id(out, actor);
        out.writeInt(s.jobs().size()); boolean trips = trips(s); for (var job : new TreeMap<>(s.jobs()).values()) job(out, job, trips);
        out.writeBoolean(s.stock().isPresent()); if (s.stock().isPresent()) ResourceStockCodec.change(out, s.stock().orElseThrow()); out.writeLong(s.sequence());
    }
    private static boolean trips(LogisticsOwnerState s) { return s.jobs().values().stream().anyMatch(job -> !job.others().isEmpty()); }
    private static LogisticsOwnerState state(DataInputStream in, boolean trips) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); var members = new HashSet<SubjectId>();
        int n = count(in); for (int i = 0; i < n; i++) if (!members.add(id(in))) throw new IOException("duplicate logistics member");
        var jobs = new HashMap<SubjectId, LogisticsJob>(); n = count(in);
        for (int i = 0; i < n; i++) { var job = job(in, trips); if (jobs.putIfAbsent(job.actor(), job) != null) throw new IOException("duplicate courier job"); }
        var stock = in.readBoolean() ? Optional.of(ResourceStockCodec.change(in, 0)) : Optional.<ResourceStockChange>empty();
        return new LogisticsOwnerState(owner, revision, members, jobs, stock, in.readLong());
    }
    private static void job(DataOutputStream out, LogisticsJob job, boolean trips) throws IOException {
        ResidentAuthorityCodec.change(out, job.admission()); ResidentAuthorityCodec.owner(out, job.requester()); id(out, job.request());
        cargo(out, job.cargo());
        out.writeByte(job.phase().tag()); FrontierValueCodec.writePosition(out, job.returnTo().support());
        out.writeBoolean(job.release().isPresent()); if (job.release().isPresent()) ResidentAuthorityCodec.change(out, job.release().orElseThrow()); out.writeLong(job.transition());
        out.writeBoolean(job.economicUse().isPresent()); if (job.economicUse().isPresent()) SettlementProductionPlanCodec.use(out, job.economicUse().orElseThrow());
        OwnerIntentCodec.obligation(out, job.obligation());
        if (!trips) return;
        out.writeByte(job.others().size());
        for (var other : job.others()) {
            ResidentAuthorityCodec.owner(out, other.requester()); id(out, other.request()); cargo(out, other.cargo()); out.writeBoolean(other.loaded());
            out.writeBoolean(other.economicUse().isPresent()); if (other.economicUse().isPresent()) SettlementProductionPlanCodec.use(out, other.economicUse().orElseThrow());
            OwnerIntentCodec.obligation(out, other.obligation());
        }
    }
    private static void cargo(DataOutputStream out, LogisticsJob.Cargo cargo) throws IOException {
        switch (cargo) {
            case LogisticsJob.Materials material -> {
                var trip = material.trip();
                int form = trip.following().isPresent() ? 3 : trip.gathered().isEmpty() ? 1 : 4;
                out.writeByte(form);
                ResourceItemOrderCodec.write(out, trip.take());
                ResourceItemOrderCodec.write(out, trip.place());
                if (form == 3) ResourceItemOrderCodec.write(out, trip.following().orElseThrow());
                if (form == 4) {
                    out.writeInt(trip.gathered().size());
                    for (var entry : new TreeMap<>(trip.gathered()).entrySet()) {
                        id(out, entry.getKey());
                        out.writeInt(entry.getValue());
                    }
                }
            }
            case LogisticsJob.Equipment item -> {
                out.writeByte(2); ResidentAuthorityCodec.owner(out, item.item()); ShipmentStateCodec.endpoint(out, item.pickup()); ShipmentStateCodec.endpoint(out, item.receiving());
                out.writeBoolean(item.reservation().isPresent()); if (item.reservation().isPresent()) ExactEquipmentCodec.change(out, item.reservation().orElseThrow());
                out.writeBoolean(item.pending().isPresent()); if (item.pending().isPresent()) ExactEquipmentCodec.change(out, item.pending().orElseThrow());
            }
        }
    }
    private static LogisticsJob job(DataInputStream in, boolean trips) throws IOException {
        if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("courier lacks activity admission");
        var requester = ResidentAuthorityCodec.owner(in); var request = id(in); var cargo = cargo(in);
        var phase = LogisticsJob.Phase.require(in.readUnsignedByte()); var returnTo = new SurfaceAnchor(FrontierValueCodec.readPosition(in));
        var release = Optional.<ResidentAuthorityChange.Release>empty();
        if (in.readBoolean()) {
            if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Release value)) throw new IOException("courier lacks activity release"); release = Optional.of(value);
        }
        long transition = in.readLong();
        var use = in.readBoolean() ? Optional.of(SettlementProductionPlanCodec.use(in)) : Optional.<EconomicResourceUse>empty();
        var obligation = OwnerIntentCodec.obligation(in);
        var others = new ArrayList<LogisticsJob.Delivery>();
        for (int left = trips ? in.readUnsignedByte() : 0; left > 0; left--)
            others.add(new LogisticsJob.Delivery(ResidentAuthorityCodec.owner(in), id(in), cargo(in), in.readBoolean(),
                    in.readBoolean() ? Optional.of(SettlementProductionPlanCodec.use(in)) : Optional.empty(), OwnerIntentCodec.obligation(in)));
        return new LogisticsJob(admission, requester, request, cargo, phase, returnTo, release, transition,
                use, obligation, others);
    }
    private static LogisticsJob.Cargo cargo(DataInputStream in) throws IOException {
        int form = in.readUnsignedByte();
        return switch (form) {
            case 1, 3, 4 -> {
                if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder take) || !(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder place))
                    throw new IOException("courier lost its fixed container ports");
                Optional<ActorContainerItemOrder> following = Optional.empty();
                if (form == 3) {
                    if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder next))
                        throw new IOException("courier lost its second pickup port");
                    following = Optional.of(next);
                }
                var gathered = new TreeMap<SubjectId, Integer>();
                if (form == 4) {
                    int size = UnitGroupStateCodec.count(in, 64);
                    for (int i = 0; i < size; i++)
                        if (gathered.putIfAbsent(id(in), in.readInt()) != null) throw new IOException("duplicate gathered lot");
                }
                yield new LogisticsJob.Materials(new CargoTrip(take, place, following, gathered));
            }
            case 2 -> {
                var item = ResidentAuthorityCodec.owner(in); var pickup = ShipmentStateCodec.endpoint(in); var receiving = ShipmentStateCodec.endpoint(in);
                var reserve = Optional.<ExactEquipmentChange.Reserve>empty();
                if (in.readBoolean()) {
                    if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Reserve value)) throw new IOException("courier lost exact reservation");
                    reserve = Optional.of(value);
                }
                var pending = in.readBoolean() ? Optional.of(ExactEquipmentCodec.change(in)) : Optional.<ExactEquipmentChange>empty();
                yield new LogisticsJob.Equipment(item, pickup, receiving, reserve, pending);
            }
            default -> throw new IOException("unknown cargo kind");
        };
    }
    private static int count(DataInputStream in) throws IOException { return UnitGroupStateCodec.count(in, SimulationCapacity.MAX_RESIDENTS); }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in, boolean trips) throws IOException; }
    private static byte[] write(LogisticsOwnerState owner, Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(trips(owner) ? TRIPS : FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("logistics payload bound"); return bytes.toByteArray(); }
        catch (IOException invalid) { throw new IllegalArgumentException("cannot encode logistics", invalid); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("logistics payload bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int format = in.readUnsignedByte();
            if (format != FORMAT && format != TRIPS) throw new IOException("unsupported logistics schema; create a fresh world");
            var value = reader.read(in, format == TRIPS); if (in.available() != 0) throw new IOException("trailing logistics bytes"); return value;
        } catch (IOException invalid) { throw new IllegalArgumentException("cannot decode logistics", invalid); }
    }
}
