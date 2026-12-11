package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerEvent;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyTravel;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityChange;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityState;
import java.io.*;
import java.util.Map;

/** Bounded owner envelopes reuse the existing body, pose, profile and recovery formats. */
public final class ActorBodyOwnerCodec {
    private static final int FORMAT = 7, MAX_BYTES = 512 * 1024, MAX_EXPANDED_BYTES = 2 * 1024 * 1024;
    private static final io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodecs PAYLOADS = ActorBodyPayloadCodecs.create();
    private ActorBodyOwnerCodec() { }
    public static byte[] event(ActorBodyOwnerEvent event) {
        return write(out -> {
            out.writeByte(FORMAT); owner(out, event.owner());
            out.writeLong(event.operation().getMostSignificantBits()); out.writeLong(event.operation().getLeastSignificantBits());
            out.writeLong(event.predecessorSequence());
            if(event.change() instanceof ActorBodyOwnerEvent.WaterRetreated retreat){
                out.writeByte(17);travel(out,retreat.expected());out.writeLong(retreat.atTick());
            }else if(event.change() instanceof ActorBodyOwnerEvent.WaterPaused paused){
                out.writeByte(14);travel(out,paused.expected());out.writeLong(paused.atTick());
            }else if(event.change() instanceof ActorBodyOwnerEvent.WaterResumed resumed){
                out.writeByte(15);travel(out,resumed.expected());vacancy(out,resumed.vacancy());out.writeLong(resumed.atTick());
            }else if(event.change() instanceof ActorBodyOwnerEvent.WaterLanded landed){
                out.writeByte(16);travel(out,landed.expected());NavigationContactCodec.write(out,landed.contact());out.writeLong(landed.atTick());
            }else if (event.change() instanceof ActorBodyOwnerEvent.GeographicContinued continued) {
                out.writeByte(13); travel(out, continued.expected());
                TravelCorridorCodec.write(out, continued.continuation().trajectory().corridor());
                out.writeLong(continued.continuation().departedAtTick()); out.writeDouble(continued.continuation().trajectory().workPerTick());
            } else if (event.change() instanceof ActorBodyOwnerEvent.GeographicInvalidated invalidated) {
                out.writeByte(12); travel(out, invalidated.expected()); out.writeUTF(invalidated.currentPolicy());
            } else if (event.change() instanceof ActorBodyOwnerEvent.GeographicApproached approached) {
                out.writeByte(11); travel(out, approached.expected()); out.writeDouble(approached.entryWork());
                NavigationContactCodec.write(out, approached.entry()); travel(out, approached.local());
            } else if (event.change() instanceof ActorBodyOwnerEvent.GeographicPaused paused) {
                out.writeByte(9); travel(out, paused.expected()); out.writeLong(paused.atTick());
            } else if (event.change() instanceof ActorBodyOwnerEvent.GeographicLanded landed) {
                out.writeByte(10); travel(out, landed.expected()); NavigationContactCodec.write(out, landed.contact());
            } else if (event.change() instanceof ActorBodyOwnerEvent.ColdSettled settled) {
                out.writeByte(8); var vacancy = settled.vacancy(); owner(out, vacancy.owner()); out.writeByte(vacancy.kind().wireTag());
                out.writeLong(vacancy.physicalEpoch()); out.writeLong(vacancy.admissionGeneration()); out.writeLong(vacancy.residenceGeneration());
                FrontierWorldStateCodec.writePosition(out, settled.from().supportingSurface().support());
                FrontierWorldStateCodec.writePosition(out, settled.landing().support());
                out.writeBoolean(settled.contact().isPresent());if(settled.contact().isPresent())NavigationContactCodec.write(out,settled.contact().orElseThrow());
            } else if (event.change() instanceof ActorBodyOwnerEvent.SeatExited exited) {
                out.writeByte(7); var value = exited.contact(); ResidentAuthorityCodec.grant(out, value.grant()); SeatStateCodec.use(out, value.seat());
                var vacancy = value.vacancy(); owner(out, vacancy.owner()); out.writeByte(vacancy.kind().wireTag());
                out.writeLong(vacancy.physicalEpoch()); out.writeLong(vacancy.admissionGeneration()); out.writeLong(vacancy.residenceGeneration());
                FrontierWorldStateCodec.writePosition(out, value.origin().support()); FrontierWorldStateCodec.writePosition(out, value.destination().support());
            } else if (event.change() instanceof ActorBodyOwnerEvent.ColdRecovered recovered) {
                out.writeByte(6); VitalityRecoveryCodec.readWrite(out, recovered.request());
                var vacancy = recovered.vacancy(); owner(out, vacancy.owner()); out.writeByte(vacancy.kind().wireTag());
                out.writeLong(vacancy.physicalEpoch()); out.writeLong(vacancy.admissionGeneration()); out.writeLong(vacancy.residenceGeneration());
            } else if (event.change() instanceof ActorBodyOwnerEvent.Prepared prepared) {
                out.writeByte(1); FrontierWorldStateCodec.writeString(out, prepared.body().actorId().value()); out.writeLong(prepared.body().physicalEpoch());
            } else if (event.change() instanceof ActorBodyOwnerEvent.PreparationCancelled cancelled) {
                out.writeByte(5); FrontierWorldStateCodec.writeString(out, cancelled.body().actorId().value()); out.writeLong(cancelled.body().physicalEpoch());
            } else if (event.change() instanceof ActorBodyOwnerEvent.TravelStarted started) {
                out.writeByte(3); travel(out, started.travel());
            } else if (event.change() instanceof ActorBodyOwnerEvent.TravelCheckpointed checkpoint) {
                out.writeByte(4); travel(out, checkpoint.expected()); out.writeLong(checkpoint.atTick()); out.writeInt(checkpoint.routeIndex());
            } else {
                var observation = ((ActorBodyOwnerEvent.Observed) event.change()).observation();
                out.writeByte(2); FrontierWorldStateCodec.writeString(out, observation.type());
                var bytes = PAYLOADS.encode(observation); out.writeInt(bytes.length); out.write(bytes);
            }
        });
    }
    public static ActorBodyOwnerEvent event(byte[] bytes) {
        return read(bytes, in -> {
            format(in); var owner = owner(in);
            var operation = new java.util.UUID(in.readLong(), in.readLong()); long predecessor = in.readLong();
            return switch (in.readUnsignedByte()) {
                case 14->new ActorBodyOwnerEvent(owner,operation,predecessor,new ActorBodyOwnerEvent.WaterPaused(travel(in),in.readLong()));
                case 15->new ActorBodyOwnerEvent(owner,operation,predecessor,new ActorBodyOwnerEvent.WaterResumed(travel(in),vacancy(in),in.readLong()));
                case 16->new ActorBodyOwnerEvent(owner,operation,predecessor,new ActorBodyOwnerEvent.WaterLanded(travel(in),NavigationContactCodec.read(in),in.readLong()));
                case 17->new ActorBodyOwnerEvent(owner,operation,predecessor,new ActorBodyOwnerEvent.WaterRetreated(travel(in),in.readLong()));
                case 13 -> {
                    var expected = travel(in);
                    var piece = TravelCorridorCodec.read(in);
                    var trajectory = io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory.depart(piece, in.readLong(), in.readDouble());
                    yield new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.GeographicContinued(expected,
                            new io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney(expected.journey().order(), trajectory,
                                    expected.journey().authorityEpoch(), false)));
                }
                case 12 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.GeographicInvalidated(travel(in), in.readUTF()));
                case 11 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.GeographicApproached(travel(in), in.readDouble(), NavigationContactCodec.read(in), travel(in)));
                case 9 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.GeographicPaused(travel(in), in.readLong()));
                case 10 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.GeographicLanded(travel(in), NavigationContactCodec.read(in)));
                case 8 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.ColdSettled(
                        new ActorBodyTravel.Vacancy(owner(in), ActorBodyTravel.Vacancy.Kind.require(in.readUnsignedByte()), in.readLong(), in.readLong(), in.readLong()),
                        new io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)).standingBody(),
                        new io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)),in.readBoolean()?java.util.Optional.of(NavigationContactCodec.read(in)):java.util.Optional.empty()));
                case 7 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.SeatExited(
                        new io.farfrontier.palemirror.frontier.v3.model.ownership.ActorSeatExit(ResidentAuthorityCodec.grant(in), SeatStateCodec.use(in),
                            new ActorBodyTravel.Vacancy(owner(in), ActorBodyTravel.Vacancy.Kind.require(in.readUnsignedByte()), in.readLong(), in.readLong(), in.readLong()),
                            new io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)),
                            new io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)))));
                case 6 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.ColdRecovered(VitalityRecoveryCodec.readWrite(in),
                        new ActorBodyTravel.Vacancy(owner(in), ActorBodyTravel.Vacancy.Kind.require(in.readUnsignedByte()), in.readLong(), in.readLong(), in.readLong())));
                case 1 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(
                        new SubjectId(FrontierWorldStateCodec.readString(in)), in.readLong())));
                case 5 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.PreparationCancelled(new ActorBodyId(
                        new SubjectId(FrontierWorldStateCodec.readString(in)), in.readLong())));
                case 2 -> {
                    var type = FrontierWorldStateCodec.readString(in); int length = in.readInt();
                    if (length < 0 || length > MAX_BYTES || length > in.available()) throw new IOException("invalid body event size");
                    yield new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.Observed(PAYLOADS.decode(type, in.readNBytes(length))));
                }
                case 3 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.TravelStarted(travel(in)));
                case 4 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.TravelCheckpointed(travel(in), in.readLong(), in.readInt()));
                default -> throw new IOException("unknown body owner event");
            };
        });
    }
    public static byte[] snapshot(ActorBodyOwnerState state) {
        return write(out -> {
            var body = state.body();
            out.writeByte(FORMAT); owner(out, body.owner());
            FrontierWorldStateCodec.writeActors(out, Map.of(body.owner().subject(), body.location()));
            FencedRecoveryStateCodec.write(out, body.recovery());
            out.writeBoolean(state.travel().isPresent()); if (state.travel().isPresent()) travel(out, state.travel().orElseThrow());
            out.writeBoolean(state.lastAccepted().isPresent());
            if (state.lastAccepted().isPresent()) {
                var receipt = event(state.lastAccepted().orElseThrow()); out.writeInt(receipt.length); out.write(receipt);
            }
        });
    }
    public static ActorBodyOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            format(in); var owner = owner(in); var locations = FrontierWorldStateCodec.readActors(in);
            if (locations.size() != 1 || !locations.containsKey(owner.subject())) throw new IOException("body snapshot names another actor");
            var body = new ActorBodyState(owner, locations.get(owner.subject()), FencedRecoveryStateCodec.read(in));
            var journey = in.readBoolean() ? java.util.Optional.of(travel(in)) : java.util.Optional.<ActorBodyTravel>empty();
            java.util.Optional<ActorBodyOwnerEvent> receipt = java.util.Optional.empty();
            if (in.readBoolean()) {
                int size = in.readInt();
                if (size < 0 || size > MAX_BYTES || size > in.available()) throw new IOException("invalid body receipt size");
                receipt = java.util.Optional.of(event(in.readNBytes(size)));
            }
            return new ActorBodyOwnerState(body, receipt, journey);
        });
    }
    private static void travel(DataOutputStream out, ActorBodyTravel travel) throws IOException {
        ResidentAuthorityCodec.change(out, travel.grant().request()); ActorExecutionStateCodec.writeId(out, travel.grant().execution());
        var journey = travel.journey(); MovementOrderCodec.write(out, journey.order());
        if (journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute local) {
            out.writeByte(3);
            PedestrianPathProofCodec.write(out, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof.from(local.route()));
            out.writeLong(local.departedAtTick()); out.writeLong(local.ticksPerEdge()); out.writeLong(local.authorityEpoch());
        } else if(journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney water){
            out.writeByte(4);WaterCrossingCodec.write(out,water.crossing());TravelCorridorCodec.write(out,water.trajectory().corridor());
            out.writeLong(water.trajectory().checkpointTick());out.writeDouble(water.trajectory().checkpointWork());out.writeDouble(water.trajectory().workPerTick());
            out.writeLong(water.authorityEpoch());out.writeBoolean(water.physicalPoint().isPresent());
            if(water.physicalPoint().isPresent()){var at=water.physicalPoint().orElseThrow();out.writeDouble(at.x());out.writeDouble(at.y());out.writeDouble(at.z());}
        } else {
            out.writeByte(2); var geographic = (io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney) journey;
            var trajectory = geographic.trajectory(); var corridor = trajectory.corridor();
            TravelCorridorCodec.write(out, corridor);
            out.writeLong(trajectory.checkpointTick()); out.writeDouble(trajectory.checkpointWork()); out.writeDouble(trajectory.workPerTick());
            out.writeLong(geographic.authorityEpoch()); out.writeBoolean(geographic.paused());
        }
        out.writeBoolean(travel.coldAuthority().isPresent());if(travel.coldAuthority().isPresent())vacancy(out,travel.vacancy());
    }
    private static ActorBodyTravel travel(DataInputStream in) throws IOException {
        if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire request)) throw new IOException("body travel requires its admitted activity grant");
        var grant = new ResidentAuthorityState.Grant(request, ActorExecutionStateCodec.readId(in));
        var order = MovementOrderCodec.read(in);
        io.farfrontier.palemirror.frontier.v3.model.navigation.BodyJourney journey;
        int kind = in.readUnsignedByte();
        if (kind == 1) {
            int count = in.readInt();
            if (count < 1 || count > io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute.MAX_SURFACES) throw new IOException("invalid body travel length");
            var route = new java.util.ArrayList<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor>();
            for (int index = 0; index < count; index++) route.add(new io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)));
            journey = new io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute(order, route, in.readLong(), in.readLong(), in.readLong());
        } else if (kind == 3) {
            var proof = PedestrianPathProofCodec.read(in);
            journey = new io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute(order, proof.surfaces(), in.readLong(), in.readLong(), in.readLong());
        } else if(kind==4){
            var crossing=WaterCrossingCodec.read(in);var corridor=TravelCorridorCodec.read(in);
            var trajectory=new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory(corridor,in.readLong(),in.readDouble(),in.readDouble());
            long epoch=in.readLong();var point=in.readBoolean()?java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(in.readDouble(),in.readDouble(),in.readDouble()))
                    :java.util.Optional.<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point>empty();
            journey=new io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney(order,crossing,trajectory,epoch,point);
        } else if (kind == 2) {
            var corridor = TravelCorridorCodec.read(in);
            var trajectory = new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory(corridor, in.readLong(), in.readDouble(), in.readDouble());
            journey = new io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney(order, trajectory, in.readLong(), in.readBoolean());
        } else throw new IOException("unknown body journey kind");
        return new ActorBodyTravel(grant,journey,in.readBoolean()?java.util.Optional.of(vacancy(in)):java.util.Optional.empty());
    }
    private static void vacancy(DataOutputStream out,ActorBodyTravel.Vacancy value)throws IOException {
        owner(out,value.owner());out.writeByte(value.kind().wireTag());out.writeLong(value.physicalEpoch());out.writeLong(value.admissionGeneration());out.writeLong(value.residenceGeneration());
    }
    private static ActorBodyTravel.Vacancy vacancy(DataInputStream in)throws IOException {
        return new ActorBodyTravel.Vacancy(owner(in),ActorBodyTravel.Vacancy.Kind.require(in.readUnsignedByte()),in.readLong(),in.readLong(),in.readLong());
    }
    private static void owner(DataOutputStream out, CanonicalOwnerId owner) throws IOException {
        FrontierWorldStateCodec.writeString(out, owner.world().value()); out.writeByte(owner.kind().wireTag());
        FrontierWorldStateCodec.writeString(out, owner.subject().value());
    }
    private static CanonicalOwnerId owner(DataInputStream in) throws IOException {
        return new CanonicalOwnerId(new WorldId(FrontierWorldStateCodec.readString(in)), CanonicalOwnerId.Kind.require(in.readUnsignedByte()),
                new SubjectId(FrontierWorldStateCodec.readString(in)));
    }
    private static void format(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported body owner format; create a fresh world");
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var expanded = new ByteArrayOutputStream(); try (var out = new DataOutputStream(expanded)) { writer.write(out); }
            if (expanded.size() > MAX_EXPANDED_BYTES) throw new IllegalArgumentException("expanded body owner size bound");
            // Retained paths have many repeated coordinates, including the exact
            // immediate retry receipt. JDK compression preserves the existing
            // encoded record bound without shortening valid pedestrian journeys.
            var encoded = new ByteArrayOutputStream();
            try (var compressor = new java.util.zip.DeflaterOutputStream(encoded)) { compressor.write(expanded.toByteArray()); }
            if (encoded.size() > MAX_BYTES) throw new IllegalArgumentException("body owner size bound"); return encoded.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("body owner size bound");
        var inflater = new java.util.zip.Inflater();
        try {
            inflater.setInput(bytes); var expanded = new ByteArrayOutputStream(Math.min(MAX_BYTES, Math.max(64, bytes.length * 2)));
            var buffer = new byte[4096];
            while (!inflater.finished()) {
                int count = inflater.inflate(buffer);
                if (expanded.size() + count > MAX_EXPANDED_BYTES) throw new IOException("expanded body owner size bound");
                expanded.write(buffer, 0, count);
                if (count == 0 && !inflater.finished()) throw new IOException("incomplete or unsupported compressed body record");
            }
            if (inflater.getRemaining() != 0) throw new IOException("trailing compressed body owner data");
            try (var in = new DataInputStream(new ByteArrayInputStream(expanded.toByteArray()))) {
                var result = reader.read(in); if (in.available() != 0) throw new IOException("trailing body owner data"); return result;
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
        catch (java.util.zip.DataFormatException failure) { throw new UncheckedIOException(new IOException("unsupported compressed body record", failure)); }
        finally { inflater.end(); }
    }
}
