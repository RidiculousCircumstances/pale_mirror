package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor;
import java.io.*;
import java.util.ArrayList;

/** The same bounded forecast value in group missions and body-owned clocks. */
final class TravelCorridorCodec {
    private TravelCorridorCodec() { }
    static void write(DataOutputStream out, TravelCorridor corridor) throws IOException {
        FrontierWorldStateCodec.writeString(out, corridor.geography()); out.writeInt(corridor.points().size());
        for (var point : corridor.points()) { out.writeDouble(point.x()); out.writeDouble(point.y()); out.writeDouble(point.z()); }
        for (double cost : corridor.costs()) out.writeDouble(cost);
    }
    static TravelCorridor read(DataInputStream in) throws IOException {
        var geography = FrontierWorldStateCodec.readString(in); int count = in.readInt();
        if (count < 1 || count > TravelCorridor.MAX_POINTS || (long) count * 24 + Math.max(0, count - 1L) * 8 > in.available())
            throw new IOException("invalid geographic corridor length");
        var points = new ArrayList<TravelCorridor.Point>(count); var costs = new ArrayList<Double>(count - 1);
        for (int index = 0; index < count; index++) points.add(new TravelCorridor.Point(in.readDouble(), in.readDouble(), in.readDouble()));
        for (int index = 1; index < count; index++) costs.add(in.readDouble());
        return new TravelCorridor(geography, points, costs);
    }
}
