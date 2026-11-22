package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;

/** Independent actor/source wire tags; the previous coupled grammar is rejected. */
final class OwnedWorkEffectCodec {
    private static final int MAGIC = 0x57534632;
    private OwnedWorkEffectCodec() { }
    static void write(DataOutputStream out, OwnedWorkEffect value) throws IOException {
        out.writeInt(MAGIC); CombatWire.uuid(out, value.intent()); ResidentAuthorityCodec.grant(out, value.activity());
        switch(value.actor()) {
            case OwnedWorkEffect.NativeActor actor -> { out.writeByte(1); CombatWire.actuation(out,actor.actuation()); }
            case OwnedWorkEffect.ColdResult actor -> { out.writeByte(2); cold(out,actor); }
        }
        switch(value.source()) {
            case OwnedWorkEffect.CanonicalResult source -> { out.writeByte(1); ResidentAuthorityCodec.owner(out,source.producer()); }
            case OwnedWorkEffect.NativeResult source -> {
                out.writeByte(2); ResidentAuthorityCodec.owner(out,source.producer()); CombatWire.uuid(out,source.ticket());
                out.writeUTF(source.fingerprint()); out.writeLong(source.sequence());
            }
        }
    }
    static OwnedWorkEffect read(DataInputStream in) throws IOException {
        if(in.readInt()!=MAGIC)throw new IOException("unsupported coupled work-effect grammar");
        var intent=CombatWire.uuid(in);var activity=ResidentAuthorityCodec.grant(in);
        OwnedWorkEffect.ActorWitness actor=switch(in.readUnsignedByte()) {
            case 1 -> new OwnedWorkEffect.NativeActor(CombatWire.actuation(in));
            case 2 -> cold(in);
            default -> throw new IOException("unknown work actor witness");
        };
        OwnedWorkEffect.SourceResult source=switch(in.readUnsignedByte()) {
            case 1 -> new OwnedWorkEffect.CanonicalResult(ResidentAuthorityCodec.owner(in));
            case 2 -> new OwnedWorkEffect.NativeResult(ResidentAuthorityCodec.owner(in),CombatWire.uuid(in),in.readUTF(),in.readLong());
            default -> throw new IOException("unknown work source result");
        };
        return new OwnedWorkEffect(intent,activity,actor,source);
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
