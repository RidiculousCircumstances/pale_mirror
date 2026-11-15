package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.Optional;

/** Shared completed-effect identity; contains no domain job encoding. */
final class OwnedWorkEffectCodec {
    private OwnedWorkEffectCodec() { }
    static void write(DataOutputStream out, OwnedWorkEffect value) throws IOException {
        CombatWire.uuid(out, value.intent()); ResidentAuthorityCodec.grant(out, value.activity()); out.writeBoolean(value.nativeResult().isPresent());
        if (value.nativeResult().isPresent()) {
            var result = value.nativeResult().orElseThrow(); CombatWire.uuid(out, result.ticket()); out.writeUTF(result.fingerprint()); out.writeLong(result.sequence()); CombatWire.actuation(out, result.actuation());
        } else {
            cold(out, value.coldResult().orElseThrow());
        }
    }
    static OwnedWorkEffect read(DataInputStream in) throws IOException {
        var intent = CombatWire.uuid(in); var activity = ResidentAuthorityCodec.grant(in);
        if (in.readBoolean()) return new OwnedWorkEffect(intent, activity,
                Optional.of(new OwnedWorkEffect.NativeResult(CombatWire.uuid(in), in.readUTF(), in.readLong(), CombatWire.actuation(in))), Optional.empty());
        return new OwnedWorkEffect(intent, activity, Optional.empty(), Optional.of(cold(in)));
    }
    static void cold(DataOutputStream out, OwnedWorkEffect.ColdResult value) throws IOException {
        var body = ActorBodyOwnerCodec.snapshot(value.actor()); out.writeInt(body.length); out.write(body);
        var vacancy = value.vacancy(); ResidentAuthorityCodec.owner(out, vacancy.owner()); out.writeByte(vacancy.kind().wireTag());
        out.writeLong(vacancy.physicalEpoch()); out.writeLong(vacancy.admissionGeneration()); out.writeLong(vacancy.residenceGeneration());
    }
    static OwnedWorkEffect.ColdResult cold(DataInputStream in) throws IOException {
        int length = in.readInt(); if (length < 1 || length > 32 * 1024 * 1024) throw new IOException("COLD work body witness bound");
        byte[] bytes = in.readNBytes(length); if (bytes.length != length) throw new EOFException();
        var body = ActorBodyOwnerCodec.snapshot(bytes);
        var vacancy = new ActorColdTravel.Vacancy(ResidentAuthorityCodec.owner(in), ActorColdTravel.Vacancy.Kind.require(in.readUnsignedByte()), in.readLong(), in.readLong(), in.readLong());
        return new OwnedWorkEffect.ColdResult(body, vacancy);
    }
}
