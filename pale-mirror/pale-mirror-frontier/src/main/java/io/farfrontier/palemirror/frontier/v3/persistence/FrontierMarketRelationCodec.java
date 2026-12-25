package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.FrontierDomainRelationships;
import io.farfrontier.palemirror.frontier.v3.model.RelationshipIncident;
import io.farfrontier.palemirror.frontier.v3.model.TerminalProductionReceipt;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Versioned relation facts retained by the market-order owner. */
final class FrontierMarketRelationCodec {
    private FrontierMarketRelationCodec() {}

    static void writeTerminalProductionReceipt(DataOutputStream output, TerminalProductionReceipt receipt) throws IOException {
        FrontierValueCodec.writeString(output, receipt.jobId().value());
        FrontierValueCodec.writeString(output, receipt.workerId().value());
        FrontierValueCodec.writeString(output, receipt.inputId().value());
        FrontierValueCodec.writeCount(output, receipt.inputLots().size());
        for (var entry : receipt.inputLots().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output, entry.getKey().value()); output.writeByte(entry.getValue());
        }
        FrontierValueCodec.writeString(output, receipt.outputId().value());
        FrontierValueCodec.writeString(output, receipt.inputRepresentation().name());
        FrontierValueCodec.writeString(output, receipt.outputRepresentation().name());
        FrontierValueCodec.writeString(output, receipt.outputKind());
        output.writeInt(receipt.outputCount());
        FrontierValueCodec.writeString(output, receipt.topologyId().value()); output.writeLong(receipt.topologyRevision()); output.writeInt(receipt.traversalCursor());
        output.writeInt(receipt.terminalBody().x()); output.writeInt(receipt.terminalBody().y()); output.writeInt(receipt.terminalBody().z());
    }
    static TerminalProductionReceipt readTerminalProductionReceipt(DataInputStream input) throws IOException {
        SubjectId job = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId worker = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId source = new SubjectId(FrontierValueCodec.readString(input));
        int inputCount = FrontierValueCodec.readCount(input);
        if (inputCount < 1 || inputCount > 64) throw new IllegalArgumentException("terminal production input lot count is invalid");
        Map<SubjectId, Integer> inputLots = new LinkedHashMap<>();
        for (int index = 0; index < inputCount; index++) {
            if (inputLots.put(new SubjectId(FrontierValueCodec.readString(input)), input.readUnsignedByte()) != null) {
                throw new IllegalArgumentException("duplicate terminal production input lot");
            }
        }
        SubjectId output = new SubjectId(FrontierValueCodec.readString(input));
        var inputKind = TerminalProductionReceipt.ResourceRepresentation.valueOf(FrontierValueCodec.readString(input));
        var outputKind = TerminalProductionReceipt.ResourceRepresentation.valueOf(FrontierValueCodec.readString(input));
        String kind = FrontierValueCodec.readString(input); int count = input.readInt();
        var topology = new io.farfrontier.palemirror.frontier.v3.model.TraversalTopologyId(FrontierValueCodec.readString(input)); long revision = input.readLong(); int cursor = input.readInt();
        var body = new io.farfrontier.palemirror.frontier.v3.model.BodyPosition(input.readInt(), input.readInt(), input.readInt());
        return new TerminalProductionReceipt(job, worker, source, inputLots, output, inputKind, outputKind, kind, count, topology, revision, cursor, body);
    }
    static void writeRelationshipIncident(DataOutputStream output, RelationshipIncident incident) throws IOException {
        FrontierValueCodec.writeString(output, incident.kind().tag());
        FrontierValueCodec.writeString(output, incident.ownerId().value());
        FrontierValueCodec.writeString(output, incident.sourceId().value());
        FrontierValueCodec.writeString(output, incident.expected());
        FrontierValueCodec.writeString(output, incident.observed());
        FrontierValueCodec.writeString(output, incident.reason().name());
        FrontierValueCodec.writeString(output, incident.disposition().name());
        output.writeLong(incident.canonicalRevision());
        FrontierValueCodec.writeString(output, incident.traceCorrelation());
    }
    static RelationshipIncident readRelationshipIncident(DataInputStream input) throws IOException {
        String tag = FrontierValueCodec.readString(input);
        SubjectId owner = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId source = new SubjectId(FrontierValueCodec.readString(input));
        String expected = FrontierValueCodec.readString(input);
        String observed = FrontierValueCodec.readString(input);
        String reason = FrontierValueCodec.readString(input);
        String disposition = FrontierValueCodec.readString(input);
        long revision = input.readLong();
        String trace = FrontierValueCodec.readString(input);
        FrontierDomainRelationships.Kind kind = java.util.Arrays.stream(FrontierDomainRelationships.Kind.values())
                .filter(value -> value.tag().equals(tag)).findFirst().orElseThrow(() -> new IllegalArgumentException("unknown relationship incident tag"));
        return new RelationshipIncident(kind, owner, source, expected, observed, FrontierDomainRelationships.IncidentReason.valueOf(reason),
                FrontierDomainRelationships.Disposition.valueOf(disposition), revision, trace);
    }
}
