package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.navigation.WaterCrossing;
import java.io.*;
import java.util.*;

/** The original shore certificate survives every clock/physical handoff. */
final class WaterCrossingCodec {
    private WaterCrossingCodec(){}
    static void write(DataOutputStream out,WaterCrossing crossing)throws IOException {
        NavigationContactCodec.write(out,crossing.entry());NavigationContactCodec.write(out,crossing.exit());
        FrontierWorldStateCodec.writeNavigationProfile(out,crossing.profile());
        out.writeByte(crossing.water().size());
        for(var at:crossing.water()){out.writeInt(at.x());out.writeInt(at.y());out.writeInt(at.z());}
        out.writeDouble(crossing.waterDistance());
    }
    static WaterCrossing read(DataInputStream in)throws IOException {
        var entry=NavigationContactCodec.read(in);var exit=NavigationContactCodec.read(in);var profile=FrontierWorldStateCodec.readNavigationProfile(in);
        int count=in.readUnsignedByte();if(count<1||count>WaterCrossing.MAX_WATER_BLOCKS+1)throw new IOException("invalid water section length");
        var points=new ArrayList<BlockPosition>();for(int i=0;i<count;i++)points.add(new BlockPosition(in.readInt(),in.readInt(),in.readInt()));
        return new WaterCrossing(entry,exit,profile,points,in.readDouble());
    }
}
