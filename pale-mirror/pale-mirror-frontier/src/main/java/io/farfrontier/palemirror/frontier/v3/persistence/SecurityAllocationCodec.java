package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.io.*;
import java.util.*;

/** The complete local input image, not a trusted externally supplied response map.
 * Decode rebuilds its deterministic policy proof; live application only compares facts. */
final class SecurityAllocationCodec {
    static void write(DataOutputStream out, SecurityAllocation value) throws IOException {
        var inputs = value.inputs();
        CombatWire.id(out, inputs.home()); out.writeLong(value.evaluatedAt()); rules(out, inputs.rules());
        out.writeBoolean(inputs.coverageEnabled()); out.writeLong(inputs.travelTicksPerEdge());
        FrontierWorldStateCodec.writePosition(out, inputs.anchor().support());
        out.writeInt(inputs.areas().size());
        for (var area : inputs.areas()) {
            FrontierWorldStateCodec.writePosition(out, area.anchor().support()); out.writeInt(area.radius());
        }
        out.writeInt(inputs.defenders().size());
        for (var defender : inputs.defenders()) {
            GuardDutyCodec.write(out, defender.duty()); FrontierWorldStateCodec.writePosition(out, defender.position().support()); out.writeBoolean(defender.eligible());
        }
        SecurityStateCodec.write(out, inputs.knowledge());
    }
    static SecurityAllocation read(DataInputStream in) throws IOException {
        var home = CombatWire.id(in); long evaluatedAt = in.readLong(); var rules = rules(in);
        boolean coverageEnabled = in.readBoolean(); long ticksPerEdge = in.readLong();
        var anchor = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in));
        int n = UnitGroupStateCodec.count(in, SecurityAllocation.MAX_AREAS);
        var areas = new ArrayList<CombatReactionPolicy.Area>();
        for (int i = 0; i < n; i++) areas.add(new CombatReactionPolicy.Area(new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)), in.readInt()));
        n = UnitGroupStateCodec.count(in, SimulationCapacity.MAX_RESIDENTS);
        var defenders = new ArrayList<SecurityAllocation.Defender>();
        for (int i = 0; i < n; i++) defenders.add(new SecurityAllocation.Defender(GuardDutyCodec.read(in), new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)), in.readBoolean()));
        var inputs = new SecurityAllocation.Inputs(home, rules, anchor, areas, defenders, SecurityStateCodec.read(in), coverageEnabled, ticksPerEdge);
        return SecurityAllocation.prepare(inputs, evaluatedAt);
    }
    private static void rules(DataOutputStream out, SecurityRules r) throws IOException {
        out.writeInt(r.observationRadius()); out.writeInt(r.pursuitMargin()); out.writeInt(r.homePursuitLimit());
        out.writeLong(r.watchTicks()); out.writeLong(r.contactLifetime()); out.writeLong(r.coverageCycleTicks());
        out.writeInt(r.observationInterval()); out.writeLong(r.contactRefreshTicks()); out.writeLong(r.investigationTicks());
        out.writeInt(r.responsePercent()); out.writeInt(r.respondersPerThreat()); out.writeInt(r.searchProbes()); out.writeInt(r.searchRadius());
        out.writeLong(r.searchPauseTicks()); out.writeLong(r.harmMemoryTicks()); out.writeInt(r.reassignmentAdvantage()); out.writeInt(r.rangedGuardPercent());
    }
    private static SecurityRules rules(DataInputStream in) throws IOException {
        return new SecurityRules(in.readInt(), in.readInt(), in.readInt(), in.readLong(), in.readLong(), in.readLong(),
                in.readInt(), in.readLong(), in.readLong(), in.readInt(), in.readInt(), in.readInt(), in.readInt(),
                in.readLong(), in.readLong(), in.readInt(), in.readInt());
    }
    private SecurityAllocationCodec() { }
}
