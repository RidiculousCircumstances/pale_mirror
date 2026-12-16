package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.EngineeringWorkSceneCause;
import io.farfrontier.palemirror.frontier.v3.model.MedicalTreatmentSceneCause;
import io.farfrontier.palemirror.frontier.v3.model.ProductionWorkSceneCause;
import io.farfrontier.palemirror.frontier.v3.model.ResourceSiteHarvestSceneCause;
import io.farfrontier.palemirror.frontier.v3.model.RoutePatrolSceneCause;
import io.farfrontier.palemirror.frontier.v3.model.SceneCause;
import io.farfrontier.palemirror.frontier.v3.model.SettlementAssaultSceneCause;
import io.farfrontier.palemirror.frontier.v3.model.SettlementServiceWorkSceneCause;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Optional;

/** Stable sealed-codec boundary for the typed cause which owns one durable scene lease. */
final class SceneCauseStateCodec {
    private SceneCauseStateCodec() { }

    static void write(DataOutputStream output, SceneCause cause) throws IOException {
        if (cause instanceof SettlementAssaultSceneCause assault) {
            output.writeByte(1); FrontierValueCodec.writeString(output, assault.assaultId().value());
            FrontierValueCodec.writeString(output, assault.settlementId().value()); return;
        }
        if (cause instanceof EngineeringWorkSceneCause engineering) {
            output.writeByte(2); FrontierValueCodec.writeString(output, engineering.projectId().value()); output.writeInt(engineering.workCellIndex()); return;
        }
        if (cause instanceof MedicalTreatmentSceneCause medical) { output.writeByte(3); FrontierValueCodec.writeString(output, medical.operationId().value()); return; }
        if (cause instanceof ResourceSiteHarvestSceneCause harvest) { output.writeByte(4);
            FrontierValueCodec.writeString(output, harvest.siteId().value());
            FrontierValueCodec.writeString(output, harvest.jobId().value()); return; }
        if (cause instanceof ProductionWorkSceneCause production) { output.writeByte(5); FrontierValueCodec.writeString(output, production.jobId().value()); return; }
        if (cause instanceof SettlementServiceWorkSceneCause service) { output.writeByte(6); FrontierValueCodec.writeString(output, service.workId().value()); return; }
        if (cause instanceof RoutePatrolSceneCause patrol) { output.writeByte(7); FrontierValueCodec.writeString(output, patrol.taskId().value()); return; }
        throw new IllegalArgumentException("unknown scene cause: " + cause.getClass().getName());
    }

    static SceneCause read(DataInputStream input) throws IOException {
        return switch (input.readUnsignedByte()) {
            case 1 -> new SettlementAssaultSceneCause(new SubjectId(FrontierValueCodec.readString(input)), new SubjectId(FrontierValueCodec.readString(input)));
            case 2 -> new EngineeringWorkSceneCause(new SubjectId(FrontierValueCodec.readString(input)), input.readInt());
            case 3 -> new MedicalTreatmentSceneCause(new SubjectId(FrontierValueCodec.readString(input)));
            case 4 -> new ResourceSiteHarvestSceneCause(new SubjectId(FrontierValueCodec.readString(input)),
                    new SubjectId(FrontierValueCodec.readString(input)));
            case 5 -> new ProductionWorkSceneCause(new SubjectId(FrontierValueCodec.readString(input)));
            case 6 -> new SettlementServiceWorkSceneCause(new SubjectId(FrontierValueCodec.readString(input)));
            case 7 -> new RoutePatrolSceneCause(new SubjectId(FrontierValueCodec.readString(input)));
            default -> throw new IllegalArgumentException("unknown scene cause kind");
        };
    }

}
