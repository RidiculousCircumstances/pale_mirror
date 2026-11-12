package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWireTags;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability.Interruption;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecution;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.ArrayList;
import java.util.Optional;

/** Domain values for Pekko's byte-array event/snapshot adapters. No journal or delivery implementation. */
public final class ResidentAuthorityCodec {
    private static final int FORMAT = 4, MAX_BYTES = 32 * 1024;
    private ResidentAuthorityCodec() { }

    public static byte[] event(ResidentAuthorityEvent value) {
        return encode(out -> {
            out.writeByte(FORMAT);
            if (value instanceof ResidentAuthorityEvent.Opened event) { out.writeByte(1); change(out, event.change()); }
            else if (value instanceof ResidentAuthorityEvent.Checkpointed event) {
                out.writeByte(2); checkpoint(out, event.acknowledgement());
            } else if (value instanceof ResidentAuthorityEvent.Completed event) { out.writeByte(3); change(out, event.change()); }
            else if (value instanceof ResidentAuthorityEvent.Died event) { out.writeByte(4); death(out, event.notice()); }
            else if (value instanceof ResidentAuthorityEvent.Retired event) { out.writeByte(5); change(out, event.change()); }
            else throw new IllegalArgumentException("unsupported resident authority event");
        });
    }
    public static ResidentAuthorityEvent event(byte[] bytes) {
        return decode(bytes, in -> {
            requireFormat(in);
            return switch (in.readUnsignedByte()) {
                case 1 -> new ResidentAuthorityEvent.Opened(change(in));
                case 2 -> new ResidentAuthorityEvent.Checkpointed(checkpoint(in));
                case 3 -> new ResidentAuthorityEvent.Completed(change(in));
                case 4 -> new ResidentAuthorityEvent.Died(death(in));
                case 5 -> {
                    var change = change(in);
                    if (!(change instanceof ResidentAuthorityChange.Retire retirement)) throw new IOException("retirement needs its explicit payload");
                    yield new ResidentAuthorityEvent.Retired(retirement);
                }
                default -> throw new IOException("unknown resident authority event tag");
            };
        });
    }
    public static byte[] snapshot(ResidentAuthorityState state) {
        return encode(out -> {
            out.writeByte(FORMAT); owner(out, state.owner()); out.writeBoolean(state.death().isPresent());
            if (state.death().isPresent()) death(out, state.death().orElseThrow());
            out.writeByte(state.acceptedSequences().size());
            for (var controller : state.acceptedSequences().entrySet().stream().sorted(java.util.Comparator.comparing(
                    (java.util.Map.Entry<CanonicalOwnerId, Long> entry) -> entry.getKey().kind().wireTag())
                    .thenComparing(entry -> entry.getKey().subject().value())).toList()) {
                owner(out, controller.getKey()); out.writeLong(controller.getValue());
                var activities = state.permittedActivities().get(controller.getKey()); out.writeByte(activities.size());
                for (var activity : activities.stream().sorted(java.util.Comparator.comparingInt(FrontierWireTags::tag)).toList())
                    out.writeByte(FrontierWireTags.tag(activity));
            }
            out.writeLong(state.generation()); out.writeBoolean(state.current().isPresent());
            if (state.current().isPresent()) grant(out, state.current().orElseThrow());
            out.writeByte(state.continuations().size());
            for (var retained : state.continuations()) grant(out, retained);
            out.writeBoolean(state.pending().isPresent());
            if (state.pending().isPresent()) {
                var pending = state.pending().orElseThrow(); change(out, pending.change());
                out.writeBoolean(pending.activityReady()); out.writeBoolean(pending.physicalReady()); out.writeBoolean(pending.resumeReady());
            }
            out.writeBoolean(state.lastCompleted().isPresent());
            if (state.lastCompleted().isPresent()) change(out, state.lastCompleted().orElseThrow());
            out.writeBoolean(state.profile().isPresent());
            if (state.profile().isPresent()) HumanPopulationStateCodec.writeProfile(out, state.profile().orElseThrow());
        });
    }
    public static ResidentAuthorityState snapshot(byte[] bytes) {
        return decode(bytes, in -> {
            requireFormat(in); var owner = owner(in); var death = in.readBoolean() ? Optional.of(death(in)) : Optional.<ResidentDeathNotice>empty();
            int controllers = in.readUnsignedByte();
            if (controllers > ResidentAuthorityState.MAX_CONTROLLERS) throw new IOException("activity controller bound");
            var sequences = new java.util.LinkedHashMap<CanonicalOwnerId, Long>();
            var permissions = new java.util.LinkedHashMap<CanonicalOwnerId, java.util.Set<ActorActivityKind>>();
            for (int index = 0; index < controllers; index++) {
                var controller = owner(in);
                if (sequences.putIfAbsent(controller, in.readLong()) != null) throw new IOException("duplicate activity controller");
                int count = in.readUnsignedByte();
                if (count == 0 || count > ActorActivityKind.values().length) throw new IOException("activity permission bound");
                var activities = java.util.EnumSet.noneOf(ActorActivityKind.class);
                for (int permission = 0; permission < count; permission++)
                    if (!activities.add(FrontierWireTags.require(ActorActivityKind.class, in.readUnsignedByte())))
                        throw new IOException("duplicate activity permission");
                permissions.put(controller, java.util.Set.copyOf(activities));
            }
            long generation = in.readLong(); var current = in.readBoolean() ? Optional.of(grant(in)) : Optional.<ResidentAuthorityState.Grant>empty();
            int depth = in.readUnsignedByte(); if (depth > ActorExecution.MAX_CONTINUATIONS) throw new IOException("continuation bound");
            var chain = new ArrayList<ResidentAuthorityState.Grant>(depth);
            for (int index = 0; index < depth; index++) chain.add(grant(in));
            var pending = in.readBoolean() ? Optional.of(new ResidentAuthorityState.Pending(change(in),
                    in.readBoolean(), in.readBoolean(), in.readBoolean())) : Optional.<ResidentAuthorityState.Pending>empty();
            var completed = in.readBoolean() ? Optional.of(change(in)) : Optional.<ResidentAuthorityChange>empty();
            var profile = in.readBoolean() ? Optional.of(HumanPopulationStateCodec.readProfile(in, true)) : Optional.<io.farfrontier.palemirror.frontier.v3.model.ResidentProfile>empty();
            return new ResidentAuthorityState(owner, death, sequences, permissions, generation, current, chain, pending, completed, profile);
        });
    }
    static void change(DataOutputStream out, ResidentAuthorityChange change) throws IOException {
        if (change instanceof ResidentAuthorityChange.Acquire acquire) {
            out.writeByte(1); owner(out, acquire.target()); operation(out, acquire.operation()); out.writeLong(acquire.expectedGeneration());
            execution(out, acquire.predecessor());
            out.writeByte(FrontierWireTags.tag(acquire.activity().kind())); subject(out, acquire.activity().owner());
            out.writeByte(switch (acquire.activity().interruption()) { case RELEASE -> 1; case RETAIN_CONTINUATION -> 2; case TERMINAL_ONLY -> 3; });
            out.writeByte(switch (acquire.admission()) { case VACANT -> 1; case REPLACE -> 2; case SUSPEND -> 3; case RESUME -> 4; });
            execution(out, acquire.continuation());
        } else if (change instanceof ResidentAuthorityChange.Release release) {
            out.writeByte(2); owner(out, release.target()); operation(out, release.operation()); out.writeLong(release.expectedGeneration());
            ActorExecutionStateCodec.writeId(out, release.execution());
        } else {
            var retired = (ResidentAuthorityChange.Retire) change;
            out.writeByte(3); owner(out, retired.target()); operation(out, retired.operation()); out.writeLong(retired.expectedGeneration());
            execution(out, retired.predecessor()); ActorExecutionStateCodec.writeId(out, retired.continuation());
        }
    }
    static ResidentAuthorityChange change(DataInputStream in) throws IOException {
        int tag = in.readUnsignedByte(); var target = owner(in); var operation = operation(in); long generation = in.readLong();
        if (tag == 2) return new ResidentAuthorityChange.Release(target, operation, generation, ActorExecutionStateCodec.readId(in));
        if (tag == 3) return new ResidentAuthorityChange.Retire(target, operation, generation, execution(in), ActorExecutionStateCodec.readId(in));
        if (tag != 1) throw new IOException("unknown resident activity change");
        var predecessor = execution(in); var kind = FrontierWireTags.require(ActorActivityKind.class, in.readUnsignedByte());
        var activityOwner = subject(in);
        var interruption = switch (in.readUnsignedByte()) {
            case 1 -> Interruption.RELEASE; case 2 -> Interruption.RETAIN_CONTINUATION; case 3 -> Interruption.TERMINAL_ONLY;
            default -> throw new IOException("unknown interruption policy");
        };
        var admission = switch (in.readUnsignedByte()) {
            case 1 -> ResidentAuthorityChange.Admission.VACANT; case 2 -> ResidentAuthorityChange.Admission.REPLACE;
            case 3 -> ResidentAuthorityChange.Admission.SUSPEND; case 4 -> ResidentAuthorityChange.Admission.RESUME;
            default -> throw new IOException("unknown activity admission policy");
        };
        return new ResidentAuthorityChange.Acquire(target, operation, generation, predecessor,
                new ResidentAuthorityChange.Activity(kind, activityOwner, interruption), admission, execution(in));
    }
    private static void checkpoint(DataOutputStream out, ResidentAuthorityChange.Checkpoint acknowledgement) throws IOException {
        change(out, acknowledgement.change());
        out.writeByte(switch (acknowledgement.party()) { case ACTIVITY -> 1; case PHYSICAL -> 2; case RESUMING_ACTIVITY -> 3; });
        owner(out, acknowledgement.acknowledger());
    }
    private static ResidentAuthorityChange.Checkpoint checkpoint(DataInputStream in) throws IOException {
        var change = change(in);
        var party = switch (in.readUnsignedByte()) {
            case 1 -> ResidentAuthorityChange.Party.ACTIVITY; case 2 -> ResidentAuthorityChange.Party.PHYSICAL;
            case 3 -> ResidentAuthorityChange.Party.RESUMING_ACTIVITY;
            default -> throw new IOException("unknown checkpoint party");
        };
        return new ResidentAuthorityChange.Checkpoint(change, party, owner(in));
    }
    private static void grant(DataOutputStream out, ResidentAuthorityState.Grant grant) throws IOException {
        change(out, grant.request()); ActorExecutionStateCodec.writeId(out, grant.execution());
    }
    private static ResidentAuthorityState.Grant grant(DataInputStream in) throws IOException {
        var request = change(in);
        if (!(request instanceof ResidentAuthorityChange.Acquire acquire)) throw new IOException("grant requires an acquisition");
        return new ResidentAuthorityState.Grant(acquire, ActorExecutionStateCodec.readId(in));
    }
    private static void execution(DataOutputStream out, Optional<ActorExecutionId> execution) throws IOException {
        out.writeBoolean(execution.isPresent()); if (execution.isPresent()) ActorExecutionStateCodec.writeId(out, execution.orElseThrow());
    }
    private static Optional<ActorExecutionId> execution(DataInputStream in) throws IOException {
        return in.readBoolean() ? Optional.of(ActorExecutionStateCodec.readId(in)) : Optional.empty();
    }
    static void operation(DataOutputStream out, OwnerOperationId operation) throws IOException {
        owner(out, operation.producer()); out.writeByte(operation.kind().wireTag()); out.writeLong(operation.sequence());
    }
    static OwnerOperationId operation(DataInputStream in) throws IOException {
        return new OwnerOperationId(owner(in), OwnerOperationId.Kind.require(in.readUnsignedByte()), in.readLong());
    }
    static void owner(DataOutputStream out, CanonicalOwnerId owner) throws IOException {
        FrontierWorldStateCodec.writeString(out, owner.world().value()); out.writeByte(owner.kind().wireTag()); subject(out, owner.subject());
    }
    static CanonicalOwnerId owner(DataInputStream in) throws IOException {
        return new CanonicalOwnerId(new WorldId(FrontierWorldStateCodec.readString(in)),
                CanonicalOwnerId.Kind.require(in.readUnsignedByte()), subject(in));
    }
    private static void death(DataOutputStream out, ResidentDeathNotice notice) throws IOException {
        owner(out, notice.target()); owner(out, notice.publisher()); out.writeLong(notice.sourceSequence());
        subject(out, notice.body().actorId()); out.writeLong(notice.body().physicalEpoch());
    }
    private static ResidentDeathNotice death(DataInputStream in) throws IOException {
        return new ResidentDeathNotice(owner(in), owner(in), in.readLong(),
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(subject(in), in.readLong()));
    }
    private static void subject(DataOutputStream out, SubjectId subject) throws IOException { FrontierWorldStateCodec.writeString(out, subject.value()); }
    private static SubjectId subject(DataInputStream in) throws IOException { return new SubjectId(FrontierWorldStateCodec.readString(in)); }
    private static void requireFormat(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported resident authority format; create a fresh world");
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] encode(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("resident authority exceeds its bounded format");
            return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private static <T> T decode(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("resident authority exceeds its bounded format");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            T value = reader.read(in);
            if (in.available() != 0) throw new IOException("trailing resident authority bytes");
            return value;
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
