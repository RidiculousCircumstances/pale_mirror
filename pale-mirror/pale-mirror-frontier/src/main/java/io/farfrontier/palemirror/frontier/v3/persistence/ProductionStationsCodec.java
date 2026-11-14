package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec.*;

/** Current-format installed instance and station-owned operation; no historical inference. */
final class ProductionStationsCodec {
    private ProductionStationsCodec() { }
    static void write(DataOutputStream out, ProductionStations state) throws IOException {
        writeCount(out, state.machines().size());
        for (var machine : state.machines().values().stream().sorted(Comparator.comparing(ProductionStations.Machine::stationId)).toList()) {
            writeString(out, machine.stationId().value()); out.writeBoolean(machine.combustion().isPresent());
            if (machine.combustion().isPresent()) {
                var burn = machine.combustion().orElseThrow(); writeString(out, burn.itemKind()); out.writeLong(burn.startedAtTick()); out.writeLong(burn.endsAtTick());
            }
            ProductionOutputCodec.authority(out,machine.outputAuthority());ProductionOutputCodec.admission(out,machine.outputAdmission());
            out.writeLong(machine.revision()); out.writeBoolean(machine.pendingFuel().isPresent());
            if (machine.pendingFuel().isPresent()) ProductionStationFuelCodec.writeBurn(out, machine.pendingFuel().orElseThrow());
            out.writeBoolean(machine.pendingRecipe().isPresent());
            if (machine.pendingRecipe().isPresent()) ProductionStationRecipeCodec.writeBoundary(out, machine.pendingRecipe().orElseThrow());
            out.writeBoolean(machine.operation().isPresent());
            if (machine.operation().isEmpty()) continue;
            ProductionOperationCodec.write(out, machine.operation().orElseThrow());
        }
    }
    static ProductionStations read(DataInputStream in) throws IOException {
        int count = readCount(in);
        if (count > 4_096) throw new IllegalArgumentException("machine runtime bound exceeded");
        var machines = new LinkedHashMap<SubjectId, ProductionStations.Machine>();
        for (int index = 0; index < count; index++) {
            var id = new SubjectId(readString(in));
            var combustion = in.readBoolean() ? Optional.of(new FuelCombustion(readString(in), in.readLong(), in.readLong())) : Optional.<FuelCombustion>empty();
            var outputAuthority=ProductionOutputCodec.authority(in);var outputAdmission=ProductionOutputCodec.admission(in);
            long revision = in.readLong(); var fuel = in.readBoolean() ? Optional.of(ProductionStationFuelCodec.readBurn(in))
                    : Optional.<ProductionStationFuelBurn>empty();
            var recipe = in.readBoolean() ? Optional.of(ProductionStationRecipeCodec.readBoundary(in))
                    : Optional.<ProductionStationRecipeBoundary>empty();
            Optional<ProductionOperation> operation = Optional.empty();
            if (in.readBoolean()) {
                operation = Optional.of(ProductionOperationCodec.read(in));
            }
            if (machines.putIfAbsent(id, new ProductionStations.Machine(id,combustion,operation,revision,fuel,recipe,outputAuthority,outputAdmission)) != null)
                throw new IllegalArgumentException("duplicate installed machine runtime");
        }
        return new ProductionStations(machines);
    }
}
