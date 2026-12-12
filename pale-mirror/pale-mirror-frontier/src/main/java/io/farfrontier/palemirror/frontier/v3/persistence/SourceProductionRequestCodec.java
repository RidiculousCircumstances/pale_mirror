package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Accepted source metadata; executor phases and resource effects use their own codecs. */
final class SourceProductionRequestCodec {
    private SourceProductionRequestCodec() { }
    static void write(DataOutputStream out, SourceProductionRequest request) throws IOException {
        CombatWire.id(out, request.id()); out.writeLong(request.quantity());
        switch (request.witness()) {
            case TimberProductionWitness timber -> {
                out.writeByte(1); ResidentAuthorityCodec.owner(out, timber.producer()); out.writeUTF(timber.process()); out.writeUTF(timber.item());
                out.writeLong(timber.capturedAtTick()); CombatWire.id(out, timber.worker()); CombatWire.id(out, timber.tool()); out.writeUTF(timber.workKind()); out.writeInt(timber.workSpeedPermille());
                out.writeInt(timber.visits().size());
                for (var visit : timber.visits()) {
                    ForestryWorkCodec.reference(out, visit.source()); out.writeInt(visit.producedBefore()); out.writeInt(visit.quantity());
                    out.writeLong(visit.workTicks()); out.writeLong(visit.releasedAtTick());
                    out.writeBoolean(visit.continuation().isPresent()); if (visit.continuation().isPresent()) use(out, visit.continuation().orElseThrow());
                }
            }
        }
    }
    static SourceProductionRequest read(DataInputStream in) throws IOException {
        var id = CombatWire.id(in); long quantity = in.readLong();
        if (in.readUnsignedByte() != 1) throw new IOException("unknown accepted source witness");
        var owner = ResidentAuthorityCodec.owner(in); var process = in.readUTF(); var item = in.readUTF(); long tick = in.readLong();
        var worker = CombatWire.id(in); var tool = CombatWire.id(in); String workKind = in.readUTF(); int rate = in.readInt(); int count = in.readInt();
        if (count < 1 || count > 4096) throw new IOException("invalid source visit count");
        var visits = new ArrayList<TimberProductionWitness.Visit>(count);
        for (int i = 0; i < count; i++) {
            var source = ForestryWorkCodec.reference(in); int before = in.readInt(), units = in.readInt(); long work = in.readLong(), release = in.readLong();
            var continuation = in.readBoolean() ? Optional.of(use(in)) : Optional.<SourceProductionRequest.Use>empty();
            visits.add(new TimberProductionWitness.Visit(source, before, units, work, release, continuation));
        }
        return new SourceProductionRequest(id, new TimberProductionWitness(owner, process, item, tick, worker, tool, workKind, rate, visits), quantity);
    }
    static void use(DataOutputStream out, SourceProductionRequest.Use use) throws IOException {
        CombatWire.id(out, use.id()); ResidentAuthorityCodec.owner(out, use.producer()); out.writeUTF(use.process()); out.writeLong(use.capturedAtTick());
    }
    static SourceProductionRequest.Use use(DataInputStream in) throws IOException {
        return new SourceProductionRequest.Use(CombatWire.id(in), ResidentAuthorityCodec.owner(in), in.readUTF(), in.readLong());
    }
}
