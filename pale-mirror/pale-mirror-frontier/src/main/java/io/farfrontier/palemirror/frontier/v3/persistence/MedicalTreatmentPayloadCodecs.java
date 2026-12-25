package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.*;

import java.util.ArrayList;
import java.util.List;

/** WAL codecs owned by the exact medical-operation boundary. */
final class MedicalTreatmentPayloadCodecs {
    private MedicalTreatmentPayloadCodecs() { }

    static PayloadCodec started() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.medical_treatment_started"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                MedicalEvacuationOperation operation = ((MedicalTreatmentStarted) payload).operation();
                FrontierValueCodec.writeSubject(output, operation.id()); FrontierValueCodec.writeSubject(output, operation.settlementId());
                FrontierValueCodec.writeSubject(output, operation.patientId()); FrontierValueCodec.writeSubject(output, operation.infirmaryId());
                FrontierValueCodec.writeSubject(output, operation.team().id()); FrontierValueCodec.writeSubject(output, operation.team().leaderId());
                FrontierValueCodec.writeCount(output, operation.team().memberIds().size());
                for (SubjectId member : operation.team().memberIds()) FrontierValueCodec.writeSubject(output, member);
                FrontierValueCodec.writeSubject(output, operation.supplyItemId());
                FrontierValueCodec.writeSubject(output, operation.supplyContainerId());
                FrontierValueCodec.writeString(output, operation.consumptionIntentId().value());
                output.writeByte(operation.status().wireTag());
                ActorExecutionStateCodec.writeGroup(output, ((MedicalTreatmentStarted) payload).executions());
            }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
                SubjectId id = FrontierValueCodec.readSubject(input).value(); SubjectId settlement = FrontierValueCodec.readSubject(input).value();
                SubjectId patient = FrontierValueCodec.readSubject(input).value(); SubjectId infirmary = FrontierValueCodec.readSubject(input).value();
                SubjectId teamId = FrontierValueCodec.readSubject(input).value(); SubjectId leader = FrontierValueCodec.readSubject(input).value();
                List<SubjectId> members = new ArrayList<>();
                for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) members.add(FrontierValueCodec.readSubject(input).value());
                SubjectId supply = FrontierValueCodec.readSubject(input).value();
                SubjectId supplyContainer = FrontierValueCodec.readSubject(input).value();
                PhysicalIntentId intent = new PhysicalIntentId(FrontierValueCodec.readString(input));
                int status = input.readUnsignedByte();
                if (status >= MedicalEvacuationStatus.values().length) throw new IllegalArgumentException("unknown medical treatment status");
                MedicalEvacuationTeam team = new MedicalEvacuationTeam(teamId, id, settlement, leader, members);
                return new MedicalTreatmentStarted(new MedicalEvacuationOperation(id, settlement, patient, infirmary, team, supply, supplyContainer, intent,
                        FrontierWireTags.require(MedicalEvacuationStatus.class, status), -1L), ActorExecutionStateCodec.readGroup(input));
            }); }
        };
    }

    static PayloadCodec transition() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.medical_treatment_transition"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                MedicalTreatmentTransition transition = (MedicalTreatmentTransition) payload;
                FrontierValueCodec.writeSubject(output, transition.operationId()); output.writeByte(transition.status().wireTag());
                ActorExecutionStateCodec.writeGroup(output, transition.executions());
            }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
                SubjectId operation = FrontierValueCodec.readSubject(input).value(); int status = input.readUnsignedByte();
                if (status >= MedicalEvacuationStatus.values().length) throw new IllegalArgumentException("unknown medical treatment status");
                return new MedicalTreatmentTransition(operation, FrontierWireTags.require(MedicalEvacuationStatus.class, status), ActorExecutionStateCodec.readGroup(input));
            }); }
        };
    }
}
