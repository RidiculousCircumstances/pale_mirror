package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
import java.io.*;
import java.util.Optional;

/** One nominal grammar shared by snapshots, physical observations and saved departures. */
public final class ActorDeparturePoseCodec {
    private ActorDeparturePoseCodec() { }
    public static void write(DataOutputStream out,Optional<ActorDeparturePose> value) throws IOException {
        out.writeBoolean(value.isPresent());if(value.isEmpty())return;
        var pose=value.orElseThrow();var contact=pose.contact();
        FrontierWorldPayloadCodecs.writeSubject(out,pose.body().actorId());out.writeLong(pose.body().physicalEpoch());
        NavigationContactCodec.write(out, contact);
    }
    public static Optional<ActorDeparturePose> read(DataInputStream in) throws IOException {
        if(!in.readBoolean())return Optional.empty();
        var body=new ActorBodyId(FrontierWorldPayloadCodecs.readSubject(in).value(),in.readLong());
        return Optional.of(new ActorDeparturePose(body, NavigationContactCodec.read(in)));
    }
    public static byte[] encode(Optional<ActorDeparturePose> value) {
        try(var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes)){write(out,value);return bytes.toByteArray();}
        catch(IOException impossible){throw new UncheckedIOException(impossible);}
    }
    public static Optional<ActorDeparturePose> decode(byte[] bytes) {
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){var result=read(in);if(in.read()!=-1)throw new IllegalArgumentException("trailing departure pose data");return result;}
        catch(IOException invalid){throw new IllegalArgumentException("invalid departure pose data",invalid);}
    }
}
