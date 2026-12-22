package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

final class HouseholdProductionCodec {
    private HouseholdProductionCodec() { }
    static void write(DataOutputStream out, HouseholdProductionJob job) throws IOException {
        ResidentAuthorityCodec.change(out, job.admission()); ProductionStationSpecCodec.write(out, job.station()); switch (job.work()) {
            case HouseholdProductionJob.Processing value -> ProductionOperationCodec.write(out, value.operation());
            // An empty operation identity is reserved for an appointment with
            // no operation; valid operation identities are never empty.
            case HouseholdProductionJob.AwaitingSupply value -> { FrontierValueCodec.writeString(out, ""); ProductionStationOwnerCodec.supply(out, value.order()); }
        }
        out.writeByte(job.materials().size()); for (var trip : job.materials()) trip(out, trip); switch (job.output()) {
            case HouseholdProductionJob.StationOutput output -> { out.writeByte(3); CombatWire.id(out, output.item()); }
            case HouseholdProductionJob.Delivery delivery -> { out.writeByte(1); trip(out, delivery.trip()); }
            case HouseholdProductionJob.EquipmentDelivery delivery -> {
                out.writeByte(2); ResidentAuthorityCodec.owner(out, delivery.target()); ShipmentStateCodec.endpoint(out, delivery.source()); ShipmentStateCodec.endpoint(out, delivery.destination());
                out.writeBoolean(delivery.reservation().isPresent()); if (delivery.reservation().isPresent()) ExactEquipmentCodec.change(out, delivery.reservation().orElseThrow());
                out.writeBoolean(delivery.request().isPresent()); if (delivery.request().isPresent()) ExactEquipmentCodec.change(out, delivery.request().orElseThrow());
            }
        }
        out.writeUTF(job.stage().name()); out.writeByte(job.trip()); out.writeUTF(job.phase().name()); FrontierValueCodec.writePosition(out, job.returnTo().support());
        out.writeBoolean(job.release().isPresent()); if (job.release().isPresent()) ResidentAuthorityCodec.change(out, job.release().orElseThrow()); out.writeLong(job.changedAt());
        out.writeLong(job.transitionSequence()); out.writeBoolean(job.refuelling().isPresent()); if (job.refuelling().isPresent()) trip(out, job.refuelling().orElseThrow());
        out.writeBoolean(job.maintenance().isPresent());
        if (job.maintenance().isPresent()) { var target = job.maintenance().orElseThrow(); equipment(out, target.transport()); out.writeBoolean(target.delivered()); }
        out.writeBoolean(job.materialReturn().isPresent());
        if (job.materialReturn().isPresent()) {
            var receiver = job.materialReturn().orElseThrow().placement();
            out.writeBoolean(receiver.isPresent());
            if (receiver.isPresent()) ResourceItemOrderCodec.write(out, receiver.orElseThrow());
        }
    }
    static HouseholdProductionJob read(DataInputStream in, boolean hasMaterialReturn) throws IOException {
        if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("production has no activity admission");
        var station = ProductionStationSpecCodec.read(in); var identity = FrontierValueCodec.readString(in);
        HouseholdProductionJob.Work work = identity.isEmpty() ? new HouseholdProductionJob.AwaitingSupply(ProductionStationOwnerCodec.supply(in))
                : new HouseholdProductionJob.Processing(ProductionOperationCodec.read(in, identity)); int size = in.readUnsignedByte();
        if (size > 10) throw new IOException("production material trip bound");
        var materials = new ArrayList<HouseholdProductionJob.Trip>(); for (int i = 0; i < size; i++) materials.add(trip(in)); HouseholdProductionJob.Output output = switch (in.readUnsignedByte()) {
            case 1 -> new HouseholdProductionJob.Delivery(trip(in));
            case 2 -> equipment(in);
            case 3 -> new HouseholdProductionJob.StationOutput(CombatWire.id(in));
            default -> throw new IOException("unknown production output delivery");
        };
        var stage = SettlementActivityState.Stage.valueOf(in.readUTF()); int index = in.readUnsignedByte(); var phase = HouseholdProductionJob.Phase.valueOf(in.readUTF());
        var returnTo = new SurfaceAnchor(FrontierValueCodec.readPosition(in)); var release = Optional.<ResidentAuthorityChange.Release>empty();
        if (in.readBoolean()) { if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Release value)) throw new IOException("production lost its activity release"); release = Optional.of(value); }
        long changed = in.readLong(), sequence = in.readLong(); var fuel = in.readBoolean() ? Optional.of(trip(in)) : Optional.<HouseholdProductionJob.Trip>empty();
        var maintenance = in.readBoolean() ? Optional.of(new HouseholdProductionJob.Maintenance(equipment(in), in.readBoolean())) : Optional.<HouseholdProductionJob.Maintenance>empty();
        var returning = Optional.<HouseholdProductionJob.MaterialReturn>empty();
        if (hasMaterialReturn && in.readBoolean()) {
            var placement = Optional.<ActorContainerItemOrder>empty();
            if (in.readBoolean()) {
                if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder value)) throw new IOException("material return has no actor placement");
                placement = Optional.of(value);
            }
            returning = Optional.of(new HouseholdProductionJob.MaterialReturn(placement));
        }
        return new HouseholdProductionJob(admission, station, work, materials, output, stage, index, phase, returnTo, release, changed, sequence, fuel, maintenance, returning);
    }
    private static void trip(DataOutputStream out, HouseholdProductionJob.Trip trip) throws IOException { ResourceItemOrderCodec.write(out, trip.take()); ResourceItemOrderCodec.write(out, trip.place()); }
    private static void equipment(DataOutputStream out, HouseholdProductionJob.EquipmentDelivery delivery) throws IOException {
        ResidentAuthorityCodec.owner(out, delivery.target()); ShipmentStateCodec.endpoint(out, delivery.source()); ShipmentStateCodec.endpoint(out, delivery.destination());
        out.writeBoolean(delivery.reservation().isPresent()); if (delivery.reservation().isPresent()) ExactEquipmentCodec.change(out, delivery.reservation().orElseThrow());
        out.writeBoolean(delivery.request().isPresent()); if (delivery.request().isPresent()) ExactEquipmentCodec.change(out, delivery.request().orElseThrow());
    }
    private static HouseholdProductionJob.EquipmentDelivery equipment(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in);
        var source = ShipmentStateCodec.endpoint(in); var destination = ShipmentStateCodec.endpoint(in);
        var reservation = Optional.<ExactEquipmentChange.Reserve>empty();
        if (in.readBoolean()) {
            if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Reserve value)) throw new IOException("equipment delivery lost its reservation");
            reservation = Optional.of(value);
        }
        var request = in.readBoolean() ? Optional.of(ExactEquipmentCodec.change(in)) : Optional.<ExactEquipmentChange>empty();
        return new HouseholdProductionJob.EquipmentDelivery(owner, source, destination, reservation, request);
    }
    private static HouseholdProductionJob.Trip trip(DataInputStream in) throws IOException {
        if (!(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder take) || !(ResourceItemOrderCodec.read(in) instanceof ActorContainerItemOrder place))
            throw new IOException("production transport lacks its fixed container ports");
        return new HouseholdProductionJob.Trip(take, place);
    }
}
