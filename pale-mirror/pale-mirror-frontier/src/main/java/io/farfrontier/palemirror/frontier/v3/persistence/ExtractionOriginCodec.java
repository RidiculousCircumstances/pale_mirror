package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionOrigin;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.io.*;

/** Exact source owner tag and complete native survey selection. */
final class ExtractionOriginCodec {
    private ExtractionOriginCodec() { }
    static void write(DataOutputStream out, ExtractionOrigin origin) throws IOException {
        out.writeByte(origin.kind().wireTag());
        switch (origin) {
            case ExtractionOrigin.Authored ignored -> { }
            case ExtractionOrigin.Surveyed surveyed -> {
                out.writeByte(surveyed.producer().wireTag());out.writeUTF(surveyed.worldId().value());out.writeUTF(surveyed.terrainSha256());
                writeTarget(out,surveyed.target());
                if (surveyed.sampledBlock().isPresent()) ExtractionSiteStateCodec.writeBlock(out, surveyed.sampledBlock().orElseThrow());
            }
        }
    }
    static ExtractionOrigin read(DataInputStream in) throws IOException {
        return switch (ExtractionOrigin.Kind.require(in.readUnsignedByte())) {
            case AUTHORED -> new ExtractionOrigin.Authored();
            case NATIVE_SURVEY -> new ExtractionOrigin.Surveyed(WorldTerrainSurvey.Producer.requireWireTag(in.readUnsignedByte()),
                    new WorldId(in.readUTF()),in.readUTF(),readTarget(in));
            case EXTENDED_SURVEY -> new ExtractionOrigin.Surveyed(WorldTerrainSurvey.Producer.requireWireTag(in.readUnsignedByte()),
                    new WorldId(in.readUTF()), in.readUTF(), readTarget(in), java.util.Optional.of(ExtractionSiteStateCodec.readBlock(in)));
        };
    }
    static void writeTarget(DataOutputStream out,NativeMineralTarget target) throws IOException {
        out.writeUTF(target.areaId().value());out.writeUTF(target.materialId());FrontierWorldStateCodec.writePosition(out,target.source());
        out.writeByte(switch(target.outward()) {case NORTH -> 1;case EAST -> 2;case SOUTH -> 3;case WEST -> 4;});
        FrontierWorldStateCodec.writePosition(out,target.entrance().support());
    }
    static NativeMineralTarget readTarget(DataInputStream in) throws IOException {
        var area=new SubjectId(in.readUTF());var material=in.readUTF();var source=FrontierWorldStateCodec.readPosition(in);
        var direction=switch(in.readUnsignedByte()) {case 1 -> FacilityFacing.NORTH;case 2 -> FacilityFacing.EAST;
            case 3 -> FacilityFacing.SOUTH;case 4 -> FacilityFacing.WEST;default -> throw new IllegalArgumentException("unknown native mineral approach");};
        return new NativeMineralTarget(area,material,source,direction,new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)));
    }
}
