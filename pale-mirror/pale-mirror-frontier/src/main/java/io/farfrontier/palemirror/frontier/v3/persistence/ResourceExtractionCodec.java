package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

final class ResourceExtractionCodec {
    private ResourceExtractionCodec() { }
    static void write(DataOutputStream out, ResourceExtractionAccrued value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.target()); ResidentAuthorityCodec.operation(out, value.operation()); ResourceStockCodec.borrow(out, value.access());
        OwnedWorkEffectCodec.write(out, value.effect()); out.writeUTF(value.output().itemKind()); out.writeInt(value.output().quantity());
        ResourceLotCodec.write(out, value.part());
        out.writeUTF(value.account().value()); ActorItemSlotCodec.write(out, value.slot()); PhysicalObservationStackCodec.writeStacks(out, value.observed().stream().toList());
        out.writeBoolean(value.sourceUse().isPresent()); if (value.sourceUse().isPresent()) SourceProductionRequestCodec.use(out, value.sourceUse().orElseThrow());
    }
    static ResourceExtractionAccrued read(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); var operation = ResidentAuthorityCodec.operation(in); var access = ResourceStockCodec.borrow(in); var effect = OwnedWorkEffectCodec.read(in);
        var output = new BlockExtraction.Output(in.readUTF(), in.readInt());
        var part = ResourceLotCodec.read(in); var account = new SubjectId(in.readUTF()); var slot = ActorItemSlotCodec.read(in);
        var observed = PhysicalObservationStackCodec.readStacks(in); if (observed.size() > 1) throw new IOException("extraction personal stack bound");
        var sourceUse = in.readBoolean() ? Optional.of(SourceProductionRequestCodec.use(in)) : Optional.<SourceProductionRequest.Use>empty();
        return new ResourceExtractionAccrued(owner, operation, access, effect, output, part, account, slot, observed.stream().findFirst(), sourceUse);
    }
}
