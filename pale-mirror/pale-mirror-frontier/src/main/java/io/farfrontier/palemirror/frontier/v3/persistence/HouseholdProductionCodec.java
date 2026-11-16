package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

final class HouseholdProductionCodec {
    private HouseholdProductionCodec() { }
    static void write(DataOutputStream out, HouseholdProductionJob job) throws IOException {
        ResidentAuthorityCodec.change(out, job.admission()); ProductionStationSpecCodec.write(out, job.station()); ProductionOperationCodec.write(out, job.operation());
        out.writeByte(job.materials().size()); for (var trip : job.materials()) trip(out, trip); switch (job.output()) {
            case HouseholdProductionJob.Delivery delivery -> { out.writeByte(1); trip(out, delivery.trip()); }
            case HouseholdProductionJob.EquipmentBirth birth -> { out.writeByte(2); ResidentAuthorityCodec.owner(out, birth.target()); }
        }
        out.writeUTF(job.stage().name()); out.writeByte(job.trip()); out.writeUTF(job.phase().name()); FrontierWorldStateCodec.writePosition(out, job.returnTo().support());
        out.writeBoolean(job.release().isPresent()); if (job.release().isPresent()) ResidentAuthorityCodec.change(out, job.release().orElseThrow()); out.writeLong(job.changedAt());
        out.writeLong(job.transitionSequence()); out.writeBoolean(job.refuelling().isPresent()); if (job.refuelling().isPresent()) trip(out, job.refuelling().orElseThrow());
    }
    static HouseholdProductionJob read(DataInputStream in) throws IOException {
        if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("production has no activity admission");
        var station = ProductionStationSpecCodec.read(in); var operation = ProductionOperationCodec.read(in); int size = in.readUnsignedByte();
        if (size > 10) throw new IOException("production material trip bound");
        var materials = new ArrayList<HouseholdProductionJob.Trip>(); for (int i = 0; i < size; i++) materials.add(trip(in)); HouseholdProductionJob.Output output = switch (in.readUnsignedByte()) {
            case 1 -> new HouseholdProductionJob.Delivery(trip(in));
            case 2 -> new HouseholdProductionJob.EquipmentBirth(ResidentAuthorityCodec.owner(in));
            default -> throw new IOException("unknown production output delivery");
        };
        var stage = SettlementActivityState.Stage.valueOf(in.readUTF()); int index = in.readUnsignedByte(); var phase = HouseholdProductionJob.Phase.valueOf(in.readUTF());
        var returnTo = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)); var release = Optional.<ResidentAuthorityChange.Release>empty();
        if (in.readBoolean()) { if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Release value)) throw new IOException("production lost its activity release"); release = Optional.of(value); }
        long changed = in.readLong(), sequence = in.readLong(); var fuel = in.readBoolean() ? Optional.of(trip(in)) : Optional.<HouseholdProductionJob.Trip>empty();
        return new HouseholdProductionJob(admission, station, operation, materials, output, stage, index, phase, returnTo, release, changed, sequence, fuel);
    }
    private static void trip(DataOutputStream out, HouseholdProductionJob.Trip trip) throws IOException { ResourceItemOrderCodec.write(out, trip.take()); ResourceItemOrderCodec.write(out, trip.place()); }
    private static HouseholdProductionJob.Trip trip(DataInputStream in) throws IOException {
        if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder take) || !(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder place))
            throw new IOException("production transport lacks its fixed container ports");
        return new HouseholdProductionJob.Trip(take, place);
    }
}
