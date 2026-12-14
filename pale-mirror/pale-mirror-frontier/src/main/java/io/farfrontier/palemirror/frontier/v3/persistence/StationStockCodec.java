package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Current station consequences share the stock owner's schema. */
final class StationStockCodec {
    private StationStockCodec() { }
    static void use(DataOutputStream out, StationStockUse value) throws IOException {
        out.writeByte(switch (value) {
            case StationStockUse.Fuel ignored -> 1; case StationStockUse.Recipe ignored -> 2;
            case StationStockUse.Manufacture ignored -> 3; case StationStockUse.Repair ignored -> 4;
        }); ResidentAuthorityCodec.owner(out, value.producer());
        ProductionStationSpecCodec.write(out, value.station()); FungibleResourceStateCodec.writeAccount(out, value.expected());
        switch (value) {
            case StationStockUse.Fuel fuel -> {
                ProductionStationFuelCodec.writeBurn(out, fuel.burn()); out.writeBoolean(fuel.intent().isPresent());
                if (fuel.intent().isPresent()) OwnerIntentCodec.write(out, fuel.intent().orElseThrow());
            }
            case StationStockUse.Recipe recipe -> { ProductionOperationCodec.write(out, recipe.operation()); lot(out, recipe.output()); }
            case StationStockUse.Manufacture manufacture -> { ProductionOperationCodec.write(out, manufacture.operation()); ExactItemStateCodec.write(out, manufacture.output()); }
            case StationStockUse.Repair repair -> { ProductionOperationCodec.write(out, repair.operation()); ExactEquipmentCodec.change(out, repair.maintenance()); }
        }
    }
    static StationStockUse use(DataInputStream in) throws IOException {
        int tag = in.readUnsignedByte(); var producer = ResidentAuthorityCodec.owner(in); var station = ProductionStationSpecCodec.read(in);
        var account = FungibleResourceStateCodec.readAccount(in);
        return switch (tag) {
            case 1 -> new StationStockUse.Fuel(producer, station, account, ProductionStationFuelCodec.readBurn(in),
                    in.readBoolean() ? Optional.of(OwnerIntentCodec.read(in)) : Optional.empty());
            case 2 -> new StationStockUse.Recipe(producer, station, account, ProductionOperationCodec.read(in), lot(in));
            case 3 -> new StationStockUse.Manufacture(producer, station, account, ProductionOperationCodec.read(in), ExactItemStateCodec.read(in));
            case 4 -> {
                var operation = ProductionOperationCodec.read(in);
                if (!(ExactEquipmentCodec.change(in) instanceof EquipmentMaintenance.Prepared target)) throw new IOException("repair lost its exact maintenance fence");
                yield new StationStockUse.Repair(producer, station, account, operation, target);
            }
            default -> throw new IOException("unknown station stock use");
        };
    }
    private static void lot(DataOutputStream out, ResourceLot value) throws IOException {
        CombatWire.id(out, value.id()); CombatWire.id(out, value.economicOwnerId()); out.writeUTF(value.itemKind()); out.writeInt(value.quantity()); out.writeUTF(value.provenance());
        out.writeByte(value.lineage().size()); for (var parent : value.lineage()) CombatWire.id(out, parent);
    }
    private static ResourceLot lot(DataInputStream in) throws IOException {
        var id = CombatWire.id(in); var owner = CombatWire.id(in); var kind = in.readUTF(); int quantity = in.readInt(); var provenance = in.readUTF();
        int size = in.readUnsignedByte(); if (size > ResourceLot.MAX_LINEAGE) throw new IOException("station output lineage bound");
        var parents = new ArrayList<io.farfrontier.palemirror.frontier.v3.api.SubjectId>(); for (int i = 0; i < size; i++) parents.add(CombatWire.id(in));
        return new ResourceLot(id, owner, kind, quantity, provenance, parents);
    }
    static void cold(DataOutputStream out, StationStockCold value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.target()); ResidentAuthorityCodec.operation(out, value.operation()); use(out, value.use()); ResourceStockSourceCodec.source(out, value.source());
    }
    static StationStockCold cold(DataInputStream in) throws IOException {
        return new StationStockCold(ResidentAuthorityCodec.owner(in), ResidentAuthorityCodec.operation(in), use(in), ResourceStockSourceCodec.source(in));
    }
    static void hot(DataOutputStream out, StationStockNative value) throws IOException {
        use(out, value.use()); ResidentAuthorityCodec.owner(out, value.authority().stock());
        FungibleResourceStateCodec.writeResourceCustody(out, value.authority().custody()); PhysicalReplicaCustodyPayloadCodecs.writeLease(out, value.authority().authority());
        out.writeByte(value.bindings().size()); for (var binding : value.bindings()) PhysicalStackBindingCodec.write(out, binding);
    }
    static StationStockNative hot(DataInputStream in) throws IOException {
        var use = use(in); var owner = ResidentAuthorityCodec.owner(in); var custody = FungibleResourceStateCodec.readResourceCustody(in);
        if (!(custody instanceof ResourceCustody.Container container)) throw new IOException("station has no declared container authority");
        var authority = new ResourceStockLayout.Container(owner, container, PhysicalReplicaCustodyPayloadCodecs.readLease(in));
        int size = in.readUnsignedByte(); if (size < 1 || size > 10) throw new IOException("station binding bound");
        var bindings = new ArrayList<PhysicalStackBinding>(); for (int i = 0; i < size; i++) bindings.add(PhysicalStackBindingCodec.read(in));
        return new StationStockNative(use, authority, bindings);
    }
}
