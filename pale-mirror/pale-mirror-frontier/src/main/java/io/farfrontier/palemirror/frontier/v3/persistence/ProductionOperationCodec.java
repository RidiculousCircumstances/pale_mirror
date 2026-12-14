package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec.*;

/** One operation grammar shared by retained machines and admitted selections. */
final class ProductionOperationCodec {
    private ProductionOperationCodec() { }
    static void write(DataOutputStream out, ProductionOperation operation) throws IOException {
        writeString(out, operation.id().value().value()); writeString(out, operation.stationId().value());
        writeString(out, operation.orderId().value()); writeString(out, operation.recipeId().value());
        switch (operation.inputCustody()) {
            case ProductionOperation.ExactInput exact -> { out.writeByte(1); writeString(out, exact.itemId().value()); }
            case ProductionOperation.FungibleInput fungible -> {
                out.writeByte(2); writeString(out, fungible.accountId().value());
                ShipmentStateCodec.lots(out, fungible.lots()); ShipmentStateCodec.lots(out, fungible.claims());
            }
            case ProductionOperation.RepairInput repair -> {
                out.writeByte(3); var fungible = repair.materialsInput();
                writeString(out, fungible.accountId().value());
                ShipmentStateCodec.lots(out, fungible.lots()); ShipmentStateCodec.lots(out, fungible.claims());
                ExactItemStateCodec.write(out, repair.target());
            }
        }
        writeString(out, operation.outputId().value()); out.writeInt(operation.inputQuantity()); out.writeInt(operation.outputQuantity());
        WorkStateCodec.writeProgress(out, operation.progress()); out.writeBoolean(operation.transformed());
        StationAttendanceCodec.write(out, operation.attendance());
        switch (operation.initiator()) {
            case ProductionOperation.OrderInitiator order -> { out.writeByte(1); out.writeByte(order.kind().wireTag()); writeString(out, order.orderId().value()); }
            case ProductionOperation.PlayerInitiator player -> {
                out.writeByte(2); writeString(out, player.playerId().toString()); out.writeByte(player.attendanceIntent().wireTag());
            }
            case ProductionOperation.SettlementInitiator institution -> { out.writeByte(3); writeString(out, institution.settlementId().value()); }
        }
        out.writeBoolean(operation.intent().isPresent());
        if (operation.intent().isPresent()) OwnerIntentCodec.write(out, operation.intent().orElseThrow());
    }
    static ProductionOperation read(DataInputStream in) throws IOException {
        return read(in, readString(in));
    }
    static ProductionOperation read(DataInputStream in, String identity) throws IOException {
        var operationId = new ProductionOperation.Id(new SubjectId(identity)); var station = new SubjectId(readString(in));
        var order = new SubjectId(readString(in)); var recipeId = new ProductionRecipe.Id(readString(in));
        var inputs = readInput(in); var output = new SubjectId(readString(in));
        int inputQuantity = in.readInt(), outputQuantity = in.readInt(); var progress = WorkStateCodec.readProgress(in);
        boolean transformed = in.readBoolean(); var attendance = StationAttendanceCodec.read(in); var initiator = readInitiator(in);
        return new ProductionOperation(operationId, station, order, recipeId, inputs, output, inputQuantity, outputQuantity,
                progress, transformed, initiator, attendance, in.readBoolean() ? Optional.of(OwnerIntentCodec.read(in)) : Optional.empty());
    }
    private static ProductionOperation.InputCustody readInput(DataInputStream in) throws IOException {
        return switch (in.readUnsignedByte()) {
            case 1 -> new ProductionOperation.ExactInput(new SubjectId(readString(in)));
            case 2 -> new ProductionOperation.FungibleInput(new SubjectId(readString(in)), ShipmentStateCodec.lots(in), ShipmentStateCodec.cargoPortions(in));
            case 3 -> new ProductionOperation.RepairInput(new ProductionOperation.FungibleInput(new SubjectId(readString(in)),
                    ShipmentStateCodec.lots(in), ShipmentStateCodec.cargoPortions(in)), ExactItemStateCodec.read(in));
            default -> throw new IllegalArgumentException("unknown station input custody representation");
        };
    }
    private static ProductionOperation.Initiator readInitiator(DataInputStream in) throws IOException {
        return switch (in.readUnsignedByte()) {
            case 1 -> new ProductionOperation.OrderInitiator(ProductionOrderKind.fromWireTag(in.readUnsignedByte()), new SubjectId(readString(in)));
            case 2 -> new ProductionOperation.PlayerInitiator(UUID.fromString(readString(in)),
                    ProductionOperation.PlayerAttendanceIntent.fromWireTag(in.readUnsignedByte()));
            case 3 -> new ProductionOperation.SettlementInitiator(new SubjectId(readString(in)));
            default -> throw new IllegalArgumentException("unknown station operation initiator");
        };
    }
}
