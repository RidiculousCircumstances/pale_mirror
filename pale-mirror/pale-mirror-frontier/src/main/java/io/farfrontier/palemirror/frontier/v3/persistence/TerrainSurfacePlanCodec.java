package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.TerrainColumn;
import io.farfrontier.palemirror.frontier.v3.model.TerrainSurfacePlan;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Stable bootstrap-header codec for the immutable terrain provider survey. */
final class TerrainSurfacePlanCodec {
    private TerrainSurfacePlanCodec() { }

    static void write(DataOutputStream output, TerrainSurfacePlan plan) throws IOException {
        output.writeBoolean(plan.surveyedTerrain().isPresent());
        output.writeByte(plan.preparation().wireTag());
        if(plan.surveyedTerrain().isPresent()) {
            var survey=plan.surveyedTerrain().orElseThrow();output.writeByte(survey.producer().wireTag());
            output.writeUTF(survey.worldId().value());output.writeLong(survey.seed());output.writeUTF(survey.generationSha256());
            SurveyedTerrainCodec.write(output,survey.data());return;
        }
        output.writeInt(plan.baselineSupportY());
        output.writeShort(plan.surveyedSupportY().size());
        for (Map.Entry<TerrainColumn, Integer> entry : plan.surveyedSupportY().entrySet().stream()
                .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparingInt((TerrainColumn column) -> column.x())
                        .thenComparingInt(TerrainColumn::z))).toList()) {
            output.writeInt(entry.getKey().x()); output.writeInt(entry.getKey().z()); output.writeInt(entry.getValue());
        }
    }

    static TerrainSurfacePlan read(DataInputStream input,io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation expected) throws IOException {
        boolean surveyed=input.readBoolean();
        var preparation=io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation.require(input.readUnsignedByte());
        if(preparation!=expected)throw new IllegalArgumentException("saved terrain has missing or foreign site preparation permission");
        if(surveyed) {
            var producer=io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey.Producer.requireWireTag(input.readUnsignedByte());
            var world=new io.farfrontier.palemirror.frontier.v3.api.WorldId(input.readUTF());long seed=input.readLong();String generation=input.readUTF();
            return TerrainSurfacePlan.surveyed(new io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey(
                    producer,world,seed,generation,SurveyedTerrainCodec.read(input))).withPreparation(preparation);
        }
        int baseline = input.readInt(); int count = input.readUnsignedShort();
        if (count > TerrainSurfacePlan.MAX_SURVEYED_COLUMNS) throw new IllegalArgumentException("terrain survey column limit exceeded");
        Map<TerrainColumn, Integer> columns = new LinkedHashMap<>();
        for (int index = 0; index < count; index++) {
            TerrainColumn column = new TerrainColumn(input.readInt(), input.readInt());
            if (columns.put(column, input.readInt()) != null) throw new IllegalArgumentException("duplicate terrain survey column");
        }
        return new TerrainSurfacePlan(baseline, columns).withPreparation(preparation);
    }
}
