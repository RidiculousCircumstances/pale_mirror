package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Reuses the existing exact formation/topology value codecs. No aggregate
 * world, body authority or native action is reconstructed during hydration. */
final class GuardRoutePatrolCodec {
    private GuardRoutePatrolCodec() { }
    static void state(DataOutputStream out, GuardRoutePatrolState state) throws IOException {
        ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.sequence()); out.writeBoolean(state.declaredRoute().isPresent());
        if (state.declaredRoute().isPresent()) TraversalTopologyStateCodec.write(out, state.declaredRoute().orElseThrow());
        out.writeInt(state.losses().size());
        for (var entry : state.losses().values().stream().sorted(Comparator.comparing(value -> value.cause().id())).toList()) {
            CombatWire.id(out, entry.cause().id()); FrontierWorldStateCodec.writePosition(out, entry.cause().surface());
            out.writeLong(entry.cause().tick()); out.writeBoolean(entry.inspected());
        }
        out.writeBoolean(state.patrol().isPresent()); if (state.patrol().isPresent()) mission(out, state.patrol().orElseThrow());
        out.writeBoolean(state.selection().isPresent()); if (state.selection().isPresent()) selection(out, state.selection().orElseThrow());
    }
    static GuardRoutePatrolState state(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); long sequence = in.readLong();
        var route = in.readBoolean() ? Optional.of(TraversalTopologyStateCodec.read(in)) : Optional.<TraversalTopology>empty(); int count = in.readInt();
        if (count < 0 || count > TraversalTopology.MAX_NODES) throw new IOException("unbounded route inspection observations");
        var losses = new LinkedHashMap<BlockPosition, GuardRoutePatrolState.Loss>();
        for (int i = 0; i < count; i++) {
            if (route.isEmpty()) throw new IOException("route observation lost its complete route declaration");
            var cause = new GuardRoutePatrol.Cause(owner, CombatWire.id(in), route.orElseThrow(), FrontierWorldStateCodec.readPosition(in), in.readLong());
            var loss = new GuardRoutePatrolState.Loss(cause, in.readBoolean());
            if (losses.putIfAbsent(cause.surface(), loss) != null) throw new IOException("duplicate route surface observation");
        }
        return new GuardRoutePatrolState(owner, sequence, route, losses, in.readBoolean() ? Optional.of(mission(in)) : Optional.empty(),
                in.readBoolean() ? Optional.of(selection(in)) : Optional.empty());
    }
    private static void cause(DataOutputStream out, GuardRoutePatrol.Cause cause) throws IOException {
        ResidentAuthorityCodec.owner(out, cause.owner()); CombatWire.id(out, cause.id()); TraversalTopologyStateCodec.write(out, cause.route());
        FrontierWorldStateCodec.writePosition(out, cause.surface()); out.writeLong(cause.tick());
    }
    private static GuardRoutePatrol.Cause cause(DataInputStream in) throws IOException {
        return new GuardRoutePatrol.Cause(ResidentAuthorityCodec.owner(in), CombatWire.id(in), TraversalTopologyStateCodec.read(in),
                FrontierWorldStateCodec.readPosition(in), in.readLong());
    }
    static void selection(DataOutputStream out, GuardPatrolSelection value) throws IOException {
        cause(out, value.cause()); RouteUnitManifestCodec.write(out, value.unit()); out.writeInt(value.members().size());
        for (var entry : value.members().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            CombatWire.id(out, entry.getKey()); ActorExecutionStateCodec.writeId(out, entry.getValue());
            var origin = value.origins().get(entry.getKey()); out.writeInt(origin.x()); out.writeInt(origin.y()); out.writeInt(origin.z());
        }
        out.writeBoolean(value.blocked().isPresent()); if (value.blocked().isPresent()) out.writeByte(value.blocked().orElseThrow().wireTag());
    }
    static GuardPatrolSelection selection(DataInputStream in) throws IOException {
        var cause = cause(in); var unit = RouteUnitManifestCodec.read(in); int count = in.readInt(); if (count != 2) throw new IOException("invalid exact patrol pair");
        var members = new LinkedHashMap<SubjectId, ActorExecutionId>(); var origins = new LinkedHashMap<SubjectId, BodyPosition>();
        for (int i = 0; i < count; i++) {
            var actor = CombatWire.id(in); var execution = ActorExecutionStateCodec.readId(in); var origin = new BodyPosition(in.readInt(), in.readInt(), in.readInt());
            if (members.putIfAbsent(actor, execution) != null) throw new IOException("duplicate patrol selection member"); origins.put(actor, origin);
        }
        return new GuardPatrolSelection(cause, unit, members, origins, in.readBoolean()
                ? Optional.of(FrontierWireTags.require(RoutePatrolBlockReason.class, in.readUnsignedByte())) : Optional.empty());
    }
    static void mission(DataOutputStream out, GuardRoutePatrol value) throws IOException {
        cause(out, value.cause()); out.writeLong(value.revision()); out.writeByte(value.mode().wireTag());
        out.writeInt(value.members().size());
        for (var entry : value.members().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            CombatWire.id(out, entry.getKey()); ActorExecutionStateCodec.writeId(out, entry.getValue());
        }
        var patrol = value.patrol(); CombatWire.id(out, patrol.taskId()); CombatWire.id(out, patrol.settlementId());
        RouteUnitManifestCodec.write(out, patrol.unit()); TraversalTopologyStateCodec.write(out, patrol.inspectionRoute());
        PatrolStateCodec.writeAssembly(out, patrol.assembly()); PatrolStateCodec.writeTravel(out, patrol.travel()); TacticalPlanStateCodec.write(out, patrol.tacticalPlan());
        out.writeByte(patrol.status().wireTag()); out.writeBoolean(patrol.obstruction().isPresent());
        if (patrol.obstruction().isPresent()) FrontierWorldStateCodec.writePosition(out, patrol.obstruction().orElseThrow());
        out.writeBoolean(patrol.blockReason().isPresent()); if (patrol.blockReason().isPresent()) out.writeByte(patrol.blockReason().orElseThrow().wireTag());
    }
    static GuardRoutePatrol mission(DataInputStream in) throws IOException {
        var cause = cause(in); long revision = in.readLong(); var mode = GuardRoutePatrol.Mode.require(in.readUnsignedByte()); int count = in.readInt();
        if (count < 2 || count > PatrolTravel.MAX_MEMBERS) throw new IOException("unbounded inspection cohort");
        var people = new LinkedHashMap<SubjectId, ActorExecutionId>();
        for (int i = 0; i < count; i++) if (people.putIfAbsent(CombatWire.id(in), ActorExecutionStateCodec.readId(in)) != null) throw new IOException("duplicate inspection member");
        var task = CombatWire.id(in); var home = CombatWire.id(in); var unit = RouteUnitManifestCodec.read(in);
        var route = TraversalTopologyStateCodec.read(in); var assembly = PatrolStateCodec.readAssembly(in); var travel = PatrolStateCodec.readTravel(in);
        var tactic = TacticalPlanStateCodec.read(in); var status = FrontierWireTags.require(RoutePatrolStatus.class, in.readUnsignedByte());
        var obstruction = in.readBoolean() ? Optional.of(FrontierWorldStateCodec.readPosition(in)) : Optional.<BlockPosition>empty();
        var blocked = in.readBoolean() ? Optional.of(FrontierWireTags.require(RoutePatrolBlockReason.class, in.readUnsignedByte())) : Optional.<RoutePatrolBlockReason>empty();
        return new GuardRoutePatrol(cause, new RoutePatrol(task, home, unit, route, assembly, travel, tactic, status, obstruction, blocked), people, revision, mode);
    }
}
