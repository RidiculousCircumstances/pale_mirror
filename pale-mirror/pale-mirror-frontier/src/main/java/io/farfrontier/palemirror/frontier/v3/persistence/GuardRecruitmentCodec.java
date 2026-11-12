package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Closed business events; no callback, ActorRef, route search or duplicate peer state is serialized. */
public final class GuardRecruitmentCodec {
    private static final int FORMAT = 6, MAX_BYTES = 64 * 1024 * 1024;
    private GuardRecruitmentCodec() { }
    public static byte[] event(GuardRecruitmentEvent event) {
        return write(out -> {
            out.writeByte(FORMAT);
            if (event instanceof GuardRecruitmentEvent.Opened opened) { out.writeByte(1); offer(out, opened.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Reserved reserved) { out.writeByte(2); ResidentAuthorityCodec.operation(out, reserved.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Rejected rejected) { out.writeByte(3); ResidentAuthorityCodec.operation(out, rejected.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Compensating compensating) { out.writeByte(4); ResidentAuthorityCodec.operation(out, compensating.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Released released) { out.writeByte(5); ResidentAuthorityCodec.operation(out, released.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Appointed appointed) {
                out.writeByte(6); ResidentAuthorityCodec.operation(out, appointed.offer()); ActorExecutionStateCodec.writeId(out, appointed.execution());
            } else if (event instanceof GuardRecruitmentEvent.EquipmentOpened opened) {
                out.writeByte(7); out.writeLong(opened.dutyRevision()); ExactEquipmentCodec.change(out, opened.request());
            } else if (event instanceof GuardRecruitmentEvent.EquipmentRefused refused) {
                out.writeByte(8); ExactEquipmentCodec.change(out, refused.request());
            } else if (event instanceof GuardRecruitmentEvent.EquipmentSettled settled) {
                out.writeByte(9); ExactEquipmentCodec.change(out, settled.closed());
            } else if (event instanceof GuardRecruitmentEvent.RetirementAdvanced advanced) {
                out.writeByte(10); out.writeUTF(advanced.duty().value()); retirement(out, advanced.expected()); phase(out, advanced.phase());
            } else if (event instanceof GuardRecruitmentEvent.Retired retired) {
                out.writeByte(11); out.writeUTF(retired.duty().value()); retirement(out, retired.expected());
            } else if (event instanceof GuardRecruitmentEvent.NativeObserved observed) {
                out.writeByte(12); nativeFact(out, observed.observation());
            } else if (event instanceof GuardRecruitmentEvent.Sighted sighted) {
                out.writeByte(13); CombatWire.actuation(out, sighted.observer()); CombatWire.target(out, sighted.target());
                FrontierWorldStateCodec.writePosition(out, sighted.position()); FrontierWorldStateCodec.writePosition(out, sighted.observerPosition()); out.writeLong(sighted.tick());
            } else if (event instanceof GuardRecruitmentEvent.MissionChanged changed) {
                out.writeByte(14); CombatWire.id(out, changed.duty()); out.writeLong(changed.expectedRevision()); GuardDutyCodec.mission(out, changed.mission());
                out.writeBoolean(changed.response().isPresent()); if (changed.response().isPresent()) SecurityStateCodec.response(out, changed.response().orElseThrow()); out.writeLong(changed.tick());
            } else if (event instanceof GuardRecruitmentEvent.Died died) {
                out.writeByte(15); CombatWire.id(out, died.duty()); ResidentAuthorityCodec.owner(out, died.death().target());
                ResidentAuthorityCodec.owner(out, died.death().publisher()); out.writeLong(died.death().sourceSequence());
                CombatWire.id(out, died.death().body().actorId()); out.writeLong(died.death().body().physicalEpoch()); ExactEquipmentCodec.change(out, died.equipment());
            } else if (event instanceof GuardRecruitmentEvent.StoredDeathOpened opened) {
                out.writeByte(16); CombatWire.id(out, opened.duty()); out.writeLong(opened.dutyRevision()); storedDeath(out, opened.waiting());
            } else if (event instanceof GuardRecruitmentEvent.StoredDeathFinished finished) {
                out.writeByte(17); CombatWire.id(out, finished.duty()); storedDeath(out, finished.waiting());
            } else throw new IllegalArgumentException("unsupported guard recruitment event");
        });
    }
    public static GuardRecruitmentEvent event(byte[] bytes) {
        return read(bytes, in -> {
            format(in); int tag = in.readUnsignedByte();
            if (tag == 16) return new GuardRecruitmentEvent.StoredDeathOpened(CombatWire.id(in), in.readLong(), storedDeath(in));
            if (tag == 17) return new GuardRecruitmentEvent.StoredDeathFinished(CombatWire.id(in), storedDeath(in));
            if (tag == 15) {
                var duty = CombatWire.id(in); var target = ResidentAuthorityCodec.owner(in); var publisher = ResidentAuthorityCodec.owner(in); long sequence = in.readLong();
                var body = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(CombatWire.id(in), in.readLong());
                if (!(ExactEquipmentCodec.change(in) instanceof EquipmentDeath.Closed equipment)) throw new IOException("guard death lost its exact equipment closure");
                return new GuardRecruitmentEvent.Died(duty, new ResidentDeathNotice(target, publisher, sequence, body), equipment);
            }
            if (tag == 12) return new GuardRecruitmentEvent.NativeObserved(nativeFact(in));
            if (tag == 13) return new GuardRecruitmentEvent.Sighted(CombatWire.actuation(in), CombatWire.target(in),
                    FrontierWorldStateCodec.readPosition(in), FrontierWorldStateCodec.readPosition(in), in.readLong());
            if (tag == 14) return new GuardRecruitmentEvent.MissionChanged(CombatWire.id(in), in.readLong(), GuardDutyCodec.mission(in),
                    in.readBoolean() ? Optional.of(SecurityStateCodec.response(in)) : Optional.empty(), in.readLong());
            if (tag == 1) return new GuardRecruitmentEvent.Opened(offer(in));
            if (tag == 7) return new GuardRecruitmentEvent.EquipmentOpened(in.readLong(), transfer(in));
            if (tag == 8) return new GuardRecruitmentEvent.EquipmentRefused(transfer(in));
            if (tag == 9) return new GuardRecruitmentEvent.EquipmentSettled(closed(in));
            if (tag == 10) return new GuardRecruitmentEvent.RetirementAdvanced(new SubjectId(in.readUTF()), retirement(in), phase(in));
            if (tag == 11) return new GuardRecruitmentEvent.Retired(new SubjectId(in.readUTF()), retirement(in));
            var offer = ResidentAuthorityCodec.operation(in);
            return switch (tag) {
                case 2 -> new GuardRecruitmentEvent.Reserved(offer);
                case 3 -> new GuardRecruitmentEvent.Rejected(offer);
                case 4 -> new GuardRecruitmentEvent.Compensating(offer);
                case 5 -> new GuardRecruitmentEvent.Released(offer);
                case 6 -> new GuardRecruitmentEvent.Appointed(offer, ActorExecutionStateCodec.readId(in));
                default -> throw new IOException("unknown guard recruitment event");
            };
        });
    }
    static void offer(DataOutputStream out, GuardRecruitmentOffer offer) throws IOException {
        ResidentAuthorityCodec.owner(out, offer.target()); ResidentAuthorityCodec.operation(out, offer.operation());
        FrontierWorldStateCodec.writeString(out, offer.duty().value()); ResidentAuthorityCodec.owner(out, offer.residentAuthority()); out.writeLong(offer.expectedGeneration());
        ResidentAuthorityCodec.owner(out, offer.equipmentOwner()); ExactItemStateCodec.write(out, offer.item()); out.writeLong(offer.equipmentRevision());
        ShipmentStateCodec.endpoint(out, offer.source()); out.writeByte(offer.method().wireTag()); out.writeInt(offer.desiredStaffing());
    }
    static GuardRecruitmentOffer offer(DataInputStream in) throws IOException {
        return new GuardRecruitmentOffer(ResidentAuthorityCodec.owner(in), ResidentAuthorityCodec.operation(in), new SubjectId(FrontierWorldStateCodec.readString(in)),
                ResidentAuthorityCodec.owner(in), in.readLong(), ResidentAuthorityCodec.owner(in), ExactItemStateCodec.read(in), in.readLong(),
                ShipmentStateCodec.endpoint(in), CombatMethod.require(in.readUnsignedByte()), in.readInt());
    }
    public static byte[] snapshot(GuardRecruitmentState state) {
        return write(out -> {
            out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); out.writeInt(state.policy().staffingLimit()); out.writeInt(state.policy().rangedPercent());
            out.writeLong(state.revision()); out.writeLong(state.acceptedOfferSequence()); out.writeLong(state.lastOperationSequence());
            out.writeInt(state.appointments().size());
            for (var appointment : state.appointments().values().stream().sorted(Comparator.comparing(value -> value.duty().id())).toList()) {
                GuardDutyCodec.write(out, appointment.duty()); ResidentAuthorityCodec.owner(out, appointment.equipmentOwner()); ResidentAuthorityCodec.operation(out, appointment.reservation());
                out.writeBoolean(appointment.equipmentTransfer().isPresent());
                if (appointment.equipmentTransfer().isPresent()) attempt(out, appointment.equipmentTransfer().orElseThrow());
                out.writeBoolean(appointment.lastEquipment().isPresent());
                if (appointment.lastEquipment().isPresent()) {
                    var done = appointment.lastEquipment().orElseThrow(); attempt(out, done.attempt());
                    out.writeByte(switch (done.result()) { case REFUSED -> 1; case PHYSICAL_CLOSED -> 2; });
                    if (done.closed().isPresent()) ExactEquipmentCodec.change(out, done.closed().orElseThrow());
                }
                out.writeBoolean(appointment.retirement().isPresent());
                if (appointment.retirement().isPresent()) retirement(out, appointment.retirement().orElseThrow());
                out.writeBoolean(appointment.storedDeath().isPresent()); if (appointment.storedDeath().isPresent()) storedDeath(out, appointment.storedDeath().orElseThrow());
            }
            out.writeBoolean(state.pending().isPresent());
            if (state.pending().isPresent()) {
                var pending = state.pending().orElseThrow(); offer(out, pending.offer()); ExactEquipmentCodec.change(out, pending.reserve());
                ResidentAuthorityCodec.change(out, pending.acquire()); ExactEquipmentCodec.change(out, pending.release());
                out.writeByte(switch (pending.phase()) { case RESERVING -> 1; case ACQUIRING -> 2; case RELEASING -> 3; });
            }
            out.writeBoolean(state.lastSettled().isPresent());
            if (state.lastSettled().isPresent()) { offer(out, state.lastSettled().orElseThrow().offer()); out.writeBoolean(state.lastSettled().orElseThrow().appointed()); }
            SecurityStateCodec.write(out, state.security()); out.writeBoolean(state.lastNative().isPresent());
            if (state.lastNative().isPresent()) nativeFact(out, state.lastNative().orElseThrow());
        });
    }
    public static GuardRecruitmentState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            format(in); var owner = ResidentAuthorityCodec.owner(in); var policy = new GuardRecruitmentState.Policy(in.readInt(), in.readInt());
            long revision = in.readLong(), accepted = in.readLong(), operation = in.readLong(); int count = in.readInt();
            if (count < 0 || count > policy.staffingLimit()) throw new IOException("guard appointment retention bound");
            var appointments = new LinkedHashMap<SubjectId, GuardRecruitmentState.Appointment>();
            for (int index = 0; index < count; index++) {
                var duty = GuardDutyCodec.read(in); var equipment = ResidentAuthorityCodec.owner(in); var reservation = ResidentAuthorityCodec.operation(in);
                var waiting = in.readBoolean() ? Optional.of(attempt(in)) : Optional.<GuardRecruitmentState.EquipmentAttempt>empty();
                Optional<GuardRecruitmentState.EquipmentCompletion> completed = Optional.empty();
                if (in.readBoolean()) {
                    var attempt = attempt(in);
                    completed = Optional.of(switch (in.readUnsignedByte()) {
                        case 1 -> new GuardRecruitmentState.EquipmentCompletion(attempt, GuardRecruitmentState.EquipmentResult.REFUSED, Optional.empty());
                        case 2 -> new GuardRecruitmentState.EquipmentCompletion(attempt, GuardRecruitmentState.EquipmentResult.PHYSICAL_CLOSED, Optional.of(closed(in)));
                        default -> throw new IOException("unknown guard equipment completion");
                    });
                }
                var retirement = in.readBoolean() ? Optional.of(retirement(in)) : Optional.<GuardRecruitmentState.Retirement>empty();
                var appointment = new GuardRecruitmentState.Appointment(duty, equipment, reservation, waiting, completed, retirement, in.readBoolean() ? Optional.of(storedDeath(in)) : Optional.empty());
                if (appointments.putIfAbsent(duty.id(), appointment) != null) throw new IOException("duplicate guard appointment");
            }
            Optional<GuardRecruitmentState.Pending> pending = Optional.empty();
            if (in.readBoolean()) {
                var proposal = offer(in); var reserve = ExactEquipmentCodec.change(in); var acquire = ResidentAuthorityCodec.change(in); var release = ExactEquipmentCodec.change(in);
                if (!(reserve instanceof ExactEquipmentChange.Reserve reservation) || !(acquire instanceof ResidentAuthorityChange.Acquire acquisition)
                        || !(release instanceof ExactEquipmentChange.Release compensation)) throw new IOException("guard pending operation has a foreign peer role");
                var phase = switch (in.readUnsignedByte()) {
                    case 1 -> GuardRecruitmentState.Phase.RESERVING; case 2 -> GuardRecruitmentState.Phase.ACQUIRING; case 3 -> GuardRecruitmentState.Phase.RELEASING;
                    default -> throw new IOException("unknown guard recruitment phase");
                };
                pending = Optional.of(new GuardRecruitmentState.Pending(proposal, reservation, acquisition, compensation, phase));
            }
            var settled = in.readBoolean() ? Optional.of(new GuardRecruitmentState.Settled(offer(in), in.readBoolean())) : Optional.<GuardRecruitmentState.Settled>empty();
            var security = SecurityStateCodec.read(in); var nativeFact = in.readBoolean() ? Optional.of(nativeFact(in)) : Optional.<GuardRecruitmentState.NativeFact>empty();
            return new GuardRecruitmentState(owner, policy, revision, accepted, operation, appointments, pending, settled, security, nativeFact);
        });
    }
    private static void nativeFact(DataOutputStream out, GuardRecruitmentState.NativeFact observation) throws IOException {
        out.writeUTF(observation.id().value()); out.writeLong(observation.tick()); out.writeUTF(observation.fact().type());
        var payload = SecurityPayloadCodecs.create().encode(observation.fact()); out.writeInt(payload.length); out.write(payload);
    }
    private static GuardRecruitmentState.NativeFact nativeFact(DataInputStream in) throws IOException {
        var id = new io.farfrontier.palemirror.frontier.v3.api.CommandId(in.readUTF()); long tick = in.readLong(); var type = in.readUTF(); int size = in.readInt();
        if (size < 0 || size > 65536) throw new IOException("native security fact bound");
        var payload = in.readNBytes(size); if (payload.length != size) throw new EOFException("truncated native security fact");
        var event = SecurityPayloadCodecs.create().decode(type, payload);
        if (!(event instanceof io.farfrontier.palemirror.frontier.v3.model.security.SecurityEvent security)) throw new IOException("foreign native security fact");
        return new GuardRecruitmentState.NativeFact(id, security, tick);
    }
    private static void attempt(DataOutputStream out, GuardRecruitmentState.EquipmentAttempt attempt) throws IOException {
        out.writeLong(attempt.dutyRevision()); ExactEquipmentCodec.change(out, attempt.request());
        out.writeBoolean(attempt.afterReturn().isPresent()); if (attempt.afterReturn().isPresent()) retirement(out, attempt.afterReturn().orElseThrow());
    }
    private static GuardRecruitmentState.EquipmentAttempt attempt(DataInputStream in) throws IOException {
        long revision = in.readLong(); var request = transfer(in);
        return new GuardRecruitmentState.EquipmentAttempt(revision, request, in.readBoolean() ? Optional.of(retirement(in)) : Optional.empty());
    }
    private static ExactEquipmentChange.Transfer transfer(DataInputStream in) throws IOException {
        if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Transfer request)) throw new IOException("guard equipment lost its transfer role");
        return request;
    }
    private static ExactEquipmentChange.Closed closed(DataInputStream in) throws IOException {
        if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Closed closed)) throw new IOException("guard equipment lost its resolved native closure");
        return closed;
    }
    private static void storedDeath(DataOutputStream out, GuardRecruitmentState.StoredDeath waiting) throws IOException {
        var death = waiting.death(); ResidentAuthorityCodec.owner(out, death.target()); ResidentAuthorityCodec.owner(out, death.publisher());
        out.writeLong(death.sourceSequence()); CombatWire.id(out, death.body().actorId()); out.writeLong(death.body().physicalEpoch()); ExactEquipmentCodec.change(out, waiting.loan());
    }
    private static GuardRecruitmentState.StoredDeath storedDeath(DataInputStream in) throws IOException {
        var target = ResidentAuthorityCodec.owner(in); var publisher = ResidentAuthorityCodec.owner(in); long sequence = in.readLong();
        var body = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(CombatWire.id(in), in.readLong());
        if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Release release)) throw new IOException("stored death lost its typed release");
        return new GuardRecruitmentState.StoredDeath(new ResidentDeathNotice(target, publisher, sequence, body), release);
    }
    private static void retirement(DataOutputStream out, GuardRecruitmentState.Retirement retirement) throws IOException {
        ExactEquipmentCodec.change(out, retirement.loan()); ResidentAuthorityCodec.change(out, retirement.activity()); phase(out, retirement.phase());
    }
    private static GuardRecruitmentState.Retirement retirement(DataInputStream in) throws IOException {
        var loan = ExactEquipmentCodec.change(in); var activity = ResidentAuthorityCodec.change(in);
        if (!(loan instanceof ExactEquipmentChange.Release release) || !(activity instanceof ResidentAuthorityChange.Release stop))
            throw new IOException("guard retirement lost its declared resource/activity release roles");
        return new GuardRecruitmentState.Retirement(release, stop, phase(in));
    }
    private static void phase(DataOutputStream out, GuardRecruitmentState.RetirementPhase phase) throws IOException {
        out.writeByte(switch (phase) { case RELEASING_LOAN -> 1; case RELEASING_ACTIVITY -> 2; case CHECKPOINTING -> 3; case WAITING_PHYSICAL -> 4; });
    }
    private static GuardRecruitmentState.RetirementPhase phase(DataInputStream in) throws IOException {
        return switch (in.readUnsignedByte()) {
            case 1 -> GuardRecruitmentState.RetirementPhase.RELEASING_LOAN; case 2 -> GuardRecruitmentState.RetirementPhase.RELEASING_ACTIVITY;
            case 3 -> GuardRecruitmentState.RetirementPhase.CHECKPOINTING; case 4 -> GuardRecruitmentState.RetirementPhase.WAITING_PHYSICAL;
            default -> throw new IOException("unknown guard retirement phase");
        };
    }
    private static void format(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported guard recruitment format; create a fresh world");
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("guard recruitment size bound"); return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("guard recruitment size bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            T value = reader.read(in); if (in.available() != 0) throw new IOException("trailing guard recruitment data"); return value;
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
