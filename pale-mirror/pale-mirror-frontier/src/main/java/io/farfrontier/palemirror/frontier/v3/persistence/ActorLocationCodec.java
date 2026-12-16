package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierValueCodec.*;

/** Exact location/contact grammar shared by body recovery and water crossings. */
final class ActorLocationCodec {
    private ActorLocationCodec() { }
    static void writeActors(DataOutputStream output, Map<SubjectId, ActorLocation> values) throws IOException {
        writeCount(output, values.size());
        for (Map.Entry<SubjectId, ActorLocation> entry : values.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            writeString(output, entry.getKey().value()); output.writeByte(entry.getValue().kind().wireTag()); writeBody(output, entry.getValue().body());
            output.writeByte(entry.getValue().condition().status().wireTag()); output.writeLong(entry.getValue().condition().health().raw());
            writeNavigationProfile(output,entry.getValue().navigationProfile());
            ActorDeparturePoseCodec.write(output,entry.getValue().departurePose());
            output.writeBoolean(entry.getValue().coldContact().isPresent());
            if (entry.getValue().coldContact().isPresent()) NavigationContactCodec.write(output,entry.getValue().coldContact().orElseThrow());
            output.writeBoolean(entry.getValue().coldTransitPoint().isPresent());
            if(entry.getValue().coldTransitPoint().isPresent()){var at=entry.getValue().coldTransitPoint().orElseThrow();output.writeDouble(at.x());output.writeDouble(at.y());output.writeDouble(at.z());}
        }
    }
    static Map<SubjectId, ActorLocation> readActors(DataInputStream input) throws IOException {
        Map<SubjectId, ActorLocation> values = new LinkedHashMap<>();
        for (int index = 0, count = readCount(input); index < count; index++) {
            SubjectId id = new SubjectId(readString(input));
            ActorKind kind = FrontierWireTags.require(ActorKind.class, input.readUnsignedByte());
            BodyPosition body = readBody(input); int status = input.readUnsignedByte();
            ActorCondition condition = new ActorCondition(FrontierWireTags.require(ActorLifeStatus.class, status), new FixedScalar(input.readLong()));
            var profile=readNavigationProfile(input);
            var pose=ActorDeparturePoseCodec.read(input);
            var contact = input.readBoolean() ? java.util.Optional.of(NavigationContactCodec.read(input))
                    : java.util.Optional.<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact>empty();
            var transit=input.readBoolean()?Optional.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(input.readDouble(),input.readDouble(),input.readDouble()))
                    :Optional.<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point>empty();
            if(pose.filter(value->!value.body().actorId().equals(id)).isPresent())throw new IllegalArgumentException("foreign actor departure pose");
            if (status >= ActorLifeStatus.values().length
                    || values.put(id, new ActorLocation(body, condition, kind, profile,pose,contact,transit)) != null) {
                throw new IllegalArgumentException("invalid or duplicate actor state id: " + id.value());
            }
        }
        return values;
    }
    static void writeNavigationProfile(DataOutputStream output,UnitNavigationProfile profile)throws IOException {
        output.writeBoolean(profile.operatesPassages());output.writeInt(profile.widthMicros());output.writeInt(profile.heightMicros());
        output.writeByte(profile.stepUpBlocks());output.writeByte(profile.dropBlocks());output.writeByte(profile.capabilities().size());
        for(var capability:profile.capabilities().stream().sorted(Comparator.comparingInt(FrontierWireTags::tag)).toList())output.writeByte(FrontierWireTags.tag(capability));
    }
    static UnitNavigationProfile readNavigationProfile(DataInputStream input)throws IOException {
        boolean passages=input.readBoolean();int width=input.readInt(),height=input.readInt(),step=input.readUnsignedByte(),drop=input.readUnsignedByte(),size=input.readUnsignedByte();
        if(size<1||size>TraversalCapability.values().length)throw new IOException("invalid navigation capabilities");
        var capabilities=EnumSet.noneOf(TraversalCapability.class);
        for(int i=0;i<size;i++)if(!capabilities.add(FrontierWireTags.require(TraversalCapability.class,input.readUnsignedByte())))throw new IOException("duplicate navigation capability");
        return new UnitNavigationProfile(width,height,step,drop,capabilities,passages);
    }
    private static void writeBody(DataOutputStream output, BodyPosition body) throws IOException { output.writeInt(body.x()); output.writeInt(body.y()); output.writeInt(body.z()); }
    private static BodyPosition readBody(DataInputStream input) throws IOException { return new BodyPosition(input.readInt(), input.readInt(), input.readInt()); }
}
