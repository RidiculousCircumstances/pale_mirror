package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerIntentReference;
import io.farfrontier.palemirror.frontier.v3.model.ownership.DeliveryObligation;
import java.util.Optional;
import java.io.*;

/** Current-schema identity shared by the actual operation and its deliveries. */
final class OwnerIntentCodec {
    private OwnerIntentCodec() { }
    static void write(DataOutputStream out, OwnerIntentReference intent) throws IOException {
        ResidentAuthorityCodec.owner(out, intent.owner()); out.writeUTF(intent.subject().value()); out.writeLong(intent.generation());
    }
    static OwnerIntentReference read(DataInputStream in) throws IOException {
        return new OwnerIntentReference(ResidentAuthorityCodec.owner(in), new SubjectId(in.readUTF()), in.readLong());
    }
    static void obligation(DataOutputStream out, Optional<DeliveryObligation> obligation) throws IOException {
        out.writeBoolean(obligation.isPresent());
        if (obligation.isPresent()) {
            var value = obligation.orElseThrow(); write(out, value.consumer());
            out.writeUTF(value.role().name()); out.writeUTF(value.item()); out.writeInt(value.quantity());
        }
    }
    static Optional<DeliveryObligation> obligation(DataInputStream in) throws IOException {
        return in.readBoolean() ? Optional.of(new DeliveryObligation(read(in), DeliveryObligation.Role.valueOf(in.readUTF()), in.readUTF(), in.readInt())) : Optional.empty();
    }
}
